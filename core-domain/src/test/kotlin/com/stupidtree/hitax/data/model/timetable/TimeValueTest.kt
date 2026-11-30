package com.stupidtree.hitax.data.model.timetable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class TimeValueTest {

    @Test
    fun distanceAcrossHourBoundary() {
        val from = TimeInDay(8, 30)
        val to = TimeInDay(9, 20)
        assertEquals(50, from.getDistanceInMinutes(to))
        assertEquals(TimeInDay(9, 20), from.getAdded(50))
    }

    @Test
    fun periodIncludesBothEndpointsAndRejectsOutsideMinute() {
        val period = TimePeriodInDay(TimeInDay(8, 30), TimeInDay(9, 20))
        assertEquals(50, period.getLengthInMinutes())
        assertTrue(period.contains(TimeInDay(8, 30)))
        assertTrue(period.contains(TimeInDay(9, 20)))
        assertTrue(period.contains(TimeInDay(8, 59)))
        assertFalse(period.contains(TimeInDay(9, 21)))
        assertFalse(period.contains(TimeInDay(8, 29)))
    }

    @Test
    fun mondayIsMidnightAndMonday() {
        val timestamp = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 30, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val monday = TimeMath.getMonday(timestamp)
        assertEquals(Calendar.MONDAY, monday.get(Calendar.DAY_OF_WEEK))
        assertEquals(0, monday.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, monday.get(Calendar.MINUTE))
    }

    @Test
    fun utcPlusEightClockFields() {
        assertEquals(8, TimeMath.getHour(0L))
        assertEquals(0, TimeMath.getMinute(0L))
        assertEquals(9, TimeMath.getHour(60L * 60L * 1000L))
        assertEquals(30, TimeMath.getMinute(30L * 60L * 1000L))
    }
}
