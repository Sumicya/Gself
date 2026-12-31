package sumicya.gself

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

// 安装结束后按组保留强引用。不同宿主入口可并发提交，回调不访问这个列表。
private val retainedHooks = Collections.synchronizedList(ArrayList<XposedInterface.HookHandle>())

internal class HookSkipped(val reason: String) : RuntimeException(reason)

internal fun parameterNames(target: Executable): Array<String?> {
    val parameters = target.parameters
    return Array(parameters.size) { index -> parameters[index].takeIf { it.isNamePresent }?.name }
}

internal inline fun <T> runCatchingNonFatal(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (error: Throwable) {
    if (error is VirtualMachineError || error is ThreadDeath) throw error
    Result.failure(error)
}

internal class HookRuntime(val api: XposedInterface, val loader: ClassLoader) {
    // 每个入口单独创建 runtime，installAll 串行安装各组。所有 hook 统一在这里登记。
    private val pending = ArrayList<XposedInterface.HookHandle>()

    fun install(name: String, block: HookRuntime.() -> Unit) = try {
        transaction(block)
        bootLog(api, "已安装：$name")
    } catch (error: Throwable) {
        if (error is VirtualMachineError || error is ThreadDeath) throw error
        if (error is HookSkipped && pending.isEmpty()) {
            bootLog(api, "已跳过：$name（${error.reason}）")
        } else {
            bootError(api, "Hook 组失败：$name，回滚后剩余 ${pending.size} 个句柄", error)
        }
    } finally {
        // 卸载失败的句柄仍然有效，和成功安装的句柄一样保留。
        if (pending.isNotEmpty()) {
            retainedHooks.addAll(pending)
            pending.clear()
        }
    }

    fun transaction(block: HookRuntime.() -> Unit) =
        pending.rollbackOnFailure({ it.unhook() }) { block() }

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

    private val hookHitFlags = ConcurrentHashMap<String, AtomicBoolean>()

    fun hook(target: Executable, body: (XposedInterface.Chain) -> Any?) {
        val key = "${target.declaringClass.name}#${target.name}"
        val logged = hookHitFlags.getOrPut(key) { AtomicBoolean() }
        pending += api.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                if (!logged.get() && logged.compareAndSet(false, true)) bootLog(api, "Hook 命中：$key")
                try {
                    body(chain)
                } catch (error: Throwable) {
                    bootError(api, "Hook 执行失败：$key", error)
                    throw error
                }
            }
    }

    // 上游 ByteJuno/fcmfix-coloros 的做法：ColorOS 的 AOT services.jar 会把短包装方法内联进调用方，
    // 只挂 Hook 不触发；先对调用方去优化，Hook 才会被调用。
    fun deoptimize(target: Executable): Boolean =
        runCatchingNonFatal { api.deoptimize(target) }.getOrDefault(false)

    fun hookAll(
        targets: Collection<Executable>,
        body: (XposedInterface.Chain) -> Any?,
    ) {
        check(targets.isNotEmpty()) { "可安装的 Hook 目标为空" }
        targets.forEach { target -> hook(target, body) }
    }
}

// 嵌套安装可以在释放宿主锁之前回滚。只撤销本层新增的句柄，按安装逆序执行。
internal inline fun <T> MutableList<T>.rollbackOnFailure(release: (T) -> Unit, block: () -> Unit) {
    val start = size
    try {
        block()
    } catch (error: Throwable) {
        for (index in lastIndex downTo start) {
            runCatchingNonFatal { release(this[index]) }
                .onSuccess { removeAt(index) }
                .onFailure { error.addSuppressed(it) }
        }
        throw error
    }
}
