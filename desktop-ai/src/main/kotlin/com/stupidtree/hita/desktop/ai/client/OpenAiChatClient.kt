package com.stupidtree.hita.desktop.ai.client

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.stupidtree.hita.desktop.ai.model.AiClientException
import com.stupidtree.hita.desktop.ai.model.AiEndpointConfig
import com.stupidtree.hita.desktop.ai.model.AiErrorKind
import com.stupidtree.hita.desktop.ai.model.ChatWireMessage
import com.stupidtree.hita.desktop.ai.security.AiSecretRedactor
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.optArray
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optString
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 可由 UI 线程随时调用的请求取消句柄。
 *
 * 同时取消尚未返回响应头的异步 HTTP Future，并主动关闭正在读取的 SSE [InputStream]，
 * 确保取消操作立即生效且无残留阻塞线程。
 */
class AiRequestHandle {
    private val cancelled = AtomicBoolean(false)
    private val activeFuture = AtomicReference<CompletableFuture<*>?>(null)
    private val activeStream = AtomicReference<InputStream?>(null)

    val isCancelled: Boolean
        get() = cancelled.get()

    internal fun attachFuture(future: CompletableFuture<*>) {
        activeFuture.set(future)
        if (cancelled.get()) {
            future.cancel(true)
        }
    }

    internal fun attachStream(stream: InputStream) {
        activeStream.set(stream)
        if (cancelled.get()) {
            runCatching { stream.close() }
        }
    }

    fun cancel() {
        if (cancelled.compareAndSet(false, true)) {
            activeFuture.getAndSet(null)?.cancel(true)
            activeStream.getAndSet(null)?.let { runCatching { it.close() } }
        }
    }

    internal fun clear() {
        activeFuture.set(null)
        activeStream.set(null)
    }
}

/**
 * 纯 JVM OpenAI 兼容 `/chat/completions` 客户端（基于 JDK 17 `java.net.http.HttpClient`）。
 *
 * 特性：
 * - 支持 OpenAI、DeepSeek、Moonshot、Ollama 本地及任意 OpenAI 兼容网关；
 * - 默认开启 SSE (`text/event-stream`) 逐行增量流式解析，服务端返回 `application/json` 时自动无缝降级为非流式解析；
 * - 严格脱敏所有错误消息，绝不将 API 凭据或 `Authorization` 头拼入异常或日志。
 */
class OpenAiChatClient(
    private val connectTimeout: Duration = Duration.ofSeconds(15),
    private val requestTimeout: Duration = Duration.ofSeconds(90),
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(connectTimeout)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build(),
) {
    private val gson = Gson()

    /**
     * 发起一次 OpenAI 兼容对话补全请求。
     *
     * @param preferStreaming 为 true 时发送 `stream: true` 并按 SSE 增量回调 [onDelta]；
     *                        若服务端直接返回非流式 JSON，自动解析完整回复并回调 [onDelta]。
     * @return 本轮累计生成的完整回复文本。
     */
    fun chatCompletion(
        config: AiEndpointConfig,
        messages: List<ChatWireMessage>,
        preferStreaming: Boolean = true,
        cancelHandle: AiRequestHandle = AiRequestHandle(),
        onDelta: (String) -> Unit = {},
    ): String {
        val normalized = config.normalized()
        val endpointUri = resolveCompletionsUri(normalized.baseUrl)
        if (normalized.model.isBlank()) {
            throw AiClientException(AiErrorKind.CONFIG_INVALID, message = "请先填写模型名称（例如 gpt-4o-mini / deepseek-chat）")
        }
        if (messages.isEmpty()) {
            throw AiClientException(AiErrorKind.CONFIG_INVALID, message = "消息内容不能为空")
        }
        if (cancelHandle.isCancelled) {
            throw AiClientException(AiErrorKind.CANCELLED, message = "已取消本次生成")
        }

        val payloadJson = buildRequestPayload(
            model = normalized.model,
            messages = messages,
            stream = preferStreaming,
        )

        val requestBuilder = HttpRequest.newBuilder(endpointUri)
            .timeout(requestTimeout)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", if (preferStreaming) "text/event-stream, application/json" else "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payloadJson, StandardCharsets.UTF_8))

        if (normalized.credential.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${normalized.credential}")
        }

        val future = httpClient.sendAsync(requestBuilder.build(), HttpResponse.BodyHandlers.ofInputStream())
        cancelHandle.attachFuture(future)

        val response = try {
            future.get(requestTimeout.toMillis() + 5_000L, TimeUnit.MILLISECONDS)
        } catch (e: CancellationException) {
            throw AiClientException(AiErrorKind.CANCELLED, message = "已取消本次生成", cause = e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AiClientException(AiErrorKind.CANCELLED, message = "已取消本次生成", cause = e)
        } catch (e: TimeoutException) {
            future.cancel(true)
            throw AiClientException(AiErrorKind.TIMEOUT, message = "请求超时：服务端长时间未响应，请检查网络或稍后重试", cause = e)
        } catch (e: ExecutionException) {
            val root = e.cause ?: e
            throw mapTransportException(root, normalized.credential, cancelHandle)
        }

        val status = response.statusCode()
        val contentType = response.headers().firstValue("content-type").orElse("")
        val bodyStream = response.body()
        cancelHandle.attachStream(bodyStream)

        try {
            if (status !in 200..299) {
                val rawErr = readBoundedText(bodyStream, MAX_ERROR_BODY_BYTES)
                throw mapHttpStatusError(status, rawErr, normalized.credential)
            }

            return if (preferStreaming && isEventStreamContentType(contentType)) {
                readSseStream(bodyStream, cancelHandle, onDelta)
            } else {
                // 兼容某些网关不带标准 Content-Type 或在 stream=true 时仍返回 JSON/SSE 的情况
                readAdaptiveStream(bodyStream, cancelHandle, onDelta)
            }
        } catch (e: AiClientException) {
            throw e
        } catch (e: IOException) {
            if (cancelHandle.isCancelled) {
                throw AiClientException(AiErrorKind.CANCELLED, message = "已取消本次生成", cause = e)
            }
            throw mapTransportException(e, normalized.credential, cancelHandle)
        } finally {
            runCatching { bodyStream.close() }
            cancelHandle.clear()
        }
    }

    private fun readSseStream(
        stream: InputStream,
        cancelHandle: AiRequestHandle,
        onDelta: (String) -> Unit,
    ): String {
        val acc = StringBuilder()
        BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
            while (true) {
                if (cancelHandle.isCancelled) {
                    throw AiClientException(AiErrorKind.CANCELLED, message = "已取消本次生成")
                }
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
                if (!trimmed.startsWith("data:")) continue

                val dataPayload = trimmed.removePrefix("data:").trim()
                if (dataPayload.isEmpty()) continue
                if (dataPayload == "[DONE]") break

                val chunk = extractDeltaContent(dataPayload)
                if (!chunk.isNullOrEmpty()) {
                    acc.append(chunk)
                    onDelta(chunk)
                }
            }
        }
        return acc.toString()
    }

    /**
     * 当响应未明确声明 `text/event-stream` 时，根据首条非空行自动识别是 SSE 流还是完整 JSON。
     */
    private fun readAdaptiveStream(
        stream: InputStream,
        cancelHandle: AiRequestHandle,
        onDelta: (String) -> Unit,
    ): String {
        val acc = StringBuilder()
        val jsonBuffer = StringBuilder()
        var detectedSse = false

        BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
            while (true) {
                if (cancelHandle.isCancelled) {
                    throw AiClientException(AiErrorKind.CANCELLED, message = "已取消本次生成")
                }
                val line = reader.readLine() ?: break
                val trimmed = line.trim()

                if (!detectedSse && jsonBuffer.isEmpty()) {
                    if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
                    if (trimmed.startsWith("data:") || trimmed.startsWith("event:")) {
                        detectedSse = true
                    }
                }

                if (detectedSse) {
                    if (trimmed.isEmpty() || trimmed.startsWith(":") || !trimmed.startsWith("data:")) continue
                    val dataPayload = trimmed.removePrefix("data:").trim()
                    if (dataPayload.isEmpty()) continue
                    if (dataPayload == "[DONE]") break
                    val chunk = extractDeltaContent(dataPayload)
                    if (!chunk.isNullOrEmpty()) {
                        acc.append(chunk)
                        onDelta(chunk)
                    }
                } else {
                    jsonBuffer.append(line).append('\n')
                }
            }
        }

        if (detectedSse) {
            return acc.toString()
        }

        val fullJson = jsonBuffer.toString().trim()
        if (fullJson.isEmpty()) {
            throw AiClientException(AiErrorKind.PARSE_ERROR, message = "服务端返回空响应，请检查模型与接口地址")
        }
        val content = extractNonStreamingContent(fullJson)
            ?: throw AiClientException(AiErrorKind.PARSE_ERROR, message = "无法解析服务端返回的 JSON 响应结构")
        if (content.isNotEmpty()) {
            onDelta(content)
        }
        return content
    }

    private fun buildRequestPayload(
        model: String,
        messages: List<ChatWireMessage>,
        stream: Boolean,
    ): String {
        val msgArray = JsonArray()
        for (msg in messages) {
            msgArray.add(
                JsonObject().apply {
                    addProperty("role", msg.role)
                    addProperty("content", msg.content)
                },
            )
        }
        val root = JsonObject().apply {
            addProperty("model", model)
            add("messages", msgArray)
            addProperty("stream", stream)
        }
        return gson.toJson(root)
    }

    private fun mapHttpStatusError(status: Int, rawBody: String, credential: String): AiClientException {
        val remoteMessage = extractErrorMessage(rawBody)
            ?.let { AiSecretRedactor.redact(it, credential) }
            ?.take(220)
        val suffix = remoteMessage?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()

        return when (status) {
            401, 403 -> AiClientException(
                kind = AiErrorKind.UNAUTHORIZED,
                statusCode = status,
                message = "认证失败（HTTP $status）：请检查 API 凭据是否有效或具有该模型权限$suffix",
            )
            429 -> AiClientException(
                kind = AiErrorKind.RATE_LIMITED,
                statusCode = status,
                message = "请求频率受限或额度不足（HTTP 429）：请稍后重试$suffix",
            )
            in 500..599 -> AiClientException(
                kind = AiErrorKind.SERVER_ERROR,
                statusCode = status,
                message = "模型服务端异常（HTTP $status）：请稍后重试或切换模型$suffix",
            )
            else -> AiClientException(
                kind = AiErrorKind.HTTP_ERROR,
                statusCode = status,
                message = "接口请求失败（HTTP $status）$suffix",
            )
        }
    }

    private fun mapTransportException(
        error: Throwable,
        credential: String,
        cancelHandle: AiRequestHandle,
    ): AiClientException {
        if (cancelHandle.isCancelled) {
            return AiClientException(AiErrorKind.CANCELLED, message = "已取消本次生成", cause = error)
        }
        if (error is HttpTimeoutException || error is TimeoutException) {
            return AiClientException(
                kind = AiErrorKind.TIMEOUT,
                message = "请求超时：请检查网络连接、代理设置或服务端响应速度",
                cause = error,
            )
        }
        val detail = AiSecretRedactor.redact(error.message ?: error.javaClass.simpleName, credential)
        return AiClientException(
            kind = AiErrorKind.NETWORK_ERROR,
            message = "网络连接失败：$detail",
            cause = error,
        )
    }

    private fun readBoundedText(stream: InputStream, maxBytes: Int): String {
        val buffer = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buffer, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return String(buffer, 0, total, StandardCharsets.UTF_8)
    }

    companion object {
        private const val MAX_ERROR_BODY_BYTES = 8 * 1024

        /**
         * 校验并归一化 OpenAI 兼容端点地址，自动补齐 `/chat/completions`。
         */
        fun resolveCompletionsUri(rawBaseUrl: String): URI {
            val trimmed = rawBaseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) {
                throw AiClientException(AiErrorKind.CONFIG_INVALID, message = "Base URL 不能为空")
            }
            val candidate = if (trimmed.endsWith("/chat/completions")) {
                trimmed
            } else {
                "$trimmed/chat/completions"
            }
            val uri = runCatching { URI.create(candidate) }.getOrElse {
                throw AiClientException(AiErrorKind.CONFIG_INVALID, message = "Base URL 格式无效，请填写合法的 http/https 地址")
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https" || uri.host.isNullOrBlank()) {
                throw AiClientException(AiErrorKind.CONFIG_INVALID, message = "Base URL 必须以 http:// 或 https:// 开头并包含有效主机名")
            }
            return uri
        }

        internal fun isEventStreamContentType(contentType: String): Boolean =
            contentType.lowercase().contains("text/event-stream")

        /**
         * 解析单条 SSE `data: {...}` JSON 片段中的增量文本。
         */
        fun extractDeltaContent(jsonPayload: String): String? {
            val root = JsonCompat.parseObject(jsonPayload) ?: return null
            val choices = root.optArray("choices") ?: return null
            if (choices.size() == 0) return null
            val first = choices.get(0)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val delta = first.optObject("delta")
            if (delta != null) {
                val contentEl = delta.get("content")
                if (contentEl != null && !contentEl.isJsonNull && contentEl.isJsonPrimitive) {
                    return runCatching { contentEl.asString }.getOrNull()
                }
            }
            val message = first.optObject("message")
            if (message != null) {
                val contentEl = message.get("content")
                if (contentEl != null && !contentEl.isJsonNull && contentEl.isJsonPrimitive) {
                    return runCatching { contentEl.asString }.getOrNull()
                }
            }
            return null
        }

        /**
         * 解析非流式 `/chat/completions` JSON 响应文本。
         */
        fun extractNonStreamingContent(jsonPayload: String): String? {
            val root = JsonCompat.parseObject(jsonPayload) ?: return null
            val choices = root.optArray("choices") ?: return null
            if (choices.size() == 0) return null
            val first = choices.get(0)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val message = first.optObject("message") ?: return null
            val contentEl = message.get("content") ?: return null
            if (contentEl.isJsonNull) return ""
            return if (contentEl.isJsonPrimitive) runCatching { contentEl.asString }.getOrNull() else null
        }

        internal fun extractErrorMessage(rawBody: String): String? {
            val root = JsonCompat.parseObject(rawBody) ?: return null
            val errObj = root.optObject("error")
            return when {
                errObj != null -> errObj.optString("message")
                else -> root.optString("error") ?: root.optString("message")
            }
        }
    }
}
