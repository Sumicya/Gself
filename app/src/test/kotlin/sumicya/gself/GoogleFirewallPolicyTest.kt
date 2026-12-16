package sumicya.gself

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GoogleFirewallPolicyTest {
    private val googleAppIds = setOf(10_123, 10_456)

    @Test
    fun dropsOnlyRejectRulesForGoogleAppsWhenNetworkSwitchesAreUnavailable() {
        assertTrue(shouldDropGoogleFirewallReject(10_123, 2, googleAppIds, true))
        assertFalse(shouldDropGoogleFirewallReject(10_123, 1, googleAppIds, true))
        assertFalse(shouldDropGoogleFirewallReject(10_123, 2, googleAppIds, false))
        assertFalse(shouldDropGoogleFirewallReject(10_999, 2, googleAppIds, true))
        assertFalse(shouldDropGoogleFirewallReject(10_123, 0, googleAppIds, true))
    }

    @Test
    fun recognizesSecondaryAndroidUsers() {
        assertTrue(shouldDropGoogleFirewallReject(110_123, 2, googleAppIds, true))
        assertTrue(shouldDropGoogleFirewallReject(210_456, 2, googleAppIds, true))
    }

    @Test
    fun rejectsInvalidUids() {
        assertFalse(shouldDropGoogleFirewallReject(-1, 2, googleAppIds, true))
        assertFalse(shouldDropGoogleFirewallReject(10_123, 2, emptySet(), true))
    }
}
