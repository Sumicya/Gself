package sumicya.gself

import android.content.Intent
import android.os.Binder
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

private const val AMS = "com.android.server.am.ActivityManagerService"
private const val BROADCAST_CONTROLLER = "com.android.server.am.BroadcastController"
private const val GOOGLE_RESTRICT_CHANGE = "oplus.intent.action.google_restrict_change"
private const val EXTRA_RESTRICT_ENABLE = "restrict_enable"

private data class BroadcastTarget(val intentIndex: Int, val processIndex: Int?)

private val wakeGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)
private val firstWakeLogged = AtomicBoolean()
private val activeIntents = Collections.synchronizedMap(WeakHashMap<Intent, Boolean>())

internal fun HookRuntime.installBroadcastHooks() {
    val descriptors = LinkedHashMap<Method, BroadcastTarget>()

    val ams = runCatching { type(AMS) }.getOrNull()
    if (ams != null) {
        for (name in listOf("broadcastIntent", "broadcastIntentWithFeature", "broadcastIntentLocked")) {
            for (target in methods(ams, name)) {
                val names = target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()
                val intentIndex = intentParameterIndex(target.parameterTypes, names) ?: continue
                val processIndex = target.parameterTypes.indexOfFirst {
                    it.name == "com.android.server.am.ProcessRecord"
                }.takeIf { it >= 0 }
                if (name == "broadcastIntentLocked" && processIndex == null) continue
                descriptors[target] = BroadcastTarget(intentIndex, processIndex)
            }
        }
    }

    val controller = runCatching { type(BROADCAST_CONTROLLER) }.getOrNull()
    if (controller != null) {
        for (target in methods(controller, "broadcastIntentLocked")) {
            val names = target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()
            val intentIndex = intentParameterIndex(target.parameterTypes, names) ?: continue
            val processIndex = target.parameterTypes.indexOfFirst {
                it.name == "com.android.server.am.ProcessRecord"
            }.takeIf { it >= 0 } ?: continue
            descriptors[target] = BroadcastTarget(intentIndex, processIndex)
        }
    }

    check(descriptors.isNotEmpty()) { "AMS/BroadcastController 没有可识别的广播入口" }
    hookAll(descriptors.keys) { executable, chain ->
        val target = descriptors[executable as Method]!!
        val intent = chain.args.getOrNull(target.intentIndex) as? Intent
        if (intent == null) {
            chain.proceed()
        } else {
            val callerUid = if (target.processIndex != null) {
                val caller = chain.args.getOrNull(target.processIndex)
                caller?.let { runCatching { field(it.javaClass, "uid").getInt(it) }.getOrNull() }
            } else {
                Binder.getCallingUid()
            }
            val trustedGms = callerUid != null && OplusRuntime.isGmsUid(callerUid)
            val trustedBattery = callerUid != null && OplusRuntime.isBatteryUid(callerUid)
            val shouldProcess = (trustedGms && Push.isPush(intent.action) && Push.targetOf(intent) != null) ||
                (trustedBattery && intent.action == GOOGLE_RESTRICT_CHANGE &&
                    intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false))
            val first = shouldProcess && synchronized(activeIntents) {
                if (activeIntents.containsKey(intent)) false else {
                    activeIntents[intent] = true
                    true
                }
            }
            try {
                if (first) {
                    if (trustedGms) {
                        val packageName = Push.targetOf(intent)!!
                        if (Push.needsFlag(intent.action, intent.flags)) {
                            intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        }
                        OplusRuntime.unfreeze(packageName)
                        if (firstWakeLogged.compareAndSet(false, true)) {
                            bootLog(api, "FCM 首次放行：$packageName（${intent.action}）")
                        }
                        if (wakeGate.hit() > 0) eventLog("FCM wake：$packageName（${intent.action}）")
                    } else {
                        intent.putExtra(EXTRA_RESTRICT_ENABLE, false)
                        eventLog("ColorOS Google 限制广播已清除")
                    }
                }
                chain.proceed()
            } finally {
                if (first) synchronized(activeIntents) { activeIntents.remove(intent) }
            }
        }
    }
    bootLog(api, "AMS/BroadcastController 广播入口已挂载：${descriptors.size} 个方法")
}

internal fun trustedFcmArguments(runtime: HookRuntime, args: List<Any?>): Boolean {
    var intent: Intent? = null
    var uid: Int? = null
    for (arg in args) {
        if (arg == null) continue
        if (arg is Intent) intent = arg
        if (arg.javaClass.name == "com.android.server.am.ProcessRecord") {
            uid = runCatching { runtime.field(arg.javaClass, "uid").getInt(arg) }.getOrNull()
        }
        if (arg.javaClass.name == "com.android.server.am.BroadcastRecord") {
            if (intent == null) {
                intent = runCatching { runtime.field(arg.javaClass, "intent").get(arg) as? Intent }.getOrNull()
            }
            val caller = runCatching { runtime.field(arg.javaClass, "callerApp").get(arg) }.getOrNull()
            if (caller != null) {
                uid = runCatching { runtime.field(caller.javaClass, "uid").getInt(caller) }.getOrNull()
            }
            if (uid == null) {
                uid = runCatching { runtime.field(arg.javaClass, "callingUid").getInt(arg) }.getOrNull()
            }
        }
    }
    return intent != null && Push.isPush(intent.action) &&
        Push.targetOf(intent) != null && uid != null && OplusRuntime.isGmsUid(uid)
}
