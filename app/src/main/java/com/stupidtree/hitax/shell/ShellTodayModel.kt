package com.stupidtree.hitax.shell

/**
 * Pure presentation mode for the Today agenda section, aligned with upstream
 * HITA_Android `TodayAgendaList`.
 */
internal enum class TodayAgendaMode {
    NO_TARGET,
    BOTH_EMPTY,
    TODAY_EMPTY_WITH_TOMORROW,
    FINISHED_WITH_TODAY,
    IN_PROGRESS,
}

internal fun resolveTodayAgendaMode(
    hasTimetable: Boolean,
    hasTodayEvents: Boolean,
    allFinished: Boolean,
    hasTomorrowEvents: Boolean,
): TodayAgendaMode = when {
    !hasTimetable -> TodayAgendaMode.NO_TARGET
    !allFinished -> TodayAgendaMode.IN_PROGRESS
    !hasTodayEvents && !hasTomorrowEvents -> TodayAgendaMode.BOTH_EMPTY
    !hasTodayEvents && hasTomorrowEvents -> TodayAgendaMode.TODAY_EMPTY_WITH_TOMORROW
    else -> TodayAgendaMode.FINISHED_WITH_TODAY
}
