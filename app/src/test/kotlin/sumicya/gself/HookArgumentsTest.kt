package sumicya.gself

import android.content.Intent
import android.content.pm.ApplicationInfo
import com.android.server.am.BroadcastRecord
import com.android.server.am.ProcessRecord
import com.android.server.am.ServiceRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class HookArgumentsTest {
    @Test
    fun prefersProcessRecordOverBroadcastRecordAndBinderFallback() {
        val process = ProcessRecord(400)
        val record = BroadcastRecord(ProcessRecord(200), 300, Intent())
        assertEquals(400, withHookArguments(listOf(record, process), fallbackUid = 500) { _, _, uid, _ -> uid })
        assertEquals(200, withHookArguments(listOf(record), fallbackUid = 500) { _, _, uid, _ -> uid })
        val recordFallback = BroadcastRecord(null, 300, Intent())
        assertEquals(300, withHookArguments(listOf(recordFallback), fallbackUid = 500) { _, _, uid, _ -> uid })
        assertEquals(500, withHookArguments(emptyList(), fallbackUid = 500) { _, _, uid, _ -> uid })
    }

    @Test
    fun keepsIntentSelectionRulesForDirectAndRecordArguments() {
        val first = Intent()
        val second = Intent()
        val record = BroadcastRecord(null, 300, Intent())
        val facts = withHookArguments(listOf(first, record, second)) { intent, fcmIntent, _, _ ->
            intent to fcmIntent
        }

        assertSame(first, facts.first)
        assertSame(second, facts.second)
    }

    @Test
    fun fallsBackToTheFirstRecordIntentWhenThereIsNoDirectIntent() {
        val firstIntent = Intent()
        val secondIntent = Intent()
        val first = BroadcastRecord(null, 100, firstIntent)
        val second = BroadcastRecord(null, 200, secondIntent)
        val facts = withHookArguments(listOf(first, second), fallbackUid = 500) { intent, fcmIntent, uid, _ ->
            Triple(intent, fcmIntent, uid)
        }

        assertSame(firstIntent, facts.first)
        assertSame(secondIntent, facts.second)
        assertEquals(100, facts.third)
    }

    @Test
    fun extractsTheServiceTargetUidDuringTheSameScan() {
        val info = ApplicationInfo().apply { uid = 42_000 }
        assertEquals(
            42_000,
            withHookArguments(listOf(ServiceRecord(info, Intent()))) { _, _, _, targetUid -> targetUid },
        )
    }
}
