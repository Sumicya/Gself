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
private val ENTRY_NAMES = listOf("broadcastIntentWithFeature", "broadcastIntent")
private val LOCKED_NAMES = listOf("broadcastIntentLocked", "broadcastIntentLockedTraced")
private val CALLER_NAMES = setOf("broadcastIntentWithFeature", "broadcastIntentInPackage", "broadcastIntentLocked")

internal fun HookRuntime.installBroadcastHooks() {
    val entry = collectTargets(ENTRY_NAMES, "entry")
    val locked = collectTargets(LOCKED_NAMES, "locked")
    requireBroadcastHookCount(entry.size + locked.size)
    if (entry.isNotEmpty()) installBroadcastTargets(entry)
    if (locked.isNotEmpty()) installBroadcastTargets(locked)
    val deoptimized = deoptimizeBroadcastCallers()
    bootLog(api, "广播 Hook：entry=${entry.size}，locked=${locked.size}，去优化 $deoptimized 个调用方")
}

private fun HookRuntime.collectTargets(
    names: List<String>,
    stage: String,
): LinkedHashMap<Method, BroadcastTarget> {
    val result = LinkedHashMap<Method, BroadcastTarget>()
    for (className in listOf(AMS, BROADCAST_CONTROLLER)) {
        val owner = runCatchingNonFatal { type(className) }.getOrNull() ?: continue
        for (name in names) {
            val candidates = runCatchingNonFatal { methods(owner, name) }.getOrDefault(emptyList())
            for (target in candidates) {
                if (result.containsKey(target)) continue
                val intentIndex = intentParameterIndex(target.parameterTypes, parameterNames(target)) ?: continue
                val processIndex = target.parameterTypes.indexOfFirst {
                    it.name == PROCESS_RECORD
                }.takeIf { it >= 0 }
                result[target] = BroadcastTarget(intentIndex, processIndex, stage)
            }
        }
    }
    return result
}

private fun HookRuntime.deoptimizeBroadcastCallers(): Int {
    var count = 0
    for (className in listOf(AMS, BROADCAST_CONTROLLER)) {
        val owner = runCatchingNonFatal { type(className) }.getOrNull() ?: continue
        val declared = runCatchingNonFatal { owner.declaredMethods.toList() }.getOrDefault(emptyList())
        for (method in declared) {
            if (method.name in CALLER_NAMES && deoptimize(method)) count++
        }
    }
    return count
}

private fun HookRuntime.installBroadcastTargets(
    targets: LinkedHashMap<Method, BroadcastTarget>,
) {
    hookAll(targets.keys) { executable, chain ->
        val target = targets[executable as Method]!!
        val intent = chain.args.getOrNull(target.intentIndex) as? Intent
        val action = intent?.action
        val isPush = Push.isPush(action)
        val isRestriction = action == GOOGLE_RESTRICT_CHANGE_ACTION
        val callerUid = if (isPush || isRestriction) {
            broadcastCallerUid(chain.args, target) ?: -1
        } else {
            -1
        }
        val decision = if (intent == null || (!isPush && !isRestriction)) {
            BroadcastDecision.Ignore
        } else {
            decideBroadcast(
                action = action,
                intentTarget = if (isPush) Push.targetOf(intent) else null,
                callerUid = callerUid,
                gmsAppId = if (isPush) PackageFacts.gmsAppId() else -1,
                batteryUid = if (isRestriction) PackageFacts.batteryUid() else -1,
                restrictEnabled = isRestriction && intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false),
            )
        }

        // 只看推送与 ColorOS 限制广播：每条最多 20 行，够判断「判成了什么」，
        // 不必再靠猜是 Hook 没命中、uid 判据没过，还是目标包名为空。
        if ((isPush || isRestriction) && broadcastLog.allow()) {
            val verdict = when (decision) {
                is BroadcastDecision.AllowFcm -> "放行 FCM"
                BroadcastDecision.ClearGoogleRestriction -> "清除 Google 限制"
                BroadcastDecision.Ignore -> "忽略"
            }
            bootLog(api, "广播判定[${target.stage}]：$action -> $verdict（target=${intent?.let(Push::targetOf)}，uid=$callerUid）")
        }

        if (decision == BroadcastDecision.Ignore) {
            chain.proceed()
        } else {
            val first = claimActiveIntent(activeIntents, intent!!)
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

// locked/traced 可能在 handler 线程执行，Binder.getCallingUid() 已不是发送方；
// 优先从 callerApp/BroadcastRecord 取，取不到才回退 Binder。
private fun HookRuntime.broadcastCallerUid(args: List<Any?>, target: BroadcastTarget): Int? {
    if (target.processIndex != null) {
        args.getOrNull(target.processIndex)?.let { intValue(it, "uid")?.let { uid -> return uid } }
    }
    for (arg in args) {
        if (arg == null || arg.javaClass.name != BROADCAST_RECORD) continue
        value(arg, "callerApp")?.let { caller -> intValue(caller, "uid")?.let { uid -> return uid } }
        intValue(arg, "callingUid")?.let { uid -> return uid }
    }
    return Binder.getCallingUid()
}
