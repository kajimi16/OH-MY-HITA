package com.stupidtree.hita.desktop.utsz

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import java.awt.Desktop
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class UtszLifeController(
    private val client: UtszLifeClient,
    private val sessionStore: UtszSessionStore,
    private val logger: DesktopLogger,
    private val webLoginService: DesktopWebLoginService? = null,
    private val writeConsentService: DesktopWriteConsentService? = null,
    private val yktdtBaseUrl: String = UtszLifeClient.DEFAULT_YKTDT_BASE_URL,
    private val yktwttBaseUrl: String = UtszLifeClient.DEFAULT_YKTWTT_BASE_URL,
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai"),
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "desktop-utsz-life-worker").apply { isDaemon = true }
    },
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(UtszUiState) -> Unit>()

    @Volatile
    private var currentSession: UtszSession = UtszSession(
        yktdtBaseUrl = yktdtBaseUrl,
        yktwttBaseUrl = yktwttBaseUrl,
    )

    @Volatile
    private var state: UtszUiState = UtszUiState(
        writeConsentAccepted = writeConsentService?.isAccepted() == true,
        writeConsentSummary = writeConsentService?.consentSummary() ?: DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
    )

    private val consentUnsubscribe: (() -> Unit)? = writeConsentService?.addListener { accepted ->
        updateState {
            it.copy(
                writeConsentAccepted = accepted,
                writeConsentSummary = writeConsentService.consentSummary(),
            )
        }
    }

    val webLoginAvailable: Boolean get() = webLoginService?.available == true
    val webLoginBrowserName: String? get() = webLoginService?.browserName

    init {
        restoreSavedState()
    }

    fun currentState(): UtszUiState = state

    fun addListener(listener: (UtszUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (UtszUiState) -> UtszUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        listeners.forEach { runCatching { it(next) } }
    }

    private fun restoreSavedState() {
        val savedPref = runCatching { sessionStore.loadRoomPreference() }.getOrDefault(UtszRoomPreference())
        val savedSession = runCatching { sessionStore.loadSession() }.getOrNull()
        if (savedSession != null) {
            currentSession = savedSession.copy(
                yktdtBaseUrl = yktdtBaseUrl,
                yktwttBaseUrl = yktwttBaseUrl,
            )
        }
        val restoredProfile = savedSession?.let { s ->
            if (!s.userName.isNullOrBlank() || !s.studentId.isNullOrBlank()) {
                UtszUserProfile(name = s.userName.orEmpty(), studentId = s.studentId.orEmpty())
            } else {
                null
            }
        }
        updateState {
            it.copy(
                roomPref = savedPref,
                synjonesConnected = savedSession?.hasSynjonesToken == true,
                sportsConnected = savedSession?.hasSportsSession == true,
                verifiedAtText = savedSession?.let { s -> formatTimestamp(s.verifiedAtMillis) },
                sportsVerifiedAtText = savedSession?.let { s -> formatTimestamp(s.sportsVerifiedAtMillis) },
                userProfile = restoredProfile,
                infoMessage = if (savedSession != null) {
                    "已恢复本地大学城会话与宿舍偏好。"
                } else {
                    null
                },
            )
        }
    }

    fun isWriteConsentAccepted(): Boolean = writeConsentService?.isAccepted() == true

    fun writeConsentSummary(): String =
        writeConsentService?.consentSummary() ?: DesktopWriteConsentService.RISK_DISCLAIMER_ZH

    fun acceptWriteConsent() {
        val service = writeConsentService
        if (service == null) {
            updateState { it.copy(errorMessage = "当前宿主未提供写操作风险协议服务") }
            return
        }
        service.accept()
        updateState {
            it.copy(
                writeConsentAccepted = service.isAccepted(),
                writeConsentSummary = service.consentSummary(),
                infoMessage = "已同意写操作风险协议，可打开预约二次确认弹窗。",
                errorMessage = null,
            )
        }
    }

    fun importSynjonesToken(rawToken: String) {
        val cleanToken = try {
            UtszLifeClient.normalizeSynjonesToken(rawToken)
        } catch (t: Throwable) {
            updateState { it.copy(errorMessage = t.message ?: "synjones-auth 令牌格式无效") }
            return
        }
        runAsync("正在验证 synjones-auth 令牌…") {
            val candidate = currentSession.copy(
                yktdtBaseUrl = yktdtBaseUrl,
                synjonesToken = cleanToken,
            )
            val cards = client.fetchCampusCards(candidate)
            val profile = runCatching { client.fetchUserProfile(candidate) }.getOrElse { err ->
                if (err is UtszLifeClient.UtszException.SessionExpired) throw err
                null
            }
            val now = System.currentTimeMillis()
            val saved = candidate.copy(
                verifiedAtMillis = now,
                userName = profile?.name?.takeIf { it.isNotBlank() } ?: cards.firstOrNull()?.name ?: candidate.userName,
                studentId = profile?.studentId?.takeIf { it.isNotBlank() } ?: candidate.studentId,
            )
            sessionStore.saveSession(saved)
            currentSession = saved
            updateState {
                it.copy(
                    synjonesConnected = true,
                    synjonesExpired = false,
                    verifiedAtText = formatTimestamp(now),
                    userProfile = profile ?: it.userProfile,
                    campusCards = cards,
                    infoMessage = "一卡通令牌验证成功（${cards.size} 张卡）。",
                    errorMessage = null,
                )
            }
        }
    }

    fun importYktwttCookie(
        rawCookie: String,
        consoleAppId: String = UtszLifeClient.DEFAULT_CONSOLE_APP_ID,
    ) {
        val parsedCookies = try {
            UtszLifeClient.parseCookieInput(rawCookie)
        } catch (t: Throwable) {
            updateState { it.copy(errorMessage = t.message ?: "yktwtt Cookie 格式无效") }
            return
        }
        val cleanAppId = consoleAppId.trim().ifBlank { UtszLifeClient.DEFAULT_CONSOLE_APP_ID }
        runAsync("正在验证大学城体育中心会话 Cookie…") {
            val candidate = currentSession.copy(
                yktwttBaseUrl = yktwttBaseUrl,
                yktwttCookies = parsedCookies,
                consoleAppId = cleanAppId,
            )
            verifyAndSaveSportsSession(candidate)
        }
    }

    fun openSportsWebLogin(consoleAppId: String = UtszLifeClient.DEFAULT_CONSOLE_APP_ID) {
        val service = webLoginService
        if (service == null || !service.available) {
            updateState {
                it.copy(errorMessage = "当前环境不可用浏览器弹窗，请按指南手动粘贴 yktwtt.utsz.edu.cn Cookie")
            }
            return
        }
        val cleanAppId = consoleAppId.trim().ifBlank { UtszLifeClient.DEFAULT_CONSOLE_APP_ID }
        runAsync("正在打开大学城体育中心 H5 登录窗…") {
            when (val result = service.login(buildSportsWebLoginRequest())) {
                is DesktopWebLoginResult.Completed -> {
                    val clean = result.cookies.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                    if (clean.isEmpty()) {
                        updateState {
                            it.copy(errorMessage = "独立登录窗未捕获到 yktwtt 会话 Cookie，请确认已在页面完成登录后重试或改用手动粘贴。")
                        }
                        return@runAsync
                    }
                    val candidate = currentSession.copy(
                        yktwttBaseUrl = yktwttBaseUrl,
                        yktwttCookies = UtszLifeClient.sanitizeCookieMap(clean),
                        consoleAppId = cleanAppId,
                    )
                    verifyAndSaveSportsSession(candidate)
                }
                DesktopWebLoginResult.Cancelled -> updateState { it.copy(infoMessage = "已取消体育中心登录。") }
                is DesktopWebLoginResult.Unavailable -> updateState {
                    it.copy(errorMessage = "桌面独立登录窗口不可用：${result.reason}")
                }
                is DesktopWebLoginResult.Failed -> updateState {
                    it.copy(errorMessage = "体育中心登录未完成：${result.reason}")
                }
            }
        }
    }

    private fun verifyAndSaveSportsSession(candidate: UtszSession) {
        val projects = client.fetchSportProjects(candidate, projectType = 1, page = 1, pageSize = 20)
        val orders = runCatching { client.fetchSportOrders(candidate) }.getOrElse { err ->
            if (err is UtszLifeClient.UtszException.SessionExpired) throw err
            emptyList()
        }
        val vips = runCatching { client.fetchVipCards(candidate) }.getOrElse { err ->
            if (err is UtszLifeClient.UtszException.SessionExpired) throw err
            emptyList()
        }
        val now = System.currentTimeMillis()
        val saved = candidate.copy(sportsVerifiedAtMillis = now)
        sessionStore.saveSession(saved)
        currentSession = saved
        val selectedProject = projects.firstOrNull { it.isOpen }?.id ?: projects.firstOrNull()?.id
        updateState {
            it.copy(
                sportsConnected = true,
                sportsExpired = false,
                sportsVerifiedAtText = formatTimestamp(now),
                sportProjects = projects,
                selectedProjectId = selectedProject,
                sportOrders = orders,
                vipCards = vips,
                infoMessage = "大学城体育中心已连接（${projects.size} 个场馆项目）。",
                errorMessage = null,
            )
        }
    }

    fun selectUtilityFeeItem(feeitemid: Int) {
        if (UtszUtilityFeeItem.fromId(feeitemid) == null) {
            updateState { it.copy(errorMessage = "不支持的水电费项目 ID：$feeitemid") }
            return
        }
        val nextPref = state.roomPref.copy(
            feeitemid = feeitemid,
            campus = "",
            campusName = "",
            building = "",
            buildingName = "",
            floor = "",
            floorName = "",
            room = "",
            roomName = "",
        )
        runCatching { sessionStore.saveRoomPreference(nextPref) }
        updateState {
            it.copy(
                roomPref = nextPref,
                level0Options = emptyList(),
                level1Options = emptyList(),
                level2Options = emptyList(),
                utilityBalance = null,
                errorMessage = null,
            )
        }
    }

    fun updateAndSaveRoomPreference(transform: (UtszRoomPreference) -> UtszRoomPreference) {
        val nextPref = transform(state.roomPref)
        runCatching { sessionStore.saveRoomPreference(nextPref) }
        updateState { it.copy(roomPref = nextPref) }
    }

    fun loadUtilityCascade(
        level: Int,
        campus: String = state.roomPref.campus,
        building: String = state.roomPref.building,
        floor: String = state.roomPref.floor,
    ) {
        val session = requireYktdtSession() ?: return
        val feeitemid = state.roomPref.feeitemid
        runAsync("正在拉取宿舍级联选项（level=$level）…") {
            val options = client.queryUtilityCascade(
                session = session,
                feeitemid = feeitemid,
                level = level,
                campus = campus,
                building = building,
                floor = floor,
            )
            updateState { prev ->
                when (level) {
                    0 -> prev.copy(level0Options = options, level1Options = emptyList(), level2Options = emptyList())
                    1 -> prev.copy(level1Options = options, level2Options = emptyList())
                    else -> prev.copy(level2Options = options)
                }.copy(
                    synjonesExpired = false,
                    infoMessage = "已加载 ${options.size} 个第 ${level + 1} 级选项。",
                    errorMessage = null,
                )
            }
        }
    }

    fun queryUtilityBalance(
        feeitemid: Int = state.roomPref.feeitemid,
        building: String = state.roomPref.building,
        floor: String = state.roomPref.floor,
        room: String = state.roomPref.room,
        campus: String = state.roomPref.campus,
    ) {
        val session = requireYktdtSession() ?: return
        val cleanRoom = room.trim()
        if (cleanRoom.isEmpty()) {
            updateState { it.copy(errorMessage = "请先填写或选择房间 ID（room）") }
            return
        }
        val nextPref = state.roomPref.copy(
            feeitemid = feeitemid,
            campus = campus.trim(),
            building = building.trim(),
            floor = floor.trim(),
            room = cleanRoom,
        )
        runCatching { sessionStore.saveRoomPreference(nextPref) }
        updateState { it.copy(roomPref = nextPref) }

        runAsync("正在查询宿舍水电余额与用量…") {
            val balance = client.queryUtilityBalance(
                session = session,
                feeitemid = feeitemid,
                building = nextPref.building,
                floor = nextPref.floor,
                room = nextPref.room,
                campus = nextPref.campus,
            )
            val savedWithRoomName = nextPref.copy(roomName = balance.roomName)
            runCatching { sessionStore.saveRoomPreference(savedWithRoomName) }
            updateState {
                it.copy(
                    synjonesExpired = false,
                    roomPref = savedWithRoomName,
                    utilityBalance = balance,
                    infoMessage = "${balance.roomName} 当前余额 ￥${balance.surplusCharge}",
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshCampusCardAndBills(
        current: Int = 1,
        size: Int = 10,
        month: String = currentMonthString(),
    ) {
        val session = requireYktdtSession() ?: return
        runAsync("正在同步校园卡余额、流水与月度消费…") {
            val cards = client.fetchCampusCards(session)
            val turnover = client.fetchTurnoverPage(session, current = current, size = size)
            val (timeFrom, timeTo) = monthBounds(month)
            val stats = runCatching {
                client.fetchMonthlyStats(session, month = month, timeFrom = timeFrom, timeTo = timeTo)
            }.getOrElse { err ->
                if (err is UtszLifeClient.UtszException.SessionExpired) throw err
                null
            }
            updateState {
                it.copy(
                    synjonesExpired = false,
                    campusCards = cards,
                    turnoverPage = turnover,
                    monthlyStats = stats ?: it.monthlyStats,
                    infoMessage = buildString {
                        val first = cards.firstOrNull()
                        if (first != null) {
                            append("主余额 ￥").append(first.dbBalanceYuan)
                            append("（").append(first.statusText).append("），")
                        }
                        append("流水共 ").append(turnover.total).append(" 条。")
                    },
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshSportsOverview(projectType: Int = 1) {
        val session = requireSportsSession() ?: return
        runAsync("正在刷新体育中心项目、订单与会员卡…") {
            val projects = client.fetchSportProjects(session, projectType = projectType, page = 1, pageSize = 20)
            val orders = runCatching { client.fetchSportOrders(session) }.getOrElse { err ->
                if (err is UtszLifeClient.UtszException.SessionExpired) throw err
                emptyList()
            }
            val vips = runCatching { client.fetchVipCards(session) }.getOrElse { err ->
                if (err is UtszLifeClient.UtszException.SessionExpired) throw err
                emptyList()
            }
            val targetProjectId = state.selectedProjectId?.takeIf { id -> projects.any { it.id == id } }
                ?: projects.firstOrNull { it.isOpen }?.id
                ?: projects.firstOrNull()?.id
            val calendar = if (targetProjectId != null) {
                client.fetchSportCalendar(session, targetProjectId)
            } else {
                emptyList()
            }
            val targetDate = state.selectedSliceDate?.takeIf { d -> calendar.any { it.sliceDate == d } }
                ?: calendar.firstOrNull { it.isBookable }?.sliceDate
                ?: calendar.firstOrNull()?.sliceDate
            val matrix = if (targetProjectId != null && targetDate != null) {
                client.fetchSportSlices(session, targetProjectId, targetDate)
            } else {
                null
            }
            updateState {
                it.copy(
                    sportsExpired = false,
                    sportProjects = projects,
                    selectedProjectId = targetProjectId,
                    sportCalendarDays = calendar,
                    selectedSliceDate = targetDate,
                    sliceMatrix = matrix,
                    sportOrders = orders,
                    vipCards = vips,
                    infoMessage = "体育中心已同步：${projects.size} 个项目，${matrix?.slices?.count { s -> s.isAvailable } ?: 0} 个可约时段。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectSportProject(projectId: String) {
        val session = requireSportsSession() ?: return
        runAsync("正在加载项目订场日历…") {
            val calendar = client.fetchSportCalendar(session, projectId)
            val targetDate = calendar.firstOrNull { it.isBookable }?.sliceDate
                ?: calendar.firstOrNull()?.sliceDate
            val matrix = if (targetDate != null) {
                client.fetchSportSlices(session, projectId, targetDate)
            } else {
                null
            }
            updateState {
                it.copy(
                    sportsExpired = false,
                    selectedProjectId = projectId,
                    sportCalendarDays = calendar,
                    selectedSliceDate = targetDate,
                    sliceMatrix = matrix,
                    infoMessage = "已加载 ${calendar.size} 天订场日历。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectSportDate(sliceDate: String, payType: String = "1", scene: String = "1") {
        val session = requireSportsSession() ?: return
        val projectId = state.selectedProjectId
        if (projectId.isNullOrBlank()) {
            updateState { it.copy(errorMessage = "请先选择运动项目") }
            return
        }
        runAsync("正在查询 $sliceDate 实时场地矩阵…") {
            val matrix = client.fetchSportSlices(session, projectId, sliceDate, payType, scene)
            val availableCount = matrix.slices.count { it.isAvailable }
            val bookedCount = matrix.slices.count { !it.isAvailable }
            updateState {
                it.copy(
                    sportsExpired = false,
                    selectedSliceDate = sliceDate,
                    sliceMatrix = matrix,
                    infoMessage = "$sliceDate：可约 $availableCount 场次（status=200），已占 $bookedCount 场次。",
                    errorMessage = null,
                )
            }
        }
    }

    fun confirmSportBooking(
        projectId: String,
        sliceDate: String,
        slice: UtszSportSlice,
    ) {
        val session = requireSportsSession() ?: return
        if (!ensureWriteConsent("提交大学城体育中心场地预约")) return
        if (!slice.isAvailable) {
            updateState {
                it.copy(errorMessage = "该时段不可预约（status=${slice.status}），仅 status=200 且有库存时段可预约。")
            }
            return
        }
        runAsync("正在处理场地预约确认…") {
            val result = client.submitSportBookingIfConfigured(
                session = session,
                projectId = projectId,
                sliceDate = sliceDate,
                slice = slice,
            )
            if (result.submittedRemote) {
                val refreshedMatrix = runCatching {
                    client.fetchSportSlices(session, projectId, sliceDate)
                }.getOrNull()
                val refreshedOrders = runCatching {
                    client.fetchSportOrders(session)
                }.getOrNull()
                updateState {
                    it.copy(
                        lastBookingResult = result,
                        sliceMatrix = refreshedMatrix ?: it.sliceMatrix,
                        sportOrders = refreshedOrders ?: it.sportOrders,
                        infoMessage = result.message,
                        errorMessage = null,
                    )
                }
            } else {
                browserOpener(UtszLifeClient.DEFAULT_SPORTS_H5_URL)
                    .onSuccess {
                        updateState {
                            it.copy(
                                lastBookingResult = result,
                                infoMessage = result.message,
                                errorMessage = null,
                            )
                        }
                    }
                    .onFailure { err ->
                        updateState {
                            it.copy(
                                lastBookingResult = result,
                                errorMessage = "已完成弹窗确认，但无法拉起系统浏览器（${err.javaClass.simpleName}）；请手动访问 ${UtszLifeClient.DEFAULT_SPORTS_H5_URL}",
                            )
                        }
                    }
            }
        }
    }

    fun openSportsH5InBrowser() {
        openExternalUrl(UtszLifeClient.DEFAULT_SPORTS_H5_URL, "大学城体育中心 H5")
    }

    fun openExternalUrl(url: String, label: String = "目标网页") {
        val clean = url.trim()
        val uri = runCatching { URI(clean) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        if (uri == null || (scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            updateState { it.copy(errorMessage = "拒绝打开非法链接地址") }
            return
        }
        browserOpener(clean)
            .onSuccess { updateState { it.copy(infoMessage = "已在系统浏览器中打开$label。", errorMessage = null) } }
            .onFailure { err -> updateState { it.copy(errorMessage = "无法打开浏览器：${err.javaClass.simpleName}") } }
    }

    fun clearSynjonesSession() {
        val updated = currentSession.copy(synjonesToken = null, verifiedAtMillis = 0L)
        currentSession = updated
        if (!updated.hasSportsSession) {
            runCatching { sessionStore.clearSession() }
        } else {
            runCatching { sessionStore.saveSession(updated) }
        }
        updateState {
            it.copy(
                synjonesConnected = false,
                synjonesExpired = false,
                verifiedAtText = null,
                userProfile = null,
                campusCards = emptyList(),
                turnoverPage = null,
                monthlyStats = null,
                utilityBalance = null,
                infoMessage = "已清除 synjones-auth 本地令牌。",
                errorMessage = null,
            )
        }
    }

    fun clearSportsSession() {
        val updated = currentSession.copy(yktwttCookies = emptyMap(), sportsVerifiedAtMillis = 0L)
        currentSession = updated
        if (!updated.hasSynjonesToken) {
            runCatching { sessionStore.clearSession() }
        } else {
            runCatching { sessionStore.saveSession(updated) }
        }
        updateState {
            it.copy(
                sportsConnected = false,
                sportsExpired = false,
                sportsVerifiedAtText = null,
                sportProjects = emptyList(),
                selectedProjectId = null,
                sportCalendarDays = emptyList(),
                selectedSliceDate = null,
                sliceMatrix = null,
                sportOrders = emptyList(),
                vipCards = emptyList(),
                lastBookingResult = null,
                infoMessage = "已清除体育中心本地 Cookie 会话。",
                errorMessage = null,
            )
        }
    }

    fun logoutAll() {
        currentSession = UtszSession(yktdtBaseUrl = yktdtBaseUrl, yktwttBaseUrl = yktwttBaseUrl)
        runCatching { sessionStore.clearSession() }
        updateState { prev ->
            UtszUiState(
                roomPref = prev.roomPref,
                writeConsentAccepted = prev.writeConsentAccepted,
                writeConsentSummary = prev.writeConsentSummary,
                infoMessage = "已清空全部本地令牌与会话（保留宿舍房间偏好）。",
            )
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { consentUnsubscribe?.invoke() }
            listeners.clear()
            runCatching { executor.shutdownNow() }
        }
    }

    private fun requireYktdtSession(): UtszSession? {
        val session = currentSession
        if (!session.hasSynjonesToken) {
            updateState { it.copy(errorMessage = "请先在「令牌与指南」中导入 synjones-auth 令牌") }
            return null
        }
        return session
    }

    private fun requireSportsSession(): UtszSession? {
        val session = currentSession
        if (!session.hasSportsSession) {
            updateState { it.copy(errorMessage = "请先在「令牌与指南」中导入或登录获取 yktwtt.utsz.edu.cn 会话 Cookie") }
            return null
        }
        return session
    }

    private fun ensureWriteConsent(actionName: String): Boolean {
        val accepted = writeConsentService?.isAccepted() == true
        updateState {
            it.copy(
                writeConsentAccepted = accepted,
                writeConsentSummary = writeConsentService?.consentSummary()
                    ?: DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
            )
        }
        if (!accepted) {
            updateState {
                it.copy(
                    errorMessage = "请先阅读并同意《写操作风险协议》后再执行「$actionName」，或点击「打开体育中心 H5」。",
                )
            }
            return false
        }
        return true
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        executor.execute {
            if (closed.get()) return@execute
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (expired: UtszLifeClient.UtszException.SessionExpired) {
                updateState { prev ->
                    when (expired.domain) {
                        UtszLifeClient.AuthDomain.YKTDT -> prev.copy(
                            synjonesExpired = true,
                            errorMessage = expired.message ?: "synjones-auth 令牌已失效，请重新导入",
                            infoMessage = null,
                        )
                        UtszLifeClient.AuthDomain.YKTWTT -> prev.copy(
                            sportsExpired = true,
                            errorMessage = expired.message ?: "体育中心会话已过期，请重新登录或更新 Cookie",
                            infoMessage = null,
                        )
                    }
                }
            } catch (t: Throwable) {
                SafeLog.warn(logger, "desktop-utsz-life operation failed: ${t.javaClass.simpleName}")
                updateState {
                    it.copy(
                        errorMessage = t.message ?: "请求失败（${t.javaClass.simpleName}）",
                        infoMessage = null,
                    )
                }
            } finally {
                updateState { it.copy(busy = false, busyMessage = null) }
            }
        }
    }

    private fun currentMonthString(): String =
        Instant.now().atZone(zone).format(MONTH_FORMATTER)

    private fun monthBounds(month: String): Pair<String?, String?> {
        val ym = runCatching { YearMonth.parse(month, MONTH_FORMATTER) }.getOrNull() ?: return null to null
        val start = ym.atDay(1).format(DateTimeFormatter.ISO_LOCAL_DATE)
        val end = minOf(ym.atEndOfMonth(), LocalDate.now(zone)).let {
            if (it.isBefore(ym.atDay(1))) ym.atEndOfMonth() else it
        }.format(DateTimeFormatter.ISO_LOCAL_DATE)
        return start to end
    }

    private fun formatTimestamp(millis: Long): String? {
        if (millis <= 0L) return null
        return Instant.ofEpochMilli(millis).atZone(zone).format(TIME_FORMATTER)
    }

    companion object {
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private val MONTH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

        fun buildSportsWebLoginRequest(): DesktopWebLoginRequest = DesktopWebLoginRequest(
            title = "大学城体育中心 · H5 登录获取 Cookie",
            entryUrl = UtszLifeClient.DEFAULT_SPORTS_H5_URL,
            targetHosts = setOf(UtszLifeClient.YKTWTT_HOST),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = setOf("/oauth/authorize", "login", "authserver", "/logout"),
            cookieDomains = setOf(UtszLifeClient.YKTWTT_HOST),
            requiredCookieNames = emptySet(),
            allowedCookieNames = emptySet(),
            preferSilentCasReuse = true,
        )

        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开浏览器" }
            desktop.browse(URI(url))
        }
    }
}
