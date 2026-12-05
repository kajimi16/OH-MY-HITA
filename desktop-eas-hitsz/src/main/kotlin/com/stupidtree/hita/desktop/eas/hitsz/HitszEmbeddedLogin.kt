package com.stupidtree.hita.desktop.eas.hitsz

import com.google.gson.JsonParser
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import java.io.Closeable
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 独立登录窗契约：优先系统原生内嵌窗或宿主隔离浏览器小窗，绝不读取用户日常浏览器配置。 */
interface HitszEmbeddedLogin : Closeable {
    val available: Boolean
    val browserName: String? get() = null
    fun open(mode: HitszEasEndpointMode): EmbeddedLoginResult
}

internal class HostWebLoginHitszEmbeddedLogin(
    private val service: DesktopWebLoginService,
) : HitszEmbeddedLogin {
    override val available: Boolean
        get() = service.available

    override val browserName: String?
        get() = service.browserName

    override fun open(mode: HitszEasEndpointMode): EmbeddedLoginResult {
        if (!available) return EmbeddedLoginResult.Unavailable
        return when (val result = service.login(buildRequest(mode))) {
            is DesktopWebLoginResult.Completed -> {
                val allowed = allowedCookies(mode)
                val clean = runCatching {
                    HitszCookieSanitizer.validateMap(result.cookies.filterKeys(allowed::contains))
                }.getOrNull() ?: return EmbeddedLoginResult.Failed
                if (!hasSession(mode, clean)) {
                    EmbeddedLoginResult.Failed
                } else {
                    EmbeddedLoginResult.Completed(clean)
                }
            }
            DesktopWebLoginResult.Cancelled -> EmbeddedLoginResult.Cancelled
            is DesktopWebLoginResult.Unavailable -> EmbeddedLoginResult.Unavailable
            is DesktopWebLoginResult.Failed -> EmbeddedLoginResult.Failed
        }
    }

    override fun close() {
        runCatching { service.cancelActive() }
    }

    companion object {
        fun allowedCookies(mode: HitszEasEndpointMode): Set<String> = when (mode) {
            HitszEasEndpointMode.DIRECT -> setOf("SESSION", "JSESSIONID", "route")
            HitszEasEndpointMode.PROXY -> setOf("SESSION", "JSESSIONID", "route", "sdp_user_token", "twfid")
        }

        fun hasSession(mode: HitszEasEndpointMode, cookies: Map<String, String>): Boolean = when (mode) {
            HitszEasEndpointMode.DIRECT ->
                !cookies["SESSION"].isNullOrBlank() || !cookies["JSESSIONID"].isNullOrBlank()
            HitszEasEndpointMode.PROXY ->
                !cookies["SESSION"].isNullOrBlank()
        }

        fun buildRequest(mode: HitszEasEndpointMode): DesktopWebLoginRequest = when (mode) {
            HitszEasEndpointMode.DIRECT -> DesktopWebLoginRequest(
                title = "深圳教务 · 一键登录",
                entryUrl = HitszEasPolicy.CAS_DIRECT_LOGIN_URL,
                targetHosts = setOf(HitszEasPolicy.DIRECT_HOST),
                targetPathPrefixes = emptySet(),
                blockedPathSubstrings = BLOCKED_PATHS,
                cookieDomains = setOf(HitszEasPolicy.DIRECT_HOST),
                requiredCookieNames = emptySet(),
                allowedCookieNames = allowedCookies(HitszEasEndpointMode.DIRECT),
                requiredCookiePath = "/",
                requireSecureCookies = false,
                requiredCookieAnyOf = listOf(
                    setOf("SESSION"),
                    setOf("JSESSIONID", "route"),
                    setOf("JSESSIONID"),
                ),
                allowHttpTargetLanding = true,
            )

            HitszEasEndpointMode.PROXY -> DesktopWebLoginRequest(
                title = "深圳教务（校外代理）· 一键登录",
                entryUrl = HitszEasPolicy.PROXY_LOGIN_URL,
                targetHosts = setOf(HitszEasPolicy.PROXY_HOST),
                targetPathPrefixes = emptySet(),
                blockedPathSubstrings = BLOCKED_PATHS,
                cookieDomains = setOf(HitszEasPolicy.PROXY_HOST, "hitsz.edu.cn"),
                requiredCookieNames = setOf("SESSION"),
                allowedCookieNames = allowedCookies(HitszEasEndpointMode.PROXY),
                requiredCookiePath = null,
                requireSecureCookies = false,
            )
        }

        private val BLOCKED_PATHS = setOf(
            "login",
            "authserver",
            "/portal",
            "/authentication/require",
            "/trust",
            "caslogin",
            "/logout",
        )
    }
}

internal class CompositeHitszEmbeddedLogin(
    private val delegates: List<HitszEmbeddedLogin>,
) : HitszEmbeddedLogin {
    private fun activeDelegate(): HitszEmbeddedLogin? = delegates.firstOrNull { it.available }

    override val available: Boolean
        get() = activeDelegate() != null

    override val browserName: String?
        get() = activeDelegate()?.browserName

    override fun open(mode: HitszEasEndpointMode): EmbeddedLoginResult {
        val delegate = activeDelegate() ?: return EmbeddedLoginResult.Unavailable
        return delegate.open(mode)
    }

    override fun close() {
        for (delegate in delegates) {
            runCatching { delegate.close() }
        }
    }
}

sealed interface EmbeddedLoginResult {
    class Completed(val cookies: Map<String, String>) : EmbeddedLoginResult
    data object Cancelled : EmbeddedLoginResult
    data object Unavailable : EmbeddedLoginResult
    data object Failed : EmbeddedLoginResult
}

internal enum class EmbeddedLoginPlatform(val helper: String) {
    MAC("hitsz-eas-webkit"),
    WINDOWS("hitsz-eas-webview2.exe"),
    LINUX("hitsz-eas-webkitgtk");

    companion object {
        fun detect(os: String): EmbeddedLoginPlatform? = when {
            os.startsWith("Mac", ignoreCase = true) -> MAC
            os.startsWith("Windows", ignoreCase = true) -> WINDOWS
            os.startsWith("Linux", ignoreCase = true) -> LINUX
            else -> null
        }
    }
}

internal class NativeHitszEmbeddedLogin(
    private val platform: EmbeddedLoginPlatform? = EmbeddedLoginPlatform.detect(System.getProperty("os.name", "")),
    private val timeoutMillis: Long = TimeUnit.MINUTES.toMillis(8),
    private val openHelper: (String) -> InputStream? = { NativeHitszEmbeddedLogin::class.java.getResourceAsStream(it) },
    private val hasHelper: (String) -> Boolean = { NativeHitszEmbeddedLogin::class.java.getResource(it) != null },
) : HitszEmbeddedLogin {
    private val closed = AtomicBoolean()
    private val child = AtomicReference<Process>()
    override val available: Boolean
        get() = !closed.get() && platform?.let { hasHelper("/native/${it.helper}") } == true

    override fun open(mode: HitszEasEndpointMode): EmbeddedLoginResult {
        val target = platform ?: return EmbeddedLoginResult.Unavailable
        if (!available) return EmbeddedLoginResult.Unavailable
        val dir = runCatching { Files.createTempDirectory("hita-eas-window-") }.getOrElse {
            return EmbeddedLoginResult.Unavailable
        }
        val executable = dir.resolve(target.helper)
        var process: Process? = null
        try {
            val bytes = openHelper("/native/${target.helper}")
                ?: return EmbeddedLoginResult.Unavailable
            bytes.use { Files.copy(it, executable) }
            if (target != EmbeddedLoginPlatform.WINDOWS && !executable.toFile().setExecutable(true, true)) {
                return EmbeddedLoginResult.Unavailable
            }
            val args = mutableListOf(executable.toString(), mode.name)
            if (target == EmbeddedLoginPlatform.WINDOWS) args += dir.resolve("profile").toString()
            val started = try {
                ProcessBuilder(args).apply {
                    redirectError(ProcessBuilder.Redirect.DISCARD)
                    if (target == EmbeddedLoginPlatform.WINDOWS) {
                        environment().apply {
                            // Keep development-machine overrides from attaching a shared browser/profile.
                            for (key in keys.toList()) if (key.startsWith("WEBVIEW2_", ignoreCase = true)) remove(key)
                            put("DOTNET_BUNDLE_EXTRACT_BASE_DIR", dir.resolve("bundle").toString())
                        }
                    }
                }.start()
            } catch (_: java.io.IOException) {
                return EmbeddedLoginResult.Unavailable
            }
            process = started
            if (!child.compareAndSet(null, started) || closed.get()) return EmbeddedLoginResult.Cancelled
            // Read concurrently to avoid pipe backpressure. Only the narrow handoff payload comes through this pipe.
            val response = FutureTask { started.inputStream.use { it.readNBytes(MAX_RESPONSE + 1) } }
            Thread(response, "hitsz-native-login-response").apply { isDaemon = true }.start()
            if (!started.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) return EmbeddedLoginResult.Failed
            return when (started.exitValue()) {
                0 -> EmbeddedLoginDecoder.decode(mode, response.get(2, TimeUnit.SECONDS))
                2 -> EmbeddedLoginResult.Cancelled
                4 -> EmbeddedLoginResult.Unavailable
                else -> EmbeddedLoginResult.Failed
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return EmbeddedLoginResult.Cancelled
        } catch (_: Exception) {
            // Do not propagate exception text; it may contain a platform-specific path or pipe contents.
            return EmbeddedLoginResult.Failed
        } finally {
            process?.let {
                stop(it)
                child.compareAndSet(it, null)
            }
            removeDirectory(dir)
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) child.getAndSet(null)?.let(::stop)
    }

    private fun stop(process: Process) {
        if (!process.isAlive) return
        // Close only subprocesses started by this isolated helper, never the system browser.
        runCatching {
            process.descendants().use { descendants -> descendants.forEach { it.destroyForcibly() } }
        }
        runCatching { process.destroyForcibly() }
        runCatching { process.onExit().get(2, TimeUnit.SECONDS) }
    }

    private fun removeDirectory(dir: Path) {
        // Walk does not follow symlinks. WebView2 may be releasing file handles asynchronously.
        repeat(8) {
            val removed = runCatching {
                Files.walk(dir).use { files ->
                    files.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
                }
            }.isSuccess
            if (removed || !Files.exists(dir)) return
            if (Thread.currentThread().isInterrupted) return
            runCatching { Thread.sleep(125) }.onFailure { Thread.currentThread().interrupt() }
        }
    }
}

private const val MAX_RESPONSE = 16_384

internal object EmbeddedLoginDecoder {
    fun decode(mode: HitszEasEndpointMode, bytes: ByteArray): EmbeddedLoginResult {
        if (bytes.isEmpty() || bytes.size > MAX_RESPONSE) return EmbeddedLoginResult.Failed
        return runCatching {
            val obj = JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject
            val raw = obj.entrySet().associate { (key, value) ->
                require(value.isJsonPrimitive && value.asJsonPrimitive.isString)
                key to value.asString
            }
            val allowed = allowedCookies(mode)
            require(raw.keys.all(allowed::contains))
            val clean = HitszCookieSanitizer.validateMap(raw)
            require(hasSession(mode, clean))
            EmbeddedLoginResult.Completed(clean)
        }.getOrDefault(EmbeddedLoginResult.Failed)
    }

    fun allowedCookies(mode: HitszEasEndpointMode): Set<String> = when (mode) {
        HitszEasEndpointMode.DIRECT -> setOf("JSESSIONID", "route")
        HitszEasEndpointMode.PROXY -> setOf("SESSION")
    }

    fun hasSession(mode: HitszEasEndpointMode, cookies: Map<String, String>): Boolean =
        when (mode) {
            HitszEasEndpointMode.DIRECT -> !cookies["JSESSIONID"].isNullOrBlank() && !cookies["route"].isNullOrBlank()
            HitszEasEndpointMode.PROXY -> !cookies["SESSION"].isNullOrBlank()
        }
}
