package com.stupidtree.hita.desktop.kit

import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 插件网络访问公共辅助：默认禁用自动重定向，防止携带 Cookie/Authorization 跳转到认证页或第三方域。
 */
object PluginHttpSupport {

    const val DEFAULT_MAX_BODY_BYTES = 4 * 1024 * 1024

    sealed class PluginHttpException(
        message: String,
        cause: Throwable? = null,
    ) : RuntimeException(message, cause) {
        class InvalidRequest(message: String) : PluginHttpException(message)
        class RedirectBlocked(
            val statusCode: Int,
            val location: String?,
            message: String,
        ) : PluginHttpException(message)
        class Unauthorized(val statusCode: Int, message: String) : PluginHttpException(message)
        class HttpStatus(val statusCode: Int, message: String) : PluginHttpException(message)
        class ResponseTooLarge(val maxBytes: Int, message: String) : PluginHttpException(message)
        class Network(message: String, cause: Throwable? = null) : PluginHttpException(message, cause)
    }

    data class HttpResult(
        val statusCode: Int,
        val body: String,
        val headers: Map<String, List<String>> = emptyMap(),
    ) {
        val isSuccess: Boolean get() = statusCode in 200..299
        val isRedirect: Boolean get() = statusCode in 300..399

        fun header(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

        fun headers(name: String): List<String> =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()

        val location: String? get() = header("Location")

        fun setCookieHeaders(): List<String> = headers("Set-Cookie")
    }

    /** 构造禁止自动跟随重定向的 `HttpClient`。 */
    fun buildNoRedirectClient(connectTimeout: Duration = Duration.ofSeconds(10)): HttpClient =
        HttpClient.newBuilder()
            .connectTimeout(connectTimeout)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()

    fun encodeForm(fields: Map<String, String>): String =
        fields.entries.joinToString("&") { (k, v) -> "${encodePart(k)}=${encodePart(v)}" }

    fun encodeForm(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("&") { (k, v) -> "${encodePart(k)}=${encodePart(v)}" }

    /**
     * 执行 HTTP 请求并以有界内存读取响应体。
     *
     * 若请求携带 `Cookie` 或 `Authorization` 头但 `client.followRedirects() != Redirect.NEVER`，直接拒绝，
     * 避免自动重定向泄露凭据。
     */
    fun execute(
        client: HttpClient,
        request: HttpRequest,
        maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
        rejectRedirectsWithCredentials: Boolean = true,
    ): HttpResult {
        require(maxBodyBytes > 0) { "maxBodyBytes must be positive" }
        val hasCredentials = request.headers().map().keys.any {
            it.equals("Cookie", ignoreCase = true) || it.equals("Authorization", ignoreCase = true)
        }
        if (hasCredentials && client.followRedirects() != HttpClient.Redirect.NEVER) {
            throw PluginHttpException.InvalidRequest(
                "Refusing to send credentials with an HttpClient that follows redirects automatically",
            )
        }
        val uri = request.uri()
        validateHttpUri(uri)

        val response = try {
            client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw PluginHttpException.Network("HTTP request interrupted for ${uri.host.orEmpty()}", e)
        } catch (e: IOException) {
            throw PluginHttpException.Network(
                "HTTP request failed for ${uri.host.orEmpty()}: ${e.message ?: e.javaClass.simpleName}",
                e,
            )
        }

        val bodyBytes = response.body().use { stream -> readBounded(stream, maxBodyBytes) }
        val bodyText = bodyBytes.toString(StandardCharsets.UTF_8)
        val result = HttpResult(
            statusCode = response.statusCode(),
            body = bodyText,
            headers = response.headers().map(),
        )
        if (rejectRedirectsWithCredentials && hasCredentials && result.isRedirect) {
            throw PluginHttpException.RedirectBlocked(
                statusCode = result.statusCode,
                location = result.location,
                message = "Blocked redirect (${result.statusCode}) on credentialed request to ${uri.host.orEmpty()}",
            )
        }
        return result
    }

    fun requireSuccess(result: HttpResult): HttpResult {
        if (result.statusCode == 401 || result.statusCode == 403) {
            throw PluginHttpException.Unauthorized(
                result.statusCode,
                "HTTP ${result.statusCode} unauthorized",
            )
        }
        if (result.isRedirect) {
            throw PluginHttpException.RedirectBlocked(
                statusCode = result.statusCode,
                location = result.location,
                message = "Unexpected redirect HTTP ${result.statusCode}",
            )
        }
        if (!result.isSuccess) {
            throw PluginHttpException.HttpStatus(
                result.statusCode,
                "HTTP request returned status ${result.statusCode}",
            )
        }
        return result
    }

    private fun validateHttpUri(uri: URI) {
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw PluginHttpException.InvalidRequest("Unsupported URI scheme: ${uri.scheme}")
        }
        if (uri.host.isNullOrBlank()) {
            throw PluginHttpException.InvalidRequest("URI missing host")
        }
        if (uri.rawUserInfo != null) {
            throw PluginHttpException.InvalidRequest("URI must not embed userinfo")
        }
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = stream.read(buffer)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw PluginHttpException.ResponseTooLarge(
                    maxBytes,
                    "Response exceeded limit of $maxBytes bytes",
                )
            }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun encodePart(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}
