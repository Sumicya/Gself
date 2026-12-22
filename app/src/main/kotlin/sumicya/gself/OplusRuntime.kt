package sumicya.gself

import android.content.Context
import android.content.pm.PackageManager
import android.os.WorkSource
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val BATTERY_PACKAGE = "com.oplus.battery"
private const val IGNORE_GMS_USER_SET = "IgnoreGmsUserSet"
private const val UID_CACHE_LIMIT = 64
private const val WAKELOCK_TAG = "FCMXX"
private const val WAKELOCK_OWNER = "Gself"

private val googlePackages = listOf(
    GMS, "com.google.android.gsf", "com.android.vending", "com.google.android.configupdater",
)

internal object OplusRuntime {
    private val contextRef = AtomicReference<Context?>()
    private val proxyWakeLock = AtomicReference<Any?>()
    private val unfreezeMethod = AtomicReference<Method?>()
    private val unfreezeFailed = AtomicBoolean()
    private val unfreezeSucceeded = AtomicBoolean()
    private val uidCache = ConcurrentHashMap<String, Int>()
    private val googleAppIdsCache = AtomicReference<Set<Int>?>()
    private val batterySwitchCache = AtomicReference<Boolean?>()
    private val emptyWorkSource = WorkSource()

    @Volatile private var gmsAppIdValue = -1
    @Volatile private var batteryUidValue = -1

    fun registerWakeLock(instance: Any) {
        proxyWakeLock.compareAndSet(null, instance)
    }

    fun registerUnfreezeMethod(method: Method) {
        unfreezeMethod.set(method)
    }

    private fun systemContext(): Context? {
        contextRef.get()?.let { return it }
        val resolved = runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val current = activityThread.getMethod("currentActivityThread").invoke(null) ?: return null
            activityThread.getMethod("getSystemContext").invoke(current) as? Context
        }.getOrNull() ?: return null
        contextRef.compareAndSet(null, resolved)
        return contextRef.get() ?: resolved
    }

    fun gmsAppId(): Int {
        if (gmsAppIdValue >= 0) return gmsAppIdValue
        val resolved = packageUid(GMS)?.rem(ANDROID_USER_RANGE) ?: return -1
        gmsAppIdValue = resolved
        return resolved
    }

    fun batteryUid(): Int {
        if (batteryUidValue >= 0) return batteryUidValue
        val resolved = packageUid(BATTERY_PACKAGE) ?: return -1
        batteryUidValue = resolved
        return resolved
    }

    private fun packageUid(packageName: String): Int? = cachedPackageUid(uidCache, packageName) {
        val context = systemContext() ?: return@cachedPackageUid null
        try {
            context.packageManager.getPackageUid(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            -1
        } catch (_: RuntimeException) {
            null
        }
    }

    fun invalidatePackageUid(packageName: String?) {
        if (packageName.isNullOrEmpty()) return
        uidCache.remove(packageName)
        if (packageName == GMS) gmsAppIdValue = -1
        if (packageName == BATTERY_PACKAGE) {
            batteryUidValue = -1
            batterySwitchCache.set(null)
        }
        if (packageName in googlePackages) googleAppIdsCache.set(null)
    }

    fun unfreeze(packageName: String) {
        val instance = proxyWakeLock.get() ?: return
        val uid = packageUid(packageName) ?: return
        val method = unfreezeMethod.get() ?: return
        try {
            if (method.parameterCount == 4) {
                method.invoke(instance, uid, emptyWorkSource, WAKELOCK_TAG, WAKELOCK_OWNER)
            } else {
                method.invoke(instance, uid, emptyWorkSource, WAKELOCK_TAG)
            }
            if (unfreezeSucceeded.compareAndSet(false, true)) {
                eventLog("Oplus unfreeze 调用成功：$packageName")
            }
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            if (unfreezeFailed.compareAndSet(false, true)) {
                eventLog("Oplus unfreeze 调用失败（仅记录一次）：${error.cause ?: error}")
            }
        }
    }

    fun googleAppIds(): Set<Int> {
        googleAppIdsCache.get()?.let { return it }
        val resolved = googlePackages.mapNotNull { packageName ->
            packageUid(packageName)?.rem(ANDROID_USER_RANGE)
        }.toSet()
        if (resolved.isNotEmpty()) googleAppIdsCache.compareAndSet(null, resolved)
        return googleAppIdsCache.get() ?: resolved
    }

    fun batterySwitchesUnavailable(): Boolean {
        batterySwitchCache.get()?.let { return it }
        val context = systemContext() ?: return false
        val value = try {
            val info = context.packageManager.getApplicationInfo(BATTERY_PACKAGE, PackageManager.GET_META_DATA)
            info.metaData?.get(IGNORE_GMS_USER_SET)?.toString() == "true"
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            return false
        }
        return cachedBatterySwitchUnavailable(batterySwitchCache) { value } ?: false
    }
}

internal fun cachedBatterySwitchUnavailable(
    cache: AtomicReference<Boolean?>,
    lookup: () -> Boolean?,
): Boolean? {
    cache.get()?.let { return it }
    val resolved = lookup() ?: return null
    cache.compareAndSet(null, resolved)
    return cache.get() ?: resolved
}

internal fun cachedPackageUid(
    cache: ConcurrentHashMap<String, Int>,
    packageName: String,
    lookup: () -> Int?,
): Int? {
    cache[packageName]?.let { return it.takeIf { uid -> uid >= 0 } }
    val resolved = lookup() ?: return null
    if (cache.size >= UID_CACHE_LIMIT) return resolved.takeIf { it >= 0 }
    val stored = if (resolved >= 0) resolved else -1
    val previous = cache.putIfAbsent(packageName, stored)
    return (previous ?: stored).takeIf { it >= 0 }
}
