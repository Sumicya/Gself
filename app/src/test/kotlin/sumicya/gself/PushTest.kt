package sumicya.gself

import android.content.Intent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class PushTest {
    private val receive = "com.google.android.c2dm.intent.RECEIVE"
    private val target = "fork.risin42.nagramx"
    private val plain = 0x10000000
    private val gmsAppId = 10_123
    private val gmsUid = 110_123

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
    fun resolvesExplicitTargetsAndRejectsConflicts() {
        assertEquals(target, Push.targetPackage(target, null))
        assertEquals(target, Push.targetPackage(null, target))
        assertEquals(target, Push.targetPackage(target, target))
        assertEquals(null, Push.targetPackage(target, "another.app"))
        assertEquals(null, Push.targetPackage("", ""))
        assertEquals(target, Push.targetPackage("", target))
    }

    @Test
    fun rejectsEmptyTargets() {
        assertEquals(null, Push.targetPackage(null, null))
        assertEquals(null, Push.targetPackage("", null))
    }

    @Test
    fun includeFlagAloneDefeatsExclude() {
        fun excludesStopped(flags: Int): Boolean =
            (flags and (Intent.FLAG_EXCLUDE_STOPPED_PACKAGES or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)) ==
                Intent.FLAG_EXCLUDE_STOPPED_PACKAGES
        assertTrue(excludesStopped(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES))
        assertFalse(excludesStopped(Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        assertFalse(excludesStopped(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES or Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        assertFalse(excludesStopped(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES or Intent.FLAG_INCLUDE_STOPPED_PACKAGES or plain))
    }

    @Test
    fun literalFlagsMatchIntentConstants() {
        assertEquals(0x10, Intent.FLAG_EXCLUDE_STOPPED_PACKAGES)
        assertEquals(0x20, Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        assertFalse(Push.needsFlag(receive, Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
    }

    @Test
    fun proxyBypassRequiresTrustedGmsAndMatchingExplicitTarget() {
        assertTrue(Push.shouldBypassProxy(gmsUid, gmsAppId, receive, target, target))
        assertTrue(Push.shouldBypassProxy(gmsAppId, gmsAppId, "com.google.firebase.MESSAGING_EVENT", target, target))
        assertFalse(Push.shouldBypassProxy(gmsUid + 1, gmsAppId, receive, target, target))
        assertFalse(Push.shouldBypassProxy(-1, gmsAppId, receive, target, target))
        assertFalse(Push.shouldBypassProxy(gmsUid, gmsAppId, "android.intent.action.SCREEN_ON", target, target))
        assertFalse(Push.shouldBypassProxy(gmsUid, gmsAppId, receive, null, target))
        assertFalse(Push.shouldBypassProxy(gmsUid, gmsAppId, receive, target, "another.app"))
        assertFalse(Push.shouldBypassProxy(gmsUid, gmsAppId, receive, target, ""))
    }

    @Test
    fun trustedGmsAppIdWorksAcrossAndroidUsers() {
        assertTrue(Push.isTrustedGmsUid(gmsAppId, gmsAppId))
        assertTrue(Push.isTrustedGmsUid(gmsUid, gmsAppId))
        assertFalse(Push.isTrustedGmsUid(gmsUid + 1, gmsAppId))
        assertFalse(Push.isTrustedGmsUid(-1, gmsAppId))
        assertFalse(Push.isTrustedGmsUid(gmsAppId, -1))
        assertFalse(Push.isTrustedGmsUid(gmsAppId, 100_000))
    }

    @Test
    fun trustedFcmRequiresUidActionAndTargetTogether() {
        assertTrue(Push.isTrustedFcm(gmsUid, gmsAppId, receive, target))
        assertFalse(Push.isTrustedFcm(-1, gmsAppId, receive, target))
        assertFalse(Push.isTrustedFcm(gmsUid + 1, gmsAppId, receive, target))
        assertFalse(Push.isTrustedFcm(gmsUid, gmsAppId, "android.intent.action.BOOT_COMPLETED", target))
        assertFalse(Push.isTrustedFcm(gmsUid, gmsAppId, receive, null))
    }

    @Test
    fun onlyFlagAbsenceRequiresPatch() {
        for (action in listOf(receive, "com.google.firebase.MESSAGING_EVENT", "android.intent.action.SCREEN_ON", null)) {
            for (flags in listOf(0x20, 0x20 or plain, 0x30)) {
                assertFalse(Push.needsFlag(action, flags))
            }
        }
    }

    @Test
    fun restrictionBroadcastRequiresBatteryUidExactActionAndEnabledState() {
        val batteryUid = 10_222
        assertTrue(Push.shouldClearGoogleRestriction(batteryUid, batteryUid, "oplus.intent.action.google_restrict_change", true))
        assertFalse(Push.shouldClearGoogleRestriction(batteryUid + 1, batteryUid, "oplus.intent.action.google_restrict_change", true))
        assertFalse(Push.shouldClearGoogleRestriction(-1, batteryUid, "oplus.intent.action.google_restrict_change", true))
        assertFalse(Push.shouldClearGoogleRestriction(batteryUid, batteryUid, "android.intent.action.SCREEN_ON", true))
        assertFalse(Push.shouldClearGoogleRestriction(batteryUid, batteryUid, "oplus.intent.action.google_restrict_change", false))
        assertFalse(Push.shouldClearGoogleRestriction(batteryUid, -1, "oplus.intent.action.google_restrict_change", true))
    }
    
    @Test
    fun rejectsZeroBroadcastHookTargets() {
        assertEquals(3, requireBroadcastHookCount(3))
        assertThrows(IllegalStateException::class.java) { requireBroadcastHookCount(0) }
    }

}
