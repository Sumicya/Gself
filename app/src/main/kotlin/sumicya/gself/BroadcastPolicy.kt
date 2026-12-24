package sumicya.gself

import android.content.Intent

internal const val PROCESS_RECORD = "com.android.server.am.ProcessRecord"
internal const val BROADCAST_RECORD = "com.android.server.am.BroadcastRecord"

internal data class BroadcastTarget(val intentIndex: Int, val processIndex: Int?, val stage: String)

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

// 同一次广播的重入保护必须按对象身份：Intent.equals 忽略 extras 与 flags，
// 用 equals 判重会把两条并发到达、只差 extras 的推送当成同一条，后一条就丢了。
internal fun <T : Any> claimActiveIntent(active: WeakIdentityMap<T, Boolean>, intent: T): Boolean =
    active.put(intent, true) == null

internal fun <T : Any> releaseActiveIntent(active: WeakIdentityMap<T, Boolean>, intent: T) {
    active.remove(intent)
}

internal fun requireBroadcastHookCount(count: Int): Int {
    check(count > 0) { "AMS/BroadcastController 可识别的广播入口为空" }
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
