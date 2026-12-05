package com.stupidtree.hita.desktop

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Colors
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Shapes
import androidx.compose.material.Typography
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import kotlin.math.abs

/**
 * 桌面端语义化调色板：与 Compose Material 2 兼容，供主壳层及自定义桌面组件共享细腻的
 * 表面层次、边框细线与状态强调色，同时确保已打包的 v2 桌面插件无需重编即可继承主题色。
 */
@Immutable
internal data class DesktopPalette(
    val isDark: Boolean,
    val canvas: Color,
    val sidebar: Color,
    val card: Color,
    val subtleSurface: Color,
    val hoverSurface: Color,
    val border: Color,
    val borderStrong: Color,
    val primary: Color,
    val primarySoft: Color,
    val primaryBorder: Color,
    val secondary: Color,
    val secondarySoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
)

private val PorcelainLightPalette = DesktopPalette(
    isDark = false,
    canvas = Color(0xFFF5F7FB),
    sidebar = Color(0xFFEEF2F8),
    card = Color(0xFFFFFFFF),
    subtleSurface = Color(0xFFF1F5F9),
    hoverSurface = Color(0xFFE7EDF6),
    border = Color(0xFFE2E8F0),
    borderStrong = Color(0xFFCBD5E1),
    primary = Color(0xFF2563EB),
    primarySoft = Color(0xFFEFF6FF),
    primaryBorder = Color(0xFFBFDBFE),
    secondary = Color(0xFF0D9488),
    secondarySoft = Color(0xFFCCFBF1),
    warning = Color(0xFFD97706),
    warningSoft = Color(0xFFFEF3C7),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0xFFFEE2E2),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textMuted = Color(0xFF64748B),
)

private val ObsidianDarkPalette = DesktopPalette(
    isDark = true,
    canvas = Color(0xFF0D1117),
    sidebar = Color(0xFF131922),
    card = Color(0xFF161D27),
    subtleSurface = Color(0xFF1E2634),
    hoverSurface = Color(0xFF253042),
    border = Color(0xFF273142),
    borderStrong = Color(0xFF36445B),
    primary = Color(0xFF60A5FA),
    primarySoft = Color(0xFF1A2B48),
    primaryBorder = Color(0xFF294673),
    secondary = Color(0xFF2DD4BF),
    secondarySoft = Color(0xFF123332),
    warning = Color(0xFFFBBF24),
    warningSoft = Color(0xFF3A2C12),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF3D1D22),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    textMuted = Color(0xFF64748B),
)

internal val LocalDesktopPalette = staticCompositionLocalOf { PorcelainLightPalette }

internal object DesktopDesign {
    val palette: DesktopPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalDesktopPalette.current
}

/** 课表及今日时间线课程卡片的柔和配色组，按课程名称确定性哈希映射。 */
@Immutable
internal data class CourseColorScheme(
    val background: Color,
    val border: Color,
    val accentBar: Color,
    val title: Color,
    val subtitle: Color,
)

private val LightCourseSwatches = listOf(
    Color(0xFF2563EB), // cobalt
    Color(0xFF0D9488), // teal
    Color(0xFF7C3AED), // violet
    Color(0xFFDB2777), // rose
    Color(0xFFD97706), // amber
    Color(0xFF0284C7), // sky
    Color(0xFF059669), // emerald
    Color(0xFF4F46E5), // indigo
)

private val DarkCourseSwatches = listOf(
    Color(0xFF60A5FA),
    Color(0xFF2DD4BF),
    Color(0xFFA78BFA),
    Color(0xFFF472B6),
    Color(0xFFFBBF24),
    Color(0xFF38BDF8),
    Color(0xFF34D399),
    Color(0xFF818CF8),
)

internal fun courseColorFor(courseName: String, isDark: Boolean): CourseColorScheme {
    val normalized = courseName.trim().ifEmpty { "course" }
    val idx = abs(normalized.hashCode()) % LightCourseSwatches.size
    return if (isDark) {
        val accent = DarkCourseSwatches[idx]
        CourseColorScheme(
            background = accent.copy(alpha = 0.14f),
            border = accent.copy(alpha = 0.34f),
            accentBar = accent,
            title = Color(0xFFF1F5F9),
            subtitle = Color(0xFF94A3B8),
        )
    } else {
        val accent = LightCourseSwatches[idx]
        CourseColorScheme(
            background = accent.copy(alpha = 0.085f),
            border = accent.copy(alpha = 0.24f),
            accentBar = accent,
            title = Color(0xFF0F172A),
            subtitle = Color(0xFF475569),
        )
    }
}

private val LightDesktopColors: Colors = lightColors(
    primary = PorcelainLightPalette.primary,
    primaryVariant = Color(0xFF1D4ED8),
    secondary = PorcelainLightPalette.secondary,
    secondaryVariant = Color(0xFF0F766E),
    background = PorcelainLightPalette.canvas,
    surface = PorcelainLightPalette.card,
    error = PorcelainLightPalette.danger,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = PorcelainLightPalette.textPrimary,
    onSurface = PorcelainLightPalette.textPrimary,
    onError = Color.White,
)

private val DarkDesktopColors: Colors = darkColors(
    primary = ObsidianDarkPalette.primary,
    primaryVariant = Color(0xFF3B82F6),
    secondary = ObsidianDarkPalette.secondary,
    secondaryVariant = Color(0xFF14B8A6),
    background = ObsidianDarkPalette.canvas,
    surface = ObsidianDarkPalette.card,
    error = ObsidianDarkPalette.danger,
    onPrimary = Color(0xFF091B36),
    onSecondary = Color(0xFF042F2E),
    onBackground = ObsidianDarkPalette.textPrimary,
    onSurface = ObsidianDarkPalette.textPrimary,
    onError = Color(0xFF450A0A),
)

private val DesktopShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

@Composable
internal fun DesktopTheme(
    themeMode: DesktopThemeMode,
    content: @Composable () -> Unit,
) {
    val palette = if (themeMode.isDark) ObsidianDarkPalette else PorcelainLightPalette
    val colors = if (themeMode.isDark) DarkDesktopColors else LightDesktopColors
    val typography = remember {
        val family = resolveDesktopFontFamily()
        Typography(
            defaultFontFamily = family,
            h4 = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
            h5 = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
            h6 = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp),
            subtitle1 = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp),
            subtitle2 = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
            body1 = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
            body2 = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
            button = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
            caption = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
            overline = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp),
        )
    }
    CompositionLocalProvider(LocalDesktopPalette provides palette) {
        MaterialTheme(
            colors = colors,
            typography = typography,
            shapes = DesktopShapes,
            content = content,
        )
    }
}
