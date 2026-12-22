package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HookPlanTest {
    @Test
    fun systemServerGroupsAreUnique() {
        val groups = HookPlan.systemServer()
        assertEquals(8, groups.size)
        assertEquals(groups.size, groups.map { it.name }.toSet().size)
    }

    @Test
    fun packageGroupsMatchTargets() {
        assertEquals(1, HookPlan.packageGroups(GMS, listOf("/tmp/gms.apk")).size)
        assertEquals(2, HookPlan.packageGroups(GBOARD, listOf("/tmp/gboard.apk")).size)
        assertEquals(0, HookPlan.packageGroups("com.example", listOf("/tmp/app.apk")).size)
    }

    @Test
    fun cachedIntReloadsAfterInvalidation() {
        var calls = 0
        val cached = CachedInt { calls++; 7 }
        assertEquals(7, cached.get())
        assertEquals(7, cached.get())
        assertEquals(1, calls)
        cached.invalidate()
        assertEquals(7, cached.get())
        assertEquals(2, calls)
    }
}
