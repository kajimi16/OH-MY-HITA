package com.stupidtree.hita.desktop

import androidx.compose.material.Colors
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Typography
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.stupidtree.hita.desktop.data.DesktopThemeMode

private val LightDesktopColors: Colors = lightColors(
    primary = Color(0xFF1E5AA8),
    primaryVariant = Color(0xFF16437E),
    secondary = Color(0xFF00796B),
    secondaryVariant = Color(0xFF004D40),
    background = Color(0xFFF7F9FC),
    surface = Color(0xFFFFFFFF),
    error = Color(0xFFBA1A1A),
    onPrimary = Color(0xFFFFFFFF),
    onSecondary = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1A1C1E),
    onSurface = Color(0xFF1A1C1E),
    onError = Color(0xFFFFFFFF),
)

private val DarkDesktopColors: Colors = darkColors(
    primary = Color(0xFF82B4FF),
    primaryVariant = Color(0xFF4F8CE0),
    secondary = Color(0xFF4DD0E1),
    secondaryVariant = Color(0xFF0097A7),
    background = Color(0xFF12151A),
    surface = Color(0xFF1B1F27),
    error = Color(0xFFFFB4AB),
    onPrimary = Color(0xFF082242),
    onSecondary = Color(0xFF00363D),
    onBackground = Color(0xFFE6E9EF),
    onSurface = Color(0xFFE6E9EF),
    onError = Color(0xFF690005),
)

@Composable
internal fun DesktopTheme(
    themeMode: DesktopThemeMode,
    content: @Composable () -> Unit,
) {
    val colors = if (themeMode.isDark) DarkDesktopColors else LightDesktopColors
    val typography = remember { Typography(defaultFontFamily = resolveDesktopFontFamily()) }
    MaterialTheme(
        colors = colors,
        typography = typography,
        content = content,
    )
}
