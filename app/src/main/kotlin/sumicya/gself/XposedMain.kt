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
        runtime.installAll(HookPlan.systemServer())
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        val runtime = HookRuntime(this, param.defaultClassLoader)
        runtime.installAll(HookPlan.packageGroups(param.packageName, param.applicationInfo.sourceDir))
    }
}
