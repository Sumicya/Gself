package sumicya.gself

import android.content.Intent
import java.util.concurrent.atomic.AtomicBoolean

private const val AMS = "com.android.server.am.ActivityManagerService"
private const val BROADCAST_CONTROLLER = "com.android.server.am.BroadcastController"
private const val BATTERY_PACKAGE = "com.oplus.battery"
private const val GOOGLE_RESTRICT_CHANGE = "oplus.intent.action.google_restrict_change"
private const val EXTRA_RESTRICT_ENABLE = "restrict_enable"

private val wakeGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)
private val firstWakeLogged = AtomicBoolean()

internal fun HookRuntime.installBroadcastHooks() {
    val owners = listOf(AMS, BROADCAST_CONTROLLER).mapNotNull { name ->
        runCatching { type(name) }.getOrNull()
    }
    val candidates = owners.firstNotNullOfOrNull { owner ->
        methods(owner, "broadcastIntentLocked") { method ->
            val types = method.parameterTypes
            val names = method.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()
            intentParameterIndex(types, names) != null &&
                types.any { it.name == "com.android.server.am.ProcessRecord" }
        }.takeIf { it.isNotEmpty() }?.let { owner to it }
    }
    val (owner, targets) = candidates ?: error("AMS/BroadcastController 没有可识别的 broadcastIntentLocked")
    var installed = 0

    for (target in targets) {
        val types = target.parameterTypes
        val names = target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()
        val intentIndex = intentParameterIndex(types, names)!!
        val callerIndex = types.indexOfFirst { it.name == "com.android.server.am.ProcessRecord" }
        val packageIndex = namedOrTypedIndex(types, names, "callerPackage", String::class.java, 1)

        hook(target) { chain ->
            val args = chain.args
            val intent = args.getOrNull(intentIndex) as? Intent
            if (intent != null) {
                val caller = args.getOrNull(callerIndex)
                val callerUid = caller?.let { runCatching { field(it.javaClass, "uid").getInt(it) }.getOrNull() }
                if (callerUid != null && OplusRuntime.isGmsUid(callerUid) && Push.isPush(intent.action)) {
                    val packageName = Push.targetOf(intent)
                    if (packageName != null) {
                        if (Push.needsFlag(intent.action, intent.flags)) {
                            intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        }
                        OplusRuntime.unfreeze(packageName)
                        if (firstWakeLogged.compareAndSet(false, true)) {
                            bootLog(api, "FCM 首次放行：$packageName（${intent.action}）")
                        }
                        if (wakeGate.hit() > 0) eventLog("FCM wake：$packageName（${intent.action}）")
                    }
                }

                val callingPackage = packageIndex?.let { args.getOrNull(it) as? String }
                if (intent.action == GOOGLE_RESTRICT_CHANGE &&
                    intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false) &&
                    callingPackage == BATTERY_PACKAGE &&
                    callerUid != null && OplusRuntime.isBatteryUid(callerUid)
                ) {
                    intent.putExtra(EXTRA_RESTRICT_ENABLE, false)
                    eventLog("ColorOS Google 限制广播已清除")
                }
            }
            chain.proceed()
        }
        installed++
    }
    check(installed > 0)
    bootLog(api, "${owner.name} 广播 Hook 已挂载：${installed} 个重载")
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
