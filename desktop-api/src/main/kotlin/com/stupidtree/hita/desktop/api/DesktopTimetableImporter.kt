package com.stupidtree.hita.desktop.api

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto

/** 桌面课表导入合并策略。 */
enum class DesktopTimetableImportMode {
    /** 增量去重合并：保留其他课表与用户手工日程，对变化课程原地更新。 */
    UPSERT,

    /** 仅替换匹配到的目标课表，保留桌面端其他课表。 */
    REPLACE_TIMETABLE,

    /** 使用本次快照替换全部桌面课表数据。 */
    REPLACE_ALL,
}

/**
 * 插件向宿主写入课表数据的标准化请求。
 *
 * 全部复用 `:core-api` DTO，不暴露宿主 SQLite 存储实现细节。
 */
data class DesktopTimetableImportRequest(
    val snapshot: TimetableSnapshotDto,
    val subjects: List<SubjectDto> = emptyList(),
    val events: List<EventDto> = emptyList(),
    val mode: DesktopTimetableImportMode = DesktopTimetableImportMode.UPSERT,
    val activateImported: Boolean = true,
)

/** 宿主执行课表写入后的统计结果。 */
data class DesktopTimetableImportResult(
    val timetableId: String,
    val timetableName: String,
    val addedEvents: Int,
    val updatedEvents: Int,
    val skippedDuplicates: Int,
)

/**
 * 宿主全局提供的课表写入服务（通过 [KEY] 获取）。
 *
 * 供教务（EAS）等桌面插件将解析出的学期与课程安全落库到宿主 SQLite 并触发 UI 刷新。
 */
interface DesktopTimetableImporter {
    fun importTimetable(request: DesktopTimetableImportRequest): DesktopTimetableImportResult

    companion object {
        val KEY: ServiceKey<DesktopTimetableImporter> =
            ServiceKey("hita.desktop.timetable.importer")
    }
}
