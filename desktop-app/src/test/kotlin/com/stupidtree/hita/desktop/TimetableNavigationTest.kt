package com.stupidtree.hita.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.api.dto.TimetableDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.data.TimetableBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TimetableNavigationTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun shiftWeeksCrossesMonthAndYearBoundaries() {
        val dec28 = millis(2026, 12, 29, 10, 0)
        val week = weekWindowAt(dec28, zone)
        assertEquals(millis(2026, 12, 28, 0, 0), week.startMillis)

        val next = week.shiftWeeks(1, zone)
        assertEquals(millis(2027, 1, 4, 0, 0), next.startMillis)

        val prev = next.shiftWeeks(-2, zone)
        assertEquals(millis(2026, 12, 21, 0, 0), prev.startMillis)
    }

    @Test
    fun weekRangeComputesTotalWeeksAndNumberMapping() {
        val bundle = sampleBundle(
            termStart = millis(2026, 9, 1, 0, 0),
            termEnd = millis(2026, 9, 21, 23, 0),
            events = listOf(sampleEvent(millis(2026, 9, 8, 8, 30), millis(2026, 9, 8, 9, 20))),
        )
        val range = weekRangeFor(bundle, zone)
        assertEquals(4, range.totalWeeks)
        assertEquals(millis(2026, 8, 31, 0, 0), range.firstWeek.startMillis)

        val week3 = range.weekForNumber(3, zone)
        assertEquals(millis(2026, 9, 14, 0, 0), week3.startMillis)
        assertEquals(3, range.weekNumberFor(week3, zone))
        assertEquals(0, range.weekNumberFor(range.firstWeek.shiftWeeks(-1, zone), zone))
    }

    @Test
    fun initialWeekPrefersTodayWhenInsideTermAndFallsBackToFirstEvent() {
        val bundle = sampleBundle(
            termStart = millis(2026, 9, 1, 0, 0),
            termEnd = millis(2026, 9, 20, 23, 0),
            events = listOf(sampleEvent(millis(2026, 9, 2, 8, 30), millis(2026, 9, 2, 9, 20))),
        )
        val inTerm = initialWeekFor(bundle, millis(2026, 9, 10, 14, 0), zone)
        assertEquals(millis(2026, 9, 7, 0, 0), inTerm.startMillis)

        val outOfTerm = initialWeekFor(bundle, millis(2026, 12, 3, 14, 0), zone)
        assertEquals(millis(2026, 8, 31, 0, 0), outOfTerm.startMillis)
    }

    @Test
    fun currentHighlightMarksTodayAndActivePeriodOnlyInsideCurrentWeek() {
        val periods = TimetableDefaults.periods()
        val week = weekWindowAt(millis(2026, 9, 1, 8, 0), zone)

        val wedInClass = currentHighlight(week, periods, millis(2026, 9, 2, 8, 45), zone)
        assertEquals(TodayHighlight(dayIndex = 2, periodIndex = 0), wedInClass)

        val wedBreak = currentHighlight(week, periods, millis(2026, 9, 2, 12, 30), zone)
        assertEquals(TodayHighlight(dayIndex = 2, periodIndex = null), wedBreak)

        val otherWeek = currentHighlight(week, periods, millis(2026, 9, 15, 8, 45), zone)
        assertNull(otherWeek)
    }

    @Test
    fun shortcutResolverRespectsModifiersAndActiveTab() {
        assertEquals(
            TimetableShortcutAction.PREV_WEEK,
            resolveShortcutAction(Key.DirectionLeft, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.NEXT_WEEK,
            resolveShortcutAction(Key.DirectionRight, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TODAY,
            resolveShortcutAction(Key.T, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.IMPORT_ICS,
            resolveShortcutAction(Key.I, true, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertNull(
            resolveShortcutAction(Key.DirectionLeft, false, false, false, false, DesktopConfig.TAB_PLUGINS),
        )
        assertEquals(
            TimetableShortcutAction.SWITCH_TAB_TIMETABLE,
            resolveShortcutAction(Key.One, true, false, false, false, DesktopConfig.TAB_PLUGINS),
        )
        assertEquals(
            TimetableShortcutAction.SWITCH_TAB_PLUGINS,
            resolveShortcutAction(Key.Two, false, true, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.SWITCH_TAB_TODAY,
            resolveShortcutAction(Key.Three, true, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_COMPACT_PIN,
            resolveShortcutAction(Key.P, true, false, false, true, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_COMPACT_PIN,
            resolveShortcutAction(Key.P, false, true, false, true, DesktopConfig.TAB_TODAY),
        )
        assertNull(
            resolveShortcutAction(Key.P, true, false, false, false, DesktopConfig.TAB_TODAY),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_SHORTCUT_HELP,
            resolveShortcutAction(Key.F1, false, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_SHORTCUT_HELP,
            resolveShortcutAction(Key.Slash, false, false, false, true, DesktopConfig.TAB_PLUGINS),
        )
        assertNull(
            resolveShortcutAction(Key.T, false, false, true, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.SWITCH_RECENT_PANEL,
            resolveShortcutAction(Key.Four, true, false, false, false, DesktopConfig.TAB_TIMETABLE),
        )
        assertEquals(
            TimetableShortcutAction.QUICK_JUMP,
            resolveShortcutAction(Key.K, true, false, false, false, DesktopConfig.TAB_PLUGINS),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_SIDEBAR,
            resolveShortcutAction(Key.B, false, true, false, false, DesktopConfig.TAB_TODAY),
        )
    }

    @Test
    fun shortcutBindingParsesFormatsAndRejectsInvalidOrModifierOnlyKeys() {
        val modShiftP = DesktopShortcutBinding.parse("Ctrl+Shift+P")
        assertEquals(DesktopShortcutBinding(Key.P, primaryMod = true, shift = true), modShiftP)
        assertEquals("Mod+Shift+P", modShiftP!!.toWireString())
        assertEquals("Ctrl+Shift+P", modShiftP.displayLabel("Ctrl+"))
        assertEquals("⌘Shift+P", modShiftP.displayLabel("⌘"))

        val altLeft = DesktopShortcutBinding.parse("Alt+Left")
        assertEquals(DesktopShortcutBinding(Key.DirectionLeft, alt = true), altLeft)
        assertEquals("Alt+Left", altLeft!!.toWireString())
        assertEquals("Alt+←", altLeft.displayLabel("Ctrl+"))

        assertEquals(
            DesktopShortcutBinding(Key.One, primaryMod = true),
            DesktopShortcutBinding.parse("⌘+1"),
        )
        assertNull(DesktopShortcutBinding.parse(""))
        assertNull(DesktopShortcutBinding.parse("Mod+"))
        assertNull(DesktopShortcutBinding.parse("UnknownMod+K"))
        assertNull(DesktopShortcutBinding.parse("Mod+NonExistentKey"))

        assertTrue(DesktopShortcutBinding.isModifierOnlyKey(Key.CtrlLeft))
        assertTrue(DesktopShortcutBinding.isModifierOnlyKey(Key.ShiftRight))
        assertTrue(DesktopShortcutBinding.isModifierOnlyKey(Key.MetaLeft))
        assertFalse(DesktopShortcutBinding.isModifierOnlyKey(Key.K))
        assertNull(DesktopShortcutBinding.fromKeyStroke(Key.CtrlLeft, true, false, false, false))
    }

    @Test
    fun customShortcutBindingsDetectConflictsResolveCustomKeysAndResetToDefault() {
        val defaults = DesktopShortcutBindings.DEFAULT
        assertFalse(defaults.isCustomized)
        assertTrue(defaults.toConfigMap().isEmpty())

        // 冲突拦截：尝试将 TODAY 绑定到已被 IMPORT_ICS 占用的 Mod+I。
        val conflict = defaults.update(
            TimetableShortcutAction.TODAY,
            DesktopShortcutBinding(Key.I, primaryMod = true),
        )
        assertTrue(conflict is ShortcutBindingUpdate.Conflict)
        assertEquals(
            TimetableShortcutAction.IMPORT_ICS,
            (conflict as ShortcutBindingUpdate.Conflict).conflictingAction,
        )

        // 成功自定义多个动作并验证序列化/反序列化与实时派发。
        val step1 = defaults.update(
            TimetableShortcutAction.PREV_WEEK,
            DesktopShortcutBinding(Key.DirectionLeft, alt = true),
        ) as ShortcutBindingUpdate.Applied
        val step2 = step1.bindings.update(
            TimetableShortcutAction.TODAY,
            DesktopShortcutBinding(Key.G, primaryMod = true),
        ) as ShortcutBindingUpdate.Applied
        val step3 = step2.bindings.update(
            TimetableShortcutAction.TOGGLE_SHORTCUT_HELP,
            DesktopShortcutBinding(Key.H, primaryMod = true),
        ) as ShortcutBindingUpdate.Applied

        val custom = step3.bindings
        assertTrue(custom.isCustomized)
        val wireMap = custom.toConfigMap()
        assertEquals(
            mapOf(
                "PREV_WEEK" to "Alt+Left",
                "TODAY" to "Mod+G",
                "TOGGLE_SHORTCUT_HELP" to "Mod+H",
            ),
            wireMap,
        )

        val restored = DesktopShortcutBindings.fromConfigMap(wireMap)
        assertEquals(custom, restored)

        // 旧键失效，新键生效；同时支持 Alt 组合键。
        assertNull(
            resolveShortcutAction(Key.DirectionLeft, false, false, false, false, DesktopConfig.TAB_TIMETABLE, restored),
        )
        assertEquals(
            TimetableShortcutAction.PREV_WEEK,
            resolveShortcutAction(Key.DirectionLeft, false, false, true, false, DesktopConfig.TAB_TIMETABLE, restored),
        )
        assertNull(
            resolveShortcutAction(Key.T, false, false, false, false, DesktopConfig.TAB_TIMETABLE, restored),
        )
        assertEquals(
            TimetableShortcutAction.TODAY,
            resolveShortcutAction(Key.G, true, false, false, false, DesktopConfig.TAB_TIMETABLE, restored),
        )
        // 帮助快捷键已自定义为 Mod+H，因此旧 F1 与 Shift+/ 不再触发帮助。
        assertNull(
            resolveShortcutAction(Key.F1, false, false, false, false, DesktopConfig.TAB_TIMETABLE, restored),
        )
        assertNull(
            resolveShortcutAction(Key.Slash, false, false, false, true, DesktopConfig.TAB_PLUGINS, restored),
        )
        assertEquals(
            TimetableShortcutAction.TOGGLE_SHORTCUT_HELP,
            resolveShortcutAction(Key.H, false, true, false, false, DesktopConfig.TAB_PLUGINS, restored),
        )

        // 帮助摘要文案随当前自定义绑定实时同步更新。
        val winSummary = shortcutSummaryText("Ctrl+", restored)
        assertTrue(winSummary.contains("Alt+←/→ 切周"))
        assertTrue(winSummary.contains("Ctrl+G 回到本周"))
        assertTrue(winSummary.contains("Ctrl+H 显示帮助"))

        val macSummary = shortcutSummaryText("⌘", restored)
        assertTrue(macSummary.contains("⌘G 回到本周"))
        assertTrue(macSummary.contains("⌘H 显示帮助"))

        // 一键恢复默认。
        val reset = restored.resetToDefault()
        assertFalse(reset.isCustomized)
        assertTrue(reset.toConfigMap().isEmpty())
        assertEquals(DesktopShortcutBindings.DEFAULT, reset)
    }

    @Test
    fun malformedOrConflictingConfigMapFallsBackSafelyWithoutDuplicates() {
        val loaded = DesktopShortcutBindings.fromConfigMap(
            mapOf(
                "UNKNOWN_ACTION" to "Mod+K",
                "PREV_WEEK" to "Broken+Spec",
                // 手改配置试图让 TODAY 抢占未修改动作的默认键 F1，应被忽略并回退默认 T。
                "TODAY" to "F1",
                // 合法且无冲突的自定义项应正常生效。
                "NEXT_WEEK" to "Alt+Right",
            ),
        )
        assertEquals(TimetableShortcutAction.PREV_WEEK.defaultBinding, loaded.bindingFor(TimetableShortcutAction.PREV_WEEK))
        assertEquals(TimetableShortcutAction.TODAY.defaultBinding, loaded.bindingFor(TimetableShortcutAction.TODAY))
        assertEquals(TimetableShortcutAction.TOGGLE_SHORTCUT_HELP.defaultBinding, loaded.bindingFor(TimetableShortcutAction.TOGGLE_SHORTCUT_HELP))
        assertEquals(DesktopShortcutBinding(Key.DirectionRight, alt = true), loaded.bindingFor(TimetableShortcutAction.NEXT_WEEK))
    }

    @Test
    fun settingsDialogContentRendersGeneralAndShortcutsTabsOffscreenInLightAndDarkThemes() {
        for (mode in DesktopThemeMode.entries) {
            for (section in DesktopSettingsSection.entries) {
                val scene = ImageComposeScene(width = 560, height = 520) {
                    DesktopTheme(mode) {
                        DesktopSettingsContent(
                            trayAvailable = true,
                            closeToTray = true,
                            reminderEnabled = true,
                            reminderLeadMinutes = 10,
                            onCloseToTrayChanged = {},
                            onReminderEnabledChanged = {},
                            onReminderLeadChanged = {},
                            alwaysOnTop = true,
                            onAlwaysOnTopChanged = {},
                            autostartSupported = false,
                            autostartEnabled = false,
                            autostartStatusHint = "当前为开发运行环境，打包安装后可开启开机自启",
                            shortcutBindings = DesktopShortcutBindings.fromConfigMap(
                                mapOf("TODAY" to "Mod+G"),
                            ),
                            initialSection = section,
                        )
                    }
                }
                try {
                    assertNotNull(scene.render())
                } finally {
                    scene.close()
                }
            }
        }
    }

    private fun sampleBundle(
        termStart: Long,
        termEnd: Long,
        events: List<EventDto>,
    ) = TimetableBundle(
        snapshot = TimetableSnapshotDto(
            schemaVersion = 1,
            timetables = listOf(
                TimetableDto(
                    id = "tt-1",
                    name = "测试学期",
                    startTime = termStart,
                    endTime = termEnd,
                    createdAt = 0L,
                    periods = TimetableDefaults.periods(),
                ),
            ),
        ),
        events = events,
    )

    private fun sampleEvent(from: Long, to: Long) = EventDto(
        id = "ev-$from",
        type = "CLASS",
        name = "高等数学",
        place = "A101",
        teacher = null,
        subjectId = "sub-1",
        timetableId = "tt-1",
        from = from,
        to = to,
        fromNumber = 1,
        lastNumber = 1,
        createdAt = 0L,
        color = 0,
    )

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
}
