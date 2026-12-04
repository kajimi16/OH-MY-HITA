package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Divider
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Switch
import androidx.compose.material.Tab
import androidx.compose.material.TabRow
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.data.DesktopConfig

internal enum class DesktopSettingsSection(val title: String) {
    GENERAL("常规与自启"),
    SHORTCUTS("快捷键"),
}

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
    autostartSupported: Boolean = false,
    autostartEnabled: Boolean = false,
    autostartStatusHint: String? = null,
    autostartBusy: Boolean = false,
    onAutostartChanged: (Boolean) -> Unit = {},
    shortcutBindings: DesktopShortcutBindings = DesktopShortcutBindings.DEFAULT,
    onShortcutBindingsChanged: (DesktopShortcutBindings) -> Unit = {},
    onShortcutRecordingChanged: (Boolean) -> Unit = {},
    initialSection: DesktopSettingsSection = DesktopSettingsSection.GENERAL,
    onDismiss: () -> Unit,
) {
    DisposableEffect(Unit) {
        onDispose { onShortcutRecordingChanged(false) }
    }
    AlertDialog(
        onDismissRequest = {
            onShortcutRecordingChanged(false)
            onDismiss()
        },
        title = { Text("桌面设置") },
        text = {
            DesktopSettingsContent(
                trayAvailable = trayAvailable,
                closeToTray = closeToTray,
                reminderEnabled = reminderEnabled,
                reminderLeadMinutes = reminderLeadMinutes,
                onCloseToTrayChanged = onCloseToTrayChanged,
                onReminderEnabledChanged = onReminderEnabledChanged,
                onReminderLeadChanged = onReminderLeadChanged,
                alwaysOnTop = alwaysOnTop,
                onAlwaysOnTopChanged = onAlwaysOnTopChanged,
                autostartSupported = autostartSupported,
                autostartEnabled = autostartEnabled,
                autostartStatusHint = autostartStatusHint,
                autostartBusy = autostartBusy,
                onAutostartChanged = onAutostartChanged,
                shortcutBindings = shortcutBindings,
                onShortcutBindingsChanged = onShortcutBindingsChanged,
                onShortcutRecordingChanged = onShortcutRecordingChanged,
                initialSection = initialSection,
                modifier = Modifier.widthIn(min = 420.dp, max = 560.dp),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onShortcutRecordingChanged(false)
                    onDismiss()
                },
            ) { Text("完成") }
        },
    )
}

@Composable
internal fun DesktopSettingsContent(
    trayAvailable: Boolean,
    closeToTray: Boolean,
    reminderEnabled: Boolean,
    reminderLeadMinutes: Int,
    onCloseToTrayChanged: (Boolean) -> Unit,
    onReminderEnabledChanged: (Boolean) -> Unit,
    onReminderLeadChanged: (Int) -> Unit,
    alwaysOnTop: Boolean = false,
    onAlwaysOnTopChanged: (Boolean) -> Unit = {},
    autostartSupported: Boolean = false,
    autostartEnabled: Boolean = false,
    autostartStatusHint: String? = null,
    autostartBusy: Boolean = false,
    onAutostartChanged: (Boolean) -> Unit = {},
    shortcutBindings: DesktopShortcutBindings = DesktopShortcutBindings.DEFAULT,
    onShortcutBindingsChanged: (DesktopShortcutBindings) -> Unit = {},
    onShortcutRecordingChanged: (Boolean) -> Unit = {},
    initialSection: DesktopSettingsSection = DesktopSettingsSection.GENERAL,
    modifier: Modifier = Modifier,
) {
    var selectedSection by remember(initialSection) { mutableStateOf(initialSection) }
    var leadMenu by remember { mutableStateOf(false) }
    var recordingAction by remember { mutableStateOf<TimetableShortcutAction?>(null) }
    var shortcutFeedback by remember { mutableStateOf<String?>(null) }
    var shortcutFeedbackIsError by remember { mutableStateOf(false) }
    val recorderFocusRequester = remember { FocusRequester() }

    LaunchedEffect(recordingAction, selectedSection) {
        val active = selectedSection == DesktopSettingsSection.SHORTCUTS && recordingAction != null
        onShortcutRecordingChanged(active)
        if (active) {
            runCatching { recorderFocusRequester.requestFocus() }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TabRow(selectedTabIndex = selectedSection.ordinal) {
            DesktopSettingsSection.entries.forEach { section ->
                Tab(
                    selected = selectedSection == section,
                    onClick = {
                        selectedSection = section
                        if (section != DesktopSettingsSection.SHORTCUTS) {
                            recordingAction = null
                        }
                    },
                    text = { Text(section.title, maxLines = 1) },
                )
            }
        }

        when (selectedSection) {
            DesktopSettingsSection.GENERAL -> {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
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
                            Text("开机自动启动")
                            Text(
                                autostartStatusHint ?: if (!autostartSupported) {
                                    "当前环境未检测到已打包可执行程序，打包安装后可开启"
                                } else if (autostartEnabled) {
                                    "已开启当前用户登录自启（无需管理员权限）"
                                } else {
                                    "开启后随当前用户登录自动启动，方便接收托盘上课提醒"
                                },
                                style = MaterialTheme.typography.caption,
                            )
                        }
                        Switch(
                            checked = autostartEnabled,
                            onCheckedChange = onAutostartChanged,
                            enabled = autostartSupported && !autostartBusy,
                            modifier = Modifier.semantics { contentDescription = "开机自动启动" },
                        )
                    }
                    Divider()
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
            }

            DesktopSettingsSection.SHORTCUTS -> {
                val activeRecording = recordingAction
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "点击按键开始录制，自动拦截冲突组合键",
                            style = MaterialTheme.typography.caption,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                recordingAction = null
                                onShortcutBindingsChanged(shortcutBindings.resetToDefault())
                                shortcutFeedback = "已恢复全部默认快捷键"
                                shortcutFeedbackIsError = false
                            },
                            enabled = shortcutBindings.isCustomized,
                        ) {
                            Text("恢复默认快捷键")
                        }
                    }

                    if (activeRecording != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(recorderFocusRequester)
                                .focusable()
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    if (event.key == Key.Escape) {
                                        recordingAction = null
                                        shortcutFeedback = "已取消录制「${activeRecording.displayName}」"
                                        shortcutFeedbackIsError = false
                                        return@onPreviewKeyEvent true
                                    }
                                    if (DesktopShortcutBinding.isModifierOnlyKey(event.key)) {
                                        return@onPreviewKeyEvent true
                                    }
                                    val candidate = DesktopShortcutBinding.fromKeyStroke(
                                        key = event.key,
                                        isCtrlPressed = event.isCtrlPressed,
                                        isMetaPressed = event.isMetaPressed,
                                        isAltPressed = event.isAltPressed,
                                        isShiftPressed = event.isShiftPressed,
                                    )
                                    if (candidate == null) {
                                        shortcutFeedback = "暂不支持该按键，请改用字母、数字、方向键或 F1–F12"
                                        shortcutFeedbackIsError = true
                                        return@onPreviewKeyEvent true
                                    }
                                    when (val update = shortcutBindings.update(activeRecording, candidate)) {
                                        is ShortcutBindingUpdate.Applied -> {
                                            onShortcutBindingsChanged(update.bindings)
                                            recordingAction = null
                                            shortcutFeedback = "已将「${activeRecording.displayName}」设为 ${candidate.displayLabel()}"
                                            shortcutFeedbackIsError = false
                                        }
                                        is ShortcutBindingUpdate.Conflict -> {
                                            shortcutFeedback =
                                                "快捷键「${candidate.displayLabel()}」与「${update.conflictingAction.displayName}」冲突，请换用其他组合键"
                                            shortcutFeedbackIsError = true
                                        }
                                    }
                                    true
                                }
                                .background(MaterialTheme.colors.primary.copy(alpha = 0.10f))
                                .border(1.dp, MaterialTheme.colors.primary.copy(alpha = 0.45f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "正在录制「${activeRecording.displayName}」：请按下新的组合键（Esc 取消）",
                                style = MaterialTheme.typography.caption,
                                color = MaterialTheme.colors.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { recordingAction = null }) {
                                Text("取消")
                            }
                        }
                    }

                    shortcutFeedback?.let { msg ->
                        val feedbackColor = if (shortcutFeedbackIsError) {
                            MaterialTheme.colors.error
                        } else {
                            MaterialTheme.colors.primary
                        }
                        Text(
                            msg,
                            style = MaterialTheme.typography.caption,
                            color = feedbackColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(feedbackColor.copy(alpha = 0.08f))
                                .border(0.5.dp, feedbackColor.copy(alpha = 0.35f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TimetableShortcutAction.entries.forEach { action ->
                            val current = shortcutBindings.bindingFor(action)
                            val isRecording = activeRecording == action
                            val isModified = current != action.defaultBinding
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        action.displayName + if (isModified) "（已自定义）" else "",
                                        style = MaterialTheme.typography.body2,
                                    )
                                    Text(
                                        if (action.isGlobal) "全局生效" else "课表页生效",
                                        style = MaterialTheme.typography.caption,
                                        color = MaterialTheme.colors.onSurface.copy(alpha = 0.65f),
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        recordingAction = if (isRecording) null else action
                                        shortcutFeedback = null
                                        shortcutFeedbackIsError = false
                                    },
                                ) {
                                    Text(
                                        if (isRecording) "请按键…" else current.displayLabel(),
                                        fontWeight = if (isRecording || isModified) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
