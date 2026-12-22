package sumicya.gself

import android.util.Log
import io.github.libxposed.api.XposedInterface

private const val TAG = "Gself"

internal fun bootLog(api: XposedInterface, message: String) {
    Log.i(TAG, message)
    runCatching { api.log(Log.INFO, TAG, "[gself] $message") }
}

internal fun bootError(api: XposedInterface, group: String, error: Throwable) {
    val detail = error.toString()
    Log.e(TAG, "Hook 组失败：$group（$detail）", error)
    runCatching { api.log(Log.ERROR, TAG, "[gself] Hook 组失败：$group（$detail）", error) }
}

internal fun eventLog(message: String) {
    Log.d(TAG, message)
}
