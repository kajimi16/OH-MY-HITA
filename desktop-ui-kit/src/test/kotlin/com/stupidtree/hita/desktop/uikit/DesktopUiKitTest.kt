package com.stupidtree.hita.desktop.uikit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopUiKitTest {

    @Test
    fun lightAndDarkTokensHaveConsistentThemePolarityAndDistinctSurfaces() {
        assertTrue(LightPluginUiTokens.isLight)
        assertFalse(DarkPluginUiTokens.isLight)
        assertTrue(LightPluginUiTokens.canvas != DarkPluginUiTokens.canvas)
        assertTrue(LightPluginUiTokens.primary != DarkPluginUiTokens.primary)
        assertTrue(LightPluginUiTokens.textPrimary != LightPluginUiTokens.textSecondary)
        assertTrue(DarkPluginUiTokens.textPrimary != DarkPluginUiTokens.textSecondary)
    }

    @Test
    fun providePluginUiThemePropagatesTokensAndMaterialThemeFallbackWorks() {
        var observedDark: PluginUiTokens? = null
        var observedFallback: PluginUiTokens? = null
        renderOffscreen {
            ProvidePluginUiTheme(isDark = true) {
                observedDark = pluginUiTokens()
            }
            MaterialTheme(colors = lightColors()) {
                observedFallback = pluginUiTokens()
            }
        }
        assertEquals(DarkPluginUiTokens, observedDark)
        assertEquals(LightPluginUiTokens, observedFallback)
    }

    @Test
    fun rendersAllUiKitComponentsAcrossLightAndDarkModes() {
        for (isDark in listOf(false, true)) {
            val colors = if (isDark) darkColors() else lightColors()
            renderOffscreen(width = 960, height = 720) {
                MaterialTheme(colors = colors) {
                    ProvidePluginUiTheme(isDark = isDark) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PluginAsyncProgressLine(busy = true)
                            PluginSectionHeader(
                                title = "组件库验证",
                                subtitle = "Light/Dark 模式渲染校验",
                                trailing = {
                                    PluginStatusBadge(text = "已就绪", tone = PluginBadgeTone.SUCCESS)
                                },
                            )
                            PluginSegmentedTabs(
                                items = listOf(
                                    SegmentedTabItem("a", "概览"),
                                    SegmentedTabItem("b", "待办", badgeCount = 3, badgeWarning = true),
                                ),
                                selected = "a",
                                onSelect = {},
                            )
                            PluginBanner(
                                text = "提示信息",
                                tone = PluginBadgeTone.INFO,
                                actionLabel = "查看",
                                onAction = {},
                            )
                            PluginCard(title = "操作卡片", subtitle = "按钮与标签") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PluginButton(text = "主按钮", onClick = {}, variant = PluginButtonVariant.PRIMARY)
                                    PluginButton(text = "次按钮", onClick = {}, variant = PluginButtonVariant.OUTLINE)
                                    PluginButton(text = "危险", onClick = {}, variant = PluginButtonVariant.DANGER_OUTLINE)
                                    PluginFilterChip(text = "筛选", selected = true, onClick = {})
                                    PluginBadge(text = "警告", tone = PluginBadgeTone.WARNING, showDot = true)
                                }
                                PluginTextField(
                                    value = "sample",
                                    onValueChange = {},
                                    placeholder = "请输入",
                                    label = "字段",
                                    allowClear = true,
                                )
                            }
                            PluginKpiTile(
                                title = "待提交",
                                count = 2,
                                hint = "24 小时内",
                                accentBar = pluginUiTokens().warningDot,
                                accentInk = pluginUiTokens().warningText,
                                selected = true,
                                onClick = {},
                                modifier = Modifier.fillMaxWidth(),
                            )
                            PluginEmptyState(
                                title = "暂无数据",
                                description = "这是一个空状态说明",
                                actionLabel = "重试",
                                onAction = {},
                            )
                            Text("ok", style = tnumTextStyle())
                        }
                    }
                }
            }
        }
    }

    private fun renderOffscreen(
        width: Int = 640,
        height: Int = 480,
        content: @Composable () -> Unit,
    ) {
        val scene = ImageComposeScene(width = width, height = height, content = content)
        try {
            assertNotNull(scene.render())
        } finally {
            scene.close()
        }
    }
}
