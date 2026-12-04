package com.stupidtree.hita.desktop.ai

import com.stupidtree.hita.desktop.ai.client.AiRequestHandle
import com.stupidtree.hita.desktop.ai.client.OpenAiChatClient
import com.stupidtree.hita.desktop.ai.model.AiClientException
import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import com.stupidtree.hita.desktop.ai.model.AiErrorKind
import com.stupidtree.hita.desktop.ai.model.ChatWireMessage
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class OpenAiChatClientTest {

    @Test
    fun streamsSseChunksAndStopsOnDoneMarker() {
        val capturedAuth = AtomicReference<String?>()
        val capturedBody = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/chat/completions") { ex ->
            capturedAuth.set(ex.requestHeaders.getFirst("Authorization"))
            capturedBody.set(ex.requestBody.readBytes().toString(StandardCharsets.UTF_8))
            ex.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            ex.sendResponseHeaders(200, 0)
            ex.responseBody.use { out ->
                val frames = listOf(
                    ": keep-alive\n\n",
                    "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}\n\n",
                    "data: {\"choices\":[{\"delta\":{\"content\":\"今天下午\"}}]}\n\n",
                    "data:{\"choices\":[{\"delta\":{\"content\":\"14:00 有计算机网络\"}}]}\n\n",
                    "data: {\"choices\":[{\"delta\":{\"content\":\"（T3-201）\"}}]}\n\n",
                    "data: [DONE]\n\n",
                )
                for (frame in frames) {
                    out.write(frame.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                }
            }
        }
        server.start()

        try {
            val testBearer = "demo-auth-" + "4242"
            val client = OpenAiChatClient()
            val deltas = mutableListOf<String>()
            val config = AiEndpointConfig(
                baseUrl = "http://127.0.0.1:${server.address.port}/v1/",
                model = "deepseek-chat",
                credential = testBearer,
            )

            val full = client.chatCompletion(
                config = config,
                messages = listOf(ChatWireMessage("user", "今天下午有什么课？")),
                preferStreaming = true,
                onDelta = { deltas += it },
            )

            assertEquals("Bearer $testBearer", capturedAuth.get())
            assertTrue(capturedBody.get().contains("\"stream\":true"))
            assertTrue(capturedBody.get().contains("\"model\":\"deepseek-chat\""))
            assertEquals(listOf("今天下午", "14:00 有计算机网络", "（T3-201）"), deltas)
            assertEquals("今天下午14:00 有计算机网络（T3-201）", full)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fallsBackToNonStreamingJsonAndSupportsLocalEndpointWithoutCredential() {
        val capturedAuth = AtomicReference<String?>("sentinel")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/chat/completions") { ex ->
            capturedAuth.set(ex.requestHeaders.getFirst("Authorization"))
            val body = """
                {
                  "id": "chatcmpl-local-1",
                  "choices": [
                    {
                      "index": 0,
                      "message": {
                        "role": "assistant",
                        "content": "今晚建议优先完成 OS Lab 3。"
                      }
                    }
                  ]
                }
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            val client = OpenAiChatClient()
            val deltas = mutableListOf<String>()
            val config = AiEndpointConfig(
                baseUrl = "http://127.0.0.1:${server.address.port}/v1/chat/completions",
                model = "qwen2.5:7b",
                credential = "",
            )

            val full = client.chatCompletion(
                config = config,
                messages = listOf(ChatWireMessage("user", "帮我规划今晚复习")),
                preferStreaming = true,
                onDelta = { deltas += it },
            )

            assertNull("Local endpoint with empty credential must omit Authorization header", capturedAuth.get())
            assertEquals(listOf("今晚建议优先完成 OS Lab 3。"), deltas)
            assertEquals("今晚建议优先完成 OS Lab 3。", full)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun maps401And429And500ErrorsAndRedactsCredentialEcho() {
        val credentialField = "demo-cred-" + "echo-99"
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/err401/chat/completions") { ex ->
            // 故意回显凭据，验证客户端绝不将凭据原文透传给调用方或 UI
            val body = """{"error":{"message":"Invalid auth: $credentialField"}}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(401, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/err429/chat/completions") { ex ->
            val body = """{"error":{"message":"Rate limit reached"}}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(429, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/err500/chat/completions") { ex ->
            val body = """{"error":{"message":"Upstream backend failure"}}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(500, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            val client = OpenAiChatClient()
            val port = server.address.port

            val e401 = assertThrowsClientError {
                client.chatCompletion(
                    AiEndpointConfig("http://127.0.0.1:$port/err401", "gpt-4o-mini", credentialField),
                    listOf(ChatWireMessage("user", "hi")),
                )
            }
            assertEquals(AiErrorKind.UNAUTHORIZED, e401.kind)
            assertEquals(401, e401.statusCode)
            assertFalse("Credential must never leak into error message", e401.message.contains(credentialField))
            assertTrue(e401.message.contains("[REDACTED]"))

            val e429 = assertThrowsClientError {
                client.chatCompletion(
                    AiEndpointConfig("http://127.0.0.1:$port/err429", "gpt-4o-mini", credentialField),
                    listOf(ChatWireMessage("user", "hi")),
                )
            }
            assertEquals(AiErrorKind.RATE_LIMITED, e429.kind)
            assertEquals(429, e429.statusCode)

            val e500 = assertThrowsClientError {
                client.chatCompletion(
                    AiEndpointConfig("http://127.0.0.1:$port/err500", "gpt-4o-mini", credentialField),
                    listOf(ChatWireMessage("user", "hi")),
                )
            }
            assertEquals(AiErrorKind.SERVER_ERROR, e500.kind)
            assertEquals(500, e500.statusCode)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cancelsSlowSseStreamCleanlyAndHandlesTimeout() {
        val firstChunkDelivered = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/slow-sse/chat/completions") { ex ->
            ex.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            ex.sendResponseHeaders(200, 0)
            runCatching {
                ex.responseBody.use { out ->
                    out.write("data: {\"choices\":[{\"delta\":{\"content\":\"第一段\"}}]}\n\n".toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    releaseServer.await(5, TimeUnit.SECONDS)
                }
            }
        }
        server.createContext("/hang/chat/completions") { ex ->
            releaseServer.await(5, TimeUnit.SECONDS)
            runCatching {
                ex.sendResponseHeaders(200, 0)
                ex.responseBody.close()
            }
        }
        server.start()

        try {
            val port = server.address.port
            val client = OpenAiChatClient(
                connectTimeout = Duration.ofSeconds(2),
                requestTimeout = Duration.ofMillis(400),
            )

            // 1. 中途取消 SSE 流
            val handle = AiRequestHandle()
            val received = mutableListOf<String>()
            val worker = Executors.newSingleThreadExecutor()
            try {
                val future = worker.submit<AiClientException?> {
                    try {
                        client.chatCompletion(
                            config = AiEndpointConfig("http://127.0.0.1:$port/slow-sse", "gpt-4o-mini"),
                            messages = listOf(ChatWireMessage("user", "test")),
                            cancelHandle = handle,
                            onDelta = { delta ->
                                received += delta
                                firstChunkDelivered.countDown()
                            },
                        )
                        null
                    } catch (e: AiClientException) {
                        e
                    }
                }
                assertTrue(firstChunkDelivered.await(3, TimeUnit.SECONDS))
                handle.cancel()
                val err = future.get(3, TimeUnit.SECONDS)
                assertEquals(AiErrorKind.CANCELLED, err?.kind)
                assertEquals(listOf("第一段"), received)
            } finally {
                worker.shutdownNow()
            }

            // 2. 响应头超时映射为 TIMEOUT
            val timeoutErr = assertThrowsClientError {
                client.chatCompletion(
                    config = AiEndpointConfig("http://127.0.0.1:$port/hang", "gpt-4o-mini"),
                    messages = listOf(ChatWireMessage("user", "timeout test")),
                )
            }
            assertEquals(AiErrorKind.TIMEOUT, timeoutErr.kind)
        } finally {
            releaseServer.countDown()
            server.stop(0)
        }
    }

    @Test
    fun rejectsInvalidEndpointUrls() {
        val err = assertThrowsClientError {
            OpenAiChatClient.resolveCompletionsUri("ftp://invalid.example.com/v1")
        }
        assertEquals(AiErrorKind.CONFIG_INVALID, err.kind)
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiChatClient.resolveCompletionsUri("https://api.deepseek.com/v1/").toString(),
        )
    }

    private fun assertThrowsClientError(block: () -> Unit): AiClientException {
        try {
            block()
        } catch (e: AiClientException) {
            return e
        }
        fail("Expected AiClientException")
        throw AssertionError("unreachable")
    }
}
