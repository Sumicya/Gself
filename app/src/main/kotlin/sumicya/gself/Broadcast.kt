package sumicya.gself

import android.content.Intent
import android.os.Binder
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
private val ENTRY_NAMES = listOf("broadcastIntentWithFeature", "broadcastIntent")
private val LOCKED_NAMES = listOf("broadcastIntentLocked", "broadcastIntentLockedTraced")
private val CALLER_NAMES = setOf("broadcastIntentWithFeature", "broadcastIntentInPackage", "broadcastIntentLocked")

internal fun HookRuntime.installBroadcastHooks() {
    val owners = BROADCAST_CLASSES.mapNotNull { optionalType(it) }
    val targets = LinkedHashMap<Method, BroadcastTarget>()
    val entryCount = collectTargets(owners, ENTRY_NAMES, "entry", targets)
    val lockedCount = collectTargets(owners, LOCKED_NAMES, "locked", targets)
    check(targets.isNotEmpty()) { "AMS/BroadcastController 可识别的广播入口为空" }
    installBroadcastTargets(targets)
    val deoptimized = deoptimizeBroadcastCallers(owners)
    bootLog(api, "广播 Hook：entry=$entryCount，locked=$lockedCount，去优化 $deoptimized 个调用方")
}

private fun HookRuntime.collectTargets(
    owners: List<Class<*>>,
    names: List<String>,
    stage: String,
    result: LinkedHashMap<Method, BroadcastTarget>,
): Int {
    var added = 0
    for (owner in owners) {
        for (name in names) {
            val candidates = runCatchingNonFatal { methods(owner, name) }.getOrDefault(emptyList())
            for (target in candidates) {
                if (result.containsKey(target)) continue
                val intentIndex = intentParameterIndex(target.parameterTypes, parameterNames(target)) ?: continue
                result[target] = BroadcastTarget(intentIndex, stage)
                added++
            }
        }
    }
    return added
}

private fun HookRuntime.deoptimizeBroadcastCallers(owners: List<Class<*>>): Int {
    var count = 0
    for (owner in owners) {
        val declared = runCatchingNonFatal { owner.declaredMethods.toList() }.getOrDefault(emptyList())
        for (method in declared) {
            if (method.name in CALLER_NAMES && deoptimize(method)) count++
        }
    }
    return count
}

private fun HookRuntime.installBroadcastTargets(targets: LinkedHashMap<Method, BroadcastTarget>) = transaction {
    for ((method, target) in targets) {
        val intentIndex = target.intentIndex
        val stage = target.stage
        hook(method) { chain ->
            val args = chain.args
            val intent = args.getOrNull(intentIndex) as? Intent ?: return@hook chain.proceed()
            val action = intent.action ?: return@hook chain.proceed()
            val isPush = Push.isPush(action)
            val isRestriction = !isPush && action == GOOGLE_RESTRICT_CHANGE_ACTION
            if (!isPush && !isRestriction) return@hook chain.proceed()

            val pushTarget = if (isPush) Push.targetOf(intent) else null
            val rawUid = callerUidOf(this@installBroadcastTargets, args)
            val callerUid = if (rawUid >= 0) rawUid else Binder.getCallingUid()
            val decision = decideBroadcast(
                action = action,
                intentTarget = pushTarget,
                callerUid = callerUid,
                gmsAppId = if (isPush) PackageFacts.gmsAppId() else -1,
                batteryUid = if (isRestriction) PackageFacts.batteryUid() else -1,
                restrictEnabled = isRestriction && intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false),
            )

            // 只看推送与 ColorOS 限制广播：每条最多 20 行，够判断「判成了什么」，
            // 不必再靠猜是 Hook 没命中、uid 判据没过，还是目标包名为空。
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
                    when (decision) {
                        is BroadcastDecision.AllowFcm -> {
                            val packageName = decision.packageName
                            if (Push.needsFlag(decision.action, intent.flags)) {
                                intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                            }
                            OplusRuntime.unfreeze(packageName)
                            if (firstWakeLogged.compareAndSet(false, true)) {
                                bootLog(api, "FCM 首次放行：$packageName（$action）")
                            }
                            if (wakeGate.hit() > 0) {
                                eventLog("FCM wake：$packageName（$action）")
                            }
                        }
                        BroadcastDecision.ClearGoogleRestriction -> {
                            intent.putExtra(EXTRA_RESTRICT_ENABLE, false)
                            eventLog("ColorOS Google 限制广播已清除")
                        }
                        BroadcastDecision.Ignore -> Unit
                    }
                }
                chain.proceed()
            } finally {
                if (first) releaseActiveIntent(activeIntents, intent)
            }
        }
    }
}
