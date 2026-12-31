package sumicya.gself

import android.content.Intent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HookRuntimeTest {
    @Test
    fun groupFailureReleasesDirectAndNestedRegistrationsInReverseOrder() {
        val pending = mutableListOf("previous")
        val released = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) {
            pending.rollbackOnFailure(released::add) {
                pending += "first"
                pending.rollbackOnFailure(released::add) { pending += "second" }
                assertTrue(released.isEmpty())
                error("third failed")
            }
        }
        assertEquals(listOf("second", "first"), released)
        assertEquals(listOf("previous"), pending)
    }

    @Test
    fun rollbackFailurePreservesTheHandleAndTheOriginalError() {
        val pending = mutableListOf<Int>()
        val failure = IllegalStateException("install")
        val thrown = assertThrows(IllegalStateException::class.java) {
            pending.rollbackOnFailure({ if (it == 2) error("unhook") }) {
                pending.addAll(listOf(1, 2, 3))
                throw failure
            }
        }
        assertSame(failure, thrown)
        assertEquals("unhook", thrown.suppressed.single().message)
        assertEquals(listOf(2), pending)
    }

    @Test
    fun skippedNestedInstallDoesNotCancelTheOuterRegistration() {
        val pending = mutableListOf<Int>()
        val released = mutableListOf<Int>()
        pending.rollbackOnFailure(released::add) {
            pending += 1
            assertThrows(HookSkipped::class.java) {
                pending.rollbackOnFailure(released::add) {
                    pending += 2
                    throw HookSkipped("optional")
                }
            }
        }
        assertEquals(listOf(1), pending)
        assertEquals(listOf(2), released)
    }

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
