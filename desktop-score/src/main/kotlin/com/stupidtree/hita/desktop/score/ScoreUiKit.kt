package com.stupidtree.hita.desktop.score

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
internal data class PluginUiTokens(
    val isLight: Boolean,
    val canvas: Color,
    val card: Color,
    val subtleSurface: Color,
    val hoverSurface: Color,
    val selectedSurface: Color,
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
    val warningText: Color,
    val warningDot: Color,
    val warningBg: Color,
    val urgentText: Color,
    val urgentBg: Color,
    val dangerText: Color,
    val dangerDot: Color,
    val dangerBg: Color,
)

private val LightPluginUiTokens = PluginUiTokens(
    isLight = true,
    canvas = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    subtleSurface = Color(0xFFF6F7F9),
    hoverSurface = Color(0xFFECEFF3),
    selectedSurface = Color(0xFFEFF4FF),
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
    warningText = Color(0xFF92400E),
    warningDot = Color(0xFFF59E0B),
    warningBg = Color(0xFFFFFBEB),
    urgentText = Color(0xFF9A3412),
    urgentBg = Color(0xFFFFF7ED),
    dangerText = Color(0xFFB91C1C),
    dangerDot = Color(0xFFEF4444),
    dangerBg = Color(0xFFFEF2F2),
)

private val DarkPluginUiTokens = PluginUiTokens(
    isLight = false,
    canvas = Color(0xFF181B20),
    card = Color(0xFF1E2229),
    subtleSurface = Color(0xFF22262E),
    hoverSurface = Color(0xFF2B303B),
    selectedSurface = Color(0xFF1E2B45),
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
    warningText = Color(0xFFFCD34D),
    warningDot = Color(0xFFFBBF24),
    warningBg = Color(0xFF362912),
    urgentText = Color(0xFFFDBA74),
    urgentBg = Color(0xFF3B2112),
    dangerText = Color(0xFFFCA5A5),
    dangerDot = Color(0xFFF87171),
    dangerBg = Color(0xFF3A1B1E),
)

@Composable
@ReadOnlyComposable
internal fun pluginUiTokens(): PluginUiTokens =
    if (MaterialTheme.colors.isLight) LightPluginUiTokens else DarkPluginUiTokens

internal data class SegmentedTabItem<T>(
    val key: T,
    val label: String,
    val badgeCount: Int? = null,
    val badgeWarning: Boolean = false,
)

@Composable
internal fun <T> PluginSegmentedTabs(
    items: List<SegmentedTabItem<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    val trackShape = RoundedCornerShape(10.dp)
    val thumbShape = RoundedCornerShape(7.dp)
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(trackShape)
            .background(t.subtleSurface, trackShape)
            .border(1.dp, t.border, trackShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val active = item.key == selected
            val interaction = remember(item.key) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val bg = when {
                active -> t.card
                hovered -> t.hoverSurface.copy(alpha = 0.7f)
                else -> Color.Transparent
            }
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(thumbShape)
                    .background(bg, thumbShape)
                    .then(if (active) Modifier.border(0.75.dp, t.border, thumbShape) else Modifier)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null) { onSelect(item.key) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.label,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) t.textPrimary else t.textSecondary,
                    maxLines = 1,
                )
                if (item.badgeCount != null && item.badgeCount > 0) {
                    val pillBg = if (item.badgeWarning) t.warningBg else t.infoBg
                    val pillFg = if (item.badgeWarning) t.warningText else t.infoText
                    Box(
                        modifier = Modifier
                            .background(pillBg, CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = item.badgeCount.toString(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = pillFg,
                        )
                    }
                }
            }
        }
    }
}

internal enum class PluginButtonVariant { PRIMARY, SUBTLE, OUTLINE, GHOST, DANGER_OUTLINE }

@Composable
internal fun PluginButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: PluginButtonVariant = PluginButtonVariant.OUTLINE,
    enabled: Boolean = true,
    height: Dp = 32.dp,
) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val bg = when (variant) {
        PluginButtonVariant.PRIMARY -> when {
            !enabled -> t.subtleSurface
            hovered -> t.primaryHover
            else -> t.primary
        }
        PluginButtonVariant.SUBTLE -> if (hovered && enabled) t.hoverSurface else t.subtleSurface
        PluginButtonVariant.OUTLINE -> if (hovered && enabled) t.subtleSurface else t.card
        PluginButtonVariant.GHOST -> if (hovered && enabled) t.hoverSurface else Color.Transparent
        PluginButtonVariant.DANGER_OUTLINE -> if (hovered && enabled) t.dangerBg else t.card
    }
    val fg = when {
        !enabled -> t.textMuted
        variant == PluginButtonVariant.PRIMARY -> t.onPrimary
        variant == PluginButtonVariant.DANGER_OUTLINE -> t.dangerText
        variant == PluginButtonVariant.GHOST -> t.textSecondary
        else -> t.textPrimary
    }
    val stroke = when (variant) {
        PluginButtonVariant.OUTLINE -> if (hovered && enabled) t.borderStrong else t.border
        PluginButtonVariant.DANGER_OUTLINE -> if (enabled) t.dangerText.copy(alpha = 0.35f) else t.border
        PluginButtonVariant.PRIMARY -> if (!enabled) t.border else null
        else -> null
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = height)
            .clip(shape)
            .background(bg, shape)
            .then(if (stroke != null) Modifier.border(1.dp, stroke, shape) else Modifier)
            .then(
                if (enabled) {
                    Modifier.hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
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
            fontWeight = if (variant == PluginButtonVariant.PRIMARY) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PluginTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    height: Dp = 34.dp,
    singleLine: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    allowClear: Boolean = false,
) {
    val t = pluginUiTokens()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val stroke = when {
        !enabled -> t.border.copy(alpha = 0.6f)
        focused -> t.primary
        else -> t.border
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!label.isNullOrBlank()) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textSecondary)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (singleLine) Modifier.height(height) else Modifier.heightIn(min = height))
                .clip(shape)
                .background(if (enabled) t.subtleSurface else t.subtleSurface.copy(alpha = 0.5f), shape)
                .border(1.dp, stroke, shape)
                .padding(horizontal = 10.dp, vertical = if (singleLine) 0.dp else 8.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 13.sp,
                        color = t.textMuted,
                        maxLines = if (singleLine) 1 else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = singleLine,
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = if (enabled) t.textPrimary else t.textMuted,
                        fontFamily = MaterialTheme.typography.body1.fontFamily,
                    ),
                    cursorBrush = SolidColor(t.primary),
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                )
            }
            if (allowClear && value.isNotEmpty() && enabled) {
                Text(
                    text = "清空",
                    fontSize = 11.sp,
                    color = t.textMuted,
                    modifier = Modifier.clickable { onValueChange("") },
                )
            }
        }
    }
}

internal enum class PluginBadgeTone { NEUTRAL, INFO, SUCCESS, WARNING, URGENT, DANGER }

@Composable
internal fun PluginBadge(
    text: String,
    tone: PluginBadgeTone = PluginBadgeTone.NEUTRAL,
    showDot: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    val (bg, fg, dot) = when (tone) {
        PluginBadgeTone.NEUTRAL -> Triple(t.subtleSurface, t.textSecondary, t.textMuted)
        PluginBadgeTone.INFO -> Triple(t.infoBg, t.infoText, t.primary)
        PluginBadgeTone.SUCCESS -> Triple(t.successBg, t.successText, t.successDot)
        PluginBadgeTone.WARNING -> Triple(t.warningBg, t.warningText, t.warningDot)
        PluginBadgeTone.URGENT -> Triple(t.urgentBg, t.urgentText, t.warningDot)
        PluginBadgeTone.DANGER -> Triple(t.dangerBg, t.dangerText, t.dangerDot)
    }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 22.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (showDot) {
            Box(modifier = Modifier.size(6.dp).background(dot, CircleShape))
        }
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
internal fun PluginChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> t.selectedSurface
        hovered && enabled -> t.hoverSurface
        else -> t.card
    }
    val border = if (selected) t.primary.copy(alpha = 0.45f) else t.border
    val fg = when {
        !enabled -> t.textMuted
        selected -> t.primary
        else -> t.textSecondary
    }
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .then(
                if (enabled) {
                    Modifier.hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
internal fun PluginAsyncProgressLine(busy: Boolean, modifier: Modifier = Modifier) {
    val t = pluginUiTokens()
    Box(modifier = modifier.fillMaxWidth().height(2.dp)) {
        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = t.primary,
                backgroundColor = t.primary.copy(alpha = 0.12f),
            )
        }
    }
}

@Composable
internal fun PluginBanner(
    text: String,
    tone: PluginBadgeTone,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    val (bg, fg, stroke) = when (tone) {
        PluginBadgeTone.DANGER -> Triple(t.dangerBg, t.dangerText, t.dangerText.copy(alpha = 0.25f))
        PluginBadgeTone.WARNING -> Triple(t.warningBg, t.warningText, t.warningText.copy(alpha = 0.25f))
        PluginBadgeTone.SUCCESS -> Triple(t.successBg, t.successText, t.successText.copy(alpha = 0.25f))
        else -> Triple(t.infoBg, t.infoText, t.primary.copy(alpha = 0.22f))
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, stroke, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            color = fg,
        )
    }
}

@Composable
internal fun PluginCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(t.card, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(padding),
        content = content,
    )
}
