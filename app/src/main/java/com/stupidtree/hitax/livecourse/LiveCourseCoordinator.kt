package com.stupidtree.hitax.livecourse

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.stupidtree.hita.api.TimetableService
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.data.model.timetable.EventItem
import java.time.LocalDate
import java.time.ZoneId

/** One snapshot, one wakeup and one notification; all platform effects on the main thread. */
internal object LiveCourseCoordinator {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val urlPattern = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private var migrated = false
    private var watch: LiveData<List<EventItem>>? = null
    private var watchedService: TimetableService? = null
    private var watchedDay: LocalDate? = null
    private var observer: Observer<List<EventItem>>? = null

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = refresh(app, allowGuard = true)
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        refresh(app)
    }

    fun refresh(context: Context, allowGuard: Boolean = false, resetWatch: Boolean = false) {
        val app = context.applicationContext
        main.post {
            val options = LiveCourseSettings.read(app)
            val store = LiveCourseStore(app)
            if (!migrated) {
                store.all().forEach { spec ->
                    spec.occurrence()?.let { LiveCourseAlarm.cancelLegacy(app, spec.ownerId, spec.id) }
                }
                migrated = true
            }
            val now = System.currentTimeMillis()
            val day = LocalDate.now()
            attachWatch(app, options, day, resetWatch)
            val plan = plan(options, now, store)
            val notificationAllowed = options.enabled && LiveCourseNotifications.allowed(app)
            val nextDay = if (options.includeRegular && notificationAllowed)
                day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() else null
            LiveCourseAlarm.replace(app, if (notificationAllowed) listOfNotNull(plan.next, nextDay).minOrNull() else null)
            val state = plan.state.takeIf { notificationAllowed }
            val running = LiveCourseGuardService.running
            if (running != null) {
                running.render(state, now)
            } else if (state == null) {
                LiveCourseNotifications.cancel(app)
            } else if (state.phase != LiveCoursePhase.ENDED && allowGuard && startGuard(app)) {
                // The service owns the stable notification and sub-minute updates.
            } else {
                LiveCourseNotifications.post(app, state, now)
            }
        }
    }

    fun current(context: Context, now: Long): LiveCourseState? {
        val options = LiveCourseSettings.read(context)
        if (!options.enabled || !LiveCourseNotifications.allowed(context)) return null
        return plan(options, now, LiveCourseStore(context)).state
    }

    private fun plan(options: LiveCourseOptions, now: Long, store: LiveCourseStore): LiveCoursePlan {
        store.prune(now - END_GRACE_MS)
        val manual = store.all().mapNotNull { it.occurrence() }
        val regular = if (options.includeRegular && watchedService != null) store.regular() else emptyList()
        return planLiveCourses(manual + regular, options, now)
    }

    private fun startGuard(context: Context): Boolean =
        try {
            ContextCompat.startForegroundService(context, Intent(context, LiveCourseGuardService::class.java))
            true
        } catch (_: IllegalStateException) {
            // Android 12+ may disallow a background foreground-service start.
            false
        } catch (_: SecurityException) {
            false
        }

    private fun attachWatch(app: Context, options: LiveCourseOptions, day: LocalDate, force: Boolean) {
        val service = if (options.enabled && options.includeRegular)
            (app as? HApplication)?.pluginHost?.service(TimetableService.KEY) else null
        if (!force && watchedService === service && watchedDay == day) return
        observer?.let { watch?.removeObserver(it) }
        watchedService = service
        watchedDay = day
        observer = null
        watch = null
        if (service == null) return

        val zone = ZoneId.systemDefault()
        val from = day.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val through = day.plusDays(8).atStartOfDay(zone).toInstant().toEpochMilli()
        val data = service.getEventsDuring(from, through)
        val consumer = Observer<List<EventItem>> { events ->
            val courses = events.orEmpty().asSequence().filter { it.type == EventItem.TYPE.CLASS }
                .mapNotNull { event ->
                    val raw = event.place.orEmpty()
                    val url = urlPattern.find(raw)?.value.orEmpty()
                    val place = if (url.isEmpty()) raw else raw.replace(url, "").trim()
                    LiveCourseOccurrence(null, event.id, event.name.take(120), place.take(120),
                        url.take(2_048), event.from.time, event.to.time, 10).takeIf { it.valid }
                }.sortedBy { it.start }.take(350).toList()
            LiveCourseStore(app).replaceRegular(courses)
            refresh(app)
        }
        observer = consumer
        watch = data
        data.observeForever(consumer)
    }
}
