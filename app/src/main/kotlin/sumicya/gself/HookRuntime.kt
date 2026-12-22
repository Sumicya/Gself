package sumicya.gself

import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "Gself"

private val reflectedFields = object : ClassValue<ConcurrentHashMap<String, Field>>() {
    override fun computeValue(type: Class<*>): ConcurrentHashMap<String, Field> = ConcurrentHashMap()
}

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
        val cache = reflectedFields.get(owner)
        cache[name]?.let { return it }
        var current: Class<*>? = owner
        while (current != null) {
            current.declaredFields.firstOrNull { it.name == name }?.let {
                it.isAccessible = true
                return cache.putIfAbsent(name, it) ?: it
            }
            current = current.superclass
        }
        throw NoSuchFieldException("${owner.name}#$name")
    }

    fun value(instance: Any, name: String): Any? =
        runCatching { field(instance.javaClass, name).get(instance) }.getOrNull()

    fun intValue(instance: Any, name: String): Int? =
        runCatching { field(instance.javaClass, name).getInt(instance) }.getOrNull()

    fun parameterNames(target: Executable): Array<String?> =
        target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?): XposedInterface.HookHandle =
        api.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain -> body(chain) }

    fun hookAll(
        targets: Iterable<Executable>,
        body: (Executable, XposedInterface.Chain) -> Any?,
    ) = transaction {
        targets.forEach { target -> hook(target) { chain -> body(target, chain) } }
        check(!isEmpty()) { "没有可安装的 Hook 目标" }
    }
}

// 框架持有已安装的 Hook；句柄只用于安装失败时整组回滚，成功后即可丢弃。
internal class HookBatch(private val runtime: HookRuntime) {
    private val installed = ArrayList<XposedInterface.HookHandle>()

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?) {
        installed += runtime.hook(target, body)
    }

    fun isEmpty(): Boolean = installed.isEmpty()

    fun rollback() {
        installed.forEach { runCatching { it.unhook() } }
        installed.clear()
    }
}

internal inline fun <T> HookRuntime.transaction(block: HookBatch.() -> T): T {
    val batch = HookBatch(this)
    try {
        return batch.block()
    } catch (error: Throwable) {
        batch.rollback()
        throw error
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
