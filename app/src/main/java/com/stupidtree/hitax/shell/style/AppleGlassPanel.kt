package com.stupidtree.hitax.shell.style

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeChild

/** The Haze source draws both the blur and its tint (or a scrim on older Android). */
internal enum class AppleGlassPanel(
    private val lightAlpha: Float,
    private val darkAlpha: Float,
    private val radiusDp: Int,
) {
    DOCK(0.26f, 0.37f, 24),
    TODAY(0.25f, 0.33f, 18),
    DRAWER(0.44f, 0.50f, 26),
    ;

    fun tint(dark: Boolean, accent: Color? = null): Color {
        val base = if (dark) Color(0xFF121923) else Color(0xFFF9FCFF)
        val colored = if (accent == null) base else lerp(base, accent.copy(alpha = 1f), 0.17f)
        return colored.copy(alpha = if (dark) darkAlpha else lightAlpha)
    }

    // Don't draw a second Surface tint above the blur/scrim.
    fun container(dark: Boolean, hasSource: Boolean, useLegacyVeil: Boolean = false): Color = when {
        !hasSource -> tint(dark).copy(alpha = 0.88f)
        // Older Haze renders only a scrim. Lower the contrast of otherwise sharp text
        // behind the drawer while still letting the background color show.
        this == DRAWER && useLegacyVeil -> tint(dark).copy(alpha = 0.46f)
        else -> Color.Transparent
    }

    fun edge(dark: Boolean) = BorderStroke(
        0.8.dp,
        if (dark) Color.White.copy(alpha = 0.22f) else Color(0xFF7C9AB8).copy(alpha = 0.40f),
    )

    fun selectedContent(dark: Boolean): Color =
        if (dark) Color(0xFFA4D1FF) else Color(0xFF075397)

    fun modifier(
        state: HazeState?,
        shape: Shape,
        dark: Boolean,
        accent: Color? = null,
    ): Modifier = Modifier
        .then(
            if (state != null) {
                Modifier.hazeChild(
                    state = state,
                    shape = shape,
                    style = HazeStyle(tint = tint(dark, accent), blurRadius = radiusDp.dp, noiseFactor = 0.025f),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .border(edge(dark), shape)
}
