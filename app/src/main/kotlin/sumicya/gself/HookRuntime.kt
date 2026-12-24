package sumicya.gself

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private val reflectedFields = object : ClassValue<ConcurrentHashMap<String, Field>>() {
    override fun computeValue(type: Class<*>): ConcurrentHashMap<String, Field> = ConcurrentHashMap()
}

// HookRuntime 只是每次安装时的局部对象；句柄若只挂在它身上，安装函数返回后可被回收。
private val retainedHooks = CopyOnWriteArrayList<XposedInterface.HookHandle>()

internal class HookSkipped(val reason: String) : RuntimeException(reason)

internal inline fun <T> runCatchingNonFatal(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (error: Throwable) {
    if (error is VirtualMachineError || error is ThreadDeath) throw error
    Result.failure(error)
}

internal class HookRuntime(val api: XposedInterface, val loader: ClassLoader) {
    fun install(name: String, block: HookRuntime.() -> Unit): Boolean = try {
        block()
        bootLog(api, "已安装：$name")
        true
    } catch (skip: HookSkipped) {
        bootLog(api, "已跳过：$name（${skip.reason}）")
        false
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
        runCatchingNonFatal { field(instance.javaClass, name).get(instance) }.getOrNull()

    fun intValue(instance: Any, name: String): Int? =
        runCatchingNonFatal { field(instance.javaClass, name).getInt(instance) }.getOrNull()

    fun parameterNames(target: Executable): Array<String?> =
        target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()

    private val hookHits = ConcurrentHashMap<String, AtomicInteger>()

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?): XposedInterface.HookHandle {
        val key = "${target.declaringClass.name}#${target.name}"
        val handle = api.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val hit = hookHits.getOrPut(key) { AtomicInteger() }.incrementAndGet()
                if (hit == 1) bootLog(api, "Hook 命中：$key")
                try {
                    body(chain)
                } catch (error: Throwable) {
                    bootError(api, "Hook 执行：$key", error)
                    throw error
                }
            }
        // 句柄必须由模块长期持有；HookRuntime 局部实例返回后会被回收。
        retainedHooks += handle
        return handle
    }

    fun hookAll(
        targets: Iterable<Executable>,
        body: (Executable, XposedInterface.Chain) -> Any?,
    ) = transaction {
        targets.forEach { target -> hook(target) { chain -> body(target, chain) } }
        check(!isEmpty()) { "可安装的 Hook 目标为空" }
    }
}

// 框架持有已安装的 Hook；句柄只用于安装异常时整组回滚，成功后即可丢弃。
internal class HookBatch(private val runtime: HookRuntime) {
    private val installed = ArrayList<XposedInterface.HookHandle>()

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?) {
        installed += runtime.hook(target, body)
    }

    fun isEmpty(): Boolean = installed.isEmpty()

    fun rollback() {
        installed.forEach { runCatchingNonFatal { it.unhook() } }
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
