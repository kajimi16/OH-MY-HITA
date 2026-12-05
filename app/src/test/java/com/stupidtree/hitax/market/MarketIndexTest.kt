package com.stupidtree.hitax.market

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketIndexTest {

    private val gson = Gson()

    @Test
    fun parsesPluginsAndUiPlugins() {
        val index = gson.fromJson(
            """
            {
              "plugins": [{
                "id": "com.example.hello", "name": "示例", "version": "0.1.0",
                "apiVersion": 2, "url": "hello.dex", "sha256": "abc",
                "entryClass": "com.example.Hello"
              }],
              "uiPlugins": [{
                "id": "com.example.ui", "name": "界面", "version": "0.4.8",
                "url": "https://example.com/ui.apk", "sha256": "def"
              }]
            }
            """.trimIndent(),
            MarketIndex::class.java,
        )

        assertEquals(1, index.plugins.size)
        assertEquals("com.example.hello", index.plugins[0].id)
        assertEquals(1, index.uiPlugins.size)
        assertEquals("https://example.com/ui.apk", index.uiPlugins[0].url)
        assertEquals("def", index.uiPlugins[0].sha256)
    }

    @Test
    fun oldIndexWithoutUiPluginsKeepsEmptyList() {
        val index = gson.fromJson(
            """
            {"plugins":[{"id":"a","name":"A","version":"1","apiVersion":2,
            "url":"a.dex","sha256":"x","entryClass":"A"}]}
            """.trimIndent(),
            MarketIndex::class.java,
        )

        assertEquals(1, index.plugins.size)
        assertTrue(index.uiPlugins.isEmpty())
        // 旧索引没有新增元数据字段，必须有安全的默认值。
        assertNull(index.plugins[0].description)
        assertEquals(0L, index.plugins[0].size)
        assertNull(index.plugins[0].minHostApi)
        assertNull(index.plugins[0].author)
        assertNull(index.plugins[0].tags)
        assertNull(index.plugins[0].repo)
    }

    @Test
    fun parsesPresetAndPluginRefs() {
        val index = gson.fromJson(
            """
            {"presets":[{
              "id":"hita-android-3.1.2","name":"HITA Android 3.1.2",
              "version":"1","source":"HITA_Android v3.1.2","minHostApi":7,
              "plugins":[
                {"id":"com.stupidtree.hitax.timetable","kind":"builtin"},
                {"id":"com.example.ui","kind":"ui","required":false}
              ]
            }]}
            """.trimIndent(),
            MarketIndex::class.java,
        )

        val preset = index.presets!!.single()
        assertEquals("hita-android-3.1.2", preset.id)
        assertEquals(7, preset.minHostApi)
        assertEquals(2, preset.refs().size)
        assertEquals("builtin", preset.refs()[0].normalizedKind())
        assertTrue(preset.refs()[0].isRequired())
        assertEquals("ui", preset.refs()[1].normalizedKind())
        assertEquals(false, preset.refs()[1].isRequired())
    }

    @Test
    fun oldIndexWithoutPresetsKeepsNull() {
        val index = gson.fromJson("""{"plugins":[],"uiPlugins":[]}""", MarketIndex::class.java)
        assertNull(index.presets)
        assertTrue(index.presets.orEmpty().isEmpty())
    }

    @Test
    fun parsesMarketMetadata() {
        val index = gson.fromJson(
            """
            {"uiPlugins":[{
              "id":"a","name":"A","version":"1","url":"a.apk","sha256":"x",
              "author":"someone","tags":["番剧","Bangumi"],
              "repo":"https://github.com/x/y","updatedAt":"2026-11-05"
            }]}
            """.trimIndent(),
            MarketIndex::class.java,
        )

        val entry = index.uiPlugins[0]
        assertEquals("someone", entry.author)
        assertEquals(listOf("番剧", "Bangumi"), entry.tags)
        assertEquals("https://github.com/x/y", entry.repo)
        assertEquals("2026-11-05", entry.updatedAt)
    }

    @Test
    fun parsesFamilyAndPluginVersions() {
        val index = gson.fromJson(
            """
            {"plugins":[{
              "id":"a","name":"A","version":"1.1","apiVersion":7,
              "url":"new.dex","sha256":"new","entryClass":"A",
              "family":"a",
              "versions":[
                {"version":"1.0","url":"old.dex","sha256":"old","apiVersion":7,
                 "entryClass":"A"},
                {"version":"1.1","url":"new.dex","sha256":"new","apiVersion":8,
                 "entryClass":"A8"}
              ]
            }],
            "presets":[{
              "id":"p.331","name":"P","version":"3.3.1",
              "family":"p","plugins":[]
            }]}
            """.trimIndent(),
            MarketIndex::class.java,
        )

        val plugin = index.plugins.single()
        assertEquals("a", plugin.family)
        assertEquals(2, plugin.versionOptions().size)
        val old = plugin.forVersion(plugin.versionOptions().first())
        assertEquals("old.dex", old.url)
        assertEquals(7, old.apiVersion)
        assertEquals("p", index.presets!!.single().familyId())
    }

    @Test
    fun emptyObjectYieldsNoPlugins() {
        val index = gson.fromJson("{}", MarketIndex::class.java)

        assertTrue(index.plugins.isEmpty())
        assertTrue(index.uiPlugins.isEmpty())
    }

    @Test
    fun ignoresDesktopPluginsAndParsesTrustTier() {
        val index = gson.fromJson(
            """
            {
              "plugins": [{
                "id": "com.example.dex", "name": "Dex", "version": "1.0.0",
                "apiVersion": 15, "url": "dex.dex", "sha256": "abc",
                "entryClass": "com.example.Dex", "trustTier": "verified"
              }],
              "uiPlugins": [{
                "id": "com.example.ui", "name": "UI", "version": "1.0.0",
                "url": "ui.apk", "sha256": "def", "trustTier": "community"
              }],
              "desktopPlugins": [{
                "id": "com.example.desktop", "name": "Desktop", "version": "1.0.0",
                "url": "desktop.jar", "sha256": "ghi", "trustTier": "official"
              }]
            }
            """.trimIndent(),
            MarketIndex::class.java,
        )

        assertEquals(1, index.plugins.size)
        assertEquals(TrustTier.VERIFIED, index.plugins.single().effectiveTrustTier())
        assertEquals(1, index.uiPlugins.size)
        assertEquals(TrustTier.COMMUNITY, index.uiPlugins.single().effectiveTrustTier())
    }

    @Test
    fun parsesNextPresetAndUiNextVersions() {
        val index = gson.fromJson(
            """
            {
              "uiPlugins": [{
                "schema": 2,
                "id": "com.stupidtree.hita.ui.next.today",
                "type": "ui",
                "name": "今日",
                "version": "0.1.0",
                "trustTier": "official",
                "requiresApi": 15,
                "apiVersion": 15,
                "minHostApi": 15,
                "url": "https://example.invalid/ui-next-today.apk",
                "sha256": "${"a".repeat(64)}",
                "versions": [{
                  "version": "0.1.0",
                  "url": "https://example.invalid/ui-next-today.apk",
                  "sha256": "${"a".repeat(64)}",
                  "requiresApi": 15
                }]
              }],
              "presets": [{
                "id": "oh-my-hita-next",
                "name": "OH-MY-HITA Next",
                "version": "0.1.0",
                "minHostApi": 15,
                "shell": "oh-my-hita-next",
                "plugins": [
                  {"id": "com.stupidtree.hita.ui.next.today", "kind": "ui", "required": true}
                ],
                "tabs": [
                  {"id": "com.stupidtree.hita.ui.next.today", "title": "今日", "order": 0, "iconAsset": "builtin:today", "required": true}
                ]
              }]
            }
            """.trimIndent(),
            MarketIndex::class.java,
        )

        val ui = index.uiPlugins.single()
        assertEquals(TrustTier.OFFICIAL, ui.effectiveTrustTier())
        assertEquals(1, ui.versionOptions().size)
        val preset = index.presets!!.single()
        assertEquals("oh-my-hita-next", preset.shell)
        assertEquals(true, preset.tabs!!.single().required)
        assertEquals("builtin:today", preset.tabs!!.single().iconAsset)
    }
}
