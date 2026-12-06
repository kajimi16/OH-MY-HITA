package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopPluginDiagnosticsPanel(
    host: DesktopPluginHost,
    logger: DesktopFileAndConsoleLogger?,
    revision: Int,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    var expanded by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    var confirmingClear by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<PluginDiagnosticReport?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(expanded, tick, revision) {
        if (!expanded) return@LaunchedEffect
        report = withContext(Dispatchers.IO) {
            val tail = runCatching { logger?.diagnosticTail().orEmpty() }
                .getOrDefault(listOf("无法读取日志"))
            pluginDiagnosticReport(host, tail)
        }
    }

    DesktopCard(modifier = modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DesktopGhostButton(
                    text = if (expanded) "收起开发者诊断" else "展开开发者诊断",
                    onClick = { expanded = !expanded },
                )
                if (expanded) {
                    DesktopGhostButton("刷新", onClick = { tick++; status = null })
                    DesktopGhostButton("复制脱敏报告", enabled = report != null, onClick = {
                        val current = report ?: return@DesktopGhostButton
                        status = if (runCatching {
                            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(current.plainText()), null)
                        }.isSuccess) "已复制脱敏报告" else "无法访问剪贴板"
                    })
                    DesktopGhostButton("打开日志目录", enabled = logger?.diagnosticDirectory() != null, onClick = {
                        val directory = logger?.diagnosticDirectory() ?: return@DesktopGhostButton
                        status = if (runCatching {
                            check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
                            Desktop.getDesktop().open(directory)
                        }.isSuccess) null else "当前环境无法打开日志目录"
                    })
                    DesktopGhostButton("清空日志", enabled = logger != null, onClick = { confirmingClear = true })
                }
            }
            if (expanded) {
                Text(
                    text = "最近 80 条日志只显示时间、级别和事件类型；来源标识、路径及任意异常文本不显示。",
                    color = palette.textMuted,
                    fontSize = 11.sp,
                )
                status?.let { Text(it, color = palette.textSecondary, fontSize = 12.sp) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 190.dp)
                        .background(palette.subtleSurface, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = report?.plainText() ?: "正在读取诊断…",
                        color = palette.textPrimary,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        style = TabularNumeralStyle,
                    )
                }
            }
        }
    }
    if (confirmingClear) {
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            title = { Text("清空桌面日志？") },
            text = { Text("只清空当前 desktop.log，不影响已安装插件和本地数据。") },
            dismissButton = { DesktopGhostButton("取消", onClick = { confirmingClear = false }) },
            confirmButton = {
                DesktopPrimaryButton("清空", onClick = {
                    confirmingClear = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { logger?.clearDiagnosticLog() }.isSuccess }
                        status = if (ok) "日志已清空" else "清空失败"
                        tick++
                    }
                })
            },
        )
    }
}
