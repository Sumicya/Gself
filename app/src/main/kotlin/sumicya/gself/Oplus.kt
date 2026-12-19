package sumicya.gself

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.WorkSource
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val STARTUP = "com.android.server.am.OplusAppStartupManager"
private const val STARTUP_STRATEGY = "$STARTUP\$OplusStartupStrategy"
private const val PROXY_WAKE_LOCK = "com.android.server.power.OplusProxyWakeLock"
private const val PROXY_BROADCAST = "com.android.server.am.OplusProxyBroadcast"
private const val HANS = "com.android.server.hans.scene.OplusBgSceneManager"
private const val NETWORK_SERVICE = "com.android.server.net.OplusNetworkManagementService"
private const val BATTERY_PACKAGE = "com.oplus.battery"
private const val IGNORE_GMS_USER_SET = "IgnoreGmsUserSet"
private const val FIREWALL_REJECT = 2
private const val USER_RANGE = 100_000
private const val UID_CACHE_LIMIT = 64
private const val WAKELOCK_TAG = "FCMXX"
private const val WAKELOCK_OWNER = "Gself"

private val googlePackages = listOf(
    GMS, "com.google.android.gsf", "com.android.vending", "com.google.android.configupdater",
)
private val emptyWorkSource = WorkSource()
private val proxyWakeLock = AtomicReference<Any?>()
private val unfreezeMethod = AtomicReference<Method?>()
private val unfreezeFailed = AtomicBoolean()
private val unfreezeSucceeded = AtomicBoolean()
private val uidCache = ConcurrentHashMap<String, Int>()
private val googleAppIdsCache = AtomicReference<Set<Int>?>()
private val batterySwitchCache = AtomicReference<Boolean?>()
private val firewallRejectLogGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)

internal object OplusRuntime {
    private val contextRef = AtomicReference<Context?>()

    @Volatile private var gmsAppIdValue = -1
    @Volatile private var batteryUidValue = -1

    private fun systemContext(): Context? {
        contextRef.get()?.let { return it }
        val resolved = runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val current = activityThread.getMethod("currentActivityThread").invoke(null) ?: return null
            activityThread.getMethod("getSystemContext").invoke(current) as? Context
        }.getOrNull() ?: return null
        contextRef.compareAndSet(null, resolved)
        return contextRef.get() ?: resolved
    }

    fun gmsAppId(): Int {
        if (gmsAppIdValue >= 0) return gmsAppIdValue
        val resolved = packageUid(GMS)?.rem(USER_RANGE) ?: return -1
        gmsAppIdValue = resolved
        return resolved
    }

    fun batteryUid(): Int {
        if (batteryUidValue >= 0) return batteryUidValue
        val resolved = packageUid(BATTERY_PACKAGE) ?: return -1
        batteryUidValue = resolved
        return resolved
    }

    private fun packageUid(packageName: String): Int? = cachedPackageUid(uidCache, packageName) {
        val context = systemContext() ?: return@cachedPackageUid null
        try {
            context.packageManager.getPackageUid(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            -1
        } catch (_: RuntimeException) {
            null
        }
    }

    fun invalidatePackageUid(packageName: String?) {
        if (packageName.isNullOrEmpty()) return
        uidCache.remove(packageName)
        if (packageName == GMS) gmsAppIdValue = -1
        if (packageName == BATTERY_PACKAGE) {
            batteryUidValue = -1
            batterySwitchCache.set(null)
        }
        if (packageName in googlePackages) googleAppIdsCache.set(null)
    }

    fun unfreeze(packageName: String) {
        val instance = proxyWakeLock.get() ?: return
        val uid = packageUid(packageName) ?: return
        val method = unfreezeMethod.get() ?: return
        try {
            if (method.parameterCount == 4) {
                method.invoke(instance, uid, emptyWorkSource, WAKELOCK_TAG, WAKELOCK_OWNER)
            } else {
                method.invoke(instance, uid, emptyWorkSource, WAKELOCK_TAG)
            }
            if (unfreezeSucceeded.compareAndSet(false, true)) {
                eventLog("Oplus unfreeze 调用成功：$packageName")
            }
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            if (unfreezeFailed.compareAndSet(false, true)) {
                eventLog("Oplus unfreeze 调用失败（仅记录一次）：${error.cause ?: error}")
            }
        }
    }

    fun googleAppIds(): Set<Int> {
        googleAppIdsCache.get()?.let { return it }
        val resolved = googlePackages.mapNotNull { packageName ->
            packageUid(packageName)?.rem(USER_RANGE)
        }.toSet()
        if (resolved.isNotEmpty()) googleAppIdsCache.compareAndSet(null, resolved)
        return googleAppIdsCache.get() ?: resolved
    }

    fun batterySwitchesUnavailable(): Boolean {
        batterySwitchCache.get()?.let { return it }
        val context = systemContext() ?: return false
        val value = try {
            val info = context.packageManager.getApplicationInfo(BATTERY_PACKAGE, PackageManager.GET_META_DATA)
            info.metaData?.get(IGNORE_GMS_USER_SET)?.toString() == "true"
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            return false
        }
        return cachedBatterySwitchUnavailable(batterySwitchCache) { value } ?: false
    }
}

internal fun cachedBatterySwitchUnavailable(
    cache: AtomicReference<Boolean?>,
    lookup: () -> Boolean?,
): Boolean? {
    cache.get()?.let { return it }
    val resolved = lookup() ?: return null
    cache.compareAndSet(null, resolved)
    return cache.get() ?: resolved
}

internal fun cachedPackageUid(
    cache: ConcurrentHashMap<String, Int>,
    packageName: String,
    lookup: () -> Int?,
): Int? {
    cache[packageName]?.let { return it.takeIf { uid -> uid >= 0 } }
    val resolved = lookup() ?: return null
    if (cache.size >= UID_CACHE_LIMIT) return resolved.takeIf { it >= 0 }
    val stored = if (resolved >= 0) resolved else -1
    val previous = cache.putIfAbsent(packageName, stored)
    return (previous ?: stored).takeIf { it >= 0 }
}

internal fun installOplusHooks(runtime: HookRuntime) {
    runtime.install("OplusProxyWakeLock 解冻") { installOplusWakeLock() }
    runtime.install("Oplus 自启动 FCM 闸门") { installOplusStartupGate() }
    runtime.install("Oplus 广播代理") { installOplusProxyBroadcast() }
    runtime.install("Hans GMS 观察器限制") { installHansGmsRestrictions() }
    runtime.install("Hans GMS 策略查询") { installHansGmsStrategyOverride(this) }
    runtime.install("Oplus Google 防火墙") { installGoogleFirewall() }
}

private fun HookRuntime.installOplusWakeLock() {
    val owner = type(PROXY_WAKE_LOCK)
    val target = selectUnfreezeMethod(owner.declaredMethods, WorkSource::class.java)
        ?: error("没有唯一的 3/4 参 unfreezeIfNeed")
    target.isAccessible = true
    unfreezeMethod.set(target)

    val constructors = owner.declaredConstructors
    check(constructors.isNotEmpty()) { "$PROXY_WAKE_LOCK 没有构造器" }
    hookAll(constructors.asList()) { _, chain ->
        chain.proceed()
        chain.thisObject?.let { proxyWakeLock.compareAndSet(null, it) }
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

private fun installHansGmsStrategyOverride(runtime: HookRuntime) {
    val strategy = try {
        runtime.type(STARTUP_STRATEGY)
    } catch (_: ClassNotFoundException) {
        bootLog(runtime.api, "Hans GMS 策略查询：当前 ROM 未提供策略类，跳过可选分支")
        return
    }
    val checks = selectGoogleRestrictionChecks(strategy.declaredMethods)
    if (checks.isEmpty()) {
        bootLog(runtime.api, "Hans GMS 策略查询：当前 ROM 未提供 isGoogleRestricInfoOn(int)，观察器限制仍独立生效")
        return
    }
    runtime.hookAll(checks) { _, _ -> false }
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
        uid % USER_RANGE in googleAppIds
