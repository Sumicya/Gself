package sumicya.gself

import android.util.Log
import io.github.libxposed.api.XposedInterface

private const val TAG = "Gself"

// LSPosed 只在首次回调里给 api 引用；事件日志也要落到模块日志文件，
// 否则 probe 文档里的 grep 模式永远抓不到（这些行过去只进 logcat）。
@Volatile private var logApi: XposedInterface? = null

internal fun bootLog(api: XposedInterface, message: String) {
    logApi = api
    Log.i(TAG, message)
    runCatching { api.log(Log.INFO, TAG, "[gself] $message") }
}

internal fun bootError(api: XposedInterface, group: String, error: Throwable) {
    val detail = error.toString()
    Log.e(TAG, "Hook 组失败：$group（$detail）", error)
    runCatching { api.log(Log.ERROR, TAG, "[gself] Hook 组失败：$group（$detail）", error) }
}

internal fun eventLog(message: String) {
    Log.i(TAG, message)
    logApi?.let { api -> runCatching { api.log(Log.INFO, TAG, "[gself] $message") } }
}
