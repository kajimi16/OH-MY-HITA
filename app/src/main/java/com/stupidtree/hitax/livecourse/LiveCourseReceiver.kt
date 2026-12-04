package com.stupidtree.hitax.livecourse

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class LiveCourseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != LiveCourseAlarm.ACTION && intent.action != LiveCourseAlarm.LEGACY_ACTION) return
        LiveCourseAlarm.fired()
        LiveCourseCoordinator.refresh(context, allowGuard = LiveCourseAlarm.canExact(context))
    }
}
