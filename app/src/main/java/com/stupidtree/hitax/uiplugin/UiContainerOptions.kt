package com.stupidtree.hitax.uiplugin

import com.google.gson.JsonElement

/** Optional host chrome metadata; this is not part of the plugin's binary API. */
data class UiContainerOptions(
    val title: String? = null,
    val back: String? = null,
    val transition: String? = null,
)

internal enum class ContainerBack { DEFAULT, CONFIRM, HOME }
internal enum class ContainerTransition { DEFAULT, NONE, FADE, SLIDE }

internal data class ResolvedUiContainer(
    val title: String,
    val back: ContainerBack,
    val transition: ContainerTransition,
)

internal fun resolveUiContainer(
    callerTitle: String?,
    fallbackTitle: String,
    vararg options: UiContainerOptions?,
): ResolvedUiContainer {
    val title = (listOf(callerTitle) + options.map { it?.title }).firstNotNullOfOrNull { raw ->
        raw?.trim()?.takeIf { it.isNotBlank() }?.take(100)
    } ?: fallbackTitle
    val back = options.firstNotNullOfOrNull { option ->
        when (option?.back) {
            "default" -> ContainerBack.DEFAULT
            "confirm" -> ContainerBack.CONFIRM
            "home" -> ContainerBack.HOME
            else -> null
        }
    } ?: ContainerBack.DEFAULT
    val transition = options.firstNotNullOfOrNull { option ->
        when (option?.transition) {
            "default" -> ContainerTransition.DEFAULT
            "none" -> ContainerTransition.NONE
            "fade" -> ContainerTransition.FADE
            "slide" -> ContainerTransition.SLIDE
            else -> null
        }
    } ?: ContainerTransition.DEFAULT
    return ResolvedUiContainer(title, back, transition)
}

internal fun uiContainerFromJson(element: JsonElement?): UiContainerOptions? {
    val obj = element?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    fun text(key: String): String? = obj.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
        ?.asString
    return UiContainerOptions(text("title"), text("back"), text("transition"))
}

internal fun uiContainerPagesFromJson(element: JsonElement?): Map<String, UiContainerOptions> =
    element?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet().orEmpty()
        .asSequence().take(64).mapNotNull { (id, value) ->
            if (id.matches(Regex("^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}$"))) {
                uiContainerFromJson(value)?.let { id to it }
            } else null
        }.toMap()
