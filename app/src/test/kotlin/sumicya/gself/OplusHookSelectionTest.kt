package sumicya.gself

import android.os.WorkSource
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
