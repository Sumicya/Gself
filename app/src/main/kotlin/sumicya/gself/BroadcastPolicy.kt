package sumicya.gself

import android.content.Intent
import java.lang.reflect.Method

private val ENTRY_NAMES = listOf("broadcastIntentWithFeature", "broadcastIntent")
private val LOCKED_NAMES = listOf("broadcastIntentLocked", "broadcastIntentLockedTraced")
private val CALLER_NAMES = setOf("broadcastIntentWithFeature", "broadcastIntentInPackage", "broadcastIntentLocked")

internal data class BroadcastTarget(val intentIndex: Int, val stage: String)

internal class BroadcastPlan(
    val targets: Map<Method, BroadcastTarget>,
    val callers: List<Method>,
    val entryCount: Int,
) {
    val lockedCount: Int get() = targets.size - entryCount
}

// 每个宿主只枚举一次。保留 entry → locked、类和方法名的安装顺序；调用方无需有 Intent 参数。
internal fun broadcastPlan(
    owners: List<Class<*>>,
    methodsOf: (Class<*>) -> Array<Method> = { it.declaredMethods },
): BroadcastPlan {
    val entries = arrayListOf<Method>()
    val locked = arrayListOf<Method>()
    val callers = arrayListOf<Method>()
    for (owner in owners) {
        val methods = runCatchingNonFatal { methodsOf(owner) }.getOrNull() ?: continue
        for (name in ENTRY_NAMES) methods.filterTo(entries) { it.name == name }
        for (name in LOCKED_NAMES) methods.filterTo(locked) { it.name == name }
        methods.filterTo(callers) { it.name in CALLER_NAMES }
    }
    val targets = linkedMapOf<Method, BroadcastTarget>()
    fun collect(methods: List<Method>, stage: String) {
        for (method in methods) {
            val index = intentParameterIndex(method.parameterTypes, parameterNames(method)) ?: continue
            if (runCatchingNonFatal { method.isAccessible = true }.isFailure) continue
            targets[method] = BroadcastTarget(index, stage)
        }
    }
    collect(entries, "entry")
    val entryCount = targets.size
    collect(locked, "locked")
    return BroadcastPlan(targets, callers, entryCount)
}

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
    if (intentTarget != null && Push.isTrustedFcm(callerUid, gmsAppId, action, intentTarget)) {
        return BroadcastDecision.AllowFcm(intentTarget, action)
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
internal fun callerUidOf(args: List<Any?>, fallback: Int = -1): Int {
    var recordUid: Int? = null
    for (arg in args) {
        if (arg == null) continue
        when (arg.javaClass.name) {
            PROCESS_RECORD -> FieldAccess.intValue(arg, "uid")?.let { return it }
            BROADCAST_RECORD -> if (recordUid == null) recordUid = broadcastRecordUid(arg)
        }
    }
    return recordUid ?: fallback
}

internal fun intentParameterIndex(types: Array<out Class<*>>, names: Array<String?>): Int? =
    types.indices.singleOrNull { types[it] == Intent::class.java && names.getOrNull(it) == "intent" }
        ?: types.indices.singleOrNull { types[it] == Intent::class.java }
