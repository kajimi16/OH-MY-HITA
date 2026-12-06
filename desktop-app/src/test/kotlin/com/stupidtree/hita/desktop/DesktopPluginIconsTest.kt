package com.stupidtree.hita.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPluginIconsTest {

    private val officialPluginIds = listOf(
        "com.stupidtree.hita.desktop.campus",
        "com.stupidtree.hita.desktop.eas.hitsz",
        "com.stupidtree.hita.desktop.homework",
        "com.stupidtree.hita.desktop.ai",
        "com.stupidtree.hita.desktop.score",
        "com.stupidtree.hita.desktop.resources",
        "com.stupidtree.hita.desktop.career",
        "com.stupidtree.hita.desktop.campusnet",
        "com.stupidtree.hita.desktop.portal",
        "com.stupidtree.hita.desktop.eas.advanced",
        "com.stupidtree.hita.desktop.affairs",
        "com.stupidtree.hita.desktop.hiagent",
        "com.stupidtree.hita.desktop.utsz",
        "com.stupidtree.hita.desktop.focus",
        "com.stupidtree.hita.desktop.sample",
    )

    @Test
    fun allOfficialPluginsAndHostFallbackVectorsAreDistinctAndValid() {
        val resolvedSpecs = officialPluginIds.map { pluginId ->
            val spec = DesktopIcons.pluginIconFor(pluginId)
            assertNotNull("Expected custom icon for $pluginId", spec)
            spec!!
        }

        val distinctNames = resolvedSpecs.map { it.icon.name }.toSet()
        assertEquals(officialPluginIds.size, distinctNames.size)

        resolvedSpecs.forEach { spec ->
            assertEquals(24.dp, spec.icon.defaultWidth)
            assertEquals(24.dp, spec.icon.defaultHeight)
            assertTrue("Expected non-empty vector root for ${spec.icon.name}", spec.icon.root.size > 0)
            assertNotEquals(
                "Expected distinct light/dark accent for ${spec.icon.name}",
                spec.accent(isDark = false),
                spec.accent(isDark = true),
            )
        }

        listOf(DesktopIcons.BrandHita, DesktopIcons.PluginPuzzle).forEach { icon ->
            assertEquals(24.dp, icon.defaultWidth)
            assertEquals(24.dp, icon.defaultHeight)
            assertTrue("Expected non-empty vector root for ${icon.name}", icon.root.size > 0)
        }
    }

    @Test
    fun unknownPluginFallsBackToNullSpec() {
        assertNull(DesktopIcons.pluginIconFor("com.example.thirdparty.plugin"))
        assertNull(DesktopIcons.pluginIconFor("   "))
    }

    @Test
    fun desktopPluginAndVectorBadgesRenderCleanlyInLightAndDarkThemes() {
        listOf(DesktopThemeMode.LIGHT, DesktopThemeMode.DARK).forEach { mode ->
            val scene = ImageComposeScene(width = 800, height = 120) {
                DesktopTheme(mode) {
                    val palette = DesktopDesign.palette
                    Row {
                        DesktopVectorBadge(
                            icon = DesktopIcons.BrandHita,
                            accent = palette.primary,
                            contentDescription = "OH-MY-HITA",
                            size = 26.dp,
                            selected = true,
                        )
                        officialPluginIds.forEach { id ->
                            DesktopPluginBadge(
                                pluginId = id,
                                label = id,
                                size = 24.dp,
                                selected = id == "com.stupidtree.hita.desktop.utsz",
                            )
                        }
                        DesktopPluginBadge(
                            pluginId = "com.example.custom",
                            label = "Custom Plugin",
                            size = 40.dp,
                        )
                    }
                }
            }
            try {
                val image = scene.render()
                assertTrue(image.width > 0 && image.height > 0)
            } finally {
                scene.close()
            }
        }
    }
}
