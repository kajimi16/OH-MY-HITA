package com.stupidtree.hita.desktop.focus

import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import java.time.Duration
import java.util.Locale
import java.util.function.Function

class DesktopFocusTimerPlugin : DesktopPlugin {
    override val id = "com.stupidtree.hita.desktop.focus"
    override val requiresApi = DESKTOP_API_VERSION
    override val displayName = "专注番茄钟"

    override fun install(ctx: DesktopPluginContext) {
        val timer = FocusTimer(Duration.ofMinutes(25), Duration.ofMinutes(5), 4, System::nanoTime)
        ctx.provide(
            ServiceKey<Function<String, String>>("hita.desktop.focus.control"),
            Function { command ->
                synchronized(timer) {
                    when (command) {
                        "start" -> timer.start()
                        "pause" -> timer.pause()
                        "resume" -> timer.resume()
                        "reset" -> timer.reset()
                        "status" -> Unit
                        else -> throw IllegalArgumentException("Unknown focus command: $command")
                    }
                    val state = timer.snapshot()
                    "${state.phase().name.lowercase(Locale.ROOT)} ${state.cycle()}/${state.cycles()} " +
                        "${state.secondsLeft()}s ${if (state.running()) "running" else "stopped"}"
                }
            },
        )
        // API v1 exposes navigation metadata only; it does not host an interactive pane.
        ctx.nav.register(DesktopNavItem("desktop.focus.timer", "专注番茄钟（CLI）", 510))
    }
}
