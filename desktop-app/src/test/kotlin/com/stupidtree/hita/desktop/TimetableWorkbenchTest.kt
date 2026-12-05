package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.data.DesktopEventDraft
import com.stupidtree.hita.desktop.data.DesktopTimetableActions
import com.stupidtree.hita.desktop.data.IcsImporter
import com.stupidtree.hita.desktop.data.TimetableTransferCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId

class TimetableWorkbenchTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun validLocalDateRoundTripsAndInvalidOrDstAmbiguousDatesAreRejected() {
        val shanghai = ZoneId.of("Asia/Shanghai")
        val date = "2026-12-03 09:45"
        assertEquals(date, formatEventTime(parseEventTime(date, shanghai), shanghai))
        assertThrows(IllegalArgumentException::class.java) { parseEventTime("2026-02-30 09:45", shanghai) }
        val ny = ZoneId.of("America/New_York")
        assertThrows(IllegalArgumentException::class.java) { parseEventTime("2026-03-08 02:30", ny) }
        assertThrows(IllegalArgumentException::class.java) { parseEventTime("2026-11-01 01:30", ny) }
    }

    @Test
    fun bothExportFormatsUseSelectedTableAndDoNotClobberAnExistingFile() {
        var bundle = DesktopTimetableActions.create(emptyTimetableBundle(), "甲", id = "a")
        bundle = DesktopTimetableActions.create(bundle, "乙", id = "b")
        val from = parseEventTime("2026-12-03 09:45", ZoneId.of("Asia/Shanghai"))
        bundle = DesktopTimetableActions.saveEvent(bundle, "a", DesktopEventDraft("甲日程", from = from, to = from + 1000))
        bundle = DesktopTimetableActions.saveEvent(bundle, "b",
            DesktopEventDraft("乙日程", place = "教室 A, 合成", note = "示例备注", from = from, to = from + 1000))
        val json = File(temp.root, "selected.json")
        val ics = File(temp.root, "selected.ics")
        exportTimetableFile(bundle, json, "b", overwrite = false)
        exportTimetableFile(bundle, ics, "b", overwrite = false)
        val parsed = TimetableTransferCodec.importJson(json.readText())
        assertEquals(listOf("b"), parsed.snapshot.timetables.map { it.id })
        assertEquals("乙日程", parsed.events.single().name)
        assertEquals("示例备注", parsed.eventDetails.values.single().note)
        assertTrue(ics.readText().contains("乙日程"))
        assertFalse(ics.readText().contains("甲日程"))
        val fromIcs = IcsImporter().importWithDetectedMeta(ics.toPath(), "fallback").bundle
        assertEquals("b", fromIcs.snapshot.timetables.single().id)
        val exportedEvent = fromIcs.events.single()
        assertEquals("乙日程", exportedEvent.name)
        assertEquals("教室 A, 合成", exportedEvent.place)
        assertEquals(from, exportedEvent.from)
        assertEquals(from + 1000, exportedEvent.to)
        assertThrows(IllegalArgumentException::class.java) { exportTimetableFile(bundle, json, "a", overwrite = false) }
        assertEquals("乙日程", TimetableTransferCodec.importJson(json.readText()).events.single().name)
    }
}
