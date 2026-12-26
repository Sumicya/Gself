package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PackageFactsTest {
    @Test
    fun cachedReloadsAfterInvalidation() {
        var calls = 0
        val cached = Cached { calls++; 7 }
        assertEquals(7, cached.get())
        assertEquals(7, cached.get())
        assertEquals(1, calls)
        cached.invalidate()
        assertEquals(7, cached.get())
        assertEquals(2, calls)
    }

    @Test
    fun cachedKeepsFalseResult() {
        var calls = 0
        val cached = Cached { calls++; false }
        assertEquals(false, cached.get())
        assertEquals(false, cached.get())
        assertEquals(1, calls)
        cached.invalidate()
        assertEquals(false, cached.get())
        assertEquals(2, calls)
    }

    @Test
    fun fcmFixRequiresAnInstalledUid() {
        assertFalse(hasFcmFix { null })
        assertFalse(hasFcmFix { -1 })
        assertTrue(hasFcmFix { 10123 })
    }

    @Test
    fun cachedDoesNotStoreTransientFailure() {
        var calls = 0
        val cached = Cached { calls++; if (calls == 1) null else true }
        assertNull(cached.get())
        assertEquals(true, cached.get())
        assertEquals(2, calls)
    }
}
