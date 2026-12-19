package sumicya.gself

import android.content.Intent
import android.os.Binder
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

private const val AMS = "com.android.server.am.ActivityManagerService"
private const val BROADCAST_CONTROLLER = "com.android.server.am.BroadcastController"
private const val EXTRA_RESTRICT_ENABLE = "restrict_enable"

private data class BroadcastTarget(val intentIndex: Int, val processIndex: Int?)

private val wakeGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)
private val firstWakeLogged = AtomicBoolean()
private val activeIntents = WeakHashMap<Intent, Boolean>()

internal fun HookRuntime.installBroadcastHooks() {
    fun installTargets(targets: LinkedHashMap<Method, BroadcastTarget>) {
        hookAll(targets.keys) { executable, chain ->
            val target = targets[executable as Method]!!
            val intent = chain.args.getOrNull(target.intentIndex) as? Intent
            val action = intent?.action
            val isPushAction = Push.isPush(action)
            val isRestrictionAction = action == GOOGLE_RESTRICT_CHANGE_ACTION
            if (intent == null || (!isPushAction && !isRestrictionAction)) {
                chain.proceed()
            } else {
                val callerUid = if (target.processIndex != null) {
                    val caller = chain.args.getOrNull(target.processIndex)
                    caller?.let { runCatching { field(it.javaClass, "uid").getInt(it) }.getOrNull() }
                } else {
                    Binder.getCallingUid()
                }
                val intentTarget = if (isPushAction) Push.targetOf(intent) else null
                val trustedFcm = isPushAction && Push.isTrustedFcm(
                    callerUid ?: -1, OplusRuntime.gmsAppId(), action, intentTarget,
                )
                val trustedBattery = isRestrictionAction && Push.shouldClearGoogleRestriction(
                    callerUid ?: -1, OplusRuntime.batteryUid(), action,
                    intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false),
                )
                val first = (trustedFcm || trustedBattery) && claimActiveIntent(activeIntents, intent)
                try {
                    if (first) {
                        if (trustedFcm) {
                            val packageName = intentTarget!!
                            if (Push.needsFlag(action, intent.flags)) {
                                intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                            }
                            OplusRuntime.unfreeze(packageName)
                            if (firstWakeLogged.compareAndSet(false, true)) {
                                bootLog(api, "FCM 首次放行：$packageName（$action）")
                            }
                            if (wakeGate.hit() > 0) eventLog("FCM wake：$packageName（$action）")
                        } else {
                            intent.putExtra(EXTRA_RESTRICT_ENABLE, false)
                            eventLog("ColorOS Google 限制广播已清除")
                        }
                    }
                    chain.proceed()
                } finally {
                    if (first) releaseActiveIntent(activeIntents, intent)
                }
            }
        }
    }

    fun amsFallback(): Pair<String, LinkedHashMap<Method, BroadcastTarget>> {
        val ams = type(AMS)
        val publicTargets = findBroadcastTargets(
            methods(ams, "broadcastIntent") + methods(ams, "broadcastIntentWithFeature"),
            requireProcessRecord = false,
        )
        if (publicTargets.isNotEmpty()) return "AMS Binder" to publicTargets
        return "AMS locked fallback" to findBroadcastTargets(
            methods(ams, "broadcastIntentLocked"),
            requireProcessRecord = true,
        )
    }

    val controller = runCatching { type(BROADCAST_CONTROLLER) }.getOrNull()
    val controllerTargets = controller?.let {
        findBroadcastTargets(methods(it, "broadcastIntentLocked"), requireProcessRecord = true)
    } ?: LinkedHashMap()

    val selected = if (controllerTargets.isNotEmpty()) {
        try {
            installTargets(controllerTargets)
            "BroadcastController" to controllerTargets.size
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            bootError(api, "BroadcastController 挂载，回退 AMS", error)
            val fallback = amsFallback()
            requireBroadcastHookCount(fallback.second.size)
            installTargets(fallback.second)
            fallback.first to fallback.second.size
        }
    } else {
        val fallback = amsFallback()
        requireBroadcastHookCount(fallback.second.size)
        installTargets(fallback.second)
        fallback.first to fallback.second.size
    }
    bootLog(api, "广播入口：${selected.first}，已挂载 ${selected.second} 个方法")
}

private fun findBroadcastTargets(
    methods: List<Method>,
    requireProcessRecord: Boolean,
): LinkedHashMap<Method, BroadcastTarget> {
    val result = LinkedHashMap<Method, BroadcastTarget>()
    for (target in methods) {
        val names = target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()
        val intentIndex = intentParameterIndex(target.parameterTypes, names) ?: continue
        val processIndex = target.parameterTypes.indexOfFirst {
            it.name == "com.android.server.am.ProcessRecord"
        }.takeIf { it >= 0 }
        if (requireProcessRecord && processIndex == null) continue
        result[target] = BroadcastTarget(intentIndex, processIndex)
    }
    return result
}

internal fun <T : Any> claimActiveIntent(active: MutableMap<T, Boolean>, intent: T): Boolean =
    synchronized(active) {
        if (active.containsKey(intent)) false else {
            active[intent] = true
            true
        }
    }

internal fun <T : Any> releaseActiveIntent(active: MutableMap<T, Boolean>, intent: T) {
    synchronized(active) { active.remove(intent) }
}

internal fun requireBroadcastHookCount(count: Int): Int {
    check(count > 0) { "AMS/BroadcastController 没有可识别的广播入口" }
    return count
}

internal fun trustedFcmArguments(runtime: HookRuntime, args: List<Any?>): Boolean {
    var intent: Intent? = null
    var broadcastRecord: Any? = null
    for (arg in args) {
        if (arg is Intent) intent = arg
        if (arg != null && arg.javaClass.name == "com.android.server.am.BroadcastRecord") {
            broadcastRecord = arg
        }
    }
    if (intent == null && broadcastRecord != null) {
        intent = runCatching {
            runtime.field(broadcastRecord.javaClass, "intent").get(broadcastRecord) as? Intent
        }.getOrNull()
    }
    val action = intent?.action
    if (!Push.isPush(action)) return false
    val target = Push.targetOf(intent)
    if (target == null) return false

    var uid: Int? = null
    for (arg in args) {
        if (arg == null) continue
        if (arg.javaClass.name == "com.android.server.am.ProcessRecord") {
            uid = runCatching { runtime.field(arg.javaClass, "uid").getInt(arg) }.getOrNull()
        }
        if (arg === broadcastRecord) {
            val caller = runCatching {
                runtime.field(broadcastRecord.javaClass, "callerApp").get(broadcastRecord)
            }.getOrNull()
            if (caller != null) {
                uid = runCatching { runtime.field(caller.javaClass, "uid").getInt(caller) }.getOrNull()
            }
            if (uid == null) {
                uid = runCatching {
                    runtime.field(broadcastRecord.javaClass, "callingUid").getInt(broadcastRecord)
                }.getOrNull()
            }
        }
    }
    return Push.isTrustedFcm(uid ?: -1, OplusRuntime.gmsAppId(), action, target)
}
