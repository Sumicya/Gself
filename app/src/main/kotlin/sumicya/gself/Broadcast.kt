package sumicya.gself

import android.content.Intent
import android.os.Binder
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private const val AMS = "com.android.server.am.ActivityManagerService"
private const val BROADCAST_CONTROLLER = "com.android.server.am.BroadcastController"
private const val EXTRA_RESTRICT_ENABLE = "restrict_enable"

// Android 16/17 在进入 broadcastIntentLocked 前会校验并可能克隆 Intent，flag 必须在 Binder 入口加；
// Android 15+ 又把主体移到 broadcastIntentLockedTraced，所以三处都要挂，并反优化调用链。
private val BROADCAST_ENTRY_METHODS = listOf("broadcastIntentWithFeature")
private val BROADCAST_LOCKED_METHODS = listOf("broadcastIntentLocked", "broadcastIntentLockedTraced")
private val BROADCAST_CALLER_METHODS = setOf(
    "broadcastIntentWithFeature", "broadcastIntentInPackage",
    "broadcastIntentLocked", "broadcastIntentLockedTraced",
)

private val wakeGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)
private val firstWakeLogged = AtomicBoolean()
private val activeIntents = WeakIdentityMap<Intent, Boolean>()

internal fun HookRuntime.installBroadcastHooks() {
    val targets = LinkedHashMap<Method, BroadcastTarget>()
    for (className in listOf(AMS, BROADCAST_CONTROLLER)) {
        val owner = runCatchingNonFatal { type(className) }.getOrNull() ?: continue
        for (name in BROADCAST_ENTRY_METHODS) collectBroadcastTargets(owner, name, targets)
    }
    for (className in listOf(BROADCAST_CONTROLLER, AMS)) {
        val owner = runCatchingNonFatal { type(className) }.getOrNull() ?: continue
        for (name in BROADCAST_LOCKED_METHODS) collectBroadcastTargets(owner, name, targets)
    }
    requireBroadcastHookCount(targets.size)
    installBroadcastTargets(targets)
    val deoptimized = deoptimizeBroadcastCallers()
    bootLog(api, "广播入口：${targets.size} 个方法（entry+locked/traced），反优化 $deoptimized 个")
}

private fun HookRuntime.collectBroadcastTargets(
    owner: Class<*>,
    name: String,
    out: LinkedHashMap<Method, BroadcastTarget>,
) {
    for (target in methods(owner, name)) {
        val intentIndex = intentParameterIndex(target.parameterTypes, parameterNames(target)) ?: continue
        val processIndex = target.parameterTypes.indexOfFirst { it.name == PROCESS_RECORD }.takeIf { it >= 0 }
        out.putIfAbsent(target, BroadcastTarget(intentIndex, processIndex))
    }
}

// AOT 编译会把短包装方法内联进调用方，钩子永远不触发；只反优化广播链，别扩大到 Binder stub。
private fun HookRuntime.deoptimizeBroadcastCallers(): Int {
    var count = 0
    for (className in listOf(AMS, BROADCAST_CONTROLLER)) {
        val owner = runCatchingNonFatal { type(className) }.getOrNull() ?: continue
        for (method in owner.declaredMethods) {
            if (method.name in BROADCAST_CALLER_METHODS && api.deoptimize(method)) count++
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
        val decision = if (intent == null || (!isPush && !isRestriction)) {
            BroadcastDecision.Ignore
        } else {
            val callerUid = broadcastCallerUid(chain.args, target)
            decideBroadcast(
                action = action,
                intentTarget = if (isPush) Push.targetOf(intent) else null,
                callerUid = callerUid ?: -1,
                gmsAppId = if (isPush) PackageFacts.gmsAppId() else -1,
                batteryUid = if (isRestriction) PackageFacts.batteryUid() else -1,
                restrictEnabled = isRestriction && intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false),
            )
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
