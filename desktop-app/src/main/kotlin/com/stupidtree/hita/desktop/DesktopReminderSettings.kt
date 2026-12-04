package com.stupidtree.hita.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.data.DesktopConfig

@Composable
internal fun DesktopReminderSettings(
    trayAvailable: Boolean,
    closeToTray: Boolean,
    reminderEnabled: Boolean,
    reminderLeadMinutes: Int,
    onCloseToTrayChanged: (Boolean) -> Unit,
    onReminderEnabledChanged: (Boolean) -> Unit,
    onReminderLeadChanged: (Int) -> Unit,
    alwaysOnTop: Boolean = false,
    onAlwaysOnTopChanged: (Boolean) -> Unit = {},
    onDismiss: () -> Unit,
) {
    var leadMenu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("桌面设置") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("窗口始终置顶（Always-on-Top）")
                        Text(
                            if (alwaysOnTop) "主窗口或今日小窗将保持悬浮在其他窗口之上"
                            else "开启后窗口保持置顶（无系统托盘环境也可使用）",
                            style = MaterialTheme.typography.caption,
                        )
                    }
                    Switch(
                        checked = alwaysOnTop,
                        onCheckedChange = onAlwaysOnTopChanged,
                        modifier = Modifier.semantics { contentDescription = "窗口始终置顶" },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("关闭窗口时驻留托盘")
                        Text(
                            if (!trayAvailable) "当前环境无可用托盘，关闭时直接退出"
                            else if (closeToTray) "关闭窗口后继续运行，可从托盘退出"
                            else "关闭窗口时直接退出",
                            style = MaterialTheme.typography.caption,
                        )
                    }
                    Switch(
                        checked = closeToTray,
                        onCheckedChange = onCloseToTrayChanged,
                        enabled = trayAvailable,
                        modifier = Modifier.semantics { contentDescription = "关闭窗口时驻留托盘" },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("上课提醒", Modifier.weight(1f))
                    Switch(
                        checked = reminderEnabled,
                        onCheckedChange = onReminderEnabledChanged,
                        enabled = trayAvailable,
                        modifier = Modifier.semantics { contentDescription = "上课提醒" },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("提醒提前量", Modifier.weight(1f))
                    Box {
                        OutlinedButton(
                            onClick = { leadMenu = true },
                            enabled = trayAvailable && reminderEnabled,
                        ) { Text("提前 $reminderLeadMinutes 分钟") }
                        DropdownMenu(expanded = leadMenu, onDismissRequest = { leadMenu = false }) {
                            DesktopConfig.REMINDER_LEAD_OPTIONS.forEach { minutes ->
                                DropdownMenuItem(onClick = {
                                    leadMenu = false
                                    onReminderLeadChanged(minutes)
                                }) { Text("$minutes 分钟") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}
