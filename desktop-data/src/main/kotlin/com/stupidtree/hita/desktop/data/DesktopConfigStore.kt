package com.stupidtree.hita.desktop.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 桌面端外观主题模式。 */
enum class DesktopThemeMode(val wireName: String) {
    LIGHT("light"),
    DARK("dark"),
    ;

    val isDark: Boolean
        get() = this == DARK

    companion object {
        fun fromWire(value: String?): DesktopThemeMode = when (value?.trim()?.lowercase()) {
            "dark" -> DARK
            "light" -> LIGHT
            else -> LIGHT
        }
    }
}

/** 本地时间；未设置完整且非空的时段时，只应用周末静音。 */
data class DesktopReminderSilence(
    val start: LocalTime? = null,
    val end: LocalTime? = null,
    val muteWeekends: Boolean = false,
) {
    val hasQuietHours: Boolean get() = start != null && end != null && start != end

    fun normalized(): DesktopReminderSilence {
        val normalized = copy(start = start?.withSecond(0)?.withNano(0), end = end?.withSecond(0)?.withNano(0))
        return if (normalized.hasQuietHours) normalized else normalized.copy(start = null, end = null)
    }

    companion object {
        private val hhmm = Regex("[0-9]{2}:[0-9]{2}")
        private val formatter = DateTimeFormatter.ofPattern("HH:mm")
        fun parseTime(value: String?): LocalTime? = value?.trim()?.takeIf(hhmm::matches)?.let {
            runCatching { LocalTime.parse(it) }.getOrNull()
        }
        fun formatTime(value: LocalTime): String = value.format(formatter)
    }
}

/**
 * 桌面端用户偏好与窗口恢复状态。
 *
 * 保存在本地应用数据目录下的 JSON 文件中，用于跨冷启动恢复主题、窗口尺寸与上次选中的 Tab。
 */
data class DesktopConfig(
    val themeMode: DesktopThemeMode = DesktopThemeMode.LIGHT,
    val windowWidthDp: Int = DEFAULT_WINDOW_WIDTH_DP,
    val windowHeightDp: Int = DEFAULT_WINDOW_HEIGHT_DP,
    val lastTab: Int = DEFAULT_TAB,
    val closeToTray: Boolean = false,
    val reminderEnabled: Boolean = false,
    val reminderLeadMinutes: Int = DEFAULT_REMINDER_LEAD_MINUTES,
    val marketIndexUrl: String = DEFAULT_MARKET_INDEX_URL,
    val alwaysOnTop: Boolean = false,
    val compactPinMode: Boolean = false,
    val windowX: Int? = null,
    val windowY: Int? = null,
    val autostartEnabled: Boolean = false,
    val customShortcuts: Map<String, String> = emptyMap(),
    val reminderSilence: DesktopReminderSilence = DesktopReminderSilence(),
    val writeActionsConsentVersion: Int = 0,
    val pinnedPanelIds: List<String> = emptyList(),
    val recentPanelIds: List<String> = emptyList(),
    val userNickname: String = "",
    val userBio: String = "",
    val avatarUpdatedAtMillis: Long = 0L,
) {
    /** 将宽高、窗口坐标、Tab、提醒提前量、市场索引地址与快捷键绑定约束到安全区间，防止异常/手改配置导致窗口不可见或越界。 */
    fun normalized(): DesktopConfig {
        val hasValidCoords = windowX != null && windowY != null
        return copy(
            windowWidthDp = normalizeDimension(
                value = windowWidthDp,
                defaultValue = DEFAULT_WINDOW_WIDTH_DP,
                min = MIN_WINDOW_WIDTH_DP,
                max = MAX_WINDOW_WIDTH_DP,
            ),
            windowHeightDp = normalizeDimension(
                value = windowHeightDp,
                defaultValue = DEFAULT_WINDOW_HEIGHT_DP,
                min = MIN_WINDOW_HEIGHT_DP,
                max = MAX_WINDOW_HEIGHT_DP,
            ),
            lastTab = if (lastTab in VALID_TAB_RANGE) lastTab else DEFAULT_TAB,
            reminderLeadMinutes = reminderLeadMinutes.takeIf { it in REMINDER_LEAD_OPTIONS }
                ?: DEFAULT_REMINDER_LEAD_MINUTES,
            marketIndexUrl = normalizeMarketIndexUrl(marketIndexUrl),
            windowX = if (hasValidCoords) windowX!!.coerceIn(MIN_WINDOW_COORD, MAX_WINDOW_COORD) else null,
            windowY = if (hasValidCoords) windowY!!.coerceIn(MIN_WINDOW_COORD, MAX_WINDOW_COORD) else null,
            customShortcuts = normalizeCustomShortcuts(customShortcuts),
            reminderSilence = reminderSilence.normalized(),
            writeActionsConsentVersion = writeActionsConsentVersion.coerceAtLeast(0),
            pinnedPanelIds = normalizePanelIds(pinnedPanelIds, MAX_PINNED_PANEL_IDS),
            recentPanelIds = normalizePanelIds(recentPanelIds, MAX_RECENT_PANEL_IDS),
            userNickname = normalizeProfileText(userNickname, MAX_USER_NICKNAME_LENGTH),
            userBio = normalizeProfileText(userBio, MAX_USER_BIO_LENGTH),
            avatarUpdatedAtMillis = avatarUpdatedAtMillis.coerceAtLeast(0L),
        )
    }

    companion object {
        const val DEFAULT_WINDOW_WIDTH_DP = 1120
        const val DEFAULT_WINDOW_HEIGHT_DP = 720
        const val MIN_WINDOW_WIDTH_DP = 400
        const val MIN_WINDOW_HEIGHT_DP = 320
        const val MAX_WINDOW_WIDTH_DP = 7680
        const val MAX_WINDOW_HEIGHT_DP = 4320
        const val MIN_WINDOW_COORD = -32768
        const val MAX_WINDOW_COORD = 32768
        const val MAX_SHORTCUT_KEY_LENGTH = 64
        const val MAX_SHORTCUT_VALUE_LENGTH = 64
        const val MAX_PANEL_ID_LENGTH = 128
        const val MAX_PINNED_PANEL_IDS = 8
        const val MAX_RECENT_PANEL_IDS = 5
        const val MAX_USER_NICKNAME_LENGTH = 32
        const val MAX_USER_BIO_LENGTH = 80

        const val DEFAULT_REMINDER_LEAD_MINUTES = 10
        val REMINDER_LEAD_OPTIONS = listOf(1, 5, 10, 15, 20, 30)

        const val DEFAULT_MARKET_INDEX_URL =
            "https://raw.githubusercontent.com/oh-my-hita/registry/main/registry/index.json"

        const val TAB_TIMETABLE = 0
        const val TAB_PLUGINS = 1
        const val TAB_TODAY = 2
        const val DEFAULT_TAB = TAB_TIMETABLE
        val VALID_TAB_RANGE = TAB_TIMETABLE..TAB_TODAY

        fun normalizeMarketIndexUrl(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return DEFAULT_MARKET_INDEX_URL
            val lower = trimmed.lowercase()
            val supportedScheme = lower.startsWith("https://") ||
                lower.startsWith("http://") ||
                lower.startsWith("file://")
            return if (supportedScheme) trimmed else DEFAULT_MARKET_INDEX_URL
        }

        fun normalizeCustomShortcuts(raw: Map<String, String?>?): Map<String, String> {
            if (raw.isNullOrEmpty()) return emptyMap()
            val result = linkedMapOf<String, String>()
            for ((key, value) in raw) {
                val normalizedKey = key.trim().uppercase()
                val normalizedValue = value?.trim().orEmpty()
                if (normalizedKey.isEmpty() || normalizedValue.isEmpty()) continue
                if (normalizedKey.length > MAX_SHORTCUT_KEY_LENGTH || normalizedValue.length > MAX_SHORTCUT_VALUE_LENGTH) {
                    continue
                }
                if (normalizedKey.any { it.isISOControl() } || normalizedValue.any { it.isISOControl() }) {
                    continue
                }
                result[normalizedKey] = normalizedValue
            }
            return result
        }

        fun normalizePanelIds(raw: List<String?>?, maxCount: Int): List<String> {
            if (raw.isNullOrEmpty() || maxCount <= 0) return emptyList()
            val result = ArrayList<String>(minOf(raw.size, maxCount))
            val seen = HashSet<String>()
            for (item in raw) {
                val trimmed = item?.trim().orEmpty()
                if (trimmed.isEmpty() || trimmed.length > MAX_PANEL_ID_LENGTH) continue
                if (trimmed.any { it.isISOControl() }) continue
                if (seen.add(trimmed)) {
                    result.add(trimmed)
                    if (result.size >= maxCount) break
                }
            }
            return result
        }

        fun normalizeProfileText(raw: String?, maxLength: Int): String {
            if (raw.isNullOrEmpty() || maxLength <= 0) return ""
            val cleaned = buildString(raw.length) {
                for (ch in raw) {
                    if (!ch.isISOControl()) append(ch)
                }
            }.trim()
            return if (cleaned.length <= maxLength) cleaned else cleaned.take(maxLength).trimEnd()
        }

        private fun normalizeDimension(value: Int, defaultValue: Int, min: Int, max: Int): Int {
            if (value <= 0) return defaultValue
            return value.coerceIn(min, max)
        }
    }
}

/** [DesktopConfigStore.loadWithStatus] 的读取结果；[recoveredFromError] 非空表示已从异常文件回退默认配置。 */
data class DesktopConfigLoadResult(
    val config: DesktopConfig,
    val recoveredFromError: String? = null,
)

/**
 * 桌面配置 JSON 持久化。
 *
 * 契约：
 * - 配置文件缺失或空白时返回默认 [DesktopConfig]。
 * - JSON 损坏或不可读时备份为 `*.corrupt-*` 并回退默认配置，不阻塞桌面端冷启动。
 * - 写入先经过同目录唯一临时文件再原子替换，避免进程异常中断留下半截 JSON。
 */
class DesktopConfigStore(private val configPath: Path) {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    @Synchronized
    fun load(): DesktopConfig = loadWithStatus().config

    @Synchronized
    fun loadWithStatus(): DesktopConfigLoadResult {
        if (!Files.isRegularFile(configPath)) {
            return DesktopConfigLoadResult(DesktopConfig())
        }
        val text = try {
            Files.readString(configPath, Charsets.UTF_8)
        } catch (e: Exception) {
            val backup = backupCorruptFile()
            return DesktopConfigLoadResult(
                config = DesktopConfig(),
                recoveredFromError = "桌面配置读取失败，已恢复默认配置" +
                    (backup?.let { "（原文件已备份至 $it）" } ?: ""),
            )
        }
        if (text.isBlank()) {
            return DesktopConfigLoadResult(DesktopConfig())
        }

        val parsed = runCatching {
            gson.fromJson(text, RawDesktopConfig::class.java)
        }.getOrNull()
        if (parsed == null) {
            val backup = backupCorruptFile()
            return DesktopConfigLoadResult(
                config = DesktopConfig(),
                recoveredFromError = "桌面配置文件损坏，已恢复默认配置" +
                    (backup?.let { "（原文件已备份至 $it）" } ?: ""),
            )
        }

        val config = DesktopConfig(
            themeMode = DesktopThemeMode.fromWire(parsed.themeMode),
            windowWidthDp = parsed.windowWidthDp ?: DesktopConfig.DEFAULT_WINDOW_WIDTH_DP,
            windowHeightDp = parsed.windowHeightDp ?: DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP,
            lastTab = parsed.lastTab ?: DesktopConfig.DEFAULT_TAB,
            closeToTray = parsed.closeToTray ?: false,
            reminderEnabled = parsed.reminderEnabled ?: false,
            reminderLeadMinutes = parsed.reminderLeadMinutes ?: DesktopConfig.DEFAULT_REMINDER_LEAD_MINUTES,
            marketIndexUrl = parsed.marketIndexUrl ?: DesktopConfig.DEFAULT_MARKET_INDEX_URL,
            alwaysOnTop = parsed.alwaysOnTop ?: false,
            compactPinMode = parsed.compactPinMode ?: false,
            windowX = parsed.windowX,
            windowY = parsed.windowY,
            autostartEnabled = parsed.autostartEnabled ?: false,
            customShortcuts = DesktopConfig.normalizeCustomShortcuts(parsed.customShortcuts),
            reminderSilence = DesktopReminderSilence(
                start = DesktopReminderSilence.parseTime(parsed.reminderQuietStart),
                end = DesktopReminderSilence.parseTime(parsed.reminderQuietEnd),
                muteWeekends = parsed.reminderMuteWeekends ?: false,
            ),
            writeActionsConsentVersion = parsed.writeActionsConsentVersion ?: 0,
            pinnedPanelIds = DesktopConfig.normalizePanelIds(parsed.pinnedPanelIds, DesktopConfig.MAX_PINNED_PANEL_IDS),
            recentPanelIds = DesktopConfig.normalizePanelIds(parsed.recentPanelIds, DesktopConfig.MAX_RECENT_PANEL_IDS),
            userNickname = parsed.userNickname.orEmpty(),
            userBio = parsed.userBio.orEmpty(),
            avatarUpdatedAtMillis = parsed.avatarUpdatedAtMillis ?: 0L,
        ).normalized()
        return DesktopConfigLoadResult(config)
    }

    @Synchronized
    fun save(config: DesktopConfig) {
        val normalized = config.normalized()
        val absolute = configPath.toAbsolutePath()
        val parent = absolute.parent ?: Path.of(".").toAbsolutePath()
        Files.createDirectories(parent)
        val fileName = absolute.fileName?.toString() ?: "desktop-config.json"
        val temp = Files.createTempFile(parent, "$fileName.", ".tmp")
        try {
            val wire = RawDesktopConfig(
                themeMode = normalized.themeMode.wireName,
                windowWidthDp = normalized.windowWidthDp,
                windowHeightDp = normalized.windowHeightDp,
                lastTab = normalized.lastTab,
                closeToTray = normalized.closeToTray,
                reminderEnabled = normalized.reminderEnabled,
                reminderLeadMinutes = normalized.reminderLeadMinutes,
                marketIndexUrl = normalized.marketIndexUrl,
                alwaysOnTop = normalized.alwaysOnTop,
                compactPinMode = normalized.compactPinMode,
                windowX = normalized.windowX,
                windowY = normalized.windowY,
                autostartEnabled = normalized.autostartEnabled,
                customShortcuts = normalized.customShortcuts.takeIf { it.isNotEmpty() },
                reminderQuietStart = normalized.reminderSilence.start?.let(DesktopReminderSilence::formatTime),
                reminderQuietEnd = normalized.reminderSilence.end?.let(DesktopReminderSilence::formatTime),
                reminderMuteWeekends = normalized.reminderSilence.muteWeekends,
                writeActionsConsentVersion = normalized.writeActionsConsentVersion,
                pinnedPanelIds = normalized.pinnedPanelIds.takeIf { it.isNotEmpty() },
                recentPanelIds = normalized.recentPanelIds.takeIf { it.isNotEmpty() },
                userNickname = normalized.userNickname.takeIf { it.isNotEmpty() },
                userBio = normalized.userBio.takeIf { it.isNotEmpty() },
                avatarUpdatedAtMillis = normalized.avatarUpdatedAtMillis.takeIf { it > 0L },
            )
            Files.writeString(temp, gson.toJson(wire), Charsets.UTF_8)
            try {
                Files.move(
                    temp,
                    absolute,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(temp) }
            throw t
        }
    }

    private fun backupCorruptFile(): Path? {
        val absolute = configPath.toAbsolutePath()
        val parent = absolute.parent ?: return null
        val fileName = absolute.fileName?.toString() ?: "desktop-config.json"
        val backup = parent.resolve("$fileName.corrupt-${System.currentTimeMillis()}-${System.nanoTime()}")
        return runCatching {
            Files.move(absolute, backup, StandardCopyOption.REPLACE_EXISTING)
            backup
        }.getOrNull()
    }

    private data class RawDesktopConfig(
        val themeMode: String? = null,
        val windowWidthDp: Int? = null,
        val windowHeightDp: Int? = null,
        val lastTab: Int? = null,
        val closeToTray: Boolean? = null,
        val reminderEnabled: Boolean? = null,
        val reminderLeadMinutes: Int? = null,
        val marketIndexUrl: String? = null,
        val alwaysOnTop: Boolean? = null,
        val compactPinMode: Boolean? = null,
        val windowX: Int? = null,
        val windowY: Int? = null,
        val autostartEnabled: Boolean? = null,
        val customShortcuts: Map<String, String?>? = null,
        val reminderQuietStart: String? = null,
        val reminderQuietEnd: String? = null,
        val reminderMuteWeekends: Boolean? = null,
        val writeActionsConsentVersion: Int? = null,
        val pinnedPanelIds: List<String?>? = null,
        val recentPanelIds: List<String?>? = null,
        val userNickname: String? = null,
        val userBio: String? = null,
        val avatarUpdatedAtMillis: Long? = null,
    )
}
