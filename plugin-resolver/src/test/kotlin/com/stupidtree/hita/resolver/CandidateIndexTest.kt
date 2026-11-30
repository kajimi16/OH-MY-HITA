package com.stupidtree.hita.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateIndexTest {

    private val dexId = PluginId("com.example.dex")
    private val uiId = PluginId("com.example.ui")
    private val jarId = PluginId("com.example.jar")
    private val apkId = PluginId("com.example.apk")

    private fun candidate(type: PluginType, id: PluginId): Candidate =
        TestFixtures.candidate(TestFixtures.manifest(id = id.value, type = type))

    @Test
    fun defaultProfileExcludesJarCandidates() {
        val index = CandidateIndex.build(
            listOf(candidate(PluginType.JAR, jarId)),
            emptyList(),
            TestFixtures.host(),
        )
        assertTrue(index.candidates(jarId).isEmpty())
    }

    @Test
    fun explicitJarSupportKeepsJarCandidates() {
        val index = CandidateIndex.build(
            listOf(candidate(PluginType.JAR, jarId)),
            emptyList(),
            TestFixtures.host(),
            supportedTypes = setOf(PluginType.JAR),
        )
        assertEquals(listOf(jarId), index.candidates(jarId).map { it.manifest.id })
    }

    @Test
    fun defaultProfileKeepsDexAndUi() {
        val index = CandidateIndex.build(
            listOf(candidate(PluginType.DEX, dexId), candidate(PluginType.UI, uiId)),
            emptyList(),
            TestFixtures.host(),
        )
        assertEquals(1, index.candidates(dexId).size)
        assertEquals(1, index.candidates(uiId).size)
    }

    @Test
    fun apkIsExcludedEvenWhenExplicitlySupported() {
        val index = CandidateIndex.build(
            listOf(candidate(PluginType.APK, apkId)),
            emptyList(),
            TestFixtures.host(),
            supportedTypes = setOf(PluginType.APK),
        )
        assertTrue(index.candidates(apkId).isEmpty())
    }
}
