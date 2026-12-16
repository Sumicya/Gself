package sumicya.gself

import android.service.notification.NotificationListenerService

private val keepGate = LogGate(KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)

internal fun HookRuntime.installNotificationHook() {
    val nms = type("com.android.server.notification.NotificationManagerService")
    val candidates = methods(nms, "cancelAllNotificationsInt") { method ->
        method.parameterTypes.lastOrNull() == Int::class.javaPrimitiveType &&
            method.parameterTypes.any { it == String::class.java }
    }
    check(candidates.isNotEmpty()) { "cancelAllNotificationsInt 未找到有效签名" }
    val maxParameters = candidates.maxOf { it.parameterCount }
    val targets = candidates.filter { it.parameterCount == maxParameters }
    check(targets.size == 1) { "cancelAllNotificationsInt 存在同长度重载，拒绝猜测" }
    val target = targets.single()
    val reasonIndex = notificationReasonIndex(
        target.parameterTypes,
        target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray(),
    ) ?: error("cancelAllNotificationsInt 缺少 reason 参数")
    val packageIndex = notificationPackageIndex(target.parameterTypes)
        ?: error("cancelAllNotificationsInt 缺少 package 参数")

    hook(target) { chain ->
        val args = chain.args
        val reason = args.getOrNull(reasonIndex) as? Int
        if (reason != NotificationListenerService.REASON_PACKAGE_CHANGED) {
            chain.proceed()
        } else {
            val packageName = args.getOrNull(packageIndex) as? String
            OplusRuntime.invalidatePackageUid(packageName)
            val n = keepGate.hit()
            if (n > 0) {
                val message = "keep notification：$packageName（累计 ${keepGate.total()} 次）"
                eventLog(message)
                bootLog(api, message)
            }
            null
        }
    }
}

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
