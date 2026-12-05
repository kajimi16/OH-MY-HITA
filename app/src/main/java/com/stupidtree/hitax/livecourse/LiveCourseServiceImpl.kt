package com.stupidtree.hitax.livecourse

import android.content.Context
import com.stupidtree.hita.api.LiveCourseService
import com.stupidtree.hita.api.LiveCourseSpec

internal class LiveCourseServiceImpl(context: Context) : LiveCourseService {
    private val app = context.applicationContext
    private val store = LiveCourseStore(app)

    override fun schedule(spec: LiveCourseSpec): Boolean {
        if (spec.occurrence() == null || spec.endAtMillis <= System.currentTimeMillis() ||
            spec.ownerId.length > 200 || spec.id.length > 250) return false
        store.upsert(spec.copy(title = spec.title.take(120), url = spec.url.take(2_048)))
        LiveCourseCoordinator.refresh(app, allowGuard = true)
        return true
    }

    override fun cancel(ownerId: String, id: String) {
        store.remove(ownerId, id)
        LiveCourseAlarm.cancelLegacy(app, ownerId, id)
        LiveCourseCoordinator.refresh(app)
    }

    override fun cancelAll(ownerId: String) {
        store.all().filter { it.ownerId == ownerId }.forEach {
            LiveCourseAlarm.cancelLegacy(app, it.ownerId, it.id)
        }
        store.removeAll(ownerId)
        LiveCourseCoordinator.refresh(app)
    }
}
