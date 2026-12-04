package com.stupidtree.hitax.livecourse

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.stupidtree.hita.api.LiveCourseSpec

internal class LiveCourseStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("live_courses", Context.MODE_PRIVATE)

    fun all(): List<LiveCourseSpec> = synchronized(lock) {
        runCatching { gson.fromJson<List<LiveCourseSpec?>>(prefs.getString(KEY, null), type).orEmpty().filterNotNull() }
            .getOrDefault(emptyList())
    }

    fun upsert(spec: LiveCourseSpec) = synchronized(lock) {
        val remaining = all().filterNot { it.ownerId == spec.ownerId && it.id == spec.id }
        save((remaining + spec).takeLast(MAX_MANUAL))
    }

    fun remove(ownerId: String, id: String) = synchronized(lock) {
        save(all().filterNot { it.ownerId == ownerId && it.id == id })
    }

    fun removeAll(ownerId: String) = synchronized(lock) {
        save(all().filterNot { it.ownerId == ownerId })
    }

    fun prune(before: Long) = synchronized(lock) {
        val old = all()
        val retained = old.filter { it.endAtMillis > before }
        if (old.size != retained.size) save(retained)
    }

    fun regular(): List<LiveCourseOccurrence> = synchronized(lock) {
        runCatching {
            gson.fromJson<List<LiveCourseOccurrence?>>(prefs.getString(KEY_REGULAR, null), regularType)
                .orEmpty().filterNotNull().filter { it.valid }
        }.getOrDefault(emptyList())
    }

    fun replaceRegular(items: List<LiveCourseOccurrence>) = synchronized(lock) {
        prefs.edit().putString(KEY_REGULAR, gson.toJson(items)).apply()
    }

    private fun save(items: List<LiveCourseSpec>) {
        prefs.edit().putString(KEY, gson.toJson(items)).apply()
    }

    companion object {
        private const val KEY = "items"
        private const val KEY_REGULAR = "regular_snapshot"
        private const val MAX_MANUAL = 250
        private val lock = Any()
        private val gson = Gson()
        private val type = object : TypeToken<List<LiveCourseSpec>>() {}.type
        private val regularType = object : TypeToken<List<LiveCourseOccurrence>>() {}.type
    }
}

internal fun LiveCourseSpec.occurrence(): LiveCourseOccurrence? =
    runCatching { LiveCourseOccurrence(
        ownerId.takeIf { it.isNotBlank() } ?: return null,
        id, title.take(120), "", url.take(2_048), startAtMillis, endAtMillis, advanceMinutes,
    ).takeIf { it.valid } }.getOrNull()
