package sumicya.gself

import android.os.Build
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

internal const val GMS = "com.google.android.gms"
internal const val GBOARD = "com.google.android.inputmethod.latin"

class XposedMain : XposedModule() {
    // 进程级证据：Gboard 这类宿主若根本没被注入，后面所有 Hook 日志都不会出现，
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

    // 用 onPackageReady + classLoader：onPackageLoaded 早于 AppComponentFactory 实例化，
    // 宿主若自定义 classloader，defaultClassLoader 挂到的类不是运行期实际调用的那一份。
    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != GMS && param.packageName != GBOARD) return
        if (!param.isFirstPackage) return
        bootLog(this, "包入口：${param.packageName}")
        val runtime = HookRuntime(this, param.classLoader)
        val info = param.applicationInfo
        val apkPaths = buildList {
            if (info.sourceDir.isNotBlank()) add(info.sourceDir)
            info.splitSourceDirs?.filter { it.isNotBlank() }?.let { addAll(it) }
        }
        runtime.installAll(HookPlan.packageGroups(param.packageName, apkPaths))
    }
}
