package sumicya.gself

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

private class FieldSlot(val field: Field?)

private val reflectedFields = object : ClassValue<ConcurrentHashMap<String, FieldSlot>>() {
    override fun computeValue(type: Class<*>): ConcurrentHashMap<String, FieldSlot> = ConcurrentHashMap()
}

// HookRuntime 只是每次安装时的局部对象；句柄若只挂在它身上，安装函数返回后可能被回收。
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

    fun optionalType(name: String): Class<*>? = runCatchingNonFatal { type(name) }.getOrNull()

    fun firstType(names: List<String>): Class<*>? = names.firstNotNullOfOrNull { optionalType(it) }

    fun methods(owner: Class<*>, name: String, accept: (Method) -> Boolean = { true }): List<Method> =
        owner.declaredMethods.filter { it.name == name && accept(it) }.onEach { it.isAccessible = true }

    fun method(owner: Class<*>, name: String, accept: (Method) -> Boolean = { true }): Method {
        val found = methods(owner, name, accept)
        check(found.size == 1) { "${owner.name}#$name 匹配到 ${found.size} 个方法，拒绝猜测重载" }
        return found.single()
    }

    private fun findField(owner: Class<*>, name: String): Field? {
        val cache = reflectedFields.get(owner)
        cache[name]?.let { return it.field }
        var current: Class<*>? = owner
        while (current != null) {
            current.declaredFields.firstOrNull { it.name == name }?.let {
                it.isAccessible = true
                val slot = FieldSlot(it)
                return (cache.putIfAbsent(name, slot) ?: slot).field
            }
            current = current.superclass
        }
        cache.putIfAbsent(name, FieldSlot(null))
        return null
    }

    fun value(instance: Any, name: String): Any? {
        val field = findField(instance.javaClass, name) ?: return null
        return runCatchingNonFatal { field.get(instance) }.getOrNull()
    }

    fun intValue(instance: Any, name: String): Int? {
        val field = findField(instance.javaClass, name) ?: return null
        return runCatchingNonFatal { field.getInt(instance) }.getOrNull()
    }

    fun parameterNames(target: Executable): Array<String?> =
        target.parameters.map { if (it.isNamePresent) it.name else null }.toTypedArray()

    private val hookHitFlags = ConcurrentHashMap<String, AtomicBoolean>()

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?): XposedInterface.HookHandle {
        val key = "${target.declaringClass.name}#${target.name}"
        val logged = hookHitFlags.getOrPut(key) { AtomicBoolean() }
        val handle = api.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                if (!logged.get() && logged.compareAndSet(false, true)) bootLog(api, "Hook 命中：$key")
                try {
                    body(chain)
                } catch (error: Throwable) {
                    bootError(api, "Hook 执行：$key", error)
                    throw error
                }
            }
        // 不依赖框架是否长期持有；模块自己留一份强引用，代价只是每进程几十个对象。
        retainedHooks += handle
        return handle
    }

    // 上游 ByteJuno/fcmfix-coloros 的做法：ColorOS 的 AOT services.jar 会把短包装方法内联进调用方，
    // 只挂 Hook 不触发；先对调用方去优化，Hook 才会被调用。
    fun deoptimize(target: Executable): Boolean =
        runCatchingNonFatal { api.deoptimize(target) }.getOrDefault(false)

    fun hookAll(
        targets: Iterable<Executable>,
        body: (XposedInterface.Chain) -> Any?,
    ) = transaction {
        targets.forEach { target -> hook(target, body) }
        check(!isEmpty()) { "可安装的 Hook 目标为空" }
    }
}

// 句柄由 retainedHooks 长期持有；HookBatch 只负责安装异常时整组回滚。
internal class HookBatch(private val runtime: HookRuntime) {
    private val installed = ArrayList<XposedInterface.HookHandle>()

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?) {
        installed += runtime.hook(target, body)
    }

    fun isEmpty(): Boolean = installed.isEmpty()

    fun rollback() {
        installed.forEach {
            retainedHooks.remove(it)
            runCatchingNonFatal { it.unhook() }
        }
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
