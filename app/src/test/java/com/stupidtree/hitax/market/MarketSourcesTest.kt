package com.stupidtree.hitax.market

import com.stupidtree.hitax.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketSourcesTest {

    @Test
    fun defaultSourceReflectsBuildConfigPluginIndexUrl() {
        val source = MarketSources.defaultSource()
        assertEquals(BuildConfig.PLUGIN_INDEX_URL, source.url)
        assertTrue(source.enabled)
        val expectedName = if (BuildConfig.PLUGIN_INDEX_URL.isBlank()) "内置官方源" else "默认官方源"
        assertEquals(expectedName, source.name)
        assertTrue(MarketSources.isDefault(source))
        assertFalse(MarketSources.isCustomSourceUrl(source.url))
        assertFalse(MarketSources.isCustomSourceUrl(MarketSources.LOCAL_INSTALL_SOURCE))
        assertFalse(MarketSources.isCustomSourceUrl(""))
    }

    @Test
    fun filterCustomSourcesDropsEntriesMatchingDefaultUrl() {
        val official = "https://raw.githubusercontent.com/oh-my-hita/registry/main/registry/index.json"
        val community = "https://community.example.invalid/index.json"
        val custom = listOf(
            MarketSource(name = "旧手动官方源", url = official, enabled = true),
            MarketSource(name = "社区源", url = community, enabled = false),
        )

        val filtered = MarketSources.filterCustomSources(custom, defaultUrl = official)
        assertEquals(listOf(MarketSource(name = "社区源", url = community, enabled = false)), filtered)

        val keptWhenBlank = MarketSources.filterCustomSources(custom, defaultUrl = "")
        assertEquals(custom, keptWhenBlank)
    }
}
