package sumicya.gself

import java.util.WeakHashMap
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PushWakeTest {
    @Test
    fun activeIntentClaimIsDeduplicatedUntilReleased() {
        val active = WeakHashMap<Any, Boolean>()
        val intent = Any()

        assertTrue(claimActiveIntent(active, intent))
        assertFalse(claimActiveIntent(active, intent))

        releaseActiveIntent(active, intent)
        assertTrue(claimActiveIntent(active, intent))
    }
}
