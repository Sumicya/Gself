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
        hook(find(nms, "cancelAllNotificationsInt")) { chain ->
            // reason 按值认，不按下标：ROM 签名里 pkg/reason 位置会漂移，reason=5 是唯一稳定判据。
            // 代价是别的 int 参数恰好等于 5 时会误拦一次取消（只影响「通知没被清掉」）。
            var reason: Int? = null
            var pkg: String? = null
            val args = chain.args
            var i = 0
            while (i < args.size) {
                when (val arg = args[i]) {
                    is Int -> if (reason == null && arg in BLOCKED_REASONS) reason = arg
                    is String -> if (pkg == null) pkg = arg
                }
                i++
            }
            val hit = reason ?: return@hook chain.proceed()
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
 * 只拦 AOSP 的 REASON_PACKAGE_CHANGED（5）。10020/10021 是 ColorOS 自造值，
 * 实测命中全是活着的应用（误拦），且拦截速率 0.30 次/分远低于通知 post 速率，不能归因为唤醒来源。
 */
private val BLOCKED_REASONS = setOf(NotificationListenerService.REASON_PACKAGE_CHANGED)
