package sumicya.gself

import android.content.Intent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HookRuntimeTest {
    @Test
    fun selectsTheOnlyIntentParameter() {
        val types = arrayOf(String::class.java, Intent::class.java, Int::class.javaPrimitiveType!!)
        assertEquals(1, intentParameterIndex(types, arrayOfNulls<String>(3)))
    }

    @Test
    fun prefersNamedIntentWhenThereAreMultipleIntentParameters() {
        val types = arrayOf(Intent::class.java, String::class.java, Intent::class.java)
        assertEquals(2, intentParameterIndex(types, arrayOf("original", null, "intent")))
    }

    @Test
    fun runCatchingNonFatalKeepsOrdinaryFailures() {
        assertTrue(runCatchingNonFatal<Int> { error("boom") }.isFailure)
    }

    @Test
    fun refusesAmbiguousIntentParameters() {
        val types = arrayOf(Intent::class.java, Intent::class.java)
        assertNull(intentParameterIndex(types, arrayOfNulls<String>(2)))
    }
}
