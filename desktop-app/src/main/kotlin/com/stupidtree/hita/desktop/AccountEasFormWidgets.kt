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
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode

@Composable
internal fun EndpointChannelSelector(
    selected: HitszEasEndpointMode,
    enabled: Boolean,
    onSelect: (HitszEasEndpointMode) -> Unit,
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HitszEasEndpointMode.entries.forEach { mode ->
            val active = mode == selected
            val interaction = remember(mode) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val bg = when {
                active -> palette.selectedSurface
                hovered && enabled -> palette.hoverSurface
                else -> palette.subtleSurface
            }
            val border = if (active) palette.primaryBorder else palette.border
            val fg = when {
                !enabled -> palette.textMuted
                active -> palette.primary
                else -> palette.textSecondary
            }
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(shape)
                    .background(bg, shape)
                    .border(1.dp, border, shape)
                    .then(
                        if (enabled) {
                            Modifier
                                .hoverable(interaction)
                                .clickable(interactionSource = interaction, indication = null) { onSelect(mode) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = endpointShortLabel(mode),
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun endpointShortLabel(mode: HitszEasEndpointMode): String = when (mode) {
    HitszEasEndpointMode.DIRECT -> "校内直连"
    HitszEasEndpointMode.PROXY -> "校外代理"
}

@Composable
internal fun AccountInlineBanner(
    icon: ImageVector,
    text: String,
    accent: Color,
    backgroundColor: Color,
    borderColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = text,
            fontSize = 12.sp,
            color = accent,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun DesktopAccountSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    enabled: Boolean,
    height: Dp = 36.dp,
    onSubmit: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val stroke = when {
        !enabled -> palette.border.copy(alpha = 0.6f)
        focused -> palette.primary
        else -> palette.border
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textSecondary,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .background(if (enabled) palette.subtleSurface else palette.subtleSurface.copy(alpha = 0.5f), shape)
                .border(1.dp, stroke, shape)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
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
                    singleLine = true,
                    visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = if (enabled) palette.textPrimary else palette.textMuted,
                        fontFamily = MaterialTheme.typography.body1.fontFamily,
                    ),
                    cursorBrush = SolidColor(palette.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused },
                )
            }
            Text(
                text = if (revealed) "隐藏" else "显示",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) palette.textSecondary else palette.textMuted,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = enabled, onClick = onToggleReveal)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
internal fun DesktopCheckBoxSquare(checked: Boolean) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .size(15.dp)
            .clip(shape)
            .background(if (checked) palette.primary else palette.card, shape)
            .border(1.dp, if (checked) palette.primary else palette.borderStrong, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                imageVector = DesktopIcons.Check,
                contentDescription = null,
                tint = palette.onPrimary,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}
