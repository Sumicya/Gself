package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NotifKeepTest {

    private val intType = Int::class.javaPrimitiveType!!

    @Test
    fun usesTheLastIntWhenAndroidStripsParameterNames() {
        // AOSP: callingUid, callingPid, pkg, channelId, mustHaveFlags,
        // mustNotHaveFlags, userId, reason. Earlier integer values may also be 5.
        val types = arrayOf<Class<*>>(
            intType, intType, String::class.java, String::class.java,
            intType, intType, intType, intType,
        )
        val args = listOf<Any?>(1000, 100, "example.app", null, 5, 5, 10, 0)
        val index = notificationReasonIndex(types, arrayOfNulls<String>(types.size))
        assertEquals(7, index)
        assertEquals(0, args[index!!]) // flags=5 must not be mistaken for REASON_PACKAGE_CHANGED
    }

    @Test
    fun prefersAnExplicitReasonParameterName() {
        val types = arrayOf<Class<*>>(intType, intType, intType, intType)
        val names = arrayOf<String?>("userId", "reason", "extra", "rank")
        assertEquals(1, notificationReasonIndex(types, names))
    }

    @Test
    fun returnsNullWhenSignatureHasNoIntParameter() {
        assertNull(notificationReasonIndex(arrayOf<Class<*>>(String::class.java), arrayOf<String?>("pkg")))
    }
}
