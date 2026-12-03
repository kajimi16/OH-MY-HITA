package com.stupidtree.hitax.agent.tools

import com.stupidtree.hitax.agent.model.AgentResourceCard
import com.stupidtree.hitax.data.model.resource.CourseResourceItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

class SearchExternalResourceToolTest {
    private val requestCount = AtomicInteger()
    private val mockIndex = """
        {"truncated":false,"tree":[
          {"path":"公共课程/高级数据结构","type":"tree"},
          {"path":"公共课程/数据结构","type":"tree"},
          {"path":"公共课程/数据结构","type":"tree"},
          {"path":"公共课程/数据结构/历年试卷","type":"tree"},
          {"path":"公共课程/数据结构笔记.pdf","type":"blob"},
          {"path":"保研/数据结构","type":"tree"},
          {"path":"公共课程/离散数学","type":"tree"},
          {"path":"公共课程/CＳ１０１","type":"tree"},
          {"path":"公共课程/..","type":"tree"}
        ]}
    """.trimIndent()

    private fun tool(body: String = mockIndex, code: Int = 200, timeout: Boolean = false): SearchExternalResourceTool {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requestCount.incrementAndGet()
            val request = chain.request()
            assertEquals("GET", request.method)
            assertEquals("api.github.com", request.url.host)
            assertEquals("/repos/radiant-abyss/HITCS/git/trees/main", request.url.encodedPath)
            assertEquals("recursive=1", request.url.query)
            assertNull(request.header("Authorization"))
            if (timeout) throw SocketTimeoutException("synthetic transport error")
            Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(code).message("Mock HTTP").body(body.toResponseBody()).build()
        }.build()
        return SearchExternalResourceTool(HitcsCourseIndex(client))
    }

    @Test
    fun aggregatesHoaAndHitcsWithClickableTrustedPathsAndStoresIndexInMemory() = runBlocking {
        val tool = tool()
        val cards = mutableListOf<AgentResourceCard>()
        val result = tool.search("数据结构", cards::addAll) { query ->
            assertEquals("数据结构", query)
            listOf(CourseResourceItem(repoName = "course-demo", courseCode = "CS-DEMO", courseName = "数据结构"))
        }
        assertEquals(listOf("HOA", "HITCS", "HITCS"), cards.map { it.sourceTag })
        assertEquals("course-demo", cards[0].repoName)
        assertEquals(listOf("数据结构", "高级数据结构"), cards.drop(1).map { it.title })
        assertTrue(result.contains("[HITCS] 数据结构"))
        assertEquals(
            "https://github.com/radiant-abyss/HITCS/tree/main/%E5%85%AC%E5%85%B1%E8%AF%BE%E7%A8%8B/%E6%95%B0%E6%8D%AE%E7%BB%93%E6%9E%84",
            HitcsCourseIndex.courseUrl(cards[1].path).toString(),
        )
        cards.clear()
        tool.search("cs101", cards::addAll) { emptyList() }
        assertEquals(listOf("CＳ１０１"), cards.map { it.title })
        assertEquals(1, requestCount.get())
    }

    @Test
    fun hoaStillReturnsCardsWhenHitcsTimesOutIsRateLimitedOrHasAnInvalidIndex() = runBlocking {
        for (tool in listOf(
            tool(timeout = true), tool(code = 403), tool(body = "<bad>"),
            tool(body = """{"truncated":true,"tree":[]}"""),
            tool(body = "x".repeat(4 * 1024 * 1024 + 1)),
        )) {
            val cards = mutableListOf<AgentResourceCard>()
            val result = tool.search("数据结构", cards::addAll) {
                listOf(CourseResourceItem(repoName = "demo", courseName = "示例课程"))
            }
            assertEquals(listOf("HOA"), cards.map { it.source })
            assertTrue(result.contains("HITCS 暂不可用"))
            assertFalse(result.contains("synthetic transport error"))
        }
    }

    @Test
    fun hitcsWorksWithoutHoaAndNoMatchIsNotAnError() = runBlocking {
        val tool = tool()
        val cards = mutableListOf<AgentResourceCard>()
        assertTrue(tool.search("离散数学", cards::addAll) { null }.contains("HOA 暂不可用"))
        assertEquals("HITCS", cards.single().source)
        val empty = tool.search("没有这门课", { error("Unexpected cards") }) { emptyList() }
        assertTrue(empty.contains("HITCS 未找到匹配资料"))
    }

    @Test
    fun malformedArgumentsDoNotCallTheSourcesAndUnsafeLinksAreRejected() = runBlocking {
        val tool = tool()
        for (query in listOf(" ", "课程\u0000", "a".repeat(121))) {
            assertTrue(tool.search(query, { error("Unexpected cards") }) { error("Unexpected HOA call") }
                .contains("资料搜索失败"))
        }
        assertEquals(0, requestCount.get())
        assertNull(HitcsCourseIndex.courseUrl("https://invalid.example/course"))
        assertNull(HitcsCourseIndex.courseUrl("公共课程/.."))
        assertNull(HitcsCourseIndex.courseUrl("公共课程/课程/深层文件"))
        assertNull(HitcsCourseIndex.courseUrl("公共课程/课\u202e程"))
    }

    @Test
    fun cancellationIsNotMisreportedAsAnUnavailableSource() = runBlocking {
        val tool = tool()
        val result = runCatching {
            tool.search("离散数学", { error("Unexpected cards") }) {
                throw CancellationException("stopped")
            }
        }
        // A source-level exception must never be sent to the language model.
        assertTrue(result.exceptionOrNull() is CancellationException)
    }
}
