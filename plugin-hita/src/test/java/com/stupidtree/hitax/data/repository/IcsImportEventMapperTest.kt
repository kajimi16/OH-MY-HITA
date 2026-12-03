package com.stupidtree.hitax.data.repository

import com.stupidtree.hitax.data.model.timetable.EventItem
import com.stupidtree.hitax.data.model.timetable.IcsEventRecord
import com.stupidtree.hitax.data.model.timetable.IcsTimetableMeta
import com.stupidtree.hitax.data.model.timetable.TimetableIcsCodec
import net.fortuna.ical4j.data.CalendarBuilder
import net.fortuna.ical4j.model.DateTime
import net.fortuna.ical4j.model.component.VEvent
import net.fortuna.ical4j.model.property.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.StringReader
import java.sql.Timestamp

class IcsImportEventMapperTest {
    @Test
    fun map_preservesExactTimesAndClearsPeriodMetadata() {
        val start = DateTime("20260407T131000")
        val end = DateTime("20260407T144000")
        val event = VEvent(start, end, "线性代数")
        event.properties.add(Location("正心12 李老师"))

        val mapped = IcsImportEventMapper.map(event, "tt-1")

        assertNotNull(mapped)
        mapped ?: return
        assertEquals("tt-1", mapped.timetableId)
        assertEquals("线性代数", mapped.name)
        assertEquals("正心12", mapped.place)
        assertEquals("李老师", mapped.teacher)
        assertEquals(Timestamp(start.time), mapped.from)
        assertEquals(Timestamp(end.time), mapped.to)
        assertEquals(EventItem.TYPE.OTHER, mapped.type)
        assertEquals(0, mapped.fromNumber)
        assertEquals(0, mapped.lastNumber)
    }

    @Test
    fun map_preservesExtendedCodecMetadataWithoutDummyNullPlace() {
        val icsText = TimetableIcsCodec.encode(
            meta = IcsTimetableMeta(timetableId = "tt-v2", timetableName = "2026秋"),
            events = listOf(
                IcsEventRecord(
                    name = "计算机网络",
                    place = "荔园2栋",
                    teacher = "王老师",
                    type = "CLASS",
                    fromMillis = DateTime("20260407T003000Z").time,
                    toMillis = DateTime("20260407T021500Z").time,
                    fromNumber = 1,
                    lastNumber = 2,
                ),
            ),
        )
        val calendar = CalendarBuilder().build(StringReader(icsText))
        val vevent = calendar.components.filterIsInstance<VEvent>().single()

        val mapped = IcsImportEventMapper.map(vevent, "tt-target")

        assertNotNull(mapped)
        mapped ?: return
        assertEquals("计算机网络", mapped.name)
        assertEquals("荔园2栋", mapped.place)
        assertEquals("王老师", mapped.teacher)
        assertEquals(EventItem.TYPE.CLASS, mapped.type)
        assertEquals(1, mapped.fromNumber)
        assertEquals(2, mapped.lastNumber)
    }
}
