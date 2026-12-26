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
    private class Key<T : Any>(value: T, queue: ReferenceQueue<T>) : WeakReference<T>(value, queue) {
        private val identityHash = System.identityHashCode(value)

        override fun hashCode(): Int = identityHash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            val value = get() ?: return false
            return when (other) {
                is LookupKey -> value === other.target
                is Key<*> -> value === other.get()
                else -> false
            }
        }
    }

    private class LookupKey {
        var target: Any? = null
        var hash: Int = 0

        override fun hashCode(): Int = hash

        override fun equals(other: Any?): Boolean =
            other is Key<*> && target === other.get()
    }

    private val queue = ReferenceQueue<K>()
    private val entries = HashMap<Any, V>()
    private val lookup = LookupKey()

    @Synchronized
    operator fun get(key: K): V? {
        expungeStaleEntries()
        return withLookup(key) { entries[lookup] }
    }

    @Synchronized
    fun put(key: K, value: V): V? {
        expungeStaleEntries()
        return entries.put(Key(key, queue), value)
    }

    @Synchronized
    fun remove(key: K): V? {
        expungeStaleEntries()
        return withLookup(key) { entries.remove(lookup) }
    }

    private inline fun <R> withLookup(key: K, block: () -> R): R {
        lookup.target = key
        lookup.hash = System.identityHashCode(key)
        return try {
            block()
        } finally {
            lookup.target = null
        }
    }

    private fun expungeStaleEntries() {
        while (true) {
            @Suppress("UNCHECKED_CAST")
            val stale = queue.poll() as? Key<K> ?: return
            entries.remove(stale)
        }
    }
}
