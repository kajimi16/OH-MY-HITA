package com.stupidtree.hita.desktop.resources

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.kit.DesktopPluginScope
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

class ResourcesController(
    private val client: ResourcesClient,
    private val logger: DesktopLogger,
    private val browserOpener: (String) -> Result<Unit> = ::defaultOpenBrowser,
    private val clipboardCopier: (String) -> Result<Unit> = ::defaultCopyToClipboard,
    private val executor: ExecutorService? = null,
) {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(ResourcesUiState) -> Unit>()
    private val scope: DesktopPluginScope? = if (executor == null) {
        DesktopPluginScope(name = "desktop-resources", dispatcher = Dispatchers.IO, logger = logger)
    } else {
        null
    }

    @Volatile
    private var state: ResourcesUiState = ResourcesUiState()

    fun currentState(): ResourcesUiState = state

    fun addListener(listener: (ResourcesUiState) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    private fun updateState(transform: (ResourcesUiState) -> ResourcesUiState) {
        val next = synchronized(lock) {
            state = transform(state)
            state
        }
        listeners.forEach { runCatching { it(next) } }
    }

    fun selectTab(tab: ResourcesTab) {
        updateState { it.copy(activeTab = tab, errorMessage = null, infoMessage = null) }
        when (tab) {
            ResourcesTab.RAIN_CLASSROOM -> if (state.rainCourses.isEmpty() && !state.busy) {
                loadRainCatalog()
            }
            ResourcesTab.SOFTWARE -> if (state.softwareItems.isEmpty() && !state.busy) {
                loadSoftwareCatalog(state.selectedSoftwareCategory)
            }
            ResourcesTab.TEACHERS -> Unit
        }
    }

    fun searchTeachers(query: String) {
        val cleaned = query.trim()
        updateState { it.copy(teacherQuery = cleaned) }
        if (cleaned.isEmpty()) {
            updateState { it.copy(errorMessage = "请输入教师姓名（支持中英文逗号分隔多个）") }
            return
        }
        runAsync("正在检索教师主页…") {
            val found = client.searchTeachers(cleaned)
            val detail = found.firstOrNull()?.let { runCatching { client.fetchTeacherDetail(it) }.getOrNull() }
            updateState {
                it.copy(
                    teachers = found,
                    selectedTeacherDetail = detail,
                    infoMessage = if (found.isEmpty()) {
                        "未找到匹配「$cleaned」的教师主页，可尝试拼音检索页面。"
                    } else {
                        "共检索到 ${found.size} 位教师。"
                    },
                    errorMessage = null,
                )
            }
        }
    }

    fun selectTeacher(summary: TeacherSummary) {
        runAsync("正在读取「${summary.name}」主页详情…") {
            val detail = client.fetchTeacherDetail(summary)
            updateState {
                it.copy(
                    selectedTeacherDetail = detail,
                    infoMessage = "已加载 ${summary.name} 主页信息。",
                    errorMessage = null,
                )
            }
        }
    }

    fun loadRainCatalog(query: String = state.rainQuery, classifyId: Long? = state.selectedClassifyId) {
        runAsync("正在拉取深圳雨课堂公开课程目录…") {
            val classifies = state.rainClassifies.ifEmpty {
                runCatching { client.fetchRainClassifies() }.getOrDefault(emptyList())
            }
            val (count, courses) = client.searchRainCourses(query = query, classifyId = classifyId)
            updateState {
                it.copy(
                    rainQuery = query,
                    rainClassifies = classifies,
                    selectedClassifyId = classifyId,
                    rainCourses = courses,
                    rainTotalCount = count,
                    selectedRainDetail = null,
                    infoMessage = "已加载 ${courses.size} 门公开课程（全库共 $count 门）。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectRainCourse(course: RainCourseSummary) {
        val cid = course.classroomId ?: return
        runAsync("正在加载「${course.name}」课程详情…") {
            val detail = client.fetchRainCourseDetail(cid)
            updateState {
                it.copy(
                    selectedRainDetail = detail,
                    infoMessage = "已加载《${detail.name}》课程介绍。",
                    errorMessage = null,
                )
            }
        }
    }

    fun loadSoftwareCatalog(categoryId: Int?) {
        runAsync("正在获取哈工大正版软件目录…") {
            val items = client.fetchSoftwareCatalog(categoryId)
            updateState {
                it.copy(
                    selectedSoftwareCategory = categoryId,
                    softwareItems = items,
                    selectedSoftwareDetail = null,
                    infoMessage = "共加载 ${items.size} 款正版软件。",
                    errorMessage = null,
                )
            }
        }
    }

    fun selectSoftware(item: LicensedSoftwareItem) {
        runAsync("正在读取「${item.title}」版本与 MD5…") {
            val detail = client.fetchSoftwareDetail(item)
            updateState {
                it.copy(
                    selectedSoftwareDetail = detail,
                    infoMessage = "已解析 ${detail.versions.size} 个发行版本。",
                    errorMessage = null,
                )
            }
        }
    }

    fun openInBrowser(url: String, label: String) {
        browserOpener(url)
            .onSuccess { updateState { it.copy(infoMessage = "已在浏览器中打开$label。") } }
            .onFailure { err -> updateState { it.copy(errorMessage = "无法打开浏览器：${err.message}") } }
    }

    fun copyText(value: String, label: String) {
        clipboardCopier(value)
            .onSuccess { updateState { it.copy(infoMessage = "已复制$label。") } }
            .onFailure { err -> updateState { it.copy(errorMessage = "复制失败：${err.message}") } }
    }

    fun openTeacherProfile(summary: TeacherSummary) {
        openInBrowser(summary.profileUrl(ResourcesClient.TEACHER_BASE_URL), "${summary.name} 主页")
    }

    fun openPhoneticFallback() {
        openInBrowser(client.teacherSearchPageUrl(state.teacherQuery), "教师拼音检索页")
    }

    fun openRainCoursePage(course: RainCourseSummary) {
        openInBrowser(client.rainCourseUrl(course), course.name)
    }

    fun openSoftwareDetailPage(item: LicensedSoftwareItem) {
        openInBrowser(client.softwareDetailUrl(item), item.title)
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
                    SafeLog.warn(logger, "desktop-resources operation failed: ${t.javaClass.simpleName}", t)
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
        private fun defaultOpenBrowser(url: String): Result<Unit> = runCatching {
            require(Desktop.isDesktopSupported()) { "当前环境不支持 Desktop API" }
            val desktop = Desktop.getDesktop()
            require(desktop.isSupported(Desktop.Action.BROWSE)) { "当前系统不支持打开浏览器" }
            desktop.browse(URI(url))
        }

        private fun defaultCopyToClipboard(text: String): Result<Unit> = runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        }
    }
}
