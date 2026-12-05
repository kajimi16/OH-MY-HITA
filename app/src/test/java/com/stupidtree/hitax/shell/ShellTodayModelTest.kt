package com.stupidtree.hitax.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class ShellTodayModelTest {

    @Test
    fun noTimetableReturnsNoTargetEvenWhenEventsEmpty() {
        assertEquals(
            TodayAgendaMode.NO_TARGET,
            resolveTodayAgendaMode(
                hasTimetable = false,
                hasTodayEvents = false,
                allFinished = true,
                hasTomorrowEvents = false,
            ),
        )
    }

    @Test
    fun emptyTodayAndEmptyTomorrowReturnsSingleBothEmptyMode() {
        assertEquals(
            TodayAgendaMode.BOTH_EMPTY,
            resolveTodayAgendaMode(
                hasTimetable = true,
                hasTodayEvents = false,
                allFinished = true,
                hasTomorrowEvents = false,
            ),
        )
    }

    @Test
    fun emptyTodayWithTomorrowEventsReturnsTodayEmptyWithTomorrow() {
        assertEquals(
            TodayAgendaMode.TODAY_EMPTY_WITH_TOMORROW,
            resolveTodayAgendaMode(
                hasTimetable = true,
                hasTodayEvents = false,
                allFinished = true,
                hasTomorrowEvents = true,
            ),
        )
    }

    @Test
    fun finishedTodayEventsReturnsFinishedWithTodayMode() {
        assertEquals(
            TodayAgendaMode.FINISHED_WITH_TODAY,
            resolveTodayAgendaMode(
                hasTimetable = true,
                hasTodayEvents = true,
                allFinished = true,
                hasTomorrowEvents = false,
            ),
        )
    }

    @Test
    fun remainingEventsReturnsInProgressMode() {
        assertEquals(
            TodayAgendaMode.IN_PROGRESS,
            resolveTodayAgendaMode(
                hasTimetable = true,
                hasTodayEvents = true,
                allFinished = false,
                hasTomorrowEvents = true,
            ),
        )
    }
}
