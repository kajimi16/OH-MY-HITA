package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.host.RegisteredDesktopPanel

/**
 * 在隔离的错误边界内调用插件的 `@Composable` 面板内容。
 *
 * 契约：
 * - 在独立非 `@Composable` 函数中执行 `try/catch`，并在异常时通过 `Composer.endToMarker`
 *   回滚未闭合的组合分组，避免单个异常插件破坏宿主 slot table 或拖垮整个桌面窗口。
 * - 在调用期间临时绑定插件类加载器到线程上下文（TCCL），并在 `finally` 中恢复。
 */
@Suppress("UNCHECKED_CAST")
internal fun invokePluginPanelSafely(
    composer: Composer,
    content: @Composable () -> Unit,
    pluginClassLoader: ClassLoader? = content.javaClass.classLoader,
): Throwable? {
    val marker = composer.currentMarker
    val thread = Thread.currentThread()
    val previousTccl = thread.contextClassLoader
    if (pluginClassLoader != null) {
        thread.contextClassLoader = pluginClassLoader
    }
    return try {
        val composableFn = content as Function2<Composer, Int, Unit>
        composableFn.invoke(composer, 0)
        null
    } catch (t: Throwable) {
        runCatching { composer.endToMarker(marker) }
        t
    } finally {
        thread.contextClassLoader = previousTccl
    }
}

/**
 * 桌面 v2 UI 插件面板的安全渲染容器。
 *
 * 单个插件面板组合失败时展示可读降级卡片（含插件 ID、面板 ID 与异常信息），并提供重试按钮。
 */
@Composable
internal fun PluginPanelErrorBoundary(
    panel: RegisteredDesktopPanel,
    onError: (Throwable) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var retryToken by remember(panel.pluginId, panel.entry.id) { mutableStateOf(0) }
    var caughtError by remember(panel.pluginId, panel.entry.id, retryToken) {
        mutableStateOf<Throwable?>(null)
    }

    Box(modifier = modifier.fillMaxSize()) {
        val activeError = caughtError
        if (activeError != null) {
            PluginPanelFallbackCard(
                panel = panel,
                error = activeError,
                onRetry = { retryToken++ },
            )
        } else {
            key(panel.pluginId, panel.entry.id, retryToken) {
                val composer = currentComposer
                val error = invokePluginPanelSafely(
                    composer = composer,
                    content = panel.entry.content,
                )
                if (error != null) {
                    caughtError = error
                    onError(error)
                    PluginPanelFallbackCard(
                        panel = panel,
                        error = error,
                        onRetry = { retryToken++ },
                    )
                }
            }
        }
    }
}

@Composable
internal fun PluginPanelFallbackCard(
    panel: RegisteredDesktopPanel,
    error: Throwable,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val errorColor = MaterialTheme.colors.error
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.7f)
    val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName

    Box(
        modifier = modifier.fillMaxSize().padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(errorColor.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                .border(1.dp, errorColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "插件面板渲染异常（已由错误边界隔离）",
                style = MaterialTheme.typography.h6,
                fontWeight = FontWeight.SemiBold,
                color = errorColor,
            )
            Text(
                "插件：${panel.pluginName}（${panel.pluginId}）",
                style = MaterialTheme.typography.body2,
                color = MaterialTheme.colors.onSurface,
            )
            Text(
                "面板：${panel.entry.title}（${panel.entry.id}）",
                style = MaterialTheme.typography.caption,
                color = mutedColor,
            )
            Text(
                "错误信息：${error.javaClass.simpleName}: $detail",
                style = MaterialTheme.typography.body2,
                color = errorColor,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onRetry) {
                    Text("重试渲染")
                }
                Text(
                    "宿主和其他页面未受影响，你也可以在「插件」页卸载该插件。",
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                )
            }
        }
    }
}
