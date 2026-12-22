package sumicya.gself

import android.service.notification.NotificationListenerService

internal fun shouldKeepNotification(reason: Int): Boolean =
    reason == NotificationListenerService.REASON_PACKAGE_CHANGED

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
