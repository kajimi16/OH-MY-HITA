package com.stupidtree.hita.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class WeekCourseLayoutTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val monday = LocalDate.of(2026, 12, 7)
    private val rows = listOf(
        TimePeriodDto(8, 0, 8, 50),
        TimePeriodDto(9, 0, 9, 50),
        TimePeriodDto(10, 0, 10, 50),
    )
    private fun time(day: Long, hour: Int, minutes: Int = 0): Long =
        monday.plusDays(day).atTime(hour, minutes).atZone(zone).toInstant().toEpochMilli()

    private fun event(id: String, from: Long, to: Long) =
        EventDto(id, "CLASS", "测试课程 $id", from = from, to = to, place = "示例教室")

    private fun layout(events: List<EventDto>) = buildWeekCourseLayout(events, rows, weekWindowAt(time(0, 8), zone), zone)

    @Test fun groupedOverlapsReuseLanesAndAdjacentIndependentCoursesStayFullWidth() {
        val a = event("a", time(0, 8), time(0, 9))
        val b = event("b", time(0, 8, 30), time(0, 9, 30))
        val c = event("c", time(0, 9), time(0, 10))
        val adjacent = event("d", time(0, 10), time(0, 10, 50))
        val anotherDay = event("e", time(1, 8, 30), time(1, 9, 30))
        val cases = listOf(c, adjacent, b, recentlyEnded(), anotherDay, a)
        val actual = layout(cases)
        assertEquals(actual, layout(cases.reversed()))
        assertEquals(listOf(0 to 2, 1 to 2, 0 to 2, 0 to 1),
            actual.cardsByDay.getValue(monday).map { it.columnIndex to it.columnCount })
        assertEquals(1, actual.cardsByDay.getValue(monday.plusDays(1)).single().columnCount)
    }

    @Test fun disjointCoursesWithinOnePeriodDoNotSplitAndIdenticalTimesHaveIndependentCards() {
        val early = event("a", time(0, 9), time(0, 9, 20))
        val later = event("b", time(0, 9, 20), time(0, 9, 40))
        val tie = event("c", later.from, later.to)
        val cards = layout(listOf(tie, early, later)).cardsByDay.getValue(monday)
        assertEquals(listOf(1, 2, 2), cards.map { it.columnCount })
        assertEquals(listOf(0, 0, 1), cards.map { it.columnIndex })
    }

    @Test fun crossingMidnightClipsOnlyTheVisiblePartAndExtendsTimeAxis() {
        val overnight = event("overnight", time(-1, 23, 40), time(0, 0, 15))
        val atEnd = event("edge", time(6, 23, 30), time(7, 0, 10))
        val result = layout(listOf(overnight, atEnd, event("zero", time(0, 8), time(0, 8))))
        assertEquals(0, result.startMinute)
        assertEquals(1440, result.endMinute)
        val first = result.cardsByDay.getValue(monday).single()
        assertEquals(0.0, first.startMinute, 0.01)
        assertEquals(15.0, first.endMinute, 0.01)
        assertEquals(1440.0, result.cardsByDay.getValue(monday.plusDays(6)).single().endMinute, 0.01)
    }

    @Test fun weeklyDatesRemainUniqueOnAClockChangeSunday() {
        val ny = ZoneId.of("America/New_York")
        val at = LocalDate.of(2026, 3, 8).atTime(23, 50).atZone(ny).toInstant().toEpochMilli()
        val week = weekWindowAt(at, ny)
        val result = buildWeekCourseLayout(listOf(event("dst", at, at + 20 * 60_000L)), rows, week, ny)
        assertEquals((7L * 24 - 1) * 60 * 60 * 1000, week.endMillis - week.startMillis)
        assertEquals(7, result.days.distinct().size)
        assertEquals(1440.0, result.cardsByDay.getValue(result.days.last()).single().endMinute, 0.01)
    }

    @Test fun composeCardsUseSeparateHitTargetsAndDoubleClickRoutesToEdit() {
        val a = event("left", time(0, 9), time(0, 9, 45))
        val b = event("right", time(0, 9), time(0, 9, 45))
        val viewed = mutableListOf<String>()
        val edited = mutableListOf<String>()
        val scene = ImageComposeScene(width = 1000, height = 500, density = Density(1f)) {
            DesktopTheme(DesktopThemeMode.LIGHT) {
                TimetableGrid(layout(listOf(a, b)), null, Modifier.fillMaxSize(),
                    onSelect = { viewed.add(it.id) }, onEdit = { edited.add(it.id) })
            }
        }
        try {
            val firstFrame = scene.render()
            assertEquals(1000, firstFrame.width)
            firstFrame.close()
            fun click(x: Float) {
                val point = Offset(x, 126f)
                scene.sendPointerEvent(PointerEventType.Move, point)
                scene.sendPointerEvent(PointerEventType.Press, point, button = PointerButton.Primary)
                scene.sendPointerEvent(PointerEventType.Release, point, button = PointerButton.Primary)
            }
            click(86f)
            // Wait for the single-click recognizer's double-click window before clicking the other lane.
            Thread.sleep(450)
            scene.render().close()
            click(151f)
            Thread.sleep(75)
            click(151f)
            scene.render().close()
            assertEquals(listOf("left"), viewed)
            assertEquals(listOf("right"), edited)
            assertFalse("left" in edited)
            assertTrue("right" !in viewed)
        } finally {
            scene.close()
        }
    }

    @Test fun displayAxisCompressesOnlyUnoccupiedGapsOver35Minutes() {
        val linearLayout = layout(listOf(event("a", time(0, 8), time(0, 8, 50))))
        val linearAxis = buildTimetableDisplayAxis(linearLayout, scale = 1.12f)
        assertTrue(linearAxis.breakBands.isEmpty())
        assertEquals(60f * 1.12f, linearAxis.minuteToDp(540.0), 0.01f)

        val hitszPeriods = listOf(
            TimePeriodDto(8, 0, 8, 50),
            TimePeriodDto(8, 55, 9, 45),
            TimePeriodDto(10, 5, 10, 55),
            TimePeriodDto(11, 0, 11, 50),
            TimePeriodDto(14, 0, 14, 50),
            TimePeriodDto(14, 55, 15, 45),
            TimePeriodDto(16, 0, 16, 50),
            TimePeriodDto(18, 45, 19, 35),
        )
        val week = weekWindowAt(time(0, 8), zone)
        val freeBreakLayout = buildWeekCourseLayout(
            listOf(event("morning", time(0, 8), time(0, 9, 45))),
            hitszPeriods,
            week,
            zone,
        )
        val compressedAxis = buildTimetableDisplayAxis(freeBreakLayout, scale = 1.12f)
        assertEquals(listOf("午休", "晚间"), compressedAxis.breakBands.map { it.label })
        assertEquals(22f, compressedAxis.rangeHeightDp(710.0, 840.0), 0.01f)
        assertEquals(22f, compressedAxis.rangeHeightDp(1010.0, 1125.0), 0.01f)

        // 若有日程跨越午休时段，午休不被压缩，仅压缩无遮挡的晚间休息。
        val noonBusyLayout = buildWeekCourseLayout(
            listOf(event("noon-meeting", time(1, 12, 0), time(1, 13, 30))),
            hitszPeriods,
            week,
            zone,
        )
        val noonBusyAxis = buildTimetableDisplayAxis(noonBusyLayout, scale = 1.12f)
        assertEquals(listOf("晚间"), noonBusyAxis.breakBands.map { it.label })
    }

    private fun recentlyEnded() = event("outside", time(-1, 8), time(-1, 9))
}
