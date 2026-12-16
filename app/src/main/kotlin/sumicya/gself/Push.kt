package sumicya.gself

import android.content.Intent

object Push {
    fun isPush(action: String?): Boolean =
        action != null && (action.contains("c2dm") || action.contains("firebase"))

    fun targetOf(intent: Intent?): String? {
        if (intent == null) return null
        val componentPackage = intent.component?.packageName
        val packageName = intent.getPackage()
        if (componentPackage != null && packageName != null && componentPackage != packageName) return null
        return (componentPackage ?: packageName)?.takeIf(String::isNotEmpty)
    }

    fun needsFlag(action: String?, flags: Int): Boolean =
        isPush(action) && (flags and Intent.FLAG_INCLUDE_STOPPED_PACKAGES) == 0

    fun isTrustedGmsUid(uid: Int, gmsAppId: Int): Boolean =
        uid >= 0 && gmsAppId >= 0 && uid % 100_000 == gmsAppId
}
