package sumicya.gself

import android.service.notification.NotificationListenerService

private val keepGate = LogGate(KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)

/**
 * 忽略「包发生变化」这一类整包取消。
 *
 * AOSP 会在包移除/禁用时以 `REASON_PACKAGE_CHANGED`（值 5）取消该包全部通知
 * （`NotificationManagerService.java` 的 `mPackageIntentReceiver`）。本 hook 故意偏离原生：
 * 换来 ROM 的「包变化」清理不再抹掉推送通知；代价是卸载/禁用后通知可能短暂残留（等用户手动清除、
 * 渠道删除或用户切换）。不在 hook 内回调 PackageManager 区分「该清/不该清」：调用方线程可能
 * 已持通知锁，回调 PM 有锁序反转风险。
 *
 * 真机数据（2026-12-07，139，103.8 分钟，31 次命中）：全部是 ColorOS 的 10020，
 * reason=5 一次都没有；被拦的全是正常在用的应用，属于误拦。范围因此收窄到只剩 reason=5。
 */
fun Hook.notificationFixes() {
    install("cancelAllNotificationsInt") {
        val nms = classOf("com.android.server.notification.NotificationManagerService")
        val target = find(nms, "cancelAllNotificationsInt")
        // 参数名若被 ROM 保留就优先按 reason 定位；被混淆/剥除时按 AOSP 签名取最后一个 int。
        // 索引在启动期计算，回调热路径只做一次 args[index]，不反射、不扫描参数。
        val reasonIndex = notificationReasonIndex(
            target.parameterTypes,
            target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray(),
        ) ?: throw NoSuchMethodError("cancelAllNotificationsInt has no int reason parameter")
        hook(target) { chain ->
            val args = chain.args
            val hit = args.getOrNull(reasonIndex) as? Int ?: return@hook chain.proceed()
            if (hit !in BLOCKED_REASONS) return@hook chain.proceed()
            val pkg = args.firstOrNull { it is String } as? String
            val n = keepGate.hit()
            if (n > 0) {
                val msg = if (n <= KEEP_LOG_LIMIT) {
                    "keep notification: $pkg（reason=$hit）第 $n 次"
                } else {
                    "keep notification: 累计 ${keepGate.total()} 次，最近 $pkg（reason=$hit）"
                }
                traceOnBoot(api, msg)
            }
            null
        }
    }
}

/**
 * cancelAllNotificationsInt 的 reason 位于参数尾部的 int 槽。
 * 优先用可用的参数名；Android/ROM 去掉参数名时退回最后一个 int 槽。
 */
internal fun notificationReasonIndex(
    parameterTypes: Array<Class<*>>,
    parameterNames: Array<String?>,
): Int? {
    val intType = Int::class.javaPrimitiveType
    return parameterTypes.indices.lastOrNull {
        parameterTypes[it] == intType && parameterNames.getOrNull(it) == "reason"
    } ?: parameterTypes.indices.lastOrNull { parameterTypes[it] == intType }
}

/**
 * 只拦 AOSP 的 REASON_PACKAGE_CHANGED（5）。10020/10021 是 ColorOS 自造值，
 * 实测命中全是活着的应用（误拦），且拦截速率 0.30 次/分远低于通知 post 速率，不能归因为唤醒来源。
 */
private val BLOCKED_REASONS = setOf(NotificationListenerService.REASON_PACKAGE_CHANGED)
