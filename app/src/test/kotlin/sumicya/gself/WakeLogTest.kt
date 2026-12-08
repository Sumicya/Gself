package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `wake:` 出声判据的凭据（§11：删改必须有测试钉住）。
 *
 * 2026-12-05 真机事故：`grep -c Gself` 在四个 buffer 上得 **0**。原因不是 logd 权限，
 * 是旧版 `WAKE_LOG_LIMIT` 为**全设备累计 5 条**，开机几分钟就烧完，此后永远静默。
 * 本测试钉住新口径：前 [限] 条无条件，之后按间隔限流。
 *
 * 只测纯函数 [wakeLogAllowed]：带全局计数器的入口在 JVM 单测里无法重置，
 * 四个用例会互相污染。所以判据被抽成「只看五个入参」的形式，这里直接喂参数。
 */
class WakeLogTest {

    private val limit = WAKE_LOG_LIMIT
    private val interval = WAKE_LOG_INTERVAL_MS

    private fun allowed(n: Int, now: Long, last: Long = 0L) =
        wakeLogAllowed(n, now, last, limit, interval)

    @Test
    fun firstNAlwaysLog() {
        // 前 N 条是「开机后的第一批证据」，时间闸不许拦，哪怕时刻还是 0。
        for (n in 1..limit) {
            assertTrue(allowed(n, 0L), "第 $n 条必须出声，前 $limit 条无条件")
            assertTrue(allowed(n, 999_999_999L), "第 $n 条不论时刻都必须出声")
        }
    }

    @Test
    fun silentWithinInterval() {
        val n = limit + 1
        // 刚出声过（last=1000），还没到间隔：静默。
        assertFalse(allowed(n, 1000L, 1000L), "同一时刻的第二条必须静默")
        assertFalse(allowed(n, 1000L + interval - 1, 1000L), "差 1 毫秒到间隔，仍须静默")
    }

    @Test
    fun logsAtAndAfterInterval() {
        val n = limit + 1
        assertTrue(allowed(n, 1000L + interval, 1000L), "刚好到间隔，必须放一条")
        assertTrue(allowed(n, 1000L + interval * 3, 1000L), "超过间隔很久，也必须放")
    }

    @Test
    fun beyondLimitIsGated() {
        // 边界：第 limit 条不受闸，第 limit+1 条开始受闸。差一条就换行为。
        assertTrue(allowed(limit, 0L, 0L), "第 $limit 条仍在无条件区间")
        assertFalse(allowed(limit + 1, 0L, 0L), "第 ${limit + 1} 条必须开始受闸")
    }

    @Test
    fun keepSharesGateButFromItsOwnCounter() {
        // 2026-12-07 修回归：旧版 shouldLogKeep 只有时间闸、不收次数，
        // 开机 5 分钟内连拦 8 次会一条都不出，与「前 5 条逐条记」矛盾。
        for (n in 1..KEEP_LOG_LIMIT) {
            assertTrue(shouldLogKeep(n, 0L, 0L), "前 $KEEP_LOG_LIMIT 条必须出声，不受时间闸限制")
            assertTrue(shouldLogKeep(n, 999_999_999L, 999_999_999L), "第 $n 条不论时刻都必须出声")
        }
        assertFalse(shouldLogKeep(KEEP_LOG_LIMIT + 1, 1000L, 1000L), "超限且未到间隔：静默")
        assertTrue(shouldLogKeep(KEEP_LOG_LIMIT + 1, 1000L + interval, 1000L), "超限但到间隔：放一条")
    }

    @Test
    fun gateAdvancesOnlyBeyondLimit() {
        // 抢闸判据：前 limit 条不出声、不动 last；第 limit+1 条起才推进 last。
        // 这条把 shouldLogWake 一直测不到的 CAS 分支用纯函数形式钉住。
        for (n in 1..limit) {
            assertFalse(shouldAdvanceGate(n, limit), "第 $n 条不推进 last")
        }
        assertTrue(shouldAdvanceGate(limit + 1, limit), "第 ${limit + 1} 条必须推进 last")
        assertTrue(shouldAdvanceGate(limit + 99, limit), "更靠后也必须推进")
    }

    @Test
    fun keepAndWakeLimitsDoNotDiffer() {
        // 两个闸的门限今天相同（都是 5），但常量分开定义以便各自调。
        assertEquals(WAKE_LOG_LIMIT, KEEP_LOG_LIMIT, "两个配额当前相同；若将来分道，本测试要跟着改")
    }

    @Test
    fun intervalIsWorstCaseRate() {
        // 「最坏每 5 分钟一行、一天 288 行」这句话的算术凭据。
        val perDay = 24L * 60 * 60 * 1000 / WAKE_LOG_INTERVAL_MS
        assertEquals(288L, perDay, "间隔 $WAKE_LOG_INTERVAL_MS 毫秒对应每天 $perDay 行")
    }
}
