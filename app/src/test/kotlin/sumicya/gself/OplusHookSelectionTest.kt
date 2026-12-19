package sumicya.gself

import android.os.WorkSource
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OplusHookSelectionTest {
    private class ThreeArgumentTarget {
        fun unfreezeIfNeed(uid: Int, source: WorkSource, tag: String) = Unit
    }

    private class FourArgumentTarget {
        fun unfreezeIfNeed(uid: Int, source: WorkSource, tag: String, owner: String) = Unit
    }

    private class BothArgumentTargets {
        fun unfreezeIfNeed(uid: Int, source: WorkSource, tag: String) = Unit
        fun unfreezeIfNeed(uid: Int, source: WorkSource, tag: String, owner: String) = Unit
    }

    private class GoogleRestrictionTargets {
        fun isGoogleRestricInfoOn(uid: Int): Boolean = uid > 0
        fun isGoogleRestricInfoOn(uid: Long): Boolean = uid > 0
        fun isGoogleRestricInfoOn(uid: Int, userId: Int): Boolean = uid > userId
    }

    @Test
    fun selectsOnlyTheExactHansRestrictionQuerySignature() {
        val selected = selectGoogleRestrictionChecks(GoogleRestrictionTargets::class.java.declaredMethods)
        assertEquals(listOf(Int::class.javaPrimitiveType), selected.map { it.parameterTypes.singleOrNull() })
        assertEquals("isGoogleRestricInfoOn", selected.single().name)
    }

    @Test
    fun toleratesRomWithoutHansRestrictionQuery() {
        assertEquals(emptyList<Method>(), selectGoogleRestrictionChecks(emptyArray()))
    }

    @Test
    fun selectsTheFourArgumentColorOsSignatureWhenAvailable() {
        val selected = selectUnfreezeMethod(BothArgumentTargets::class.java.declaredMethods, WorkSource::class.java)
        assertEquals(4, selected?.parameterCount)
    }

    @Test
    fun fallsBackToTheExactThreeArgumentSignature() {
        val selected = selectUnfreezeMethod(ThreeArgumentTarget::class.java.declaredMethods, WorkSource::class.java)
        assertEquals(3, selected?.parameterCount)
    }

    @Test
    fun rejectsMissingOrAmbiguousSignatures() {
        assertNull(selectUnfreezeMethod(emptyArray(), WorkSource::class.java))
        val method = FourArgumentTarget::class.java.declaredMethods.single()
        assertNull(selectUnfreezeMethod(arrayOf(method, method), WorkSource::class.java))
    }
    @Test
    fun cachesMissingBatteryPackageUntilInvalidated() {
        val cache = AtomicReference<Boolean?>()
        var lookups = 0
        val lookup = {
            lookups++
            false
        }

        assertEquals(false, cachedBatterySwitchUnavailable(cache, lookup))
        assertEquals(false, cachedBatterySwitchUnavailable(cache, lookup))
        assertEquals(1, lookups)

        cache.set(null)
        assertEquals(false, cachedBatterySwitchUnavailable(cache, lookup))
        assertEquals(2, lookups)
    }

    @Test
    fun doesNotCacheTransientBatteryLookupFailure() {
        val cache = AtomicReference<Boolean?>()
        var lookups = 0
        val lookup = {
            lookups++
            if (lookups == 1) null else true
        }

        assertNull(cachedBatterySwitchUnavailable(cache, lookup))
        assertEquals(true, cachedBatterySwitchUnavailable(cache, lookup))
        assertEquals(2, lookups)
    }

    @Test
    fun cachesMissingPackageUidUntilInvalidated() {
        val cache = ConcurrentHashMap<String, Int>()
        var lookups = 0
        val lookup = {
            lookups++
            -1
        }

        assertNull(cachedPackageUid(cache, "missing.package", lookup))
        assertNull(cachedPackageUid(cache, "missing.package", lookup))
        assertEquals(1, lookups)

        cache.remove("missing.package")
        assertNull(cachedPackageUid(cache, "missing.package", lookup))
        assertEquals(2, lookups)
    }

    @Test
    fun doesNotCacheTransientPackageUidLookupFailure() {
        val cache = ConcurrentHashMap<String, Int>()
        var lookups = 0
        val lookup = {
            lookups++
            if (lookups == 1) null else 12_345
        }

        assertNull(cachedPackageUid(cache, "late.package", lookup))
        assertEquals(12_345, cachedPackageUid(cache, "late.package", lookup))
        assertEquals(2, lookups)
    }

}
