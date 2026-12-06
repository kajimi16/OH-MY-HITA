package com.stupidtree.hita.desktop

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DesktopCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    backgroundColor: Color = DesktopDesign.palette.card,
    borderColor: Color = DesktopDesign.palette.border,
    padding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = DesktopDesign.palette
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val effectiveBorder = if (onClick != null && hovered) palette.borderStrong else borderColor
    val effectiveBg = if (onClick != null && hovered && backgroundColor == palette.card) {
        palette.hoverSurface.copy(alpha = 0.45f)
    } else {
        backgroundColor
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
        content = content,
    )
}

@Composable
internal fun DesktopBadge(
    text: String,
    accent: Color,
    backgroundColor: Color = accent.copy(alpha = if (DesktopDesign.palette.isDark) 0.18f else 0.11f),
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .heightIn(min = 22.dp)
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
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            style = TabularNumeralStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun <T> DesktopSegmentedControl(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val trackShape = RoundedCornerShape(10.dp)
    val itemShape = RoundedCornerShape(7.dp)
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(trackShape)
            .background(palette.subtleSurface, trackShape)
            .border(1.dp, palette.border, trackShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (key, label) ->
            val active = key == selected
            val interaction = remember(key) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val bg = when {
                active -> palette.card
                hovered -> palette.hoverSurface.copy(alpha = 0.7f)
                else -> Color.Transparent
            }
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .clip(itemShape)
                    .background(bg, itemShape)
                    .then(if (active) Modifier.border(0.75.dp, palette.border, itemShape) else Modifier)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null) { onSelect(key) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) palette.textPrimary else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun DesktopPrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        !enabled -> palette.subtleSurface
        hovered -> palette.primaryHover
        else -> palette.primary
    }
    val fg = if (!enabled) palette.textMuted else palette.onPrimary
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .clip(shape)
            .background(bg, shape)
            .then(if (!enabled) Modifier.border(1.dp, palette.border, shape) else Modifier)
            .then(
                if (enabled) {
                    Modifier.hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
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
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DesktopSecondaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    accent: Color? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        !enabled -> palette.subtleSurface
        hovered -> palette.subtleSurface
        else -> palette.card
    }
    val fg = when {
        !enabled -> palette.textMuted
        accent != null -> accent
        else -> palette.textPrimary
    }
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, if (hovered && enabled) palette.borderStrong else palette.border, shape)
            .then(
                if (enabled) {
                    Modifier.hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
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
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DesktopGhostButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    color: Color = DesktopDesign.palette.textSecondary,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val effectiveColor = if (enabled) color else palette.textMuted
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 30.dp)
            .clip(shape)
            .background(if (hovered && enabled) palette.hoverSurface else Color.Transparent, shape)
            .then(
                if (enabled) {
                    Modifier.hoverable(interaction).clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = effectiveColor, modifier = Modifier.size(15.dp))
        }
        Text(
            text = text,
            color = effectiveColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DesktopIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    size: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        active -> palette.primarySoft
        hovered -> palette.hoverSurface
        else -> Color.Transparent
    }
    val fg = if (active) palette.primary else palette.textSecondary
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bg, shape)
            .then(if (active) Modifier.border(1.dp, palette.primaryBorder, shape) else Modifier)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = fg, modifier = Modifier.size(17.dp))
    }
}

@Composable
internal fun DesktopKeycap(
    text: String,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .background(palette.subtleSurface, shape)
            .border(1.dp, palette.borderStrong, shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
internal fun DesktopVectorBadge(
    icon: ImageVector,
    accent: Color,
    contentDescription: String? = null,
    size: Dp = 36.dp,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val cornerRadius = when {
        size <= 22.dp -> 6.dp
        size <= 28.dp -> 7.dp
        else -> 10.dp
    }
    val shape = RoundedCornerShape(cornerRadius)
    val topAlpha = when {
        selected && palette.isDark -> 0.26f
        selected -> 0.16f
        palette.isDark -> 0.18f
        else -> 0.10f
    }
    val bottomAlpha = when {
        selected && palette.isDark -> 0.14f
        selected -> 0.08f
        palette.isDark -> 0.09f
        else -> 0.05f
    }
    val borderAlpha = if (selected) 0.40f else 0.22f
    Box(
        modifier = modifier
            .size(size)
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = topAlpha),
                        accent.copy(alpha = bottomAlpha),
                    ),
                ),
                shape,
            )
            .border(1.dp, accent.copy(alpha = borderAlpha), shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = accent,
            modifier = Modifier.size((size.value * 0.58f).dp),
        )
    }
}

@Composable
internal fun DesktopPluginBadge(
    pluginId: String,
    label: String,
    size: Dp = 36.dp,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val spec = DesktopIcons.pluginIconFor(pluginId)
    val icon = spec?.icon ?: DesktopIcons.PluginPuzzle
    val accent = spec?.accent(palette.isDark) ?: courseColorFor(pluginId, palette.isDark).accentBar
    DesktopVectorBadge(
        icon = icon,
        accent = accent,
        contentDescription = label,
        size = size,
        selected = selected,
        modifier = modifier,
    )
}

@Composable
internal fun DesktopMonogramBadge(
    label: String,
    seed: String = label,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val accent = courseColorFor(seed, palette.isDark).accentBar
    val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
    val shape = RoundedCornerShape(if (size <= 24.dp) 6.dp else 10.dp)
    Box(
        modifier = modifier
            .size(size)
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = if (palette.isDark) 0.28f else 0.16f),
                        accent.copy(alpha = if (palette.isDark) 0.14f else 0.08f),
                    ),
                ),
                shape,
            )
            .border(1.dp, accent.copy(alpha = 0.30f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            color = accent,
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun DesktopEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    DesktopCard(
        modifier = modifier.fillMaxWidth(),
        padding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(palette.primarySoft, CircleShape)
                    .border(1.dp, palette.primaryBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = palette.primary, modifier = Modifier.size(20.dp))
            }
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                fontSize = 13.sp,
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 460.dp),
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.size(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopSecondaryButton(text = actionLabel, onClick = onAction)
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        DesktopGhostButton(text = secondaryActionLabel, onClick = onSecondaryAction)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopDialogCardRow(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit,
) {
    val palette = DesktopDesign.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.subtleSurface.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 12.sp, color = palette.textSecondary)
            }
        }
        trailing()
    }
}

@Composable
internal fun DesktopSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val borderColor = if (focused) palette.primary else palette.border

    Row(
        modifier = modifier
            .height(34.dp)
            .clip(shape)
            .background(palette.subtleSurface, shape)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = DesktopIcons.Search,
            contentDescription = null,
            tint = if (focused) palette.primary else palette.textMuted,
            modifier = Modifier.size(15.dp),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = 13.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 13.sp,
                    color = palette.textPrimary,
                    fontFamily = MaterialTheme.typography.body1.fontFamily,
                ),
                cursorBrush = SolidColor(palette.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        if (value.isNotEmpty()) {
            Text(
                text = "清空",
                fontSize = 11.sp,
                color = palette.textMuted,
                modifier = Modifier.clickable { onValueChange("") },
            )
        }
    }
}

@Composable
internal fun DesktopTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    height: Dp = 36.dp,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    textStyleExtra: TextStyle = TextStyle.Default,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val palette = DesktopDesign.palette
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val stroke = when {
        !enabled -> palette.border.copy(alpha = 0.6f)
        isError -> palette.danger
        focused -> palette.primary
        else -> palette.border
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (isError) palette.danger else palette.textSecondary,
            )
        }
        val boxModifier = if (singleLine) {
            Modifier.fillMaxWidth().height(height)
        } else {
            Modifier.fillMaxWidth().defaultMinSize(minHeight = height)
        }
        Box(
            modifier = boxModifier
                .clip(shape)
                .background(if (enabled) palette.subtleSurface else palette.subtleSurface.copy(alpha = 0.5f), shape)
                .border(1.dp, stroke, shape)
                .padding(horizontal = 10.dp, vertical = if (singleLine) 0.dp else 8.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = 13.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                maxLines = maxLines,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                textStyle = TextStyle(
                    fontSize = 13.sp,
                    color = if (enabled) palette.textPrimary else palette.textMuted,
                    fontFamily = MaterialTheme.typography.body1.fontFamily,
                ).merge(textStyleExtra),
                cursorBrush = SolidColor(palette.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
    }
}

@Composable
internal fun DesktopAsyncProgressLine(
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    Box(modifier = modifier.fillMaxWidth().height(2.dp)) {
        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = palette.primary,
                backgroundColor = palette.primary.copy(alpha = 0.12f),
            )
        }
    }
}
