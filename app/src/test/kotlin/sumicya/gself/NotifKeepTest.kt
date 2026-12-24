package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NotifKeepTest {
    private val intType = Int::class.javaPrimitiveType!!

    @Test
    fun usesLastIntWhenParameterNamesAreStripped() {
        val types = arrayOf<Class<*>>(
            intType, intType, String::class.java, String::class.java,
            intType, intType, intType, intType,
        )
        val args = listOf<Any?>(1000, 100, "example.app", null, 5, 5, 10, 0)
        val index = notificationReasonIndex(types, arrayOfNulls<String>(types.size))
        assertEquals(7, index)
        assertEquals(0, args[index!!])
    }

    @Test
    fun prefersExplicitReasonParameterName() {
        val types = arrayOf<Class<*>>(intType, intType, intType, intType)
        val names = arrayOf<String?>("userId", "reason", "extra", "rank")
        assertEquals(1, notificationReasonIndex(types, names))
    }

    @Test
    fun returnsNullWithoutIntParameters() {
        assertNull(notificationReasonIndex(arrayOf(String::class.java), arrayOf("pkg")))
    }

    @Test
    fun fallsBackToLastIntWhenNamesDoNotIdentifyReason() {
        val types = arrayOf<Class<*>>(intType, String::class.java, intType)
        assertEquals(2, notificationReasonIndex(types, arrayOf("uid", "pkg", "flags")))
    }

    @Test
    fun findsPackageSlotWithoutSkippingNullPackageValues() {
        val types = arrayOf<Class<*>>(intType, intType, String::class.java, String::class.java, intType)
        assertEquals(2, notificationPackageIndex(types))
        assertNull(notificationPackageIndex(arrayOf(intType, intType)))
    }

    @Test
    fun keepsPackageChangedAndColorOsAutoCleanReasons() {
        assertTrue(shouldKeepNotification(android.service.notification.NotificationListenerService.REASON_PACKAGE_CHANGED))
        assertTrue(shouldKeepNotification(10020))
        assertTrue(shouldKeepNotification(10021))
        assertFalse(shouldKeepNotification(android.service.notification.NotificationListenerService.REASON_CLICK))
    }
}
