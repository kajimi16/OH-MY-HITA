package com.example.v3plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopNavItem
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.desktop.api.DesktopPluginContext
import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import com.stupidtree.hita.desktop.kit.DesktopPluginScope
import com.stupidtree.hita.desktop.kit.JsonCompat
import com.stupidtree.hita.desktop.kit.PluginHttpSupport
import com.stupidtree.hita.desktop.kit.SafeLog
import com.stupidtree.hita.desktop.kit.optInt
import com.stupidtree.hita.desktop.kit.optString
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginEmptyState
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginSectionHeader
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.ProvidePluginUiTheme

data class V3State(val count: Int = 0, val label: String = "")

class V3SdkTestPlugin : DesktopPlugin {
    override val id: String = PLUGIN_ID
    override val requiresApi: Int = DESKTOP_API_VERSION
    override val displayName: String = "V3 SDK Test Plugin"

    private var scope: DesktopPluginScope? = null

    override fun install(ctx: DesktopPluginContext) {
        val pluginScope = DesktopPluginScope(name = "v3-test", logger = ctx.logger)
        scope = pluginScope

        val store = AtomicJsonFileStore.create(
            path = ctx.filesDir().toPath().resolve("v3-state.json"),
            defaultValue = { V3State() },
        )
        store.save(V3State(count = 7, label = "v3-ready"))
        val loaded = store.load()

        val parsed = JsonCompat.parseObject("""{"title":"ok","n":"3"}""")
        val summary = buildString {
            append(loaded.label)
            append(':')
            append(loaded.count)
            append(':')
            append(parsed?.optString("title"))
            append(':')
            append(parsed?.optInt("n"))
            append(':')
            append(PluginHttpSupport.encodeForm(mapOf("a" to "1")))
            append(':')
            append(SafeLog.maskStudentId("20990001"))
        }
        ctx.provide(SERVICE_KEY, summary)
        ctx.nav.register(DesktopNavItem("v3.nav", "V3 SDK"))
        ctx.panels.registerPanel(PANEL_ID, "V3 面板", order = 50) {
            ProvidePluginUiTheme(isDark = false) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PluginAsyncProgressLine(busy = false)
                    PluginSectionHeader(title = "V3 SDK", subtitle = summary)
                    PluginBanner(text = "运行正常", tone = PluginBadgeTone.SUCCESS)
                    PluginCard(title = "卡片") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PluginBadge(text = "v3", tone = PluginBadgeTone.INFO, showDot = true)
                            PluginFilterChip(text = "全部", selected = true, onClick = {})
                            PluginButton(text = "确定", onClick = {}, variant = PluginButtonVariant.PRIMARY)
                        }
                        PluginTextField(value = summary, onValueChange = {}, placeholder = "输入")
                    }
                    PluginEmptyState(title = "空状态", description = "示例")
                }
            }
        }
    }

    override fun uninstall(ctx: DesktopPluginContext) {
        scope?.close()
        scope = null
    }

    companion object {
        const val PLUGIN_ID = "com.example.v3plugin"
        const val PANEL_ID = "v3.panel"
        val SERVICE_KEY = ServiceKey<String>("v3.sdk.summary")
    }
}
