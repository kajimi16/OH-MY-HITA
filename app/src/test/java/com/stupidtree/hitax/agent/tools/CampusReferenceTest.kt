package com.stupidtree.hitax.agent.tools

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking

class CampusReferenceTest {
    private val asset = File("src/main/assets/campus_reference_hitsz.json").readText()
    private val reference = CampusReference.decode(asset)
    private val today = LocalDate.of(2026, 12, 4)

    @Test fun publishedCalendarHasBoundariesAndNoAssumedHoliday() {
        val matches = queryCalendar("""{"date":"2027-01-10","type":"term"}""")
        assertEquals("published_reference", matches.get("status").asString)
        assertEquals("hitsz-2026.12.04", matches.get("version").asString)
        val item = matches.getAsJsonObject("data").getAsJsonArray("entries")[0].asJsonObject
        assertEquals("2026-08-31", item.get("from").asString)
        assertTrue(item.get("source").asString.startsWith("https://due.hitsz.edu.cn/"))
        assertEquals("not_available", queryCalendar("""{"date":"2027-01-11"}""").get("status").asString)
        assertEquals("not_available", queryCalendar("""{"date":"2026-12-04","type":"holiday"}""").get("status").asString)
    }

    @Test fun trialShuttleDoesNotInventCurrentOrNextDeparture() {
        val history = queryBus("""{"query":"哈工大信息楼"}""")
        assertEquals("not_available", history.get("status").asString)
        val record = history.getAsJsonObject("data")
        assertEquals(0, record.getAsJsonArray("routes").size())
        assertEquals(1, record.getAsJsonArray("historical_sources_not_current").size())
        val active = queryBus("""{"date":"2026-11-23","query":"哈工大信息楼"}""")
        assertEquals("published_reference", active.get("status").asString)
        val windows = active.getAsJsonObject("data").getAsJsonArray("routes")[0].asJsonObject.getAsJsonArray("windows")
        assertEquals("07:30", windows[0].asJsonObject.get("start").asString)
        assertEquals(6, windows.size())
        assertEquals("not_available", queryBus("""{"date":"2026-11-24"}""").get("status").asString)
        assertEquals("not_available", queryBus("""{"date":"2026-10-10","query":"不存在的站点"}""").get("status").asString)
    }

    @Test fun registryValidatesArgumentsAndReturnsStructuredObservation() = runBlocking {
        val registry = ReActToolRegistry().apply { registerCampusReferenceTools({ reference }, { today }) }
        val spec = requireNotNull(registry.spec("query_campus_calendar"))
        suspend fun call(args: String): ToolExecution {
            val prepared = registry.prepareCall(spec, args) as PreparedCall.Valid
            return registry.runPipeline(spec, prepared.call) {
                reference.calendarResult(prepared.call.arguments, today)
            }
        }
        val result = call("""{"date":"2026-12-04"}""")
        assertFalse(result.error)
        assertEquals("published_reference", obj(result.text).get("status").asString)
        val invalid = call("""{"date":"2026-02-30"}""")
        assertTrue(invalid.error)
        assertTrue(invalid.text.contains("日期不存在"))
        val wrongType = call("""{"date":123}""")
        assertTrue(wrongType.error)
        assertTrue(ReActToolRegistry.createDefault().names().containsAll(registry.names()))
    }

    @Test fun rejectsInvalidBuffersSchedulesAndLocalSourceCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            CampusReferenceStore.read(ByteArray(CampusReferenceStore.MAX_BYTES + 1).inputStream())
        }
        assertThrows(IllegalArgumentException::class.java) { CampusReference.decode("[".repeat(12) + "]".repeat(12)) }
        assertThrows(IllegalArgumentException::class.java) {
            CampusReference.decode(asset.replace("https://due.hitsz.edu.cn", "https://example.invalid@due.hitsz.edu.cn"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CampusReference.decode(asset.replace("07:30", "09:36"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            queryCalendar("""{"date":"2026-12-05","through":"2026-12-04"}""")
        }
    }

    private fun obj(text: String) = JsonParser.parseString(text).asJsonObject
    private fun queryCalendar(json: String) = obj(reference.calendarResult(obj(json), today))
    private fun queryBus(json: String) = obj(reference.shuttleResult(obj(json), today))
}
