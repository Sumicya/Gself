package sumicya.gself

import android.content.Intent
import android.os.WorkSource

private const val STARTUP = "com.android.server.am.OplusAppStartupManager"
private const val STARTUP_STRATEGY = "$STARTUP\$OplusStartupStrategy"
private const val HANS = "com.android.server.hans.scene.OplusBgSceneManager"
private const val HANS_DB_CONFIG = "com.android.server.hans.OplusHansDBConfig"
private const val HANS_MANAGER = "com.android.server.am.OplusHansManager"
private const val BROADCAST_PROXY_ACTION = "com.android.server.am.BroadcastProxyAction"
private const val NETWORK_SERVICE = "com.android.server.net.OplusNetworkManagementService"

// ColorOS 16/17 的包名在不同固件上搬过，按上游 fcmfix-coloros 的候选列表逐个探测。
private val PROXY_WAKE_LOCK_CLASSES = listOf(
    "com.android.server.power.OplusProxyWakeLock",
    "com.android.server.power.oplus.OplusProxyWakeLock",
    "com.oplus.server.power.OplusProxyWakeLock",
)
private val PROXY_BROADCAST_CLASSES = listOf(
    "com.android.server.am.OplusProxyBroadcast",
    "com.android.server.am.OplusBroadcastProxy",
    "com.oplus.server.am.OplusProxyBroadcast",
)
private val GOOGLE_CORE_PACKAGES = setOf(
    "com.google.android.gms",
    "com.google.android.gsf",
    "com.android.vending",
    "com.google.android.configupdater",
)

private val firewallRejectLogGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)

internal fun HookRuntime.installOplusWakeLock() {
    val owner = PROXY_WAKE_LOCK_CLASSES.firstNotNullOfOrNull { name ->
        runCatchingNonFatal { type(name) }.getOrNull()
    } ?: error("OplusProxyWakeLock 不存在")
    val target = selectUnfreezeMethod(owner.declaredMethods, WorkSource::class.java)
        ?: error("unfreezeIfNeed 的 3/4 参签名不唯一")
    target.isAccessible = true
    OplusRuntime.registerUnfreezeMethod(target)

    val constructors = owner.declaredConstructors
    check(constructors.isNotEmpty()) { "${owner.name} 缺少构造器" }
    hookAll(constructors.asList()) { _, chain ->
        chain.proceed()
        chain.thisObject?.let { OplusRuntime.registerWakeLock(it) }
        null
    }
}

internal fun HookRuntime.installOplusStartupGate() {
    val owner = type(STARTUP)
    val gateNames = listOf("shouldPreventSendReceiverReal", "shouldPreventSendReceiver")
    val gates = gateNames.flatMap { name ->
        methods(owner, name) { it.returnType == Boolean::class.javaPrimitiveType }
    }
    check(gates.isNotEmpty()) { "$STARTUP#shouldPreventSendReceiver(Real) 不存在" }
    hookAll(gates) { _, chain ->
        if (trustedFcmArguments(this, chain.args)) false else chain.proceed()
    }

    val allowNames = listOf(
        "isAllowStartFromBindService",
        "isAllowStartFromStartService",
        "validStartProcessFromBroadcast",
    )
    val allows = allowNames.flatMap { name ->
        methods(owner, name) { it.returnType == Boolean::class.javaPrimitiveType }
    }
    if (allows.isNotEmpty()) {
        hookAll(allows) { _, chain ->
            if (trustedFcmArguments(this, chain.args)) true else chain.proceed()
        }
    }

    val strategy = runCatchingNonFatal { type(STARTUP_STRATEGY) }.getOrNull()
    if (strategy != null) {
        val classify = methods(strategy, "isAppClassifyRestricted") {
            it.returnType == Boolean::class.javaPrimitiveType
        }
        if (classify.isNotEmpty()) {
            hookAll(classify) { _, chain ->
                if (trustedFcmArguments(this, chain.args)) false else chain.proceed()
            }
        }
    }
}

internal fun HookRuntime.installOplusProxyBroadcast() {
    val owner = PROXY_BROADCAST_CLASSES.firstNotNullOfOrNull { name ->
        runCatchingNonFatal { type(name) }.getOrNull()
    } ?: error("OplusProxyBroadcast 不存在")
    val intType = Int::class.javaPrimitiveType!!
    val expected = arrayOf(
        Intent::class.java, intType, intType, String::class.java,
        intType, String::class.java, String::class.java, intType,
    )
    val targets = methods(owner, "shouldProxy") {
        it.returnType.isEnum && it.parameterTypes.contentEquals(expected)
    }
    check(targets.isNotEmpty()) { "${owner.name}#shouldProxy 的 8 参签名不匹配" }
    for (target in targets) {
        val notInclude = enumConstant(target.returnType, "NOT_INCLUDE") ?: continue
        hook(target) { chain ->
            val args = chain.args
            val intent = args[0] as? Intent
            val callerUid = args[2] as? Int
            val targetPackage = args[5] as? String
            val action = args[6] as? String
            val appId = if (callerUid != null && Push.isPush(action)) PackageFacts.gmsAppId() else -1
            if (callerUid != null &&
                Push.shouldBypassProxy(callerUid, appId, action, Push.targetOf(intent), targetPackage)
            ) notInclude else chain.proceed()
        }
    }

    // Hans 任务限制与 CpnProxy 排队也会把 FCM 目标挡回去，上游 fcmfix-coloros 一并放开。
    val hans = runCatchingNonFatal { type(HANS_MANAGER) }.getOrNull()
    if (hans != null) {
        val jobs = methods(hans, "checkJobIfRestricted") {
            it.returnType == Boolean::class.javaPrimitiveType
        }
        if (jobs.isNotEmpty()) {
            hookAll(jobs) { _, chain ->
                if (trustedFcmArguments(this, chain.args)) false else chain.proceed()
            }
        }
    }
    val proxyAction = runCatchingNonFatal { type(BROADCAST_PROXY_ACTION) }.getOrNull()
    if (proxyAction != null) {
        val enqueue = methods(proxyAction, "enqueueProxyBroadcastLocked") {
            it.returnType == Boolean::class.javaPrimitiveType
        }
        if (enqueue.isNotEmpty()) {
            hookAll(enqueue) { _, chain ->
                if (trustedFcmArguments(this, chain.args)) false else chain.proceed()
            }
        }
    }
}

internal fun HookRuntime.installHansGmsRestrictions() {
    val owner = type(HANS)
    val observerTargets = listOf("registerGmsRestrictObserver", "updateGmsRestrict").flatMap { name ->
        methods(owner, name) { it.returnType == Void.TYPE }.also {
            check(it.isNotEmpty()) { "$HANS#$name 不存在" }
        }
    }
    hookAll(observerTargets) { _, _ -> null }

    val gmsRestricted = methods(owner, "isGmsRestricted") {
        it.returnType == Boolean::class.javaPrimitiveType
    }
    if (gmsRestricted.isNotEmpty()) hookAll(gmsRestricted) { _, _ -> false }

    val dbConfig = runCatchingNonFatal { type(HANS_DB_CONFIG) }.getOrNull()
    if (dbConfig != null) {
        for (method in methods(dbConfig, "isSysRestrictionCpn")) {
            val notProxy = enumConstant(method.returnType, "NOT_PROXY") ?: continue
            hook(method) { chain ->
                val packageName = chain.args.getOrNull(0) as? String
                if (packageName != null && packageName in GOOGLE_CORE_PACKAGES) notProxy else chain.proceed()
            }
        }
    }
}

internal fun HookRuntime.installHansGmsStrategyOverride() {
    val strategy = try {
        type(STARTUP_STRATEGY)
    } catch (_: ClassNotFoundException) {
        throw HookSkipped("当前 ROM 无策略类")
    }
    val checks = selectGoogleRestrictionChecks(strategy.declaredMethods)
    if (checks.isEmpty()) {
        throw HookSkipped("当前 ROM 无 isGoogleRestricInfoOn(int)")
    }
    hookAll(checks) { _, _ -> false }
}

internal fun HookRuntime.installGoogleFirewall() {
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
                PackageFacts.googleAppIds(),
                PackageFacts.batterySwitchesUnavailable(),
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

private fun enumConstant(type: Class<*>, name: String): Any? =
    type.enumConstants?.firstOrNull { (it as Enum<*>).name == name }
