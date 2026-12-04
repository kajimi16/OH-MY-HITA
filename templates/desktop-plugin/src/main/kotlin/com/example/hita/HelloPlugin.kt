package com.example.hita

import androidx.compose.material.Text
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaProvider
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import java.time.LocalDate
import java.time.ZoneId

class HelloPlugin : DesktopPlugin {
    override val id = "com.example.hita.hello"
    override val requiresApi = DESKTOP_API_VERSION
    override val displayName = "Hello Desktop"

    override fun install(ctx: DesktopPluginContext) {
        ctx.panels.registerPanel("hello.panel", displayName, order = 500) {
            Text("Hello from an independently built plugin")
        }
        ctx.agenda.register("hello.agenda") {
            val zone = ZoneId.systemDefault()
            agendaFor(LocalDate.now(zone), zone).items()
        }
    }
}

internal fun agendaFor(day: LocalDate, zone: ZoneId): DesktopAgendaProvider = DesktopAgendaProvider {
    listOf(DesktopAgendaItem(
        id = "hello.demo",
        title = "示例任务",
        dueMillis = day.atTime(23, 59).atZone(zone).toInstant().toEpochMilli(),
        sourceLabel = "Hello Desktop",
    ))
}
