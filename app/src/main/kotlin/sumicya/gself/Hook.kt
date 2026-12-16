package sumicya.gself

import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method

private const val TAG = "Gself"

internal class HookRuntime(val api: XposedInterface, val loader: ClassLoader) {
    fun install(name: String, block: HookRuntime.() -> Unit): Boolean = try {
        block()
        bootLog(api, "已安装：$name")
        true
    } catch (error: Throwable) {
        if (error is VirtualMachineError || error is ThreadDeath) throw error
        bootError(api, name, error)
        false
    }

    fun type(name: String): Class<*> = Class.forName(name, false, loader)

    fun methods(owner: Class<*>, name: String, accept: (Method) -> Boolean = { true }): List<Method> =
        owner.declaredMethods.filter { it.name == name && accept(it) }.onEach { it.isAccessible = true }

    fun method(owner: Class<*>, name: String, accept: (Method) -> Boolean = { true }): Method {
        val found = methods(owner, name, accept)
        check(found.size == 1) { "${owner.name}#$name 匹配到 ${found.size} 个方法，拒绝猜测重载" }
        return found.single()
    }

    fun field(owner: Class<*>, name: String): Field {
        var current: Class<*>? = owner
        while (current != null) {
            current.declaredFields.firstOrNull { it.name == name }?.let {
                it.isAccessible = true
                return it
            }
            current = current.superclass
        }
        throw NoSuchFieldException("${owner.name}#$name")
    }

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?): XposedInterface.HookHandle =
        api.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain -> body(chain) }

    fun hookAll(
        targets: Iterable<Executable>,
        body: (Executable, XposedInterface.Chain) -> Any?,
    ): List<XposedInterface.HookHandle> {
        val handles = ArrayList<XposedInterface.HookHandle>()
        try {
            targets.forEach { target -> handles += hook(target) { chain -> body(target, chain) } }
            check(handles.isNotEmpty()) { "没有可安装的 Hook 目标" }
            return handles
        } catch (error: Throwable) {
            handles.forEach { runCatching { it.unhook() } }
            throw error
        }
    }
}

internal fun bootLog(api: XposedInterface, message: String) {
    Log.i(TAG, message)
    runCatching { api.log(Log.INFO, TAG, "[gself] $message") }
}

internal fun bootError(api: XposedInterface, group: String, error: Throwable) {
    Log.e(TAG, "Hook 组失败：$group", error)
    runCatching { api.log(Log.ERROR, TAG, "[gself] Hook 组失败：$group", error) }
}

internal fun eventLog(message: String) {
    Log.d(TAG, message)
}

internal fun intentParameterIndex(types: Array<out Class<*>>, names: Array<String?>): Int? {
    val candidates = types.indices.filter { types[it].name == "android.content.Intent" }
    val named = candidates.filter { names.getOrNull(it) == "intent" }
    return when {
        named.size == 1 -> named.single()
        candidates.size == 1 -> candidates.single()
        else -> null
    }
}

internal fun namedOrTypedIndex(
    types: Array<out Class<*>>, names: Array<String?>, name: String, type: Class<*>, fallback: Int? = null,
): Int? {
    val named = types.indices.filter { types[it] == type && names.getOrNull(it) == name }
    if (named.size == 1) return named.single()
    if (named.size > 1) return null
    return fallback?.takeIf { types.getOrNull(it) == type }
}
