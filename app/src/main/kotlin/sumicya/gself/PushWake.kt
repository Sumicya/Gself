package sumicya.gself

import android.content.Intent

import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private val wakeGate = LogGate(WAKE_LOG_LIMIT, WAKE_LOG_INTERVAL_MS)
private val wakeEverLogged = AtomicBoolean()

private val BROADCAST_ENTRIES = listOf("broadcastIntent", "broadcastIntentWithFeature", "broadcastIntentLocked")

/**
 * 让推送广播绕过「停止态不得投递」：只挂 AMS 广播入口，补 `FLAG_INCLUDE_STOPPED_PACKAGES`。
 *
 * 只这一层的依据：AOSP 判「要不要排除停止态应用」的唯一枢轴是 `Intent.isExcludingStopped()`
 * （`Intent.java:10023`），实现是 `(mFlags & (0x10|0x20)) == 0x10`；只要 0x20 在位就返回 false，
 * 且 0x20 与 0x10 同时存在时 0x20 胜出（`Intent.java:7200`）。系统只在
 * `BroadcastController.java:922`（`broadcastIntentLocked` 内）给广播补 0x10，标志层在同一入口
 * 之前先补 0x20，原方法再补 0x10，最终 0x20 胜出。
 */
fun Hook.wakeStoppedApps() {
    var hooked = -1
    if (install("推送入口（AMS）") { hooked = hookBroadcastEntries() }) {
        traceOnBoot(api, "推送达标：AMS 广播入口已挂，$hooked 个重载")
    } else {
        traceOnBoot(api, "推送达标：AMS 广播入口没挂上——这台 ROM 上推送唤醒不工作")
    }
}

/** AMS 每个带 `Intent` 参数的广播重载都挂；返回挂上的重载数（0 = 一个都没找到）。 */
private fun Hook.hookBroadcastEntries(): Int {
    val ams = classOf("com.android.server.am.ActivityManagerService")
    var hooked = 0
    for (name in BROADCAST_ENTRIES) {
        for (m in intentOverloads(ams, name)) {
            val intentIndex = m.parameterTypes.indexOfFirst { it == Intent::class.java }
            hook(m) { chain ->
                (chain.args.getOrNull(intentIndex) as? Intent)?.let { waken(it) }
                chain.proceed()
            }
            hooked++
        }
    }
    return requireBroadcastHookCount(hooked)
}

/** A successful install must include at least one real AMS broadcast hook. */
internal fun requireBroadcastHookCount(hooked: Int): Int {
    check(hooked > 0) { "AMS 上没有找到带 Intent 参数的广播入口" }
    return hooked
}

/** 某个名字下所有带 `Intent` 参数的重载（ROM 逐版本增删参数，只按名字与类型认）。 */
internal fun intentOverloads(clazz: Class<*>, name: String): List<Method> =
    clazz.declaredMethods
        .filter { it.name == name && it.parameterTypes.any { p -> p == Intent::class.java } }
        .onEach { it.isAccessible = true }

/** 补 `FLAG_INCLUDE_STOPPED_PACKAGES` 并解冻目标；判据在 [Push.needsFlag]，这里只执行。 */
private fun Hook.waken(intent: Intent) {
    // 顺序按代价：先位运算挡已补过的，再两次 contains 挡非推送，最后才取目标包名。
    // 同一条广播会穿过 broadcastIntent / WithFeature / Locked，第 2、3 次进来时标志已补好。
    if (!Push.needsFlag(intent.action, intent.flags)) return
    val target = Push.targetOf(intent) ?: return
    intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
    val n = wakeGate.hit()
    if (n > 0) trace("wake: $target（${intent.action}）")
    if (wakeEverLogged.compareAndSet(false, true)) {
        traceOnBoot(api, "wake 首条：$target（${intent.action}）")
    }
    unfreezeIfAvailable(target)
}
