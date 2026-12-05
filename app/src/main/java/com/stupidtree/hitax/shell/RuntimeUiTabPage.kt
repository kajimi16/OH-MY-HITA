package com.stupidtree.hitax.shell

import android.os.Bundle
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.stupidtree.hita.api.ComposeUiPlugin
import com.stupidtree.hita.api.MainTabSpec
import com.stupidtree.hita.api.PluginUiHost
import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.uiplugin.UiPluginManager

private data class RuntimeTabHolder(
    val plugin: ComposeUiPlugin,
    val view: View,
)

/**
 * 在 Shell 内嵌已安装 UI 插件的主 tab。
 *
 * 插件仍由宿主容器承载，不注册 Activity；tab 参数通过 PluginUiHost.arguments 传入。
 */
@Composable
fun RuntimeUiTabPage(
    pluginId: String,
    spec: MainTabSpec,
    title: String,
    revision: Int = 0,
    onClose: () -> Unit = {},
) {
    val context = LocalContext.current
    val closeAction = rememberUpdatedState(onClose)
    val holder = remember(context, pluginId, spec, title, revision) {
        runCatching {
            val manager = UiPluginManager(context)
            val record = manager.embeddableMainTabs()
                .firstOrNull { it.plugin.id == pluginId && it.spec.id == spec.id }?.plugin
                ?: return@runCatching null
            val plugin = manager.instantiate(record)
            val arguments = Bundle().apply {
                putString("tabId", spec.id)
                putString("capability", spec.capability)
                putString("tabTitle", title)
            }
            val host = object : PluginUiHost {
                override fun <T : Any> service(key: ServiceKey<T>): T? =
                    (context.applicationContext as? HApplication)?.pluginHost?.service(key)

                override val arguments: Bundle get() = arguments
                override fun close() = closeAction.value()
            }
            try {
                RuntimeTabHolder(plugin, plugin.createView(context, host))
            } catch (error: Exception) {
                runCatching { plugin.onDestroy() }
                throw error
            }
        }.getOrNull()
    }

    DisposableEffect(holder) {
        onDispose { runCatching { holder?.plugin?.onDestroy() } }
    }

    if (holder == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "$title 页面不可用",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        key(holder) {
            Column(Modifier.fillMaxSize()) {
                if (pluginId == com.stupidtree.hitax.livecourse.LIVE_UI_PLUGIN_ID) {
                    val summary = remember(context, revision) {
                        com.stupidtree.hitax.livecourse.LiveCourseSettings.pluginSummary(context)
                    }
                    TextButton(onClick = {
                        com.stupidtree.hitax.livecourse.LiveCourseSettingsActivity.open(context)
                    }) { Text("实况设置 · " + summary) }
                }
                AndroidView(
                    factory = { holder.view },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
