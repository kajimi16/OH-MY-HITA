package com.stupidtree.hita.desktop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import java.sql.SQLException

class TimetableStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val importer = IcsImporter()

    @Test
    fun saveAndReopenKeepsSnapshotSubjectsAndEvents() {
        val bundle = importFixture()
        val db = databasePath()

        TimetableStore(db).use { it.save(bundle) }

        TimetableStore(db).use { store ->
            val loaded = store.load()
            assertEquals(bundle.snapshot, loaded.snapshot)
            assertEquals(bundle.subjects.sortedBy { it.id }, loaded.subjects.sortedBy { it.id })
            assertEquals(bundle.events.sortedBy { it.id }, loaded.events.sortedBy { it.id })
        }
    }

    @Test
    fun failedSaveRollsBackAndLeavesPreviousDataIntact() {
        val bundle = importFixture()
        val db = databasePath()
        TimetableStore(db).use { store ->
            store.save(bundle)
            val broken = bundle.copy(
                events = bundle.events + bundle.events.first().copy(
                    id = "broken-event",
                    subjectId = "missing-subject",
                ),
            )
            assertThrows(SQLException::class.java) { store.save(broken) }

            val loaded = store.load()
            assertEquals(bundle.events.size, loaded.events.size)
            assertEquals(bundle.subjects.size, loaded.subjects.size)
            assertTrue(loaded.events.none { it.id == "broken-event" })
        }
    }

    @Test
    fun emptySaveClearsPreviousRowsInOneTransaction() {
        val bundle = importFixture()
        val db = databasePath()
        TimetableStore(db).use { store ->
            store.save(bundle)
            store.save(com.stupidtree.hita.api.dto.TimetableSnapshotDto())
            assertTrue(store.loadEvents().isEmpty())
            assertTrue(store.loadSubjects().isEmpty())
            assertTrue(store.loadSnapshot().timetables.isEmpty())
        }
    }

    private fun importFixture(): TimetableBundle {
        val text = javaClass.classLoader!!.getResource("fixtures/simple.ics.txt")!!.readText()
        return importer.import(text, "tt-store", "存储测试").bundle
    }

    private fun databasePath(): Path = temp.newFile("timetable.db").toPath()
}
