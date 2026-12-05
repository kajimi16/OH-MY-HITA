package com.stupidtree.hita.desktop.data

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

data class DesktopEventDetails(val note: String = "", val manual: Boolean = false)

data class DesktopEventDraft(
    val name: String,
    val place: String = "",
    val teacher: String = "",
    val note: String = "",
    val from: Long,
    val to: Long,
    val isClass: Boolean = false,
)

/** 纯快照变更；由 TimetableStore.update 在同一个存储锁内读取、校验并持久化。 */
object DesktopTimetableActions {
    fun select(bundle: TimetableBundle, preferred: String?): TimetableDto? =
        bundle.snapshot.timetables.firstOrNull { it.id == preferred }
            ?: bundle.snapshot.timetables.firstOrNull()

    fun filterTo(bundle: TimetableBundle, timetableId: String): TimetableBundle {
        val timetable = requireTimetable(bundle, timetableId)
        val events = bundle.events.filter { it.timetableId == timetableId }
        val ids = events.mapTo(hashSetOf()) { it.id }
        return TimetableBundle(
            snapshot = bundle.snapshot.copy(timetables = listOf(timetable)),
            subjects = bundle.subjects.filter { it.timetableId == timetableId },
            events = events,
            eventDetails = bundle.eventDetails.filterKeys { it in ids },
        )
    }

    fun create(
        bundle: TimetableBundle,
        name: String,
        id: String = "local-${UUID.randomUUID()}",
        now: Long = System.currentTimeMillis(),
    ): TimetableBundle {
        val title = name.trim()
        require(title.isNotEmpty() && title.length <= 80) { "课表名须为 1–80 字" }
        require(bundle.snapshot.timetables.none { it.id == id }) { "课表 ID 已存在" }
        val timetable = TimetableDto(id = id, name = title, createdAt = now, periods = TimetableDefaults.periods())
        return bundle.copy(snapshot = bundle.snapshot.copy(timetables = bundle.snapshot.timetables + timetable))
    }

    fun saveEvent(
        bundle: TimetableBundle,
        timetableId: String,
        draft: DesktopEventDraft,
        editingEventId: String? = null,
        now: Long = System.currentTimeMillis(),
        newId: String = "local-event-${UUID.randomUUID()}",
    ): TimetableBundle {
        val timetable = requireTimetable(bundle, timetableId)
        val title = draft.name.trim()
        require(title.isNotEmpty() && title.length <= 120) { "名称须为 1–120 字" }
        require(draft.place.trim().length <= 120 && draft.teacher.trim().length <= 120) { "地点及教师最多 120 字" }
        require(draft.note.trim().length <= 2000) { "备注最多 2000 字" }
        require(draft.from > 0L && draft.to > draft.from) { "结束时间必须晚于开始时间" }
        val previous = editingEventId?.let { requireEvent(bundle, timetableId, it) }
        val manual = previous == null || bundle.eventDetails[previous.id]?.manual == true
        val id = previous?.id ?: newId.also {
            require(bundle.events.none { event -> event.id == it }) { "日程 ID 已存在" }
        }
        val (fromNumber, lastNumber) = if (previous == null || draft.from != previous.from || draft.to != previous.to) {
            val zone = ZoneId.systemDefault()
            val start = Instant.ofEpochMilli(draft.from).atZone(zone)
            // 排除结束端点，避免相接时把下一节误记为课程的一部分。
            val end = Instant.ofEpochMilli(draft.to - 1).atZone(zone)
            val from = start.hour * 60 + start.minute
            val to = if (end.toLocalDate() == start.toLocalDate()) end.hour * 60 + end.minute + 1 else 1440
            val hits = timetable.periods.mapIndexedNotNull { index, period ->
                index.takeIf { period.fromHour * 60 + period.fromMinute < to && period.toHour * 60 + period.toMinute > from }
            }
            if (hits.isEmpty()) 0 to 0 else (hits.first() + 1) to (hits.last() - hits.first() + 1)
        } else {
            previous.fromNumber to previous.lastNumber
        }
        val eventType = if (!manual) previous.type else if (draft.isClass) "CLASS" else "OTHER"
        val event = (previous ?: EventDto(id = id, type = eventType, name = title, timetableId = timetableId, createdAt = now))
            .copy(
                type = eventType,
                name = title,
                place = draft.place.trim().ifEmpty { null },
                teacher = draft.teacher.trim().ifEmpty { null },
                from = draft.from,
                to = draft.to,
                fromNumber = fromNumber,
                lastNumber = lastNumber,
            )
        val newTimetable = timetable.copy(
            startTime = minOf(timetable.startTime.takeIf { it > 0L } ?: draft.from, draft.from),
            endTime = maxOf(timetable.endTime, draft.to),
        )
        return bundle.copy(
            snapshot = bundle.snapshot.copy(timetables = bundle.snapshot.timetables.map {
                if (it.id == timetableId) newTimetable else it
            }),
            events = bundle.events.filterNot { it.id == id } + event,
            eventDetails = bundle.eventDetails + (id to DesktopEventDetails(draft.note.trim(), manual = manual)),
        )
    }

    fun deleteEvent(bundle: TimetableBundle, timetableId: String, eventId: String): TimetableBundle {
        requireManualEvent(bundle, timetableId, eventId)
        return bundle.copy(
            events = bundle.events.filterNot { it.id == eventId },
            eventDetails = bundle.eventDetails - eventId,
        )
    }

    fun deleteTimetable(bundle: TimetableBundle, timetableId: String): TimetableBundle {
        requireTimetable(bundle, timetableId)
        val deletedIds = bundle.events.filter { it.timetableId == timetableId }.mapTo(hashSetOf()) { it.id }
        return bundle.copy(
            snapshot = bundle.snapshot.copy(timetables = bundle.snapshot.timetables.filterNot { it.id == timetableId }),
            subjects = bundle.subjects.filterNot { it.timetableId == timetableId },
            events = bundle.events.filterNot { it.timetableId == timetableId },
            eventDetails = bundle.eventDetails.filterKeys { it !in deletedIds },
        )
    }

    private fun requireTimetable(bundle: TimetableBundle, id: String): TimetableDto =
        requireNotNull(bundle.snapshot.timetables.firstOrNull { it.id == id }) { "课表已不存在" }

    private fun requireEvent(bundle: TimetableBundle, timetableId: String, id: String): EventDto =
        requireNotNull(bundle.events.firstOrNull { it.id == id && it.timetableId == timetableId }) { "日程已不存在" }

    private fun requireManualEvent(bundle: TimetableBundle, timetableId: String, id: String): EventDto {
        val event = requireEvent(bundle, timetableId, id)
        require(bundle.eventDetails[id]?.manual == true) { "不可删除单条导入课程" }
        return event
    }
}
