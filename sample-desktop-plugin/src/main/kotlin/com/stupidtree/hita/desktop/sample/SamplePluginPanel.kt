package com.stupidtree.hita.desktop.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 示例插件的交互式 Compose UI 面板。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在未进入 UI 组合时提前解析 Material/Foundation 类。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun SamplePluginPanel(
    pluginId: String,
    apiVersion: Int,
    importerAvailable: Boolean,
    initialCount: Int,
    initialAgendaEnabled: Boolean,
    onCountChanged: (Int) -> Unit,
    onAgendaEnabledChanged: (Boolean) -> Unit,
) {
    var count by remember { mutableStateOf(initialCount) }
    var agendaEnabled by remember { mutableStateOf(initialAgendaEnabled) }
    val t = samplePluginUiTokens()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 固定顶部状态栏（无重复 H5/H6 标题卡片与开发术语）
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SampleBadge(
                        text = "扩展能力示例",
                        bg = t.infoBg,
                        fg = t.infoText,
                    )
                    SampleBadge(
                        text = if (importerAvailable) "课表导入服务已就绪" else "课表导入服务未注册",
                        bg = if (importerAvailable) t.successBg else t.subtleSurface,
                        fg = if (importerAvailable) t.successText else t.textSecondary,
                        dotColor = if (importerAvailable) t.successDot else null,
                    )
                }
                Text(
                    text = "今日日程联动：${if (agendaEnabled) "已开启" else "已关闭"}",
                    fontSize = 12.sp,
                    color = t.textMuted,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            Divider(color = t.border, thickness = 1.dp)
        }

        // 2. 可滚动主体内容
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val cardShape = RoundedCornerShape(10.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(t.card, cardShape)
                    .border(1.dp, t.border, cardShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "交互状态演示",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "当前计数",
                        fontSize = 13.sp,
                        color = t.textSecondary,
                    )
                    Text(
                        text = count.toString(),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = t.textPrimary,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SampleButton(
                        text = "计数 +1",
                        onClick = {
                            count += 1
                            onCountChanged(count)
                        },
                        variant = SampleButtonVariant.PRIMARY,
                    )
                    SampleButton(
                        text = "重置",
                        onClick = {
                            count = 0
                            onCountChanged(0)
                        },
                        variant = SampleButtonVariant.OUTLINE,
                        enabled = count != 0,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(t.card, cardShape)
                    .border(1.dp, t.border, cardShape)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "向「今日日程」注入示例 DDL",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        SampleBadge(
                            text = if (agendaEnabled) "已启用" else "已停用",
                            bg = if (agendaEnabled) t.successBg else t.subtleSurface,
                            fg = if (agendaEnabled) t.successText else t.textSecondary,
                            dotColor = if (agendaEnabled) t.successDot else null,
                        )
                    }
                    Text(
                        text = if (agendaEnabled) {
                            "已开启：切换到「今日日程」页即可看到本扩展贡献的示例 DDL；停用或移除后会自动清除。"
                        } else {
                            "已关闭：点击右侧开关可实时向「今日日程」发布一条示例 DDL。"
                        },
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = t.textSecondary,
                    )
                }
                Switch(
                    checked = agendaEnabled,
                    onCheckedChange = { next ->
                        agendaEnabled = next
                        onAgendaEnabledChanged(next)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = t.primary,
                        checkedTrackColor = t.primary.copy(alpha = 0.4f),
                    ),
                )
            }
        }
    }
}

@Immutable
private data class SampleUiTokens(
    val canvas: Color,
    val card: Color,
    val subtleSurface: Color,
    val hoverSurface: Color,
    val border: Color,
    val borderStrong: Color,
    val primary: Color,
    val primaryHover: Color,
    val onPrimary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val infoText: Color,
    val infoBg: Color,
    val successText: Color,
    val successDot: Color,
    val successBg: Color,
)

private val LightSampleUiTokens = SampleUiTokens(
    canvas = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    subtleSurface = Color(0xFFF6F7F9),
    hoverSurface = Color(0xFFECEFF3),
    border = Color(0xFFE4E7EC),
    borderStrong = Color(0xFFCBD2DC),
    primary = Color(0xFF2563EB),
    primaryHover = Color(0xFF1D4ED8),
    onPrimary = Color(0xFFFFFFFF),
    textPrimary = Color(0xFF18181B),
    textSecondary = Color(0xFF525866),
    textMuted = Color(0xFF848D9C),
    infoText = Color(0xFF1D4ED8),
    infoBg = Color(0xFFEFF6FF),
    successText = Color(0xFF166534),
    successDot = Color(0xFF10B981),
    successBg = Color(0xFFECFDF3),
)

private val DarkSampleUiTokens = SampleUiTokens(
    canvas = Color(0xFF181B20),
    card = Color(0xFF1E2229),
    subtleSurface = Color(0xFF22262E),
    hoverSurface = Color(0xFF2B303B),
    border = Color(0xFF2C313C),
    borderStrong = Color(0xFF3E4554),
    primary = Color(0xFF60A5FA),
    primaryHover = Color(0xFF93C5FD),
    onPrimary = Color(0xFF091933),
    textPrimary = Color(0xFFF4F4F6),
    textSecondary = Color(0xFFA0A8B8),
    textMuted = Color(0xFF6E7787),
    infoText = Color(0xFF93C5FD),
    infoBg = Color(0xFF1B2A4A),
    successText = Color(0xFF6EE7B7),
    successDot = Color(0xFF34D399),
    successBg = Color(0xFF132E24),
)

@Composable
@ReadOnlyComposable
private fun samplePluginUiTokens(): SampleUiTokens =
    if (MaterialTheme.colors.isLight) LightSampleUiTokens else DarkSampleUiTokens

private enum class SampleButtonVariant { PRIMARY, OUTLINE }

@Composable
private fun SampleButton(
    text: String,
    onClick: () -> Unit,
    variant: SampleButtonVariant,
    enabled: Boolean = true,
    height: Dp = 32.dp,
) {
    val t = samplePluginUiTokens()
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val bg = when (variant) {
        SampleButtonVariant.PRIMARY -> when {
            !enabled -> t.subtleSurface
            hovered -> t.primaryHover
            else -> t.primary
        }
        SampleButtonVariant.OUTLINE -> if (hovered && enabled) t.subtleSurface else t.card
    }
    val fg = when {
        !enabled -> t.textMuted
        variant == SampleButtonVariant.PRIMARY -> t.onPrimary
        else -> t.textPrimary
    }
    val stroke = when (variant) {
        SampleButtonVariant.OUTLINE -> if (hovered && enabled) t.borderStrong else t.border
        SampleButtonVariant.PRIMARY -> if (!enabled) t.border else null
    }

    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = height)
            .clip(shape)
            .background(bg, shape)
            .then(if (stroke != null) Modifier.border(1.dp, stroke, shape) else Modifier)
            .then(
                if (enabled) {
                    Modifier.hoverable(interaction).clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (variant == SampleButtonVariant.PRIMARY) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SampleBadge(
    text: String,
    bg: Color,
    fg: Color,
    dotColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 22.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor, CircleShape),
            )
        }
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
