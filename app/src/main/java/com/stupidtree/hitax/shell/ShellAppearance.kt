package com.stupidtree.hitax.shell

import android.content.Context
import com.stupidtree.hitax.market.BuiltinTabIcons
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class ShellCorners(val title: String, val scale: Float) {
    STYLE("跟随主题", 1f),
    SHARP("微圆角", 0.35f),
    SOFT("大圆角", 1.4f);

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: STYLE
    }
}

internal data class ShellAppearance(
    val seed: Int? = null,
    val corners: ShellCorners = ShellCorners.STYLE,
    val icons: Map<String, String> = emptyMap(),
    val addedTabs: List<String> = emptyList(),
) {
    fun iconFor(id: String, preset: String?): Int? =
        BuiltinTabIcons.resolve(icons[id]) ?: BuiltinTabIcons.resolve(preset)
}

internal object ShellAppearanceStore {
    private const val FILE = "shell_appearance"
    private const val ICON_PREFIX = "icon:"
    const val MAX_EXTRA_TABS = 2

    fun read(context: Context): ShellAppearance {
        val values = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).all
        return ShellAppearance(
            seed = parseShellSeed(values["seed"] as? String),
            corners = ShellCorners.parse(values["corners"] as? String),
            icons = values.mapNotNull { (key, value) ->
                val icon = value as? String
                if (key.startsWith(ICON_PREFIX) && icon != null && BuiltinTabIcons.resolve(icon) != null) {
                    key.removePrefix(ICON_PREFIX) to icon
                } else null
            }.toMap(),
            addedTabs = (0 until MAX_EXTRA_TABS).mapNotNull { values["added:$it"] as? String }
                .filter { it.startsWith("custom:") && it.length <= 300 }
                .distinct(),
        )
    }

    fun save(context: Context, value: ShellAppearance) {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val editor = prefs.edit()
            .putString("seed", value.seed?.let(::formatShellSeed))
            .putString("corners", value.corners.name)
        (0 until MAX_EXTRA_TABS).forEach { editor.putString("added:$it", value.addedTabs.getOrNull(it)) }
        prefs.all.keys.filter { it.startsWith(ICON_PREFIX) }.forEach { editor.remove(it) }
        value.icons.forEach { (id, icon) -> editor.putString("$ICON_PREFIX$id", icon) }
        editor.apply()
    }
}

internal fun parseShellSeed(value: String?): Int? {
    val rgb = value?.trim()?.removePrefix("#") ?: return null
    if (!rgb.matches(Regex("[0-9a-fA-F]{6}"))) return null
    return rgb.toInt(16) or 0xff000000.toInt()
}

internal fun formatShellSeed(argb: Int): String =
    "#" + (argb and 0xffffff).toString(16).uppercase(java.util.Locale.ROOT).padStart(6, '0')

internal fun mixShellColors(first: Int, second: Int, fraction: Double): Int {
    fun component(shift: Int): Int {
        val a = first ushr shift and 255
        val b = second ushr shift and 255
        return (a + (b - a) * fraction).roundToInt() shl shift
    }
    return 0xff000000.toInt() or component(16) or component(8) or component(0)
}

internal fun shellColorLuminance(argb: Int): Double {
    fun channel(shift: Int): Double {
        val x = (argb ushr shift and 255) / 255.0
        return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
    }
    return channel(16) * 0.2126 + channel(8) * 0.7152 + channel(0) * 0.0722
}

internal fun shellReadableInk(background: Int): Int =
    if (shellColorLuminance(background) >= 0.179) 0xff000000.toInt() else -1

/** Keep accent text readable even for very light/dark custom seeds. */
internal fun shellReadableAccent(seed: Int, background: Int): Int {
    val base = shellColorLuminance(background)
    val ink = shellReadableInk(background)
    for (step in 0..20) {
        val candidate = mixShellColors(seed, ink, step / 20.0)
        val luminance = shellColorLuminance(candidate)
        if ((maxOf(base, luminance) + 0.05) / (minOf(base, luminance) + 0.05) >= 4.5) return candidate
    }
    return ink
}

internal fun customShellTabKey(pluginId: String, tabId: String) = "custom:$pluginId:$tabId"

internal fun <T> matchShellTab(
    id: String,
    entries: List<T>,
    pluginId: (T) -> String,
    tabId: (T) -> String,
): T? = entries.firstOrNull { customShellTabKey(pluginId(it), tabId(it)) == id }
    ?: entries.firstOrNull { tabId(it) == id }
    ?: entries.firstOrNull { pluginId(it) == id }
