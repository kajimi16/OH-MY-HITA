package com.stupidtree.hita.desktop.homework.ui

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
internal data class PluginUiTokens(
    val isLight: Boolean,
    val canvas: Color,
    val card: Color,
    val elevated: Color,
    val subtleSurface: Color,
    val hoverSurface: Color,
    val selectedSurface: Color,
    val border: Color,
    val borderStrong: Color,
    val primary: Color,
    val primaryHover: Color,
    val primarySoft: Color,
    val primaryBorder: Color,
    val onPrimary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val infoText: Color,
    val infoDot: Color,
    val infoBg: Color,
    val successText: Color,
    val successDot: Color,
    val successBg: Color,
    val warningText: Color,
    val warningDot: Color,
    val warningBg: Color,
    val urgentText: Color,
    val urgentDot: Color,
    val urgentBg: Color,
    val dangerText: Color,
    val dangerDot: Color,
    val dangerBg: Color,
)

private val LightPluginUiTokens = PluginUiTokens(
    isLight = true,
    canvas = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    elevated = Color(0xFFFFFFFF),
    subtleSurface = Color(0xFFF6F7F9),
    hoverSurface = Color(0xFFECEFF3),
    selectedSurface = Color(0xFFEFF4FF),
    border = Color(0xFFE4E7EC),
    borderStrong = Color(0xFFCBD2DC),
    primary = Color(0xFF2563EB),
    primaryHover = Color(0xFF1D4ED8),
    primarySoft = Color(0xFFEFF6FF),
    primaryBorder = Color(0xFFBFDBFE),
    onPrimary = Color(0xFFFFFFFF),
    textPrimary = Color(0xFF18181B),
    textSecondary = Color(0xFF525866),
    textMuted = Color(0xFF848D9C),
    infoText = Color(0xFF1D4ED8),
    infoDot = Color(0xFF3B82F6),
    infoBg = Color(0xFFEFF6FF),
    successText = Color(0xFF166534),
    successDot = Color(0xFF10B981),
    successBg = Color(0xFFECFDF3),
    warningText = Color(0xFF92400E),
    warningDot = Color(0xFFF59E0B),
    warningBg = Color(0xFFFFFBEB),
    urgentText = Color(0xFF9A3412),
    urgentDot = Color(0xFFF97316),
    urgentBg = Color(0xFFFFF7ED),
    dangerText = Color(0xFFB91C1C),
    dangerDot = Color(0xFFEF4444),
    dangerBg = Color(0xFFFEF2F2),
)

private val DarkPluginUiTokens = PluginUiTokens(
    isLight = false,
    canvas = Color(0xFF181B20),
    card = Color(0xFF1E2229),
    elevated = Color(0xFF252A33),
    subtleSurface = Color(0xFF22262E),
    hoverSurface = Color(0xFF2B303B),
    selectedSurface = Color(0xFF1E2B45),
    border = Color(0xFF2C313C),
    borderStrong = Color(0xFF3E4554),
    primary = Color(0xFF60A5FA),
    primaryHover = Color(0xFF93C5FD),
    primarySoft = Color(0xFF1B2A4A),
    primaryBorder = Color(0xFF2B477D),
    onPrimary = Color(0xFF091933),
    textPrimary = Color(0xFFF4F4F6),
    textSecondary = Color(0xFFA0A8B8),
    textMuted = Color(0xFF6E7787),
    infoText = Color(0xFF93C5FD),
    infoDot = Color(0xFF60A5FA),
    infoBg = Color(0xFF1B2A4A),
    successText = Color(0xFF6EE7B7),
    successDot = Color(0xFF34D399),
    successBg = Color(0xFF132E24),
    warningText = Color(0xFFFCD34D),
    warningDot = Color(0xFFFBBF24),
    warningBg = Color(0xFF362912),
    urgentText = Color(0xFFFDBA74),
    urgentDot = Color(0xFFFB923C),
    urgentBg = Color(0xFF3B2112),
    dangerText = Color(0xFFFCA5A5),
    dangerDot = Color(0xFFF87171),
    dangerBg = Color(0xFF3A1B1E),
)

@Composable
@ReadOnlyComposable
internal fun pluginUiTokens(): PluginUiTokens =
    if (MaterialTheme.colors.isLight) LightPluginUiTokens else DarkPluginUiTokens

/**
 * CJK-safe tabular numerals text style using the default sans-serif font family.
 * Avoids `FontFamily.Monospace` so mixed Chinese/numeric strings render crisply without fallback artifacts.
 */
internal fun tnumTextStyle(
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    color: Color = Color.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontSize = fontSize,
    lineHeight = lineHeight,
    fontWeight = fontWeight,
    color = color,
    letterSpacing = letterSpacing,
    fontFeatureSettings = "tnum",
)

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
                    style = tnumTextStyle(
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) t.textPrimary else t.textSecondary,
                    ),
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
                            style = tnumTextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = pillFg,
                            ),
                        )
                    }
                }
            }
        }
    }
}

internal enum class PluginButtonVariant {
    PRIMARY,
    SUBTLE,
    OUTLINE,
    GHOST,
    DANGER_OUTLINE,
}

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
        PluginButtonVariant.DANGER_OUTLINE -> t.dangerText.copy(alpha = 0.35f)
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
                    Modifier
                        .hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 5.dp),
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
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingText: String? = null,
    allowClear: Boolean = false,
    onSubmit: (() -> Unit)? = null,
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
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = t.textSecondary,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .background(if (enabled) t.subtleSurface else t.subtleSurface.copy(alpha = 0.5f), shape)
                .border(1.dp, stroke, shape)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingText != null) {
                Text(
                    text = leadingText,
                    fontSize = 12.sp,
                    color = if (focused) t.primary else t.textMuted,
                )
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 13.sp,
                        color = t.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = if (enabled) t.textPrimary else t.textMuted,
                        fontFamily = MaterialTheme.typography.body1.fontFamily,
                    ),
                    cursorBrush = SolidColor(t.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                        .then(
                            if (onSubmit != null) {
                                Modifier.onPreviewKeyEvent { event ->
                                    if (
                                        event.type == KeyEventType.KeyDown &&
                                        (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                        !event.isShiftPressed &&
                                        !event.isCtrlPressed &&
                                        !event.isMetaPressed
                                    ) {
                                        onSubmit()
                                        true
                                    } else {
                                        false
                                    }
                                }
                            } else {
                                Modifier
                            },
                        ),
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

internal enum class PluginBadgeTone {
    NEUTRAL,
    INFO,
    SUCCESS,
    WARNING,
    URGENT,
    DANGER,
}

@Composable
internal fun PluginBadge(
    text: String,
    tone: PluginBadgeTone = PluginBadgeTone.NEUTRAL,
    showDot: Boolean = false,
    tabular: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    val (bg, fg, dot) = when (tone) {
        PluginBadgeTone.NEUTRAL -> Triple(t.subtleSurface, t.textSecondary, t.textMuted)
        PluginBadgeTone.INFO -> Triple(t.infoBg, t.infoText, t.infoDot)
        PluginBadgeTone.SUCCESS -> Triple(t.successBg, t.successText, t.successDot)
        PluginBadgeTone.WARNING -> Triple(t.warningBg, t.warningText, t.warningDot)
        PluginBadgeTone.URGENT -> Triple(t.urgentBg, t.urgentText, t.urgentDot)
        PluginBadgeTone.DANGER -> Triple(t.dangerBg, t.dangerText, t.dangerDot)
    }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 22.dp)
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
            style = if (tabular) {
                tnumTextStyle(
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg,
                )
            } else {
                TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg,
                )
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PluginAsyncProgressLine(
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp),
    ) {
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
internal fun PluginFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tabular: Boolean = false,
) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(7.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> t.selectedSurface
        hovered -> t.hoverSurface
        else -> t.subtleSurface
    }
    val stroke = if (selected) t.primaryBorder else t.border
    val fg = if (selected) t.primary else t.textSecondary

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 28.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, stroke, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = if (tabular) {
                tnumTextStyle(
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                )
            } else {
                TextStyle(
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                )
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PluginCalloutBanner(
    text: String,
    tone: PluginBadgeTone = PluginBadgeTone.INFO,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val t = pluginUiTokens()
    val (bg, fg) = when (tone) {
        PluginBadgeTone.NEUTRAL -> t.subtleSurface to t.textSecondary
        PluginBadgeTone.INFO -> t.infoBg to t.infoText
        PluginBadgeTone.SUCCESS -> t.successBg to t.successText
        PluginBadgeTone.WARNING -> t.warningBg to t.warningText
        PluginBadgeTone.URGENT -> t.urgentBg to t.urgentText
        PluginBadgeTone.DANGER -> t.dangerBg to t.dangerText
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, fg.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = tnumTextStyle(
                fontSize = 12.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                color = fg,
            ),
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            PluginButton(
                text = actionLabel,
                onClick = onAction,
                variant = PluginButtonVariant.GHOST,
                height = 28.dp,
            )
        }
    }
}

@Composable
internal fun PluginKpiTile(
    title: String,
    count: Int,
    hint: String,
    accentBar: Color,
    accentInk: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(10.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> t.selectedSurface
        hovered -> t.subtleSurface
        else -> t.card
    }
    val stroke = if (selected) accentBar.copy(alpha = 0.45f) else t.border

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, stroke, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(32.dp)
                .background(
                    if (selected) accentBar else accentBar.copy(alpha = 0.65f),
                    RoundedCornerShape(999.dp),
                ),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) accentInk else t.textSecondary,
                    maxLines = 1,
                )
                Text(
                    text = count.toString(),
                    style = tnumTextStyle(
                        fontSize = 20.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentInk,
                    ),
                )
            }
            Text(
                text = hint,
                style = tnumTextStyle(
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = t.textMuted,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PluginEmptyState(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.textPrimary,
        )
        Text(
            text = description,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = t.textSecondary,
        )
        if (actionLabel != null && onAction != null) {
            Box(modifier = Modifier.padding(top = 2.dp)) {
                PluginButton(
                    text = actionLabel,
                    onClick = onAction,
                    variant = PluginButtonVariant.OUTLINE,
                    height = 32.dp,
                )
            }
        }
    }
}
