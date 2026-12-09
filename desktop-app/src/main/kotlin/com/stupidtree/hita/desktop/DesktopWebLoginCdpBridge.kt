package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.SafeLog
import com.stupidtree.hita.desktop.kit.optBoolean
import com.stupidtree.hita.desktop.kit.optIntOrNull
import com.stupidtree.hita.desktop.kit.optObject
import com.stupidtree.hita.desktop.kit.optString
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit

internal data class CdpPageTarget(
    val id: String,
    val type: String,
    val url: String,
    val webSocketDebuggerUrl: String?,
)

/**
 * 本地环回 DevTools (CDP) IPC 通信桥接：端口发现、页面轮询、Cookie/localStorage 抓取与优雅关闭。
 */
internal class DesktopWebLoginCdpBridge(
    private val logger: DesktopLogger,
) {
    private val loopbackHttpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .proxy(NO_PROXY_SELECTOR)
        .build()

    fun waitForDevToolsActivePort(
        profileDir: Path,
        process: Process,
        shouldAbort: () -> Boolean,
        timeoutMillis: Long,
    ): Pair<Int, String>? {
        val portFile = profileDir.resolve("DevToolsActivePort")
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        while (System.nanoTime() < deadlineNanos) {
            if (shouldAbort()) return null
            if (Files.isRegularFile(portFile)) {
                val lines = try {
                    Files.readAllLines(portFile, Charsets.UTF_8)
                } catch (_: Exception) {
                    emptyList()
                }
                if (lines.size >= 2) {
                    val port = lines[0].trim().toIntOrNull()
                    val wsPath = lines[1].trim()
                    if (port != null && port in 1..65535 && wsPath.startsWith("/")) {
                        return port to wsPath
                    }
                }
            }
            if (!process.isAlive) {
                // 等待短暂落盘后退出
                Thread.sleep(150)
                if (!Files.isRegularFile(portFile)) return null
            }
            Thread.sleep(100)
        }
        return null
    }

    fun queryPageTargets(port: Int): List<CdpPageTarget>? {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/json/list"))
            .timeout(Duration.ofSeconds(2))
            .GET()
            .build()
        val response = try {
            loopbackHttpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        if (response.statusCode() != 200) return null
        val array = JsonCompat.parseArray(response.body()) ?: return null
        return array.mapNotNull { elem ->
            if (!elem.isJsonObject) return@mapNotNull null
            val obj = elem.asJsonObject
            val id = obj.optString("id") ?: return@mapNotNull null
            val type = obj.optString("type") ?: return@mapNotNull null
            val url = obj.optString("url") ?: return@mapNotNull null
            val ws = obj.optString("webSocketDebuggerUrl")
            CdpPageTarget(id = id, type = type, url = url, webSocketDebuggerUrl = ws)
        }
    }

    fun isInteractiveCasLoginRendered(target: CdpPageTarget): Boolean {
        if (!DesktopWebLoginPolicy.isCasLoginUrl(target.url)) return false
        val wsUrl = target.webSocketDebuggerUrl?.takeIf { it.isNotBlank() } ?: return false
        val script = """
            (() => {
              try {
                if (document.readyState !== 'complete') return false;
                return document.querySelector('#casLoginForm, #pwdLoginDiv, #username, input[type="password"], .auth_login_content') !== null;
              } catch (e) {
                return false;
              }
            })()
        """.trimIndent()
        val reply = trySendCdpCommand(
            wsUrl = wsUrl,
            method = "Runtime.evaluate",
            paramsJson = """{"expression":${jsonString(script)},"returnByValue":true}""",
            timeoutMillis = 1_500L,
        ) ?: return false
        val root = JsonCompat.parseObject(reply) ?: return false
        return root.optObject("result")
            ?.optObject("result")
            ?.optBoolean("value", default = false) ?: false
    }

    fun fetchCookiesForTarget(
        port: Int,
        target: CdpPageTarget,
        browserWsPath: String,
    ): List<CdpCookie>? {
        if (!target.webSocketDebuggerUrl.isNullOrBlank()) {
            val pageCookies = trySendCdpCommand(
                wsUrl = target.webSocketDebuggerUrl,
                method = "Network.getCookies",
                paramsJson = """{"urls":[${jsonString(target.url)}]}""",
            )?.let(DesktopWebLoginPolicy::parseCdpCookies)
            if (pageCookies != null) return pageCookies
        }
        val browserWsUrl = "ws://127.0.0.1:$port$browserWsPath"
        return trySendCdpCommand(
            wsUrl = browserWsUrl,
            method = "Storage.getCookies",
            paramsJson = "{}",
        )?.let(DesktopWebLoginPolicy::parseCdpCookies)
    }

    fun fetchLocalStorageForTarget(
        target: CdpPageTarget,
        request: DesktopWebLoginRequest,
    ): Map<String, String>? {
        val cleanKeys = request.captureLocalStorageKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanKeys.isEmpty()) return emptyMap()
        if (!DesktopWebLoginPolicy.isLocalStorageCaptureAllowed(target.url, request)) return null
        val wsUrl = target.webSocketDebuggerUrl?.takeIf { it.isNotBlank() } ?: return null
        val keysJson = cleanKeys.joinToString(",", "[", "]") { jsonString(it) }
        val script = """
            (() => {
              try {
                const keys = $keysJson;
                const out = {};
                for (let i = 0; i < keys.length; i++) {
                  const k = keys[i];
                  const v = window.localStorage.getItem(k);
                  if (v !== null && v !== undefined && String(v).length > 0) {
                    out[k] = String(v);
                  }
                }
                return JSON.stringify(out);
              } catch (e) {
                return "";
              }
            })()
        """.trimIndent()
        val reply = trySendCdpCommand(
            wsUrl = wsUrl,
            method = "Runtime.evaluate",
            paramsJson = """{"expression":${jsonString(script)},"returnByValue":true}""",
        ) ?: return null
        val jsonText = JsonCompat.parseObject(reply)
            ?.optObject("result")
            ?.optObject("result")
            ?.optString("value")
            ?: return null
        val obj = JsonCompat.parseObject(jsonText) ?: return null
        val collected = LinkedHashMap<String, String>()
        for (key in cleanKeys) {
            val value = obj.get(key)?.takeIf { it.isJsonPrimitive }?.asString
            if (!value.isNullOrEmpty()) {
                collected[key] = value
            }
        }
        return if (cleanKeys.all { !collected[it].isNullOrEmpty() }) collected else null
    }

    fun closeBrowserGracefully(
        port: Int,
        browserWsPath: String,
        process: Process? = null,
    ) {
        val browserWsUrl = "ws://127.0.0.1:$port$browserWsPath"
        trySendCdpCommand(
            wsUrl = browserWsUrl,
            method = "Browser.close",
            paramsJson = "{}",
            timeoutMillis = 1_500L,
        )
        if (process != null && process.isAlive) {
            // 等待浏览器把 Cookie/CASTGC 落盘并释放 SingletonLock，避免立即强杀导致会话丢失。
            try {
                process.waitFor(2_500L, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                // 忽略进程等待异常，finally 中会执行兜底销毁
            }
        }
    }

    private fun trySendCdpCommand(
        wsUrl: String,
        method: String,
        paramsJson: String,
        timeoutMillis: Long = 3_000L,
    ): String? {
        return try {
            sendCdpCommand(
                wsUrl = wsUrl,
                method = method,
                paramsJson = paramsJson,
                timeoutMillis = timeoutMillis,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (err: Exception) {
            SafeLog.warn(logger, "CDP command failed ($method)", err)
            null
        }
    }

    private fun sendCdpCommand(
        wsUrl: String,
        method: String,
        paramsJson: String,
        timeoutMillis: Long = 3_000L,
    ): String {
        val replyFuture = CompletableFuture<String>()
        val buffer = StringBuilder()
        val requestId = 1

        val listener = object : WebSocket.Listener {
            override fun onOpen(webSocket: WebSocket) {
                webSocket.request(1)
            }

            override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                buffer.append(data)
                if (last) {
                    val message = buffer.toString()
                    buffer.setLength(0)
                    val matchedId = JsonCompat.parseObject(message)?.optIntOrNull("id") == requestId
                    if (matchedId) {
                        replyFuture.complete(message)
                        return null
                    }
                }
                webSocket.request(1)
                return null
            }

            override fun onError(webSocket: WebSocket, error: Throwable) {
                replyFuture.completeExceptionally(error)
            }
        }

        val webSocket = loopbackHttpClient.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .buildAsync(URI.create(wsUrl), listener)
            .get(timeoutMillis, TimeUnit.MILLISECONDS)
        return try {
            val payload = """{"id":$requestId,"method":${jsonString(method)},"params":$paramsJson}"""
            webSocket.sendText(payload, true).get(timeoutMillis, TimeUnit.MILLISECONDS)
            replyFuture.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } finally {
            try {
                webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "")
            } catch (_: Exception) {
                // 忽略 WebSocket 关闭末态异常
            }
        }
    }

    private fun jsonString(text: String): String = buildString(text.length + 2) {
        append('"')
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
        append('"')
    }

    private companion object {
        private val NO_PROXY_SELECTOR: ProxySelector = object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
        }
    }
}
