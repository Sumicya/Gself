package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 限流闸的凭据。
 *
 * 2026-12-05 真机事故：`grep -c Gself` 四个 buffer 得 0，原因是旧版全设备累计只打 5 条就永远静默。
 * 现在前 [WAKE_LOG_LIMIT] 条无条件，之后每 [WAKE_LOG_INTERVAL_MS] 放一条。
 */
class LogGateTest {

    private val limit = WAKE_LOG_LIMIT
    private val interval = WAKE_LOG_INTERVAL_MS

    private fun allowed(n: Int, now: Long, last: Long = 0L) =
        wakeLogAllowed(n, now, last, limit, interval)

    @Test
    fun firstNAlwaysLog() {
        for (n in 1..limit) {
            assertTrue(allowed(n, 0L), "第 $n 条必须出声，前 $limit 条无条件")
            assertTrue(allowed(n, 999_999_999L), "第 $n 条不论时刻都必须出声")
        }
    }

    @Test
    fun silentWithinInterval() {
        val n = limit + 1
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
        assertTrue(allowed(limit, 0L, 0L), "第 $limit 条仍在无条件区间")
        assertFalse(allowed(limit + 1, 0L, 0L), "第 ${limit + 1} 条必须开始受闸")
    }

    @Test
    fun keepGateSharesRuleButHasIndependentLimit() {
        for (n in 1..KEEP_LOG_LIMIT) {
            assertTrue(wakeLogAllowed(n, 0L, 0L, KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS), "前 $KEEP_LOG_LIMIT 条必须出声，不受时间闸限制")
            assertTrue(wakeLogAllowed(n, 999_999_999L, 999_999_999L, KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS), "第 $n 条不论时刻都必须出声")
        }
        assertFalse(wakeLogAllowed(KEEP_LOG_LIMIT + 1, 1000L, 1000L, KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS), "超限且未到间隔：静默")
        assertTrue(wakeLogAllowed(KEEP_LOG_LIMIT + 1, 1000L + interval, 1000L, KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS), "超限但到间隔：放一条")
    }

    @Test
    fun gateAdvancesOnlyBeyondLimit() {
        for (n in 1..limit) {
            assertFalse(shouldAdvanceGate(n, limit), "第 $n 条不推进 last")
        }
        assertTrue(shouldAdvanceGate(limit + 1, limit), "第 ${limit + 1} 条必须推进 last")
        assertTrue(shouldAdvanceGate(limit + 99, limit), "更靠后也必须推进")
    }

    @Test
    fun keepAndWakeLimitsMatch() {
        assertEquals(WAKE_LOG_LIMIT, KEEP_LOG_LIMIT, "两个配额当前相同；若将来分道，本测试要跟着改")
    }

    @Test
    fun intervalIsWorstCaseRate() {
        val perDay = 24L * 60 * 60 * 1000 / WAKE_LOG_INTERVAL_MS
        assertEquals(288L, perDay, "间隔 $WAKE_LOG_INTERVAL_MS 毫秒对应每天 $perDay 行")
    }

    @Test
    fun statefulGateCountsAndThrottles() {
        var now = 1000L
        val gate = LogGate(limit = 2, intervalMs = 5000L, clock = { now })
        assertEquals(1, gate.hit(), "第 1 条")
        assertEquals(2, gate.hit(), "第 2 条")
        assertEquals(0, gate.hit(), "超限且未到间隔")
        now = 1001L
        assertEquals(0, gate.hit(), "仍未到间隔")
        now = 6000L
        assertEquals(5, gate.hit(), "到间隔，放行当前计数")
        assertEquals(0, gate.hit(), "同一时刻 CAS 被占，静默")
        now = 11_000L
        assertEquals(7, gate.hit(), "再次到间隔")
        assertEquals(7, gate.total(), "total 是命中次数，不是出声次数")
    }
}
