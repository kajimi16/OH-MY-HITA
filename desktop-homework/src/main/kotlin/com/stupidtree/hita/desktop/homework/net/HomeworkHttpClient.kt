package com.stupidtree.hita.desktop.homework.net

import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.UUID

/** 文本/JSON HTTP 响应结果。 */
data class HttpTextResult(
    val statusCode: Int,
    val headers: HttpHeaders,
    val body: String,
)

/** multipart/form-data 请求体构建结果。 */
data class MultipartPayload(
    val contentType: String,
    val bytes: ByteArray,
)

/**
 * 基于 JDK 17 标准库 `java.net.http.HttpClient` 的隔离 HTTP 传输层。
 *
 * 安全契约：
 * - 不配置任何共享 CookieHandler（零共享 CookieJar）；
 * - 强制 `Redirect.NEVER`，防止跨源重定向泄露 Cookie 或绕过同源校验；
 * - 强制所有请求与附件下载均落在配置的同源 `baseOrigin`（scheme + host + port 一致）；
 * - 对 JSON 响应体和附件下载流实施硬字节上限与临时文件原子落盘。
 */
class HomeworkHttpClient(
    connectTimeout: Duration = Duration.ofSeconds(15),
    private val requestTimeout: Duration = Duration.ofSeconds(30),
    private val uploadTimeout: Duration = Duration.ofSeconds(120),
    private val maxJsonBytes: Long = DEFAULT_MAX_JSON_BYTES,
) {
    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(connectTimeout)
        .build()

    fun getText(
        baseOrigin: URI,
        pathOrUrl: String,
        headers: Map<String, String> = emptyMap(),
    ): HttpTextResult {
        val uri = resolveSameOriginUri(baseOrigin, pathOrUrl)
        val builder = HttpRequest.newBuilder(uri)
            .timeout(requestTimeout)
            .GET()
        headers.forEach { (k, v) -> builder.header(k, v) }
        return sendTextRequest(builder.build())
    }

    fun postJson(
        baseOrigin: URI,
        pathOrUrl: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
    ): HttpTextResult {
        val uri = resolveSameOriginUri(baseOrigin, pathOrUrl)
        val builder = HttpRequest.newBuilder(uri)
            .timeout(requestTimeout)
            .header("Content-Type", "application/json; charset=utf-8")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return sendTextRequest(builder.build())
    }

    fun postMultipart(
        baseOrigin: URI,
        pathOrUrl: String,
        payload: MultipartPayload,
        headers: Map<String, String> = emptyMap(),
    ): HttpTextResult {
        val uri = resolveSameOriginUri(baseOrigin, pathOrUrl)
        val builder = HttpRequest.newBuilder(uri)
            .timeout(uploadTimeout)
            .header("Content-Type", payload.contentType)
            .POST(HttpRequest.BodyPublishers.ofByteArray(payload.bytes))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return sendTextRequest(builder.build())
    }

    /**
     * 流式安全下载附件至已通过路径穿越校验的 [targetFile]。
     *
     * 先写入同目录 `.part` 临时文件，达到 [maxBytes] 时立即中止并删除临时文件，
     * 完整落盘后原子替换至目标文件。
     */
    fun downloadToFile(
        baseOrigin: URI,
        urlOrPath: String,
        targetFile: File,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = SafeFileSupport.MAX_DOWNLOAD_BYTES,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): File {
        val uri = resolveSameOriginUri(baseOrigin, urlOrPath)
        val builder = HttpRequest.newBuilder(uri)
            .timeout(uploadTimeout)
            .GET()
        headers.forEach { (k, v) -> builder.header(k, v) }

        val response = try {
            client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: IOException) {
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "附件下载网络异常，请检查网络后重试", cause = e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "附件下载已中断", cause = e)
        }

        val status = response.statusCode()
        response.body().use { input ->
            when {
                status == 401 -> throw HomeworkException(
                    HomeworkErrorCode.AUTH_EXPIRED,
                    "会话已过期，请重新登录后再下载附件",
                    httpStatus = status,
                )
                status == 403 -> throw HomeworkException(
                    HomeworkErrorCode.PERMISSION_DENIED,
                    "无权下载该附件（HTTP 403）",
                    httpStatus = status,
                )
                status in 300..399 -> throw HomeworkException(
                    HomeworkErrorCode.AUTH_EXPIRED,
                    "下载触发重定向（HTTP $status），可能因会话失效，已拒绝跟随重定向",
                    httpStatus = status,
                )
                status == 429 -> throw HomeworkException(
                    HomeworkErrorCode.RATE_LIMITED,
                    "请求过于频繁（HTTP 429），请稍后重试",
                    httpStatus = status,
                )
                status !in 200..299 -> throw HomeworkException(
                    HomeworkErrorCode.NETWORK_ERROR,
                    "附件下载失败（HTTP $status）",
                    httpStatus = status,
                )
            }

            val contentLength = response.headers().firstValueAsLong("Content-Length").let {
                if (it.isPresent && it.asLong >= 0L) it.asLong else null
            }
            if (contentLength != null && contentLength > maxBytes) {
                throw HomeworkException(
                    HomeworkErrorCode.FILE_TOO_LARGE,
                    "附件体积（${SafeFileSupport.formatByteSize(contentLength)}）超出安全下载上限（${SafeFileSupport.formatByteSize(maxBytes)}）",
                )
            }

            val parentDir = targetFile.parentFile
                ?: throw HomeworkException(HomeworkErrorCode.PATH_SECURITY_ERROR, "目标文件路径无效")
            val partFile = File(parentDir, ".${targetFile.name}.${UUID.randomUUID()}.part")
            var success = false
            try {
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var totalRead = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalRead += read
                        if (totalRead > maxBytes) {
                            throw HomeworkException(
                                HomeworkErrorCode.FILE_TOO_LARGE,
                                "附件实际大小超出安全下载上限（${SafeFileSupport.formatByteSize(maxBytes)}），已中止下载",
                            )
                        }
                        output.write(buffer, 0, read)
                        onProgress(totalRead, contentLength)
                    }
                }
                Files.move(
                    partFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                success = true
                return targetFile
            } catch (e: HomeworkException) {
                throw e
            } catch (e: IOException) {
                throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "保存附件失败：${e.message ?: "I/O 错误"}", cause = e)
            } finally {
                if (!success) {
                    runCatching { partFile.delete() }
                }
            }
        }
    }

    private fun sendTextRequest(request: HttpRequest): HttpTextResult {
        val response = try {
            client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: IOException) {
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "网络请求失败，请检查网络连接后重试", cause = e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "请求已中断", cause = e)
        }

        val contentLength = response.headers().firstValueAsLong("Content-Length")
        if (contentLength.isPresent && contentLength.asLong > maxJsonBytes) {
            runCatching { response.body().close() }
            throw HomeworkException(
                HomeworkErrorCode.INVALID_RESPONSE,
                "服务端响应体积超出安全上限（${SafeFileSupport.formatByteSize(maxJsonBytes)}）",
                httpStatus = response.statusCode(),
            )
        }

        val text = response.body().use { input -> readBoundedUtf8(input, maxJsonBytes) }
        return HttpTextResult(
            statusCode = response.statusCode(),
            headers = response.headers(),
            body = text,
        )
    }

    private fun readBoundedUtf8(input: InputStream, limit: Long): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = try {
                input.read(buffer)
            } catch (e: IOException) {
                throw HomeworkException(HomeworkErrorCode.NETWORK_ERROR, "读取服务端响应失败", cause = e)
            }
            if (read <= 0) break
            total += read
            if (total > limit) {
                throw HomeworkException(
                    HomeworkErrorCode.INVALID_RESPONSE,
                    "服务端响应体积超出安全上限（${SafeFileSupport.formatByteSize(limit)}）",
                )
            }
            out.write(buffer, 0, read)
        }
        return out.toString(StandardCharsets.UTF_8)
    }

    companion object {
        const val DEFAULT_MAX_JSON_BYTES: Long = 4L * 1024 * 1024

        /**
         * 将相对路径或完整 URL 解析为 URI，并强制校验与 [baseOrigin] 完全同源。
         */
        fun resolveSameOriginUri(baseOrigin: URI, pathOrUrl: String): URI {
            val trimmed = pathOrUrl.trim()
            if (trimmed.isEmpty()) {
                throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "请求路径为空")
            }
            val parsed = try {
                if (trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
                ) {
                    URI(trimmed)
                } else {
                    val normalizedPath = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
                    baseOrigin.resolve(normalizedPath)
                }
            } catch (e: IllegalArgumentException) {
                throw HomeworkException(HomeworkErrorCode.INVALID_RESPONSE, "非法请求 URL", cause = e)
            }

            val schemeMatches = parsed.scheme.equals(baseOrigin.scheme, ignoreCase = true)
            val hostMatches = parsed.host != null &&
                baseOrigin.host != null &&
                parsed.host.equals(baseOrigin.host, ignoreCase = true)
            val portMatches = effectivePort(parsed) == effectivePort(baseOrigin)
            if (!schemeMatches || !hostMatches || !portMatches) {
                throw HomeworkException(
                    HomeworkErrorCode.PATH_SECURITY_ERROR,
                    "已拦截跨源请求：目标地址与平台源站不一致",
                )
            }
            return parsed
        }

        fun effectivePort(uri: URI): Int {
            if (uri.port > 0) return uri.port
            return when (uri.scheme?.lowercase()) {
                "https" -> 443
                "http" -> 80
                else -> -1
            }
        }

        /**
         * 构造标准的 `multipart/form-data` 请求体（用于 Grader 与 GeniusTA 实验报告上传）。
         */
        fun buildMultipartPayload(
            fileFieldName: String,
            file: File,
            formFields: Map<String, String> = emptyMap(),
        ): MultipartPayload {
            val boundary = "----OHMyHitaHomework" + UUID.randomUUID().toString().replace("-", "")
            val crlf = "\r\n"
            val safeFileName = SafeFileSupport.sanitizeMultipartFileName(file.name)
            val contentType = SafeFileSupport.guessContentType(safeFileName)
            val out = ByteArrayOutputStream()

            fun writeAscii(text: String) {
                out.write(text.toByteArray(StandardCharsets.UTF_8))
            }

            formFields.forEach { (name, value) ->
                val safeField = name.replace(Regex("[\r\n\"\\\\]"), "_")
                writeAscii("--$boundary$crlf")
                writeAscii("Content-Disposition: form-data; name=\"$safeField\"$crlf$crlf")
                writeAscii(value)
                writeAscii(crlf)
            }

            writeAscii("--$boundary$crlf")
            writeAscii(
                "Content-Disposition: form-data; name=\"$fileFieldName\"; filename=\"$safeFileName\"$crlf",
            )
            writeAscii("Content-Type: $contentType$crlf$crlf")
            file.inputStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                }
            }
            writeAscii(crlf)
            writeAscii("--$boundary--$crlf")

            return MultipartPayload(
                contentType = "multipart/form-data; boundary=$boundary",
                bytes = out.toByteArray(),
            )
        }
    }
}
