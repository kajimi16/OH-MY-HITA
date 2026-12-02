package com.stupidtree.hitax.data.repository

import com.stupidtree.hitax.data.model.timetable.EventItem
import com.stupidtree.hitax.data.model.timetable.TimetableIcsCodec
import net.fortuna.ical4j.model.component.VEvent
import java.sql.Timestamp
import java.util.UUID

object IcsImportEventMapper {
    fun map(
        event: VEvent,
        timetableId: String,
        subjectId: String = "",
        type: EventItem.TYPE = EventItem.TYPE.OTHER
    ): EventItem? {
        val startDate = event.startDate?.date ?: return null
        val endDate = event.endDate?.date ?: return null

        val explicitTeacher = event.getProperty("X-HITA-TEACHER")?.value
        val (place, teacher) = TimetableIcsCodec.parseLegacyLocation(
            rawLocation = event.location?.value,
            explicitTeacher = explicitTeacher,
        )
        val resolvedType = event.getProperty("X-HITA-TYPE")?.value?.trim()?.uppercase()
            ?.let { rawType -> runCatching { EventItem.TYPE.valueOf(rawType) }.getOrNull() }
            ?: type
        val fromNumber = event.getProperty("X-HITA-FROM-NUMBER")?.value?.trim()?.toIntOrNull()
            ?.takeIf { it > 0 } ?: 0
        val lastNumber = event.getProperty("X-HITA-LAST-NUMBER")?.value?.trim()?.toIntOrNull()
            ?.takeIf { it > 0 } ?: 0

        val item = EventItem()
        item.id = UUID.randomUUID().toString()
        item.timetableId = timetableId
        item.name = event.summary?.value?.trim().orEmpty().ifBlank { "未知课程" }
        item.place = place.orEmpty()
        item.teacher = teacher.orEmpty()
        item.from = Timestamp(startDate.time)
        item.to = Timestamp(endDate.time)
        item.subjectId = subjectId
        item.fromNumber = fromNumber
        item.lastNumber = lastNumber
        item.type = resolvedType
        item.color = -1
        return item
    }
}
