package sumicya.gself

import android.content.Intent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PushTest {
    private val receive = "com.google.android.c2dm.intent.RECEIVE"
    private val plain = 0x10000000

    @Test
    fun acceptsTheWholePushFamily() {
        assertTrue(Push.isPush(receive))
        assertTrue(Push.isPush("com.google.android.c2dm.intent.REGISTRATION"))
        assertTrue(Push.isPush("com.google.firebase.MESSAGING_EVENT"))
        assertTrue(Push.isPush("com.google.firebase.INSTANCE_ID_EVENT"))
        assertTrue(Push.isPush("com.google.android.c2dm.intent.RECEIVE2"))
        assertTrue(Push.isPush("com.google.firebase.messaging.DIRECT_BOOT_MESSAGE_RECEIVED"))
    }

    @Test
    fun rejectsEverythingElse() {
        assertFalse(Push.isPush(null))
        assertFalse(Push.isPush(""))
        assertFalse(Push.isPush("android.intent.action.BOOT_COMPLETED"))
        assertFalse(Push.isPush("com.example.intent.RECEIVE"))
        assertFalse(Push.isPush("com.google.android.gms.action.RECONNECT"))
    }

    @Test
    fun patchesOnlyPushesWithoutTheFlag() {
        assertTrue(Push.needsFlag(receive, plain))
        assertFalse(Push.needsFlag(receive, plain or Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        assertFalse(Push.needsFlag("android.intent.action.BOOT_COMPLETED", plain))
        assertFalse(Push.needsFlag(null, plain))
        assertFalse(Push.needsFlag(receive, Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
    }

    @Test
    fun rejectsEmptyTargets() {
        assertEquals(null, Push.targetOf(null))
    }

    @Test
    fun includeFlagAloneDefeatsExclude() {
        fun excludesStopped(flags: Int): Boolean =
            (flags and (Intent.FLAG_EXCLUDE_STOPPED_PACKAGES or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)) ==
                Intent.FLAG_EXCLUDE_STOPPED_PACKAGES
        assertTrue(excludesStopped(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES))
        assertFalse(excludesStopped(Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        assertFalse(excludesStopped(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES or Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
    }

    @Test
    fun literalFlagsMatchIntentConstants() {
        assertEquals(0x10, Intent.FLAG_EXCLUDE_STOPPED_PACKAGES)
        assertEquals(0x20, Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
    }

    @Test
    fun onlyPushActionsAreCandidatesForProxyBypass() {
        assertTrue(Push.isPush(receive))
        assertTrue(Push.isPush("com.google.firebase.MESSAGING_EVENT"))
        assertFalse(Push.isPush("android.intent.action.SCREEN_ON"))
    }

    @Test
    fun trustedGmsAppIdWorksAcrossAndroidUsers() {
        assertTrue(Push.isTrustedGmsUid(10_123, 10_123))
        assertTrue(Push.isTrustedGmsUid(110_123, 10_123))
        assertFalse(Push.isTrustedGmsUid(10_124, 10_123))
        assertFalse(Push.isTrustedGmsUid(-1, 10_123))
        assertFalse(Push.isTrustedGmsUid(10_123, -1))
    }

    @Test
    fun onlyFlagAbsenceRequiresPatch() {
        for (action in listOf(receive, "com.google.firebase.MESSAGING_EVENT", "android.intent.action.SCREEN_ON", null)) {
            for (flags in listOf(0x20, 0x20 or plain, 0x30)) {
                assertFalse(Push.needsFlag(action, flags))
            }
        }
    }
}
