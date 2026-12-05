package com.stupidtree.hitax.livecourse

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Updates the visible session only; it never owns another alarm or another notification ID. */
class LiveCourseGuardService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val tick = Runnable { update() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = this
        update()
        return START_NOT_STICKY
    }

    private fun update() {
        val now = System.currentTimeMillis()
        render(LiveCourseCoordinator.current(this, now), now)
    }

    internal fun render(state: LiveCourseState?, now: Long) {
        main.removeCallbacks(tick)
        if (state == null || state.phase == LiveCoursePhase.ENDED) {
            running = null
            @Suppress("DEPRECATION")
            stopForeground(true)
            stopSelf()
            if (state != null) LiveCourseNotifications.post(this, state, now)
            else LiveCourseNotifications.cancel(this)
            return
        }
        try {
            startForeground(LiveCourseNotifications.ID, LiveCourseNotifications.build(this, state, now))
        } catch (_: RuntimeException) {
            running = null
            stopSelf()
            LiveCourseNotifications.post(this, state, now)
            return
        }
        val exactBoundary = when (state.phase) {
            LiveCoursePhase.IN_PROGRESS -> state.occurrence.nearEnd()
            else -> state.deadline
        }
        main.postDelayed(tick, (exactBoundary - now).coerceIn(250L, 45_000L))
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        if (running === this) running = null
        super.onDestroy()
    }

    companion object {
        internal var running: LiveCourseGuardService? = null
            private set
    }
}
