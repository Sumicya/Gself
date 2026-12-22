package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PackageFactsTest {
    @Test
    fun cachedIntReloadsAfterInvalidation() {
        var calls = 0
        val cached = CachedInt { calls++; 7 }
        assertEquals(7, cached.get())
        assertEquals(7, cached.get())
        assertEquals(1, calls)
        cached.invalidate()
        assertEquals(7, cached.get())
        assertEquals(2, calls)
    }
}
