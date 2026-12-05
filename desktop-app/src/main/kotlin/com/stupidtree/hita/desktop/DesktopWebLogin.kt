package com.stupidtree.hita.desktop

import com.google.gson.JsonParser
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 探测到的系统 Chromium/Edge 浏览器可执行文件。 */
internal data class DetectedBrowser(
    val name: String,
    val executable: Path,
)

/** CDP 原始 Cookie 模型（仅在宿主内部瞬态过滤使用）。 */
internal data class CdpCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val expires: Double,
    val secure: Boolean,
    val httpOnly: Boolean,
)

/**
 * 定位系统已安装的 Edge / Chrome / Chromium。
 *
 * 绝不捆绑浏览器二进制，也不读取日常浏览器用户数据目录。
 */
internal object ChromiumBrowserLocator {
    private const val OVERRIDE_ENV = "HITA_DESKTOP_BROWSER_PATH"

    fun locate(
        os: DesktopOs = DesktopPaths.detectOs(),
        env: Map<String, String> = System.getenv(),
        extraCandidates: List<DetectedBrowser> = emptyList(),
    ): DetectedBrowser? {
        val overridePath = env[OVERRIDE_ENV]?.trim()?.takeIf { it.isNotEmpty() }
        if (overridePath != null) {
            val path = Path.of(overridePath)
            if (isUsableExecutable(path, os)) {
                return DetectedBrowser(name = friendlyName(path.fileName.toString()), executable = path)
            }
        }
        for (candidate in extraCandidates) {
            if (isUsableExecutable(candidate.executable, os)) return candidate
        }
        for (candidate in defaultCandidates(os, env)) {
            if (isUsableExecutable(candidate.executable, os)) return candidate
        }
        return null
    }

    internal fun defaultCandidates(os: DesktopOs, env: Map<String, String>): List<DetectedBrowser> = when (os) {
        DesktopOs.WINDOWS -> {
            val roots = listOfNotNull(
                env["ProgramFiles(x86)"]?.takeIf { it.isNotBlank() },
                env["ProgramFiles"]?.takeIf { it.isNotBlank() },
                env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() },
            ).distinct()
            buildList {
                for (root in roots) {
                    add(DetectedBrowser("Microsoft Edge", Path.of(root, "Microsoft", "Edge", "Application", "msedge.exe")))
                }
                for (root in roots) {
                    add(DetectedBrowser("Google Chrome", Path.of(root, "Google", "Chrome", "Application", "chrome.exe")))
                }
                for (root in roots) {
                    add(DetectedBrowser("Brave", Path.of(root, "BraveSoftware", "Brave-Browser", "Application", "brave.exe")))
                }
            }
        }

        DesktopOs.MACOS -> listOf(
            DetectedBrowser("Microsoft Edge", Path.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge")),
            DetectedBrowser("Google Chrome", Path.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")),
            DetectedBrowser("Chromium", Path.of("/Applications/Chromium.app/Contents/MacOS/Chromium")),
            DetectedBrowser("Brave", Path.of("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser")),
        )

        DesktopOs.LINUX -> {
            val binaries = listOf(
                "microsoft-edge" to "Microsoft Edge",
                "microsoft-edge-stable" to "Microsoft Edge",
                "google-chrome" to "Google Chrome",
                "google-chrome-stable" to "Google Chrome",
                "chromium" to "Chromium",
                "chromium-browser" to "Chromium",
                "brave-browser" to "Brave",
            )
            val pathDirs = env["PATH"]?.split(':')?.filter { it.isNotBlank() }.orEmpty()
            val fixedDirs = listOf("/usr/bin", "/usr/local/bin", "/snap/bin")
            val dirs = (pathDirs + fixedDirs).distinct()
            buildList {
                for ((bin, displayName) in binaries) {
                    for (dir in dirs) {
                        add(DetectedBrowser(displayName, Path.of(dir, bin)))
                    }
                }
            }
        }
    }

    private fun isUsableExecutable(path: Path, os: DesktopOs): Boolean {
        if (!Files.isRegularFile(path)) return false
        return os == DesktopOs.WINDOWS || Files.isExecutable(path)
    }

    private fun friendlyName(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            "edge" in lower -> "Microsoft Edge"
            "chrome" in lower -> "Google Chrome"
            "chromium" in lower -> "Chromium"
            "brave" in lower -> "Brave"
            else -> fileName
        }
    }
}

/**
 * 独立浏览器登录弹窗的白名单校验与 Cookie 严格过滤策略。
 */
internal object DesktopWebLoginPolicy {

    fun validateRequest(request: DesktopWebLoginRequest): String? {
        val hasRequired = request.requiredCookieNames.isNotEmpty() ||
            request.requiredCookieAnyOf.any { group -> group.any { it.isNotBlank() } }
        if (!hasRequired) {
            return "登录请求未指定必需的 Cookie 键名"
        }
        if (request.targetHosts.isEmpty() || request.targetHosts.any { it.isBlank() }) {
            return "登录请求未指定目标域名"
        }
        val uri = parseUri(request.entryUrl) ?: return "登录入口地址格式无效"
        if (uri.rawUserInfo != null) return "登录入口不允许包含凭据片段"
        val scheme = uri.scheme?.lowercase() ?: return "登录入口缺少协议"
        val host = uri.host?.lowercase() ?: return "登录入口缺少主机名"
        return if (request.allowLoopbackForTesting && host == "127.0.0.1") {
            if (scheme !in setOf("http", "https")) "本地测试入口仅支持 http/https" else null
        } else {
            if (scheme != "https" || (uri.port != -1 && uri.port != 443)) {
                "仅支持默认 HTTPS 端口的校园登录入口"
            } else {
                null
            }
        }
    }

    fun isMatchingTargetUrl(url: String, request: DesktopWebLoginRequest): Boolean {
        val uri = parseUri(url) ?: return false
        if (uri.rawUserInfo != null) return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        val validScheme = if (request.allowLoopbackForTesting && host == "127.0.0.1") {
            scheme == "http" || scheme == "https"
        } else if (request.allowHttpTargetLanding) {
            (scheme == "https" && (uri.port == -1 || uri.port == 443)) ||
                (scheme == "http" && (uri.port == -1 || uri.port == 80))
        } else {
            scheme == "https" && (uri.port == -1 || uri.port == 443)
        }
        if (!validScheme) return false
        val allowedHosts = request.targetHosts.mapTo(HashSet()) { it.trim().lowercase() }
        if (host !in allowedHosts) return false

        val path = uri.path?.takeIf { it.isNotEmpty() } ?: "/"
        val lowerPath = path.lowercase()
        for (blocked in request.blockedPathSubstrings) {
            val token = blocked.trim().lowercase()
            if (token.isNotEmpty() && token in lowerPath) return false
        }
        if (request.targetPathPrefixes.isEmpty()) return true
        return request.targetPathPrefixes.any { rawPrefix ->
            val prefix = rawPrefix.trim()
            if (prefix == "/") {
                true
            } else {
                val clean = prefix.trimEnd('/')
                lowerPath == clean.lowercase() || lowerPath.startsWith("${clean.lowercase()}/")
            }
        }
    }

    fun extractValidCookies(
        cookies: List<CdpCookie>,
        request: DesktopWebLoginRequest,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Map<String, String>? {
        val allowedDomains = (request.cookieDomains.ifEmpty { request.targetHosts })
            .mapTo(HashSet()) { it.trim().lowercase().trimStart('.') }
        val allowedNames = request.allowedCookieNames
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val requiredPath = request.requiredCookiePath?.takeIf { it.isNotEmpty() }

        val collected = LinkedHashMap<String, String>()
        for (cookie in cookies) {
            val name = cookie.name.trim()
            val value = cookie.value
            val domain = cookie.domain.trim().lowercase().trimStart('.')
            if (domain !in allowedDomains) continue
            if (requiredPath != null && cookie.path != requiredPath) continue
            if (request.requireSecureCookies && !request.allowLoopbackForTesting && !cookie.secure) continue
            if (cookie.expires > 0.0 && cookie.expires <= nowEpochSeconds.toDouble()) continue
            if (allowedNames.isNotEmpty() && name !in allowedNames) continue
            if (!isSafeCookieName(name) || !isSafeCookieValue(value)) continue

            val existing = collected[name]
            if (existing != null && existing != value) {
                // 同名 Cookie 存在冲突值时不盲目择一，等待或判定无效。
                return null
            }
            collected[name] = value
        }

        val anyOfGroups = request.requiredCookieAnyOf
            .map { group -> group.map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
            .filter { it.isNotEmpty() }
        if (anyOfGroups.isNotEmpty()) {
            val matchedGroup = anyOfGroups.any { group -> group.all { !collected[it].isNullOrEmpty() } }
            if (!matchedGroup) return null
        } else {
            val required = request.requiredCookieNames.map { it.trim() }.filter { it.isNotEmpty() }
            if (required.isEmpty() || required.any { collected[it].isNullOrEmpty() }) {
                return null
            }
        }
        return collected
    }

    private fun isSafeCookieName(name: String): Boolean =
        name.isNotEmpty() && name.length <= 256 &&
            name.all { ch -> ch.code in 0x21..0x7e && ch != '=' && ch != ';' }

    private fun isSafeCookieValue(value: String): Boolean =
        value.isNotEmpty() && value.length <= 4096 &&
            value.none { ch -> ch.code < 0x21 || ch.code > 0x7e || ch == ';' }

    private fun parseUri(url: String): URI? =
        runCatching { URI(url.trim()) }.getOrNull()
}

/**
 * 基于系统已安装 Edge/Chrome/Chromium `--app` 独立小窗 + 本地环回 CDP 的宿主登录服务。
 *
 * 特点：
 * - 使用全新临时 `--user-data-dir`，不接触用户日常浏览器数据，用完立即销毁；
 * - 支持滑块、短信验证码、CAS、WebVPN 与系统代理页面；
 * - 本地 DevTools 连接强制直连 `127.0.0.1` (`Proxy.NO_PROXY`)，绕开系统 HTTP 代理避免握手失败；
 * - 只提取请求白名单域下的必需 Cookie，绝不回传、持久化或打印第三方域凭据。
 */
internal class HostDesktopWebLoginService(
    private val logger: DesktopLogger,
    private val browserProvider: () -> DetectedBrowser? = { ChromiumBrowserLocator.locate() },
    private val extraLaunchArgs: List<String> = emptyList(),
) : DesktopWebLoginService {

    private data class PageTarget(
        val id: String,
        val type: String,
        val url: String,
        val webSocketDebuggerUrl: String?,
    )

    private val closed = AtomicBoolean(false)
    private val activeLock = Any()
    private var activeProcess: Process? = null
    private var activeCancelled = AtomicBoolean(false)

    private val loopbackHttpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .proxy(NO_PROXY_SELECTOR)
        .build()

    override val available: Boolean
        get() = !closed.get() && browserProvider() != null

    override val browserName: String?
        get() = browserProvider()?.name

    override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
        if (closed.get()) {
            return DesktopWebLoginResult.Unavailable("宿主登录服务已关闭")
        }
        val validationError = DesktopWebLoginPolicy.validateRequest(request)
        if (validationError != null) {
            return DesktopWebLoginResult.Failed(validationError)
        }
        val browser = browserProvider()
            ?: return DesktopWebLoginResult.Unavailable("未检测到系统 Microsoft Edge 或 Google Chrome，请改用系统浏览器手动登录。")

        val profileDir = runCatching { Files.createTempDirectory("ohmyhita-weblogin-") }.getOrElse { err ->
            logger.warn("web login temp dir create failed", err)
            return DesktopWebLoginResult.Failed("无法创建临时隔离登录目录")
        }

        val cancelledFlag = AtomicBoolean(false)
        var process: Process? = null
        var browserWsPath: String? = null
        var debugPort: Int? = null
        try {
            val command = buildList {
                add(browser.executable.toString())
                add("--app=${request.entryUrl}")
                add("--user-data-dir=${profileDir.toAbsolutePath()}")
                add("--remote-debugging-port=0")
                add("--window-size=${request.windowWidth.coerceIn(640, 1600)},${request.windowHeight.coerceIn(480, 1200)}")
                add("--no-first-run")
                add("--no-default-browser-check")
                add("--disable-sync")
                add("--disable-extensions")
                add("--disable-default-apps")
                add("--disable-features=msEdgeFRE,msEdgeAccountConsistency")
                addAll(extraLaunchArgs)
            }
            val started = ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            process = started

            synchronized(activeLock) {
                if (closed.get()) {
                    destroyProcessTree(started)
                    return DesktopWebLoginResult.Cancelled
                }
                activeProcess?.let { destroyProcessTree(it) }
                activeProcess = started
                activeCancelled = cancelledFlag
            }

            logger.info("opened isolated web login window (browser=${browser.name}, hosts=${request.targetHosts.sorted()})")

            val devToolsEndpoint = waitForDevToolsActivePort(
                profileDir = profileDir,
                process = started,
                cancelled = cancelledFlag,
                timeoutMillis = 15_000L,
            ) ?: return if (cancelledFlag.get() || closed.get()) {
                DesktopWebLoginResult.Cancelled
            } else {
                DesktopWebLoginResult.Failed("未能建立浏览器本地调试端口连接，请改用系统浏览器登录。")
            }

            debugPort = devToolsEndpoint.first
            browserWsPath = devToolsEndpoint.second

            val timeoutMillis = request.timeoutSeconds.coerceIn(10, 900) * 1000L
            val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            var sawPageTarget = false
            var emptyPageStreak = 0
            var lastLoggedPageLocation: String? = null
            var lastLoggedCookieKeys: String? = null

            while (System.nanoTime() < deadlineNanos) {
                if (cancelledFlag.get() || closed.get()) {
                    return DesktopWebLoginResult.Cancelled
                }

                val targets = queryPageTargets(debugPort)
                if (targets == null) {
                    if (!started.isAlive) {
                        return if (sawPageTarget) {
                            DesktopWebLoginResult.Cancelled
                        } else {
                            DesktopWebLoginResult.Failed("登录窗口提前关闭，未获取会话。")
                        }
                    }
                    if (sawPageTarget) {
                        emptyPageStreak++
                        if (emptyPageStreak >= 5) {
                            return DesktopWebLoginResult.Cancelled
                        }
                    }
                    Thread.sleep(POLL_INTERVAL_MILLIS)
                    continue
                }

                val pageTargets = targets.filter { it.type == "page" }
                if (pageTargets.isNotEmpty()) {
                    sawPageTarget = true
                    emptyPageStreak = 0
                } else if (sawPageTarget) {
                    emptyPageStreak++
                    if (emptyPageStreak >= 4) {
                        return DesktopWebLoginResult.Cancelled
                    }
                }

                for (target in pageTargets) {
                    val safeLoc = safeHostAndPath(target.url)
                    if (safeLoc != null && safeLoc != lastLoggedPageLocation) {
                        lastLoggedPageLocation = safeLoc
                        logger.info("web login navigated ($safeLoc)")
                    }
                    if (!DesktopWebLoginPolicy.isMatchingTargetUrl(target.url, request)) continue
                    val rawCookies = fetchCookiesForTarget(
                        port = debugPort,
                        target = target,
                        browserWsPath = browserWsPath,
                    )
                    if (rawCookies != null) {
                        val validCookies = DesktopWebLoginPolicy.extractValidCookies(rawCookies, request)
                        if (validCookies != null) {
                            logger.info(
                                "captured web login cookies (keys=${validCookies.keys.sorted()}, host=${safeHost(target.url)})",
                            )
                            closeBrowserGracefully(debugPort, browserWsPath)
                            return DesktopWebLoginResult.Completed(
                                cookies = validCookies,
                                finalUrl = target.url,
                            )
                        } else {
                            val seenKeys = rawCookies.map { "${it.domain}:${it.name}" }.sorted().distinct().joinToString(",")
                            if (seenKeys != lastLoggedCookieKeys) {
                                lastLoggedCookieKeys = seenKeys
                                logger.info("web login target matched ($safeLoc), waiting for session cookies; seenKeys=[$seenKeys]")
                            }
                        }
                    }
                }

                if (!started.isAlive && sawPageTarget) {
                    return DesktopWebLoginResult.Cancelled
                }
                Thread.sleep(POLL_INTERVAL_MILLIS)
            }

            return DesktopWebLoginResult.Failed("登录超时，请重新点击一键登录或在系统浏览器完成后重试。")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return DesktopWebLoginResult.Cancelled
        } catch (err: Exception) {
            logger.warn("web login window failed: ${err.javaClass.simpleName}")
            return DesktopWebLoginResult.Failed("独立登录窗执行失败，请改用系统浏览器手动登录。")
        } finally {
            if (debugPort != null && browserWsPath != null) {
                runCatching { closeBrowserGracefully(debugPort, browserWsPath) }
            }
            process?.let { proc ->
                synchronized(activeLock) {
                    if (activeProcess === proc) {
                        activeProcess = null
                    }
                }
                destroyProcessTree(proc)
            }
            deleteDirectoryWithRetry(profileDir)
        }
    }

    override fun cancelActive() {
        val toDestroy: Process?
        synchronized(activeLock) {
            activeCancelled.set(true)
            toDestroy = activeProcess
            activeProcess = null
        }
        if (toDestroy != null) {
            destroyProcessTree(toDestroy)
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            cancelActive()
        }
    }

    private fun waitForDevToolsActivePort(
        profileDir: Path,
        process: Process,
        cancelled: AtomicBoolean,
        timeoutMillis: Long,
    ): Pair<Int, String>? {
        val portFile = profileDir.resolve("DevToolsActivePort")
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        while (System.nanoTime() < deadlineNanos) {
            if (cancelled.get() || closed.get()) return null
            if (Files.isRegularFile(portFile)) {
                val lines = runCatching { Files.readAllLines(portFile, Charsets.UTF_8) }.getOrNull().orEmpty()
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

    private fun queryPageTargets(port: Int): List<PageTarget>? {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/json/list"))
            .timeout(Duration.ofSeconds(2))
            .GET()
            .build()
        val response = runCatching {
            loopbackHttpClient.send(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (response.statusCode() != 200) return null
        return runCatching {
            val array = JsonParser.parseString(response.body()).asJsonArray
            array.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                val type = obj.get("type")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                val url = obj.get("url")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                val ws = obj.get("webSocketDebuggerUrl")?.takeIf { it.isJsonPrimitive }?.asString
                PageTarget(id = id, type = type, url = url, webSocketDebuggerUrl = ws)
            }
        }.getOrNull()
    }

    private fun fetchCookiesForTarget(
        port: Int,
        target: PageTarget,
        browserWsPath: String,
    ): List<CdpCookie>? {
        if (!target.webSocketDebuggerUrl.isNullOrBlank()) {
            val pageCookies = runCatching {
                sendCdpCommand(
                    wsUrl = target.webSocketDebuggerUrl,
                    method = "Network.getCookies",
                    paramsJson = """{"urls":[${jsonString(target.url)}]}""",
                )
            }.getOrNull()?.let(::parseCdpCookies)
            if (pageCookies != null) return pageCookies
        }
        val browserWsUrl = "ws://127.0.0.1:$port$browserWsPath"
        return runCatching {
            sendCdpCommand(
                wsUrl = browserWsUrl,
                method = "Storage.getCookies",
                paramsJson = "{}",
            )
        }.getOrNull()?.let(::parseCdpCookies)
    }

    private fun parseCdpCookies(responseBody: String): List<CdpCookie>? = runCatching {
        val root = JsonParser.parseString(responseBody).asJsonObject
        val result = root.getAsJsonObject("result") ?: return@runCatching null
        val cookies = result.getAsJsonArray("cookies") ?: return@runCatching emptyList()
        cookies.mapNotNull { item ->
            if (!item.isJsonObject) return@mapNotNull null
            val obj = item.asJsonObject
            CdpCookie(
                name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null,
                value = obj.get("value")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null,
                domain = obj.get("domain")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                path = obj.get("path")?.takeIf { it.isJsonPrimitive }?.asString ?: "/",
                expires = obj.get("expires")?.takeIf { it.isJsonPrimitive }?.asDouble ?: -1.0,
                secure = obj.get("secure")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                httpOnly = obj.get("httpOnly")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
            )
        }
    }.getOrNull()

    private fun closeBrowserGracefully(port: Int, browserWsPath: String) {
        val browserWsUrl = "ws://127.0.0.1:$port$browserWsPath"
        runCatching {
            sendCdpCommand(
                wsUrl = browserWsUrl,
                method = "Browser.close",
                paramsJson = "{}",
                timeoutMillis = 1_500L,
            )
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
                    val matchedId = runCatching {
                        val obj = JsonParser.parseString(message).asJsonObject
                        obj.get("id")?.takeIf { it.isJsonPrimitive }?.asInt == requestId
                    }.getOrDefault(false)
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
            runCatching { webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "") }
        }
    }

    private fun destroyProcessTree(process: Process) {
        runCatching {
            process.toHandle().descendants().forEach { child ->
                runCatching { child.destroyForcibly() }
            }
        }
        runCatching {
            if (process.isAlive) {
                process.destroyForcibly()
                process.waitFor(1_500L, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun deleteDirectoryWithRetry(dir: Path) {
        repeat(6) { attempt ->
            val deletedAll = runCatching {
                if (!Files.exists(dir)) return
                Files.walk(dir).use { stream ->
                    stream.sorted(Comparator.reverseOrder()).forEach { path ->
                        runCatching { Files.deleteIfExists(path) }
                    }
                }
                !Files.exists(dir)
            }.getOrDefault(false)
            if (deletedAll) return
            if (attempt < 5) {
                runCatching { Thread.sleep(200) }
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

    private fun safeHost(url: String): String =
        runCatching { URI(url).host.orEmpty() }.getOrDefault("")

    private fun safeHostAndPath(url: String): String? = runCatching {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase() ?: return@runCatching null
        if (scheme != "http" && scheme != "https") return@runCatching null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return@runCatching null
        val path = uri.path?.takeIf { it.isNotEmpty() } ?: "/"
        "$scheme://$host$path"
    }.getOrNull()

    private companion object {
        private const val POLL_INTERVAL_MILLIS = 300L

        private val NO_PROXY_SELECTOR: ProxySelector = object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
        }
    }
}
