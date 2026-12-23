package sumicya.gself

import android.content.Context
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

private const val BATTERY_PACKAGE = "com.oplus.battery"
private const val IGNORE_GMS_USER_SET = "IgnoreGmsUserSet"
private const val UID_CACHE_LIMIT = 64
private val FCM_FIX_PACKAGES = listOf(
    "com.kooritea.fcmfix",
    "io.github.artifical0.fcmfix.coloros",
    "io.github.zopulus.ffc",
)

internal fun hasFcmFix(): Boolean =
    FCM_FIX_PACKAGES.any { PackageFacts.packageUid(it)?.let { uid -> uid >= 0 } == true }

private val googlePackages = listOf(
    GMS, "com.google.android.gsf", "com.android.vending", "com.google.android.configupdater",
)

internal object PackageFacts {
    private val contextRef = AtomicReference<Context?>()
    private val uidCache = ConcurrentHashMap<String, Int>()
    private val googleAppIdsCache = AtomicReference<Set<Int>?>()
    private val batterySwitchCache = AtomicReference<Boolean?>()
    private val gmsAppIdCache = CachedInt { packageUid(GMS)?.rem(ANDROID_USER_RANGE) }
    private val batteryUidCache = CachedInt { packageUid(BATTERY_PACKAGE) }

    fun gmsAppId(): Int = gmsAppIdCache.get()

    fun batteryUid(): Int = batteryUidCache.get()

    fun packageUid(packageName: String): Int? = cachedPackageUid(uidCache, packageName) {
        val context = systemContext() ?: return@cachedPackageUid null
        try {
            context.packageManager.getPackageUid(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            -1
        } catch (_: RuntimeException) {
            null
        }
    }

    fun invalidate(packageName: String?) {
        if (packageName.isNullOrEmpty()) return
        uidCache.remove(packageName)
        if (packageName == GMS) gmsAppIdCache.invalidate()
        if (packageName == BATTERY_PACKAGE) {
            batteryUidCache.invalidate()
            batterySwitchCache.set(null)
        }
        if (packageName in googlePackages) googleAppIdsCache.set(null)
    }

    fun googleAppIds(): Set<Int> {
        googleAppIdsCache.get()?.let { return it }
        val resolved = googlePackages.mapNotNull { packageName ->
            packageUid(packageName)?.takeIf { it >= 0 }?.rem(ANDROID_USER_RANGE)
        }.toSet()
        if (resolved.isNotEmpty()) googleAppIdsCache.compareAndSet(null, resolved)
        return googleAppIdsCache.get() ?: resolved
    }

    fun batterySwitchesUnavailable(): Boolean {
        batterySwitchCache.get()?.let { return it }
        val context = systemContext() ?: return false
        val value = try {
            val info = context.packageManager.getApplicationInfo(
                BATTERY_PACKAGE, PackageManager.GET_META_DATA,
            )
            info.metaData?.getString(IGNORE_GMS_USER_SET) == "true"
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            return false
        }
        return cachedBatterySwitchUnavailable(batterySwitchCache) { value } ?: false
    }

    private fun systemContext(): Context? {
        contextRef.get()?.let { return it }
        val resolved = runCatchingNonFatal {
            val activityThread = Class.forName("android.app.ActivityThread")
            val current = activityThread.getMethod("currentActivityThread").invoke(null)
            if (current == null) null else activityThread.getMethod("getSystemContext").invoke(current) as? Context
        }.getOrNull() ?: return null
        contextRef.compareAndSet(null, resolved)
        return contextRef.get() ?: resolved
    }
}

internal class CachedInt(private val lookup: () -> Int?) {
    @Volatile private var value = -1

    fun get(): Int {
        if (value >= 0) return value
        val resolved = lookup() ?: return -1
        value = resolved
        return resolved
    }

    fun invalidate() {
        value = -1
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
