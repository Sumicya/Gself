package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LogGateTest {
    private val limit = WAKE_LOG_LIMIT
    private val interval = WAKE_LOG_INTERVAL_MS

    private fun allowed(n: Int, now: Long, last: Long = 0L) =
        wakeLogAllowed(n, now, last, limit, interval)

    @Test
    fun firstNAlwaysLog() {
        for (n in 1..limit) {
            assertTrue(allowed(n, 0L))
            assertTrue(allowed(n, 999_999_999L))
        }
    }

    @Test
    fun silentWithinInterval() {
        val n = limit + 1
        assertFalse(allowed(n, 1000L, 1000L))
        assertFalse(allowed(n, 1000L + interval - 1, 1000L))
    }

    @Test
    fun logsAtAndAfterInterval() {
        val n = limit + 1
        assertTrue(allowed(n, 1000L + interval, 1000L))
        assertTrue(allowed(n, 1000L + interval * 3, 1000L))
    }

    @Test
    fun beyondLimitIsGated() {
        assertTrue(allowed(limit, 0L, 0L))
        assertFalse(allowed(limit + 1, 0L, 0L))
    }

    @Test
    fun keepGateUsesIndependentQuota() {
        for (n in 1..KEEP_LOG_LIMIT) {
            assertTrue(wakeLogAllowed(n, 0L, 0L, KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS))
        }
        assertFalse(wakeLogAllowed(KEEP_LOG_LIMIT + 1, 1000L, 1000L, KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS))
        assertTrue(wakeLogAllowed(KEEP_LOG_LIMIT + 1, 1000L + interval, 1000L, KEEP_LOG_LIMIT, WAKE_LOG_INTERVAL_MS))
    }

    @Test
    fun gateAdvancesOnlyBeyondLimit() {
        for (n in 1..limit) assertFalse(shouldAdvanceGate(n, limit))
        assertTrue(shouldAdvanceGate(limit + 1, limit))
        assertTrue(shouldAdvanceGate(limit + 99, limit))
    }

    @Test
    fun keepAndWakeLimitsMatch() {
        assertEquals(WAKE_LOG_LIMIT, KEEP_LOG_LIMIT)
    }

    @Test
    fun intervalHasExpectedDailyRate() {
        assertEquals(288L, 24L * 60 * 60 * 1000 / WAKE_LOG_INTERVAL_MS)
    }

    @Test
    fun firewallRejectLogsAreRateLimited() {
        var now = 1_000L
        val gate = LogGate(limit = 2, intervalMs = 5_000L, clock = { now })

        assertTrue(firewallRejectLogAllowed(gate))
        assertTrue(firewallRejectLogAllowed(gate))
        assertFalse(firewallRejectLogAllowed(gate))
        now = 4_999L
        assertFalse(firewallRejectLogAllowed(gate))
        now = 5_000L
        assertTrue(firewallRejectLogAllowed(gate))
        now = 9_999L
        assertFalse(firewallRejectLogAllowed(gate))
        now = 10_000L
        assertTrue(firewallRejectLogAllowed(gate))
        assertFalse(firewallRejectLogAllowed(gate))
    }

    @Test
    fun statefulGateCountsAndThrottles() {
        var now = 1000L
        val gate = LogGate(limit = 2, intervalMs = 5000L, clock = { now })
        assertEquals(1, gate.hit())
        assertEquals(2, gate.hit())
        assertEquals(0, gate.hit())
        now = 1001L
        assertEquals(0, gate.hit())
        now = 6000L
        assertEquals(5, gate.hit())
        assertEquals(0, gate.hit())
        now = 11_000L
        assertEquals(7, gate.hit())
        assertEquals(7, gate.total())
    }
}
