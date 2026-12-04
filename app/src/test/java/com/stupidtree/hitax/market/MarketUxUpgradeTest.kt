package com.stupidtree.hitax.market

import android.content.ComponentName
import com.stupidtree.hitax.plugin.BuiltinPluginManager
import com.stupidtree.hitax.uiplugin.InstalledUiPlugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MarketUxUpgradeTest {

    private val officialUi = UiMarketPlugin(
        id = "ui.official",
        name = "官方课表界面",
        version = "1.2.0",
        url = "official.apk",
        sha256 = "a".repeat(64),
        author = "OH-MY-HITA",
        tags = listOf("课表"),
        trustTier = "official",
    )

    private val verifiedUi = UiMarketPlugin(
        id = "ui.verified",
        name = "认证番剧组件",
        version = "2.0.0",
        url = "verified.apk",
        sha256 = "b".repeat(64),
        author = "Partner",
        tags = listOf("番剧"),
        trustTier = "verified",
    )

    private val communityUi = UiMarketPlugin(
        id = "ui.community",
        name = "社区绩点助手",
        version = "1.0.0",
        url = "community.apk",
        sha256 = "c".repeat(64),
        author = "StudentDev",
        tags = listOf("成绩", "课表"),
        trustTier = "community",
    )

    private val officialDex = MarketPlugin(
        id = "dex.official",
        name = "教务核心",
        version = "0.4.0",
        apiVersion = 15,
        url = "eas.dex",
        sha256 = "d".repeat(64),
        entryClass = "EasPlugin",
        repo = "https://github.com/oh-my-hita/official-plugins",
    )

    private val verifiedDex = MarketPlugin(
        id = "dex.verified",
        name = "认证工具逻辑",
        version = "1.5.0",
        apiVersion = 15,
        url = "verified.dex",
        sha256 = "e".repeat(64),
        entryClass = "VerifiedPlugin",
        trustTier = "verified",
    )

    private val communityDex = MarketPlugin(
        id = "dex.community",
        name = "社区实验逻辑",
        version = "0.9.0",
        apiVersion = 15,
        url = "community.dex",
        sha256 = "f".repeat(64),
        entryClass = "CommunityPlugin",
        trustTier = "community",
    )

    private val officialPreset = MarketPreset(
        id = "preset.official",
        name = "官方标准组合",
        version = "1.0.0",
        tags = listOf("official"),
        plugins = listOf(PresetPluginRef("dex.official", "dex")),
    )

    private val communityPreset = MarketPreset(
        id = "preset.community",
        name = "社区极简组合",
        version = "1.0.0",
        tags = listOf("community"),
        plugins = listOf(PresetPluginRef("dex.community", "dex")),
    )

    // ---- 1. 信任等级筛选（可与类型/状态/关键词组合） ----

    @Test
    fun filtersCountAndNormalizationPreserveTrustAcrossTabs() {
        val base = MarketFilters(
            kind = MarketKind.APK,
            status = MarketStatus.ENABLED,
            trust = MarketTrustFilter.VERIFIED,
        )
        assertEquals(3, base.activeCount())

        val explore = base.normalized(MarketTab.EXPLORE)
        assertEquals(MarketKind.ALL, explore.kind)
        assertEquals(MarketStatus.ALL, explore.status)
        assertEquals(MarketTrustFilter.VERIFIED, explore.trust)
        assertEquals(1, explore.activeCount())

        val updates = MarketFilters(
            kind = MarketKind.UI,
            status = MarketStatus.INSTALLED,
            trust = MarketTrustFilter.OFFICIAL,
        ).normalized(MarketTab.UPDATES)
        assertEquals(MarketKind.UI, updates.kind)
        assertEquals(MarketStatus.ALL, updates.status)
        assertEquals(MarketTrustFilter.OFFICIAL, updates.trust)
        assertEquals(2, updates.activeCount())
    }

    @Test
    fun exploreTrustFilterComposesWithKindStatusAndSearchQuery() {
        val installedOfficialUi = InstalledUiPlugin(
            id = "ui.official",
            name = "官方课表界面",
            version = "1.1.0",
            entryClass = "OfficialUi",
            apkPath = "/tmp/official.apk",
            sha256 = "1".repeat(64),
            enabled = true,
        )
        val installedCommunityUi = InstalledUiPlugin(
            id = "ui.community",
            name = "社区绩点助手",
            version = "1.0.0",
            entryClass = "CommunityUi",
            apkPath = "/tmp/community.apk",
            sha256 = "2".repeat(64),
            enabled = true,
        )
        val state = MarketState(
            presets = listOf(officialPreset, communityPreset),
            availableUi = listOf(officialUi, verifiedUi, communityUi),
            installedUi = listOf(installedOfficialUi, installedCommunityUi),
            dex = listOf(
                PluginMarketViewModel.Item(officialDex, installed = false, enabled = false),
                PluginMarketViewModel.Item(verifiedDex, installed = false, enabled = false),
                PluginMarketViewModel.Item(communityDex, installed = true, enabled = true, update = false),
            ),
        )

        val officialRows = MarketListBuilder.build(
            tab = MarketTab.EXPLORE,
            filters = MarketFilters(trust = MarketTrustFilter.OFFICIAL),
            query = "",
            state = state,
        )
        assertEquals(listOf("preset.official"), officialRows.filterIsInstance<MarketItem.Preset>().map { it.preset.id })
        assertEquals(listOf("ui.official"), officialRows.filterIsInstance<MarketItem.Ui>().map { it.plugin.id })
        assertEquals(listOf("dex.official"), officialRows.filterIsInstance<MarketItem.Dex>().map { it.item.entry.id })

        val verifiedRows = MarketListBuilder.build(
            tab = MarketTab.EXPLORE,
            filters = MarketFilters(trust = MarketTrustFilter.VERIFIED),
            query = "",
            state = state,
        )
        assertTrue(verifiedRows.filterIsInstance<MarketItem.Preset>().isEmpty())
        assertEquals(listOf("ui.verified"), verifiedRows.filterIsInstance<MarketItem.Ui>().map { it.plugin.id })
        assertEquals(listOf("dex.verified"), verifiedRows.filterIsInstance<MarketItem.Dex>().map { it.item.entry.id })

        // 组合交集：社区 + 界面插件 + 已安装 + 搜索关键词 "课表"
        val composed = MarketListBuilder.build(
            tab = MarketTab.EXPLORE,
            filters = MarketFilters(
                kind = MarketKind.UI,
                status = MarketStatus.INSTALLED,
                trust = MarketTrustFilter.COMMUNITY,
            ),
            query = "课表",
            state = state,
        )
        assertEquals(listOf("ui.community"), composed.filterIsInstance<MarketItem.Ui>().map { it.plugin.id })
        assertTrue(composed.filterIsInstance<MarketItem.Dex>().isEmpty())
        assertTrue(composed.filterIsInstance<MarketItem.Preset>().isEmpty())
    }

    @Test
    fun installedTrustFilterHandlesBuiltinOfficialAndApkCommunity() {
        val builtin = BuiltinPluginManager.Row("builtin.timetable", "内置课表", installed = true)
        val apk = ApkPlugin(
            id = "apk.custom",
            packageName = "org.example.apk",
            name = "第三方独立插件",
            versionName = "1.0",
            apiVersion = 15,
            entry = ComponentName("org.example.apk", "org.example.apk.Main"),
        )
        val state = MarketState(
            availableUi = listOf(officialUi, verifiedUi),
            installedUi = listOf(
                InstalledUiPlugin("ui.official", "官方课表界面", "1.2.0", "A", "/a", "1".repeat(64), enabled = true),
                InstalledUiPlugin("ui.verified", "认证番剧组件", "2.0.0", "B", "/b", "2".repeat(64), enabled = true),
            ),
            dex = listOf(
                PluginMarketViewModel.Item(communityDex, installed = true, enabled = false),
            ),
            builtins = listOf(builtin),
            apk = listOf(apk),
        )

        val official = MarketListBuilder.build(
            MarketTab.INSTALLED,
            MarketFilters(trust = MarketTrustFilter.OFFICIAL),
            "",
            state,
        )
        assertEquals(listOf("ui.official"), official.filterIsInstance<MarketItem.Ui>().map { it.plugin.id })
        assertEquals(listOf("builtin.timetable"), official.filterIsInstance<MarketItem.Builtin>().map { it.row.id })
        assertTrue(official.filterIsInstance<MarketItem.Apk>().isEmpty())
        assertTrue(official.filterIsInstance<MarketItem.Dex>().isEmpty())

        val community = MarketListBuilder.build(
            MarketTab.INSTALLED,
            MarketFilters(trust = MarketTrustFilter.COMMUNITY),
            "",
            state,
        )
        assertEquals(listOf("dex.community"), community.filterIsInstance<MarketItem.Dex>().map { it.item.entry.id })
        assertEquals(listOf("apk.custom"), community.filterIsInstance<MarketItem.Apk>().map { it.plugin.id })
        assertTrue(community.filterIsInstance<MarketItem.Builtin>().isEmpty())
        assertTrue(community.filterIsInstance<MarketItem.Ui>().isEmpty())
    }

    @Test
    fun updatesTabFiltersByTrustAndExcludesLocalSideloadedBuilds() {
        val state = MarketState(
            availableUi = listOf(
                officialUi.copy(version = "2.0.0"),
                communityUi.copy(version = "9.9.9"),
            ),
            installedUi = listOf(
                InstalledUiPlugin("ui.official", "官方课表界面", "1.0.0", "A", "/a", "1".repeat(64), enabled = true),
                InstalledUiPlugin("ui.community", "社区绩点助手", "1.0.0", "C", "/c", "2".repeat(64), enabled = true),
            ),
            dex = listOf(
                PluginMarketViewModel.Item(
                    entry = verifiedDex.copy(version = "2.0.0"),
                    installed = true,
                    enabled = true,
                    update = true,
                    installedVersion = "1.5.0",
                ),
                PluginMarketViewModel.Item(
                    entry = communityDex.copy(version = "5.0.0"),
                    installed = true,
                    enabled = true,
                    update = true,
                    installedVersion = "0.9.0",
                ),
            ),
            localInstalledIds = setOf("ui.community", "dex.community"),
        )

        val allUpdates = MarketListBuilder.build(MarketTab.UPDATES, MarketFilters(), "", state)
        assertEquals(listOf("ui.official"), allUpdates.filterIsInstance<MarketItem.Ui>().map { it.plugin.id })
        assertEquals(listOf("dex.verified"), allUpdates.filterIsInstance<MarketItem.Dex>().map { it.item.entry.id })

        val verifiedOnly = MarketListBuilder.build(
            MarketTab.UPDATES,
            MarketFilters(trust = MarketTrustFilter.VERIFIED),
            "",
            state,
        )
        assertTrue(verifiedOnly.filterIsInstance<MarketItem.Ui>().isEmpty())
        assertEquals(listOf("dex.verified"), verifiedOnly.filterIsInstance<MarketItem.Dex>().map { it.item.entry.id })
    }

    // ---- 2. 已装插件一键检查更新汇总与本地侧载跳过 ----

    @Test
    fun updateSummaryComputesSemVerUpdatesAndSkipsLocalSideloads() {
        val installedUi = listOf(
            // 1.0.0 -> 1.10.0（数字段 SemVer 更新）
            InstalledUiPlugin("ui.semver", "SemVer UI", "1.2.0", "A", "/a", "1".repeat(64), enabled = true),
            // 1.0.0-beta.1 -> 1.0.0（预发布升正式版）
            InstalledUiPlugin("ui.prerelease", "Beta UI", "1.0.0-beta.1", "B", "/b", "2".repeat(64), enabled = true),
            // 已是最新版本
            InstalledUiPlugin("ui.latest", "Latest UI", "2.0.0", "C", "/c", "3".repeat(64), enabled = true),
            // 远端版本更旧，不应提示更新
            InstalledUiPlugin("ui.ahead", "Ahead UI", "3.0.0", "D", "/d", "4".repeat(64), enabled = true),
            // 本地侧载开发版：即便远端版本 9.9.9 也必须跳过
            InstalledUiPlugin("ui.local", "Local Dev UI", "0.1.0", "L", "/l", "5".repeat(64), enabled = true),
        )
        val availableUi = listOf(
            officialUi.copy(id = "ui.semver", version = "1.10.0"),
            officialUi.copy(id = "ui.prerelease", version = "1.0.0"),
            officialUi.copy(id = "ui.latest", version = "v2.0.0"),
            officialUi.copy(id = "ui.ahead", version = "2.9.9"),
            communityUi.copy(id = "ui.local", version = "9.9.9"),
        )
        val installedDex = listOf(
            officialDex.copy(id = "dex.updatable", version = "0.3.5"),
            verifiedDex.copy(id = "dex.same", version = "1.5.0"),
            communityDex.copy(id = "dex.local", version = "0.1.0"),
        )
        val availableDex = listOf(
            officialDex.copy(id = "dex.updatable", version = "0.3.6"),
            verifiedDex.copy(id = "dex.same", version = "1.5.0"),
            communityDex.copy(id = "dex.local", version = "8.8.8"),
        )

        val summary = MarketUpdateSummary.compute(
            installedUi = installedUi,
            availableUi = availableUi,
            installedDex = installedDex,
            availableDex = availableDex,
            localInstalledIds = setOf("ui.local", "dex.local"),
            externalUpdatableCount = 1,
        )

        assertEquals(6, summary.checkedCount)
        assertEquals(2, summary.skippedLocalCount)
        assertEquals(setOf("ui.semver", "ui.prerelease"), summary.updatableUiIds)
        assertEquals(setOf("dex.updatable"), summary.updatableDexIds)
        assertEquals(1, summary.externalUpdatableCount)
        assertEquals(4, summary.totalUpdatable)
        assertTrue(summary.hasUpdates)
    }

    @Test
    fun updateSummaryFromMarketStateMatchesExactCountsAndSkipsLocal() {
        val state = MarketState(
            availableUi = listOf(
                officialUi.copy(version = "1.3.0"),
                communityUi.copy(version = "9.0.0"),
            ),
            installedUi = listOf(
                InstalledUiPlugin("ui.official", "官方课表界面", "1.2.0", "A", "/a", "1".repeat(64), enabled = true),
                InstalledUiPlugin("ui.community", "社区绩点助手", "1.0.0", "C", "/c", "2".repeat(64), enabled = true),
            ),
            dex = listOf(
                PluginMarketViewModel.Item(
                    entry = officialDex.copy(version = "0.5.0"),
                    installed = true,
                    enabled = true,
                    update = true,
                    installedVersion = "0.4.0",
                ),
                PluginMarketViewModel.Item(
                    entry = verifiedDex.copy(version = "1.5.0"),
                    installed = false,
                    enabled = false,
                    update = false,
                ),
                PluginMarketViewModel.Item(
                    entry = communityDex.copy(version = "9.9.9"),
                    installed = true,
                    enabled = true,
                    update = true,
                    installedVersion = "0.1.0",
                ),
            ),
            pendingUpdates = 2,
            localInstalledIds = setOf("ui.community", "dex.community"),
        )

        val summary = MarketUpdateSummary.fromMarketState(state)
        assertEquals(2, summary.checkedCount)
        assertEquals(2, summary.skippedLocalCount)
        assertEquals(setOf("ui.official"), summary.updatableUiIds)
        assertEquals(setOf("dex.official"), summary.updatableDexIds)
        assertEquals(4, summary.totalUpdatable)
    }

    @Test
    fun updateCheckOutcomeFormatsReadableFeedbackMessages() {
        val withUpdates = UpdateCheckOutcome.Success(
            summary = MarketUpdateSummary(
                checkedCount = 5,
                skippedLocalCount = 1,
                updatableUiIds = setOf("ui.a"),
                updatableDexIds = setOf("dex.b"),
            ),
            checkedAtMillis = 1_000L,
        )
        assertEquals(
            "已检查 5 个插件，发现 2 个可更新（已跳过 1 个本地导入）",
            withUpdates.formatFeedbackMessage(),
        )

        val upToDate = UpdateCheckOutcome.Success(
            summary = MarketUpdateSummary(checkedCount = 3),
            checkedAtMillis = 1_000L,
        )
        assertEquals("已检查 3 个插件，全部均为最新版本", upToDate.formatFeedbackMessage())

        val empty = UpdateCheckOutcome.Success(MarketUpdateSummary.EMPTY, checkedAtMillis = 1_000L)
        assertEquals("暂无可检查更新的已安装插件", empty.formatFeedbackMessage())

        val localOnly = UpdateCheckOutcome.Success(
            MarketUpdateSummary(checkedCount = 0, skippedLocalCount = 2),
            checkedAtMillis = 1_000L,
        )
        assertEquals("已跳过 2 个本地导入插件，无远程可更新项", localOnly.formatFeedbackMessage())

        val offlineWithUpdates = UpdateCheckOutcome.Offline(
            summary = MarketUpdateSummary(checkedCount = 2, updatableUiIds = setOf("ui.a")),
            cachedAtMillis = 1_000L,
        )
        assertTrue(offlineWithUpdates.formatFeedbackMessage().contains("发现 1 个可更新"))

        val failure = UpdateCheckOutcome.Failure("timeout")
        assertEquals("检查更新失败：timeout", failure.formatFeedbackMessage())
    }

    // ---- 3. 离线缓存提示横幅状态映射与时间格式化 ----

    @Test
    fun offlineCacheBannerStateHidesWhenOnlineAndUsesOldestValidCacheTimestamp() {
        val online = OfflineCacheBannerState.from(
            anyFromCache = false,
            cachedTimestamps = listOf(100_000L),
            offlineSourceNames = listOf("默认官方源"),
        )
        assertFalse(online.visible)
        assertNull(online.cachedAtMillis)
        assertTrue(online.offlineSourceNames.isEmpty())

        val multiOffline = OfflineCacheBannerState.from(
            anyFromCache = true,
            cachedTimestamps = listOf(0L, 2_000_000L, 1_500_000L, -5L),
            offlineSourceNames = listOf("默认官方源", "社区源", "默认官方源", " "),
        )
        assertTrue(multiOffline.visible)
        assertEquals(1_500_000L, multiOffline.cachedAtMillis)
        assertEquals(listOf("默认官方源", "社区源"), multiOffline.offlineSourceNames)

        val unknownTime = OfflineCacheBannerState.from(
            anyFromCache = true,
            cachedTimestamps = listOf(0L),
        )
        assertTrue(unknownTime.visible)
        assertNull(unknownTime.cachedAtMillis)
    }

    @Test
    fun marketTimeFormatFormatsRelativeAndAbsoluteCacheTimestampsDeterministically() {
        val tz = TimeZone.getTimeZone("GMT+8")
        fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
            Calendar.getInstance(tz).apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, second)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

        val now = millis(2026, 12, 4, 15, 30, 0)

        assertEquals("未知时间", MarketTimeFormat.formatCacheTime(null, now, tz))
        assertEquals("未知时间", MarketTimeFormat.formatCacheTime(0L, now, tz))
        assertEquals("刚刚", MarketTimeFormat.formatCacheTime(now - 25_000L, now, tz))
        assertEquals("刚刚", MarketTimeFormat.formatCacheTime(now + 10_000L, now, tz))
        assertEquals("12 分钟前", MarketTimeFormat.formatCacheTime(now - 12 * 60_000L, now, tz))
        assertEquals(
            "3 小时前（12:30）",
            MarketTimeFormat.formatCacheTime(millis(2026, 12, 4, 12, 30), now, tz),
        )
        assertEquals(
            "11-28 09:05",
            MarketTimeFormat.formatCacheTime(millis(2026, 11, 28, 9, 5), now, tz),
        )
        assertEquals(
            "2025-12-31 23:59",
            MarketTimeFormat.formatCacheTime(millis(2025, 12, 31, 23, 59), now, tz),
        )
    }
}
