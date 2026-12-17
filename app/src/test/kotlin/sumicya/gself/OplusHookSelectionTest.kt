package sumicya.gself

import android.os.WorkSource
import java.lang.reflect.Method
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
        fun unrelated(uid: Int): Boolean = uid > 0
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
}
