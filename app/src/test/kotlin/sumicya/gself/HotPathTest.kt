package sumicya.gself

import java.lang.management.ManagementFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HotPathTest {
    private val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun allocatedBytes(): Long = bean.getCurrentThreadAllocatedBytes()

    @Test
    fun hotPathPredicatesDoNotAllocate() {
        assertTrue(bean.isThreadAllocatedMemorySupported, "JVM 不支持线程分配计数")
        assertTrue(bean.isThreadAllocatedMemoryEnabled, "线程分配计数被关闭")
        val push = "com.google.android.c2dm.intent.RECEIVE"
        val other = "android.intent.action.SCREEN_ON"
        val target = "com.example.app"

        fun batch(times: Int) {
            var sink = 0
            for (i in 0 until times) {
                if (Push.needsFlag(push, 0x10000000)) sink++
                if (Push.needsFlag(other, 0x10000000)) sink++
                if (Push.isPush(push)) sink++
                if (Push.isPush(other)) sink++
                if (Push.isTrustedGmsUid(110_123, 10_123)) sink++
                if (Push.isTrustedGmsUid(110_124, 10_123)) sink++
                if (Push.shouldBypassProxy(110_123, 10_123, push, target, target)) sink++
                if (Push.shouldBypassProxy(110_123, 10_123, other, target, target)) sink++
            }
            assertEquals(times * 4, sink)
        }

        batch(20_000)
        val before = allocatedBytes()
        batch(40_000)
        val used = allocatedBytes() - before

        val beforeControl = allocatedBytes()
        val keepAll = ArrayList<Any>(20_000)
        for (i in 0 until 20_000) keepAll.add(ArrayList<String>(1).also { it.add("probe-$i") })
        val control = allocatedBytes() - beforeControl
        println("HotPathTest: 320000 次纯判据调用分配 $used B；阳性对照分配 $control B")
        assertEquals(20_000, keepAll.size)
        assertTrue(control > 500_000, "阳性对照只量到 $control 字节，计量器未证实工作")
        assertTrue(used <= 8192, "热路径调用分配了 $used 字节")
    }
}
