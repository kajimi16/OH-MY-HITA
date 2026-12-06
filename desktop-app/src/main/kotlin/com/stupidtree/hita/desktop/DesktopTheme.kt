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
    val secondary: Color,
    val secondarySoft: Color,
    val infoText: Color,
    val infoDot: Color,
    val infoBg: Color,
    val successText: Color,
    val successDot: Color,
    val successBg: Color,
    val warning: Color,
    val warningText: Color,
    val warningDot: Color,
    val warningBg: Color,
    val warningSoft: Color,
    val urgentText: Color,
    val urgentDot: Color,
    val urgentBg: Color,
    val danger: Color,
    val dangerText: Color,
    val dangerDot: Color,
    val dangerBg: Color,
    val dangerSoft: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
)

private val PorcelainLightPalette = DesktopPalette(
    isDark = false,
    canvas = Color(0xFFFFFFFF),
    sidebar = Color(0xFFF3F5F8),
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
    secondary = Color(0xFF0D9488),
    secondarySoft = Color(0xFFECFDF3),
    infoText = Color(0xFF1D4ED8),
    infoDot = Color(0xFF3B82F6),
    infoBg = Color(0xFFEFF6FF),
    successText = Color(0xFF166534),
    successDot = Color(0xFF10B981),
    successBg = Color(0xFFECFDF3),
    warning = Color(0xFF92400E),
    warningText = Color(0xFF92400E),
    warningDot = Color(0xFFF59E0B),
    warningBg = Color(0xFFFFFBEB),
    warningSoft = Color(0xFFFFFBEB),
    urgentText = Color(0xFF9A3412),
    urgentDot = Color(0xFFF97316),
    urgentBg = Color(0xFFFFF7ED),
    danger = Color(0xFFB91C1C),
    dangerText = Color(0xFFB91C1C),
    dangerDot = Color(0xFFEF4444),
    dangerBg = Color(0xFFFEF2F2),
    dangerSoft = Color(0xFFFEF2F2),
    textPrimary = Color(0xFF18181B),
    textSecondary = Color(0xFF525866),
    textMuted = Color(0xFF848D9C),
)

private val ObsidianDarkPalette = DesktopPalette(
    isDark = true,
    canvas = Color(0xFF181B20),
    sidebar = Color(0xFF111318),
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
    secondary = Color(0xFF2DD4BF),
    secondarySoft = Color(0xFF132E24),
    infoText = Color(0xFF93C5FD),
    infoDot = Color(0xFF60A5FA),
    infoBg = Color(0xFF1B2A4A),
    successText = Color(0xFF6EE7B7),
    successDot = Color(0xFF34D399),
    successBg = Color(0xFF132E24),
    warning = Color(0xFFFCD34D),
    warningText = Color(0xFFFCD34D),
    warningDot = Color(0xFFFBBF24),
    warningBg = Color(0xFF362912),
    warningSoft = Color(0xFF362912),
    urgentText = Color(0xFFFDBA74),
    urgentDot = Color(0xFFFB923C),
    urgentBg = Color(0xFF3B2112),
    danger = Color(0xFFFCA5A5),
    dangerText = Color(0xFFFCA5A5),
    dangerDot = Color(0xFFF87171),
    dangerBg = Color(0xFF3A1B1E),
    dangerSoft = Color(0xFF3A1B1E),
    textPrimary = Color(0xFFF4F4F6),
    textSecondary = Color(0xFFA0A8B8),
    textMuted = Color(0xFF6E7787),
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

private val LightCourseSchemes = listOf(
    // 0: Cobalt
    CourseColorScheme(Color(0xFFEFF6FF), Color(0xFFBFDBFE), Color(0xFF2563EB), Color(0xFF1E3A8A), Color(0xFF3B5998)),
    // 1: Emerald
    CourseColorScheme(Color(0xFFECFDF5), Color(0xFFA7F3D0), Color(0xFF059669), Color(0xFF064E3B), Color(0xFF047857)),
    // 2: Violet
    CourseColorScheme(Color(0xFFF5F3FF), Color(0xFFDDD6FE), Color(0xFF7C3AED), Color(0xFF4C1D95), Color(0xFF6D28D9)),
    // 3: Amber
    CourseColorScheme(Color(0xFFFFFBEB), Color(0xFFFDE68A), Color(0xFFD97706), Color(0xFF78350F), Color(0xFF92400E)),
    // 4: Rose
    CourseColorScheme(Color(0xFFFFF1F2), Color(0xFFFECDD3), Color(0xFFE11D48), Color(0xFF881337), Color(0xFFBE123C)),
    // 5: Sky
    CourseColorScheme(Color(0xFFF0F9FF), Color(0xFFBAE6FD), Color(0xFF0284C7), Color(0xFF0C4A6E), Color(0xFF0369A1)),
    // 6: Teal
    CourseColorScheme(Color(0xFFF0FDFA), Color(0xFF99F6E4), Color(0xFF0D9488), Color(0xFF134E4A), Color(0xFF0F766E)),
    // 7: Indigo
    CourseColorScheme(Color(0xFFEEF2FF), Color(0xFFC7D2FE), Color(0xFF4F46E5), Color(0xFF312E81), Color(0xFF4338CA)),
)

private val DarkCourseSchemes = listOf(
    // 0: Cobalt
    CourseColorScheme(Color(0xFF172554), Color(0xFF1E40AF), Color(0xFF60A5FA), Color(0xFFDBEAFE), Color(0xFF93C5FD)),
    // 1: Emerald
    CourseColorScheme(Color(0xFF063628), Color(0xFF065F46), Color(0xFF34D399), Color(0xFFD1FAE5), Color(0xFF6EE7B7)),
    // 2: Violet
    CourseColorScheme(Color(0xFF27174A), Color(0xFF5B21B6), Color(0xFFA78BFA), Color(0xFFEDE9FE), Color(0xFFC4B5FD)),
    // 3: Amber
    CourseColorScheme(Color(0xFF3B250C), Color(0xFF92400E), Color(0xFFFBBF24), Color(0xFFFEF3C7), Color(0xFFFCD34D)),
    // 4: Rose
    CourseColorScheme(Color(0xFF3F1524), Color(0xFF9F1239), Color(0xFFFB7185), Color(0xFFFFE4E6), Color(0xFFFDA4AF)),
    // 5: Sky
    CourseColorScheme(Color(0xFF0F2D44), Color(0xFF075985), Color(0xFF38BDF8), Color(0xFFE0F2FE), Color(0xFF7DD3FC)),
    // 6: Teal
    CourseColorScheme(Color(0xFF0F3332), Color(0xFF115E59), Color(0xFF2DD4BF), Color(0xFFCCFBF1), Color(0xFF5EEAD4)),
    // 7: Indigo
    CourseColorScheme(Color(0xFF1E1B4B), Color(0xFF3730A3), Color(0xFF818CF8), Color(0xFFE0E7FF), Color(0xFFA5B4FC)),
)

internal fun courseColorFor(courseName: String, isDark: Boolean): CourseColorScheme {
    val normalized = courseName.trim().ifEmpty { "course" }
    val idx = abs(normalized.hashCode()) % LightCourseSchemes.size
    return if (isDark) DarkCourseSchemes[idx] else LightCourseSchemes[idx]
}

private val LightDesktopColors: Colors = lightColors(
    primary = Color(0xFF2563EB),
    primaryVariant = Color(0xFF1D4ED8),
    secondary = Color(0xFF0D9488),
    secondaryVariant = Color(0xFF0F766E),
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    error = Color(0xFFB91C1C),
    onPrimary = Color(0xFFFFFFFF),
    onSecondary = Color(0xFFFFFFFF),
    onBackground = Color(0xFF18181B),
    onSurface = Color(0xFF18181B),
    onError = Color(0xFFFFFFFF),
)

private val DarkDesktopColors: Colors = darkColors(
    primary = Color(0xFF60A5FA),
    primaryVariant = Color(0xFF3B82F6),
    secondary = Color(0xFF2DD4BF),
    secondaryVariant = Color(0xFF14B8A6),
    background = Color(0xFF181B20),
    surface = Color(0xFF1E2229),
    error = Color(0xFFF87171),
    onPrimary = Color(0xFF091933),
    onSecondary = Color(0xFF042F2E),
    onBackground = Color(0xFFF4F4F6),
    onSurface = Color(0xFFF4F4F6),
    onError = Color(0xFF450A0A),
)

private val DesktopShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

internal val TabularNumeralStyle = TextStyle(fontFeatureSettings = "tnum")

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
            h4 = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
            h5 = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
            h6 = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
            subtitle1 = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
            subtitle2 = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
            body1 = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
            body2 = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
            button = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
            caption = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.1.sp),
            overline = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.1.sp),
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
