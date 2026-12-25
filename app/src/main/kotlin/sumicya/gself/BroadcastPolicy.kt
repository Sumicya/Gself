package sumicya.gself

import android.content.Intent

internal const val PROCESS_RECORD = "com.android.server.am.ProcessRecord"
internal const val BROADCAST_RECORD = "com.android.server.am.BroadcastRecord"

internal data class BroadcastTarget(val intentIndex: Int, val stage: String)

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

// ProcessRecord 是调用方本体；BroadcastRecord 的 callerApp 与 callingUid 是锁内回调时的备用来源。
internal fun callerUidOf(runtime: HookRuntime, args: List<Any?>, fallback: Int = -1): Int {
    for (arg in args) {
        if (arg != null && arg.javaClass.name == PROCESS_RECORD) {
            runtime.intValue(arg, "uid")?.let { return it }
        }
    }
    for (arg in args) {
        if (arg == null || arg.javaClass.name != BROADCAST_RECORD) continue
        runtime.value(arg, "callerApp")?.let { caller ->
            runtime.intValue(caller, "uid")?.let { return it }
        }
        runtime.intValue(arg, "callingUid")?.let { return it }
    }
    return fallback
}

// 同名重载里取最后一个 Intent 与 BroadcastRecord.intent，保持与原逐参覆盖一致的取值。
internal fun trustedFcmArguments(runtime: HookRuntime, args: List<Any?>): Boolean {
    var intent: Intent? = null
    var recordIntent: Intent? = null
    for (arg in args) {
        when {
            arg is Intent -> intent = arg
            arg != null && arg.javaClass.name == BROADCAST_RECORD ->
                (runtime.value(arg, "intent") as? Intent)?.let { recordIntent = it }
        }
    }
    val resolved = intent ?: recordIntent ?: return false
    val target = Push.targetOf(resolved) ?: return false
    return Push.isTrustedFcm(
        callerUidOf(runtime, args),
        PackageFacts.gmsAppId(),
        resolved.action,
        target,
    )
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
