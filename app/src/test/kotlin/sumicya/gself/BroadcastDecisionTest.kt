package sumicya.gself

import android.content.Intent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BroadcastDecisionTest {
    private class BroadcastOwner {
        fun broadcastIntentWithFeature(uid: Int, intent: Intent) = uid to intent
        fun broadcastIntent(intent: Intent) = intent
        fun broadcastIntent(first: Intent, second: Intent) = first to second
        fun broadcastIntentInPackage() = Unit
        fun broadcastIntentLocked(intent: Intent) = intent
        fun broadcastIntentLockedTraced(intent: Intent) = intent
    }

    @Test
    fun enumeratesEachOwnerOnceAndSeparatesCallersFromHookTargets() {
        val owners = listOf(String::class.java, BroadcastOwner::class.java)
        val reads = mutableListOf<Class<*>>()
        val plan = broadcastPlan(owners) { owner ->
            reads += owner
            if (owner == String::class.java) throw NoClassDefFoundError("missing ROM type")
            owner.declaredMethods
        }
        assertEquals(owners, reads)
        assertEquals(2, plan.entryCount)
        assertEquals(2, plan.lockedCount)
        assertEquals(
            listOf("broadcastIntentWithFeature", "broadcastIntent", "broadcastIntentLocked", "broadcastIntentLockedTraced"),
            plan.targets.keys.map { it.name },
        )
        assertEquals(listOf(1, 0, 0, 0), plan.targets.values.map { it.intentIndex })
        assertEquals(listOf("entry", "entry", "locked", "locked"), plan.targets.values.map { it.stage })
        assertEquals(
            setOf("broadcastIntentWithFeature", "broadcastIntentInPackage", "broadcastIntentLocked"),
            plan.callers.map { it.name }.toSet(),
        )
    }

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
