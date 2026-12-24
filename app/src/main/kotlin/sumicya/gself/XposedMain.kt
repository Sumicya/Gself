package sumicya.gself

import android.content.pm.ApplicationInfo
import android.os.Build
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

internal const val GMS = "com.google.android.gms"

class XposedMain : XposedModule() {
    // 进程级证据：宿主若根本没被注入，后面所有 Hook 日志都不会出现，
    // 只靠「包入口」分不清「没注入」和「注入了但没匹配到」。
    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        bootLog(this, "注入：${param.processName}（system_server=${param.isSystemServer()}）")
    }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        val runtime = HookRuntime(this, param.classLoader)
        bootLog(this, "Gself system_server：Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        if (hasFcmFix()) {
            bootLog(this, "另有 FCM 修复模块已安装：本模块仍装全组；若 FCM 行为异常，先停用其中一个模块")
        }
        runtime.installAll(HookPlan.systemServer())
    }

    // 250 版的通行密钥在 onPackageLoaded 就挂上；改到 onPackageReady 后 odh 实例已构造，
    // 构造器 Hook 抓不到 origin，解析器只看到 null。GMS 仍在这里早挂。
    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (param.packageName != GMS) return
        bootLog(this, "包入口（early）：${param.packageName}")
        val runtime = HookRuntime(this, param.defaultClassLoader)
        runtime.installAll(HookPlan.packageGroups(GMS, apkPathsOf(param.applicationInfo)))
    }

    private fun apkPathsOf(info: ApplicationInfo): List<String> = buildList {
        if (info.sourceDir.isNotBlank()) add(info.sourceDir)
        info.splitSourceDirs?.filter { it.isNotBlank() }?.let { addAll(it) }
    }
}
