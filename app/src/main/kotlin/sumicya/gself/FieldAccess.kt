package sumicya.gself

import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

private class FieldSlot(val field: Field?)

// 字段反射层：按「类 + 字段名」缓存查找结果，缺失字段也记负缓存，
// 避免热路径上反复抛 NoSuchFieldException 并重扫继承链。
private val reflectedFields = object : ClassValue<ConcurrentHashMap<String, FieldSlot>>() {
    override fun computeValue(type: Class<*>): ConcurrentHashMap<String, FieldSlot> = ConcurrentHashMap()
}

internal object FieldAccess {
    fun value(instance: Any, name: String): Any? {
        val field = findField(instance.javaClass, name) ?: return null
        return runCatchingNonFatal { field.get(instance) }.getOrNull()
    }

    fun intValue(instance: Any, name: String): Int? {
        val field = findField(instance.javaClass, name) ?: return null
        return runCatchingNonFatal { field.getInt(instance) }.getOrNull()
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
}
