package com.stupidtree.hita.desktop

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Tab
import androidx.compose.material.TabRow
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.api.dto.TimePeriodDto
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import com.stupidtree.hitax.data.model.timetable.TimeInDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.Properties

internal const val APP_NAME = "OH-MY-HITA Desktop"

internal object BuildInfo {
    private val properties: Properties = Properties().apply {
        BuildInfo::class.java.getResourceAsStream("/desktop-build.properties")?.use { load(it) }
    }

    val version: String = properties.getProperty("version", "dev")
    val gradle: String = properties.getProperty("gradle", "unknown")
}

@Composable
internal fun Shell(
    host: DesktopPluginHost,
    pluginsDir: File,
    revision: Int,
    startupErrors: List<String>,
    snackbar: SnackbarHostState,
    initialTab: Int,
    onPluginsChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableStateOf(initialTab) }
    var installing by remember { mutableStateOf(false) }
    val installed = remember(revision) { host.installedInfo() }
    val periods = remember { TimetableDefaults.periods() }
    val scope = rememberCoroutineScope()

    fun installFrom(file: File) {
        installing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { installLocalJar(host, pluginsDir, file) }
            }
            installing = false
            result.onSuccess { plugin ->
                onPluginsChanged()
                snackbar.showSnackbar("已安装 ${plugin.displayName}（${plugin.id}）")
            }.onFailure {
                snackbar.showSnackbar("安装失败：${it.message ?: it.javaClass.simpleName}")
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(APP_NAME, style = MaterialTheme.typography.h4, fontWeight = FontWeight.SemiBold)
        Text(
            "版本 ${BuildInfo.version} · Gradle ${BuildInfo.gradle} · Phase 1.3 插件宿主",
            style = MaterialTheme.typography.body2,
            color = Color.Gray,
        )
        Spacer(Modifier.height(4.dp))
        InfoRow("JDK", "${System.getProperty("java.version")} (${System.getProperty("java.vendor")})")
        InfoRow("运行环境", "${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
        InfoRow("java.home", System.getProperty("java.home"))
        Spacer(Modifier.height(4.dp))
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("课表") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("插件") })
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                0 -> TimetablePage(periods)
                else -> PluginsPage(
                    installed = installed,
                    pluginsDir = pluginsDir,
                    startupErrors = startupErrors,
                    installing = installing,
                    onInstallClick = {
                        pickJarFile()?.let { installFrom(it) }
                    },
                    onUninstall = { id ->
                        scope.launch {
                            val removed = runCatching { host.uninstall(id) }.getOrDefault(false)
                            if (removed) {
                                onPluginsChanged()
                                snackbar.showSnackbar("已卸载 $id")
                            } else {
                                snackbar.showSnackbar("卸载失败：$id 未安装或已移除")
                            }
                        }
                    },
                )
            }
        }
        Text(
            "Phase 1.3 · 本地 JAR 插件宿主已接入；数据层尚未接入",
            style = MaterialTheme.typography.caption,
            color = Color.Gray,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            modifier = Modifier.width(96.dp),
            style = MaterialTheme.typography.body2,
        )
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.body2,
            color = Color.Gray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TimetablePage(periods: List<TimePeriodDto>) {
    Column(Modifier.fillMaxSize()) {
        Text("课表", style = MaterialTheme.typography.h6)
        Spacer(Modifier.height(8.dp))
        TimetablePlaceholder(
            periods = periods,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    }
}

@Composable
private fun TimetablePlaceholder(periods: List<TimePeriodDto>, modifier: Modifier) {
    val first = periods.firstOrNull()
    val last = periods.lastOrNull()
    Box(
        modifier = modifier.border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("空课表", style = MaterialTheme.typography.h6)
            Text(
                "共 ${periods.size} 节课时 · 来自 core-api TimetableDefaults",
                style = MaterialTheme.typography.body2,
                color = Color.Gray,
            )
            if (first != null && last != null) {
                Text(
                    "作息 ${TimeInDay(first.fromHour, first.fromMinute)} - ${TimeInDay(last.toHour, last.toMinute)}",
                    style = MaterialTheme.typography.caption,
                    color = Color.Gray,
                )
            }
        }
    }
}

@Composable
private fun PluginsPage(
    installed: List<InstalledPluginInfo>,
    pluginsDir: File,
    startupErrors: List<String>,
    installing: Boolean,
    onInstallClick: () -> Unit,
    onUninstall: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("已安装插件", style = MaterialTheme.typography.h6, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onInstallClick, enabled = !installing) {
                Text(if (installing) "安装中…" else "安装本地 JAR…")
            }
        }
        if (startupErrors.isNotEmpty()) {
            Text(
                "启动恢复失败 ${startupErrors.size} 个：${startupErrors.first()}",
                style = MaterialTheme.typography.caption,
                color = MaterialTheme.colors.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (installed.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f)
                    .border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "尚未安装插件 · 点击“安装本地 JAR…”选择 .jar 文件",
                    style = MaterialTheme.typography.body2,
                    color = Color.Gray,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (info in installed) {
                    PluginRow(info = info, onUninstall = { onUninstall(info.record.id) })
                }
            }
        }
        Text(
            "插件目录：${pluginsDir.absolutePath}",
            style = MaterialTheme.typography.caption,
            color = Color.Gray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PluginRow(info: InstalledPluginInfo, onUninstall: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.18f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                info.record.id,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(onClick = onUninstall) { Text("卸载") }
        }
        Text(
            "${info.displayName} · v${info.record.version}",
            style = MaterialTheme.typography.body2,
            color = Color.Gray,
        )
        Text(
            "入口 ${info.record.entryClass}",
            style = MaterialTheme.typography.caption,
            color = Color.Gray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "服务 ${info.serviceCount} · 导航 ${info.navCount}",
            style = MaterialTheme.typography.caption,
            color = Color.Gray,
        )
        Divider()
    }
}

private fun pickJarFile(): File? {
    val dialog = FileDialog(null as Frame?, "选择插件 JAR", FileDialog.LOAD)
    dialog.setFilenameFilter { _, name -> name.endsWith(".jar", ignoreCase = true) }
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return File(dialog.directory ?: ".", name)
}
