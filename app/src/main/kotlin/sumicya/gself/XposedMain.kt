package sumicya.gself

import android.os.Build
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

internal const val GMS = "com.google.android.gms"
internal const val GBOARD = "com.google.android.inputmethod.latin"

class XposedMain : XposedModule() {
    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        val runtime = HookRuntime(this, param.classLoader)
        bootLog(this, "Gself system_server：Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        val fcmFixPresent = hasFcmFix()
        if (fcmFixPresent) bootLog(this, "检测到 FCMFix，跳过重叠的 FCM/Oplus Hook 组")
        runtime.installAll(HookPlan.systemServer(fcmFixPresent))
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (param.packageName != GMS && param.packageName != GBOARD) return
        bootLog(this, "包入口：${param.packageName}")
        val runtime = HookRuntime(this, param.defaultClassLoader)
        val info = param.applicationInfo
        val apkPaths = buildList {
            if (info.sourceDir.isNotBlank()) add(info.sourceDir)
            info.splitSourceDirs?.filter { it.isNotBlank() }?.let { addAll(it) }
        }
        runtime.installAll(HookPlan.packageGroups(param.packageName, apkPaths))
    }
}
