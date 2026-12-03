package com.stupidtree.hita.desktop.data

import com.google.gson.JsonParser
import com.stupidtree.hita.api.dto.DtoJson
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.SubjectDto
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hitax.data.model.timetable.IcsEventRecord
import com.stupidtree.hitax.data.model.timetable.IcsTimetableMeta
import com.stupidtree.hitax.data.model.timetable.TimetableIcsCodec
import java.util.UUID

/** 跨端课表导入/导出或 JSON 快照解析失败。 */
class TimetableTransferException(message: String, cause: Throwable? = null) : Exception(message, cause)

enum class TimetableMergeStrategy {
    /** 增量合并：保留已有课表，按 UID / 规范键对新增写入、字段变化更新、完全一致去重跳过。 */
    UPSERT,

    /** 仅替换同 ID 或同名关联的目标课表，保留桌面端其余课表。 */
    REPLACE_TIMETABLE,

    /** 整库覆盖为本次导入快照。 */
    REPLACE_ALL,
}

data class TimetableMergeResult(
    val bundle: TimetableBundle,
    val timetableId: String,
    val timetableName: String,
    val addedEvents: Int,
    val updatedEvents: Int,
    val skippedDuplicates: Int,
)

internal data class TimetableTransferEnvelope(
    val format: String = FORMAT_ID,
    val schemaVersion: Int = SCHEMA_VERSION,
    val exportedAt: Long = 0L,
    val bundle: TimetableBundle? = null,
) {
    companion object {
        const val FORMAT_ID = "oh-my-hita-timetable"
        const val SCHEMA_VERSION = 2
    }
}

/** Android ↔ Desktop 无损 JSON 快照与 ICS 导出编解码。 */
object TimetableTransferCodec {

    fun exportJson(
        bundle: TimetableBundle,
        exportedAtMillis: Long = System.currentTimeMillis(),
    ): String {
        if (bundle.snapshot.timetables.isEmpty()) {
            throw TimetableTransferException("当前没有可导出的课表")
        }
        val envelope = TimetableTransferEnvelope(
            format = TimetableTransferEnvelope.FORMAT_ID,
            schemaVersion = TimetableTransferEnvelope.SCHEMA_VERSION,
            exportedAt = exportedAtMillis,
            bundle = bundle,
        )
        return DtoJson.toJson(envelope)
    }

    fun importJson(json: String): TimetableBundle {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) {
            throw TimetableTransferException("课表 JSON 快照为空")
        }
        val root = try {
            JsonParser.parseString(trimmed)
        } catch (e: Exception) {
            throw TimetableTransferException("课表 JSON 格式损坏：${e.message}", e)
        }
        if (!root.isJsonObject) {
            throw TimetableTransferException("课表 JSON 根节点必须是对象")
        }
        val obj = root.asJsonObject
        val format = obj.get("format")?.takeIf { it.isJsonPrimitive }?.asString
        if (format != TimetableTransferEnvelope.FORMAT_ID) {
            throw TimetableTransferException("不支持的课表快照格式：$format")
        }
        val version = obj.get("schemaVersion")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
        if (version !in 1..TimetableTransferEnvelope.SCHEMA_VERSION) {
            throw TimetableTransferException("不支持的课表快照版本：$version")
        }
        val envelope = try {
            DtoJson.fromJson(trimmed, TimetableTransferEnvelope::class.java)
        } catch (e: Exception) {
            throw TimetableTransferException("课表 JSON 字段反序列化失败：${e.message}", e)
        }
        val bundle = envelope.bundle
            ?: throw TimetableTransferException("课表 JSON 缺少 bundle 数据")
        return validateAndNormalizeBundle(bundle)
    }

    fun exportIcs(
        bundle: TimetableBundle,
        timetableId: String? = null,
    ): String {
        val target = timetableId?.let { id ->
            bundle.snapshot.timetables.firstOrNull { it.id == id }
        } ?: bundle.snapshot.timetables.firstOrNull()
            ?: throw TimetableTransferException("当前没有可导出的课表")
        val events = bundle.events.filter { it.timetableId == target.id }
            .ifEmpty { if (bundle.snapshot.timetables.size == 1) bundle.events else emptyList() }
        if (events.isEmpty()) {
            throw TimetableTransferException("课表 ${target.name ?: target.id} 中没有事件可导出")
        }
        val subjectNames = bundle.subjects.associate { it.id to it.name }
        val records = events.map { ev ->
            IcsEventRecord(
                uid = ev.id,
                name = ev.name,
                place = ev.place,
                teacher = ev.teacher,
                type = ev.type,
                fromMillis = ev.from,
                toMillis = ev.to,
                fromNumber = ev.fromNumber,
                lastNumber = ev.lastNumber,
                subjectName = subjectNames[ev.subjectId],
            )
        }
        return TimetableIcsCodec.encode(
            meta = IcsTimetableMeta(
                timetableId = target.id,
                timetableName = target.name,
            ),
            events = records,
        )
    }

    private fun validateAndNormalizeBundle(bundle: TimetableBundle): TimetableBundle {
        val timetables = bundle.snapshot.timetables
        if (timetables.isEmpty()) {
            throw TimetableTransferException("课表快照中没有任何课表（timetables 为空）")
        }
        timetables.forEach { tt ->
            if (tt.id.isBlank()) throw TimetableTransferException("存在空 id 的课表记录")
            if (tt.periods.isEmpty()) throw TimetableTransferException("课表 ${tt.name ?: tt.id} 缺少作息时间段（periods）")
        }
        if (bundle.events.isEmpty()) {
            throw TimetableTransferException("课表快照中没有任何课程事件")
        }
        val validTimetableIds = timetables.map { it.id }.toSet()
        val existingSubjectIds = bundle.subjects.map { it.id }.toMutableSet()
        val extraSubjects = mutableListOf<SubjectDto>()
        val normalizedEvents = bundle.events.map { ev ->
            if (ev.name.isBlank()) {
                throw TimetableTransferException("存在空名称的课程事件：${ev.id}")
            }
            if (ev.from <= 0L || ev.to < ev.from) {
                throw TimetableTransferException("课程 ${ev.name} 时间范围非法（from=${ev.from}, to=${ev.to}）")
            }
            val ttId = ev.timetableId.takeIf { it in validTimetableIds } ?: timetables.first().id
            val cleanPlace = TimetableIcsCodec.sanitizeField(ev.place)
            val cleanTeacher = TimetableIcsCodec.sanitizeField(ev.teacher)
            val resolvedSubjectId = if (ev.subjectId.isNotBlank() && ev.subjectId in existingSubjectIds) {
                ev.subjectId
            } else {
                val sid = stableId("$ttId|subject|${ev.name}")
                if (existingSubjectIds.add(sid)) {
                    extraSubjects += SubjectDto(
                        id = sid,
                        name = ev.name,
                        timetableId = ttId,
                        type = "COM_A",
                        teacher = cleanTeacher,
                        createdAt = ev.createdAt,
                        color = ev.color,
                    )
                }
                sid
            }
            ev.copy(
                id = ev.id.ifBlank { TimetableIcsCodec.deterministicUid(ttId, toIcsRecord(ev)) },
                type = ev.type.ifBlank { "CLASS" },
                place = cleanPlace,
                teacher = cleanTeacher,
                timetableId = ttId,
                subjectId = resolvedSubjectId,
            )
        }
        val normalizedSubjects = bundle.subjects.map { sub ->
            sub.copy(
                timetableId = sub.timetableId.takeIf { it in validTimetableIds } ?: timetables.first().id,
                teacher = TimetableIcsCodec.sanitizeField(sub.teacher),
            )
        } + extraSubjects
        // 旧版 JSON 没有 eventDetails；Gson 也可能读入可空值，需在这里归一化。
        val rawDetails: Map<String, DesktopEventDetails?>? = bundle.eventDetails
        val normalizedIds = normalizedEvents.mapTo(hashSetOf()) { it.id }
        return TimetableBundle(
            snapshot = bundle.snapshot,
            subjects = normalizedSubjects.distinctBy { it.id },
            events = normalizedEvents,
            eventDetails = rawDetails.orEmpty().mapNotNull { (id, details) ->
                if (details == null || id !in normalizedIds) null
                else id to DesktopEventDetails(details.note.orEmpty().take(2000), details.manual)
            }.toMap(),
        )
    }

    private fun toIcsRecord(ev: EventDto) = IcsEventRecord(
        name = ev.name,
        place = ev.place,
        teacher = ev.teacher,
        type = ev.type,
        fromMillis = ev.from,
        toMillis = ev.to,
    )

    private fun stableId(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
}

/** 跨端课表冲突合并器（幂等、防重复、维护外键完整性）。 */
object TimetableMerger {

    private const val WEEK_MILLIS = 7L * 24 * 60 * 60 * 1000

    fun merge(
        existing: TimetableBundle,
        incoming: TimetableBundle,
        strategy: TimetableMergeStrategy = TimetableMergeStrategy.UPSERT,
    ): TimetableMergeResult {
        val inTimetable = incoming.snapshot.timetables.firstOrNull()
            ?: throw TimetableTransferException("导入数据中没有课表信息")
        if (incoming.events.isEmpty()) {
            throw TimetableTransferException("导入数据中没有课程事件")
        }

        if (strategy == TimetableMergeStrategy.REPLACE_ALL || existing.snapshot.timetables.isEmpty()) {
            val normalized = normalizeSingleTimetable(
                targetTimetable = inTimetable,
                incomingSubjects = incoming.subjects,
                incomingEvents = incoming.events,
                incomingDetails = incoming.eventDetails,
            )
            return TimetableMergeResult(
                bundle = normalized,
                timetableId = inTimetable.id,
                timetableName = inTimetable.name?.takeIf { it.isNotBlank() } ?: "课表",
                addedEvents = normalized.events.size,
                updatedEvents = 0,
                skippedDuplicates = 0,
            )
        }

        val matchedExisting = findMatchingTimetable(existing, incoming, inTimetable)
        val targetId = matchedExisting?.id ?: inTimetable.id
        val targetName = inTimetable.name?.takeIf { it.isNotBlank() }
            ?: matchedExisting?.name?.takeIf { it.isNotBlank() }
            ?: "课表"

        val otherTimetables = existing.snapshot.timetables.filterNot { it.id == targetId }
        val otherSubjects = existing.subjects.filterNot { it.timetableId == targetId }
        val otherEvents = existing.events.filterNot { it.timetableId == targetId }

        if (strategy == TimetableMergeStrategy.REPLACE_TIMETABLE || matchedExisting == null) {
            val single = normalizeSingleTimetable(
                targetTimetable = inTimetable.copy(id = targetId, name = targetName),
                incomingSubjects = incoming.subjects,
                incomingEvents = incoming.events,
                incomingDetails = incoming.eventDetails,
            )
            val combined = TimetableBundle(
                snapshot = TimetableSnapshotDto(
                    schemaVersion = maxOf(existing.snapshot.schemaVersion, incoming.snapshot.schemaVersion),
                    timetables = listOf(single.snapshot.timetables.single()) + otherTimetables,
                ),
                subjects = (single.subjects + otherSubjects).distinctBy { it.id },
                events = (single.events + otherEvents).sortedWith(compareBy<EventDto> { it.from }.thenBy { it.id }),
                eventDetails = existing.eventDetails.filterKeys(otherEvents.mapTo(hashSetOf()) { it.id }::contains) +
                    single.eventDetails,

            )
            return TimetableMergeResult(
                bundle = combined,
                timetableId = targetId,
                timetableName = targetName,
                addedEvents = single.events.size,
                updatedEvents = 0,
                skippedDuplicates = 0,
            )
        }

        // UPSERT 到已有 targetId 课表
        val targetEvents = existing.events.filter { it.timetableId == targetId }.toMutableList()
        val detailsById = existing.eventDetails.toMutableMap()
        val subjectsByName = linkedMapOf<String, SubjectDto>()
        existing.subjects.filter { it.timetableId == targetId }.forEach { sub ->
            subjectsByName.putIfAbsent(sub.name, sub)
        }
        val incomingSubjectNameById = incoming.subjects.associate { it.id to it.name }

        var added = 0
        var updated = 0
        var skipped = 0
        val matchedExistingIndices = HashSet<Int>()

        for (rawIn in incoming.events) {
            val cleanPlace = TimetableIcsCodec.sanitizeField(rawIn.place)
            val cleanTeacher = TimetableIcsCodec.sanitizeField(rawIn.teacher)
            val subjectName = incomingSubjectNameById[rawIn.subjectId]?.takeIf { it.isNotBlank() }
                ?: rawIn.name
            val subject = subjectsByName.getOrPut(subjectName) {
                incoming.subjects.firstOrNull { it.name == subjectName }
                    ?.copy(
                        id = stableId("$targetId|subject|$subjectName"),
                        timetableId = targetId,
                        teacher = cleanTeacher,
                    )
                    ?: SubjectDto(
                        id = stableId("$targetId|subject|$subjectName"),
                        name = subjectName,
                        timetableId = targetId,
                        type = "COM_A",
                        teacher = cleanTeacher,
                        createdAt = rawIn.createdAt,
                        color = rawIn.color,
                    )
            }
            val normalizedIn = rawIn.copy(
                place = cleanPlace,
                teacher = cleanTeacher,
                timetableId = targetId,
                subjectId = subject.id,
                type = rawIn.type.ifBlank { "CLASS" },
            )

            val matchIndex = findMatchingEventIndex(targetEvents, normalizedIn, matchedExistingIndices)
            if (matchIndex < 0) {
                val safeId = ensureUniqueEventId(normalizedIn.id, targetEvents, otherEvents)
                targetEvents += normalizedIn.copy(id = safeId)
                incoming.eventDetails[rawIn.id]?.let { detailsById[safeId] = it }
                matchedExistingIndices += targetEvents.lastIndex
                added++
            } else {
                matchedExistingIndices += matchIndex
                val current = targetEvents[matchIndex]
                // 相同外部 UID/时间匹配不能更新用户在桌面手工创建的事项。
                val keepLocal = detailsById[current.id]?.manual == true
                if (!keepLocal) incoming.eventDetails[rawIn.id]?.let { detailsById[current.id] = it }
                if (keepLocal || sameEventContent(current, normalizedIn)) {
                    skipped++
                } else {
                    targetEvents[matchIndex] = current.copy(
                        type = normalizedIn.type,
                        name = normalizedIn.name,
                        place = normalizedIn.place ?: current.place,
                        teacher = normalizedIn.teacher ?: current.teacher,
                        subjectId = subject.id,
                        from = normalizedIn.from,
                        to = normalizedIn.to,
                        fromNumber = normalizedIn.fromNumber.takeIf { it > 0 } ?: current.fromNumber,
                        lastNumber = normalizedIn.lastNumber.takeIf { it > 0 } ?: current.lastNumber,
                        color = if (normalizedIn.color != 0) normalizedIn.color else current.color,
                    )
                    updated++
                }
            }
        }

        val updatedStart = minOf(
            matchedExisting.startTime.takeIf { it > 0L } ?: Long.MAX_VALUE,
            targetEvents.minOf { it.from },
        )
        val updatedEnd = maxOf(
            matchedExisting.endTime,
            targetEvents.maxOf { it.to },
        )
        val mergedTimetable = matchedExisting.copy(
            name = targetName,
            startTime = updatedStart,
            endTime = updatedEnd,
            periods = inTimetable.periods.ifEmpty { matchedExisting.periods },
        )
        val combined = TimetableBundle(
            snapshot = TimetableSnapshotDto(
                schemaVersion = maxOf(existing.snapshot.schemaVersion, incoming.snapshot.schemaVersion),
                timetables = listOf(mergedTimetable) + otherTimetables,
            ),
            subjects = (subjectsByName.values + otherSubjects).distinctBy { it.id },
            events = (targetEvents + otherEvents).sortedWith(compareBy<EventDto> { it.from }.thenBy { it.id }),
            eventDetails = detailsById,

        )
        return TimetableMergeResult(
            bundle = combined,
            timetableId = targetId,
            timetableName = targetName,
            addedEvents = added,
            updatedEvents = updated,
            skippedDuplicates = skipped,
        )
    }

    private fun normalizeSingleTimetable(
        targetTimetable: TimetableDto,
        incomingSubjects: List<SubjectDto>,
        incomingEvents: List<EventDto>,
        incomingDetails: Map<String, DesktopEventDetails>,
    ): TimetableBundle {
        val targetId = targetTimetable.id
        val subjectsByName = linkedMapOf<String, SubjectDto>()
        val inSubjectNameById = incomingSubjects.associate { it.id to it.name }
        val seenKeys = HashSet<String>()
        val dedupedEvents = mutableListOf<EventDto>()

        for (ev in incomingEvents.sortedWith(compareBy<EventDto> { it.from }.thenBy { it.id })) {
            val cleanPlace = TimetableIcsCodec.sanitizeField(ev.place)
            val cleanTeacher = TimetableIcsCodec.sanitizeField(ev.teacher)
            val key = TimetableIcsCodec.canonicalEventKey(ev.from, ev.to, ev.name, cleanPlace, cleanTeacher)
            if (!seenKeys.add(key)) continue
            val subName = inSubjectNameById[ev.subjectId]?.takeIf { it.isNotBlank() } ?: ev.name
            val subject = subjectsByName.getOrPut(subName) {
                incomingSubjects.firstOrNull { it.name == subName }
                    ?.copy(id = stableId("$targetId|subject|$subName"), timetableId = targetId, teacher = cleanTeacher)
                    ?: SubjectDto(
                        id = stableId("$targetId|subject|$subName"),
                        name = subName,
                        timetableId = targetId,
                        type = "COM_A",
                        teacher = cleanTeacher,
                        createdAt = ev.createdAt,
                        color = ev.color,
                    )
            }
            dedupedEvents += ev.copy(
                place = cleanPlace,
                teacher = cleanTeacher,
                timetableId = targetId,
                subjectId = subject.id,
                type = ev.type.ifBlank { "CLASS" },
            )
        }
        val fixedTimetable = targetTimetable.copy(
            startTime = targetTimetable.startTime.takeIf { it > 0L } ?: dedupedEvents.minOf { it.from },
            endTime = maxOf(targetTimetable.endTime, dedupedEvents.maxOf { it.to }),
        )
        return TimetableBundle(
            snapshot = TimetableSnapshotDto(schemaVersion = 1, timetables = listOf(fixedTimetable)),
            subjects = subjectsByName.values.toList(),
            events = dedupedEvents,
            eventDetails = incomingDetails.filterKeys(dedupedEvents.mapTo(hashSetOf()) { it.id }::contains),
        )
    }

    private fun findMatchingTimetable(
        existing: TimetableBundle,
        incoming: TimetableBundle,
        inTt: TimetableDto,
    ): TimetableDto? {
        existing.snapshot.timetables.firstOrNull { it.id == inTt.id }?.let { return it }

        val inKeys = incoming.events.mapTo(HashSet()) {
            TimetableIcsCodec.canonicalEventKey(it.from, it.to, it.name, it.place, it.teacher)
        }
        val inName = inTt.name?.trim()?.takeIf { it.isNotEmpty() }
        for (exTt in existing.snapshot.timetables) {
            val exName = exTt.name?.trim()?.takeIf { it.isNotEmpty() }
            if (inName != null && exName == inName) {
                val closeStart = kotlin.math.abs(exTt.startTime - inTt.startTime) <= WEEK_MILLIS
                val exEvents = existing.events.filter { it.timetableId == exTt.id }
                val overlaps = exEvents.any {
                    TimetableIcsCodec.canonicalEventKey(it.from, it.to, it.name, it.place, it.teacher) in inKeys
                }
                if (closeStart || overlaps) return exTt
            }
        }
        return null
    }

    private fun findMatchingEventIndex(
        targetEvents: List<EventDto>,
        incoming: EventDto,
        alreadyMatched: Set<Int>,
    ): Int {
        // 1. 精确 id（例如确定性 UID 或 JSON 原样 ID）
        targetEvents.indexOfFirst { it.id == incoming.id }.takeIf { it >= 0 }?.let { return it }

        // 2. 规范内容键（兼容旧版随机 UID 重导）
        val inKey = TimetableIcsCodec.canonicalEventKey(
            incoming.from, incoming.to, incoming.name, incoming.place, incoming.teacher,
        )
        targetEvents.indices.firstOrNull { idx ->
            idx !in alreadyMatched && TimetableIcsCodec.canonicalEventKey(
                targetEvents[idx].from,
                targetEvents[idx].to,
                targetEvents[idx].name,
                targetEvents[idx].place,
                targetEvents[idx].teacher,
            ) == inKey
        }?.let { return it }

        // 3. 同起止时间+同名课程但教室/教师信息变更
        val normalizedName = incoming.name.trim().lowercase()
        return targetEvents.indices.firstOrNull { idx ->
            if (idx in alreadyMatched) return@firstOrNull false
            val ex = targetEvents[idx]
            ex.from == incoming.from &&
                ex.to == incoming.to &&
                ex.name.trim().lowercase() == normalizedName
        } ?: -1
    }

    private fun sameEventContent(a: EventDto, b: EventDto): Boolean =
        a.type == b.type &&
            a.name.trim() == b.name.trim() &&
            TimetableIcsCodec.sanitizeField(a.place) == TimetableIcsCodec.sanitizeField(b.place) &&
            TimetableIcsCodec.sanitizeField(a.teacher) == TimetableIcsCodec.sanitizeField(b.teacher) &&
            a.from == b.from &&
            a.to == b.to &&
            (b.fromNumber <= 0 || a.fromNumber == b.fromNumber) &&
            (b.lastNumber <= 0 || a.lastNumber == b.lastNumber)

    private fun ensureUniqueEventId(
        preferredId: String,
        targetEvents: List<EventDto>,
        otherEvents: List<EventDto>,
    ): String {
        val used = (targetEvents.map { it.id } + otherEvents.map { it.id }).toHashSet()
        if (preferredId.isNotBlank() && preferredId !in used) return preferredId
        return UUID.randomUUID().toString()
    }

    private fun stableId(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
}
