package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NotifKeepTest {
    private val intType = Int::class.javaPrimitiveType!!

    @Test
    fun usesLastIntWhenParameterNamesAreStripped() {
        val types = arrayOf(intType, intType, String::class.java, String::class.java, intType, intType, intType, intType)
        val index = notificationReasonIndex(types, arrayOfNulls<String>(types.size))
        assertEquals(7, index)
    }

    @Test
    fun prefersExplicitReasonParameterName() {
        val types = arrayOf(intType, intType, intType, intType)
        val names = arrayOf<String?>("userId", "reason", "extra", "rank")
        assertEquals(1, notificationReasonIndex(types, names))
    }

    @Test
    fun returnsNullWithoutIntParameters() {
        assertNull(notificationReasonIndex(arrayOf(String::class.java), arrayOf("pkg")))
    }
}
