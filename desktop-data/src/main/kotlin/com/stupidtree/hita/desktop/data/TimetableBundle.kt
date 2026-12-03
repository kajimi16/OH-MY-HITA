package com.stupidtree.hita.desktop.data

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto

/**
 * 桌面侧的一次课表快照。
 *
 * [TimetableSnapshotDto] 只携带 timetables（含 periods），没有 subjects/events 字段；
 * 这里把三类 DTO 放在一起，作为 SQLite 事务和 ICS 导入的输入/输出。字段本身全部复用
 * core-api DTO，不引入第二套业务模型。
 */
data class TimetableBundle(
    val snapshot: TimetableSnapshotDto,
    val subjects: List<SubjectDto> = emptyList(),
    val events: List<EventDto> = emptyList(),
    val eventDetails: Map<String, DesktopEventDetails> = emptyMap(),
)
