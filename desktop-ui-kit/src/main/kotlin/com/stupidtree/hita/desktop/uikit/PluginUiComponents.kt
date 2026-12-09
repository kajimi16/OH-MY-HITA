package com.stupidtree.hita.desktop.uikit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Icon
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class PluginButtonVariant {
    PRIMARY,
    SUBTLE,
    OUTLINE,
    GHOST,
    DANGER_OUTLINE,
}

@Composable
fun PluginButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: PluginButtonVariant = PluginButtonVariant.OUTLINE,
    enabled: Boolean = true,
    height: Dp = 32.dp,
    icon: ImageVector? = null,
    accent: Color? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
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
        accent != null -> accent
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

    Row(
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
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        }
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

data class SegmentedTabItem<T>(
    val key: T,
    val label: String,
    val badgeCount: Int? = null,
    val badgeWarning: Boolean = false,
)

@Composable
fun <T> PluginSegmentedTabs(
    items: List<SegmentedTabItem<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    val trackShape = RoundedCornerShape(10.dp)
    val thumbShape = RoundedCornerShape(7.dp)
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(trackShape)
            .background(t.subtleSurface, trackShape)
            .border(1.dp, t.border, trackShape)
            .padding(3.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .horizontalScroll(rememberScrollState()),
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
                        overflow = TextOverflow.Ellipsis,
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
}

enum class PluginBadgeTone {
    NEUTRAL,
    INFO,
    SUCCESS,
    WARNING,
    URGENT,
    DANGER,
}

@Composable
fun PluginBadge(
    text: String,
    tone: PluginBadgeTone = PluginBadgeTone.NEUTRAL,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
    tabular: Boolean = true,
) {
    val t = pluginUiTokens()
    val (bg, fg, dot) = toneColors(t, tone)
    PluginStatusBadge(
        text = text,
        accent = fg,
        backgroundColor = bg,
        dotColor = if (showDot) dot else null,
        tabular = tabular,
        modifier = modifier,
    )
}

@Composable
fun PluginStatusBadge(
    text: String,
    tone: PluginBadgeTone = PluginBadgeTone.NEUTRAL,
    modifier: Modifier = Modifier,
    showDot: Boolean = true,
) {
    PluginBadge(
        text = text,
        tone = tone,
        modifier = modifier,
        showDot = showDot,
    )
}

@Composable
fun PluginStatusBadge(
    text: String,
    accent: Color,
    backgroundColor: Color = accent.copy(alpha = if (pluginUiTokens().isLight) 0.11f else 0.18f),
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    tabular: Boolean = true,
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 22.dp)
            .clip(shape)
            .background(backgroundColor, shape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(dotColor, CircleShape),
            )
        }
        Text(
            text = text,
            style = if (tabular) {
                tnumTextStyle(
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            } else {
                TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PluginSectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val t = pluginUiTokens()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = tnumTextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                ),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = tnumTextStyle(
                        fontSize = 12.sp,
                        color = t.textSecondary,
                    ),
                )
            }
        }
        if (trailing != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
    }
}

@Composable
fun PluginCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    shape: Shape = RoundedCornerShape(10.dp),
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    PluginCard(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        padding = PaddingValues(padding),
        title = title,
        subtitle = subtitle,
        trailing = trailing,
        onClick = onClick,
        content = content,
    )
}

@Composable
fun PluginCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    backgroundColor: Color? = null,
    borderColor: Color? = null,
    padding: PaddingValues = PaddingValues(14.dp),
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = pluginUiTokens()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val resolvedBg = backgroundColor ?: t.card
    val resolvedBorder = borderColor ?: t.border
    val effectiveBorder = if (onClick != null && hovered) t.borderStrong else resolvedBorder
    val effectiveBg = if (onClick != null && hovered && resolvedBg == t.card) {
        t.hoverSurface.copy(alpha = 0.45f)
    } else {
        resolvedBg
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(effectiveBg, shape)
            .border(1.dp, effectiveBorder, shape)
            .then(
                if (onClick != null) {
                    Modifier
                        .hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(padding),
        verticalArrangement = if (title != null || trailing != null) Arrangement.spacedBy(10.dp) else Arrangement.Top,
    ) {
        if (title != null || trailing != null) {
            PluginSectionHeader(
                title = title.orEmpty(),
                subtitle = subtitle,
                trailing = trailing,
            )
        }
        content()
    }
}

@Composable
fun PluginSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    PluginCard(
        modifier = modifier.fillMaxWidth(),
        padding = 14.dp,
        title = title,
        subtitle = subtitle,
        trailing = trailing,
        content = content,
    )
}

@Composable
fun PluginTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    height: Dp = 34.dp,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    textStyleExtra: TextStyle = TextStyle.Default,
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
        isError -> t.dangerText
        focused -> t.primary
        else -> t.border
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (isError) t.dangerText else t.textSecondary,
            )
        }
        val boxModifier = if (singleLine) {
            Modifier.fillMaxWidth().height(height)
        } else {
            Modifier.fillMaxWidth().heightIn(min = height)
        }
        Row(
            modifier = boxModifier
                .clip(shape)
                .background(if (enabled) t.subtleSurface else t.subtleSurface.copy(alpha = 0.5f), shape)
                .border(1.dp, stroke, shape)
                .padding(horizontal = 10.dp, vertical = if (singleLine) 0.dp else 8.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingText != null) {
                Text(
                    text = leadingText,
                    fontSize = 12.sp,
                    color = if (focused) t.primary else t.textMuted,
                )
            }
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
                    maxLines = maxLines,
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = if (enabled) t.textPrimary else t.textMuted,
                        fontFamily = MaterialTheme.typography.body1.fontFamily,
                        fontFeatureSettings = "tnum",
                    ).merge(textStyleExtra),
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

@Composable
fun PluginBanner(
    text: String,
    tone: PluginBadgeTone = PluginBadgeTone.INFO,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val t = pluginUiTokens()
    val (bg, fg, _) = toneColors(t, tone)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, fg.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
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
        if (trailing != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = trailing)
        }
    }
}

@Composable
fun PluginStatusBanner(
    message: String,
    tone: PluginBadgeTone,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    PluginBanner(
        text = message,
        tone = tone,
        modifier = modifier,
        trailing = trailing,
    )
}

@Composable
fun PluginCalloutBanner(
    text: String,
    tone: PluginBadgeTone = PluginBadgeTone.INFO,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    PluginBanner(
        text = text,
        tone = tone,
        modifier = modifier,
        actionLabel = actionLabel,
        onAction = onAction,
    )
}

@Composable
fun PluginAsyncProgressLine(
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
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
fun PluginEmptyState(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (icon != null) t.card else t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 20.dp, vertical = if (icon != null) 26.dp else 20.dp),
        horizontalAlignment = if (icon != null) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(t.primarySoft, CircleShape)
                    .border(1.dp, t.primaryBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = t.primary, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            text = title,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.textPrimary,
            textAlign = if (icon != null) TextAlign.Center else TextAlign.Start,
        )
        Text(
            text = description,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = t.textSecondary,
            textAlign = if (icon != null) TextAlign.Center else TextAlign.Start,
            modifier = if (icon != null) Modifier.widthIn(max = 460.dp) else Modifier,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.size(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = actionLabel,
                    onClick = onAction,
                    variant = PluginButtonVariant.OUTLINE,
                    height = 32.dp,
                )
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    PluginButton(
                        text = secondaryActionLabel,
                        onClick = onSecondaryAction,
                        variant = PluginButtonVariant.GHOST,
                        height = 32.dp,
                    )
                }
            }
        }
    }
}

@Composable
fun PluginFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tabular: Boolean = true,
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
    val fg = when {
        !enabled -> t.textMuted
        selected -> t.primary
        else -> t.textSecondary
    }
    val stroke = when {
        selected -> t.primaryBorder
        hovered && enabled -> t.borderStrong
        else -> t.border
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 28.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, stroke, shape)
            .then(
                if (enabled) {
                    Modifier
                        .hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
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
fun PluginKpiTile(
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

private fun toneColors(t: PluginUiTokens, tone: PluginBadgeTone): Triple<Color, Color, Color> = when (tone) {
    PluginBadgeTone.NEUTRAL -> Triple(t.subtleSurface, t.textSecondary, t.textMuted)
    PluginBadgeTone.INFO -> Triple(t.infoBg, t.infoText, t.infoDot)
    PluginBadgeTone.SUCCESS -> Triple(t.successBg, t.successText, t.successDot)
    PluginBadgeTone.WARNING -> Triple(t.warningBg, t.warningText, t.warningDot)
    PluginBadgeTone.URGENT -> Triple(t.urgentBg, t.urgentText, t.urgentDot)
    PluginBadgeTone.DANGER -> Triple(t.dangerBg, t.dangerText, t.dangerDot)
}
