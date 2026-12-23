package sumicya.gself

import android.content.Intent
import android.os.Binder
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

private const val AMS = "com.android.server.am.ActivityManagerService"
private const val BROADCAST_CONTROLLER = "com.android.server.am.BroadcastController"
private const val EXTRA_RESTRICT_ENABLE = "restrict_enable"

private val wakeGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)
private val firstWakeLogged = AtomicBoolean()
private val activeIntents = WeakHashMap<Intent, Boolean>()

internal fun HookRuntime.installBroadcastHooks(fcmFixPresent: Boolean = false) {
    val controller = runCatchingNonFatal { type(BROADCAST_CONTROLLER) }.getOrNull()
    val controllerTargets = controller?.let {
        findBroadcastTargets(methods(it, "broadcastIntentLocked"), requireProcessRecord = true)
    } ?: LinkedHashMap()

    val selected = if (controllerTargets.isNotEmpty()) {
        try {
            installBroadcastTargets(controllerTargets, fcmFixPresent)
            "BroadcastController" to controllerTargets.size
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            bootError(api, "BroadcastController 挂载，回退 AMS", error)
            installAmsFallback(fcmFixPresent)
        }
    } else {
        installAmsFallback(fcmFixPresent)
    }
    bootLog(api, "广播入口：${selected.first}，已挂载 ${selected.second} 个方法")
}

private fun HookRuntime.installAmsFallback(fcmFixPresent: Boolean): Pair<String, Int> {
    val ams = type(AMS)
    val publicTargets = findBroadcastTargets(
        methods(ams, "broadcastIntent") + methods(ams, "broadcastIntentWithFeature"),
        requireProcessRecord = false,
    )
    val fallback = if (publicTargets.isNotEmpty()) {
        "AMS Binder" to publicTargets
    } else {
        "AMS locked fallback" to findBroadcastTargets(
            methods(ams, "broadcastIntentLocked"),
            requireProcessRecord = true,
        )
    }
    requireBroadcastHookCount(fallback.second.size)
    installBroadcastTargets(fallback.second, fcmFixPresent)
    return fallback.first to fallback.second.size
}

private fun HookRuntime.installBroadcastTargets(
    targets: LinkedHashMap<Method, BroadcastTarget>,
    fcmFixPresent: Boolean,
) {
    hookAll(targets.keys) { executable, chain ->
        val target = targets[executable as Method]!!
        val intent = chain.args.getOrNull(target.intentIndex) as? Intent
        val action = intent?.action
        val isPush = Push.isPush(action)
        val isRestriction = action == GOOGLE_RESTRICT_CHANGE_ACTION
        val decision = if (intent == null || (!isPush && !isRestriction)) {
            BroadcastDecision.Ignore
        } else if (isPush && fcmFixPresent) {
            BroadcastDecision.Ignore
        } else {
            val callerUid = if (target.processIndex != null) {
                chain.args.getOrNull(target.processIndex)?.let { intValue(it, "uid") }
            } else {
                Binder.getCallingUid()
            }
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

private fun HookRuntime.findBroadcastTargets(
    candidates: List<Method>,
    requireProcessRecord: Boolean,
): LinkedHashMap<Method, BroadcastTarget> {
    val result = LinkedHashMap<Method, BroadcastTarget>()
    for (target in candidates) {
        val intentIndex = intentParameterIndex(target.parameterTypes, parameterNames(target)) ?: continue
        val processIndex = target.parameterTypes.indexOfFirst {
            it.name == PROCESS_RECORD
        }.takeIf { it >= 0 }
        if (requireProcessRecord && processIndex == null) continue
        result[target] = BroadcastTarget(intentIndex, processIndex)
    }
    return result
}
