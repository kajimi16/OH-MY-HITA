package com.stupidtree.hita.desktop.affairs

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 学工系统（`xuegong.hitsz.edu.cn`）、深圳一站式服务大厅（`i.hitsz.edu.cn`）与
 * 校本部联动网上办事大厅（`fuwu.hit.edu.cn`）纯 JVM 只读协议客户端。
 *
 * 安全约束：
 * - 强制 `HttpClient.Redirect.NEVER`，避免跟随 302 重定向到 CAS 登录页；
 * - 任何 302 / 401 / 403 或登录页 HTML 均判定为 [AffairsException.SessionExpired]；
 * - 所有主机受白名单约束，异常文案绝不回显 Cookie 明文。
 */
class AffairsClient(
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
    private val requestTimeout: Duration = Duration.ofSeconds(15),
    private val baseUrlOverrides: Map<AffairsServiceKind, String> = emptyMap(),
    private val extraAllowedHosts: Set<String> = emptySet(),
) {

    sealed class AffairsException(
        val service: AffairsServiceKind,
        message: String,
        cause: Throwable? = null,
    ) : RuntimeException(message, cause) {
        class SessionExpired(service: AffairsServiceKind, message: String) : AffairsException(service, message)
        class Protocol(service: AffairsServiceKind, message: String) : AffairsException(service, message)
        class Network(service: AffairsServiceKind, message: String, cause: Throwable? = null) :
            AffairsException(service, message, cause)
    }

    // ========================================================================
    // 学工系统（https://xuegong.hitsz.edu.cn）
    // ========================================================================

    fun fetchXuegongSnapshot(session: AffairsDomainSession): Pair<XuegongSnapshot, AffairsDomainSession> {
        var active = normalizeSession(session, AffairsServiceKind.XUEGONG)

        val (profileObj, s1) = postXuegongJson(active, "/center/getjbxx", "{}")
        active = s1
        val profile = parseXuegongProfile(profileObj.getAsJsonObjectOrNull("module"))

        val (todoObj, s2) = postXuegongJson(active, "/center/getXsdb", "{}")
        active = s2
        val todos = parseXuegongTodos(todoObj.get("module"))

        val (unreadObj, s3) = postXuegongJson(active, "/center/gettsxx", "{}")
        active = s3
        val unreadCount = unreadObj.getAsJsonObjectOrNull("module")?.int("XXSL") ?: 0

        val (appsObj, s4) = postXuegongJson(active, "/center/getwdsq", "{}")
        active = s4
        val applications = parseXuegongApplications(appsObj.get("module"))

        val (schObj, s5) = postXuegongJson(active, "/xs/jxjsqls/getjxjls", """{"pageNum":1,"pageSize":20}""")
        active = s5
        val scholarships = parseXuegongScholarships(schObj.get("module"))

        val (honorObj, s6) = postXuegongJson(active, "/xs/rychsqls/getrychls", """{"pageNum":1,"pageSize":20}""")
        active = s6
        val honors = parseXuegongHonors(honorObj.get("module"))

        val (leaveObj, s7) = postXuegongJson(
            active,
            "/zhxy-xgzs/xg_qjgl/qjglxs/getQjgljl",
            """{"pageNum":1,"pageSize":20}""",
        )
        active = s7
        val leaveRecords = parseXuegongLeaves(leaveObj.get("module"))

        val updatedSession = active.copy(
            verifiedAtMillis = System.currentTimeMillis(),
            userDisplayName = profile?.name ?: active.userDisplayName,
        )
        return XuegongSnapshot(
            profile = profile,
            unreadCount = unreadCount,
            todos = todos,
            applications = applications,
            scholarships = scholarships,
            honors = honors,
            leaveRecords = leaveRecords,
        ) to updatedSession
    }

    private fun postXuegongJson(
        session: AffairsDomainSession,
        path: String,
        jsonBody: String,
    ): Pair<JsonObject, AffairsDomainSession> {
        val base = resolveBaseUrl(session)
        val resp = send(
            service = AffairsServiceKind.XUEGONG,
            request = HttpRequest.newBuilder()
                .uri(URI.create("$base$path"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Origin", base)
                .header("Referer", "$base/xs/mh")
                .header("Cookie", sanitizeAndFormatCookies(session.cookies))
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build(),
        )
        val root = parseJsonObjectResponse(AffairsServiceKind.XUEGONG, resp)
        val isSuccess = root.boolean("isSuccess")
        val msg = root.string("msg").orEmpty()
        if (isSuccess == false) {
            if (isAuthFailureMessage(msg)) {
                throw AffairsException.SessionExpired(
                    AffairsServiceKind.XUEGONG,
                    msg.ifBlank { "学工系统会话已过期，请重新登录" },
                )
            }
            throw AffairsException.Protocol(
                AffairsServiceKind.XUEGONG,
                msg.ifBlank { "学工接口调用失败" },
            )
        }
        return root to mergeRotatedCookies(session, base, resp.rotatedCookies)
    }

    // ========================================================================
    // 深圳一站式服务大厅（https://i.hitsz.edu.cn/service）
    // ========================================================================

    fun fetchIhitszSnapshot(
        session: AffairsDomainSession,
        catalogQuery: String = "",
        catalogPageNo: Int = 1,
    ): Pair<IhitszSnapshot, AffairsDomainSession> {
        var active = normalizeSession(session, AffairsServiceKind.IHITSZ)

        val (needObj, s1) = getIhitszJson(active, "/service/a/person/task/need?pageNo=1")
        active = s1
        val needTasks = parseIhitszTaskPage(needObj)

        val (doneObj, s2) = getIhitszJson(active, "/service/a/person/task/done?pageNo=1")
        active = s2
        val doneTasks = parseIhitszTaskPage(doneObj)

        val (myObj, s3) = getIhitszJson(active, "/service/a/person/mytask?pageNo=1")
        active = s3
        val myTasks = parseIhitszTaskPage(myObj)

        val (recObj, s4) = postIhitszForm(active, "/service/a/person/recommend", "")
        active = s4
        val recommended = parseIhitszServiceList(recObj.get("content"), active.baseUrl)

        val (catPage, s5) = fetchIhitszCatalog(active, query = catalogQuery, pageNo = catalogPageNo)
        active = s5

        val updatedSession = active.copy(verifiedAtMillis = System.currentTimeMillis())
        return IhitszSnapshot(
            needTasks = needTasks,
            doneTasks = doneTasks,
            myTasks = myTasks,
            recommendedServices = recommended,
            catalogPage = catPage,
            catalogQuery = catalogQuery.trim(),
        ) to updatedSession
    }

    fun fetchIhitszCatalog(
        session: AffairsDomainSession,
        query: String = "",
        pageNo: Int = 1,
        pageSize: Int = 50,
    ): Pair<IhitszPage<IhitszServiceItem>, AffairsDomainSession> {
        val active = normalizeSession(session, AffairsServiceKind.IHITSZ)
        val safePage = pageNo.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 200)
        val cleanQuery = query.trim()
        val formBody = buildString {
            append("pageNo=").append(safePage)
            append("&pageSize=").append(safeSize)
            if (cleanQuery.isNotEmpty()) {
                append("&serviceName=").append(urlEncode(cleanQuery))
            }
        }
        val (root, updated) = postIhitszForm(active, "/service/a/service/center/list", formBody)
        val contentObj = root.getAsJsonObjectOrNull("content")
        val items = parseIhitszServiceList(contentObj?.get("list") ?: root.get("content"), updated.baseUrl)
        val count = contentObj?.int("count") ?: items.size
        val respPageNo = contentObj?.int("pageNo") ?: safePage
        val respPageSize = contentObj?.int("pageSize") ?: safeSize
        val totalPages = contentObj?.int("tpage")
            ?: if (respPageSize > 0) ((count + respPageSize - 1) / respPageSize).coerceAtLeast(1) else 1
        return IhitszPage(
            count = count,
            pageNo = respPageNo,
            pageSize = respPageSize,
            totalPages = totalPages,
            items = items,
        ) to updated
    }

    private fun getIhitszJson(
        session: AffairsDomainSession,
        pathAndQuery: String,
    ): Pair<JsonObject, AffairsDomainSession> {
        val base = resolveBaseUrl(session)
        val resp = send(
            service = AffairsServiceKind.IHITSZ,
            request = HttpRequest.newBuilder()
                .uri(URI.create("$base$pathAndQuery"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "$base/service/a/index")
                .header("Cookie", sanitizeAndFormatCookies(session.cookies))
                .GET()
                .build(),
        )
        return parseIhitszEnvelope(resp, session, base)
    }

    private fun postIhitszForm(
        session: AffairsDomainSession,
        path: String,
        formBody: String,
    ): Pair<JsonObject, AffairsDomainSession> {
        val base = resolveBaseUrl(session)
        val resp = send(
            service = AffairsServiceKind.IHITSZ,
            request = HttpRequest.newBuilder()
                .uri(URI.create("$base$path"))
                .timeout(requestTimeout)
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Origin", base)
                .header("Referer", "$base/service/a/index")
                .header("Cookie", sanitizeAndFormatCookies(session.cookies))
                .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
                .build(),
        )
        return parseIhitszEnvelope(resp, session, base)
    }

    private fun parseIhitszEnvelope(
        resp: RawResponse,
        session: AffairsDomainSession,
        base: String,
    ): Pair<JsonObject, AffairsDomainSession> {
        val root = parseJsonObjectResponse(AffairsServiceKind.IHITSZ, resp)
        val code = root.string("code")?.trim()
        val msg = root.string("msg").orEmpty()
        if (code == "401" || code == "403" || isAuthFailureMessage(msg)) {
            throw AffairsException.SessionExpired(
                AffairsServiceKind.IHITSZ,
                msg.ifBlank { "一站式服务大厅会话已过期，请重新登录" },
            )
        }
        if (code != null && code != "0" && code != "200") {
            throw AffairsException.Protocol(
                AffairsServiceKind.IHITSZ,
                msg.ifBlank { "一站式接口返回错误码 $code" },
            )
        }
        return root to mergeRotatedCookies(session, base, resp.rotatedCookies)
    }

    // ========================================================================
    // 校本部 / 联动网上办事大厅（https://fuwu.hit.edu.cn）
    // ========================================================================

    fun fetchFuwuSnapshot(session: AffairsDomainSession): Pair<FuwuSnapshot, AffairsDomainSession> {
        var active = normalizeSession(session, AffairsServiceKind.FUWU_HIT)

        val (baseInfoObj, s1) = getFuwuJson(active, "/site/user/baseinfo")
        active = s1
        val userInfo = parseFuwuUserInfo(baseInfoObj.getAsJsonObjectOrNull("d"))

        val (sessObj, s2) = getFuwuJson(active, "/site/session/list?status=&p=1")
        active = s2
        val (sessions, sessionTotal, runningCount) = parseFuwuSessions(sessObj.get("d"))

        val (taskObj, s3) = getFuwuJson(active, "/site/task/list?task_type=1&query_type=1&p=1")
        active = s3
        val (tasks, taskTotal) = parseFuwuTasks(taskObj.get("d"))

        val (msgObj, s4) = getFuwuJson(active, "/site/message/list?page=1&pageSize=10")
        active = s4
        val (messages, msgTotal) = parseFuwuMessages(msgObj.get("d"))

        val updatedSession = active.copy(
            verifiedAtMillis = System.currentTimeMillis(),
            userDisplayName = userInfo?.name ?: active.userDisplayName,
        )
        return FuwuSnapshot(
            userInfo = userInfo,
            sessions = sessions,
            sessionTotal = sessionTotal,
            runningCount = runningCount,
            tasks = tasks,
            taskTotal = taskTotal,
            messages = messages,
            messageTotal = msgTotal,
        ) to updatedSession
    }

    private fun getFuwuJson(
        session: AffairsDomainSession,
        pathAndQuery: String,
    ): Pair<JsonObject, AffairsDomainSession> {
        val base = resolveBaseUrl(session)
        val builder = HttpRequest.newBuilder()
            .uri(URI.create("$base$pathAndQuery"))
            .timeout(requestTimeout)
            .header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$base/fe/taskCenter/matterApplication")
            .header("Cookie", sanitizeAndFormatCookies(session.cookies))
        session.signKey?.trim()?.takeIf { it.isNotEmpty() }?.let { key ->
            builder.header("sign-key", key)
        }
        val resp = send(AffairsServiceKind.FUWU_HIT, builder.GET().build())
        val root = parseJsonObjectResponse(AffairsServiceKind.FUWU_HIT, resp)
        val errCode = root.string("e")?.trim().orEmpty()
        val msg = root.string("m").orEmpty()
        if (errCode == "401" || errCode == "403" || isAuthFailureMessage(errCode) || isAuthFailureMessage(msg)) {
            throw AffairsException.SessionExpired(
                AffairsServiceKind.FUWU_HIT,
                msg.ifBlank { "校本部联动办事大厅会话已过期，请重新登录" },
            )
        }
        if (errCode.isNotEmpty() && errCode != "0") {
            throw AffairsException.Protocol(
                AffairsServiceKind.FUWU_HIT,
                msg.ifBlank { "校本部接口返回错误 ($errCode)" },
            )
        }
        return root to mergeRotatedCookies(session, base, resp.rotatedCookies)
    }

    // ========================================================================
    // 响应解析辅助
    // ========================================================================

    private fun parseXuegongProfile(obj: JsonObject?): XuegongProfile? {
        if (obj == null) return null
        return XuegongProfile(
            userId = obj.string("YHID") ?: obj.string("yhid"),
            name = obj.string("XM") ?: obj.string("xm"),
            gender = obj.string("XB") ?: obj.string("xb"),
            collegeCode = obj.string("XYDM") ?: obj.string("xydm"),
            collegeName = obj.string("XYMC") ?: obj.string("xymc"),
            grade = obj.string("NJ") ?: obj.string("nj"),
            studentType = obj.string("XSLB") ?: obj.string("xslb"),
            counselorName = obj.string("FDYXM") ?: obj.string("fdyxm"),
            isResident = obj.string("SFZYZ") ?: obj.string("sfzyz"),
        )
    }

    private fun parseXuegongTodos(moduleElem: JsonElement?): List<XuegongTodoItem> {
        val arr = extractArray(moduleElem) ?: return emptyList()
        return arr.mapIndexedNotNull { idx, elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val title = row.string("bt")
                ?: row.string("title")
                ?: row.string("dbmc")
                ?: row.string("rwmc")
                ?: row.string("sqmc")
                ?: row.string("mc")
                ?: return@mapIndexedNotNull null
            XuegongTodoItem(
                id = row.string("id") ?: row.string("slid") ?: "xg-todo-$idx",
                title = title,
                type = row.string("sqlx") ?: row.string("bdmc") ?: row.string("lx").orEmpty(),
                status = row.string("clzt") ?: row.string("dqhj") ?: row.string("status") ?: "待办理",
                time = row.string("cjsj") ?: row.string("sqsj") ?: row.string("time").orEmpty(),
                url = row.string("url"),
            )
        }
    }

    private fun parseXuegongApplications(moduleElem: JsonElement?): List<XuegongApplicationItem> {
        val arr = extractArray(moduleElem) ?: return emptyList()
        return arr.mapIndexedNotNull { idx, elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val title = row.string("sqmc") ?: row.string("title") ?: row.string("bt") ?: "未命名申请"
            val hjhslh = row.getAsJsonObjectOrNull("hjhslh")
            val currentNum = hjhslh?.int("dqhj") ?: row.int("dqhj")
            val totalNum = hjhslh?.int("hjh") ?: hjhslh?.int("zhs")
            val dqhjStr = row.string("dqhj").orEmpty()
            val steps = parseApprovalSteps(row.get("jdmx"), currentNum, totalNum, dqhjStr)
            val stepLabel = when {
                currentNum != null && totalNum != null && totalNum > 0 -> "第 $currentNum / $totalNum 环节"
                dqhjStr.isNotBlank() -> "当前环节：$dqhjStr"
                else -> "审批流"
            }
            XuegongApplicationItem(
                id = row.string("slid") ?: row.string("id") ?: "xg-app-$idx",
                type = row.string("sqlx").orEmpty(),
                title = title,
                currentStepLabel = stepLabel,
                currentStepNum = currentNum,
                totalSteps = totalNum,
                steps = steps,
                url = row.string("url"),
            )
        }
    }

    private fun parseApprovalSteps(
        jdmxElem: JsonElement?,
        currentNum: Int?,
        totalNum: Int?,
        dqhjStr: String,
    ): List<XuegongApprovalStep> {
        val parsedArray = when {
            jdmxElem == null || jdmxElem.isJsonNull -> null
            jdmxElem.isJsonArray -> jdmxElem.asJsonArray
            jdmxElem.isJsonPrimitive && jdmxElem.asJsonPrimitive.isString -> {
                runCatching { JsonParser.parseString(jdmxElem.asString) }
                    .getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray
            }
            else -> null
        }
        if (parsedArray != null && parsedArray.size() > 0) {
            return parsedArray.mapIndexedNotNull { idx, elem ->
                val obj = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
                val name = obj.string("hjmc")
                    ?: obj.string("jdmc")
                    ?: obj.string("name")
                    ?: obj.string("nodeName")
                    ?: "环节 ${idx + 1}"
                val statusStr = obj.string("clzt") ?: obj.string("shzt") ?: obj.string("status").orEmpty()
                val stepNum = idx + 1
                val state = when {
                    statusStr.contains("通过") || statusStr.contains("完成") || statusStr.equals("done", true) ->
                        ApprovalStepState.COMPLETED
                    statusStr.contains("当前") || statusStr.contains("审批中") || statusStr.contains("待") ||
                        (currentNum != null && stepNum == currentNum) ->
                        ApprovalStepState.CURRENT
                    currentNum != null && stepNum < currentNum -> ApprovalStepState.COMPLETED
                    else -> ApprovalStepState.UPCOMING
                }
                XuegongApprovalStep(
                    name = name,
                    state = state,
                    handler = obj.string("clrxm") ?: obj.string("shr") ?: obj.string("handler").orEmpty(),
                    time = obj.string("clsj") ?: obj.string("shsj") ?: obj.string("time").orEmpty(),
                    opinion = obj.string("clyj") ?: obj.string("shyj") ?: obj.string("opinion").orEmpty(),
                )
            }
        }
        val total = totalNum?.coerceIn(1, 12) ?: return emptyList()
        val cur = currentNum?.coerceIn(1, total) ?: 1
        return (1..total).map { step ->
            val state = when {
                step < cur -> ApprovalStepState.COMPLETED
                step == cur -> ApprovalStepState.CURRENT
                else -> ApprovalStepState.UPCOMING
            }
            val label = when {
                step == 1 -> "提交申请"
                step == cur && dqhjStr.isNotBlank() && dqhjStr.toIntOrNull() == null -> dqhjStr
                step == total -> "办结归档"
                else -> "审批环节 $step"
            }
            XuegongApprovalStep(name = label, state = state)
        }
    }

    private fun parseXuegongScholarships(moduleElem: JsonElement?): List<XuegongScholarshipItem> {
        val arr = extractArray(moduleElem) ?: return emptyList()
        return arr.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val name = row.string("jxjmc") ?: row.string("mc") ?: row.string("sqmc") ?: return@mapNotNull null
            XuegongScholarshipItem(
                year = row.string("ndmc") ?: row.string("xn").orEmpty(),
                name = name,
                level = row.string("djmc") ?: row.string("dj").orEmpty(),
                amount = row.string("je").orEmpty(),
                status = row.string("dqhj") ?: row.string("shzt") ?: row.string("clzt").orEmpty(),
            )
        }
    }

    private fun parseXuegongHonors(moduleElem: JsonElement?): List<XuegongHonorItem> {
        val arr = extractArray(moduleElem) ?: return emptyList()
        return arr.mapNotNull { elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapNotNull null
            val name = row.string("rychmc") ?: row.string("mc") ?: row.string("sqmc") ?: return@mapNotNull null
            XuegongHonorItem(
                year = row.string("ndmc") ?: row.string("xn").orEmpty(),
                name = name,
                level = row.string("djmc") ?: row.string("dj").orEmpty(),
                status = row.string("dqhj") ?: row.string("shzt") ?: row.string("clzt").orEmpty(),
            )
        }
    }

    private fun parseXuegongLeaves(moduleElem: JsonElement?): List<XuegongLeaveItem> {
        val arr = extractArray(moduleElem) ?: return emptyList()
        return arr.mapIndexedNotNull { idx, elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val title = row.string("bt") ?: row.string("bdmc") ?: row.string("qjsy") ?: return@mapIndexedNotNull null
            XuegongLeaveItem(
                id = row.string("id") ?: "xg-leave-$idx",
                title = title,
                formName = row.string("bdmc").orEmpty(),
                deptName = row.string("bmmc").orEmpty(),
                createdTime = row.string("cjsj").orEmpty(),
                status = row.string("clzt").orEmpty(),
                handler = row.string("clrxm").orEmpty(),
                opinion = row.string("clyj").orEmpty(),
            )
        }
    }

    private fun parseIhitszTaskPage(root: JsonObject): IhitszPage<IhitszTaskItem> {
        val content = root.getAsJsonObjectOrNull("content")
        val arr = content?.getAsJsonArrayOrNull("list") ?: extractArray(root.get("content")) ?: JsonArray()
        val items = arr.mapIndexedNotNull { idx, elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val title = row.string("title")
                ?: row.string("name")
                ?: row.string("serviceName")
                ?: row.string("appName")
                ?: row.string("subject")
                ?: "未命名事项"
            IhitszTaskItem(
                id = row.string("id") ?: row.string("taskId") ?: row.string("procInstId") ?: "ihitsz-task-$idx",
                title = title,
                status = row.string("status") ?: row.string("nodeName") ?: row.string("state").orEmpty(),
                createDate = row.string("createDate") ?: row.string("createTime") ?: row.string("applyTime").orEmpty(),
                appName = row.string("appName") ?: row.string("deptName").orEmpty(),
                url = row.string("url"),
            )
        }
        val count = content?.int("count") ?: items.size
        val pageNo = content?.int("pageNo") ?: 1
        val pageSize = content?.int("pageSize") ?: 10
        val totalPages = if (pageSize > 0) ((count + pageSize - 1) / pageSize).coerceAtLeast(1) else 1
        return IhitszPage(
            count = count,
            pageNo = pageNo,
            pageSize = pageSize,
            totalPages = totalPages,
            items = items,
        )
    }

    private fun parseIhitszServiceList(elem: JsonElement?, baseUrl: String): List<IhitszServiceItem> {
        val arr = extractArray(elem) ?: return emptyList()
        return arr.mapIndexedNotNull { idx, item ->
            val row = item.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val id = row.string("id") ?: row.string("serviceId") ?: "srv-$idx"
            val name = row.string("name") ?: row.string("serviceName") ?: return@mapIndexedNotNull null
            IhitszServiceItem(
                id = id,
                name = name,
                deptName = row.string("appName") ?: row.string("officeName").orEmpty(),
                way = row.string("way").orEmpty(),
                role = row.string("role").orEmpty(),
                evaluateScore = row.string("evaluateScore").orEmpty(),
                guideUrl = "$baseUrl/service/a/service/bszn?serviceId=${urlEncode(id)}",
            )
        }
    }

    private fun parseFuwuUserInfo(obj: JsonObject?): FuwuUserInfo? {
        if (obj == null) return null
        return FuwuUserInfo(
            uid = obj.string("uid"),
            username = obj.string("username"),
            number = obj.string("number"),
            name = obj.string("name"),
            departId = obj.string("depart_id"),
            departName = obj.string("depart_name"),
            identityType = obj.string("identity_type"),
        )
    }

    private fun parseFuwuSessions(dElem: JsonElement?): Triple<List<FuwuSessionItem>, Int, Int> {
        val dObj = dElem?.asJsonObjectOrNull()
        val arr = dObj?.getAsJsonArrayOrNull("list") ?: extractArray(dElem) ?: JsonArray()
        val items = arr.mapIndexedNotNull { idx, elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val appName = row.string("app_name") ?: row.string("title") ?: row.string("name") ?: "未命名申请"
            FuwuSessionItem(
                id = row.string("id") ?: "fuwu-sess-$idx",
                appName = appName,
                status = row.string("status").orEmpty(),
                createTime = row.string("create_time").orEmpty(),
                url = row.string("url"),
            )
        }
        val total = dObj?.int("total") ?: items.size
        val running = dObj?.int("running")
            ?: items.count { it.status.equals("running", ignoreCase = true) || it.status == "审批中" }
        return Triple(items, total, running)
    }

    private fun parseFuwuTasks(dElem: JsonElement?): Pair<List<FuwuTaskItem>, Int> {
        val dObj = dElem?.asJsonObjectOrNull()
        val arr = dObj?.getAsJsonArrayOrNull("list") ?: extractArray(dElem) ?: JsonArray()
        val items = arr.mapIndexedNotNull { idx, elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val title = row.string("title") ?: row.string("app_name") ?: row.string("name") ?: "未命名任务"
            FuwuTaskItem(
                id = row.string("id") ?: "fuwu-task-$idx",
                title = title,
                status = row.string("status").orEmpty(),
                createTime = row.string("create_time").orEmpty(),
                appName = row.string("app_name").orEmpty(),
                url = row.string("url"),
            )
        }
        val total = dObj?.int("total") ?: items.size
        return items to total
    }

    private fun parseFuwuMessages(dElem: JsonElement?): Pair<List<FuwuMessageItem>, Int> {
        val dObj = dElem?.asJsonObjectOrNull()
        val arr = dObj?.getAsJsonArrayOrNull("list") ?: extractArray(dElem) ?: JsonArray()
        val items = arr.mapIndexedNotNull { idx, elem ->
            val row = elem.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val title = row.string("title") ?: row.string("subject") ?: row.string("app_name") ?: "系统消息"
            FuwuMessageItem(
                id = row.string("id") ?: "fuwu-msg-$idx",
                title = title,
                content = row.string("content") ?: row.string("msg").orEmpty(),
                createTime = row.string("create_time") ?: row.string("createTime").orEmpty(),
                isRead = row.boolean("is_read") ?: (row.int("status") == 1),
            )
        }
        val total = dObj?.int("total") ?: items.size
        return items to total
    }

    // ========================================================================
    // HTTP 传输与统一过期判定
    // ========================================================================

    private data class RawResponse(
        val statusCode: Int,
        val location: String?,
        val body: String,
        val rotatedCookies: Map<String, String>,
    )

    private fun send(service: AffairsServiceKind, request: HttpRequest): RawResponse {
        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AffairsException.Network(service, "请求被取消", e)
        } catch (e: IOException) {
            throw AffairsException.Network(
                service,
                "无法连接${service.label}（请确认处于校园网或 VPN 环境）",
                e,
            )
        }
        return RawResponse(
            statusCode = response.statusCode(),
            location = response.headers().firstValue("Location").orElse(null),
            body = response.body().orEmpty(),
            rotatedCookies = parseSetCookieHeaders(response.headers().allValues("Set-Cookie")),
        )
    }

    private fun parseJsonObjectResponse(service: AffairsServiceKind, resp: RawResponse): JsonObject {
        if (resp.statusCode in REDIRECT_CODES) {
            val loc = resp.location.orEmpty()
            if (isCasOrLoginLocation(loc)) {
                throw AffairsException.SessionExpired(service, "${service.label}会话已过期（跳转至认证页），请重新登录")
            }
            throw AffairsException.SessionExpired(
                service,
                "${service.label}返回重定向（HTTP ${resp.statusCode}），需要重新认证",
            )
        }
        if (resp.statusCode in setOf(401, 403)) {
            throw AffairsException.SessionExpired(
                service,
                "${service.label}登录凭据已失效（HTTP ${resp.statusCode}），请重新登录",
            )
        }
        if (resp.statusCode !in 200..299) {
            throw AffairsException.Protocol(service, "${service.label}接口返回 HTTP ${resp.statusCode}")
        }
        val trimmed = resp.body.trim()
        if (trimmed.isEmpty()) {
            throw AffairsException.Protocol(service, "${service.label}接口返回空响应")
        }
        if (trimmed.startsWith("<")) {
            val lower = trimmed.lowercase()
            if ("authserver" in lower || "ids.hit.edu.cn" in lower || "cas" in lower || "login" in lower) {
                throw AffairsException.SessionExpired(service, "${service.label}返回登录页面，会话已过期")
            }
            if ("atrust" in lower) {
                throw AffairsException.Protocol(service, "请求被校园 VPN/aTrust 网关拦截，请先完成网关认证")
            }
            throw AffairsException.Protocol(service, "${service.label}接口返回了非 JSON 页面")
        }
        return try {
            JsonParser.parseString(trimmed).asJsonObject
        } catch (_: Throwable) {
            throw AffairsException.Protocol(service, "${service.label} JSON 解析失败")
        }
    }

    private fun normalizeSession(
        session: AffairsDomainSession,
        expectedService: AffairsServiceKind,
    ): AffairsDomainSession {
        require(session.service == expectedService) { "会话服务域不匹配" }
        val base = resolveBaseUrl(session)
        sanitizeAndFormatCookies(session.cookies)
        return session.copy(baseUrl = base)
    }

    private fun resolveBaseUrl(session: AffairsDomainSession): String {
        val raw = session.baseUrl.ifBlank { baseUrlOverrides[session.service] ?: session.service.defaultBaseUrl }
        return validateAllowedBaseUrl(raw, session.service, extraAllowedHosts)
    }

    private fun mergeRotatedCookies(
        session: AffairsDomainSession,
        base: String,
        rotated: Map<String, String>,
    ): AffairsDomainSession {
        if (rotated.isEmpty()) return session.copy(baseUrl = base)
        val merged = LinkedHashMap(session.cookies)
        merged.putAll(rotated)
        return session.copy(baseUrl = base, cookies = merged)
    }

    companion object {
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        fun validateAllowedBaseUrl(
            url: String,
            service: AffairsServiceKind,
            extraAllowedHosts: Set<String> = emptySet(),
        ): String {
            val clean = url.trim().trimEnd('/')
            val uri = runCatching { URI.create(clean) }.getOrElse {
                throw AffairsException.Protocol(service, "${service.label}地址格式无效")
            }
            val host = uri.host?.lowercase().orEmpty()
            val allowed = setOf(service.host) + extraAllowedHosts.map { it.trim().lowercase() }
            if (host !in allowed) {
                throw AffairsException.Protocol(service, "禁止访问白名单之外的主机：$host")
            }
            val scheme = uri.scheme?.lowercase().orEmpty()
            val loopbackAllowed = "127.0.0.1" in extraAllowedHosts || "localhost" in extraAllowedHosts
            if (loopbackAllowed) {
                require(scheme == "http" || scheme == "https") { "仅支持 http/https 协议" }
            } else {
                require(scheme == "https") { "${service.label}仅允许 HTTPS 协议" }
            }
            return clean
        }

        fun parseCookieInput(rawInput: String): Map<String, String> {
            val cleaned = rawInput.trim()
                .removePrefix("Cookie:")
                .removePrefix("cookie:")
                .trim()
            require(cleaned.isNotEmpty()) { "请输入有效 Cookie 字符串" }
            require(cleaned.none { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) {
                "Cookie 包含非法控制字符"
            }
            if (!cleaned.contains('=')) {
                return linkedMapOf("JSESSIONID" to cleaned)
            }
            val parsed = linkedMapOf<String, String>()
            for (part in cleaned.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty() && isSafeCookieToken(name) && isSafeCookieToken(value)) {
                    parsed[name] = value
                }
            }
            require(parsed.isNotEmpty()) { "未解析出有效的 Cookie 键值对" }
            return parsed
        }

        fun sanitizeAndFormatCookies(cookies: Map<String, String>): String {
            require(cookies.isNotEmpty()) { "Cookie 不能为空" }
            val parts = cookies.entries.mapNotNull { (k, v) ->
                val cleanK = k.trim()
                val cleanV = v.trim()
                if (cleanK.isEmpty() || cleanV.isEmpty()) return@mapNotNull null
                require(isSafeCookieToken(cleanK)) { "非法 Cookie 名称" }
                require(isSafeCookieToken(cleanV)) { "非法 Cookie 值" }
                "$cleanK=$cleanV"
            }
            require(parts.isNotEmpty()) { "Cookie 不能为空" }
            return parts.joinToString("; ")
        }

        fun parseSetCookieHeaders(headers: List<String>): Map<String, String> {
            val result = linkedMapOf<String, String>()
            for (raw in headers) {
                val pair = raw.substringBefore(';').trim()
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty() && isSafeCookieToken(name) && isSafeCookieToken(value)) {
                    result[name] = value
                }
            }
            return result
        }

        private fun isSafeCookieToken(token: String): Boolean =
            token.none { it.code < 0x20 || it.code == 0x7F || it == ';' }

        private fun isCasOrLoginLocation(location: String): Boolean {
            if (location.isBlank()) return false
            val lower = location.lowercase()
            return "authserver" in lower || "ids.hit.edu.cn" in lower || "/cas" in lower || "login" in lower
        }

        private fun isAuthFailureMessage(msg: String): Boolean {
            if (msg.isBlank()) return false
            return msg.contains("未登录") ||
                msg.contains("登录失效") ||
                msg.contains("登录超时") ||
                msg.contains("会话") && msg.contains("过期") ||
                msg.contains("请先登录") ||
                msg.contains("unauthorized", ignoreCase = true) ||
                msg.contains("unauthenticated", ignoreCase = true)
        }

        private fun urlEncode(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8)

        private fun extractArray(elem: JsonElement?): JsonArray? {
            if (elem == null || elem.isJsonNull) return null
            if (elem.isJsonArray) return elem.asJsonArray
            val obj = elem.asJsonObjectOrNull() ?: return null
            return obj.getAsJsonArrayOrNull("data")
                ?: obj.getAsJsonArrayOrNull("list")
                ?: obj.getAsJsonArrayOrNull("rows")
        }

        private fun JsonObject.string(key: String): String? =
            get(key)?.asStringOrNull()

        private fun JsonObject.int(key: String): Int? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isNumber -> runCatching { prim.asInt }.getOrNull()
                prim.isString -> prim.asString.trim().toIntOrNull()
                else -> null
            }
        }

        private fun JsonObject.boolean(key: String): Boolean? {
            val elem = get(key) ?: return null
            if (elem.isJsonNull || !elem.isJsonPrimitive) return null
            val prim = elem.asJsonPrimitive
            return when {
                prim.isBoolean -> prim.asBoolean
                prim.isString -> {
                    val s = prim.asString.trim()
                    s.equals("true", ignoreCase = true) || s == "1"
                }
                prim.isNumber -> prim.asInt != 0
                else -> null
            }
        }

        private fun JsonObject.getAsJsonObjectOrNull(key: String): JsonObject? =
            get(key)?.asJsonObjectOrNull()

        private fun JsonObject.getAsJsonArrayOrNull(key: String): JsonArray? {
            val elem = get(key) ?: return null
            return if (elem.isJsonArray) elem.asJsonArray else null
        }

        private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
            if (isJsonObject) asJsonObject else null

        private fun JsonElement.asStringOrNull(): String? {
            if (isJsonNull || !isJsonPrimitive) return null
            val prim = asJsonPrimitive
            return when {
                prim.isString -> prim.asString
                prim.isNumber -> prim.asNumber.toString()
                prim.isBoolean -> prim.asBoolean.toString()
                else -> null
            }
        }
    }
}
