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

internal fun hasFcmFix(uidOf: (String) -> Int? = PackageFacts::packageUid): Boolean =
    FCM_FIX_PACKAGES.any { isInstalledUid(uidOf(it)) }

internal fun isInstalledUid(uid: Int?): Boolean = uid != null && uid >= 0

internal val GOOGLE_CORE_PACKAGES = setOf(
    GMS, "com.google.android.gsf", "com.android.vending", "com.google.android.configupdater",
)

internal object PackageFacts {
    private val contextRef = AtomicReference<Context?>()
    private val uidCache = ConcurrentHashMap<String, Int>()
    private val googleAppIdsCache = Cached { resolveGoogleAppIds().takeIf { it.isNotEmpty() } }
    private val batterySwitchCache = Cached { resolveBatterySwitch() }
    private val gmsAppIdCache = Cached { packageUid(GMS)?.rem(ANDROID_USER_RANGE) }
    private val batteryUidCache = Cached { packageUid(BATTERY_PACKAGE) }

    fun gmsAppId(): Int = gmsAppIdCache.get() ?: -1

    fun batteryUid(): Int = batteryUidCache.get() ?: -1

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
            batterySwitchCache.invalidate()
        }
        if (packageName in GOOGLE_CORE_PACKAGES) googleAppIdsCache.invalidate()
    }

    fun googleAppIds(): Set<Int> = googleAppIdsCache.get() ?: emptySet()

    fun batterySwitchesUnavailable(): Boolean = batterySwitchCache.get() ?: false

    private fun resolveGoogleAppIds(): Set<Int> = GOOGLE_CORE_PACKAGES.mapNotNull { packageName ->
        packageUid(packageName)?.takeIf { it >= 0 }?.rem(ANDROID_USER_RANGE)
    }.toSet()

    private fun resolveBatterySwitch(): Boolean? {
        val context = systemContext() ?: return null
        return try {
            val info = context.packageManager.getApplicationInfo(
                BATTERY_PACKAGE, PackageManager.GET_META_DATA,
            )
            info.metaData?.getString(IGNORE_GMS_USER_SET) == "true"
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            null
        }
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

// 只缓存成功解析的非空值；null 表示这次查不到，下次重新查，避免把瞬时失败写死。
internal class Cached<T : Any>(private val lookup: () -> T?) {
    @Volatile private var value: T? = null

    fun get(): T? {
        value?.let { return it }
        val resolved = lookup() ?: return null
        value = resolved
        return resolved
    }

    fun invalidate() {
        value = null
    }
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
