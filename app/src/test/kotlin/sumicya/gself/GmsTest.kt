package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GmsTest {
    @Test
    fun findsOriginArgumentAcrossConstructorShapes() {
        assertEquals(2, originArgIndex(arrayOf(String::class.java, Any::class.java, String::class.java)))
        assertEquals(2, originArgIndex(arrayOf(String::class.java, List::class.java, String::class.java)))
        assertEquals(1, originArgIndex(arrayOf(String::class.java, String::class.java, Any::class.java, Any::class.java)))
        assertEquals(-1, originArgIndex(arrayOf(String::class.java, Any::class.java)))
        assertEquals(-1, originArgIndex(arrayOf(String::class.java, String::class.java, String::class.java)))
        assertEquals(-1, originArgIndex(emptyArray()))
    }

    @Test
    fun usesFallbackDexStringsOnlyWhenPrimarySearchIsEmpty() {
        assertEquals(listOf("fallback"), preferPrimaryDexCandidates(emptyList(), listOf("fallback")))
        assertEquals(listOf("primary"), preferPrimaryDexCandidates(listOf("primary"), listOf("fallback")))
    }

    @Test
    fun preservesAmbiguousPrimaryCandidatesSoInstallationFailsClosed() {
        val primary = listOf("candidate-a", "candidate-b")
        assertEquals(primary, preferPrimaryDexCandidates(primary, listOf("fallback")))
    }
}
