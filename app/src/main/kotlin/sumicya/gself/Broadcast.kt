package sumicya.gself

import android.content.Intent
import android.os.Binder
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private const val AMS = "com.android.server.am.ActivityManagerService"
private const val BROADCAST_CONTROLLER = "com.android.server.am.BroadcastController"
private const val EXTRA_RESTRICT_ENABLE = "restrict_enable"

private val wakeGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)
private const val BROADCAST_LOG_LIMIT = 20
private val broadcastLog = FirstN(BROADCAST_LOG_LIMIT)
private val firstWakeLogged = AtomicBoolean()
private val activeIntents = WeakIdentityMap<Intent, Boolean>()

// 上游 ByteJuno/fcmfix-coloros@09d7341（BroadcastFix.java）在 Android 16/17 上的做法：
// 1) 先挂 Binder 入口 broadcastIntentWithFeature——Intent 进入 locked 前会被校验并可能被复制，
//    只在 locked 里加的 FLAG_INCLUDE_STOPPED_PACKAGES 会随复制丢掉；
// 2) locked 侧同时挂 broadcastIntentLocked 与 broadcastIntentLockedTraced（Android 15+ 把方法体搬进后者）；
// 3) ColorOS 17 的 AOT services.jar 会把短包装方法内联进调用方，只挂不触发，必须先把调用方去优化。
private val BROADCAST_CLASSES = listOf(AMS, BROADCAST_CONTROLLER)

internal fun HookRuntime.installBroadcastHooks() {
    val plan = broadcastPlan(BROADCAST_CLASSES.mapNotNull { optionalType(it) })
    check(plan.targets.isNotEmpty()) { "AMS/BroadcastController 可识别的广播入口为空" }
    installBroadcastTargets(plan.targets)
    val deoptimized = plan.callers.count { deoptimize(it) }
    bootLog(api, "广播 Hook：entry=${plan.entryCount}，locked=${plan.lockedCount}，去优化 $deoptimized 个调用方")
}

private fun HookRuntime.installBroadcastTargets(targets: Map<Method, BroadcastTarget>) {
    for ((method, target) in targets) {
        val (intentIndex, stage) = target
        hook(method) { chain ->
            val args = chain.args
            val intent = args.getOrNull(intentIndex) as? Intent ?: return@hook chain.proceed()
            val action = intent.action ?: return@hook chain.proceed()
            val isPush = Push.isPush(action)
            val isRestriction = !isPush && action == GOOGLE_RESTRICT_CHANGE_ACTION
            if (!isPush && !isRestriction) return@hook chain.proceed()

            val pushTarget = if (isPush) Push.targetOf(intent) else null
            val rawUid = callerUidOf(args)
            val callerUid = if (rawUid >= 0) rawUid else Binder.getCallingUid()
            val decision = decideBroadcast(
                action = action,
                intentTarget = pushTarget,
                callerUid = callerUid,
                gmsAppId = if (isPush) PackageFacts.gmsAppId() else -1,
                batteryUid = if (isRestriction) PackageFacts.batteryUid() else -1,
                restrictEnabled = isRestriction && intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false),
            )

            // 同一进程内两个阶段共用日志配额。
            if (broadcastLog.allow()) {
                val verdict = when (decision) {
                    is BroadcastDecision.AllowFcm -> "放行 FCM"
                    BroadcastDecision.ClearGoogleRestriction -> "清除 Google 限制"
                    BroadcastDecision.Ignore -> "忽略"
                }
                bootLog(api, "广播判定[$stage]：$action -> $verdict（target=$pushTarget，uid=$callerUid）")
            }

            if (decision == BroadcastDecision.Ignore) return@hook chain.proceed()

            val first = claimActiveIntent(activeIntents, intent)
            try {
                if (first) {
                    if (decision is BroadcastDecision.AllowFcm) {
                        grantFcmDelivery(api, decision.packageName, decision.action, intent)
                    } else {
                        clearGoogleRestriction(intent)
                    }
                }
                chain.proceed()
            } finally {
                if (first) releaseActiveIntent(activeIntents, intent)
            }
        }
    }
}

// FCM 放行执行层：补 FLAG_INCLUDE_STOPPED_PACKAGES、触发 Oplus 解冻、记首次与限流事件；
// 判定层见 decideBroadcast。只有判定放行后才进这里，不在每条广播的判据路径上。
private fun grantFcmDelivery(api: XposedInterface, packageName: String, action: String?, intent: Intent) {
    if (Push.needsFlag(action, intent.flags)) intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
    OplusRuntime.unfreeze(packageName)
    openFcmDeliveryWindow(packageName)
    if (firstWakeLogged.compareAndSet(false, true)) bootLog(api, "FCM 首次放行：$packageName（$action）")
    if (wakeGate.hit() > 0) eventLog("FCM wake：$packageName（$action）")
}

private fun clearGoogleRestriction(intent: Intent) {
    intent.putExtra(EXTRA_RESTRICT_ENABLE, false)
    eventLog("ColorOS Google 限制广播已清除")
}
