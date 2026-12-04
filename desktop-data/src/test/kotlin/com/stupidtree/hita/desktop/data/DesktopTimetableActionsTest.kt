package com.stupidtree.hita.desktop.data

import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimetableSnapshotDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.sql.DriverManager

class DesktopTimetableActionsTest {
    @get:Rule val folder = TemporaryFolder()

    private val draft = DesktopEventDraft("示例研讨", "测试教室", "示例教师", "合成备注", 3_600_000L, 7_200_000L)
    private fun empty() = TimetableBundle(TimetableSnapshotDto(1, emptyList()))

    @Test
    fun localCreateEditDeleteAndNotePersistWithoutTouchingOtherTables() {
        val path = folder.root.toPath().resolve("workbench.db")
        TimetableStore(path).use { store ->
            store.update { DesktopTimetableActions.create(it, "实验课表", id = "demo-a") }
            store.update { DesktopTimetableActions.create(it, "备用课表", id = "demo-b") }
            store.update { DesktopTimetableActions.saveEvent(it, "demo-a", draft, newId = "manual-a") }
            store.update { DesktopTimetableActions.saveEvent(it, "demo-b", draft, newId = "manual-b") }
        }
        TimetableStore(path).use { store ->
            val first = store.load()
            assertEquals("合成备注", first.eventDetails.getValue("manual-a").note)
            assertEquals("demo-b", DesktopTimetableActions.select(first, "demo-b")?.id)
            assertThrows(IllegalArgumentException::class.java) {
                store.update { DesktopTimetableActions.saveEvent(it, "demo-a", draft.copy(to = 1)) }
            }
            assertEquals(first, store.load())
            val changed = store.update {
                DesktopTimetableActions.saveEvent(it, "demo-a", draft.copy(note = "编辑后"), editingEventId = "manual-a")
            }
            assertEquals("编辑后", changed.eventDetails.getValue("manual-a").note)
            val after = store.update { DesktopTimetableActions.deleteEvent(it, "demo-a", "manual-a") }
            assertFalse("manual-a" in after.eventDetails)
            assertEquals(listOf("manual-b"), after.events.map { it.id })
            val final = store.update { DesktopTimetableActions.deleteTimetable(it, "demo-a") }
            assertEquals("demo-b", DesktopTimetableActions.select(final, "demo-a")?.id)
            assertEquals("manual-b", final.eventDetails.keys.single())
        }
    }

    @Test
    fun oldDatabaseCanOpenAndImportedCoursesCannotBeDeletedAsManualEvents() {
        val path = folder.root.toPath().resolve("old-layout.db")
        TimetableStore(path).use { store ->
            val table = DesktopTimetableActions.create(empty(), "示例导入", id = "demo")
            store.save(table.copy(events = listOf(EventDto("import", "CLASS", "示例", timetableId = "demo"))))
        }
        DriverManager.getConnection("jdbc:sqlite:$path").use { database ->
            database.createStatement().use { it.execute("DROP TABLE desktop_event_details") }
        }
        TimetableStore(path).use { reopened ->
            assertEquals("import", reopened.load().events.single().id)
            assertTrue(reopened.load().eventDetails.isEmpty())
            assertThrows(IllegalArgumentException::class.java) {
                reopened.update { DesktopTimetableActions.deleteEvent(it, "demo", "import") }
            }
        }
    }

    @Test
    fun jsonRoundTripKeepsManualMetadataAndImportCannotOverwriteLocalDraft() {
        val table = DesktopTimetableActions.create(empty(), "示例", id = "demo")
        val local = DesktopTimetableActions.saveEvent(table, "demo", draft, newId = "manual-a")
        val imported = TimetableTransferCodec.importJson(TimetableTransferCodec.exportJson(local))
        assertEquals(DesktopEventDetails("合成备注", true), imported.eventDetails["manual-a"])
        val incoming = local.copy(events = local.events.map { it.copy(place = "外部地点") }, eventDetails = emptyMap())
        val merged = TimetableMerger.merge(local, incoming).bundle
        assertEquals("测试教室", merged.events.single().place)
        assertEquals("合成备注", merged.eventDetails["manual-a"]?.note)
    }
}
