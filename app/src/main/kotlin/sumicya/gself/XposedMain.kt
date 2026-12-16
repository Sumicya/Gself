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
        runtime.install("AMS FCM 广播与 ColorOS 限制广播") { installBroadcastHooks() }
        runtime.install("通知保留") { installNotificationHook() }
        installOplusHooks(runtime)
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        val runtime = HookRuntime(this, param.defaultClassLoader)
        when (param.packageName) {
            GMS -> runtime.install("Google 通行密钥解限") {
                PasskeyHook.install(this, param.applicationInfo.sourceDir)
            }
            GBOARD -> {
                runtime.install("Gboard 剪贴板查询") { GboardHooks.installQuery(this) }
                runtime.install("Gboard 剪贴板配置") { GboardHooks.installConfig(this) }
            }
        }
    }
}
