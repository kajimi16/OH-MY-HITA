package com.stupidtree.hita.desktop.homework.geniusta

import com.google.gson.JsonObject
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import com.stupidtree.hita.desktop.homework.net.HomeworkHttpClient
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class GeniusTaSnapshot(
    val account: GeniusTaAccount,
    val courses: List<GeniusTaCourse>,
    val items: List<HomeworkItem>,
)

/**
 * GeniusTA 纯 JVM 客户端。
 *
 * 特性：
 * - 独立隔离的 JDK 17 `HttpClient`（无共享 CookieJar、禁止重定向、严格同源与体积上限）；
 * - 支持账号密码登录换取 `gta_prod_session_<id>` + `X-GeniusTA-Session`，或直接导入会话 Cookie；
 * - 支持课程、作业（含 `section_schedules` / `submission_state`）、附件安全下载与实验报告提交。
 */
class GeniusTaClient(
    baseOrigin: String = GeniusTaCookiePolicy.DEFAULT_ORIGIN,
    private val requireSecureCookie: Boolean = baseOrigin.startsWith("https://", ignoreCase = true),
    private val http: HomeworkHttpClient = HomeworkHttpClient(),
) {
    private val originUri: URI = URI(baseOrigin.trimEnd('/'))
    private val originString: String = baseOrigin.trimEnd('/')

    fun login(
        username: String,
        password: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): GeniusTaConnection {
        if (username.isBlank() || password.isEmpty()) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "请输入 GeniusTA 账号和密码")
        }
        val credentials = JsonObject().apply {
            addProperty("username", username.trim())
            addProperty("password", password)
        }
        val result = http.postJson(
            baseOrigin = originUri,
            pathOrUrl = "/api/v1/auth/login",
            jsonBody = credentials.toString(),
            headers = mapOf(
                "Accept" to "application/json",
                "Origin" to originString,
                "Referer" to "$originString/login",
            ),
        )
        if (result.statusCode !in 200..299) {
            throw mapAuthOrApiError(result.statusCode, result.body, isLogin = true)
        }

        val parsedLogin = GeniusTaParser.login(result.body)
        val setCookies = result.headers.allValues("Set-Cookie")
        val parsedCookie = GeniusTaCookiePolicy.extractLoginSessionCookie(
            setCookieHeaders = setCookies,
            sessionId = parsedLogin.sessionId,
            expectedHost = originUri.host,
            requireSecure = requireSecureCookie,
            nowMillis = nowMillis,
        )
        val effectiveExpiresAt = parsedCookie.expiresAtMillis?.let { minOf(parsedLogin.expiresAt, it) }
            ?: parsedLogin.expiresAt
        val session = try {
            GeniusTaSession(
                id = parsedLogin.sessionId,
                cookieValue = parsedCookie.value,
                expiresAt = effectiveExpiresAt,
            )
        } catch (e: IllegalArgumentException) {
            throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 会话参数格式非法", cause = e)
        }
        if (session.expired(nowMillis)) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "GeniusTA 返回的会话已过期，请重试登录")
        }
        return GeniusTaConnection(
            accountId = parsedLogin.accountId,
            accountName = parsedLogin.accountName,
            session = session,
        )
    }

    fun connectWithCookie(
        cookieHeader: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): GeniusTaConnection {
        val session = GeniusTaCookiePolicy.parseUserCookieHeader(cookieHeader, nowMillis)
            ?: throw HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "GeniusTA Cookie 格式无效：需要合法的 gta_prod_session_<会话ID>=<值>",
            )
        val account = GeniusTaParser.account(getJson(session, "/api/v1/auth/me", nowMillis))
        return GeniusTaConnection(
            accountId = account.id,
            accountName = account.name,
            session = session,
        )
    }

    fun verify(
        connection: GeniusTaConnection,
        nowMillis: Long = System.currentTimeMillis(),
    ): GeniusTaAccount {
        if (connection.session.expired(nowMillis)) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "GeniusTA 会话已过期，请重新登录")
        }
        val account = GeniusTaParser.account(getJson(connection.session, "/api/v1/auth/me", nowMillis))
        if (account.id != connection.accountId) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "GeniusTA 账号会话不一致，请重新登录")
        }
        return account
    }

    fun fetchSnapshot(
        connection: GeniusTaConnection,
        nowMillis: Long = System.currentTimeMillis(),
    ): GeniusTaSnapshot {
        val account = verify(connection, nowMillis)
        val courses = GeniusTaParser.courses(getJson(connection.session, "/api/v1/courses", nowMillis))
        val items = mutableListOf<HomeworkItem>()
        val seenIds = mutableSetOf<String>()
        for (course in courses) {
            if (!isGeniusTaId(course.id)) {
                throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "GeniusTA 课程 ID 非法")
            }
            val parsed = GeniusTaParser.assignments(
                json = getJson(connection.session, "/api/v1/courses/${course.id}/assignments", nowMillis),
                course = course,
                nowMillis = nowMillis,
            )
            for (assignment in parsed) {
                if (!seenIds.add(assignment.id)) {
                    throw HomeworkException(
                        HomeworkErrorCode.INVALID_RESPONSE,
                        "GeniusTA 作业列表存在重复 ID：${assignment.id}",
                    )
                }
                items += HomeworkItem(
                    platform = HomeworkPlatform.GENIUSTA,
                    id = assignment.id,
                    courseId = assignment.courseId,
                    courseTitle = assignment.courseTitle,
                    title = assignment.title,
                    description = assignment.description,
                    dueAtMillis = assignment.dueAtMillis,
                    published = true,
                    submissionStatus = assignment.submissionStatus,
                    submitted = assignment.submitted,
                    submissionId = assignment.submissionId,
                    submittedAtMillis = assignment.submittedAtMillis,
                    attachments = assignment.attachments,
                    webUrl = "$originString/courses/${assignment.courseId}/assignments/${assignment.id}",
                )
            }
        }
        return GeniusTaSnapshot(account = account, courses = courses, items = items)
    }

    fun fetchCourseDocNavigation(
        session: GeniusTaSession,
        courseId: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): CourseDocNavigation {
        if (session.expired(nowMillis)) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "GeniusTA 会话已过期，请重新登录")
        }
        if (!isGeniusTaId(courseId)) {
            throw HomeworkException(HomeworkErrorCode.VALIDATION_ERROR, "GeniusTA 课程 ID 非法")
        }
        val result = http.getText(
            baseOrigin = originUri,
            pathOrUrl = "/api/v1/courses/$courseId/docs/reader-navigation",
            headers = mapOf(
                "X-GeniusTA-Session" to session.id,
                "Cookie" to session.cookieHeader(),
                "Accept" to "application/json",
            ),
        )
        return when {
            result.statusCode == 404 -> CourseDocNavigation(
                courseId = courseId,
                navigationVersion = 0,
                items = emptyList(),
            )
            result.statusCode in 200..299 -> GeniusTaParser.courseDocNavigation(result.body, courseId)
            else -> throw mapAuthOrApiError(result.statusCode, result.body, isLogin = false)
        }
    }

    fun fetchPublishedCourseDoc(
        session: GeniusTaSession,
        courseId: String,
        courseTitle: String,
        docId: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): CourseDocDetail {
        if (!isGeniusTaId(courseId) || !isGeniusTaId(docId)) {
            throw HomeworkException(HomeworkErrorCode.VALIDATION_ERROR, "GeniusTA 课程或文档 ID 非法")
        }
        val json = getJson(session, "/api/v1/courses/$courseId/docs/published/$docId", nowMillis)
        return GeniusTaParser.publishedCourseDoc(
            json = json,
            courseId = courseId,
            courseTitle = courseTitle,
            originString = originString,
        )
    }

    fun searchCourseDocs(
        session: GeniusTaSession,
        courseId: String,
        query: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<CourseDocSearchHit> {
        if (!isGeniusTaId(courseId)) {
            throw HomeworkException(HomeworkErrorCode.VALIDATION_ERROR, "GeniusTA 课程 ID 非法")
        }
        val trimmed = query.trim().take(160)
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8)
        val json = getJson(
            session = session,
            path = "/api/v1/courses/$courseId/docs/search?q=$encoded&scope=published&offset=0",
            nowMillis = nowMillis,
        )
        return GeniusTaParser.courseDocSearch(json)
    }

    fun downloadAttachment(
        session: GeniusTaSession,
        attachment: HomeworkAttachment,
        targetDir: File,
        maxBytes: Long = SafeFileSupport.MAX_DOWNLOAD_BYTES,
        nowMillis: Long = System.currentTimeMillis(),
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): File {
        if (session.expired(nowMillis)) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "GeniusTA 会话已过期，请重新登录后下载附件")
        }
        val safeTarget = SafeFileSupport.resolveSafeDownloadTarget(targetDir, attachment.name)
        return http.downloadToFile(
            baseOrigin = originUri,
            urlOrPath = attachment.downloadUrl,
            targetFile = safeTarget,
            headers = mapOf(
                "X-GeniusTA-Session" to session.id,
                "Cookie" to session.cookieHeader(),
                "Accept" to "*/*",
            ),
            maxBytes = maxBytes,
            onProgress = onProgress,
        )
    }

    fun submitReport(
        session: GeniusTaSession,
        courseId: String,
        assignmentId: String,
        file: File,
        note: String? = null,
        maxUploadBytes: Long = SafeFileSupport.MAX_UPLOAD_BYTES,
        nowMillis: Long = System.currentTimeMillis(),
    ): SubmissionReceipt {
        if (session.expired(nowMillis)) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "GeniusTA 会话已过期，请重新登录后提交")
        }
        if (!isGeniusTaId(courseId) || !isGeniusTaId(assignmentId)) {
            throw HomeworkException(HomeworkErrorCode.VALIDATION_ERROR, "GeniusTA 课程或作业 ID 非法")
        }
        SafeFileSupport.validateUploadFile(file, maxUploadBytes)

        val fields = linkedMapOf<String, String>()
        note?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["comment"] = it }
        val payload = HomeworkHttpClient.buildMultipartPayload(
            fileFieldName = "file",
            file = file,
            formFields = fields,
        )
        val result = http.postMultipart(
            baseOrigin = originUri,
            pathOrUrl = "/api/v1/courses/$courseId/assignments/$assignmentId/submissions",
            payload = payload,
            headers = mapOf(
                "X-GeniusTA-Session" to session.id,
                "Cookie" to session.cookieHeader(),
                "Accept" to "application/json",
                "Origin" to originString,
                "Referer" to "$originString/courses/$courseId/assignments/$assignmentId",
            ),
        )
        return when {
            result.statusCode in 200..299 -> GeniusTaParser.submissionReceipt(
                json = result.body,
                assignmentId = assignmentId,
                fileName = file.name,
                fileSizeBytes = file.length(),
                fallbackNowMillis = nowMillis,
            )
            else -> throw mapSubmitError(result.statusCode, result.body)
        }
    }

    private fun getJson(session: GeniusTaSession, path: String, nowMillis: Long): String {
        if (session.expired(nowMillis)) {
            throw HomeworkException(HomeworkErrorCode.AUTH_EXPIRED, "GeniusTA 会话已过期，请重新登录")
        }
        val result = http.getText(
            baseOrigin = originUri,
            pathOrUrl = path,
            headers = mapOf(
                "X-GeniusTA-Session" to session.id,
                "Cookie" to session.cookieHeader(),
                "Accept" to "application/json",
            ),
        )
        return if (result.statusCode in 200..299) {
            result.body
        } else {
            throw mapAuthOrApiError(result.statusCode, result.body, isLogin = false)
        }
    }

    private fun mapAuthOrApiError(status: Int, body: String, isLogin: Boolean): HomeworkException {
        val detail = GeniusTaParser.extractErrorDetail(body)
        return when {
            status == 401 || status in 300..399 -> HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                if (isLogin) detail ?: "GeniusTA 账号或密码错误（HTTP $status）"
                else "GeniusTA 会话已过期，请重新登录",
                httpStatus = status,
            )
            status == 403 -> HomeworkException(
                HomeworkErrorCode.PERMISSION_DENIED,
                detail ?: "GeniusTA 拒绝访问（HTTP 403）",
                httpStatus = status,
            )
            isLogin && (status == 400 || status == 422) -> HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                detail ?: "GeniusTA 登录校验失败，请检查学号/邮箱与密码",
                httpStatus = status,
            )
            status == 429 -> HomeworkException(
                HomeworkErrorCode.RATE_LIMITED,
                "GeniusTA 请求过于频繁（HTTP 429），请稍后重试",
                httpStatus = status,
            )
            status >= 500 -> HomeworkException(
                HomeworkErrorCode.NETWORK_ERROR,
                detail ?: "GeniusTA 服务端暂不可用（HTTP $status），请稍后重试",
                httpStatus = status,
            )
            else -> HomeworkException(
                HomeworkErrorCode.INVALID_RESPONSE,
                detail ?: "GeniusTA 返回非预期状态（HTTP $status）",
                httpStatus = status,
            )
        }
    }

    private fun mapSubmitError(status: Int, body: String): HomeworkException {
        val detail = GeniusTaParser.extractErrorDetail(body)
        val lowerDetail = detail?.lowercase().orEmpty()
        return when {
            status == 401 || status in 300..399 -> HomeworkException(
                HomeworkErrorCode.AUTH_EXPIRED,
                "GeniusTA 会话已过期，请重新登录后再提交",
                httpStatus = status,
            )
            status == 403 -> HomeworkException(
                HomeworkErrorCode.PERMISSION_DENIED,
                detail ?: "无权提交该作业或入口已关闭（HTTP 403）",
                httpStatus = status,
            )
            status == 413 -> HomeworkException(
                HomeworkErrorCode.FILE_TOO_LARGE,
                detail ?: "提交文件超过 GeniusTA 大小限制（HTTP 413）",
                httpStatus = status,
            )
            status == 400 || status == 409 || status == 422 -> {
                val isOverdue = lowerDetail.contains("overdue") ||
                    lowerDetail.contains("deadline") ||
                    lowerDetail.contains("closed") ||
                    lowerDetail.contains("late") ||
                    detail?.contains("截止") == true ||
                    detail?.contains("关闭") == true ||
                    detail?.contains("逾期") == true
                if (isOverdue) {
                    HomeworkException(
                        HomeworkErrorCode.OVERDUE_OR_CLOSED,
                        detail ?: "该作业已截止或不再接受提交",
                        httpStatus = status,
                    )
                } else {
                    HomeworkException(
                        HomeworkErrorCode.VALIDATION_ERROR,
                        detail ?: "提交校验失败（HTTP $status），请检查文件格式与说明",
                        httpStatus = status,
                    )
                }
            }
            status == 429 -> HomeworkException(
                HomeworkErrorCode.RATE_LIMITED,
                "提交过于频繁（HTTP 429），请稍后重试",
                httpStatus = status,
            )
            else -> HomeworkException(
                HomeworkErrorCode.NETWORK_ERROR,
                detail ?: "GeniusTA 提交失败（HTTP $status），请稍后重试",
                httpStatus = status,
            )
        }
    }
}
