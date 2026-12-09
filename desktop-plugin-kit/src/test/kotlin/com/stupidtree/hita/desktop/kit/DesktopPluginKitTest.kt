package com.stupidtree.hita.desktop.kit

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class DesktopPluginKitTest {

    @get:Rule
    val temp = TemporaryFolder()

    data class DemoState(val count: Int = 0, val label: String = "default")

    @Test
    fun atomicJsonFileStoreSavesLoadsUpdatesAndFallsBackOnCorruptJson() {
        val path = temp.root.toPath().resolve("sub/state.json")
        var corruptCount = 0
        val store = AtomicJsonFileStore.create(
            path = path,
            defaultValue = { DemoState() },
            onCorrupt = { corruptCount++ },
        )

        assertEquals(DemoState(), store.load())

        store.save(DemoState(count = 3, label = "ok"))
        assertTrue(Files.isRegularFile(path))
        assertEquals(DemoState(3, "ok"), store.load())

        val updated = store.update { it.copy(count = it.count + 2) }
        assertEquals(DemoState(5, "ok"), updated)
        assertEquals(updated, store.load())

        // 损坏 JSON 应触发回调并安全回退默认值，不抛异常
        Files.writeString(path, "{bad-json")
        assertEquals(DemoState(), store.load())
        assertEquals(1, corruptCount)

        // 空文件也应安全回退默认值
        Files.writeString(path, "   ")
        assertEquals(DemoState(), store.load())
        assertEquals(2, corruptCount)

        assertTrue(store.delete())
        assertFalse(Files.exists(path))
        assertFalse(store.delete())
    }

    @Test
    fun pluginHttpSupportBlocksRedirectsWithCredentialsAndParsesResponses() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ok") { ex ->
            val bytes = """{"ok":true}""".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Set-Cookie", "SESSION=test-new-cookie; Path=/")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/redirect") { ex ->
            ex.responseHeaders.add("Location", "https://ids.hit.edu.cn/authserver/login")
            ex.sendResponseHeaders(302, -1)
            ex.responseBody.close()
        }
        server.createContext("/large") { ex ->
            val bytes = ByteArray(512) { 'A'.code.toByte() }
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val noRedirectClient = PluginHttpSupport.buildNoRedirectClient()

            val okResult = PluginHttpSupport.requireSuccess(
                PluginHttpSupport.execute(
                    noRedirectClient,
                    HttpRequest.newBuilder(URI.create("$base/ok"))
                        .header("Cookie", "SESSION=test-cookie")
                        .GET()
                        .build(),
                ),
            )
            assertTrue(okResult.isSuccess)
            assertEquals("""{"ok":true}""", okResult.body)
            assertEquals(listOf("SESSION=test-new-cookie; Path=/"), okResult.setCookieHeaders())

            assertThrows(PluginHttpSupport.PluginHttpException.RedirectBlocked::class.java) {
                PluginHttpSupport.execute(
                    noRedirectClient,
                    HttpRequest.newBuilder(URI.create("$base/redirect"))
                        .header("Cookie", "SESSION=test-cookie")
                        .GET()
                        .build(),
                )
            }

            // 若客户端配置了自动重定向，携凭据请求必须被拒绝
            val autoRedirectClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .build()
            assertThrows(PluginHttpSupport.PluginHttpException.InvalidRequest::class.java) {
                PluginHttpSupport.execute(
                    autoRedirectClient,
                    HttpRequest.newBuilder(URI.create("$base/ok"))
                        .header("Authorization", "Bearer test-secret")
                        .GET()
                        .build(),
                )
            }

            assertThrows(PluginHttpSupport.PluginHttpException.ResponseTooLarge::class.java) {
                PluginHttpSupport.execute(
                    noRedirectClient,
                    HttpRequest.newBuilder(URI.create("$base/large")).GET().build(),
                    maxBodyBytes = 128,
                )
            }

            assertEquals("a=1+2&b=%E4%B8%AD", PluginHttpSupport.encodeForm(linkedMapOf("a" to "1 2", "b" to "中")))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun jsonCompatHandlesBomNestedTypesAndDefaults() {
        val obj = JsonCompat.parseObject(
            """\uFEFF {"name":"  张三  ","age":"21","score":95,"ts":"1700000000123","active":"1","flag":false,"items":[1,2]}"""
                .replace("\\uFEFF", "\uFEFF"),
        )
        assertNotNull(obj)
        obj!!
        assertEquals("张三", obj.optString("name"))
        assertEquals("张三", obj.optStringFirst("missing", "name"))
        assertNull(obj.optString("missing"))
        assertEquals(21, obj.optInt("age"))
        assertEquals(95, obj.optInt("score"))
        assertEquals(99, obj.optInt("missing", 99))
        assertEquals(1700000000123L, obj.optLong("ts"))
        assertTrue(obj.optBoolean("active"))
        assertFalse(obj.optBoolean("flag"))
        assertEquals(2, obj.optArray("items")?.size())
        assertNull(JsonCompat.parseElement("   "))
        assertNull(JsonCompat.parseObject("{not-json"))
    }

    @Test
    fun safeLogRedactsCookiesTokensAndStudentIds() {
        val mapSummary = SafeLog.redactForLog(mapOf("route" to "secret-r", "JSESSIONID" to "secret-j"))
        assertEquals("count=2, keys=[JSESSIONID,route]", mapSummary)
        assertFalse(mapSummary.contains("secret-r"))
        assertFalse(mapSummary.contains("secret-j"))

        val redacted = SafeLog.redactForLog(
            "Authorization: Bearer test-abcdef123456 JSESSIONID=test-xyz987654 https://jw.hitsz.edu.cn/cb?ticket=ST-secret-999", // pii-ok: synthetic test fixture
        )
        assertFalse(redacted.contains("test-abcdef123456"))
        assertFalse(redacted.contains("test-xyz987654"))
        assertFalse(redacted.contains("ST-secret-999"))
        assertTrue(redacted.contains("<redacted>"))

        assertEquals("20****01", SafeLog.maskStudentId("20990001"))
        assertEquals("***", SafeLog.maskStudentId("1234"))
        assertNull(SafeLog.maskStudentId("   "))
        assertEquals("jw.hitsz.edu.cn", SafeLog.safeHost("https://jw.hitsz.edu.cn/main?ticket=abc"))
    }

    @Test
    fun desktopPluginScopeIsolatesUncaughtFailuresAndCancelsOnClose() = runBlocking {
        val logs = CopyOnWriteArrayList<String>()
        val logger = object : DesktopLogger {
            override fun info(message: String) { logs += "INFO:$message" }
            override fun warn(message: String, error: Throwable?) { logs += "WARN:$message" }
            override fun error(message: String, error: Throwable?) { logs += "ERROR:$message" }
        }
        val uncaught = AtomicReference<Throwable>()
        val uncaughtLatch = CountDownLatch(1)
        val scope = DesktopPluginScope(
            name = "test-scope",
            logger = logger,
            onUncaughtError = {
                uncaught.set(it)
                uncaughtLatch.countDown()
            },
        )

        val cancelledSignal = CompletableDeferred<Boolean>()
        val worker = scope.launch {
            try {
                delay(10_000)
                cancelledSignal.complete(false)
            } catch (_: CancellationException) {
                cancelledSignal.complete(true)
            }
        }
        scope.launch {
            throw IllegalStateException("boom Bearer secret123456")
        }

        assertTrue(uncaughtLatch.await(5, TimeUnit.SECONDS))
        assertTrue(uncaught.get() is IllegalStateException)
        assertTrue(logs.any { it.startsWith("ERROR:") && !it.contains("secret123456") })
        assertTrue(scope.active)

        scope.close()
        assertFalse(scope.active)
        assertTrue(cancelledSignal.await())
        worker.join()
    }
}
