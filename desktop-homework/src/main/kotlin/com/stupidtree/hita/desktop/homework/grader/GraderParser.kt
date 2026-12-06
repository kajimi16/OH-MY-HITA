package com.stupidtree.hita.desktop.homework.grader

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

data class GraderAccount(
    val id: String,
    val name: String,
    val username: String,
)

data class GraderCourse(
    val id: String,
    val title: String,
)

data class GraderAssignment(
    val id: String,
    val courseId: String,
    val courseTitle: String,
    val title: String,
    val description: String?,
    val dueAtMillis: Long?,
    val published: Boolean,
    val attachments: List<HomeworkAttachment> = emptyList(),
)

data class GraderSubmissionRecord(
    val id: String?,
    val assignmentId: String,
    val submittedAtMillis: Long?,
    val status: String?,
)

/**
 * Grader 纯 JVM JSON 解析器（零 Android / 网络 / 时钟依赖）。
 */
object GraderParser {
    fun account(json: String): GraderAccount = parse {
        val value = JsonParser.parseString(json).asJsonObject
        val username = value.requiredString("username")
        val realName = value.optionalString("real_name")?.takeIf { it.isNotBlank() }
        GraderAccount(
            id = value.requiredNumericId("id"),
            name = realName ?: username,
            username = username,
        )
    }

    fun courses(json: String): List<GraderCourse> = parse {
        val values = JsonParser.parseString(json).asJsonArray.map { element ->
            val value = element.asJsonObject
            GraderCourse(
                id = value.requiredNumericId("id"),
                title = value.requiredString("title"),
            )
        }
        if (values.map { it.id }.distinct().size != values.size) {
            throw invalid("Grader 课程列表包含重复 ID")
        }
        values
    }

    fun assignments(json: String, course: GraderCourse): List<GraderAssignment> = parse {
        JsonParser.parseString(json).asJsonArray.map { element ->
            val value = element.asJsonObject
            if (value.requiredNumericId("course") != course.id) {
                throw invalid("Grader 作业所属课程与请求课程不一致")
            }
            val published = value.get("published")
            if (published == null || !published.isJsonPrimitive || !published.asJsonPrimitive.isBoolean) {
                throw invalid("Grader 作业缺少布尔型 published 字段")
            }
            val due = value.optionalString("due_time")?.let(::parseIsoTimestamp)
            val description = value.optionalString("description")
                ?: value.optionalString("content")
            val attachments = parseAttachments(
                value.get("attachments") ?: value.get("files") ?: value.get("resources"),
                fallbackPrefix = "grader-${value.requiredNumericId("id")}",
            )
            GraderAssignment(
                id = value.requiredNumericId("id"),
                courseId = course.id,
                courseTitle = course.title,
                title = value.requiredString("title"),
                description = description?.takeIf { it.isNotBlank() },
                dueAtMillis = due,
                published = published.asBoolean,
                attachments = attachments,
            )
        }
    }

    fun submissions(json: String): List<GraderSubmissionRecord> = parse {
        JsonParser.parseString(json).asJsonArray.map { element ->
            val obj = element.asJsonObject
            val assignmentId = obj.requiredNumericId("assignment")
            val id = obj.optionalIdString("id")
            val submittedAt = (obj.optionalString("created_at") ?: obj.optionalString("submitted_at"))
                ?.let(::parseIsoTimestamp)
            val status = obj.optionalStatus("status")
            GraderSubmissionRecord(
                id = id,
                assignmentId = assignmentId,
                submittedAtMillis = submittedAt,
                status = status,
            )
        }
    }

    fun submittedAssignmentIds(json: String): Set<String> =
        submissions(json).mapTo(linkedSetOf()) { it.assignmentId }

    fun unique(assignments: List<GraderAssignment>): List<GraderAssignment> {
        val result = linkedMapOf<String, GraderAssignment>()
        assignments.forEach { assignment ->
            val previous = result.put(assignment.id, assignment)
            if (previous != null && previous != assignment) {
                throw invalid("Grader 返回了冲突的重复作业 ID：${assignment.id}")
            }
        }
        return result.values.toList()
    }

    fun submissionReceipt(
        json: String,
        assignmentId: String,
        fileName: String,
        fileSizeBytes: Long,
        fallbackNowMillis: Long = System.currentTimeMillis(),
    ): SubmissionReceipt = parse {
        val root = JsonParser.parseString(json).asJsonObject
        val submissionId = root.optionalIdString("id")
            ?: root.optionalIdString("submission_id")
            ?: throw invalid("Grader 提交回执缺少提交编号")
        val submittedAt = (
            root.optionalString("created_at")
                ?: root.optionalString("submitted_at")
                ?: root.optionalString("timestamp")
            )?.let(::parseIsoTimestamp) ?: fallbackNowMillis
        val status = root.optionalStatus("status") ?: "submitted"
        val message = root.optionalString("message") ?: root.optionalString("detail")
        SubmissionReceipt(
            platform = HomeworkPlatform.GRADER,
            assignmentId = assignmentId,
            submissionId = submissionId,
            submittedAtMillis = submittedAt,
            status = status,
            fileName = fileName,
            fileSizeBytes = fileSizeBytes,
            message = message?.takeIf { it.isNotBlank() },
        )
    }

    fun extractErrorDetail(json: String): String? = runCatching {
        if (json.isBlank()) return null
        val element = JsonParser.parseString(json)
        if (!element.isJsonObject) return null
        val obj = element.asJsonObject
        obj.optionalString("detail")
            ?: obj.optionalString("message")
            ?: obj.optionalString("error")
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun parseAttachments(element: JsonElement?, fallbackPrefix: String): List<HomeworkAttachment> {
        if (element == null || element.isJsonNull) return emptyList()
        if (!element.isJsonArray) throw invalid("Grader 附件列表格式错误")
        return parseAttachmentArray(element.asJsonArray, fallbackPrefix)
    }

    private fun parseAttachmentArray(array: JsonArray, fallbackPrefix: String): List<HomeworkAttachment> =
        array.mapIndexedNotNull { index, item ->
            if (!item.isJsonObject) throw invalid("Grader 附件项必须是 JSON 对象")
            val obj = item.asJsonObject
            val url = obj.optionalString("download_url")
                ?: obj.optionalString("url")
                ?: obj.optionalString("file")
                ?: return@mapIndexedNotNull null
            val name = obj.optionalString("name")
                ?: obj.optionalString("filename")
                ?: obj.optionalString("title")
                ?: url.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
                ?: return@mapIndexedNotNull null
            val id = obj.optionalIdString("id") ?: "$fallbackPrefix-att-${index + 1}"
            val size = obj.optionalNonNegativeLong("size") ?: obj.optionalNonNegativeLong("size_bytes")
            val contentType = obj.optionalString("content_type")
            HomeworkAttachment(
                id = id,
                name = name,
                downloadUrl = url,
                sizeBytes = size,
                contentType = contentType,
            )
        }

    private fun parseIsoTimestamp(raw: String): Long? = try {
        OffsetDateTime.parse(raw).toInstant().toEpochMilli()
    } catch (_: java.time.DateTimeException) {
        try {
            LocalDateTime.parse(raw).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
        } catch (_: java.time.DateTimeException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    } catch (_: ArithmeticException) {
        null
    }

    private fun JsonObject.requiredNumericId(key: String): String {
        val value = get(key) ?: throw invalid("Grader 响应缺少字段 $key")
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) {
            throw invalid("Grader 字段 $key 必须为正整数")
        }
        val text = value.asString
        if (!GraderSessionPolicy.isPositiveNumericId(text)) {
            throw invalid("Grader 字段 $key 非法正整数：$text")
        }
        return text
    }

    private fun JsonObject.optionalIdString(key: String): String? {
        val value = get(key) ?: return null
        if (value.isJsonNull) return null
        if (!value.isJsonPrimitive) throw invalid("Grader 字段 $key 格式非法")
        val prim = value.asJsonPrimitive
        return when {
            prim.isNumber -> prim.asString.takeIf { GraderSessionPolicy.isPositiveNumericId(it) }
                ?: throw invalid("Grader 字段 $key 非法数字 ID")
            prim.isString -> prim.asString.trim().takeIf { it.isNotEmpty() }
            else -> throw invalid("Grader 字段 $key 类型非法")
        }
    }

    private fun JsonObject.requiredString(key: String): String =
        optionalString(key)?.takeIf { it.isNotBlank() }
            ?: throw invalid("Grader 响应缺少非空字符串字段 $key")

    private fun JsonObject.optionalStatus(key: String): String? {
        val value: JsonElement = get(key) ?: return null
        if (value.isJsonNull) return null
        if (!value.isJsonPrimitive) throw invalid("Grader 字段 $key 格式非法")
        val prim = value.asJsonPrimitive
        return when {
            prim.isString -> prim.asString.trim().takeIf { it.isNotEmpty() }
            prim.isNumber -> when (prim.asString) {
                "0" -> "未批改"
                "1" -> "已批改"
                else -> prim.asString
            }
            prim.isBoolean -> prim.asString
            else -> throw invalid("Grader 字段 $key 类型非法")
        }
    }

    private fun JsonObject.optionalString(key: String): String? {
        val value: JsonElement = get(key) ?: return null
        if (value.isJsonNull) return null
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) {
            throw invalid("Grader 字段 $key 必须是字符串")
        }
        return value.asString
    }

    private fun JsonObject.optionalNonNegativeLong(key: String): Long? {
        val value = get(key) ?: return null
        if (value.isJsonNull) return null
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) {
            throw invalid("Grader 字段 $key 必须是数字")
        }
        val num = value.asLong
        return if (num >= 0L) num else null
    }

    private fun invalid(detail: String) =
        HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, detail)

    private inline fun <T> parse(block: () -> T): T = try {
        block()
    } catch (e: HomeworkException) {
        throw e
    } catch (e: RuntimeException) {
        throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "Grader 响应解析失败", cause = e)
    }
}
