package com.example.hita

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class HelloPluginTest {
    @Test fun exampleAgendaIsDeterministicForAnExplicitDate() {
        val item = agendaFor(LocalDate.of(2030, 1, 2), ZoneOffset.UTC).items().single()
        assertEquals("hello.demo", item.id)
        assertEquals(Instant.parse("2030-01-02T23:59:00Z").toEpochMilli(), item.dueMillis)
        assertEquals(2, HelloPlugin().requiresApi)
    }
}
