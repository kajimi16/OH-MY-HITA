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
internal const val DEMO_TERMS = """{"code":200,"content":[{"SFDQXQ":"0","XN":"2029-2030","XQ":"1"},{"SFDQXQ":"1","XN":"2029-2030","XQ":"2"}]}"""
internal const val DEMO_WEEK1 = """{"code":200,"content":[{"rqList":[{"XQDM":1,"RQ":"2030-01-21"},{"XQDM":4,"RQ":"2030-01-24"}]}]}"""
internal const val DEMO_LEFT_ZHOU = """{"total":3,"list":[
    {"DM":"H301","MC":"H301","ZWS":78,"SFKJ":"1"},
    {"DM":"H302","MC":"H302","ZWS":40,"SFKJ":"1"},
    {"DM":"H408","MC":"H408","ZWS":60,"SFKJ":"0"}
]}"""
internal const val DEMO_RIGHT_ZHOU = """[
    {"XQJ":1,"XJ":1,"CDDM":"H301","JYBJ":null,"PKBJ":"排","PKJYBJ":"0","JYSB":"0","PKSB":"0"},
    {"XQJ":4,"XJ":5,"CDDM":"H302","JYBJ":null,"PKBJ":"排","PKJYBJ":"0","JYSB":"0","PKSB":"0"},
    {"XQJ":4,"XJ":8,"CDDM":"H302","JYBJ":null,"PKBJ":"排","PKJYBJ":"0","JYSB":"0","PKSB":"0"},
    {"XQJ":4,"XJ":9,"CDDM":"H302","JYBJ":"借","PKBJ":null,"PKJYBJ":"0","JYSB":"1","PKSB":"0"},
    {"XQJ":4,"XJ":9,"CDDM":"H408","JYBJ":null,"PKBJ":"考","PKJYBJ":"0","JYSB":"0","PKSB":"0"}
]"""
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

    @Test fun detailedRoomsParseClassExamBorrowAndFilterModes() {
        val rooms = CampusPayload.detailedRooms(DEMO_LEFT_ZHOU, DEMO_RIGHT_ZHOU, dayOfWeek = 4)
        assertEquals(3, rooms.size)
        val byName = rooms.associateBy(Room::name)

        val h301 = byName.getValue("H301")
        assertEquals((1..12).toSet(), h301.free)
        assertTrue(h301.occupied.isEmpty())
        assertEquals(78, h301.capacity)
        assertEquals(true, h301.borrowable)
        assertTrue(h301.detailed)

        val h302 = byName.getValue("H302")
        assertEquals(40, h302.capacity)
        assertEquals(true, h302.borrowable)
        assertEquals(RoomOccupancyKind.CLASS, h302.occupied[5]?.kind)
        assertEquals(RoomOccupancyKind.CLASS, h302.occupied[8]?.kind)
        assertEquals(RoomOccupancyKind.BORROW, h302.occupied[9]?.kind)
        assertEquals(true, h302.occupied[9]?.borrowFlag)
        assertFalse(5 in h302.free)
        assertFalse(9 in h302.free)
        assertEquals(setOf(1, 2, 3, 4, 6, 7, 10, 11, 12), h302.free)

        val h408 = byName.getValue("H408")
        assertEquals(60, h408.capacity)
        assertEquals(false, h408.borrowable)
        assertEquals(RoomOccupancyKind.EXAM, h408.occupied[9]?.kind)

        assertEquals(listOf("H301", "H302", "H408"), filterRooms(rooms, RoomViewFilter.ALL, 1, 12, "").map(Room::name))
        assertEquals(listOf("H301"), filterRooms(rooms, RoomViewFilter.FREE_ONLY, 1, 12, "").map(Room::name))
        assertEquals(listOf("H302"), filterRooms(rooms, RoomViewFilter.BORROWED, 1, 12, "").map(Room::name))
        assertTrue(filterRooms(rooms, RoomViewFilter.BORROWED, 1, 8, "").isEmpty())
        assertEquals(listOf("H302", "H408"), filterRooms(rooms, RoomViewFilter.OCCUPIED, 9, 10, "").map(Room::name))
        assertEquals("1–4、6–7、10–12", formatPeriodRanges(h302.free))
    }

    @Test fun onlyIntendedReadRoutesAndCredentialsAreUsed() {
        val history = mutableListOf<CampusRequest>()
        val client = LiveCampusBackend(CampusTransport {
            history += it
            when {
                it.url.path.endsWith("queryjxllist") -> DEMO_BUILDINGS
                it.url.path.endsWith("queryxnxqlist") -> DEMO_TERMS
                it.url.path.endsWith("app/Kbcx/query") -> DEMO_WEEK1
                it.url.path.endsWith("cdkb/querycdzyleftzhou") -> DEMO_LEFT_ZHOU
                it.url.path.endsWith("cdkb/querycdzyrightzhou") -> DEMO_RIGHT_ZHOU
                it.url.path.endsWith("peoples") -> DEMO_PEOPLE
                it.url.path.endsWith("room-nums") -> DEMO_SEATS
                it.url.path.endsWith("web/spaces") -> DEMO_PODS
                else -> fail("Unexpected read route: ${it.url.path}").let { "" }
            }
        })
        val access = QueryAccess(eas = "Bearer demo-placeholder", portal = "sample=fixture")
        val date = LocalDate.of(2030, 1, 24)
        val building = client.buildings(access).first()
        val rooms = client.rooms(access, date, building)
        client.library(access)
        client.pods(access, date)
        assertEquals(8, history.size)
        assertEquals(
            listOf(EAS_HOST, EAS_HOST, EAS_HOST, EAS_HOST, EAS_HOST, LIBRARY_HOST, LIBRARY_HOST, LIBRARY_HOST),
            history.map { it.url.host },
        )
        val leftReq = history.first { it.url.path.endsWith("querycdzyleftzhou") }
        assertEquals("2029-2030", leftReq.form?.get("pxn"))
        assertEquals("2", leftReq.form?.get("pxq"))
        assertEquals("1", leftReq.form?.get("qsjsz"))
        assertEquals(building.id, leftReq.form?.get("jxl"))
        assertEquals(48, leftReq.form?.get("zc")?.length)
        assertEquals('1', leftReq.form?.get("zc")?.get(1))
        assertEquals(RoomOccupancyKind.BORROW, rooms.first { it.name == "H302" }.occupied[9]?.kind)
        assertTrue(history.take(5).all { it.headers["Authorization"] != null && "Cookie" !in it.headers })
        assertTrue(history.drop(5).all { it.form == null && it.headers.keys == setOf("Cookie") })
        assertTrue(history.last().url.rawQuery.contains("selectedDate=2030-01-24"))
        assertTrue(history.last().url.path.endsWith("web/spaces"))
    }

    @Test fun fallsBackToBinaryQuerycdzyxxWhenDetailedScheduleUnavailable() {
        val history = mutableListOf<CampusRequest>()
        val client = LiveCampusBackend(CampusTransport {
            history += it
            when {
                it.url.path.endsWith("queryxnxqlist") -> DEMO_TERMS
                it.url.path.endsWith("app/Kbcx/query") -> DEMO_WEEK1
                it.url.path.endsWith("cdkb/querycdzyleftzhou") -> throw CampusQueryException(CampusFailure.NETWORK)
                it.url.path.endsWith("querycdzyxx") -> DEMO_ROOMS
                else -> fail("Unexpected route: ${it.url.path}").let { "" }
            }
        })
        val access = QueryAccess(eas = "Bearer demo-placeholder")
        val rooms = client.rooms(access, LocalDate.of(2030, 1, 24), Building("14", "教学楼II"))
        assertTrue(rooms.none { it.detailed })
        assertEquals(listOf("B108", "B120"), availableRooms(rooms, 5, 6, "").map(Room::name))
        assertTrue(history.any { it.url.path.endsWith("querycdzyxx") })
    }

    @Test fun roomScheduleDetailsParsesBorrowerPhoneReasonAndMultiBlockCells() {
        val rawDetails = """
        [
          {
            "KEY": "xq4_jc9",
            "CDDM": "H302",
            "SKSJ": "【借用】[14周]学院专题分享<br/>[J9]使用人：示例借用人 联系电话：13800000000<br/>借用原因：学术交流活动",
            "SKSJ_EN": "[14]Academic Seminar"
          },
          {
            "KEY": "xq4_jc5",
            "CDDM": "H302",
            "KCDM": "CS3001",
            "SKSJ": "【本】操作系统\n张老师[1-12周][J5]\n【借用】[14周]班会讨论 借用人：王同学 手机：13900000000 事由：期中班会"
          },
          {
            "KEY": "xq1_jc3",
            "CDDM": "H302",
            "SKSJ": "【本】数据结构[1-15单周][J3]",
            "JSXM": "李老师"
          },
          {
            "KEY": "xq2_jc7",
            "CDDM": "H302",
            "JYR": "赵同学",
            "LXDH": "13700000000",
            "JYYY": "社团排练",
            "SKSJ_EN": "[14]"
          }
        ]
        """.trimIndent() // pii-ok: synthetic fixture

        val parsed = CampusPayload.roomScheduleDetails(rawDetails, fallbackRoomCode = "H302")
        val day14 = filterRoomDetails(parsed, week = 14, dayOfWeek = 4, allSemester = false)
        assertEquals(2, day14.size)

        val jc5 = day14[0]
        assertEquals(5, jc5.period)
        assertEquals(RoomOccupancyKind.BORROW, jc5.kind)
        assertEquals("王同学", jc5.borrower)
        assertEquals("13900000000", jc5.phone) // pii-ok: synthetic fixture
        assertEquals("期中班会", jc5.reason)

        val jc9 = day14[1]
        assertEquals(9, jc9.period)
        assertEquals(RoomOccupancyKind.BORROW, jc9.kind)
        assertEquals("示例借用人", jc9.borrower)
        assertEquals("13800000000", jc9.phone) // pii-ok: synthetic fixture
        assertEquals("学术交流活动", jc9.reason)
        assertEquals(setOf(14), jc9.weeks)

        val mondayOdd = parsed.first { it.weekday == 1 && it.period == 3 }
        assertEquals(RoomOccupancyKind.CLASS, mondayOdd.kind)
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), mondayOdd.weeks)
        assertFalse(14 in mondayOdd.weeks)

        val structuredBorrow = parsed.first { it.weekday == 2 && it.period == 7 }
        assertEquals(RoomOccupancyKind.BORROW, structuredBorrow.kind)
        assertEquals("赵同学", structuredBorrow.borrower)
        assertEquals("13700000000", structuredBorrow.phone) // pii-ok: synthetic fixture
        assertEquals("社团排练", structuredBorrow.reason)

        assertEquals("1–3、5", formatWeekRanges(listOf(1, 2, 3, 5)))
        assertFailure(CampusFailure.SESSION) {
            CampusPayload.roomScheduleDetails(
                """{"code":500,"msg":"java.lang.String cannot be cast to com.inco.security.rbac.entity.UserManagerEntity"}""",
                "H302",
            )
        }
    }

    @Test fun roomDetailsUsesWebEasHostAndCookieOnly() {
        val history = mutableListOf<CampusRequest>()
        val client = LiveCampusBackend(CampusTransport {
            history += it
            when {
                it.url.path.endsWith("queryxnxqdata") -> DEMO_TERMS
                it.url.path.endsWith("cdkb/querycdkbList") -> """
                    [
                      {
                        "KEY":"xq4_jc9",
                        "CDDM":"H302",
                        "SKSJ":"【借用】[14周]使用人：示例借用人 联系电话：13800000000 借用原因：专题报告"
                      }
                    ]
                """.trimIndent() // pii-ok: synthetic fixture
                else -> fail("Unexpected route: ${it.url.path}").let { "" }
            }
        })
        val access = QueryAccess(easWebCookie = "SESSION=demo-web-fixture", easWebProxy = false) // pii-ok: synthetic fixture
        val room = Room(name = "H302", free = (1..8).toSet(), occupied = emptyMap(), capacity = 40, borrowable = true, detailed = true, id = "H302")
        val result = client.roomDetails(access, LocalDate.of(2030, 1, 24), room)
        assertEquals(2, history.size)
        assertTrue(history.all { it.url.host == EAS_WEB_HOST && "Authorization" !in it.headers })
        val detailReq = history.last()
        assertEquals("SESSION=demo-web-fixture", detailReq.headers["Cookie"]) // pii-ok: synthetic fixture
        assertEquals("01", detailReq.headers["RoleCode"])
        assertEquals("H302", detailReq.form?.get("cddm"))
        assertEquals("2029-2030", detailReq.form?.get("xn"))
        assertEquals("2", detailReq.form?.get("xq"))
        assertEquals("示例借用人", result.entries.single().borrower)
    }

    @Test fun unavailableOrMalformedSessionIsRejectedBeforeTransport() {
        val backend = LiveCampusBackend(CampusTransport { fail("Must not send a request"); "" })
        assertFailure(CampusFailure.SESSION) { backend.buildings(QueryAccess()) }
        assertFailure(CampusFailure.SESSION) { backend.pods(QueryAccess(), LocalDate.of(2030, 1, 24)) }
        assertFailure(CampusFailure.SESSION) { backend.library(QueryAccess(portal = "sample=one\r\nOther: value")) }
        assertFailure(CampusFailure.SESSION) { backend.roomDetails(QueryAccess(), LocalDate.of(2030, 1, 24), Room("H302", emptySet())) }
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
