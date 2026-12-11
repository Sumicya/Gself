package sumicya.gself

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal const val WAKE_LOG_LIMIT = 5
internal const val KEEP_LOG_LIMIT = 5
internal const val WAKE_LOG_INTERVAL_MS = 5 * 60 * 1000L

/**
 * 出声判据（纯函数）：前 [limit] 条无条件，之后与上次出声至少隔 [intervalMs]。
 * 热路径日志共用这一条规则；纯函数是为了能在 JVM 单测里直接钉住。
 */
internal fun wakeLogAllowed(n: Int, now: Long, last: Long, limit: Int, intervalMs: Long): Boolean =
    n <= limit || now - last >= intervalMs

/** 抢闸判据（纯函数）：超限后才推进 last；前 [limit] 条不动闸。 */
internal fun shouldAdvanceGate(n: Int, limit: Int): Boolean = n > limit


/**
 * 热路径限流闸：前 [limit] 条放行，之后每 [intervalMs] 放行一条（CAS 抢占）。
 * 只计数/取时钟/比较，不分配对象。
 */
internal class LogGate(
    private val limit: Int,
    private val intervalMs: Long,
    private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    private val count = AtomicInteger()
    private val lastAt = AtomicLong()

    /** 记一次命中；返回本次应出声的序号，静默时返回 0。 */
    fun hit(): Int {
        val n = count.incrementAndGet()
        val now = clock()
        val last = lastAt.get()
        if (!wakeLogAllowed(n, now, last, limit, intervalMs)) return 0
        if (!shouldAdvanceGate(n, limit)) return n
        return if (lastAt.compareAndSet(last, now)) n else 0
    }

    fun total(): Int = count.get()
}
