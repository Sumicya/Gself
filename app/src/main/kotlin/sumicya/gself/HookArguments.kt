package sumicya.gself

import android.content.Intent
import android.content.pm.ApplicationInfo

internal const val PROCESS_RECORD = "com.android.server.am.ProcessRecord"
internal const val BROADCAST_RECORD = "com.android.server.am.BroadcastRecord"
internal const val SERVICE_RECORD = "com.android.server.am.ServiceRecord"

/**
 * Reads all facts needed by the Oplus callbacks in one pass. The function is
 * inline so the callback does not allocate a snapshot object on a framework
 * hot path.
 *
 * The first Intent is used by service gates. The last Intent is used by the
 * FCM gate because that preserves the old overloaded-method resolution rule.
 */
internal inline fun <T> withHookArguments(
    args: List<Any?>,
    fallbackUid: Int = -1,
    block: (intent: Intent?, fcmIntent: Intent?, callerUid: Int, serviceTargetUid: Int) -> T,
): T {
    var firstIntent: Intent? = null
    var lastIntent: Intent? = null
    var firstObjectIntent: Intent? = null
    var lastBroadcastIntent: Intent? = null
    var processUid: Int? = null
    var broadcastUid: Int? = null
    var serviceTargetUid = -1
    var serviceRecordSeen = false

    for (arg in args) {
        when {
            arg is Intent -> {
                if (firstIntent == null) firstIntent = arg
                lastIntent = arg
            }

            arg == null -> Unit

            arg.javaClass.name == PROCESS_RECORD -> {
                if (processUid == null) processUid = FieldAccess.intValue(arg, "uid")
            }

            arg.javaClass.name == BROADCAST_RECORD -> {
                if (broadcastUid == null) broadcastUid = broadcastRecordUid(arg)
                // A direct Intent wins for both paths once it has been seen.
                // If it appears later, this temporary record value is simply
                // replaced by the direct value at the end of the scan.
                if (lastIntent == null) {
                    val recordIntent = FieldAccess.value(arg, "intent") as? Intent
                    if (recordIntent != null) {
                        if (firstObjectIntent == null) firstObjectIntent = recordIntent
                        lastBroadcastIntent = recordIntent
                    }
                }
            }

            arg.javaClass.name == SERVICE_RECORD && !serviceRecordSeen -> {
                serviceRecordSeen = true
                if (firstIntent == null && firstObjectIntent == null) {
                    firstObjectIntent = FieldAccess.value(arg, "intent") as? Intent
                }
                val appInfo = FieldAccess.value(arg, "appInfo") as? ApplicationInfo
                serviceTargetUid = appInfo?.uid ?: -1
            }

            firstIntent == null && firstObjectIntent == null -> {
                firstObjectIntent = FieldAccess.value(arg, "intent") as? Intent
            }
        }
    }

    return block(
        firstIntent ?: firstObjectIntent,
        lastIntent ?: lastBroadcastIntent,
        processUid ?: broadcastUid ?: fallbackUid,
        serviceTargetUid,
    )
}

internal fun broadcastRecordUid(record: Any): Int? {
    FieldAccess.value(record, "callerApp")?.let { caller ->
        FieldAccess.intValue(caller, "uid")?.let { return it }
    }
    return FieldAccess.intValue(record, "callingUid")
}
