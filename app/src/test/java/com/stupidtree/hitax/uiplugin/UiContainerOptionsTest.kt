package com.stupidtree.hitax.uiplugin

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class UiContainerOptionsTest {
    @Test fun oldMetadataKeepsDefaultTitleBackAndTransition() {
        assertEquals(ResolvedUiContainer("Existing plugin", ContainerBack.DEFAULT, ContainerTransition.DEFAULT),
            resolveUiContainer(null, "Existing plugin", null))
        assertEquals("Supplied", resolveUiContainer("Supplied", "Default").title)
    }

    @Test fun pageAndPresetOverrideDefaultsIndependently() {
        val page = UiContainerOptions(title = "Page", back = "confirm")
        val preset = UiContainerOptions(title = "Preset", transition = "slide")
        val plugin = UiContainerOptions(title = "Plugin", back = "home", transition = "fade")
        assertEquals(ResolvedUiContainer("Page", ContainerBack.CONFIRM, ContainerTransition.SLIDE),
            resolveUiContainer(" ", "Default", page, preset, plugin))
        assertEquals(ResolvedUiContainer("Caller", ContainerBack.DEFAULT, ContainerTransition.NONE),
            resolveUiContainer("Caller", "Default", UiContainerOptions(back = "default", transition = "none"), plugin))
    }

    @Test fun malformedValuesAndUnregisteredPageKeysFallback() {
        val pages = uiContainerPagesFromJson(JsonParser.parseString(
            """{"safe":{"title":"Details","back":["home"],"transition":"bad"},"../bad":{"title":"No"},"nil":true}""",
        ))
        assertEquals(setOf("safe"), pages.keys)
        assertEquals(ResolvedUiContainer("Details", ContainerBack.HOME, ContainerTransition.FADE),
            resolveUiContainer(null, "Default", pages.getValue("safe"), UiContainerOptions(back = "home", transition = "fade")))
        assertNull(uiContainerFromJson(JsonParser.parseString("42")))
    }
}
