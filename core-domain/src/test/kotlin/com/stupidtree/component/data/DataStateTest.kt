package com.stupidtree.component.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DataStateTest {

    @Test
    fun nullDataBecomesFetchFailed() {
        val state = DataState<String?>(null)
        assertEquals(DataState.STATE.FETCH_FAILED, state.state)
        assertNull(state.data)
    }

    @Test
    fun valueDataBecomesSuccess() {
        val state = DataState("timetable")
        assertEquals(DataState.STATE.SUCCESS, state.state)
        assertEquals("timetable", state.data)
    }

    @Test
    fun statusOnlyConstructorKeepsMessage() {
        val state = DataState<String>(DataState.STATE.NOT_LOGGED_IN, "login required")
        assertEquals(DataState.STATE.NOT_LOGGED_IN, state.state)
        assertEquals("login required", state.message)
        assertFalse(state.fromCache)
    }
}
