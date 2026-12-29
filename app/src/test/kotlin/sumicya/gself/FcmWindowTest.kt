package sumicya.gself

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FcmWindowTest {
    @Test
    fun windowExpiresAfterDuration() {
        val window = DeliveryWindow(1_000)
        window.begin(10_123, 0)
        assertTrue(window.isActive(10_123, 999))
        assertFalse(window.isActive(10_123, 1_000))
    }

    @Test
    fun invalidUidIsIgnored() {
        val window = DeliveryWindow(1_000)
        window.begin(-1, 0)
        assertFalse(window.isActive(-1, 0))
    }

    @Test
    fun allowsTrustedGmsDelivery() {
        assertTrue(
            shouldAllowFcmService(
                "com.google.android.c2dm.intent.RECEIVE", 100_123, 10_500, 123, "com.example.app", false,
            ),
        )
    }

    @Test
    fun allowsSelfBindWithinWindow() {
        assertTrue(
            shouldAllowFcmService(
                "com.google.android.c2dm.intent.RECEIVE", 10_500, 10_500, 123, "com.example.app", true,
            ),
        )
    }

    @Test
    fun rejectsSelfBindOutsideWindow() {
        assertFalse(
            shouldAllowFcmService(
                "com.google.android.c2dm.intent.RECEIVE", 10_500, 10_500, 123, "com.example.app", false,
            ),
        )
    }

    @Test
    fun rejectsUnrelatedCaller() {
        assertFalse(
            shouldAllowFcmService(
                "com.google.android.c2dm.intent.RECEIVE", 10_501, 10_500, 123, "com.example.app", true,
            ),
        )
    }

    @Test
    fun rejectsNonPush() {
        assertFalse(
            shouldAllowFcmService(
                "android.intent.action.SCREEN_ON", 100_123, 10_500, 123, "com.example.app", true,
            ),
        )
    }
}
