package sumicya.gself

import android.content.Intent

internal const val PROCESS_RECORD = "com.android.server.am.ProcessRecord"
private const val BROADCAST_RECORD = "com.android.server.am.BroadcastRecord"

internal data class BroadcastTarget(val intentIndex: Int, val processIndex: Int?)

internal sealed interface BroadcastDecision {
    data object Ignore : BroadcastDecision
    data class AllowFcm(val packageName: String, val action: String?) : BroadcastDecision
    data object ClearGoogleRestriction : BroadcastDecision
}

internal fun decideBroadcast(
    action: String?,
    intentTarget: String?,
    callerUid: Int,
    gmsAppId: Int,
    batteryUid: Int,
    restrictEnabled: Boolean,
): BroadcastDecision {
    if (Push.isPush(action) && Push.isTrustedFcm(callerUid, gmsAppId, action, intentTarget)) {
        return BroadcastDecision.AllowFcm(intentTarget!!, action)
    }
    if (Push.shouldClearGoogleRestriction(callerUid, batteryUid, action, restrictEnabled)) {
        return BroadcastDecision.ClearGoogleRestriction
    }
    return BroadcastDecision.Ignore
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
        if (arg != null && arg.javaClass.name == BROADCAST_RECORD) broadcastRecord = arg
    }
    if (intent == null && broadcastRecord != null) {
        intent = runtime.value(broadcastRecord, "intent") as? Intent
    }
    val action = intent?.action
    if (!Push.isPush(action)) return false
    val target = Push.targetOf(intent) ?: return false

    var uid: Int? = null
    for (arg in args) {
        if (arg == null) continue
        if (arg.javaClass.name == PROCESS_RECORD) {
            uid = runtime.intValue(arg, "uid")
        }
        if (arg === broadcastRecord) {
            runtime.value(arg, "callerApp")?.let { caller ->
                uid = runtime.intValue(caller, "uid")
            }
            if (uid == null) uid = runtime.intValue(arg, "callingUid")
        }
    }
    return Push.isTrustedFcm(uid ?: -1, PackageFacts.gmsAppId(), action, target)
}

internal fun intentParameterIndex(types: Array<out Class<*>>, names: Array<String?>): Int? {
    val candidates = types.indices.filter { types[it].name == "android.content.Intent" }
    val named = candidates.filter { names.getOrNull(it) == "intent" }
    return when {
        named.size == 1 -> named.single()
        candidates.size == 1 -> candidates.single()
        else -> null
    }
}
