package sumicya.gself

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PushWakeTest {
    private data class EqualIntent(val action: String)

    @Test
    fun activeIntentClaimIsDeduplicatedUntilReleased() {
        val active = WeakIdentityMap<EqualIntent, Boolean>()
        val intent = EqualIntent("com.google.android.c2dm.intent.RECEIVE")

        assertTrue(claimActiveIntent(active, intent))
        assertFalse(claimActiveIntent(active, intent))

        releaseActiveIntent(active, intent)
        assertTrue(claimActiveIntent(active, intent))
    }

    @Test
    fun equalButDistinctIntentsAreClaimedSeparately() {
        val active = WeakIdentityMap<EqualIntent, Boolean>()
        val first = EqualIntent("com.google.android.c2dm.intent.RECEIVE")
        val second = EqualIntent("com.google.android.c2dm.intent.RECEIVE")

        assertTrue(first == second)
        assertTrue(claimActiveIntent(active, first))
        assertTrue(claimActiveIntent(active, second))

        releaseActiveIntent(active, first)
        assertTrue(claimActiveIntent(active, first))
        assertFalse(claimActiveIntent(active, second))
    }
}
