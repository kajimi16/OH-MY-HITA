package com.stupidtree.hitax.data.source.preference

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CourseReminderStoreTest {
    private val values = mutableMapOf<String, Int>()

    @Test
    fun defaultLeadTimeIsTenMinutes() {
        val store = CourseReminderStore(preferences())
        assertEquals(10, store.getReminderMinutes())
        assertFalse(store.isEnabled())
    }

    @Test
    fun selectedLeadTimeIsReadByNewStoreWithoutEnablingReminders() {
        val writer = CourseReminderStore(preferences())
        for (minutes in CourseReminderStore.REMINDER_MINUTE_OPTIONS) {
            writer.setReminderMinutes(minutes)
            val reader = CourseReminderStore(preferences())
            assertEquals(minutes, reader.getReminderMinutes())
            assertFalse(reader.isEnabled())
        }
    }

    private fun preferences() = fake(SharedPreferences::class.java) { _, method, args ->
        when (method) {
            "getInt" -> values[args[0] as String] ?: args[1]
            "getBoolean" -> args[1]
            "edit" -> fake(SharedPreferences.Editor::class.java) { editor, operation, inputs ->
                when (operation) {
                    "putInt" -> {
                        values[inputs[0] as String] = inputs[1] as Int
                        editor
                    }
                    "apply" -> null
                    else -> error("Unexpected edit: $operation")
                }
            }
            else -> error("Unexpected preference access: $method")
        }
    }

    private fun <T> fake(
        type: Class<T>,
        handle: (Any, String, Array<out Any?>) -> Any?,
    ): T = type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { instance, method, args ->
            handle(instance, method.name, args ?: emptyArray())
        },
    )!!
}
