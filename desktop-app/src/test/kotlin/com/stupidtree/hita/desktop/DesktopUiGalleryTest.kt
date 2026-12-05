package com.stupidtree.hita.desktop

import androidx.compose.material.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.host.ContributedAgendaItem
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

class DesktopUiGalleryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun rendersModernDesktopShellAndAllViewsAcrossLightAndDarkModes() {
        val galleryDir = File("build/ui-gallery").apply { mkdirs() }
        val pluginsDir = temp.newFolder("plugins")
        val host = DesktopPluginHost(pluginsDir, NoopLogger)
        val sampleJarPath = System.getProperty("samplePluginJar")?.let(::File)?.takeIf { it.isFile }
        if (sampleJarPath != null) {
            runCatching { installLocalJar(host, pluginsDir, sampleJarPath) }
        }

        val today = LocalDate.now(zone)
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val semesterStart = monday.minusWeeks(13)
        val todayNoon = at(today, 10, 20)

        val events = buildList {
            // Today's courses (finished, ongoing right now, upcoming afternoon)
            add(course("c-today-1", "高等数学（上）", at(today, 8, 0), at(today, 9, 45), 1, 2, "T2-301", "张教授"))
            add(course("c-today-2", "操作系统原理与实验", at(today, 10, 0), at(today, 11, 45), 3, 2, "T3-402", "李老师"))
            add(course("c-today-3", "计算机网络", at(today, 14, 0), at(today, 15, 45), 5, 2, "T2-105", "王教授"))

            // Additional weekly courses so the timetable grid is richly populated
            val d0 = monday
            val d1 = monday.plusDays(1)
            val d2 = monday.plusDays(2)
            val d3 = monday.plusDays(3)
            val d4 = monday.plusDays(4)
            add(course("c-w-1", "数据结构与算法", at(d0, 8, 0), at(d0, 9, 45), 1, 2, "A101", "周老师"))
            add(course("c-w-2", "离散数学", at(d0, 14, 0), at(d0, 15, 45), 5, 2, "B204", "陈老师"))
            add(course("c-w-3", "线性代数", at(d1, 10, 0), at(d1, 11, 45), 3, 2, "T3-201", "赵教授"))
            add(course("c-w-4", "概率论与数理统计", at(d1, 16, 0), at(d1, 17, 45), 7, 2, "L102", "孙教授"))
            add(course("c-w-5", "大学英语（进阶）", at(d2, 8, 0), at(d2, 9, 45), 1, 2, "H203", "林老师"))
            add(course("c-w-6", "软件工程导论", at(d3, 10, 0), at(d3, 11, 45), 3, 2, "T4-502", "吴老师"))
            add(course("c-w-7", "人工智能基础", at(d4, 14, 0), at(d4, 15, 45), 5, 2, "K301", "郑教授"))
            add(course("c-w-8", "学术写作与表达", at(d4, 19, 0), at(d4, 20, 45), 9, 2, "B102", "刘老师"))
        }.distinctBy { "${it.from}-${it.name}" }

        val bundle = TimetableBundle(
            snapshot = TimetableSnapshotDto(
                schemaVersion = 1,
                timetables = listOf(
                    TimetableDto(
                        id = "tt-2026-fall",
                        name = "2026 秋季学期 · 计算机学院主课表",
                        startTime = semesterStart.atStartOfDay(zone).toInstant().toEpochMilli(),
                        endTime = monday.plusWeeks(6).atStartOfDay(zone).toInstant().toEpochMilli(),
                        periods = TimetableDefaults.periods(),
                    ),
                ),
            ),
            events = events,
        )

        val agenda = listOf(
            ContributedAgendaItem(
                pluginId = "com.stupidtree.hita.desktop.homework",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-1",
                    title = "OS Lab 3：物理页帧分配与缺页中断",
                    subtitle = "提交源码压缩包与实验报告 PDF 到 Grader",
                    dueMillis = at(today, 23, 59),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.IN_PROGRESS,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.stupidtree.hita.desktop.homework",
                providerId = "geniusta.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-2",
                    title = "网络抓包分析与 TCP 拥塞控制",
                    subtitle = "完成 Wireshark 分析题第 1–4 问",
                    dueMillis = at(today.plusDays(2), 18, 0),
                    sourceLabel = "GeniusTA",
                    status = DesktopAgendaStatus.PENDING,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.stupidtree.hita.desktop.homework",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-3",
                    title = "线性代数第五章在线测验",
                    dueMillis = at(today, 8, 30),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.PENDING,
                ),
            ),
        )

        try {
            // 1. Render Today Dashboard (Light & Dark) + Timetable (Light & Dark) + Plugins (Light)
            val shellScreens = listOf(
                Triple("after_today_light.png", DesktopThemeMode.LIGHT, DesktopConfig.TAB_TODAY),
                Triple("after_today_dark.png", DesktopThemeMode.DARK, DesktopConfig.TAB_TODAY),
                Triple("after_timetable_light.png", DesktopThemeMode.LIGHT, DesktopConfig.TAB_TIMETABLE),
                Triple("after_timetable_dark.png", DesktopThemeMode.DARK, DesktopConfig.TAB_TIMETABLE),
                Triple("after_plugins_light.png", DesktopThemeMode.LIGHT, DesktopConfig.TAB_PLUGINS),
            )
            for ((fileName, mode, tabIndex) in shellScreens) {
                val out = File(galleryDir, fileName)
                renderPng(width = 1120, height = 720, outFile = out) {
                    DesktopTheme(mode) {
                        val snackbar = remember { SnackbarHostState() }
                        Shell(
                            host = host,
                            pluginsDir = pluginsDir,
                            timetable = bundle,
                            activeTimetableId = "tt-2026-fall",
                            onActiveTimetableIdChanged = {},
                            store = null,
                            revision = 1,
                            agendaRevision = 1,
                            startupErrors = emptyList(),
                            snackbar = snackbar,
                            selectedTab = tabIndex,
                            selectedPanelId = null,
                            themeMode = mode,
                            onTabSelected = {},
                            onPanelSelected = {},
                            onThemeModeChanged = {},
                            trayAvailable = true,
                            closeToTray = true,
                            reminderEnabled = true,
                            reminderLeadMinutes = 10,
                            nextCourse = "操作系统原理与实验 · 进行中",
                            onCloseToTrayChanged = {},
                            onReminderEnabledChanged = {},
                            onReminderLeadChanged = {},
                            onPluginsChanged = {},
                            onTimetableChanged = {},
                        )
                    }
                }
                assertTrue("$fileName must be rendered", out.isFile && out.length() > 10_000L)
            }

            // 2. Render Online Market App Store view
            val marketIndexJson = """
                {
                  "desktopPlugins": [
                    {
                      "schema": 2,
                      "id": "com.stupidtree.hita.desktop.eas.hitsz",
                      "type": "jar",
                      "name": "HITSZ 教务助手",
                      "version": "0.1.0",
                      "requiresApi": 2,
                      "entryClass": "com.stupidtree.hita.desktop.eas.hitsz.HitszEasDesktopPlugin",
                      "trustTier": "official",
                      "author": "OH-MY-HITA",
                      "description": "连接深圳教务系统：一键导入学期课表、空教室检索与教务会话管理。",
                      "url": "https://example.org/eas.jar",
                      "sha256": "${"a".repeat(64)}",
                      "size": 245760
                    },
                    {
                      "schema": 2,
                      "id": "com.stupidtree.hita.desktop.score",
                      "type": "jar",
                      "name": "成绩与 GPA 分析",
                      "version": "0.1.0",
                      "requiresApi": 2,
                      "entryClass": "com.stupidtree.hita.desktop.score.ScoreDesktopPlugin",
                      "trustTier": "official",
                      "author": "OH-MY-HITA",
                      "description": "自动汇总各学期成绩、学分加权均分与 GPA 分布走势，支持离线分析。",
                      "url": "https://example.org/score.jar",
                      "sha256": "${"b".repeat(64)}",
                      "size": 198400
                    },
                    {
                      "schema": 2,
                      "id": "com.stupidtree.hita.desktop.homework",
                      "type": "jar",
                      "name": "Grader & GeniusTA 待办",
                      "version": "0.1.0",
                      "requiresApi": 2,
                      "entryClass": "com.stupidtree.hita.desktop.homework.HomeworkDesktopPlugin",
                      "trustTier": "official",
                      "author": "OH-MY-HITA",
                      "description": "聚合课程实验与作业 DDL，直接推送至「今日日程」看板与置顶小窗。",
                      "url": "https://example.org/hw.jar",
                      "sha256": "${"c".repeat(64)}",
                      "size": 164200
                    },
                    {
                      "schema": 2,
                      "id": "com.stupidtree.hita.desktop.ai",
                      "type": "jar",
                      "name": "HITA AI 学习助手",
                      "version": "0.1.0",
                      "requiresApi": 2,
                      "entryClass": "com.stupidtree.hita.desktop.ai.AiDesktopPlugin",
                      "trustTier": "official",
                      "author": "OH-MY-HITA",
                      "description": "面向校园日程、课程资料与 DDL 规划的桌面 AI 对话面板。",
                      "url": "https://example.org/ai.jar",
                      "sha256": "${"d".repeat(64)}",
                      "size": 212000
                    }
                  ]
                }
            """.trimIndent()
            val marketIndex = DesktopMarketClient().parseIndex(marketIndexJson, DesktopConfig.DEFAULT_MARKET_INDEX_URL)
            val previews = DesktopMarketResolver(DESKTOP_API_VERSION).previewAll(marketIndex, host.installedInfo())
            val marketOut = File(galleryDir, "after_market_light.png")
            renderPng(width = 1120, height = 720, outFile = marketOut) {
                DesktopTheme(DesktopThemeMode.LIGHT) {
                    DesktopMarketContent(
                        state = DesktopMarketUiState(index = marketIndex),
                        previews = previews,
                        isCustomSource = false,
                        onUrlInputChanged = {},
                        onRefresh = {},
                        onResetDefault = {},
                        onPickLocalIndex = {},
                        onSwitchToInstalled = {},
                        onRequestInstall = {},
                    )
                }
            }
            assertTrue(marketOut.isFile && marketOut.length() > 10_000L)

            // 3. Render Compact Pin Floating Widget (380x560)
            val compactOut = File(galleryDir, "after_compact_pin.png")
            renderPng(width = 380, height = 560, outFile = compactOut) {
                DesktopTheme(DesktopThemeMode.LIGHT) {
                    val snackbar = remember { SnackbarHostState() }
                    Shell(
                        host = host,
                        pluginsDir = pluginsDir,
                        timetable = bundle,
                        activeTimetableId = "tt-2026-fall",
                        onActiveTimetableIdChanged = {},
                        store = null,
                        revision = 1,
                        agendaRevision = 1,
                        startupErrors = emptyList(),
                        snackbar = snackbar,
                        selectedTab = DesktopConfig.TAB_TODAY,
                        selectedPanelId = null,
                        themeMode = DesktopThemeMode.LIGHT,
                        onTabSelected = {},
                        onPanelSelected = {},
                        onThemeModeChanged = {},
                        trayAvailable = true,
                        closeToTray = false,
                        reminderEnabled = true,
                        reminderLeadMinutes = 10,
                        nextCourse = "操作系统原理与实验 · 进行中",
                        onCloseToTrayChanged = {},
                        onReminderEnabledChanged = {},
                        onReminderLeadChanged = {},
                        alwaysOnTop = true,
                        compactPinMode = true,
                        onPluginsChanged = {},
                        onTimetableChanged = {},
                    )
                }
            }
            assertTrue(compactOut.isFile && compactOut.length() > 5_000L)

            // Also render Today Dashboard standalone populated with TodayAgendaPage at now=todayNoon
            val todayPopulatedOut = File(galleryDir, "after_today_populated_light.png")
            renderPng(width = 1120, height = 720, outFile = todayPopulatedOut) {
                DesktopTheme(DesktopThemeMode.LIGHT) {
                    TodayAgendaPage(
                        all = bundle,
                        preferredTimetableId = "tt-2026-fall",
                        contributedAgenda = agenda,
                        nowMillis = todayNoon,
                        onJumpToTimetable = {},
                        onJumpToPlugins = {},
                    )
                }
            }
            assertTrue(todayPopulatedOut.isFile && todayPopulatedOut.length() > 10_000L)
        } finally {
            host.close()
        }
    }

    private fun renderPng(
        width: Int,
        height: Int,
        outFile: File,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val scene = ImageComposeScene(width = width, height = height, content = content)
        try {
            val image = scene.render()
            val encoded = image.encodeToData() ?: error("Failed to encode PNG for ${outFile.name}")
            outFile.writeBytes(encoded.bytes)
        } finally {
            scene.close()
        }
    }

    private fun at(date: LocalDate, hour: Int, minute: Int): Long =
        ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, hour, minute, 0, 0, zone)
            .toInstant()
            .toEpochMilli()

    private fun course(
        id: String,
        name: String,
        from: Long,
        to: Long,
        fromNumber: Int,
        lastNumber: Int,
        place: String,
        teacher: String,
    ) = EventDto(
        id = id,
        type = "CLASS",
        name = name,
        place = place,
        teacher = teacher,
        subjectId = "sub-$id",
        timetableId = "tt-2026-fall",
        from = from,
        to = to,
        fromNumber = fromNumber,
        lastNumber = lastNumber,
    )

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
