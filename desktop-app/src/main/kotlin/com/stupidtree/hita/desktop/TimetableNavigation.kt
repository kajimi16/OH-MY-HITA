package com.stupidtree.hita.desktop

import androidx.compose.ui.input.key.Key
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.TimetableBundle
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

private const val MAX_TIMETABLE_WEEKS = 60

internal fun shortcutSummaryText(
    modifier: String = desktopShortcutModifier(),
    bindings: DesktopShortcutBindings = DesktopShortcutBindings.DEFAULT,
): String {
    val prev = bindings.bindingFor(TimetableShortcutAction.PREV_WEEK).displayLabel(modifier)
    val next = bindings.bindingFor(TimetableShortcutAction.NEXT_WEEK).displayLabel(modifier)
    val today = bindings.bindingFor(TimetableShortcutAction.TODAY).displayLabel(modifier)
    val importIcs = bindings.bindingFor(TimetableShortcutAction.IMPORT_ICS).displayLabel(modifier)
    val tabTimetable = bindings.bindingFor(TimetableShortcutAction.SWITCH_TAB_TIMETABLE)
    val tabPlugins = bindings.bindingFor(TimetableShortcutAction.SWITCH_TAB_PLUGINS)
    val tabToday = bindings.bindingFor(TimetableShortcutAction.SWITCH_TAB_TODAY)
    val tabSummary = if (
        tabTimetable == TimetableShortcutAction.SWITCH_TAB_TIMETABLE.defaultBinding &&
        tabPlugins == TimetableShortcutAction.SWITCH_TAB_PLUGINS.defaultBinding &&
        tabToday == TimetableShortcutAction.SWITCH_TAB_TODAY.defaultBinding
    ) {
        "${modifier}1/2/3"
    } else {
        "${tabTimetable.displayLabel(modifier)}/${tabPlugins.displayLabel(modifier)}/${tabToday.displayLabel(modifier)}"
    }
    val compactPin = bindings.bindingFor(TimetableShortcutAction.TOGGLE_COMPACT_PIN).displayLabel(modifier)
    val helpBinding = bindings.bindingFor(TimetableShortcutAction.TOGGLE_SHORTCUT_HELP)
    val helpLabel = if (helpBinding == TimetableShortcutAction.TOGGLE_SHORTCUT_HELP.defaultBinding) {
        "${helpBinding.displayLabel(modifier)}/?"
    } else {
        helpBinding.displayLabel(modifier)
    }
    return "快捷键：$prev/$next 切周 · $today 回到本周 · $importIcs 导入课表 · $tabSummary 切页 · $compactPin 置顶小窗 · $helpLabel 显示帮助"
}

/**
 * 单个快捷键组合（跨平台 `Mod` 自动映射 Windows/Linux 的 `Ctrl` 与 macOS 的 `⌘/Ctrl`）。
 */
internal data class DesktopShortcutBinding(
    val key: Key,
    val primaryMod: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
) {
    fun matches(
        key: Key,
        isCtrlPressed: Boolean,
        isMetaPressed: Boolean,
        isAltPressed: Boolean,
        isShiftPressed: Boolean,
    ): Boolean {
        val actualPrimary = isCtrlPressed || isMetaPressed
        return this.key == key &&
            this.primaryMod == actualPrimary &&
            this.alt == isAltPressed &&
            this.shift == isShiftPressed
    }

    /** 持久化到 `desktop-config.json` 的规范字符串，如 `Mod+Shift+P`、`Left`、`F1`。 */
    fun toWireString(): String {
        val keyToken = KEY_TO_WIRE[key] ?: return ""
        return buildList {
            if (primaryMod) add("Mod")
            if (alt) add("Alt")
            if (shift) add("Shift")
            add(keyToken)
        }.joinToString("+")
    }

    /** 面向界面展示的快捷键标签；macOS 下 `modifier` 为 `⌘`（如 `⌘I`、`⌘Shift+P`），其他平台为 `Ctrl+`。 */
    fun displayLabel(modifier: String = desktopShortcutModifier()): String {
        val keyLabel = KEY_TO_DISPLAY[key] ?: KEY_TO_WIRE[key] ?: "?"
        return buildString {
            if (primaryMod) append(modifier)
            if (alt) append("Alt+")
            if (shift) append("Shift+")
            append(keyLabel)
        }
    }

    companion object {
        private data class KeySpec(
            val key: Key,
            val wire: String,
            val display: String,
            val aliases: List<String> = emptyList(),
        )

        private val SUPPORTED_KEYS = listOf(
            KeySpec(Key.A, "A", "A"),
            KeySpec(Key.B, "B", "B"),
            KeySpec(Key.C, "C", "C"),
            KeySpec(Key.D, "D", "D"),
            KeySpec(Key.E, "E", "E"),
            KeySpec(Key.F, "F", "F"),
            KeySpec(Key.G, "G", "G"),
            KeySpec(Key.H, "H", "H"),
            KeySpec(Key.I, "I", "I"),
            KeySpec(Key.J, "J", "J"),
            KeySpec(Key.K, "K", "K"),
            KeySpec(Key.L, "L", "L"),
            KeySpec(Key.M, "M", "M"),
            KeySpec(Key.N, "N", "N"),
            KeySpec(Key.O, "O", "O"),
            KeySpec(Key.P, "P", "P"),
            KeySpec(Key.Q, "Q", "Q"),
            KeySpec(Key.R, "R", "R"),
            KeySpec(Key.S, "S", "S"),
            KeySpec(Key.T, "T", "T"),
            KeySpec(Key.U, "U", "U"),
            KeySpec(Key.V, "V", "V"),
            KeySpec(Key.W, "W", "W"),
            KeySpec(Key.X, "X", "X"),
            KeySpec(Key.Y, "Y", "Y"),
            KeySpec(Key.Z, "Z", "Z"),
            KeySpec(Key.Zero, "0", "0", listOf("ZERO")),
            KeySpec(Key.One, "1", "1", listOf("ONE")),
            KeySpec(Key.Two, "2", "2", listOf("TWO")),
            KeySpec(Key.Three, "3", "3", listOf("THREE")),
            KeySpec(Key.Four, "4", "4", listOf("FOUR")),
            KeySpec(Key.Five, "5", "5", listOf("FIVE")),
            KeySpec(Key.Six, "6", "6", listOf("SIX")),
            KeySpec(Key.Seven, "7", "7", listOf("SEVEN")),
            KeySpec(Key.Eight, "8", "8", listOf("EIGHT")),
            KeySpec(Key.Nine, "9", "9", listOf("NINE")),
            KeySpec(Key.F1, "F1", "F1"),
            KeySpec(Key.F2, "F2", "F2"),
            KeySpec(Key.F3, "F3", "F3"),
            KeySpec(Key.F4, "F4", "F4"),
            KeySpec(Key.F5, "F5", "F5"),
            KeySpec(Key.F6, "F6", "F6"),
            KeySpec(Key.F7, "F7", "F7"),
            KeySpec(Key.F8, "F8", "F8"),
            KeySpec(Key.F9, "F9", "F9"),
            KeySpec(Key.F10, "F10", "F10"),
            KeySpec(Key.F11, "F11", "F11"),
            KeySpec(Key.F12, "F12", "F12"),
            KeySpec(Key.DirectionLeft, "Left", "←", listOf("DIRECTIONLEFT", "ARROWLEFT")),
            KeySpec(Key.DirectionRight, "Right", "→", listOf("DIRECTIONRIGHT", "ARROWRIGHT")),
            KeySpec(Key.DirectionUp, "Up", "↑", listOf("DIRECTIONUP", "ARROWUP")),
            KeySpec(Key.DirectionDown, "Down", "↓", listOf("DIRECTIONDOWN", "ARROWDOWN")),
            KeySpec(Key.MoveHome, "Home", "Home", listOf("MOVEHOME")),
            KeySpec(Key.MoveEnd, "End", "End", listOf("MOVEEND")),
            KeySpec(Key.PageUp, "PageUp", "PgUp", listOf("PGUP")),
            KeySpec(Key.PageDown, "PageDown", "PgDn", listOf("PGDN")),
            KeySpec(Key.Spacebar, "Space", "Space", listOf("SPACEBAR")),
            KeySpec(Key.Tab, "Tab", "Tab"),
            KeySpec(Key.Enter, "Enter", "Enter", listOf("RETURN")),
            KeySpec(Key.Backspace, "Backspace", "Backspace"),
            KeySpec(Key.Delete, "Delete", "Del", listOf("DEL")),
            KeySpec(Key.Insert, "Insert", "Ins", listOf("INS")),
            KeySpec(Key.Slash, "Slash", "/", listOf("/")),
            KeySpec(Key.Comma, "Comma", ",", listOf(",")),
            KeySpec(Key.Period, "Period", ".", listOf(".")),
            KeySpec(Key.Semicolon, "Semicolon", ";", listOf(";")),
            KeySpec(Key.Minus, "Minus", "-", listOf("-")),
            KeySpec(Key.Equals, "Equals", "=", listOf("=")),
            KeySpec(Key.LeftBracket, "LeftBracket", "[", listOf("[")),
            KeySpec(Key.RightBracket, "RightBracket", "]", listOf("]")),
            KeySpec(Key.Backslash, "Backslash", "\\", listOf("\\")),
            KeySpec(Key.Grave, "Grave", "`", listOf("`")),
        )

        private val KEY_TO_WIRE: Map<Key, String> = SUPPORTED_KEYS.associate { it.key to it.wire }
        private val KEY_TO_DISPLAY: Map<Key, String> = SUPPORTED_KEYS.associate { it.key to it.display }
        private val TOKEN_TO_KEY: Map<String, Key> = buildMap {
            for (spec in SUPPORTED_KEYS) {
                put(spec.wire.uppercase(), spec.key)
                for (alias in spec.aliases) {
                    put(alias.uppercase(), spec.key)
                }
            }
        }

        private val MODIFIER_ONLY_KEYS: Set<Key> = setOf(
            Key.CtrlLeft,
            Key.CtrlRight,
            Key.MetaLeft,
            Key.MetaRight,
            Key.AltLeft,
            Key.AltRight,
            Key.ShiftLeft,
            Key.ShiftRight,
            Key.CapsLock,
            Key.NumLock,
            Key.ScrollLock,
            Key.Unknown,
        )

        fun isModifierOnlyKey(key: Key): Boolean = key in MODIFIER_ONLY_KEYS

        fun isSupportedTriggerKey(key: Key): Boolean = key in KEY_TO_WIRE

        fun fromKeyStroke(
            key: Key,
            isCtrlPressed: Boolean,
            isMetaPressed: Boolean,
            isAltPressed: Boolean,
            isShiftPressed: Boolean,
        ): DesktopShortcutBinding? {
            if (!isSupportedTriggerKey(key)) return null
            return DesktopShortcutBinding(
                key = key,
                primaryMod = isCtrlPressed || isMetaPressed,
                alt = isAltPressed,
                shift = isShiftPressed,
            )
        }

        /** 解析如 `Mod+Shift+P`、`Ctrl+I`、`⌘+1`、`Alt+Left`、`T` 等配置字符串；非法输入返回 `null`。 */
        fun parse(spec: String?): DesktopShortcutBinding? {
            val trimmed = spec?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split('+').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null

            var primaryMod = false
            var alt = false
            var shift = false
            var triggerKey: Key? = null

            for ((index, rawToken) in parts.withIndex()) {
                val upper = rawToken.uppercase()
                val isLast = index == parts.lastIndex
                when {
                    !isLast && upper in setOf("MOD", "CTRL", "CONTROL", "CMD", "COMMAND", "META", "⌘") -> {
                        primaryMod = true
                    }
                    !isLast && upper in setOf("ALT", "OPTION", "OPT") -> {
                        alt = true
                    }
                    !isLast && upper == "SHIFT" -> {
                        shift = true
                    }
                    isLast -> {
                        triggerKey = TOKEN_TO_KEY[upper] ?: return null
                    }
                    else -> return null
                }
            }
            val resolvedKey = triggerKey ?: return null
            return DesktopShortcutBinding(
                key = resolvedKey,
                primaryMod = primaryMod,
                alt = alt,
                shift = shift,
            )
        }
    }
}

/** 快捷键修改结果：成功返回更新后的绑定集合，冲突则返回已占用该组合键的目标动作。 */
internal sealed class ShortcutBindingUpdate {
    data class Applied(val bindings: DesktopShortcutBindings) : ShortcutBindingUpdate()
    data class Conflict(
        val conflictingAction: TimetableShortcutAction,
        val binding: DesktopShortcutBinding,
    ) : ShortcutBindingUpdate()
}

/**
 * 完整的桌面端快捷键绑定表（覆盖全部 [TimetableShortcutAction]），支持冲突检测、序列化与一键恢复默认。
 */
internal data class DesktopShortcutBindings(
    val bindings: Map<TimetableShortcutAction, DesktopShortcutBinding>,
) {
    fun bindingFor(action: TimetableShortcutAction): DesktopShortcutBinding =
        bindings[action] ?: action.defaultBinding

    val isCustomized: Boolean
        get() = TimetableShortcutAction.entries.any { bindingFor(it) != it.defaultBinding }

    /** 检测 [candidate] 是否与其他动作的当前绑定冲突；返回被占用的动作或 `null`。 */
    fun findConflict(
        targetAction: TimetableShortcutAction,
        candidate: DesktopShortcutBinding,
    ): TimetableShortcutAction? = TimetableShortcutAction.entries.firstOrNull { action ->
        action != targetAction && bindingFor(action) == candidate
    }

    /** 尝试更新单个动作的快捷键；若与其它动作冲突则拦截并返回 [ShortcutBindingUpdate.Conflict]。 */
    fun update(
        action: TimetableShortcutAction,
        candidate: DesktopShortcutBinding,
    ): ShortcutBindingUpdate {
        val conflict = findConflict(action, candidate)
        if (conflict != null) {
            return ShortcutBindingUpdate.Conflict(conflictingAction = conflict, binding = candidate)
        }
        val next = LinkedHashMap<TimetableShortcutAction, DesktopShortcutBinding>(TimetableShortcutAction.entries.size)
        for (entry in TimetableShortcutAction.entries) {
            next[entry] = if (entry == action) candidate else bindingFor(entry)
        }
        return ShortcutBindingUpdate.Applied(DesktopShortcutBindings(next))
    }

    /** 仅将与默认绑定不同的条目导出到 `DesktopConfig.customShortcuts`，保持配置文件简洁。 */
    fun toConfigMap(): Map<String, String> = buildMap {
        for (action in TimetableShortcutAction.entries) {
            val current = bindingFor(action)
            if (current != action.defaultBinding) {
                val wire = current.toWireString()
                if (wire.isNotEmpty()) {
                    put(action.name, wire)
                }
            }
        }
    }

    fun resetToDefault(): DesktopShortcutBindings = DEFAULT

    companion object {
        val DEFAULT: DesktopShortcutBindings = DesktopShortcutBindings(
            TimetableShortcutAction.entries.associateWith { it.defaultBinding },
        )

        /**
         * 从 `DesktopConfig.customShortcuts` 安全构建无冲突绑定表：
         * - 忽略未知动作名与无法解析的快捷键字符串；
         * - 若手改配置文件导致两个动作映射到同一快捷键，自动跳过冲突覆盖并保留先到/默认绑定，保证运行时无静默覆盖。
         */
        fun fromConfigMap(customShortcuts: Map<String, String>): DesktopShortcutBindings {
            if (customShortcuts.isEmpty()) return DEFAULT
            val parsedOverrides = linkedMapOf<TimetableShortcutAction, DesktopShortcutBinding>()
            for ((rawAction, rawSpec) in customShortcuts) {
                val action = TimetableShortcutAction.entries.firstOrNull {
                    it.name.equals(rawAction.trim(), ignoreCase = true)
                } ?: continue
                val parsed = DesktopShortcutBinding.parse(rawSpec) ?: continue
                parsedOverrides[action] = parsed
            }
            if (parsedOverrides.isEmpty()) return DEFAULT

            val resolved = LinkedHashMap<TimetableShortcutAction, DesktopShortcutBinding>(
                TimetableShortcutAction.entries.size,
            )
            // 先放置未自定义动作的默认绑定，确保后续校验不会与保留默认值的动作碰撞。
            val used = HashSet<DesktopShortcutBinding>()
            for (action in TimetableShortcutAction.entries) {
                if (action !in parsedOverrides) {
                    resolved[action] = action.defaultBinding
                    used.add(action.defaultBinding)
                }
            }
            // 再应用自定义覆盖；若某覆盖冲突则安全回退到该动作的默认绑定（若默认也被占则仅在无碰撞时采用）。
            for (action in TimetableShortcutAction.entries) {
                val candidate = parsedOverrides[action] ?: continue
                if (candidate !in used) {
                    resolved[action] = candidate
                    used.add(candidate)
                } else if (action.defaultBinding !in used) {
                    resolved[action] = action.defaultBinding
                    used.add(action.defaultBinding)
                } else {
                    resolved[action] = action.defaultBinding
                }
            }
            return DesktopShortcutBindings(resolved)
        }
    }
}

/**
 * 课表总周次范围。
 *
 * [firstWeek] 为第 1 周（周一 00:00 起），[totalWeeks] 为总周数（至少 1 周）。
 */
internal data class TimetableWeekRange(
    val firstWeek: WeekWindow,
    val totalWeeks: Int,
) {
    fun weekForNumber(weekNumber: Int, zone: ZoneId = ZoneId.systemDefault()): WeekWindow =
        firstWeek.shiftWeeks(weekNumber.coerceIn(1, totalWeeks) - 1, zone)

    fun weekNumberFor(week: WeekWindow, zone: ZoneId = ZoneId.systemDefault()): Int {
        val firstMonday = mondayDate(firstWeek.startMillis, zone)
        val targetMonday = mondayDate(week.startMillis, zone)
        return ChronoUnit.WEEKS.between(firstMonday, targetMonday).toInt() + 1
    }
}

/** 今日高亮定位：本周内的星期索引（0=周一..6=周日）以及当前正在进行的节次（0-based）。 */
internal data class TodayHighlight(
    val dayIndex: Int,
    val periodIndex: Int?,
)

internal enum class TimetableShortcutAction(
    val displayName: String,
    val isGlobal: Boolean,
    val defaultBinding: DesktopShortcutBinding,
) {
    PREV_WEEK(
        displayName = "上一周",
        isGlobal = false,
        defaultBinding = DesktopShortcutBinding(Key.DirectionLeft),
    ),
    NEXT_WEEK(
        displayName = "下一周",
        isGlobal = false,
        defaultBinding = DesktopShortcutBinding(Key.DirectionRight),
    ),
    TODAY(
        displayName = "回到本周",
        isGlobal = false,
        defaultBinding = DesktopShortcutBinding(Key.T),
    ),
    IMPORT_ICS(
        displayName = "导入课表",
        isGlobal = false,
        defaultBinding = DesktopShortcutBinding(Key.I, primaryMod = true),
    ),
    SWITCH_TAB_TIMETABLE(
        displayName = "切换到课表页",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.One, primaryMod = true),
    ),
    SWITCH_TAB_PLUGINS(
        displayName = "切换到插件页",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.Two, primaryMod = true),
    ),
    SWITCH_TAB_TODAY(
        displayName = "切换到今日日程",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.Three, primaryMod = true),
    ),
    TOGGLE_COMPACT_PIN(
        displayName = "置顶今日小窗",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.P, primaryMod = true, shift = true),
    ),
    TOGGLE_SHORTCUT_HELP(
        displayName = "显示/隐藏快捷键帮助",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.F1),
    ),
    SWITCH_RECENT_PANEL(
        displayName = "切换到最近扩展面板",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.Four, primaryMod = true),
    ),
    QUICK_JUMP(
        displayName = "快速搜索与跳转",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.K, primaryMod = true),
    ),
    TOGGLE_SIDEBAR(
        displayName = "折叠/展开侧边栏",
        isGlobal = true,
        defaultBinding = DesktopShortcutBinding(Key.B, primaryMod = true),
    ),
}

internal fun WeekWindow.shiftWeeks(
    delta: Int,
    zone: ZoneId = ZoneId.systemDefault(),
): WeekWindow {
    val startMonday = mondayDate(startMillis, zone).plusWeeks(delta.toLong())
    val endMonday = startMonday.plusWeeks(1)
    return WeekWindow(
        startMillis = startMonday.atStartOfDay(zone).toInstant().toEpochMilli(),
        endMillis = endMonday.atStartOfDay(zone).toInstant().toEpochMilli(),
    )
}

internal fun weekWindowAt(
    timestamp: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): WeekWindow {
    val monday = mondayDate(timestamp, zone)
    val nextMonday = monday.plusWeeks(1)
    return WeekWindow(
        startMillis = monday.atStartOfDay(zone).toInstant().toEpochMilli(),
        endMillis = nextMonday.atStartOfDay(zone).toInstant().toEpochMilli(),
    )
}

internal fun weekRangeFor(
    bundle: TimetableBundle,
    zone: ZoneId = ZoneId.systemDefault(),
): TimetableWeekRange {
    val selected = bundle.snapshot.timetables.firstOrNull()
    val startCandidates = listOfNotNull(
        selected?.startTime?.takeIf { it > 0L },
        bundle.events.minOfOrNull { it.from },
    )
    val endCandidates = listOfNotNull(
        selected?.endTime?.takeIf { it > 0L },
        bundle.events.maxOfOrNull { it.to },
    )
    if (startCandidates.isEmpty() || endCandidates.isEmpty()) {
        return TimetableWeekRange(weekWindowAt(System.currentTimeMillis(), zone), 1)
    }
    val minStart = startCandidates.min()
    val maxEnd = endCandidates.max()
    val firstWeek = weekWindowAt(minStart, zone)
    val effectiveLastTimestamp = (maxEnd - 1L).coerceAtLeast(minStart)
    val lastWeek = weekWindowAt(effectiveLastTimestamp, zone)
    val firstMonday = mondayDate(firstWeek.startMillis, zone)
    val lastMonday = mondayDate(lastWeek.startMillis, zone)
    val totalWeeks = (ChronoUnit.WEEKS.between(firstMonday, lastMonday).toInt() + 1)
        .coerceIn(1, MAX_TIMETABLE_WEEKS)
    return TimetableWeekRange(firstWeek = firstWeek, totalWeeks = totalWeeks)
}

internal fun initialWeekFor(
    bundle: TimetableBundle,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): WeekWindow {
    if (bundle.events.isEmpty()) return weekWindowAt(nowMillis, zone)
    val todayWeek = weekWindowAt(nowMillis, zone)
    val range = weekRangeFor(bundle, zone)
    return if (range.weekNumberFor(todayWeek, zone) in 1..range.totalWeeks) {
        todayWeek
    } else {
        weekWindowAt(bundle.events.minOf { it.from }, zone)
    }
}

internal fun currentHighlight(
    week: WeekWindow,
    periods: List<TimePeriodDto>,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): TodayHighlight? {
    if (!week.contains(nowMillis)) return null
    val zoned = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val dayIndex = zoned.dayOfWeek.value - 1
    val minuteOfDay = zoned.hour * 60 + zoned.minute
    val periodIndex = periods.indexOfFirst { period ->
        val start = period.fromHour * 60 + period.fromMinute
        val end = period.toHour * 60 + period.toMinute
        minuteOfDay in start..end
    }.takeIf { it >= 0 }
    return TodayHighlight(dayIndex = dayIndex, periodIndex = periodIndex)
}

internal fun resolveShortcutAction(
    key: Key,
    isCtrlPressed: Boolean,
    isMetaPressed: Boolean,
    isAltPressed: Boolean,
    isShiftPressed: Boolean,
    activeTab: Int,
    bindings: DesktopShortcutBindings = DesktopShortcutBindings.DEFAULT,
): TimetableShortcutAction? {
    // 全局快捷键在所有标签页生效；先检查全局显式绑定。
    for (action in TimetableShortcutAction.entries) {
        if (!action.isGlobal) continue
        if (bindings.bindingFor(action).matches(key, isCtrlPressed, isMetaPressed, isAltPressed, isShiftPressed)) {
            return action
        }
    }
    // 课表页专属快捷键仅在课表标签页生效。
    if (activeTab == DesktopConfig.TAB_TIMETABLE) {
        for (action in TimetableShortcutAction.entries) {
            if (action.isGlobal) continue
            if (bindings.bindingFor(action).matches(key, isCtrlPressed, isMetaPressed, isAltPressed, isShiftPressed)) {
                return action
            }
        }
    }
    // 兼容旧版帮助别名：当「显示/隐藏快捷键帮助」保持默认 F1 且未与其他绑定冲突时，?（Shift+/）与 Mod+/ 仍可触发。
    val helpAtDefault = bindings.bindingFor(TimetableShortcutAction.TOGGLE_SHORTCUT_HELP) ==
        TimetableShortcutAction.TOGGLE_SHORTCUT_HELP.defaultBinding
    val primaryMod = isCtrlPressed || isMetaPressed
    if (helpAtDefault && !isAltPressed && key == Key.Slash && (primaryMod || isShiftPressed)) {
        return TimetableShortcutAction.TOGGLE_SHORTCUT_HELP
    }
    return null
}

private fun mondayDate(timestamp: Long, zone: ZoneId) =
    Instant.ofEpochMilli(timestamp)
        .atZone(zone)
        .toLocalDate()
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
