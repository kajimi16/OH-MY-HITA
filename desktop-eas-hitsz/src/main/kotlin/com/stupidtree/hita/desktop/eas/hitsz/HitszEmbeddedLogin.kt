package com.stupidtree.hita.desktop.eas.hitsz

import com.google.gson.JsonParser
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import java.io.Closeable
import java.nio.file.Files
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

internal class MacHitszEmbeddedLogin : HitszEmbeddedLogin {
    private val closed = AtomicBoolean()
    private val child = AtomicReference<Process>()
    private val platform = System.getProperty("os.name", "").startsWith("Mac", ignoreCase = true)
    private val resource = "/native/hitsz-eas-webkit"
    override val available: Boolean
        get() = platform && !closed.get() && javaClass.getResource(resource) != null

    override fun open(mode: HitszEasEndpointMode): EmbeddedLoginResult {
        if (!available) return EmbeddedLoginResult.Unavailable
        val dir = runCatching { Files.createTempDirectory("hita-eas-window-") }.getOrElse {
            return EmbeddedLoginResult.Unavailable
        }
        val executable = dir.resolve("login")
        var process: Process? = null
        try {
            val bytes = javaClass.getResourceAsStream(resource) ?: return EmbeddedLoginResult.Unavailable
            bytes.use { Files.copy(it, executable) }
            if (!executable.toFile().setExecutable(true, true)) return EmbeddedLoginResult.Unavailable
            val started = ProcessBuilder(executable.toString(), mode.name)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            process = started
            if (!child.compareAndSet(null, started) || closed.get()) return EmbeddedLoginResult.Cancelled
            // Read concurrently to avoid pipe backpressure. The helper never writes outside this pipe.
            val response = FutureTask { started.inputStream.use { it.readNBytes(MAX_RESPONSE + 1) } }
            Thread(response, "hitsz-webkit-response").apply { isDaemon = true }.start()
            if (!started.waitFor(8, TimeUnit.MINUTES)) return EmbeddedLoginResult.Failed
            return when (started.exitValue()) {
                0 -> EmbeddedLoginDecoder.decode(mode, response.get(2, TimeUnit.SECONDS))
                2 -> EmbeddedLoginResult.Cancelled
                else -> EmbeddedLoginResult.Failed
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return EmbeddedLoginResult.Cancelled
        } catch (_: Exception) {
            // Do not propagate exception text; it may contain a platform-specific path or pipe contents.
            return EmbeddedLoginResult.Failed
        } finally {
            process?.let { it.destroyForcibly(); child.compareAndSet(it, null) }
            runCatching { Files.deleteIfExists(executable) }
            runCatching { Files.deleteIfExists(dir) }
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) child.getAndSet(null)?.destroyForcibly()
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
