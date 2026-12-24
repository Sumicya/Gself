package sumicya.gself

import android.service.notification.NotificationListenerService

// ColorOS 15/16 自动清理通知使用的私有 reason，kooritea/fcmfix 的 KeepNotification 同样保留。
private const val REASON_COS_AUTO_CLEAN = 10020
private const val REASON_COS_AUTO_CLEAN_ALT = 10021

internal fun shouldKeepNotification(reason: Int): Boolean =
    reason == NotificationListenerService.REASON_PACKAGE_CHANGED ||
        reason == REASON_COS_AUTO_CLEAN ||
        reason == REASON_COS_AUTO_CLEAN_ALT

internal fun notificationReasonIndex(
    parameterTypes: Array<out Class<*>>, parameterNames: Array<String?>,
): Int? {
    val intType = Int::class.javaPrimitiveType
    return parameterTypes.indices.singleOrNull {
        parameterTypes[it] == intType && parameterNames.getOrNull(it) == "reason"
    } ?: parameterTypes.indices.lastOrNull { parameterTypes[it] == intType }
}

internal fun notificationPackageIndex(parameterTypes: Array<out Class<*>>): Int? =
    parameterTypes.indices.firstOrNull { parameterTypes[it] == String::class.java }
