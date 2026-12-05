package com.stupidtree.hitax.livecourse

internal const val LIVE_UI_PLUGIN_ID = "com.stupidtree.hita.ui.live"
internal const val MINUTE_MS = 60_000L
internal const val END_GRACE_MS = 5 * MINUTE_MS
internal const val MAX_DURATION_MS = 24 * 60 * MINUTE_MS

internal data class LiveCourseOptions(
    val enabled: Boolean = true,
    val leadOverride: Int? = null,
    val includeRegular: Boolean = false,
    val autoDismiss: Boolean = true,
) {
    fun lead(owner: String?, requested: Int): Int =
        if (owner == null || owner == LIVE_UI_PLUGIN_ID) leadOverride ?: normalizeLead(requested)
        else normalizeLead(requested)
}

internal fun normalizeLead(minutes: Int): Int = minutes.coerceIn(0, 60)

internal data class LiveCourseOccurrence(
    val owner: String?,
    val id: String,
    val title: String,
    val place: String,
    val url: String,
    val start: Long,
    val end: Long,
    val advance: Int,
) {
    val valid get() = id.isNotBlank() && title.isNotBlank() && start > 0L &&
        end > start && end - start <= MAX_DURATION_MS
    fun begins(options: LiveCourseOptions) = start - options.lead(owner, advance) * MINUTE_MS
    fun nearEnd() = maxOf(start, end - 3 * MINUTE_MS)
}

internal enum class LiveCoursePhase { BEFORE, IN_PROGRESS, ENDING, ENDED }

internal data class LiveCourseState(
    val occurrence: LiveCourseOccurrence,
    val phase: LiveCoursePhase,
    val progress: Int,
    val deadline: Long,
)

internal data class LiveCoursePlan(val state: LiveCourseState?, val next: Long?)

internal fun planLiveCourses(
    items: List<LiveCourseOccurrence>, options: LiveCourseOptions, now: Long,
): LiveCoursePlan {
    if (!options.enabled) return LiveCoursePlan(null, null)
    // 同一堂课只展示一次：手动添加的直播入口优先，普通课表可补充地点。
    val regular = items.filter { it.owner == null }.associateBy { it.id to it.start }
    val eligible = items.asSequence().filter {
        it.valid && (options.includeRegular || it.owner != null)
    }.sortedWith(compareBy<LiveCourseOccurrence>({ it.owner == null }, { it.owner.orEmpty() }))
        .distinctBy { Triple(it.owner?.takeUnless { owner -> owner == LIVE_UI_PLUGIN_ID }, it.id, it.start) }
        .map { item ->
            val source = regular[item.id to item.start]
            if (source != null && item.place.isBlank()) item.copy(place = source.place) else item
        }.toList()
    val order = compareBy<LiveCourseOccurrence>({ it.start }, { it.end }, { it.id }, { it.owner.orEmpty() })
    val active = eligible.filter { now in it.start until it.end }.minWithOrNull(order)
    val upcoming = eligible.filter { now in it.begins(options) until it.start }.minWithOrNull(order)
    val ended = if (options.autoDismiss) null else eligible
        .filter { now >= it.end && now - it.end < END_GRACE_MS }.maxWithOrNull(order)
    val selected = active ?: upcoming ?: ended
    val state = selected?.let { course ->
        val phase = when {
            now < course.start -> LiveCoursePhase.BEFORE
            now >= course.end -> LiveCoursePhase.ENDED
            now >= course.nearEnd() -> LiveCoursePhase.ENDING
            else -> LiveCoursePhase.IN_PROGRESS
        }
        val progress = ((now.coerceIn(course.start, course.end) - course.start) * 100L /
            (course.end - course.start)).toInt()
        LiveCourseState(course, phase, progress, when (phase) {
            LiveCoursePhase.BEFORE -> course.start
            LiveCoursePhase.ENDED -> course.end + END_GRACE_MS
            else -> course.end
        })
    }
    val next = eligible.asSequence().flatMap { course ->
        sequenceOf(course.begins(options), course.start, course.nearEnd(), course.end,
            if (options.autoDismiss) 0L else course.end + END_GRACE_MS)
    }.filter { it > now }.minOrNull()
    return LiveCoursePlan(state, next)
}
