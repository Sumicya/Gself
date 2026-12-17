package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WeakIdentityMapTest {
    private data class EqualKey(val value: Int)

    @Test
    fun keepsValuesSeparateForEqualButDistinctInstances() {
        val map = WeakIdentityMap<EqualKey, String>()
        val first = EqualKey(1)
        val second = EqualKey(1)

        assertEquals(first, second)
        map.put(first, "first")
        map.put(second, "second")

        assertEquals("first", map[first])
        assertEquals("second", map[second])
    }

    @Test
    fun replacesValueOnlyForTheSameInstance() {
        val map = WeakIdentityMap<EqualKey, String>()
        val key = EqualKey(7)

        assertNull(map.put(key, "before"))
        assertEquals("before", map.put(key, "after"))
        assertEquals("after", map[key])
    }
}
