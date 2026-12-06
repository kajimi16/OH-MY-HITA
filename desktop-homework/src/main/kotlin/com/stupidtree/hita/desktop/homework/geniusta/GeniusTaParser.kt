package com.stupidtree.hita.desktop.homework.geniusta

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import java.io.IOException
import java.io.StringReader
import java.time.OffsetDateTime

data class GeniusTaAccount(
    val id: String,
    val name: String,
)

data class GeniusTaLogin(
    val accountId: String,
    val accountName: String,
    val sessionId: String,
    val expiresAt: Long,
)

data class GeniusTaCourse(
    val id: String,
    val title: String,
    val sectionId: String?,
)

data class GeniusTaAssignment(
    val id: String,
    val courseId: String,
    val courseTitle: String,
    val title: String,
    val description: String?,
    val dueAtMillis: Long?,
    val rawStatus: String,
    val submissionStatus: HomeworkSubmissionStatus,
    val submitted: Boolean,
    val submissionId: String?,
    val submittedAtMillis: Long?,
    val attachments: List<HomeworkAttachment> = emptyList(),
)

/**
 * GeniusTA 纯 JVM JSON 解析器（带最大嵌套深度限制，零 Android 依赖）。
 */
object GeniusTaParser {
    private val jsonAdapter = Gson().getAdapter(JsonElement::class.java)
    private val unsubmittedStatuses = setOf(
        "not_submitted",
        "late_unsubmitted",
        "makeup_unsubmitted",
        "closed_unsubmitted",
    )

    fun isUnsubmittedStatus(status: String): Boolean = status in unsubmittedStatuses

    fun login(json: String): GeniusTaLogin = parse {
        val data = data(json).asJsonObject
        val session = data.getAsJsonObject("session")
        val expiresAt = session.deadline("expires_at")
            ?: throw invalid("GeniusTA 登录响应缺少 session.expires_at")
        val account = parseStudentUser(data.getAsJsonObject("user"))
        GeniusTaLogin(
            accountId = account.id,
            accountName = account.name,
            sessionId = session.id("id"),
            expiresAt = expiresAt,
        )
    }

    fun account(json: String): GeniusTaAccount = parse {
        parseStudentUser(data(json).asJsonObject)
    }

    fun accountId(json: String): String = account(json).id

    fun courses(json: String): List<GeniusTaCourse> = parse {
        val seen = mutableSetOf<String>()
        data(json).asJsonArray.mapNotNull { element ->
            val course = element.asJsonObject
            if (course.text("current_user_role") != "student") return@mapNotNull null
            val id = course.id("public_id")
            require(seen.add(id)) { "Duplicate GeniusTA course id" }
            GeniusTaCourse(
                id = id,
                title = course.text("name"),
                sectionId = course.section("current_user_section_id"),
            )
        }
    }

    /**
     * 解析课程下的全部已发布作业（含未提交与已提交），严格保留 `section_schedules` / `ungrouped_schedule` 覆盖语义：
     * - 若对应分组 schedule 存在且 `due_date` 为显式 `null`，则取消基础截止时间；
     * - 若未命中 schedule，则回退到 assignment 本身的 `due_date` 字段（字段缺失时报错）。
     */
    fun assignments(
        json: String,
        course: GeniusTaCourse,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<GeniusTaAssignment> = parse {
        data(json).asJsonArray.mapNotNull { element ->
            val assignment = element.asJsonObject
            val released = assignment.get("is_released").asJsonPrimitive
            require(released.isBoolean)
            if (!released.asBoolean) return@mapNotNull null

            val submissionEl = assignment.get("submission_state")
            if (submissionEl == null || submissionEl.isJsonNull) return@mapNotNull null
            val submissionObj = submissionEl.asJsonObject
            val statusEl = submissionObj.get("status")
            if (statusEl == null || !statusEl.isJsonPrimitive || !statusEl.asJsonPrimitive.isString) {
                return@mapNotNull null
            }
            val rawStatus = statusEl.asString
            if (rawStatus.isBlank()) return@mapNotNull null

            val schedule = if (course.sectionId != null) {
                assignment.getAsJsonArray("section_schedules").singleOrNullMatchingSection(course.sectionId)
            } else {
                assignment.get("ungrouped_schedule")?.takeUnless { it.isJsonNull }?.asJsonObject
            }
            val dueAt = (schedule ?: assignment).deadline("due_date")

            val submittedAt = (
                submissionObj.optionalString("submitted_at")
                    ?: submissionObj.optionalString("updated_at")
                )?.let(::parseIsoTimestamp)
            val submitted = !isUnsubmittedStatus(rawStatus)
            val mappedStatus = mapStatus(rawStatus, dueAt, submittedAt, nowMillis)
            val assignmentId = assignment.id("public_id")
            val description = assignment.optionalString("description")
                ?: assignment.optionalString("content")
            val submissionId = submissionObj.optionalString("submission_id")
                ?: submissionObj.optionalString("public_id")
            val attachments = parseAttachments(
                assignment.get("attachments") ?: assignment.get("resources") ?: assignment.get("files"),
                fallbackPrefix = "gta-$assignmentId",
            )

            GeniusTaAssignment(
                id = assignmentId,
                courseId = course.id,
                courseTitle = course.title,
                title = assignment.text("title"),
                description = description?.takeIf { it.isNotBlank() },
                dueAtMillis = dueAt,
                rawStatus = rawStatus,
                submissionStatus = mappedStatus,
                submitted = submitted,
                submissionId = submissionId,
                submittedAtMillis = submittedAt,
                attachments = attachments,
            )
        }
    }

    fun submissionReceipt(
        json: String,
        assignmentId: String,
        fileName: String,
        fileSizeBytes: Long,
        fallbackNowMillis: Long = System.currentTimeMillis(),
    ): SubmissionReceipt = parse {
        val dataObj = data(json).asJsonObject
        val submissionId = dataObj.optionalString("public_id")
            ?: dataObj.optionalString("id")
            ?: dataObj.optionalString("submission_id")
            ?: throw invalid("GeniusTA 提交回执缺少提交编号")
        val submittedAt = (
            dataObj.optionalString("submitted_at")
                ?: dataObj.optionalString("created_at")
                ?: dataObj.optionalString("timestamp")
            )?.let(::parseIsoTimestamp) ?: fallbackNowMillis
        val status = dataObj.optionalString("status")?.takeIf { it.isNotBlank() } ?: "submitted"
        val message = dataObj.optionalString("message")
        SubmissionReceipt(
            platform = HomeworkPlatform.GENIUSTA,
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
        val root = BoundedJsonReader(json).use { reader -> jsonAdapter.read(reader) }
        if (!root.isJsonObject) return null
        val obj = root.asJsonObject
        val errObj = obj.get("error")?.takeIf { it.isJsonObject }?.asJsonObject
        errObj?.optionalString("message")
            ?: obj.optionalString("message")
            ?: obj.optionalString("detail")
            ?: obj.optionalString("error")
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun mapStatus(
        rawStatus: String,
        dueAt: Long?,
        submittedAt: Long?,
        nowMillis: Long,
    ): HomeworkSubmissionStatus =
        when (rawStatus) {
            "not_submitted" -> if (dueAt != null && dueAt < nowMillis) {
                HomeworkSubmissionStatus.OVERDUE
            } else {
                HomeworkSubmissionStatus.NOT_SUBMITTED
            }
            "late_unsubmitted" -> HomeworkSubmissionStatus.LATE_UNSUBMITTED
            "makeup_unsubmitted" -> HomeworkSubmissionStatus.MAKEUP_UNSUBMITTED
            "closed_unsubmitted" -> HomeworkSubmissionStatus.CLOSED_UNSUBMITTED
            "late_submitted", "makeup_submitted" -> HomeworkSubmissionStatus.LATE_SUBMITTED
            else -> if (dueAt != null && submittedAt != null && submittedAt > dueAt) {
                HomeworkSubmissionStatus.LATE_SUBMITTED
            } else {
                HomeworkSubmissionStatus.SUBMITTED
            }
        }

    private fun parseAttachments(element: JsonElement?, fallbackPrefix: String): List<HomeworkAttachment> {
        if (element == null || element.isJsonNull) return emptyList()
        if (!element.isJsonArray) throw invalid("GeniusTA 附件列表格式错误")
        return element.asJsonArray.mapIndexedNotNull { index, item ->
            if (!item.isJsonObject) throw invalid("GeniusTA 附件项必须是 JSON 对象")
            val obj = item.asJsonObject
            val url = obj.optionalString("download_url")
                ?: obj.optionalString("url")
                ?: obj.optionalString("file_url")
                ?: return@mapIndexedNotNull null
            val name = obj.optionalString("name")
                ?: obj.optionalString("filename")
                ?: obj.optionalString("title")
                ?: url.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
                ?: return@mapIndexedNotNull null
            val id = obj.optionalString("public_id")
                ?: obj.optionalString("id")
                ?: "$fallbackPrefix-att-${index + 1}"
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
    }

    private fun Iterable<JsonElement>.singleOrNullMatchingSection(sectionId: String): JsonObject? {
        var match: JsonObject? = null
        for (element in this) {
            val schedule = element.asJsonObject
            if (schedule.section("section_id") == sectionId) {
                require(match == null)
                match = schedule
            }
        }
        return match
    }

    private fun parseStudentUser(user: JsonObject): GeniusTaAccount {
        if (user.text("role") != "student") {
            throw HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "GeniusTA 仅支持学生账号（检测到非 student 角色）",
            )
        }
        val id = user.id("public_id")
        val name = user.optionalString("display_name")?.takeIf { it.isNotBlank() }
            ?: user.optionalString("real_name")?.takeIf { it.isNotBlank() }
            ?: user.optionalString("name")?.takeIf { it.isNotBlank() }
            ?: user.optionalString("username")?.takeIf { it.isNotBlank() }
            ?: id
        return GeniusTaAccount(id = id, name = name)
    }

    private fun data(json: String): JsonElement = BoundedJsonReader(json).use { reader ->
        val root = jsonAdapter.read(reader)
        require(reader.peek() == JsonToken.END_DOCUMENT)
        root.asJsonObject.get("data") ?: throw invalid("GeniusTA 响应缺少 data 字段")
    }

    private fun parseIsoTimestamp(raw: String): Long? = try {
        OffsetDateTime.parse(raw).toInstant().toEpochMilli()
    } catch (_: java.time.DateTimeException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

    private fun JsonObject.id(key: String): String = text(key).also { require(isGeniusTaId(it)) }

    private fun JsonObject.text(key: String): String = get(key).asJsonPrimitive.let {
        require(it.isString)
        it.asString.also { value -> require(value.isNotBlank()) }
    }

    private fun JsonObject.optionalString(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        if (!el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        return when {
            prim.isString -> prim.asString
            prim.isNumber -> prim.asString
            else -> null
        }
    }

    private fun JsonObject.optionalNonNegativeLong(key: String): Long? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        if (!el.isJsonPrimitive || !el.asJsonPrimitive.isNumber) return null
        val num = el.asLong
        return if (num >= 0L) num else null
    }

    private fun JsonObject.section(key: String): String? {
        val element = get(key) ?: throw invalid("GeniusTA 响应缺少字段 $key")
        if (element.isJsonNull) return null
        return id(key)
    }

    private fun JsonObject.deadline(key: String): Long? {
        val element = get(key) ?: throw invalid("GeniusTA 响应缺少截止时间字段 $key")
        return if (element.isJsonNull) null else OffsetDateTime.parse(text(key)).toInstant().toEpochMilli()
    }

    private fun invalid(detail: String) =
        HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, detail)

    private inline fun <T> parse(block: () -> T): T = try {
        block()
    } catch (e: HomeworkException) {
        throw e
    } catch (e: IOException) {
        throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA JSON 响应格式异常", cause = e)
    } catch (e: RuntimeException) {
        throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA JSON 响应解析失败", cause = e)
    }

    /** 限制 JSON 递归嵌套深度，避免深层恶意报文耗尽栈空间。 */
    private class BoundedJsonReader(json: String) : JsonReader(StringReader(json)) {
        private var depth = 0

        override fun beginArray() {
            require(++depth <= 64)
            super.beginArray()
        }

        override fun endArray() {
            super.endArray()
            depth--
        }

        override fun beginObject() {
            require(++depth <= 64)
            super.beginObject()
        }

        override fun endObject() {
            super.endObject()
            depth--
        }
    }
}
