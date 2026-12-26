package sumicya.gself

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal const val WAKE_LOG_LIMIT = 5
internal const val KEEP_LOG_LIMIT = 5
internal const val WAKE_LOG_INTERVAL_MS = 5 * 60 * 1000L

internal fun wakeLogAllowed(n: Int, now: Long, last: Long, limit: Int, intervalMs: Long): Boolean =
    n <= limit || now - last >= intervalMs

internal fun shouldAdvanceGate(n: Int, limit: Int): Boolean = n > limit

// 只放行前 limit 条：诊断日志用于确认真实调用，不需要持续刷屏。
internal class FirstN(private val limit: Int) {
    private val count = AtomicInteger()

    fun allow(): Boolean = count.get() < limit && count.incrementAndGet() <= limit
}

internal class LogGate(
    private val limit: Int,
    private val intervalMs: Long,
    private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private val count = AtomicInteger()
    private val lastAt = AtomicLong()

    fun hit(): Int {
        val n = count.incrementAndGet()
        if (!shouldAdvanceGate(n, limit)) return n
        val now = clock()
        val last = lastAt.get()
        if (!wakeLogAllowed(n, now, last, limit, intervalMs)) return 0
        return if (lastAt.compareAndSet(last, now)) n else 0
    }

    fun total(): Int = count.get()
}
