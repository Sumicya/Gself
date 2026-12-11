package sumicya.gself

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.WorkSource

import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val CONTROLLER = "com.android.server.am.BroadcastController"
private const val STARTUP = "com.android.server.am.OplusAppStartupManager"
private const val OPLUS_NETWORK_MANAGEMENT_SERVICE = "com.android.server.net.OplusNetworkManagementService"
private const val BATTERY_PACKAGE = "com.oplus.battery"
private const val IGNORE_GMS_USER_SET = "IgnoreGmsUserSet"
private const val GOOGLE_RESTRICT_CHANGE = "oplus.intent.action.google_restrict_change"
private const val EXTRA_RESTRICT_ENABLE = "restrict_enable"
private const val FIREWALL_RULE_REJECT = 2
private const val ANDROID_PER_USER_RANGE = 100_000
private val GOOGLE_NETWORK_PACKAGES = listOf(
    GMS,
    "com.google.android.gsf",
    "com.android.vending",
    "com.google.android.configupdater",
)
private const val WAKELOCK_TAG = "FCMXX"
private const val WAKELOCK_OWNER = "Gself"

private val EMPTY_WORK_SOURCE = WorkSource()
private val oplusWakeLock = AtomicReference<Any?>()
private val droppedRejects = AtomicInteger()

@Volatile private var unfreezeMethod: Method? = null
@Volatile private var unfreezeUnavailable = false

/** OPPO / OnePlus：自启动闸门、代理广播、进程冻结、Hans 后台管理，按 AOSP 语义放开。 */
fun Hook.oplusFixes() {
    install("OplusProxyWakeLock") {
        hook(ctor(classOf("com.android.server.power.OplusProxyWakeLock"))) { chain ->
            chain.proceed()
            if (oplusWakeLock.compareAndSet(null, chain.thisObject)) trace("OplusProxyWakeLock instance captured")
            null
        }
    }

    install("OplusAppStartupManager") {
        hook(find(classOf(STARTUP), "shouldPreventSendReceiverReal")) { false }
        val strategy = classOf("$STARTUP\$OplusStartupStrategy")
        hook(find(strategy, "isGoogleRestricInfoOn", Int::class.javaPrimitiveType!!)) { false }
        trace("OplusAppStartup 自启动闸门已关")
    }

    // 只把推送挡在代理之外：一律 NOT_INCLUDE 会让全系统广播都不合批（2026-11-24 真机耗电）。
    install("OplusProxyBroadcast") {
        val notInclude = field(classOf("com.android.server.am.OplusProxyBroadcast\$RESULT"), "NOT_INCLUDE").get(null)
        hook(find(classOf("com.android.server.am.OplusProxyBroadcast"), "shouldProxy")) { chain ->
            if (Push.anyPushAction(chain.args)) notInclude else chain.proceed()
        }
    }

    install("Hans GMS 限制") {
        val hans = classOf("com.android.server.hans.scene.OplusBgSceneManager")
        hook(find(hans, "registerGmsRestrictObserver")) { null }
        hook(find(hans, "updateGmsRestrict")) { null }
        trace("Hans GMS 限制已置空")
    }

    // ColorOS may revoke Google-core network access after the first unlock when its connectivity
    // probe runs before the user's VPN/proxy is ready. These are separate hooks so a ROM-specific
    // mismatch in one path does not disable the other Oplus fixes.
    install("Google 联网防火墙") { googleNetworkFirewallFix() }
    install("Google 受限广播") { googleRestrictionBroadcastFix() }
}

/**
 * At first unlock, ColorOS Battery may treat a failed Google connectivity probe as a reason to
 * write a reject-all firewall rule for Google core packages. Only override this on builds that
 * declare IgnoreGmsUserSet, where the user-facing Google network switches are not available.
 */
private fun Hook.googleNetworkFirewallFix() {
    val service = classOf(OPLUS_NETWORK_MANAGEMENT_SERVICE)
    val intType = Int::class.javaPrimitiveType!!
    val target = find(service, "setFirewallUidRuleForNetworkType", intType, intType, intType)
    check(target.returnType == java.lang.Void.TYPE) {
        "Unexpected return type for ${target.declaringClass.name}#${target.name}: ${target.returnType.name}"
    }

    hook(target) { chain ->
        val networkType = chain.args.getOrNull(0) as? Int ?: return@hook chain.proceed()
        val uid = chain.args.getOrNull(1) as? Int ?: return@hook chain.proceed()
        val rule = chain.args.getOrNull(2) as? Int ?: return@hook chain.proceed()
        if (rule != FIREWALL_RULE_REJECT) return@hook chain.proceed()

        val context = systemContext ?: return@hook chain.proceed()
        val shouldDrop = shouldDropGoogleFirewallReject(
            uid = uid,
            rule = rule,
            googleAppIds = googleNetworkAppIds(context),
            batteryIgnoresGmsUserSet = batteryIgnoresGoogleNetworkSetting(context),
        )

        if (shouldDrop) {
            if (droppedRejects.incrementAndGet() <= 5) {
                trace("Oplus Google network reject dropped: uid=$uid, type=$networkType")
            }
            null
        } else {
            chain.proceed()
        }
    }
    trace("Oplus Google network firewall hook 已安装")
}

/**
 * ColorOS broadcasts this after the same failed probe; system_server listeners use it to
 * downgrade Google wakeup alarms and standby state. Clear only the restrictive transition.
 */
private fun Hook.googleRestrictionBroadcastFix() {
    // 只在 ColorOS 上装：OplusAppStartupManager 不存在就抛 Missing，由 install 记一条 hook skip。
    classOf(STARTUP)

    // AMS 与 BroadcastController 都可能是最外层入口，挂上第一个能用的就走。
    for (className in listOf("com.android.server.am.ActivityManagerService", CONTROLLER)) {
        val clazz = classIfExists(className) ?: continue
        val targets = intentOverloads(clazz, "broadcastIntentWithFeature")
        if (targets.isEmpty()) continue

        for (target in targets) {
            val intentIndex = target.parameterTypes.indexOfFirst { it == Intent::class.java }
            hook(target) { chain ->
                val intent = chain.args.getOrNull(intentIndex) as? Intent
                if (intent?.action == GOOGLE_RESTRICT_CHANGE &&
                    intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false)
                ) {
                    intent.putExtra(EXTRA_RESTRICT_ENABLE, false)
                    trace("Oplus Google restrict broadcast cleared in system_server")
                }
                chain.proceed()
            }
        }
        trace("Oplus Google restrict broadcast hook active: ${clazz.name}")
        return
    }
    throw NoSuchMethodError("broadcastIntentWithFeature(Intent)")
}

private fun batteryIgnoresGoogleNetworkSetting(context: Context): Boolean = runCatching {
    val battery = context.packageManager.getApplicationInfo(
        BATTERY_PACKAGE,
        PackageManager.GET_META_DATA,
    )
    battery.metaData?.get(IGNORE_GMS_USER_SET)?.toString() == "true"
}.getOrDefault(false)

private fun googleNetworkAppIds(context: Context): Set<Int> =
    GOOGLE_NETWORK_PACKAGES.mapNotNull { packageName ->
        runCatching {
            context.packageManager.getPackageUid(packageName, 0) % ANDROID_PER_USER_RANGE
        }.getOrNull()
    }.toSet()

/** Pure policy predicate, kept separate so the user-setting and multi-user guards are testable. */
internal fun shouldDropGoogleFirewallReject(
    uid: Int,
    rule: Int,
    googleAppIds: Set<Int>,
    batteryIgnoresGmsUserSet: Boolean,
): Boolean =
    batteryIgnoresGmsUserSet &&
        rule == FIREWALL_RULE_REJECT &&
        uid >= 0 &&
        uid % ANDROID_PER_USER_RANGE in googleAppIds

/**
 * 解冻目标应用（ColorOS）：调用捕获的 `OplusProxyWakeLock.unfreezeIfNeed`。
 * 只认当前 ColorOS 的 4 参签名；签名不匹配或首调失败则标记不可用，后续静默跳过。
 */
internal fun unfreezeIfAvailable(target: String) {
    val lock = oplusWakeLock.get() ?: return
    val uid = uidOf(target) ?: return
    val method = unfreezeMethod
    if (method == null) {
        if (unfreezeUnavailable) return
        val found = lock.javaClass.declaredMethods
            .firstOrNull { it.name == "unfreezeIfNeed" && it.parameterCount == 4 }
            ?.apply { isAccessible = true }
        if (found == null) {
            unfreezeUnavailable = true
            trace("unfreeze 跳过：没有 4 参 unfreezeIfNeed 签名")
            return
        }
        val ok = try {
            found.invoke(lock, uid, EMPTY_WORK_SOURCE, WAKELOCK_TAG, WAKELOCK_OWNER)
            true
        } catch (_: Throwable) {
            false
        }
        if (!ok) {
            unfreezeUnavailable = true
            trace("unfreeze 跳过：4 参签名调用失败")
            return
        }
        unfreezeMethod = found
        trace("unfreeze 可用（4 参签名）")
        return
    }
    try {
        method.invoke(lock, uid, EMPTY_WORK_SOURCE, WAKELOCK_TAG, WAKELOCK_OWNER)
    } catch (_: Throwable) {
        // 失败不影响广播放行；已探明可用后不逐条打日志。
    }
}

/** system_server 的 system Context：给包名换 uid / 读包信息。 */
private val systemContext: Context? by lazy {
    runCatching {
        val at = Class.forName("android.app.ActivityThread")
        val current = at.getMethod("currentActivityThread").invoke(null)
        at.getMethod("getSystemContext").invoke(current) as Context
    }.getOrNull()
}

private val uidCache = ConcurrentHashMap<String, Int>()

/** 包名 → uid，带缓存（getPackageUid 是 Binder 调用，每条放行的推送都进来）。 */
private fun uidOf(pkg: String): Int? = uidCache[pkg] ?: (systemContext
    ?.let { ctx -> runCatching { ctx.packageManager.getPackageUid(pkg, 0) }.getOrNull() }
    ?.takeIf { it >= 0 && uidCache.size < 64 }
    ?.also { uidCache[pkg] = it })
