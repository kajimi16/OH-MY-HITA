package com.stupidtree.hita.desktop.uikit

import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit

/**
 * 桌面插件共享语义色板，与宿主 `DesktopTheme`（Porcelain Light / Obsidian Dark）对齐。
 */
@Immutable
data class PluginUiTokens(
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

val LightPluginUiTokens = PluginUiTokens(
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

val DarkPluginUiTokens = PluginUiTokens(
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

val LocalPluginUiTokens = staticCompositionLocalOf<PluginUiTokens?> { null }

/**
 * 读取当前上下文的 [PluginUiTokens]；若未显式提供，则按 `MaterialTheme.colors.isLight` 自动推导。
 */
@Composable
@ReadOnlyComposable
fun pluginUiTokens(): PluginUiTokens =
    LocalPluginUiTokens.current ?: if (MaterialTheme.colors.isLight) LightPluginUiTokens else DarkPluginUiTokens

/**
 * 为插件子树注入 [LocalPluginUiTokens]（若外层宿主已同步明暗主题，也可直接透传）。
 */
@Composable
fun ProvidePluginUiTheme(
    isDark: Boolean = !MaterialTheme.colors.isLight,
    tokens: PluginUiTokens = if (isDark) DarkPluginUiTokens else LightPluginUiTokens,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalPluginUiTokens provides tokens, content = content)
}

val TnumTextStyle: TextStyle = TextStyle(fontFeatureSettings = "tnum")

/**
 * 中英混排等宽数字样式，保留系统默认无衬线字体以避免等宽字体回退锯齿。
 */
fun tnumTextStyle(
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
