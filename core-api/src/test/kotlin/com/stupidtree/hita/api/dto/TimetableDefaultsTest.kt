package com.stupidtree.hita.api.dto

import org.junit.Assert.assertEquals
import org.junit.Test

class TimetableDefaultsTest {

    @Test
    fun defaultPeriodsMatchTheTwelvePeriodContract() {
        val periods = TimetableDefaults.periods()
        assertEquals(12, periods.size)
        assertEquals(TimePeriodDto(8, 30, 9, 20), periods.first())
        assertEquals(TimePeriodDto(21, 40, 22, 30), periods.last())
    }
}
