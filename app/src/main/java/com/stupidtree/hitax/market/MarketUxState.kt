package com.stupidtree.hitax.market

import com.stupidtree.hitax.uiplugin.InstalledUiPlugin
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 已装插件更新检查汇总（纯数据模型，不依赖 Android 框架，便于 JVM 单测）。
 *
 * 跳过通过本地侧载（`"local"`）安装的插件，避免开发/自编译版本被远端索引误报或静默覆盖。
 */
data class MarketUpdateSummary(
    val checkedCount: Int = 0,
    val skippedLocalCount: Int = 0,
    val updatableUiIds: Set<String> = emptySet(),
    val updatableDexIds: Set<String> = emptySet(),
    val externalUpdatableCount: Int = 0,
) {
    val totalUpdatable: Int
        get() = updatableUiIds.size + updatableDexIds.size + externalUpdatableCount.coerceAtLeast(0)

    val hasUpdates: Boolean
        get() = totalUpdatable > 0

    val hasCheckablePlugins: Boolean
        get() = checkedCount > 0

    companion object {
        val EMPTY = MarketUpdateSummary()

        /**
         * 基于已装与远端索引快照精确计算可更新集合，按 SemVer 比较并跳过 [localInstalledIds]。
         */
        fun compute(
            installedUi: List<InstalledUiPlugin>,
            availableUi: List<UiMarketPlugin>,
            installedDex: List<MarketPlugin>,
            availableDex: List<MarketPlugin>,
            localInstalledIds: Set<String>,
            externalUpdatableCount: Int = 0,
        ): MarketUpdateSummary {
            val bestUiById = LinkedHashMap<String, UiMarketPlugin>()
            availableUi.forEach { candidate ->
                val existing = bestUiById[candidate.id]
                if (existing == null || PluginVersion.isNewer(candidate.version, existing.version)) {
                    bestUiById[candidate.id] = candidate
                }
            }

            val bestDexById = LinkedHashMap<String, MarketPlugin>()
            availableDex.forEach { candidate ->
                val existing = bestDexById[candidate.id]
                if (existing == null || PluginVersion.isNewer(candidate.version, existing.version)) {
                    bestDexById[candidate.id] = candidate
                }
            }

            var checked = 0
            var skippedLocal = 0
            val updatableUi = LinkedHashSet<String>()
            val updatableDex = LinkedHashSet<String>()

            installedUi.distinctBy { it.id }.forEach { installed ->
                if (installed.id in localInstalledIds) {
                    skippedLocal++
                    return@forEach
                }
                checked++
                val remote = bestUiById[installed.id] ?: return@forEach
                if (PluginVersion.isNewer(remote.version, installed.version)) {
                    updatableUi += installed.id
                }
            }

            installedDex.distinctBy { it.id }.forEach { installed ->
                if (installed.id in localInstalledIds) {
                    skippedLocal++
                    return@forEach
                }
                checked++
                val remote = bestDexById[installed.id] ?: return@forEach
                if (PluginVersion.isNewer(remote.version, installed.version)) {
                    updatableDex += installed.id
                }
            }

            return MarketUpdateSummary(
                checkedCount = checked,
                skippedLocalCount = skippedLocal,
                updatableUiIds = updatableUi,
                updatableDexIds = updatableDex,
                externalUpdatableCount = externalUpdatableCount.coerceAtLeast(0),
            )
        }

        /**
         * 从界面渲染用的 [MarketState] 推导一致的更新汇总，保证 Tab 角标与汇总栏数字严格一致。
         */
        fun fromMarketState(state: MarketState): MarketUpdateSummary {
            val bestUiById = LinkedHashMap<String, UiMarketPlugin>()
            state.availableUi.forEach { candidate ->
                val existing = bestUiById[candidate.id]
                if (existing == null || PluginVersion.isNewer(candidate.version, existing.version)) {
                    bestUiById[candidate.id] = candidate
                }
            }

            var checked = 0
            var skippedLocal = 0
            val updatableUi = LinkedHashSet<String>()
            val updatableDex = LinkedHashSet<String>()

            state.installedUi.distinctBy { it.id }.forEach { installed ->
                if (installed.id in state.localInstalledIds) {
                    skippedLocal++
                    return@forEach
                }
                checked++
                val remote = bestUiById[installed.id] ?: return@forEach
                if (PluginVersion.isNewer(remote.version, installed.version)) {
                    updatableUi += installed.id
                }
            }

            state.dex
                .filter { it.installed }
                .distinctBy { it.entry.id }
                .forEach { item ->
                    val id = item.entry.id
                    if (id in state.localInstalledIds) {
                        skippedLocal++
                        return@forEach
                    }
                    checked++
                    if (item.localOnly) return@forEach
                    val hasUpdate = if (!item.installedVersion.isNullOrBlank()) {
                        PluginVersion.isNewer(item.entry.version, item.installedVersion)
                    } else {
                        item.update
                    }
                    if (hasUpdate) {
                        updatableDex += id
                    }
                }

            return MarketUpdateSummary(
                checkedCount = checked,
                skippedLocalCount = skippedLocal,
                updatableUiIds = updatableUi,
                updatableDexIds = updatableDex,
                externalUpdatableCount = state.pendingUpdates.coerceAtLeast(0),
            )
        }
    }
}

/** 一次显式「检查更新」的结果状态。 */
sealed class UpdateCheckOutcome {
    data class Success(
        val summary: MarketUpdateSummary,
        val checkedAtMillis: Long,
    ) : UpdateCheckOutcome()

    data class Offline(
        val summary: MarketUpdateSummary,
        val cachedAtMillis: Long?,
    ) : UpdateCheckOutcome()

    data class Failure(
        val reason: String,
    ) : UpdateCheckOutcome()

    /** 生成用于 Snackbar / 反馈条的可读中文提示。 */
    fun formatFeedbackMessage(): String = when (this) {
        is Failure -> "检查更新失败：$reason"
        is Offline -> {
            if (summary.totalUpdatable > 0) {
                "网络不可用，已从本地缓存发现 ${summary.totalUpdatable} 个可更新"
            } else {
                "网络不可用，已使用本地缓存检查 ${summary.checkedCount} 个插件"
            }
        }
        is Success -> when {
            summary.checkedCount == 0 && summary.skippedLocalCount == 0 ->
                "暂无可检查更新的已安装插件"
            summary.checkedCount == 0 && summary.skippedLocalCount > 0 ->
                "已跳过 ${summary.skippedLocalCount} 个本地导入插件，无远程可更新项"
            summary.totalUpdatable > 0 -> {
                val base = "已检查 ${summary.checkedCount} 个插件，发现 ${summary.totalUpdatable} 个可更新"
                if (summary.skippedLocalCount > 0) {
                    "$base（已跳过 ${summary.skippedLocalCount} 个本地导入）"
                } else {
                    base
                }
            }
            else -> {
                val base = "已检查 ${summary.checkedCount} 个插件，全部均为最新版本"
                if (summary.skippedLocalCount > 0) {
                    "$base（已跳过 ${summary.skippedLocalCount} 个本地导入）"
                } else {
                    base
                }
            }
        }
    }
}

/** 顶部离线缓存提示横幅的状态模型。 */
data class OfflineCacheBannerState(
    val visible: Boolean,
    val cachedAtMillis: Long?,
    val offlineSourceNames: List<String> = emptyList(),
) {
    companion object {
        val HIDDEN = OfflineCacheBannerState(visible = false, cachedAtMillis = null)

        /**
         * 当至少一个插件源回退到本地 [IndexCache] 时展示横幅；
         * 多源同时回退时取最早的有效缓存时间，避免高估数据时效。
         */
        fun from(
            anyFromCache: Boolean,
            cachedTimestamps: List<Long>,
            offlineSourceNames: List<String> = emptyList(),
        ): OfflineCacheBannerState {
            if (!anyFromCache) return HIDDEN
            val oldestValid = cachedTimestamps.filter { it > 0L }.minOrNull()
            return OfflineCacheBannerState(
                visible = true,
                cachedAtMillis = oldestValid,
                offlineSourceNames = offlineSourceNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            )
        }
    }
}

/** 缓存同步时间的可读格式化器（支持注入当前时间与时区以便确定性单测）。 */
object MarketTimeFormat {
    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS

    fun formatCacheTime(
        cachedAtMillis: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (cachedAtMillis == null || cachedAtMillis <= 0L) return "未知时间"
        val delta = nowMillis - cachedAtMillis
        if (delta < MINUTE_MS) return "刚刚"
        if (delta < HOUR_MS) {
            val minutes = (delta / MINUTE_MS).coerceAtLeast(1L)
            return "${minutes} 分钟前"
        }
        val cachedDate = Date(cachedAtMillis)
        if (delta < DAY_MS) {
            val hours = (delta / HOUR_MS).coerceAtLeast(1L)
            val hm = SimpleDateFormat("HH:mm", Locale.CHINA).apply { this.timeZone = timeZone }
            return "${hours} 小时前（${hm.format(cachedDate)}）"
        }
        val nowCal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val cachedCal = Calendar.getInstance(timeZone).apply { timeInMillis = cachedAtMillis }
        val pattern = if (nowCal.get(Calendar.YEAR) == cachedCal.get(Calendar.YEAR)) {
            "MM-dd HH:mm"
        } else {
            "yyyy-MM-dd HH:mm"
        }
        return SimpleDateFormat(pattern, Locale.CHINA).apply { this.timeZone = timeZone }.format(cachedDate)
    }
}
