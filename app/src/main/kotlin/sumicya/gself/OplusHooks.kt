package sumicya.gself

import android.content.Intent
import android.os.Binder
import android.os.WorkSource

private const val STARTUP = "com.android.server.am.OplusAppStartupManager"
private const val STARTUP_STRATEGY = "$STARTUP\$OplusStartupStrategy"
private const val HANS = "com.android.server.hans.scene.OplusBgSceneManager"
private const val HANS_DB_CONFIG = "com.android.server.hans.OplusHansDBConfig"
private const val HANS_MANAGER = "com.android.server.am.OplusHansManager"
private const val BROADCAST_PROXY_ACTION = "com.android.server.am.BroadcastProxyAction"
private const val NETWORK_SERVICE = "com.android.server.net.OplusNetworkManagementService"
private const val SERVICE_RECORD = "com.android.server.am.ServiceRecord"
private const val MALICIOUS_POLICY = "com.android.server.am.MaliciousRestrictPolicy"

// 探针：每个闸门只记前 N 次命中，够看清「谁在拦、callerUid 是多少」，不刷屏。
private const val GATE_PROBE_LIMIT = 40

// shouldProxy 的 8 参签名固定为 (Intent, int, int, String, int, String, String, int)；
// 参数位只在安装时按签名校验一次，回调里用具名下标取值。
private const val PROXY_INTENT = 0
private const val PROXY_CALLER_UID = 2
private const val PROXY_TARGET_PACKAGE = 5
private const val PROXY_ACTION = 6
private const val FIREWALL_UID = 1
private const val FIREWALL_RULE = 2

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
private val firewallRejectLogGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)

internal fun HookRuntime.installOplusWakeLock() {
    val owner = firstType(PROXY_WAKE_LOCK_CLASSES) ?: error("OplusProxyWakeLock 不存在")
    val target = selectUnfreezeMethod(owner.declaredMethods, WorkSource::class.java)
        ?: error("unfreezeIfNeed 的 3/4 参签名不唯一")
    target.isAccessible = true
    OplusRuntime.registerUnfreezeMethod(target)

    val constructors = owner.declaredConstructors
    check(constructors.isNotEmpty()) { "${owner.name} 缺少构造器" }
    hookAll(constructors.asList()) { chain ->
        chain.proceed()
        chain.thisObject?.let { OplusRuntime.registerWakeLock(it) }
        null
    }
}

internal fun HookRuntime.installOplusStartupGate() {
    val owner = type(STARTUP)
    hookFcmBoolean(
        owner,
        listOf("shouldPreventSendReceiverReal", "shouldPreventSendReceiver"),
        whenTrusted = false,
        required = true,
    )
    hookFcmBoolean(
        owner,
        listOf("isAllowStartFromBindService", "isAllowStartFromStartService", "validStartProcessFromBroadcast"),
        whenTrusted = true,
    )
    optionalType(STARTUP_STRATEGY)?.let { strategy ->
        hookFcmBoolean(strategy, listOf("isAppClassifyRestricted"), whenTrusted = false)
    }
    installFcmSelfBindGate()
}

// 目标应用收到 FCM 后会自己 bind FirebaseMessagingService；这次调用方是目标应用本身（不是 GMS），
// 会被 ColorOS 的可疑名单/服务闸门拦下。投递窗口内放行自绑定，GMS 的可信投递同时开窗。
private fun HookRuntime.installFcmSelfBindGate() {
    val owner = optionalType(MALICIOUS_POLICY) ?: return
    val targets = runCatchingNonFatal {
        methods(owner, "shouldPreventServiceByMaliciousCheck") { it.returnType == Boolean::class.javaPrimitiveType }
    }.getOrDefault(emptyList())
    if (targets.isEmpty()) return
    for (target in targets) {
        val label = "${owner.simpleName}#${target.name}(${target.parameterTypes.joinToString(",") { it.simpleName }})"
        bootLog(api, "Oplus 服务闸门目标：$label")
        val probe = FirstN(GATE_PROBE_LIMIT)
        hook(target) { chain ->
            val args = chain.args
            val intent = intentArgument(args) ?: return@hook chain.proceed()
            val action = intent.action
            if (!Push.isPush(action)) return@hook chain.proceed()
            val callerUid = callerUidOf(args)
            if (callerUid < 0) return@hook chain.proceed()
            val serviceRecord = args.firstOrNull { it != null && it.javaClass.name == SERVICE_RECORD }
            val appInfo = serviceRecord?.let { FieldAccess.value(it, "appInfo") } as? android.content.pm.ApplicationInfo
            val targetUid = appInfo?.uid ?: -1
            val now = android.os.SystemClock.elapsedRealtime()
            val windowActive = fcmDeliveryWindow.isActive(targetUid, now)
            val allowed = shouldAllowFcmService(
                action, callerUid, targetUid, PackageFacts.gmsAppId(), Push.targetOf(intent), windowActive,
            )
            if (probe.allow()) {
                bootLog(
                    api,
                    "Oplus 服务闸门[$label]：action=$action，callerUid=$callerUid，targetUid=$targetUid，" +
                        "window=$windowActive，allowed=$allowed",
                )
            }
            if (allowed) {
                if (targetUid >= 0) fcmDeliveryWindow.begin(targetUid, now)
                eventLog("Oplus FCM 自绑定放行：uid=$callerUid")
                false
            } else {
                chain.proceed()
            }
        }
    }
    bootLog(api, "Oplus FCM 自绑定放行 Hook：${targets.size} 个")
}

internal fun HookRuntime.installOplusProxyBroadcast() {
    val owner = firstType(PROXY_BROADCAST_CLASSES) ?: error("OplusProxyBroadcast 不存在")
    val intType = Int::class.javaPrimitiveType!!
    val expected = arrayOf(
        Intent::class.java, intType, intType, String::class.java,
        intType, String::class.java, String::class.java, intType,
    )
    val targets = methods(owner, "shouldProxy") {
        it.returnType.isEnum && it.parameterTypes.contentEquals(expected)
    }
    check(targets.isNotEmpty()) { "${owner.name}#shouldProxy 的 8 参签名不匹配" }
    val hookTargets = targets.mapNotNull { target ->
        enumConstant(target.returnType, "NOT_INCLUDE")?.let { target to it }
    }
    check(hookTargets.isNotEmpty()) { "${owner.name}#shouldProxy 缺少 NOT_INCLUDE 枚举项" }
    transaction {
        for ((target, notInclude) in hookTargets) {
            val probe = FirstN(GATE_PROBE_LIMIT)
            hook(target) { chain ->
                val args = chain.args
                val action = args[PROXY_ACTION] as? String
                if (!Push.isPush(action)) return@hook chain.proceed()
                val callerUid = args[PROXY_CALLER_UID] as? Int ?: return@hook chain.proceed()
                val targetPackage = args[PROXY_TARGET_PACKAGE] as? String
                if (targetPackage.isNullOrEmpty()) return@hook chain.proceed()
                val intent = args[PROXY_INTENT] as? Intent
                val bypass = Push.shouldBypassProxy(
                    callerUid, PackageFacts.gmsAppId(), action, Push.targetOf(intent), targetPackage,
                )
                if (probe.allow()) {
                    bootLog(
                        api,
                        "Oplus 广播代理判定：action=$action，callerUid=$callerUid，target=$targetPackage，" +
                            "intentTarget=${Push.targetOf(intent)}，bypass=$bypass",
                    )
                }
                if (bypass) {
                    notInclude
                } else {
                    chain.proceed()
                }
            }
        }
    }

    // Hans 任务限制与 CpnProxy 排队也会把 FCM 目标挡回去，上游 fcmfix-coloros 一并放开。
    optionalType(HANS_MANAGER)?.let { hans ->
        hookFcmBoolean(hans, listOf("checkJobIfRestricted"), whenTrusted = false)
    }
    optionalType(BROADCAST_PROXY_ACTION)?.let { proxyAction ->
        hookFcmBoolean(proxyAction, listOf("enqueueProxyBroadcastLocked"), whenTrusted = false)
    }
}

internal fun HookRuntime.installHansGmsRestrictions() {
    val owner = type(HANS)
    val observerTargets = listOf("registerGmsRestrictObserver", "updateGmsRestrict").flatMap { name ->
        methods(owner, name) { it.returnType == Void.TYPE }.ifEmpty { error("$HANS#$name 不存在") }
    }
    hookAll(observerTargets) { null }

    val gmsRestricted = methods(owner, "isGmsRestricted") {
        it.returnType == Boolean::class.javaPrimitiveType
    }
    if (gmsRestricted.isNotEmpty()) hookAll(gmsRestricted) { false }

    val dbConfig = optionalType(HANS_DB_CONFIG)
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
    val strategy = optionalType(STARTUP_STRATEGY) ?: throw HookSkipped("当前 ROM 无策略类")
    val checks = selectGoogleRestrictionChecks(strategy.declaredMethods)
    if (checks.isEmpty()) {
        throw HookSkipped("当前 ROM 无 isGoogleRestricInfoOn(int)")
    }
    hookAll(checks) { false }
}

internal fun HookRuntime.installGoogleFirewall() {
    val owner = type(NETWORK_SERVICE)
    val intType = Int::class.javaPrimitiveType!!
    val target = method(owner, "setFirewallUidRuleForNetworkType") {
        it.parameterTypes.contentEquals(arrayOf(intType, intType, intType)) && it.returnType == Void.TYPE
    }

    hook(target) { chain ->
        val args = chain.args
        val rule = args.getOrNull(FIREWALL_RULE) as? Int
        if (rule != FIREWALL_REJECT) return@hook chain.proceed()
        val uid = args.getOrNull(FIREWALL_UID) as? Int
        if (uid == null || uid < 0) return@hook chain.proceed()
        if (
            shouldDropGoogleFirewallReject(
                uid, rule, PackageFacts.googleAppIds(), PackageFacts.batterySwitchesUnavailable(),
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

private fun HookRuntime.hookFcmBoolean(
    owner: Class<*>,
    names: List<String>,
    whenTrusted: Boolean,
    required: Boolean = false,
) {
    val targets = names.flatMap { name ->
        methods(owner, name) { it.returnType == Boolean::class.javaPrimitiveType }
    }
    if (targets.isEmpty()) {
        check(!required) { "${owner.name}#${names.joinToString("/")} 不存在" }
        return
    }
    for (target in targets) {
        // 安装期把真实签名打出来：callerUid 是 ProcessRecord、还是某个 int 参数，一看便知。
        val label = "${owner.simpleName}#${target.name}(${target.parameterTypes.joinToString(",") { it.simpleName }})"
        bootLog(api, "Oplus 闸门目标：$label")
        val probe = FirstN(GATE_PROBE_LIMIT)
        hook(target) { chain ->
            val args = chain.args
            val trusted = trustedFcmArguments(args)
            val intent = intentArgument(args)
            val action = intent?.action
            if (Push.isPush(action) && probe.allow()) {
                bootLog(
                    api,
                    "Oplus 闸门[$label]：action=$action，target=${Push.targetOf(intent)}，" +
                        "callerUid(args)=${callerUidOf(args)}，binder=${Binder.getCallingUid()}，" +
                        "trusted=$trusted，处置=${if (trusted) "返回 $whenTrusted" else "放行原逻辑"}",
                )
            }
            if (trusted) whenTrusted else chain.proceed()
        }
    }
}

private fun enumConstant(type: Class<*>, name: String): Any? =
    type.enumConstants?.firstOrNull { (it as Enum<*>).name == name }
