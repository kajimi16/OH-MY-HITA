package com.stupidtree.hitax.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.api.TimetableService
import com.stupidtree.hita.api.WidgetContent
import com.stupidtree.hita.api.WidgetContentProvider
import com.stupidtree.hita.api.WidgetHost
import com.stupidtree.hita.api.WidgetOptions
import com.stupidtree.hita.api.WidgetRow
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.HitaServices
import com.stupidtree.hitax.R
import com.stupidtree.hitax.plugin.LegacyTimetableFallback
import com.stupidtree.hitax.ui.main.MainActivity
import com.stupidtree.hitax.uiplugin.PluginUiActivity
import com.stupidtree.hitax.uiplugin.UiPluginManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** 宿主统一的小组件 Provider：原生课表与现有 UI 插件共用渲染。 */
class PluginWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) =
        updateAsync(context, manager, appWidgetIds)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        updateAsync(context, manager, intArrayOf(id))

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> updateAsync(
                context, AppWidgetManager.getInstance(context),
                intArrayOf(intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)),
            )
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                val manager = AppWidgetManager.getInstance(context)
                updateAsync(context, manager, manager.getAppWidgetIds(component(context)))
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            prefs(context).edit().also { editor -> WidgetSettings.keys(id).forEach(editor::remove) }.apply()
            cancelRefresh(context, id)
        }
    }

    private fun updateAsync(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val appContext = context.applicationContext
        worker.execute {
            try {
                ids.filter { ownsWidget(appContext, manager, it) }.forEach {
                    runCatching { updateOne(appContext, manager, it) }
                        .onFailure { e -> Log.w(TAG, "Unable to update widget", e) }
                }
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private const val PREFS = "plugin_widgets"
        private const val TAG = "PluginWidget"
        private const val ACTION_REFRESH = "io.github.kajimi16.ohmyhita.widget.REFRESH"
        private val worker = Executors.newSingleThreadExecutor()
        private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

        private fun component(context: Context) = ComponentName(context, PluginWidgetProvider::class.java)

        internal fun ownsWidget(context: Context, manager: AppWidgetManager, id: Int) =
            id != AppWidgetManager.INVALID_APPWIDGET_ID && manager.getAppWidgetInfo(id)?.provider == component(context)

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        internal fun settings(context: Context, id: Int): WidgetSettings {
            val (sourceKey, themeKey, alphaKey) = WidgetSettings.keys(id)
            val p = prefs(context)
            return WidgetSettings.decode(p.getString(sourceKey, null), p.getString(themeKey, null), p.getInt(alphaKey, 100))
        }

        internal fun configure(context: Context, id: Int, value: WidgetSettings) {
            val (sourceKey, themeKey, alphaKey) = WidgetSettings.keys(id)
            prefs(context).edit()
                .putString(sourceKey, value.source)
                .putString(themeKey, value.theme.name)
                .putInt(alphaKey, value.opacity)
                .apply()
            context.sendBroadcast(refreshIntent(context, id))
        }

        private fun refreshIntent(context: Context, id: Int) = Intent(context, PluginWidgetProvider::class.java)
            .setAction(ACTION_REFRESH).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)

        private fun refreshPending(context: Context, id: Int) = PendingIntent.getBroadcast(
            context, id, refreshIntent(context, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun cancelRefresh(context: Context, id: Int) {
            val pending = PendingIntent.getBroadcast(
                context, id, refreshIntent(context, id), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: return
            context.getSystemService(AlarmManager::class.java)?.cancel(pending)
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, id: Int) {
            val config = settings(context, id)
            val size = manager.getAppWidgetOptions(id)
            val width = size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            val height = size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            val views = RemoteViews(context.packageName, R.layout.widget_plugin)
            val colors = palette(context, config)
            views.setImageViewResource(R.id.widget_background, colors.background)
            views.setInt(R.id.widget_background, "setImageAlpha", (config.opacity * 255 / 100f).roundToInt())
            views.setTextColor(R.id.widget_title, colors.primary)
            views.setTextColor(R.id.widget_subtitle, colors.secondary)
            views.setTextColor(R.id.widget_countdown, colors.primary)
            views.setInt(R.id.widget_refresh, "setColorFilter", colors.primary)
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending(context, id))
            val configure = Intent(context, PluginWidgetConfigureActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            var click = configure
            var countdownAt: Long? = null
            val content = when (val source = config.source) {
                null -> WidgetContent("小组件未配置", "点击选择数据源")
                WidgetSettings.TODAY -> {
                    click = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    val now = System.currentTimeMillis()
                    val zone = ZoneId.systemDefault()
                    val schedule = runCatching {
                        val app = context.applicationContext as HApplication
                        if (app.pluginHost.service(TimetableService.KEY) == null) {
                            LegacyTimetableFallback.ensure(app, app.pluginHost)
                        }
                        todayWidgetSchedule(HitaServices.timetable(context).getTodayEventsSync(), now, zone)
                    }.getOrElse {
                        Log.w(TAG, "Unable to read local timetable", it)
                        null
                    }
                    if (schedule != null) {
                        context.getSystemService(AlarmManager::class.java)?.set(
                            AlarmManager.RTC, schedule.refreshAtMillis, refreshPending(context, id),
                        )
                        val focus = schedule.focus
                        if (!schedule.inProgress && focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            countdownAt = focus.from.time
                        }
                        todayContent(schedule, now, zone, countdownAt != null)
                    } else {
                        WidgetContent("今日课表", "课表暂不可用，点按刷新")
                    }
                }
                else -> {
                    val plugins = UiPluginManager(context)
                    val record = plugins.installed().firstOrNull { it.id == source && it.enabled }
                    if (record == null) {
                        WidgetContent("插件不可用", "点击重新配置")
                    } else {
                        runCatching {
                            val plugin = plugins.instantiate(record)
                            check(plugin is WidgetContentProvider)
                            click = Intent(context, PluginUiActivity::class.java)
                                .putExtra(PluginUiActivity.EXTRA_PLUGIN_ID, record.id)
                            plugin.buildWidget(context, Host(context), WidgetOptions(width, height))
                        }.getOrElse {
                            Log.w(TAG, "Unable to build plugin widget", it)
                            click = configure
                            WidgetContent("组件加载失败", "点击重新配置")
                        }
                    }
                }
            }
            if (config.source != WidgetSettings.TODAY) cancelRefresh(context, id)
            render(context, views, content, colors, widgetRowLimit(height, context.resources.configuration.fontScale, countdownAt != null))
            views.setViewVisibility(R.id.widget_countdown, if (countdownAt != null) View.VISIBLE else View.GONE)
            if (countdownAt != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val remaining = (countdownAt - System.currentTimeMillis()).coerceAtLeast(0)
                views.setChronometerCountDown(R.id.widget_countdown, true)
                views.setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime() + remaining, "距下节课 %s", true)
            } else {
                views.setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime(), null, false)
            }
            views.setOnClickPendingIntent(
                R.id.widget_root, PendingIntent.getActivity(
                    context, id, click, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            manager.updateAppWidget(id, views)
        }

        private fun todayContent(schedule: TodayWidgetSchedule, now: Long, zone: ZoneId, live: Boolean): WidgetContent {
            fun time(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(timeFormat)
            val focus = schedule.focus ?: return WidgetContent("今日课表", "今日无剩余课程，或尚未导入课表")
            val place = focus.place.orEmpty().trim()
            val prefix = when {
                schedule.inProgress -> "进行中"
                live -> "下节课"
                else -> "距下节课 ${widgetMinutesUntil(focus.from.time, now)} 分钟"
            }
            val subtitle = listOf(prefix, place, focus.name).filter { it.isNotBlank() }.joinToString(" · ")
            val rows = schedule.rows.map {
                WidgetRow(
                    leading = "${time(it.from.time)}–${time(it.to.time)}",
                    title = it.name,
                    trailing = it.place?.takeUnless(String::isBlank),
                )
            }
            return WidgetContent("今日课表", subtitle, rows)
        }

        private data class Palette(val background: Int, val primary: Int, val secondary: Int)

        private fun palette(context: Context, value: WidgetSettings): Palette {
            val background = when (value.theme) {
                WidgetTheme.SYSTEM -> R.drawable.widget_panel_system
                WidgetTheme.LIGHT -> R.drawable.widget_panel_light
                WidgetTheme.DARK -> R.drawable.widget_panel_dark
                WidgetTheme.GLASS -> R.drawable.widget_panel_glass
            }
            val text = when {
                value.opacity <= 40 || value.theme == WidgetTheme.DARK || value.theme == WidgetTheme.GLASS ->
                    R.color.widget_text_on_dark to R.color.widget_secondary_on_dark
                value.theme == WidgetTheme.LIGHT ->
                    R.color.widget_text_on_light to R.color.widget_secondary_on_light
                else -> R.color.widget_text_system to R.color.widget_secondary_system
            }
            return Palette(background, ContextCompat.getColor(context, text.first), ContextCompat.getColor(context, text.second))
        }

        private fun render(context: Context, views: RemoteViews, content: WidgetContent, colors: Palette, maxRows: Int) {
            views.setTextViewText(R.id.widget_title, content.title)
            views.setTextViewText(R.id.widget_subtitle, content.subtitle.orEmpty())
            views.setViewVisibility(R.id.widget_subtitle, if (content.subtitle.isNullOrBlank()) View.GONE else View.VISIBLE)
            views.removeAllViews(R.id.widget_rows)
            content.rows.take(maxRows).forEach { row ->
                val child = RemoteViews(context.packageName, R.layout.widget_plugin_row)
                child.setTextViewText(R.id.row_leading, row.leading.orEmpty())
                child.setTextViewText(R.id.row_title, row.title)
                child.setTextViewText(R.id.row_trailing, row.trailing.orEmpty())
                child.setTextColor(R.id.row_leading, colors.secondary)
                child.setTextColor(R.id.row_title, colors.primary)
                child.setTextColor(R.id.row_trailing, colors.secondary)
                child.setViewVisibility(R.id.row_leading, if (row.leading.isNullOrBlank()) View.GONE else View.VISIBLE)
                child.setViewVisibility(R.id.row_trailing, if (row.trailing.isNullOrBlank()) View.GONE else View.VISIBLE)
                views.addView(R.id.widget_rows, child)
            }
        }
    }

    private class Host(private val context: Context) : WidgetHost {
        override fun <T : Any> service(key: ServiceKey<T>): T? =
            (context.applicationContext as HApplication).pluginHost.service(key)
    }
}
