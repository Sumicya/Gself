package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BroadcastDecisionTest {
    @Test
    fun allowsTrustedFcmFromGmsUid() {
        val decision = decideBroadcast(
            action = "com.google.android.c2dm.intent.RECEIVE",
            intentTarget = "com.example.app",
            callerUid = 100_123,
            gmsAppId = 123,
            batteryUid = -1,
            restrictEnabled = false,
        )
        assertEquals(
            BroadcastDecision.AllowFcm("com.example.app", "com.google.android.c2dm.intent.RECEIVE"),
            decision,
        )
    }

    @Test
    fun clearsGoogleRestrictionFromBatteryUid() {
        val decision = decideBroadcast(
            action = GOOGLE_RESTRICT_CHANGE_ACTION,
            intentTarget = null,
            callerUid = 99,
            gmsAppId = -1,
            batteryUid = 99,
            restrictEnabled = true,
        )
        assertEquals(BroadcastDecision.ClearGoogleRestriction, decision)
    }

    @Test
    fun ignoresRestrictionWhenDisabled() {
        val decision = decideBroadcast(
            action = GOOGLE_RESTRICT_CHANGE_ACTION,
            intentTarget = null,
            callerUid = 99,
            gmsAppId = -1,
            batteryUid = 99,
            restrictEnabled = false,
        )
        assertEquals(BroadcastDecision.Ignore, decision)
    }

    @Test
    fun ignoresUntrustedCaller() {
        val decision = decideBroadcast(
            action = "com.google.android.c2dm.intent.RECEIVE",
            intentTarget = "com.example.app",
            callerUid = 100_124,
            gmsAppId = 123,
            batteryUid = -1,
            restrictEnabled = false,
        )
        assertEquals(BroadcastDecision.Ignore, decision)
    }
}
