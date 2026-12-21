package sumicya.gself

import android.content.Intent

// Android 每个用户占 100000 个 appId；Push 与 Oplus 的 uid 判据共用这一处定义。
internal const val ANDROID_USER_RANGE = 100_000
internal const val GOOGLE_RESTRICT_CHANGE_ACTION = "oplus.intent.action.google_restrict_change"

object Push {
    fun isPush(action: String?): Boolean =
        action != null && (action.contains("c2dm") || action.contains("firebase"))

    fun targetPackage(componentPackage: String?, intentPackage: String?): String? {
        val component = componentPackage?.takeIf(String::isNotEmpty)
        val declared = intentPackage?.takeIf(String::isNotEmpty)
        if (component != null && declared != null && component != declared) return null
        return component ?: declared
    }

    fun targetOf(intent: Intent?): String? =
        intent?.let { targetPackage(it.component?.packageName, it.getPackage()) }

    fun needsFlag(action: String?, flags: Int): Boolean =
        isPush(action) && (flags and Intent.FLAG_INCLUDE_STOPPED_PACKAGES) == 0

    fun isTrustedGmsUid(uid: Int, gmsAppId: Int): Boolean =
        uid >= 0 && gmsAppId >= 0 && gmsAppId < ANDROID_USER_RANGE &&
            uid % ANDROID_USER_RANGE == gmsAppId

    fun isTrustedFcm(
        callerUid: Int,
        gmsAppId: Int,
        action: String?,
        targetPackage: String?,
    ): Boolean =
        callerUid >= 0 && isPush(action) && !targetPackage.isNullOrEmpty() &&
            isTrustedGmsUid(callerUid, gmsAppId)

    fun shouldBypassProxy(
        callerUid: Int,
        gmsAppId: Int,
        action: String?,
        intentTarget: String?,
        proxyTarget: String?,
    ): Boolean =
        isTrustedFcm(callerUid, gmsAppId, action, intentTarget) &&
            !proxyTarget.isNullOrEmpty() && intentTarget == proxyTarget

    fun shouldClearGoogleRestriction(
        callerUid: Int,
        batteryUid: Int,
        action: String?,
        enabled: Boolean,
    ): Boolean =
        callerUid >= 0 && batteryUid >= 0 && callerUid == batteryUid &&
            action == GOOGLE_RESTRICT_CHANGE_ACTION && enabled
}
