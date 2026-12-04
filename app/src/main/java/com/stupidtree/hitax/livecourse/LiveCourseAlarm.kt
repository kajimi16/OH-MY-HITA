package com.stupidtree.hitax.livecourse

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

internal object LiveCourseAlarm {
    const val ACTION = "com.stupidtree.hitax.livecourse.REFRESH"
    const val LEGACY_ACTION = "com.stupidtree.hitax.livecourse.START"
    private var armedAt: Long? = null
    private var armedExact: Boolean? = null

    fun canExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun fired() {
        armedAt = null
        armedExact = null
    }

    fun replace(context: Context, next: Long?) {
        val manager = context.getSystemService(AlarmManager::class.java)
        if (next == null) {
            PendingIntent.getBroadcast(context, 90, Intent(context, LiveCourseReceiver::class.java).setAction(ACTION),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let {
                manager.cancel(it)
                it.cancel()
            }
            fired()
            return
        }
        val exact = canExact(context)
        if (next == armedAt && exact == armedExact) return
        val stamp = maxOf(next, System.currentTimeMillis() + 300L)
        val intent = Intent(context, LiveCourseReceiver::class.java).setAction(ACTION)
        val result = PendingIntent.getBroadcast(
            context, 90, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (exact) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, stamp, result)
                armedAt = next
                armedExact = true
                return
            } catch (_: SecurityException) { /* 用户可能在检查后收回权限。 */ }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, stamp, result)
        armedAt = next
        armedExact = false
    }

    fun cancelLegacy(context: Context, owner: String, id: String) {
        val intent = Intent(context, LiveCourseReceiver::class.java).apply {
            action = LEGACY_ACTION
            data = Uri.Builder().scheme("hita-live").authority(context.packageName)
                .appendPath(owner).appendPath(id).build()
        }
        val pending = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(pending)
        pending.cancel()
    }
}
