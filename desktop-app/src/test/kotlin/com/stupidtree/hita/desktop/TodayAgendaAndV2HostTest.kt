package com.stupidtree.hita.desktop

import androidx.compose.material.Text
import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopPanelEntry
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportRequest
import com.stupidtree.hita.desktop.api.DesktopTimetableImporter
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.data.TimetableBundle
import com.stupidtree.hita.desktop.data.TimetableStore
import com.stupidtree.hita.desktop.host.ContributedAgendaItem
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.RegisteredDesktopPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneId
import java.time.ZonedDateTime

class TodayAgendaAndV2HostTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun todayAgendaFiltersChronologicallyClassifiesStatusesAndSortsPluginDdls() {
        val now = millis(2026, 12, 4, 10, 15)
        val yesterday = event("ev-prev", "昨日课程", millis(2026, 12, 3, 8, 30), millis(2026, 12, 3, 10, 0), 1, 2)
        val finished = event("ev-1", "高等数学", millis(2026, 12, 4, 8, 0), millis(2026, 12, 4, 9, 45), 1, 2)
        val ongoing = event("ev-2", "操作系统", millis(2026, 12, 4, 10, 0), millis(2026, 12, 4, 11, 45), 3, 2)
        val upcoming = event("ev-3", "计算机网络", millis(2026, 12, 4, 14, 0), millis(2026, 12, 4, 15, 45), 5, 2)
        val tomorrow = event("ev-next", "明日实验", millis(2026, 12, 5, 8, 30), millis(2026, 12, 5, 10, 0), 1, 2)

        val bundle = TimetableBundle(
            snapshot = TimetableSnapshotDto(
                schemaVersion = 1,
                timetables = listOf(
                    TimetableDto(
                        id = "tt-fall",
                        name = "2026秋",
                        startTime = millis(2026, 9, 1, 0, 0),
                        endTime = millis(2026, 12, 31, 23, 59),
                        periods = TimetableDefaults.periods(),
                    ),
                ),
            ),
            events = listOf(tomorrow, upcoming, yesterday, ongoing, finished),
        )

        val agenda = listOf(
            ContributedAgendaItem(
                pluginId = "com.example.grader",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-2",
                    title = "OS Lab 3",
                    subtitle = "提交源码压缩包",
                    dueMillis = millis(2026, 12, 4, 23, 59),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.PENDING,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.example.geniusta",
                providerId = "geniusta.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-1",
                    title = "网络实验预习",
                    dueMillis = millis(2026, 12, 4, 9, 0),
                    sourceLabel = "GeniusTA",
                    status = DesktopAgendaStatus.PENDING,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.example.grader",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-3",
                    title = "已完成测验",
                    dueMillis = millis(2026, 12, 4, 8, 0),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.DONE,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.example.grader",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-explicit-overdue",
                    title = "显式逾期作业",
                    dueMillis = millis(2026, 12, 4, 18, 0),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.OVERDUE,
                ),
            ),
        )

        val snapshot = buildTodayAgendaSnapshot(
            all = bundle,
            preferredTimetableId = "tt-fall",
            contributedAgenda = agenda,
            nowMillis = now,
            zone = zone,
        )

        assertEquals("2026年12月4日", snapshot.dateLabel)
        assertEquals("星期五", snapshot.weekdayLabel)
        assertEquals("2026秋", snapshot.timetableName)
        assertTrue(snapshot.weekLabel.startsWith("第 14 周"))
        assertEquals(listOf("ev-1", "ev-2", "ev-3"), snapshot.courses.map { it.event.id })
        assertEquals(
            listOf(TodayCourseStatus.FINISHED, TodayCourseStatus.ONGOING, TodayCourseStatus.UPCOMING),
            snapshot.courses.map { it.status },
        )
        assertEquals(listOf("已结束", "进行中", "即将开始"), snapshot.courses.map { it.statusLabel })
        assertNotNull(snapshot.highlight)
        assertTrue(snapshot.highlight!!.isOngoing)
        assertEquals("操作系统", snapshot.highlight!!.title)

        // 插件待办按截止时间升序；逾期未完成项（包括已过截止时间与显式 OVERDUE）不在今日日程展示，已完成保持 DONE。
        assertEquals(listOf("ddl-3", "ddl-2"), snapshot.agendaEntries.map { it.item.id })
        assertEquals(
            listOf(DesktopAgendaStatus.DONE, DesktopAgendaStatus.PENDING),
            snapshot.agendaEntries.map { it.effectiveStatus },
        )

        // 主视图优先级排序：24h 内紧急 -> 进行中 -> 待完成 -> 已完成。
        val fullViewOrder = prioritizeAgendaForFullView(snapshot.agendaEntries, now)
        assertEquals(listOf("ddl-2", "ddl-3"), fullViewOrder.map { it.item.id })
    }

    @Test
    fun todayAgendaHighlightFallsBackToNextCourseAndNullAfterAllFinished() {
        val course = event(
            id = "ev-1",
            name = "编译原理",
            from = millis(2026, 12, 4, 14, 0),
            to = millis(2026, 12, 4, 15, 45),
            fromNumber = 5,
            lastNumber = 2,
            timetableId = "tt-1",
        )
        val bundle = TimetableBundle(
            snapshot = TimetableSnapshotDto(
                timetables = listOf(
                    TimetableDto(
                        id = "tt-1",
                        name = "测试课表",
                        startTime = millis(2026, 12, 1, 0, 0),
                        endTime = millis(2026, 12, 20, 0, 0),
                        periods = TimetableDefaults.periods(),
                    ),
                ),
            ),
            events = listOf(course),
        )

        val before = buildTodayAgendaSnapshot(bundle, "tt-1", emptyList(), millis(2026, 12, 4, 13, 0), zone)
        assertNotNull(before.highlight)
        assertEquals("下一节", before.highlight!!.badge)
        assertEquals("编译原理", before.highlight!!.title)

        val after = buildTodayAgendaSnapshot(bundle, "tt-1", emptyList(), millis(2026, 12, 4, 17, 0), zone)
        assertNull(after.highlight)
    }

    @Test
    fun resolveInitialTabSupportsTodayAndBackwardsCompatTabs() {
        assertEquals(DesktopConfig.TAB_TODAY, resolveInitialTab("today", DesktopConfig.TAB_TIMETABLE))
        assertEquals(DesktopConfig.TAB_PLUGINS, resolveInitialTab("plugins", DesktopConfig.TAB_TODAY))
        assertEquals(DesktopConfig.TAB_TIMETABLE, resolveInitialTab("timetable", DesktopConfig.TAB_PLUGINS))
        assertEquals(DesktopConfig.TAB_TODAY, resolveInitialTab(null, DesktopConfig.TAB_TODAY))
        assertEquals(DesktopConfig.TAB_TIMETABLE, resolveInitialTab(null, 99))
    }

    @Test
    fun hostTimetableImporterPersistsAndRefreshesFromPluginService() {
        val dbFile = temp.newFile("timetable.db")
        val pluginsDir = temp.newFolder("plugins")
        val updatedBundles = mutableListOf<Pair<TimetableBundle, String?>>()

        TimetableStore(dbFile.toPath()).use { store ->
            val host = DesktopPluginHost(pluginsDir, NoopLogger)
            host.provideGlobal(
                DesktopTimetableImporter.KEY,
                HostDesktopTimetableImporter(store) { bundle, activeId ->
                    updatedBundles += bundle to activeId
                },
            )

            val easStubPlugin = object : DesktopPlugin {
                override val id = "com.example.eas.stub"
                override val requiresApi = 2
                override fun install(ctx: DesktopPluginContext) {
                    val importer = requireNotNull(ctx.service(DesktopTimetableImporter.KEY))
                    val req = DesktopTimetableImportRequest(
                        snapshot = TimetableSnapshotDto(
                            timetables = listOf(
                                TimetableDto(
                                    id = "eas-2026-fall",
                                    name = "2026秋季教务课表",
                                    startTime = millis(2026, 9, 1, 0, 0),
                                    endTime = millis(2026, 12, 31, 0, 0),
                                    periods = TimetableDefaults.periods(),
                                ),
                            ),
                        ),
                        events = listOf(
                            event(
                                id = "eas-ev-1",
                                name = "软件工程",
                                from = millis(2026, 12, 4, 10, 0),
                                to = millis(2026, 12, 4, 11, 45),
                                fromNumber = 3,
                                lastNumber = 2,
                                timetableId = "eas-2026-fall",
                            ),
                        ),
                        mode = DesktopTimetableImportMode.UPSERT,
                    )
                    val first = importer.importTimetable(req)
                    assertEquals("eas-2026-fall", first.timetableId)
                    assertEquals(1, first.addedEvents)
                    assertEquals(0, first.skippedDuplicates)

                    // 再次导入相同快照应幂等去重跳过。
                    val second = importer.importTimetable(req)
                    assertEquals(0, second.addedEvents)
                    assertEquals(1, second.skippedDuplicates)
                }
            }

            host.install(easStubPlugin)
            host.close()

            val persisted = store.load()
            assertEquals(listOf("eas-2026-fall"), persisted.snapshot.timetables.map { it.id })
            assertEquals(listOf("软件工程"), persisted.events.map { it.name })
            assertEquals(2, updatedBundles.size)
            assertEquals("eas-2026-fall", updatedBundles.last().second)
        }
    }

    @Test
    fun pluginPanelErrorBoundaryIsolatesThrowingPanelAndRendersHealthyPanelAndTodayThemes() {
        val healthyPanel = RegisteredDesktopPanel(
            pluginId = "com.example.healthy",
            pluginName = "Healthy Plugin",
            entry = DesktopPanelEntry("healthy.panel", "健康面板") {
                Text("Healthy panel content")
            },
        )
        val brokenPanel = RegisteredDesktopPanel(
            pluginId = "com.example.broken",
            pluginName = "Broken Plugin",
            entry = DesktopPanelEntry("broken.panel", "异常面板") {
                error("intentional plugin panel crash")
            },
        )

        // 验证健康面板、崩溃面板的错误边界、以及今日日程在浅色/深色主题下均可正常离屏渲染。
        var healthyError: Throwable? = null
        renderOffscreen {
            DesktopTheme(DesktopThemeMode.LIGHT) {
                PluginPanelErrorBoundary(panel = healthyPanel, onError = { healthyError = it })
            }
        }
        assertNull("healthy panel should not trigger error boundary", healthyError)

        var brokenError: Throwable? = null
        renderOffscreen {
            DesktopTheme(DesktopThemeMode.DARK) {
                PluginPanelErrorBoundary(panel = brokenPanel, onError = { brokenError = it })
            }
        }
        assertNotNull("broken panel error must be caught by boundary", brokenError)
        assertTrue(brokenError!!.message!!.contains("intentional plugin panel crash"))

        // 验证真实的 sample-desktop-plugin.jar 通过隔离类加载器渲染其 v2 Compose UI 面板且零报错。
        val sampleJarPath = requireNotNull(System.getProperty("samplePluginJar")) {
            "samplePluginJar system property is not set"
        }
        val jarHost = DesktopPluginHost(temp.newFolder("jar-ui-plugins"), NoopLogger)
        try {
            jarHost.installFromJar(java.io.File(sampleJarPath))
            val samplePanel = jarHost.panelEntries().single { it.entry.id == "sample.panel" }
            var jarPanelError: Throwable? = null
            renderOffscreen {
                DesktopTheme(DesktopThemeMode.LIGHT) {
                    PluginPanelErrorBoundary(panel = samplePanel, onError = { jarPanelError = it })
                }
            }
            assertNull(
                "sample-desktop-plugin.jar panel failed to render: ${jarPanelError?.stackTraceToString()}",
                jarPanelError,
            )
        } finally {
            jarHost.close()
        }

        for (mode in DesktopThemeMode.entries) {
            renderOffscreen {
                DesktopTheme(mode) {
                    TodayAgendaPage(
                        all = emptyTimetableBundle(),
                        preferredTimetableId = null,
                        contributedAgenda = emptyList(),
                        nowMillis = millis(2026, 12, 4, 10, 0),
                        onJumpToTimetable = {},
                        onJumpToPlugins = {},
                    )
                }
            }
        }
    }

    @Test
    fun compactPinWindowStateSavesAndRestoresNormalBoundsTabAndAlwaysOnTop() {
        val initialConfig = DesktopConfig(
            windowWidthDp = 1120,
            windowHeightDp = 740,
            lastTab = DesktopConfig.TAB_TIMETABLE,
            alwaysOnTop = false,
            compactPinMode = false,
        )
        val initial = DesktopWindowPinState.fromConfig(
            config = initialConfig,
            initialTab = DesktopConfig.TAB_TIMETABLE,
            initialPanelId = "sample.panel",
        )
        assertFalse(initial.alwaysOnTop)
        assertFalse(initial.compactPinMode)
        assertEquals(DesktopWindowBounds(1120, 740), initial.activeBounds())
        assertEquals(DesktopWindowBounds.MIN_NORMAL, initial.minimumWindowBounds())

        // 进入置顶小窗模式：保存原窗口尺寸/标签页，切到 380x560 并开启 Always-on-Top。
        val entered = initial.enterCompactPin(
            currentBounds = DesktopWindowBounds(1240, 810),
            currentTab = DesktopConfig.TAB_PLUGINS,
            currentPanelId = "sample.panel",
        )
        assertTrue(entered.alwaysOnTop)
        assertTrue(entered.compactPinMode)
        assertEquals(DesktopWindowBounds(1240, 810), entered.normalBounds)
        assertEquals(DesktopWindowBounds.DEFAULT_COMPACT, entered.activeBounds())
        assertEquals(DesktopWindowBounds.MIN_COMPACT, entered.minimumWindowBounds())
        assertEquals(DesktopConfig.TAB_PLUGINS, entered.normalTab)
        assertEquals("sample.panel", entered.normalPanelId)

        // 紧凑小窗期间拖动缩放仅更新 compactBounds，绝不覆盖 normalBounds。
        val resizedCompact = entered.recordWindowResized(400, 600)
        assertEquals(DesktopWindowBounds(400, 600), resizedCompact.activeBounds())
        assertEquals(DesktopWindowBounds(1240, 810), resizedCompact.normalBounds)

        val clampedCompact = resizedCompact.recordWindowResized(120, 200)
        assertEquals(DesktopWindowBounds.MIN_COMPACT, clampedCompact.activeBounds())
        assertEquals(DesktopWindowBounds(1240, 810), clampedCompact.normalBounds)

        // 退出置顶小窗：精确恢复原正常宽高、原标签页与原置顶状态。
        val exited = clampedCompact.exitCompactPin()
        assertFalse(exited.compactPinMode)
        assertFalse(exited.alwaysOnTop)
        assertEquals(DesktopWindowBounds(1240, 810), exited.activeBounds())
        assertEquals(DesktopWindowBounds.MIN_NORMAL, exited.minimumWindowBounds())
        assertEquals(DesktopConfig.TAB_PLUGINS, exited.normalTab)
        assertEquals("sample.panel", exited.normalPanelId)

        // 若进入小窗前用户已手动置顶，退出小窗时保持置顶；若在小窗内主动取消置顶，退出后不恢复置顶。
        val pinnedBefore = initial.setAlwaysOnTop(true)
            .enterCompactPin(DesktopWindowBounds(960, 680), DesktopConfig.TAB_TODAY, null)
        assertTrue(pinnedBefore.exitCompactPin().alwaysOnTop)
        assertFalse(pinnedBefore.setAlwaysOnTop(false).exitCompactPin().alwaysOnTop)

        // 冷启动直接从持久化 compactPinMode=true 恢复时，退出小窗仍能恢复持久化正常宽高。
        val coldStartCompact = DesktopWindowPinState.fromConfig(
            config = DesktopConfig(
                windowWidthDp = 1080,
                windowHeightDp = 700,
                lastTab = DesktopConfig.TAB_TODAY,
                alwaysOnTop = true,
                compactPinMode = true,
            ),
            initialTab = DesktopConfig.TAB_TODAY,
        )
        assertTrue(coldStartCompact.compactPinMode)
        assertEquals(DesktopWindowBounds.DEFAULT_COMPACT, coldStartCompact.activeBounds())
        val afterColdExit = coldStartCompact.exitCompactPin()
        assertFalse(afterColdExit.compactPinMode)
        assertFalse(afterColdExit.alwaysOnTop)
        assertEquals(DesktopWindowBounds(1080, 700), afterColdExit.activeBounds())
    }

    @Test
    fun trayMenuSnapshotReflectsAlwaysOnTopAndCompactPinToggleStates() {
        val normal = buildDesktopTrayMenuSnapshot(
            nextCourseDescription = null,
            alwaysOnTop = false,
            compactPinMode = false,
        )
        assertEquals("今天暂无后续课程", normal.upcomingLabel)
        assertEquals("置顶今日小窗", normal.compactPinLabel)
        assertEquals("窗口置顶", normal.alwaysOnTopLabel)
        assertEquals("OH-MY-HITA", normal.tooltip)

        val pinnedNormal = buildDesktopTrayMenuSnapshot(
            nextCourseDescription = "15 分钟后 · 操作系统 @ T2-201",
            alwaysOnTop = true,
            compactPinMode = false,
        )
        assertEquals("下节课：15 分钟后 · 操作系统 @ T2-201", pinnedNormal.upcomingLabel)
        assertEquals("置顶今日小窗", pinnedNormal.compactPinLabel)
        assertEquals("✓ 窗口置顶", pinnedNormal.alwaysOnTopLabel)
        assertEquals("15 分钟后 · 操作系统 @ T2-201", pinnedNormal.tooltip)

        val pinnedCompact = buildDesktopTrayMenuSnapshot(
            nextCourseDescription = "15 分钟后 · 操作系统 @ T2-201",
            alwaysOnTop = true,
            compactPinMode = true,
        )
        assertEquals("取消置顶小窗", pinnedCompact.compactPinLabel)
        assertEquals("✓ 窗口置顶", pinnedCompact.alwaysOnTopLabel)
        assertEquals("15 分钟后 · 操作系统 @ T2-201", pinnedCompact.tooltip)

        val unpinnedCompact = buildDesktopTrayMenuSnapshot(
            nextCourseDescription = null,
            alwaysOnTop = false,
            compactPinMode = true,
        )
        assertEquals("取消置顶小窗", unpinnedCompact.compactPinLabel)
        assertEquals("窗口置顶", unpinnedCompact.alwaysOnTopLabel)
        assertEquals("OH-MY-HITA · 今日小窗", unpinnedCompact.tooltip)
    }

    @Test
    fun compactTodayAgendaPrioritizesUrgentDdlsAndRendersLightAndDarkThemesOffscreen() {
        val now = millis(2026, 12, 4, 10, 15)
        val bundle = TimetableBundle(
            snapshot = TimetableSnapshotDto(
                schemaVersion = 1,
                timetables = listOf(
                    TimetableDto(
                        id = "tt-fall",
                        name = "2026秋季学期计算机学院主课表",
                        startTime = millis(2026, 9, 1, 0, 0),
                        endTime = millis(2026, 12, 31, 23, 59),
                        periods = TimetableDefaults.periods(),
                    ),
                ),
            ),
            events = listOf(
                event("ev-1", "高等数学", millis(2026, 12, 4, 8, 0), millis(2026, 12, 4, 9, 45), 1, 2),
                event("ev-2", "操作系统原理与实验课程长标题测试", millis(2026, 12, 4, 10, 0), millis(2026, 12, 4, 11, 45), 3, 2),
                event("ev-3", "计算机网络", millis(2026, 12, 4, 14, 0), millis(2026, 12, 4, 15, 45), 5, 2),
            ),
        )
        val agenda = listOf(
            ContributedAgendaItem(
                pluginId = "com.example.grader",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-done",
                    title = "已完成实验一",
                    dueMillis = millis(2026, 12, 4, 7, 0),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.DONE,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.example.grader",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-pending-later",
                    title = "数据库课程设计终稿",
                    dueMillis = millis(2026, 12, 6, 23, 59),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.PENDING,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.example.geniusta",
                providerId = "geniusta.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-overdue",
                    title = "网络抓包分析报告（逾期优先展示测试）",
                    dueMillis = millis(2026, 12, 4, 9, 0),
                    sourceLabel = "GeniusTA",
                    status = DesktopAgendaStatus.PENDING,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.example.grader",
                providerId = "grader.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-in-progress",
                    title = "OS Lab 3 内存管理",
                    dueMillis = millis(2026, 12, 4, 23, 59),
                    sourceLabel = "Grader",
                    status = DesktopAgendaStatus.IN_PROGRESS,
                ),
            ),
            ContributedAgendaItem(
                pluginId = "com.example.geniusta",
                providerId = "geniusta.ddl",
                item = DesktopAgendaItem(
                    id = "ddl-pending-soon",
                    title = "编译原理词法分析",
                    dueMillis = millis(2026, 12, 5, 12, 0),
                    sourceLabel = "GeniusTA",
                    status = DesktopAgendaStatus.PENDING,
                ),
            ),
        )

        val snapshot = buildTodayAgendaSnapshot(bundle, "tt-fall", agenda, now, zone)
        assertTrue(snapshot.agendaEntries.none { it.item.id == "ddl-overdue" })
        val urgentTop3 = selectCompactUrgentAgendaEntries(snapshot.agendaEntries, maxCount = 3)
        assertEquals(
            listOf("ddl-in-progress", "ddl-pending-soon", "ddl-pending-later"),
            urgentTop3.map { it.item.id },
        )

        // 在 380x560 与 340x420 窄窗口尺寸下验证浅色/深色主题离屏渲染均无异常。
        for (mode in DesktopThemeMode.entries) {
            for ((width, height) in listOf(380 to 560, 340 to 420)) {
                renderOffscreen(width = width, height = height) {
                    DesktopTheme(mode) {
                        TodayAgendaPage(
                            all = bundle,
                            preferredTimetableId = "tt-fall",
                            contributedAgenda = agenda,
                            nowMillis = now,
                            onJumpToTimetable = {},
                            onJumpToPlugins = {},
                            alwaysOnTop = true,
                            compactPinMode = true,
                            onToggleAlwaysOnTop = {},
                            onToggleCompactPin = {},
                        )
                    }
                }
            }
        }
    }

    private fun renderOffscreen(
        width: Int = 800,
        height: Int = 600,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        val scene = ImageComposeScene(width = width, height = height, content = content)
        try {
            assertNotNull(scene.render())
        } finally {
            scene.close()
        }
    }

    private fun event(
        id: String,
        name: String,
        from: Long,
        to: Long,
        fromNumber: Int,
        lastNumber: Int,
        timetableId: String = "tt-fall",
    ) = EventDto(
        id = id,
        type = "CLASS",
        name = name,
        place = "T3-201",
        teacher = "示例教师",
        subjectId = "sub-$id",
        timetableId = timetableId,
        from = from,
        to = to,
        fromNumber = fromNumber,
        lastNumber = lastNumber,
    )

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private object NoopLogger : DesktopLogger {
        override fun info(message: String) = Unit
        override fun warn(message: String, error: Throwable?) = Unit
        override fun error(message: String, error: Throwable?) = Unit
    }
}
