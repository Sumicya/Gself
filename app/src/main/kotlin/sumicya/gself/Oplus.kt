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
private const val WAKELOCK_TAG = "FCMXX"
private const val WAKELOCK_OWNER = "Gself"

private val googlePackages = listOf(
    GMS, "com.google.android.gsf", "com.android.vending", "com.google.android.configupdater",
)
private val proxyWakeLock = AtomicReference<Any?>()
private val unfreezeMethod = AtomicReference<Method?>()
private val unfreezeFailed = AtomicBoolean()
private val uidCache = ConcurrentHashMap<String, Int>()

internal object OplusRuntime {
    private val context: Context? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val current = activityThread.getMethod("currentActivityThread").invoke(null)
            current?.let { activityThread.getMethod("getSystemContext").invoke(it) as Context }
        }.getOrNull()
    }

    @Volatile private var gmsAppId = -1
    @Volatile private var batteryUid = -1

    fun isGmsUid(uid: Int): Boolean =
        uid >= 0 && Push.isTrustedGmsUid(uid, appId(GMS))

    fun isBatteryUid(uid: Int): Boolean {
        if (uid < 0) return false
        if (batteryUid < 0) batteryUid = packageUid(BATTERY_PACKAGE) ?: -1
        return uid == batteryUid
    }

    private fun appId(packageName: String): Int {
        if (packageName == GMS && gmsAppId >= 0) return gmsAppId
        val value = packageUid(packageName)?.rem(USER_RANGE) ?: -1
        if (packageName == GMS) gmsAppId = value
        return value
    }

    private fun packageUid(packageName: String): Int? = uidCache[packageName] ?: runCatching {
        context?.packageManager?.getPackageUid(packageName, 0)
    }.getOrNull()?.takeIf { it >= 0 }?.also { uidCache[packageName] = it }

    fun unfreeze(packageName: String) {
        val instance = proxyWakeLock.get() ?: return
        val uid = packageUid(packageName) ?: return
        val method = unfreezeMethod.get() ?: return
        try {
            val args = if (method.parameterCount == 4) {
                arrayOf(uid, WorkSource(), WAKELOCK_TAG, WAKELOCK_OWNER)
            } else {
                arrayOf(uid, WorkSource(), WAKELOCK_TAG)
            }
            method.invoke(instance, *args)
        } catch (error: Throwable) {
            if (unfreezeFailed.compareAndSet(false, true)) {
                eventLog("Oplus unfreeze 调用失败：${error.cause ?: error}")
            }
        }
    }

    fun googleAppIds(): Set<Int> = googlePackages.mapNotNull { packageName ->
        packageUid(packageName)?.rem(USER_RANGE)
    }.toSet()

    fun batterySwitchesUnavailable(): Boolean = runCatching {
        val info = context?.packageManager?.getApplicationInfo(BATTERY_PACKAGE, PackageManager.GET_META_DATA)
            ?: return false
        info.metaData?.get(IGNORE_GMS_USER_SET)?.toString() == "true"
    }.getOrDefault(false)
}

internal fun installOplusHooks(runtime: HookRuntime) {
    runtime.install("OplusProxyWakeLock 解冻") { installOplusWakeLock() }
    runtime.install("Oplus 自启动 FCM 闸门") { installOplusStartupGate() }
    runtime.install("Oplus 广播代理") { installOplusProxyBroadcast() }
    runtime.install("Hans GMS 限制") { installHansGmsRestrictions() }
    runtime.install("Oplus Google 防火墙") { installGoogleFirewall() }
}

private fun HookRuntime.installOplusWakeLock() {
    val owner = type(PROXY_WAKE_LOCK)
    val intType = Int::class.javaPrimitiveType!!
    val workSource = WorkSource::class.java
    val candidates = owner.declaredMethods.filter { method ->
        method.name == "unfreezeIfNeed" &&
            (method.parameterTypes.contentEquals(arrayOf(intType, workSource, String::class.java, String::class.java)) ||
                method.parameterTypes.contentEquals(arrayOf(intType, workSource, String::class.java)))
    }
    val target = candidates.firstOrNull { it.parameterCount == 4 }
        ?: candidates.singleOrNull()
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
        if (intent != null && callerUid != null && OplusRuntime.isGmsUid(callerUid) &&
            Push.isPush(action) && Push.targetOf(intent) == targetPackage
        ) notInclude else chain.proceed()
    }
}

private fun HookRuntime.installHansGmsRestrictions() {
    val owner = type(HANS)
    val methodsByName = listOf("registerGmsRestrictObserver", "updateGmsRestrict").map { name ->
        methods(owner, name) { it.returnType == Void.TYPE }.also {
            check(it.isNotEmpty()) { "$HANS#$name 不存在" }
        }
    }.flatten()

    val strategy = type(STARTUP_STRATEGY)
    val checks = methods(strategy, "isGoogleRestricInfoOn") {
        it.returnType == Boolean::class.javaPrimitiveType &&
            it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType!!))
    }
    check(checks.isNotEmpty()) { "$STARTUP_STRATEGY#isGoogleRestricInfoOn 不存在" }

    val allTargets = methodsByName + checks
    hookAll(allTargets) { target, chain ->
        if (target.name == "isGoogleRestricInfoOn") false else null
    }
}

private fun HookRuntime.installGoogleFirewall() {
    val owner = type(NETWORK_SERVICE)
    val intType = Int::class.javaPrimitiveType!!
    val target = method(owner, "setFirewallUidRuleForNetworkType") {
        it.parameterTypes.contentEquals(arrayOf(intType, intType, intType)) && it.returnType == Void.TYPE
    }
    val appIds = OplusRuntime.googleAppIds()
    val switchesUnavailable = OplusRuntime.batterySwitchesUnavailable()

    hook(target) { chain ->
        val args = chain.args
        val uid = args.getOrNull(1) as? Int
        val rule = args.getOrNull(2) as? Int
        if (uid != null && rule != null &&
            shouldDropGoogleFirewallReject(uid, rule, appIds, switchesUnavailable)
        ) {
            eventLog("Oplus Google 防火墙拒绝规则已阻止：uid=$uid")
            null
        } else {
            chain.proceed()
        }
    }
}

internal fun shouldDropGoogleFirewallReject(
    uid: Int,
    rule: Int,
    googleAppIds: Set<Int>,
    batterySwitchesUnavailable: Boolean,
): Boolean =
    batterySwitchesUnavailable && rule == FIREWALL_REJECT && uid >= 0 &&
        uid % USER_RANGE in googleAppIds
