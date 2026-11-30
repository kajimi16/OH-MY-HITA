package com.stupidtree.hita.api

import org.junit.Assert.assertEquals
import org.junit.Test

class PluginToolTest {

    @Test
    fun typeAliasesNormalizeToModelTypes() {
        assertEquals("integer", PluginToolParam("count", "int").normalizedType())
        assertEquals("number", PluginToolParam("ratio", "double").normalizedType())
        assertEquals("boolean", PluginToolParam("enabled", "bool").normalizedType())
    }

    @Test
    fun toolNamesAreStableAcrossWhitespaceAndPunctuation() {
        assertEquals("my_tool", normalizeToolName("  My Tool!  "))
        assertEquals("search_timetable", normalizeToolName("search/timetable"))
    }

    @Test
    fun serviceKeyUsesItsNameAsIdentityLabel() {
        assertEquals("hita.demo", ServiceKey<Any>("hita.demo").name)
    }
}
