package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HookPlanTest {
    @Test
    fun systemServerGroupsAreUnique() {
        val groups = HookPlan.systemServer()
        assertEquals(8, groups.size)
        assertEquals(groups.size, groups.map { it.name }.toSet().size)
    }

    @Test
    fun packageGroupsMatchTargets() {
        assertEquals(1, HookPlan.packageGroups(GMS, listOf("/tmp/gms.apk")).size)
        assertEquals(4, HookPlan.packageGroups(GBOARD, listOf("/tmp/gboard.apk")).size)
        assertEquals(0, HookPlan.packageGroups("com.example", listOf("/tmp/app.apk")).size)
    }

    @Test
    fun systemServerGroupsKeepInstallOrder() {
        assertEquals(
            listOf(
                "AMS FCM 广播与 ColorOS 限制广播",
                "通知保留",
                "OplusProxyWakeLock 解冻",
                "Oplus 自启动 FCM 闸门",
                "Oplus 广播代理",
                "Hans GMS 观察器限制",
                "Hans GMS 策略查询",
                "Oplus Google 防火墙",
            ),
            HookPlan.systemServer().map { it.name },
        )
    }

    @Test
    fun fcmFixSkipsOverlappingGroups() {
        assertEquals(
            listOf(
                "AMS FCM 广播与 ColorOS 限制广播",
                "通知保留",
                "Hans GMS 观察器限制",
                "Hans GMS 策略查询",
                "Oplus Google 防火墙",
            ),
            HookPlan.systemServer(true).map { it.name },
        )
    }

    @Test
    fun gboardGroupsKeepQueryBeforeConfig() {
        assertEquals(
            listOf("Gboard 剪贴板查询", "Gboard 剪贴板配置", "Gboard 剪贴板 UI", "Gboard 剪贴板布局"),
            HookPlan.packageGroups(GBOARD, listOf("/tmp/gboard.apk")).map { it.name },
        )
    }
}
