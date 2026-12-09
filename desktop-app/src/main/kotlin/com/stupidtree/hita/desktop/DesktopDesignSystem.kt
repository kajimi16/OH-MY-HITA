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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginEmptyState
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginStatusBadge
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.PluginUiTokens
import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem

internal fun DesktopPalette.toPluginUiTokens(): PluginUiTokens = PluginUiTokens(
    isLight = !isDark,
    canvas = canvas,
    card = card,
    elevated = elevated,
    subtleSurface = subtleSurface,
    hoverSurface = hoverSurface,
    selectedSurface = selectedSurface,
    border = border,
    borderStrong = borderStrong,
    primary = primary,
    primaryHover = primaryHover,
    primarySoft = primarySoft,
    primaryBorder = primaryBorder,
    onPrimary = onPrimary,
    textPrimary = textPrimary,
    textSecondary = textSecondary,
    textMuted = textMuted,
    infoText = infoText,
    infoDot = infoDot,
    infoBg = infoBg,
    successText = successText,
    successDot = successDot,
    successBg = successBg,
    warningText = warningText,
    warningDot = warningDot,
    warningBg = warningBg,
    urgentText = urgentText,
    urgentDot = urgentDot,
    urgentBg = urgentBg,
    dangerText = dangerText,
    dangerDot = dangerDot,
    dangerBg = dangerBg,
)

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
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginCard(
            modifier = modifier,
            shape = shape,
            backgroundColor = backgroundColor,
            borderColor = borderColor,
            padding = padding,
            onClick = onClick,
            content = content,
        )
    }
}

@Composable
internal fun DesktopBadge(
    text: String,
    accent: Color,
    backgroundColor: Color = accent.copy(alpha = if (DesktopDesign.palette.isDark) 0.18f else 0.11f),
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
) {
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginStatusBadge(
            text = text,
            accent = accent,
            backgroundColor = backgroundColor,
            modifier = modifier,
            dotColor = dotColor,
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
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginSegmentedTabs(
            items = items.map { (key, label) -> SegmentedTabItem(key = key, label = label) },
            selected = selected,
            onSelect = onSelect,
            modifier = modifier,
        )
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
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginButton(
            text = text,
            onClick = onClick,
            modifier = modifier,
            variant = PluginButtonVariant.PRIMARY,
            enabled = enabled,
            height = 32.dp,
            icon = icon,
            contentPadding = contentPadding,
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
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginButton(
            text = text,
            onClick = onClick,
            modifier = modifier,
            variant = PluginButtonVariant.OUTLINE,
            enabled = enabled,
            height = 32.dp,
            icon = icon,
            accent = accent,
            contentPadding = contentPadding,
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
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginButton(
            text = text,
            onClick = onClick,
            modifier = modifier,
            variant = PluginButtonVariant.GHOST,
            enabled = enabled,
            height = 30.dp,
            icon = icon,
            accent = color,
            contentPadding = contentPadding,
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
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginEmptyState(
            title = title,
            description = subtitle,
            modifier = modifier,
            icon = icon,
            actionLabel = actionLabel,
            onAction = onAction,
            secondaryActionLabel = secondaryActionLabel,
            onSecondaryAction = onSecondaryAction,
        )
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
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            modifier = modifier,
            label = label,
            enabled = enabled,
            isError = isError,
            height = height,
            singleLine = singleLine,
            maxLines = maxLines,
            textStyleExtra = textStyleExtra,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
        )
    }
}

@Composable
internal fun DesktopAsyncProgressLine(
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
    ProvidePluginUiTheme(tokens = DesktopDesign.palette.toPluginUiTokens()) {
        PluginAsyncProgressLine(busy = busy, modifier = modifier)
    }
}
