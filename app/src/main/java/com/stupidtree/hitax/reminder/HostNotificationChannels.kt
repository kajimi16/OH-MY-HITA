package com.stupidtree.hitax.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat

/** Stable IDs preserve Android's existing per-channel user choices across upgrades. */
internal enum class HostNotice(val id: String, val title: String, val description: String, val vibrates: Boolean) {
    COURSE("course_reminder", "课程提醒", "在课程开始前或结束前提醒", true),
    SCORE("score_reminder", "成绩更新提醒", "教务插件发现新成绩时提醒", false),
    TODO("todo_deadline", "待办截止提醒", "待办插件安排的截止提醒", true),
}

internal fun noticeForReminder(owner: String): HostNotice? = when (owner) {
    "hita.todo", "com.stupidtree.hita.todo", "com.stupidtree.hita.plugin.todo", "com.stupidtree.hita.ui.todo" -> HostNotice.TODO
    "com.stupidtree.hitax.timetable", "com.stupidtree.hita.ui.timetable" -> HostNotice.COURSE
    "com.stupidtree.hita.ui.score" -> HostNotice.SCORE
    else -> null
}

internal data class NoticePreference(val sound: Boolean, val vibration: Boolean) {
    fun legacyDefaults(): Int =
        (if (sound) NotificationCompat.DEFAULT_SOUND else 0) or
            (if (vibration) NotificationCompat.DEFAULT_VIBRATE else 0)
}

internal object HostNotificationChannels {
    private const val PREFS = "notice_channel_prefs"

    fun ensure(context: Context, type: HostNotice) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // Don't rewrite or replace a channel the user has already configured in Android.
        if (manager.getNotificationChannel(type.id) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                type.id, type.title,
                if (type == HostNotice.COURSE) NotificationManager.IMPORTANCE_HIGH
                else NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = type.description
                enableVibration(type.vibrates)
                if (type == HostNotice.COURSE) vibrationPattern = longArrayOf(0, 500, 200, 500)
            },
        )
    }

    fun builder(context: Context, type: HostNotice): NotificationCompat.Builder {
        ensure(context, type)
        return NotificationCompat.Builder(context, type.id).apply {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) setDefaults(legacy(context, type).legacyDefaults())
        }
    }

    fun settingsIntent(context: Context, type: HostNotice): Intent {
        ensure(context, type)
        return Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, type.id)
    }

    fun systemSummary(context: Context, type: HostNotice): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return ""
        val channel = context.getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(type.id) ?: return "由系统管理"
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return "系统已关闭"
        return "声音：${if (channel.sound != null) "开" else "关"} · 震动：${if (channel.shouldVibrate()) "开" else "关"}"
    }

    fun legacy(context: Context, type: HostNotice): NoticePreference {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return NoticePreference(
            prefs.getBoolean("${type.id}.sound", false),
            prefs.getBoolean("${type.id}.vibration", false),
        )
    }

    fun saveLegacy(context: Context, type: HostNotice, value: NoticePreference) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("${type.id}.sound", value.sound)
            .putBoolean("${type.id}.vibration", value.vibration).apply()
    }
}
