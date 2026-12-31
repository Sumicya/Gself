package com.android.server.am

import android.content.Intent
import android.content.pm.ApplicationInfo

class ProcessRecord(val uid: Int) {
    override fun toString(): String = uid.toString()
}

class BroadcastRecord(
    val callerApp: ProcessRecord?,
    val callingUid: Int,
    val intent: Intent,
) {
    override fun toString(): String = "$callerApp:$callingUid:$intent"
}

class ServiceRecord(
    val appInfo: ApplicationInfo,
    val intent: Intent?,
) {
    override fun toString(): String = "$appInfo:$intent"
}
