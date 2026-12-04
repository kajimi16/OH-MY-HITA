package com.stupidtree.hita.desktop.eas.hitsz

import com.google.gson.JsonParser
import java.io.Closeable
import java.nio.file.Files
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Starts only the optional helper shipped in this plugin. Never reads the system browser profile. */
interface HitszEmbeddedLogin : Closeable {
    val available: Boolean
    fun open(mode: HitszEasEndpointMode): EmbeddedLoginResult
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
