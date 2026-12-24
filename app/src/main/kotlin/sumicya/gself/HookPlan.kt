package sumicya.gself

internal data class HookGroup(val name: String, val install: HookRuntime.() -> Unit)

internal object HookPlan {
    // 装了别的 FCM 修复模块不等于它会生效：按「已安装」就撤掉自己这组，会让设备在对方没启用时彻底失能。
    // 因此无论检测结果如何都装全 8 组，检测结果只写进日志。
    fun systemServer(): List<HookGroup> = listOf(
        HookGroup("AMS FCM 广播与 ColorOS 限制广播") { installBroadcastHooks() },
        HookGroup("通知保留") { installNotificationHook() },
        HookGroup("OplusProxyWakeLock 解冻") { installOplusWakeLock() },
        HookGroup("Oplus 自启动 FCM 闸门") { installOplusStartupGate() },
        HookGroup("Oplus 广播代理") { installOplusProxyBroadcast() },
        HookGroup("Hans GMS 观察器限制") { installHansGmsRestrictions() },
        HookGroup("Hans GMS 策略查询") { installHansGmsStrategyOverride() },
        HookGroup("Oplus Google 防火墙") { installGoogleFirewall() },
    )

    fun packageGroups(packageName: String, apkPaths: List<String>): List<HookGroup> = when (packageName) {
        GMS -> listOf(HookGroup("Google 通行密钥解限") { installPasskey(apkPaths) })
        GBOARD -> listOf(
            HookGroup("Gboard 剪贴板查询") { installGboardQuery() },
            HookGroup("Gboard 剪贴板配置") { installGboardConfig(apkPaths) },
            HookGroup("Gboard 剪贴板 UI") { installGboardUiProbe(apkPaths) },
            HookGroup("Gboard 剪贴板布局") { installGboardLayoutProbe(apkPaths) },
        )
        else -> emptyList()
    }
}

internal fun HookRuntime.installAll(groups: List<HookGroup>): Int =
    groups.count { install(it.name, it.install) }
