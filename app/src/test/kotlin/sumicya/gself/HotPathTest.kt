package sumicya.gself

import java.lang.management.ManagementFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HotPathTest {
    private val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun allocatedBytes(): Long = bean.getCurrentThreadAllocatedBytes()

    private fun measure(label: String, expected: Int, block: () -> Int): Long {
        val before = allocatedBytes()
        val actual = block()
        val used = allocatedBytes() - before
        assertEquals(expected, actual, "$label 判据结果不正确")
        println("HotPathTest $label: $used B")
        return used
    }

    @Test
    fun hotPathPredicatesDoNotAllocate() {
        assertTrue(bean.isThreadAllocatedMemorySupported, "JVM 不支持线程分配计数")
        assertTrue(bean.isThreadAllocatedMemoryEnabled, "线程分配计数被关闭")
        val push = "com.google.android.c2dm.intent.RECEIVE"
        val other = "android.intent.action.SCREEN_ON"
        val target = "com.example.app"
        val iterations = 40_000
        var warm = 0
        while (warm < 20_000) {
            Push.isPush(push)
            Push.isPush(other)
            Push.needsFlag(push, 0x10000000)
            Push.needsFlag(other, 0x10000000)
            Push.isTrustedGmsUid(110_123, 10_123)
            Push.isTrustedGmsUid(110_124, 10_123)
            Push.shouldBypassProxy(110_123, 10_123, push, target, target)
            Push.shouldBypassProxy(110_123, 10_123, other, target, target)
            warm++
        }

        val pushBytes = measure("isPush", iterations) {
            var i = 0
            var sink = 0
            while (i < iterations) {
                if (Push.isPush(push)) sink++
                if (Push.isPush(other)) sink++
                i++
            }
            sink
        }
        val flagBytes = measure("needsFlag", iterations) {
            var i = 0
            var sink = 0
            while (i < iterations) {
                if (Push.needsFlag(push, 0x10000000)) sink++
                if (Push.needsFlag(other, 0x10000000)) sink++
                i++
            }
            sink
        }
        val uidBytes = measure("isTrustedGmsUid", iterations) {
            var i = 0
            var sink = 0
            while (i < iterations) {
                if (Push.isTrustedGmsUid(110_123, 10_123)) sink++
                if (Push.isTrustedGmsUid(110_124, 10_123)) sink++
                i++
            }
            sink
        }
        val proxyBytes = measure("shouldBypassProxy", iterations) {
            var i = 0
            var sink = 0
            while (i < iterations) {
                if (Push.shouldBypassProxy(110_123, 10_123, push, target, target)) sink++
                if (Push.shouldBypassProxy(110_123, 10_123, other, target, target)) sink++
                i++
            }
            sink
        }

        val total = pushBytes + flagBytes + uidBytes + proxyBytes
        val beforeControl = allocatedBytes()
        val keepAll = ArrayList<Any>(20_000)
        for (i in 0 until 20_000) keepAll.add(ArrayList<String>(1).also { it.add("probe-$i") })
        val control = allocatedBytes() - beforeControl
        assertEquals(20_000, keepAll.size)
        println("HotPathTest total: $total B; positive control: $control B")
        assertTrue(control > 500_000, "阳性对照只量到 $control 字节，计量器未证实工作")
        assertTrue(total <= 8192, "热路径 320000 次纯判据调用分配了 $total 字节")
    }
}
