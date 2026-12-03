package com.stupidtree.hitax.feedback

import android.content.SharedPreferences
import com.stupidtree.hita.api.FeedbackSettings
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackSettingsStoreTest {
    private val values = mutableMapOf<String, Any?>()

    @Test
    fun defaultsAreOptIn() {
        assertEquals(FeedbackSettings(false, false, 1f), newStore().read())
    }

    @Test
    fun independentTogglesAndVolumeSurviveRecreatingTheStore() {
        val writer = newStore()
        writer.write(FeedbackSettings(soundEnabled = true, volume = 0.35f))
        assertEquals(FeedbackSettings(true, false, 0.35f), newStore().read())
        writer.write(writer.read().copy(soundEnabled = false, hapticEnabled = true))
        assertEquals(FeedbackSettings(false, true, 0.35f), newStore().read())
    }

    @Test
    fun unsafeVolumeIsNormalizedOnWriteAndRead() {
        val writer = newStore()
        for ((input, expected) in listOf(-0.1f to 0f, 1.5f to 1f, Float.NaN to 1f)) {
            assertEquals(expected, writer.write(FeedbackSettings(volume = input)).volume, 0f)
            assertEquals(expected, newStore().read().volume, 0f)
        }
        values["volume"] = -0.5f
        assertEquals(0f, newStore().read().volume, 0f)
    }

    private fun newStore() = FeedbackSettingsStore(fake(SharedPreferences::class.java) { _, method, args ->
        when (method) {
            "getBoolean", "getFloat" -> values[args[0] as String] ?: args[1]
            "edit" -> {
                val staged = mutableMapOf<String, Any?>()
                fake(SharedPreferences.Editor::class.java) { editor, operation, inputs ->
                    when (operation) {
                        "putBoolean", "putFloat" -> {
                            staged[inputs[0] as String] = inputs[1]
                            editor
                        }
                        "apply" -> values.putAll(staged)
                        else -> error("Unexpected edit: $operation")
                    }
                }
            }
            else -> error("Unexpected preference access: $method")
        }
    })

    private fun <T> fake(
        type: Class<T>,
        handle: (Any, String, Array<out Any?>) -> Any?,
    ): T = type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { instance, method, args ->
            handle(instance, method.name, args ?: emptyArray())
        },
    )!!
}
