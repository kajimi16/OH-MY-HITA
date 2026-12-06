package com.stupidtree.hita.desktop.homework.geniusta

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.stupidtree.hita.desktop.homework.model.CourseDocBlock
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavNode
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocNodeKind
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.homework.model.DocInlineLink
import com.stupidtree.hita.desktop.homework.model.DocTaskItem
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

    /** 将 GeniusTA 资源相对 URL（如 `/files/ast_.../content`）规范化为可同源下载的路径并附加 `download=1`。 */
    fun normalizeGeniusTaFileDownloadUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val fragmentIdx = trimmed.indexOf('#')
        val withoutFragment = if (fragmentIdx >= 0) trimmed.substring(0, fragmentIdx) else trimmed
        val fragment = if (fragmentIdx >= 0) trimmed.substring(fragmentIdx) else ""
        val apiPrefixed = if (withoutFragment.startsWith("/files/")) {
            "/api/v1$withoutFragment"
        } else {
            withoutFragment
        }
        val queryIdx = apiPrefixed.indexOf('?')
        val hasDownloadParam = if (queryIdx >= 0) {
            apiPrefixed.substring(queryIdx + 1).split('&').any { it.startsWith("download=") }
        } else {
            false
        }
        val withDownload = when {
            hasDownloadParam -> apiPrefixed
            queryIdx >= 0 -> "$apiPrefixed&download=1"
            else -> "$apiPrefixed?download=1"
        }
        return "$withDownload$fragment"
    }

    /** 解析课程文档目录树 `/api/v1/courses/{courseId}/docs/reader-navigation`。 */
    fun courseDocNavigation(json: String, courseId: String): CourseDocNavigation = parse {
        require(isGeniusTaId(courseId))
        val dataObj = data(json).asJsonObject
        val navVersion = dataObj.optionalNonNegativeLong("navigation_version")?.toInt() ?: 0
        val itemsEl = dataObj.get("items") ?: throw invalid("GeniusTA 文档目录缺少 items 字段")
        if (!itemsEl.isJsonArray) throw invalid("GeniusTA 文档目录 items 格式错误")
        val items = parseNavNodes(itemsEl.asJsonArray, depth = 0)
        CourseDocNavigation(
            courseId = courseId,
            navigationVersion = navVersion,
            items = items,
        )
    }

    /** 解析已发布课程文档 `/api/v1/courses/{courseId}/docs/published/{docId}`。 */
    fun publishedCourseDoc(
        json: String,
        courseId: String,
        courseTitle: String,
        originString: String,
    ): CourseDocDetail = parse {
        require(isGeniusTaId(courseId))
        val dataObj = data(json).asJsonObject
        val docId = dataObj.id("id")
        val title = dataObj.text("title")
        val revision = dataObj.optionalNonNegativeLong("revision_number")?.toInt() ?: 1
        val slug = dataObj.optionalString("slug")?.takeIf { it.isNotBlank() }

        val attachmentsFromAssets = mutableListOf<Pair<Int, HomeworkAttachment>>()
        val imagesFromAssets = mutableListOf<Pair<Int, HomeworkAttachment>>()
        val assetById = LinkedHashMap<String, HomeworkAttachment>()

        val assetsEl = dataObj.get("assets")
        if (assetsEl != null && !assetsEl.isJsonNull) {
            if (!assetsEl.isJsonArray) throw invalid("GeniusTA 文档 assets 格式错误")
            assetsEl.asJsonArray.forEachIndexed { index, el ->
                if (!el.isJsonObject) throw invalid("GeniusTA 文档资源项必须是 JSON 对象")
                val obj = el.asJsonObject
                val rawUrl = obj.optionalString("content_url") ?: return@forEachIndexed
                val filename = obj.optionalString("filename")?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
                val assetId = obj.optionalString("asset_id")?.takeIf { it.isNotBlank() } ?: "asset-$index"
                val role = obj.optionalString("role").orEmpty()
                val position = obj.optionalNonNegativeLong("position")?.toInt() ?: index
                val attachment = HomeworkAttachment(
                    id = assetId,
                    name = filename,
                    downloadUrl = normalizeGeniusTaFileDownloadUrl(rawUrl),
                    sizeBytes = obj.optionalNonNegativeLong("size_bytes") ?: obj.optionalNonNegativeLong("size"),
                    contentType = obj.optionalString("mime_type") ?: obj.optionalString("content_type"),
                )
                assetById[assetId] = attachment
                if (role == "image") {
                    imagesFromAssets += position to attachment
                } else {
                    attachmentsFromAssets += position to attachment
                }
            }
        }

        val inlineAttachments = mutableListOf<HomeworkAttachment>()
        val contentNodes = dataObj.get("content_json")
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
            ?.get("content")
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray

        val blocks = if (contentNodes != null) {
            parseTipTapBlocks(
                nodes = contentNodes,
                assetById = assetById,
                inlineAttachments = inlineAttachments,
                depth = 0,
            )
        } else {
            emptyList()
        }

        val sortedAssetsAttachments = attachmentsFromAssets.sortedBy { it.first }.map { it.second }
        val sortedImages = imagesFromAssets.sortedBy { it.first }.map { it.second }
        val mergedAttachments = deduplicateAttachments(sortedAssetsAttachments + inlineAttachments)
        val plainText = blocks.joinToString(separator = "\n\n") { renderBlockPlainText(it) }.trim()
        val cleanOrigin = originString.trimEnd('/')

        CourseDocDetail(
            courseId = courseId,
            courseTitle = courseTitle,
            docId = docId,
            title = title,
            revisionNumber = revision,
            slug = slug,
            blocks = blocks,
            plainText = plainText,
            attachments = mergedAttachments,
            images = deduplicateAttachments(sortedImages),
            webUrl = "$cleanOrigin/courses/$courseId/docs/$docId",
        )
    }

    /** 解析课程文档全文检索结果 `/api/v1/courses/{courseId}/docs/search`。 */
    fun courseDocSearch(json: String): List<CourseDocSearchHit> = parse {
        val dataObj = data(json).asJsonObject
        val itemsEl = dataObj.get("items") ?: return@parse emptyList()
        if (!itemsEl.isJsonArray) throw invalid("GeniusTA 文档搜索结果格式错误")
        itemsEl.asJsonArray.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val obj = el.asJsonObject
            val docId = obj.id("doc_id")
            val title = obj.optionalString("title")?.takeIf { it.isNotBlank() } ?: docId
            val path = obj.get("path")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { p ->
                p.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.takeIf { it.isNotBlank() }
            }.orEmpty()
            val snippets = obj.get("snippets")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { s ->
                s.takeIf { it.isJsonObject }?.asJsonObject?.optionalString("text")?.takeIf { it.isNotBlank() }
            }.orEmpty()
            CourseDocSearchHit(
                docId = docId,
                title = title,
                path = path,
                snippets = snippets,
            )
        }
    }

    private fun parseNavNodes(array: JsonArray, depth: Int): List<CourseDocNavNode> {
        require(depth <= 24) { "Navigation tree nesting exceeded limit" }
        return array.map { el ->
            if (!el.isJsonObject) throw invalid("GeniusTA 文档目录节点必须是 JSON 对象")
            val obj = el.asJsonObject
            val id = obj.optionalString("id")?.takeIf { it.isNotBlank() }
                ?: throw invalid("GeniusTA 文档目录节点缺少 id")
            val kind = when (obj.optionalString("kind")) {
                "category" -> CourseDocNodeKind.CATEGORY
                else -> CourseDocNodeKind.DOC
            }
            val directDocId = obj.optionalString("doc_id")?.takeIf { it.isNotBlank() }
            val linkedDocId = obj.get("link")?.takeIf { it.isJsonObject }?.asJsonObject
                ?.optionalString("doc_id")?.takeIf { it.isNotBlank() }
            val docId = (directDocId ?: linkedDocId)?.also { require(isGeniusTaId(it)) }
            val title = obj.optionalString("title")?.takeIf { it.isNotBlank() }
                ?: obj.optionalString("label")?.takeIf { it.isNotBlank() }
                ?: docId
                ?: id
            val slug = obj.optionalString("slug")?.takeIf { it.isNotBlank() }
            val includedInSearch = obj.optionalBoolean("included_in_search") ?: true
            val childrenEl = obj.get("children")?.takeIf { it.isJsonArray }?.asJsonArray
            val children = if (childrenEl != null) parseNavNodes(childrenEl, depth + 1) else emptyList()
            CourseDocNavNode(
                id = id,
                kind = kind,
                title = title,
                docId = docId,
                slug = slug,
                includedInSearch = includedInSearch,
                children = children,
            )
        }
    }

    private fun parseTipTapBlocks(
        nodes: JsonArray,
        assetById: Map<String, HomeworkAttachment>,
        inlineAttachments: MutableList<HomeworkAttachment>,
        depth: Int,
    ): List<CourseDocBlock> {
        if (depth > 24) return emptyList()
        val blocks = mutableListOf<CourseDocBlock>()
        for (el in nodes) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val type = obj.optionalString("type").orEmpty()
            val attrs = obj.get("attrs")?.takeIf { it.isJsonObject }?.asJsonObject
            val content = obj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray
            when (type) {
                "heading" -> {
                    val level = (attrs?.optionalNonNegativeLong("level")?.toInt() ?: 1).coerceIn(1, 6)
                    val (text, _) = extractInlineTextAndLinks(content)
                    if (text.isNotBlank()) {
                        blocks += CourseDocBlock.Heading(level = level, text = text.trim())
                    }
                }
                "paragraph" -> {
                    val (text, links) = extractInlineTextAndLinks(content)
                    if (text.isNotBlank() || links.isNotEmpty()) {
                        blocks += CourseDocBlock.Paragraph(text = text.trim(), links = links)
                    }
                }
                "bulletList" -> {
                    val items = extractListItems(content, ordered = false, indent = 0, depth = depth + 1)
                    if (items.isNotEmpty()) {
                        blocks += CourseDocBlock.BulletList(items)
                    }
                }
                "orderedList" -> {
                    val start = (attrs?.optionalNonNegativeLong("start")?.toInt() ?: 1).coerceAtLeast(1)
                    val items = extractListItems(content, ordered = true, indent = 0, depth = depth + 1)
                    if (items.isNotEmpty()) {
                        blocks += CourseDocBlock.OrderedList(start = start, items = items)
                    }
                }
                "taskList" -> {
                    val taskItems = extractTaskItems(content)
                    if (taskItems.isNotEmpty()) {
                        blocks += CourseDocBlock.TaskList(taskItems)
                    }
                }
                "codeBlock" -> {
                    val lang = attrs?.optionalString("language")?.takeIf { it.isNotBlank() }
                    val (code, _) = extractInlineTextAndLinks(content)
                    blocks += CourseDocBlock.CodeBlock(language = lang, code = code.trimEnd('\n'))
                }
                "blockquote" -> {
                    val text = extractContainerText(content, depth + 1)
                    if (text.isNotBlank()) {
                        blocks += CourseDocBlock.Blockquote(text)
                    }
                }
                "callout" -> {
                    val kind = attrs?.optionalString("type")?.takeIf { it.isNotBlank() } ?: "info"
                    val title = attrs?.optionalString("title")?.takeIf { it.isNotBlank() }
                    val text = extractContainerText(content, depth + 1)
                    if (title != null || text.isNotBlank()) {
                        blocks += CourseDocBlock.Callout(kind = kind, title = title, text = text)
                    }
                }
                "blockMath" -> {
                    val latex = attrs?.optionalString("latex")?.takeIf { it.isNotBlank() }
                        ?: extractInlineTextAndLinks(content).first.trim()
                    if (latex.isNotBlank()) {
                        blocks += CourseDocBlock.Formula(latex)
                    }
                }
                "table" -> {
                    val tableBlock = parseTableBlock(content)
                    if (tableBlock != null) {
                        blocks += tableBlock
                    }
                }
                "fileAttachment" -> {
                    val attachment = parseInlineAttachmentAttrs(attrs, assetById)
                    if (attachment != null) {
                        inlineAttachments += attachment
                        blocks += CourseDocBlock.AttachmentCard(attachment)
                    }
                }
                "image" -> {
                    val alt = attrs?.optionalString("alt")?.takeIf { it.isNotBlank() }
                        ?: attrs?.optionalString("title")?.takeIf { it.isNotBlank() }
                    val assetId = attrs?.optionalString("assetId")?.takeIf { it.isNotBlank() }
                    val rawSrc = attrs?.optionalString("src")?.takeIf { it.isNotBlank() }
                    val attachment = assetId?.let { assetById[it] } ?: rawSrc?.let { src ->
                        if (src.startsWith("/files/") || src.startsWith("/api/v1/files/")) {
                            val name = alt ?: "${assetId ?: "image"}.png"
                            HomeworkAttachment(
                                id = assetId ?: "img-${blocks.size}",
                                name = name,
                                downloadUrl = normalizeGeniusTaFileDownloadUrl(src),
                            )
                        } else {
                            null
                        }
                    }
                    blocks += CourseDocBlock.ImageNote(alt = alt, attachment = attachment)
                }
                "video" -> {
                    val assetId = attrs?.optionalString("assetId")?.takeIf { it.isNotBlank() }
                    val rawSrc = attrs?.optionalString("src")?.takeIf { it.isNotBlank() }
                    val title = attrs?.optionalString("filename")?.takeIf { it.isNotBlank() }
                        ?: attrs?.optionalString("title")?.takeIf { it.isNotBlank() }
                        ?: "课程视频资源"
                    val attachment = assetId?.let { assetById[it] } ?: rawSrc?.let { src ->
                        if (src.startsWith("/files/") || src.startsWith("/api/v1/files/")) {
                            HomeworkAttachment(
                                id = assetId ?: "video-${blocks.size}",
                                name = title,
                                downloadUrl = normalizeGeniusTaFileDownloadUrl(src),
                            )
                        } else {
                            null
                        }
                    }
                    if (attachment != null) {
                        inlineAttachments += attachment
                        blocks += CourseDocBlock.AttachmentCard(attachment)
                    } else {
                        blocks += CourseDocBlock.Paragraph("[视频] $title")
                    }
                }
                "horizontalRule" -> {
                    blocks += CourseDocBlock.HorizontalRule
                }
                "tableOfContents" -> Unit
                else -> {
                    if (content != null) {
                        blocks += parseTipTapBlocks(content, assetById, inlineAttachments, depth + 1)
                    }
                }
            }
        }
        return blocks
    }

    private fun parseInlineAttachmentAttrs(
        attrs: JsonObject?,
        assetById: Map<String, HomeworkAttachment>,
    ): HomeworkAttachment? {
        if (attrs == null) return null
        val assetId = attrs.optionalString("assetId")?.takeIf { it.isNotBlank() }
        if (assetId != null && assetId in assetById) {
            return assetById[assetId]
        }
        val filename = attrs.optionalString("filename")?.takeIf { it.isNotBlank() } ?: return null
        val contentUrl = attrs.optionalString("contentUrl")?.takeIf { it.isNotBlank() }
            ?: attrs.optionalString("url")?.takeIf { it.isNotBlank() }
            ?: return null
        return HomeworkAttachment(
            id = assetId ?: "file-${filename.hashCode()}",
            name = filename,
            downloadUrl = normalizeGeniusTaFileDownloadUrl(contentUrl),
            sizeBytes = attrs.optionalNonNegativeLong("sizeBytes") ?: attrs.optionalNonNegativeLong("size_bytes"),
            contentType = attrs.optionalString("mimeType") ?: attrs.optionalString("mime_type"),
        )
    }

    private fun extractInlineTextAndLinks(nodes: JsonArray?): Pair<String, List<DocInlineLink>> {
        if (nodes == null) return "" to emptyList()
        val sb = StringBuilder()
        val links = mutableListOf<DocInlineLink>()
        for (el in nodes) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            when (obj.optionalString("type")) {
                "text" -> {
                    val text = obj.optionalString("text").orEmpty()
                    sb.append(text)
                    val marks = obj.get("marks")?.takeIf { it.isJsonArray }?.asJsonArray
                    if (marks != null && text.isNotBlank()) {
                        for (markEl in marks) {
                            if (!markEl.isJsonObject) continue
                            val markObj = markEl.asJsonObject
                            if (markObj.optionalString("type") == "link") {
                                val href = markObj.get("attrs")?.takeIf { it.isJsonObject }?.asJsonObject
                                    ?.optionalString("href")?.takeIf { it.isNotBlank() }
                                if (href != null) {
                                    links += DocInlineLink(label = text.trim(), href = href)
                                }
                            }
                        }
                    }
                }
                "hardBreak" -> sb.append('\n')
                "inlineMath" -> {
                    val latex = obj.get("attrs")?.takeIf { it.isJsonObject }?.asJsonObject
                        ?.optionalString("latex")?.takeIf { it.isNotBlank() }
                        ?: obj.optionalString("text")
                    if (!latex.isNullOrBlank()) {
                        sb.append('$').append(latex).append('$')
                    }
                }
                else -> {
                    val nested = obj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray
                    if (nested != null) {
                        val (nestedText, nestedLinks) = extractInlineTextAndLinks(nested)
                        sb.append(nestedText)
                        links += nestedLinks
                    }
                }
            }
        }
        return sb.toString() to links
    }

    private fun extractListItems(
        nodes: JsonArray?,
        ordered: Boolean,
        indent: Int,
        depth: Int,
    ): List<String> {
        if (nodes == null || depth > 24) return emptyList()
        val items = mutableListOf<String>()
        for (el in nodes) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            if (obj.optionalString("type") != "listItem") continue
            val children = obj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            val parts = mutableListOf<String>()
            for (child in children) {
                if (!child.isJsonObject) continue
                val childObj = child.asJsonObject
                val childType = childObj.optionalString("type").orEmpty()
                val childContent = childObj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray
                when (childType) {
                    "bulletList" -> {
                        val sub = extractListItems(childContent, ordered = false, indent = indent + 1, depth = depth + 1)
                        sub.forEach { parts += "  - $it" }
                    }
                    "orderedList" -> {
                        val start = (childObj.get("attrs")?.takeIf { it.isJsonObject }?.asJsonObject
                            ?.optionalNonNegativeLong("start")?.toInt() ?: 1).coerceAtLeast(1)
                        val sub = extractListItems(childContent, ordered = true, indent = indent + 1, depth = depth + 1)
                        sub.forEachIndexed { idx, line -> parts += "  ${start + idx}. $line" }
                    }
                    else -> {
                        val (lineText, _) = extractInlineTextAndLinks(childContent)
                        val trimmed = lineText.trim()
                        if (trimmed.isNotBlank()) parts += trimmed
                    }
                }
            }
            if (parts.isNotEmpty()) {
                items += parts.joinToString("\n")
            }
        }
        return items
    }

    private fun extractTaskItems(nodes: JsonArray?): List<DocTaskItem> {
        if (nodes == null) return emptyList()
        val items = mutableListOf<DocTaskItem>()
        for (el in nodes) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            if (obj.optionalString("type") != "taskItem") continue
            val checked = obj.get("attrs")?.takeIf { it.isJsonObject }?.asJsonObject
                ?.optionalBoolean("checked") ?: false
            val text = extractContainerText(
                obj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray,
                depth = 0,
            )
            if (text.isNotBlank()) {
                items += DocTaskItem(checked = checked, text = text)
            }
        }
        return items
    }

    private fun extractContainerText(nodes: JsonArray?, depth: Int): String {
        if (nodes == null || depth > 24) return ""
        val lines = mutableListOf<String>()
        for (el in nodes) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val type = obj.optionalString("type").orEmpty()
            val content = obj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray
            when (type) {
                "bulletList" -> extractListItems(content, ordered = false, indent = 0, depth = depth + 1)
                    .forEach { lines += "• $it" }
                "orderedList" -> extractListItems(content, ordered = true, indent = 0, depth = depth + 1)
                    .forEachIndexed { i, it -> lines += "${i + 1}. $it" }
                "blockquote", "callout" -> {
                    val nested = extractContainerText(content, depth + 1)
                    if (nested.isNotBlank()) lines += nested
                }
                else -> {
                    val (txt, _) = extractInlineTextAndLinks(content)
                    if (txt.isNotBlank()) lines += txt.trim()
                }
            }
        }
        return lines.joinToString("\n").trim()
    }

    private fun parseTableBlock(rowsEl: JsonArray?): CourseDocBlock.Table? {
        if (rowsEl == null) return null
        val parsedRows = mutableListOf<Pair<Boolean, List<String>>>()
        for (rowEl in rowsEl) {
            if (!rowEl.isJsonObject) continue
            val rowObj = rowEl.asJsonObject
            if (rowObj.optionalString("type") != "tableRow") continue
            val cellsEl = rowObj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            var isHeaderRow = false
            val rowCells = mutableListOf<String>()
            for (cellEl in cellsEl) {
                if (!cellEl.isJsonObject) continue
                val cellObj = cellEl.asJsonObject
                val cellType = cellObj.optionalString("type").orEmpty()
                if (cellType == "tableHeader") isHeaderRow = true
                if (cellType != "tableHeader" && cellType != "tableCell") continue
                val cellText = extractContainerText(
                    cellObj.get("content")?.takeIf { it.isJsonArray }?.asJsonArray,
                    depth = 0,
                )
                rowCells += cellText
            }
            if (rowCells.isNotEmpty()) {
                parsedRows += isHeaderRow to rowCells
            }
        }
        if (parsedRows.isEmpty()) return null
        val headers = if (parsedRows.first().first) parsedRows.first().second else emptyList()
        val dataRows = if (headers.isNotEmpty()) parsedRows.drop(1).map { it.second } else parsedRows.map { it.second }
        return CourseDocBlock.Table(headers = headers, rows = dataRows)
    }

    private fun deduplicateAttachments(list: List<HomeworkAttachment>): List<HomeworkAttachment> {
        if (list.isEmpty()) return emptyList()
        val seenIds = HashSet<String>()
        val seenUrls = HashSet<String>()
        val result = ArrayList<HomeworkAttachment>(list.size)
        for (att in list) {
            if (seenIds.add(att.id) && seenUrls.add(att.downloadUrl)) {
                result += att
            }
        }
        return result
    }

    private fun renderBlockPlainText(block: CourseDocBlock): String = when (block) {
        is CourseDocBlock.Heading -> block.text
        is CourseDocBlock.Paragraph -> block.text
        is CourseDocBlock.BulletList -> block.items.joinToString("\n") { "• $it" }
        is CourseDocBlock.OrderedList -> block.items.mapIndexed { i, it -> "${block.start + i}. $it" }.joinToString("\n")
        is CourseDocBlock.TaskList -> block.items.joinToString("\n") {
            val mark = if (it.checked) "[x]" else "[ ]"
            "$mark ${it.text}"
        }
        is CourseDocBlock.CodeBlock -> block.code
        is CourseDocBlock.Blockquote -> block.text
        is CourseDocBlock.Callout -> listOfNotNull(block.title, block.text.takeIf { it.isNotBlank() }).joinToString("\n")
        is CourseDocBlock.Formula -> block.latex
        is CourseDocBlock.Table -> buildList {
            if (block.headers.isNotEmpty()) add(block.headers.joinToString(" | "))
            block.rows.forEach { add(it.joinToString(" | ")) }
        }.joinToString("\n")
        is CourseDocBlock.AttachmentCard -> "[附件] ${block.attachment.name}"
        is CourseDocBlock.ImageNote -> "[图片] ${block.alt ?: block.attachment?.name ?: "未命名"}"
        CourseDocBlock.HorizontalRule -> "---"
    }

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

    private fun JsonObject.optionalBoolean(key: String): Boolean? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        if (!el.isJsonPrimitive || !el.asJsonPrimitive.isBoolean) return null
        return el.asBoolean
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
