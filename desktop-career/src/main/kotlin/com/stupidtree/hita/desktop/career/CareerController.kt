package com.stupidtree.hita.desktop.career

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.kit.DesktopPluginScope
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

class CareerController(
    private val client: CareerClient,
    private val logger: DesktopLogger,
    private val onAgendaChanged: () -> Unit = {},
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = SHANGHAI_ZONE,
    private val executor: ExecutorService? = null,
    initialYearMonth: String = YearMonth.now(zone).format(YEAR_MONTH_FORMATTER),
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(CareerUiState) -> Unit>()
    private val scope: DesktopPluginScope? = if (executor == null) {
        DesktopPluginScope(name = "desktop-career", dispatcher = Dispatchers.IO, logger = logger)
    } else {
        null
    }

    @Volatile
    private var state: CareerUiState = CareerUiState(yearMonth = initialYearMonth)

    fun currentState(): CareerUiState = state

    fun addListener(listener: (CareerUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (CareerUiState) -> CareerUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        listeners.forEach { runCatching { it(next) } }
    }

    fun selectTab(tab: CareerTab) {
        updateState { it.copy(activeTab = tab, errorMessage = null, infoMessage = null) }
        when (tab) {
            CareerTab.TALKS -> if (state.talks.isEmpty() && !state.busy) refreshTalks()
            CareerTab.RECRUITMENTS -> if (state.recruitments.isEmpty() && !state.busy) refreshRecruitments()
            CareerTab.NOTICES -> if (state.notices.isEmpty() && !state.busy) refreshNotices()
            CareerTab.LECTURES -> if (state.lectures.isEmpty() && !state.busy) refreshLectures()
        }
    }

    fun updateSearchKeyword(keyword: String) {
        updateState { it.copy(searchKeyword = keyword) }
    }

    fun shiftMonth(deltaMonths: Long) {
        val base = runCatching { YearMonth.parse(state.yearMonth, YEAR_MONTH_FORMATTER) }
            .getOrDefault(YearMonth.now(zone))
        val target = base.plusMonths(deltaMonths).format(YEAR_MONTH_FORMATTER)
        refreshTalks(target)
    }

    fun refreshTalks(yearMonth: String = state.yearMonth) {
        runAsync("正在拉取 $yearMonth 专场宣讲会…") {
            val talks = client.fetchTalksByMonth(yearMonth)
                .sortedWith(compareBy<CampusTalk> { it.date }.thenBy { it.startTime.orEmpty() })
            val agendaCount = buildAgendaItems(talks, clockMillis()).size
            updateState {
                it.copy(
                    yearMonth = yearMonth,
                    talks = talks,
                    agendaSyncedCount = agendaCount,
                    infoMessage = "已加载 ${talks.size} 场宣讲会（未来 14 天内 $agendaCount 场已同步至「今日日程」）。",
                    errorMessage = null,
                )
            }
            runCatching { onAgendaChanged() }
        }
    }

    fun refreshRecruitments(jobType: String = state.jobType) {
        runAsync("正在拉取${if (jobType == "1") "实习/社招" else "校招"}岗位信息…") {
            val list = client.fetchRecruitments(jobType)
            updateState {
                it.copy(
                    jobType = if (jobType == "1") "1" else "0",
                    recruitments = list,
                    infoMessage = "已加载 ${list.size} 条公开招聘信息。",
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshNotices() {
        runAsync("正在拉取就业网通知公告…") {
            val list = client.fetchNotices()
            updateState {
                it.copy(
                    notices = list,
                    infoMessage = "已加载 ${list.size} 条就业通知。",
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshLectures() {
        runAsync("正在获取校区官网学术讲座预告…") {
            val list = client.fetchAcademicLectures()
            updateState {
                it.copy(
                    lectures = list,
                    infoMessage = "已加载 ${list.size} 条公开学术讲座。",
                    errorMessage = null,
                )
            }
        }
    }

    fun refreshActiveTab() {
        when (state.activeTab) {
            CareerTab.TALKS -> refreshTalks()
            CareerTab.RECRUITMENTS -> refreshRecruitments()
            CareerTab.NOTICES -> refreshNotices()
            CareerTab.LECTURES -> refreshLectures()
        }
    }

    fun openUrl(url: String, label: String) {
        browserOpener(url)
            .onSuccess { updateState { it.copy(infoMessage = "已在浏览器中打开$label。") } }
            .onFailure { err -> updateState { it.copy(errorMessage = "无法打开浏览器：${err.message}") } }
    }

    fun openJobPortal() = openUrl(client.jobPortalUrl(), "哈工大（深圳）就业网")
    fun openLecturesPortal() = openUrl(client.lecturesListUrl(), "学术讲座主页")

    fun agendaItems(): List<DesktopAgendaItem> = buildAgendaItems(state.talks, clockMillis())

    internal fun buildAgendaItems(talks: List<CampusTalk>, nowMillis: Long): List<DesktopAgendaItem> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val windowEnd = today.plusDays(14)
        return talks.mapNotNull { talk ->
            val talkDate = runCatching { LocalDate.parse(talk.date) }.getOrNull() ?: return@mapNotNull null
            if (talkDate.isBefore(today) || talkDate.isAfter(windowEnd)) return@mapNotNull null
            val startLocalTime = parseTimeOrDefault(talk.startTime, LocalTime.of(19, 0))
            val endLocalTime = parseTimeOrDefault(talk.endTime, startLocalTime.plusHours(2))
            val dueMillis = LocalDateTime.of(talkDate, startLocalTime).atZone(zone).toInstant().toEpochMilli()
            val endMillis = LocalDateTime.of(talkDate, endLocalTime).atZone(zone).toInstant().toEpochMilli()
            val status = when {
                nowMillis > endMillis -> DesktopAgendaStatus.DONE
                nowMillis >= dueMillis -> DesktopAgendaStatus.IN_PROGRESS
                else -> DesktopAgendaStatus.PENDING
            }
            val sub = listOfNotNull(talk.company.takeIf { it.isNotBlank() }, talk.venue, talk.timeRangeText)
                .joinToString(" · ")
            DesktopAgendaItem(
                id = "career.talk.${talk.id}",
                title = talk.title,
                subtitle = sub,
                dueMillis = dueMillis,
                sourceLabel = "宣讲会",
                status = status,
                actionUrl = client.jobPortalUrl(),
            )
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            listeners.clear()
            scope?.close()
            executor?.let { runCatching { it.shutdownNow() } }
        }
    }

    private fun runAsync(busyText: String, block: () -> Unit) {
        if (closed.get()) return
        updateState { it.copy(busy = true, busyMessage = busyText, errorMessage = null) }
        val task = {
            if (!closed.get()) {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    SafeLog.warn(logger, "desktop-career operation failed: ${t.javaClass.simpleName}", t)
                    updateState {
                        it.copy(
                            errorMessage = SafeLog.redactForLog(t.message)
                                .ifBlank { "请求失败（${t.javaClass.simpleName}）" },
                            infoMessage = null,
                        )
                    }
                } finally {
                    updateState { it.copy(busy = false, busyMessage = null) }
                }
            }
        }
        if (executor != null) {
            executor.execute(task)
        } else {
            scope?.launch { task() }
        }
    }

    companion object {
        val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
        val YEAR_MONTH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

        private fun parseTimeOrDefault(raw: String?, fallback: LocalTime): LocalTime {
            val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return fallback
            return runCatching { LocalTime.parse(cleaned) }.getOrNull() ?: fallback
        }

        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开浏览器" }
            desktop.browse(URI(url))
        }
    }
}
