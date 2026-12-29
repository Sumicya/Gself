package sumicya.gself

import java.util.concurrent.ConcurrentHashMap

internal const val FCM_DELIVERY_WINDOW_MS = 30_000L

// 放行一条可信 FCM 后开一个短窗口：目标应用收到广播后会自己 bind FirebaseMessagingService，
// 这次调用方是目标应用本身（不是 GMS），会被 ColorOS 的自启动/可疑名单/网络闸门拦下。
// 窗口只对「同一目标应用的自绑定」放行，避免把任意后台自启也一起放开。
internal class DeliveryWindow(private val durationMs: Long) {
    private val expiryByUid = ConcurrentHashMap<Int, Long>()

    fun begin(uid: Int, now: Long) {
        if (uid >= 0) expiryByUid[uid] = now + durationMs
    }

    fun isActive(uid: Int, now: Long): Boolean {
        val expiry = expiryByUid[uid] ?: return false
        if (now >= expiry) {
            expiryByUid.remove(uid, expiry)
            return false
        }
        return true
    }
}

internal val fcmDeliveryWindow = DeliveryWindow(FCM_DELIVERY_WINDOW_MS)

internal fun openFcmDeliveryWindow(packageName: String, now: Long = android.os.SystemClock.elapsedRealtime()) {
    PackageFacts.packageUid(packageName)?.let { fcmDeliveryWindow.begin(it, now) }
}

// 服务闸门判据：可信 GMS 投递，或目标应用在投递窗口内自绑定自己的 FirebaseMessagingService。
internal fun shouldAllowFcmService(
    action: String?,
    callerUid: Int,
    targetUid: Int,
    gmsAppId: Int,
    intentTarget: String?,
    windowActive: Boolean,
): Boolean = when {
    !Push.isPush(action) -> false
    Push.isTrustedFcm(callerUid, gmsAppId, action, intentTarget) -> true
    else -> targetUid >= 0 && callerUid == targetUid && windowActive
}
