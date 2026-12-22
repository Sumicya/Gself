package sumicya.gself

import android.content.Intent
import android.os.WorkSource
import java.lang.reflect.Method

private const val STARTUP = "com.android.server.am.OplusAppStartupManager"
private const val STARTUP_STRATEGY = "$STARTUP\$OplusStartupStrategy"
private const val PROXY_WAKE_LOCK = "com.android.server.power.OplusProxyWakeLock"
private const val PROXY_BROADCAST = "com.android.server.am.OplusProxyBroadcast"
private const val HANS = "com.android.server.hans.scene.OplusBgSceneManager"
private const val NETWORK_SERVICE = "com.android.server.net.OplusNetworkManagementService"
private const val FIREWALL_REJECT = 2

private val firewallRejectLogGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)

internal fun HookRuntime.installOplusHooks() {
    install("OplusProxyWakeLock 解冻") { installOplusWakeLock() }
    install("Oplus 自启动 FCM 闸门") { installOplusStartupGate() }
    install("Oplus 广播代理") { installOplusProxyBroadcast() }
    install("Hans GMS 观察器限制") { installHansGmsRestrictions() }
    install("Hans GMS 策略查询") { installHansGmsStrategyOverride() }
    install("Oplus Google 防火墙") { installGoogleFirewall() }
}

private fun HookRuntime.installOplusWakeLock() {
    val owner = type(PROXY_WAKE_LOCK)
    val target = selectUnfreezeMethod(owner.declaredMethods, WorkSource::class.java)
        ?: error("没有唯一的 3/4 参 unfreezeIfNeed")
    target.isAccessible = true
    OplusRuntime.registerUnfreezeMethod(target)

    val constructors = owner.declaredConstructors
    check(constructors.isNotEmpty()) { "$PROXY_WAKE_LOCK 没有构造器" }
    hookAll(constructors.asList()) { _, chain ->
        chain.proceed()
        chain.thisObject?.let { OplusRuntime.registerWakeLock(it) }
        null
    }
}

internal fun selectUnfreezeMethod(methods: Array<Method>, workSourceType: Class<*>): Method? {
    val intType = Int::class.javaPrimitiveType!!
    val four = methods.filter {
        it.name == "unfreezeIfNeed" &&
            it.parameterTypes.contentEquals(arrayOf(intType, workSourceType, String::class.java, String::class.java))
    }
    if (four.size == 1) return four.single()
    if (four.size > 1) return null
    val three = methods.filter {
        it.name == "unfreezeIfNeed" &&
            it.parameterTypes.contentEquals(arrayOf(intType, workSourceType, String::class.java))
    }
    return three.singleOrNull()
}

private fun HookRuntime.installOplusStartupGate() {
    val owner = type(STARTUP)
    val targets = methods(owner, "shouldPreventSendReceiverReal") {
        it.returnType == Boolean::class.javaPrimitiveType
    }
    check(targets.isNotEmpty()) { "$STARTUP#shouldPreventSendReceiverReal 不存在" }
    hookAll(targets) { _, chain ->
        if (trustedFcmArguments(this, chain.args)) false else chain.proceed()
    }
}

private fun HookRuntime.installOplusProxyBroadcast() {
    val owner = type(PROXY_BROADCAST)
    val resultClass = type("$PROXY_BROADCAST\$RESULT")
    val notInclude = field(resultClass, "NOT_INCLUDE").get(null)
    val intType = Int::class.javaPrimitiveType!!
    val expected = arrayOf(
        Intent::class.java, intType, intType, String::class.java,
        intType, String::class.java, String::class.java, intType,
    )
    val targets = methods(owner, "shouldProxy") {
        it.returnType == resultClass && it.parameterTypes.contentEquals(expected)
    }
    check(targets.isNotEmpty()) { "$PROXY_BROADCAST#shouldProxy 的 8 参签名不匹配" }
    hookAll(targets) { _, chain ->
        val args = chain.args
        val intent = args[0] as? Intent
        val callerUid = args[2] as? Int
        val targetPackage = args[5] as? String
        val action = args[6] as? String
        val appId = if (callerUid != null && Push.isPush(action)) OplusRuntime.gmsAppId() else -1
        if (callerUid != null &&
            Push.shouldBypassProxy(callerUid, appId, action, Push.targetOf(intent), targetPackage)
        ) notInclude else chain.proceed()
    }
}

private fun HookRuntime.installHansGmsRestrictions() {
    val owner = type(HANS)
    val targets = listOf("registerGmsRestrictObserver", "updateGmsRestrict").flatMap { name ->
        methods(owner, name) { it.returnType == Void.TYPE }.also {
            check(it.isNotEmpty()) { "$HANS#$name 不存在" }
        }
    }
    hookAll(targets) { _, _ -> null }
}

private fun HookRuntime.installHansGmsStrategyOverride() {
    val strategy = try {
        type(STARTUP_STRATEGY)
    } catch (_: ClassNotFoundException) {
        bootLog(api, "Hans GMS 策略查询：当前 ROM 未提供策略类，跳过可选分支")
        return
    }
    val checks = selectGoogleRestrictionChecks(strategy.declaredMethods)
    if (checks.isEmpty()) {
        bootLog(api, "Hans GMS 策略查询：当前 ROM 未提供 isGoogleRestricInfoOn(int)，观察器限制仍独立生效")
        return
    }
    hookAll(checks) { _, _ -> false }
}

internal fun selectGoogleRestrictionChecks(methods: Array<Method>): List<Method> =
    methods.filter {
        it.name == "isGoogleRestricInfoOn" &&
            it.returnType == Boolean::class.javaPrimitiveType &&
            it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType!!))
    }

private fun HookRuntime.installGoogleFirewall() {
    val owner = type(NETWORK_SERVICE)
    val intType = Int::class.javaPrimitiveType!!
    val target = method(owner, "setFirewallUidRuleForNetworkType") {
        it.parameterTypes.contentEquals(arrayOf(intType, intType, intType)) && it.returnType == Void.TYPE
    }

    hook(target) { chain ->
        val args = chain.args
        val uid = args.getOrNull(1) as? Int
        val rule = args.getOrNull(2) as? Int
        if (uid != null && uid >= 0 && rule == FIREWALL_REJECT &&
            shouldDropGoogleFirewallReject(
                uid,
                rule,
                OplusRuntime.googleAppIds(),
                OplusRuntime.batterySwitchesUnavailable(),
            )
        ) {
            if (firewallRejectLogAllowed(firewallRejectLogGate)) {
                eventLog("Oplus Google 防火墙拒绝规则已阻止：uid=$uid")
            }
            null
        } else {
            chain.proceed()
        }
    }
}

internal fun firewallRejectLogAllowed(gate: LogGate): Boolean = gate.hit() > 0

internal fun shouldDropGoogleFirewallReject(
    uid: Int,
    rule: Int,
    googleAppIds: Set<Int>,
    batterySwitchesUnavailable: Boolean,
): Boolean =
    batterySwitchesUnavailable && rule == FIREWALL_REJECT && uid >= 0 &&
        uid % ANDROID_USER_RANGE in googleAppIds
