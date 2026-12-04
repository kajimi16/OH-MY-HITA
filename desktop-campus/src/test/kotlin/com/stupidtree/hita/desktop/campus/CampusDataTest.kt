package com.stupidtree.hita.desktop.campus

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

internal const val DEMO_BUILDINGS = """{"content":[{"DM":"demo-north","MC":"示例·北教学楼"},{"DM":"demo-south","MC":"示例·南教学楼"}]}"""
internal const val DEMO_ROOMS = """{"content":[
    {"CDMC":"B120","DJ1":"0","DJ2":"occupied","DJ3":"0"},
    {"CDMC":"B102","DJ1":0,"DJ2":"0","DJ3":"occupied"},
    {"CDMC":"B108","DJ1":"0","DJ2":"0","DJ3":0}
]}"""
internal const val DEMO_PEOPLE = """{"success":true,"model":{"curInNum":"127","todayInNum":318}}"""
internal const val DEMO_SEATS = """{"success":true,"model":{"haveUse":18,"useAble":"12"}}"""
internal const val DEMO_PODS = """{"errorList":[],"data":[
    {"id":1,"name":"S-03","areaFullName":"示例馆·一层","spaceTypeId":41,
    "allowUseDurationList":["09:00-13:00","18:00-20:00","09:72-11:00"],"disabledDurationList":["10:00-11:00"]},
    {"id":2,"name":"Q-08","areaFullName":"示例馆·二层","spaceTypeId":"42",
    "allowUseDurationList":["16:00-18:00"],"disabledDurationList":["16:00-18:00"]},
    {"id":3,"name":"非静音舱","spaceTypeId":999}
]}"""

class CampusDataTest {
    @Test fun roomsMustBeFreeForEveryRequestedPeriod() {
        val data = CampusPayload.rooms(DEMO_ROOMS)
        assertEquals(listOf("B102", "B108"), availableRooms(data, 1, 4, "B").map(Room::name))
        assertEquals(listOf("B108", "B120"), availableRooms(data, 5, 6, "").map(Room::name))
        assertEquals(listOf("B108"), availableRooms(data, 1, 4, " b108 ").map(Room::name))
        assertTrue(availableRooms(data, 11, 12, "").isEmpty())
    }

    @Test fun missingOrConflictingOccupancyIsNotDisplayedAsFree() {
        val data = CampusPayload.rooms("""{"content":[{"CDMC":"R01","DJ1":"0","DJ2":null},{"CDMC":"R01","DJ1":"x","DJ2":0}]}""")
        assertEquals(emptySet<Int>(), data.single().free)
    }

    @Test fun librarySupportsMixedNumericTypesAndRejectsIncompletePayload() {
        assertEquals(Library(127, 318, 18, 12), CampusPayload.library(DEMO_PEOPLE, DEMO_SEATS))
        for (bad in listOf("<html>gateway</html>", "{}", """{"success":true,"model":{"haveUse":3}}""")) {
            assertFailure(CampusFailure.RESPONSE) { CampusPayload.library(DEMO_PEOPLE, bad) }
        }
    }

    @Test fun podsUseKnownTypesAndSubtractBlockedTimes() {
        val result = CampusPayload.pods(DEMO_PODS).associateBy(Pod::id)
        assertEquals(setOf(1, 2), result.keys)
        assertEquals(listOf("09:00-10:00", "11:00-13:00", "18:00-20:00"), result.getValue(1).windows)
        assertTrue(result.getValue(2).windows.isEmpty())
        assertFailure(CampusFailure.RESPONSE) { CampusPayload.pods("""{"errorList":[{"code":"DEMO"}]}""") }
        assertEquals(emptyList<Pod>(), CampusPayload.pods("""{"data":[]}"""))
    }

    @Test fun onlyIntendedReadRoutesAndCredentialsAreUsed() {
        val history = mutableListOf<CampusRequest>()
        val client = LiveCampusBackend(CampusTransport {
            history += it
            when {
                it.url.path.endsWith("queryjxllist") -> DEMO_BUILDINGS
                it.url.path.endsWith("querycdzyxx") -> DEMO_ROOMS
                it.url.path.endsWith("peoples") -> DEMO_PEOPLE
                it.url.path.endsWith("room-nums") -> DEMO_SEATS
                it.url.path.endsWith("web/spaces") -> DEMO_PODS
                else -> fail("Unexpected read route").let { "" }
            }
        })
        val access = QueryAccess(eas = "Bearer demo-placeholder", portal = "sample=fixture")
        val date = LocalDate.of(2030, 1, 24)
        val building = client.buildings(access).first()
        client.rooms(access, date, building)
        client.library(access)
        client.pods(access, date)
        assertEquals(5, history.size)
        assertEquals(listOf(EAS_HOST, EAS_HOST, LIBRARY_HOST, LIBRARY_HOST, LIBRARY_HOST), history.map { it.url.host })
        assertEquals(date.toString(), history[1].form?.get("nyr"))
        assertEquals(building.id, history[1].form?.get("jxl"))
        assertTrue(history.take(2).all { it.headers["Authorization"] != null && "Cookie" !in it.headers })
        assertTrue(history.drop(2).all { it.form == null && it.headers.keys == setOf("Cookie") })
        assertTrue(history.last().url.rawQuery.contains("selectedDate=2030-01-24"))
        assertTrue(history.last().url.path.endsWith("web/spaces"))
    }

    @Test fun unavailableOrMalformedSessionIsRejectedBeforeTransport() {
        val backend = LiveCampusBackend(CampusTransport { fail("Must not send a request"); "" })
        assertFailure(CampusFailure.SESSION) { backend.buildings(QueryAccess()) }
        assertFailure(CampusFailure.SESSION) { backend.pods(QueryAccess(), LocalDate.of(2030, 1, 24)) }
        assertFailure(CampusFailure.SESSION) { backend.library(QueryAccess(portal = "sample=one\r\nOther: value")) }
    }

    private fun assertFailure(kind: CampusFailure, action: () -> Unit) {
        try {
            action()
            fail("Expected $kind")
        } catch (failure: CampusQueryException) {
            assertEquals(kind, failure.kind)
        }
    }
}
