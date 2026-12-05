package com.stupidtree.hitax.livecourse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.stupidtree.hitax.R
import com.stupidtree.hitax.ui.main.MainActivity

internal object LiveCourseNotifications {
    const val CHANNEL = "live_course"
    const val ID = 0x484C4352

    fun allowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 26 ||
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun post(context: Context, state: LiveCourseState, now: Long) {
        if (!allowed(context)) return
        runCatching { context.getSystemService(NotificationManager::class.java).notify(ID, build(context, state, now)) }
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID)
    }

    fun build(context: Context, state: LiveCourseState, now: Long): Notification {
        createChannel(context)
        val course = state.occurrence
        val label = when (state.phase) {
            LiveCoursePhase.BEFORE -> "距上课"
            LiveCoursePhase.IN_PROGRESS -> "上课中"
            LiveCoursePhase.ENDING -> "即将下课"
            LiveCoursePhase.ENDED -> "已下课"
        }
        val ended = state.phase == LiveCoursePhase.ENDED
        val body = if (course.place.isBlank()) label else "$label · " + course.place
        val timeout = (state.deadline - now).coerceAtLeast(1_000L)
        val shell = PendingIntent.getActivity(
            context, 901, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = course.url.takeIf { !ended }?.let(Uri::parse)?.takeIf {
            it.host != null && it.userInfo == null && it.scheme?.lowercase() in setOf("http", "https")
        }?.let {
            PendingIntent.getActivity(
                context, 902, Intent(Intent.ACTION_VIEW, it).addCategory(Intent.CATEGORY_BROWSABLE),
                PendingIntent.FLAG_IMMUTABLE,
            )
        }
        if (Build.VERSION.SDK_INT >= 36 && !ended) {
            return buildApi36(context, state, label, body, timeout, open, shell)
        }
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_nav_today)
            .setContentTitle(course.title)
            .setContentText(body)
            .setContentIntent(open ?: shell)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(!ended)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setShowWhen(!ended)
            .setTimeoutAfter(timeout)
            .apply {
                if (!ended) {
                    setWhen(state.deadline)
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                    setProgress(100, state.progress, false)
                    setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                }
                if (open != null) addAction(0, "打开直播", open)
            }.build()
    }

    @RequiresApi(36)
    private fun buildApi36(
        context: Context, state: LiveCourseState, label: String, body: String, timeout: Long,
        open: PendingIntent?, shell: PendingIntent,
    ): Notification {
        val course = state.occurrence
        val beforeEnd = ((course.nearEnd() - course.start) * 100L / (course.end - course.start))
            .toInt().coerceIn(1, 99)
        // Public request extra works on API 36; Builder#setRequestPromotedOngoing is not in the base SDK stub.
        val extras = Bundle().apply { putBoolean("android.requestPromotedOngoing", true) }
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_nav_today)
            .setContentTitle(course.title)
            .setContentText(body)
            .setShortCriticalText(label)
            .setContentIntent(open ?: shell)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setWhen(state.deadline)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(timeout)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addExtras(extras)
            .setStyle(Notification.ProgressStyle()
                .setProgressSegments(listOf(
                    Notification.ProgressStyle.Segment(beforeEnd).setColor(0xff1673bd.toInt()),
                    Notification.ProgressStyle.Segment(100 - beforeEnd).setColor(0xffa85a00.toInt()),
                ))
                .setProgress(state.progress))
            .apply {
                if (open != null) addAction(Notification.Action.Builder(null, "打开直播", open).build())
            }.build()
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "实况课表", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "课程开始前与进行中的实时状态"
                },
            )
        }
    }
}
