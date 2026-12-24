package sumicya.gself

import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference

/**
 * Weak-key map with reference-identity semantics.
 *
 * WeakHashMap uses equals/hashCode, which is incorrect when metadata belongs
 * to one particular runtime object rather than to an equivalent object.
 */
internal class WeakIdentityMap<K : Any, V> {
    private class Key<T : Any>(value: T, queue: ReferenceQueue<T>?) : WeakReference<T>(value, queue) {
        private val identityHash = System.identityHashCode(value)

        override fun hashCode(): Int = identityHash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Key<*>) return false
            val value = get() ?: return false
            return value === other.get()
        }
    }

    private val queue = ReferenceQueue<K>()
    private val entries = HashMap<Key<K>, V>()

    @Synchronized
    operator fun get(key: K): V? {
        expungeStaleEntries()
        return entries[Key(key, null)]
    }

    @Synchronized
    fun put(key: K, value: V): V? {
        expungeStaleEntries()
        return entries.put(Key(key, queue), value)
    }

    @Synchronized
    fun remove(key: K): V? {
        expungeStaleEntries()
        return entries.remove(Key(key, null))
    }

    private fun expungeStaleEntries() {
        while (true) {
            @Suppress("UNCHECKED_CAST")
            val stale = queue.poll() as? Key<K> ?: return
            entries.remove(stale)
        }
    }
}
