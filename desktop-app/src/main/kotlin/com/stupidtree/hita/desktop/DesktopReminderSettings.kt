package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopReminderSilence
import java.time.LocalTime

internal enum class DesktopSettingsSection(val title: String) {
    GENERAL("常规与自启"),
    ACCOUNT("账号与协议"),
    SHORTCUTS("快捷键"),
    ABOUT("关于与诊断"),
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
    reminderSilence: DesktopReminderSilence = DesktopReminderSilence(),
    onReminderSilenceChanged: (DesktopReminderSilence) -> Unit = {},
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
    pluginsDirPath: String? = null,
    hasSharedCasProfile: Boolean = false,
    onClearSharedCasProfile: () -> Unit = {},
    writeConsentAccepted: Boolean = false,
    writeConsentVersion: Int = DesktopWriteConsentService.DEFAULT_CONSENT_VERSION,
    writeConsentSummary: String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
    onAcceptWriteConsent: () -> Unit = {},
    onRevokeWriteConsent: () -> Unit = {},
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
        title = { Text("桌面设置", fontWeight = FontWeight.Bold) },
        text = {
            DesktopSettingsContent(
                trayAvailable = trayAvailable,
                closeToTray = closeToTray,
                reminderEnabled = reminderEnabled,
                reminderLeadMinutes = reminderLeadMinutes,
                onCloseToTrayChanged = onCloseToTrayChanged,
                onReminderEnabledChanged = onReminderEnabledChanged,
                onReminderLeadChanged = onReminderLeadChanged,
                reminderSilence = reminderSilence,
                onReminderSilenceChanged = onReminderSilenceChanged,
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
                pluginsDirPath = pluginsDirPath,
                hasSharedCasProfile = hasSharedCasProfile,
                onClearSharedCasProfile = onClearSharedCasProfile,
                writeConsentAccepted = writeConsentAccepted,
                writeConsentVersion = writeConsentVersion,
                writeConsentSummary = writeConsentSummary,
                onAcceptWriteConsent = onAcceptWriteConsent,
                onRevokeWriteConsent = onRevokeWriteConsent,
                modifier = Modifier.widthIn(min = 460.dp, max = 580.dp),
            )
        },
        confirmButton = {
            DesktopPrimaryButton(
                text = "完成",
                onClick = {
                    onShortcutRecordingChanged(false)
                    onDismiss()
                },
            )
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
    reminderSilence: DesktopReminderSilence = DesktopReminderSilence(),
    onReminderSilenceChanged: (DesktopReminderSilence) -> Unit = {},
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
    pluginsDirPath: String? = null,
    hasSharedCasProfile: Boolean = false,
    onClearSharedCasProfile: () -> Unit = {},
    writeConsentAccepted: Boolean = false,
    writeConsentVersion: Int = DesktopWriteConsentService.DEFAULT_CONSENT_VERSION,
    writeConsentSummary: String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH,
    onAcceptWriteConsent: () -> Unit = {},
    onRevokeWriteConsent: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    var selectedSection by remember(initialSection) { mutableStateOf(initialSection) }
    var leadMenu by remember { mutableStateOf(false) }
    var recordingAction by remember { mutableStateOf<TimetableShortcutAction?>(null) }
    var shortcutFeedback by remember { mutableStateOf<String?>(null) }
    var shortcutFeedbackIsError by remember { mutableStateOf(false) }
    var accountFeedback by remember { mutableStateOf<String?>(null) }
    val recorderFocusRequester = remember { FocusRequester() }

    LaunchedEffect(recordingAction, selectedSection) {
        val active = selectedSection == DesktopSettingsSection.SHORTCUTS && recordingAction != null
        onShortcutRecordingChanged(active)
        if (active) {
            runCatching { recorderFocusRequester.requestFocus() }
        }
    }

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = palette.primary,
        checkedTrackColor = palette.primary.copy(alpha = 0.45f),
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DesktopSegmentedControl(
            items = DesktopSettingsSection.entries.map { it to it.title },
            selected = selectedSection,
            onSelect = { section ->
                selectedSection = section
                if (section != DesktopSettingsSection.SHORTCUTS) {
                    recordingAction = null
                }
            },
        )

        when (selectedSection) {
            DesktopSettingsSection.GENERAL -> {
                Column(
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopDialogCardRow(
                        title = "窗口始终置顶（Always-on-Top）",
                        subtitle = if (alwaysOnTop) "主窗口或今日小窗将保持悬浮在其他窗口之上" else "开启后窗口保持置顶（无系统托盘环境也可使用）",
                    ) {
                        Switch(
                            checked = alwaysOnTop,
                            onCheckedChange = onAlwaysOnTopChanged,
                            colors = switchColors,
                            modifier = Modifier.semantics { contentDescription = "窗口始终置顶" },
                        )
                    }

                    DesktopDialogCardRow(
                        title = "开机自动启动",
                        subtitle = autostartStatusHint ?: if (!autostartSupported) {
                            "当前环境未检测到已打包可执行程序，打包安装后可开启"
                        } else if (autostartEnabled) {
                            "已开启当前用户登录自启（无需管理员权限）"
                        } else {
                            "开启后随当前用户登录自动启动，方便接收托盘上课提醒"
                        },
                    ) {
                        Switch(
                            checked = autostartEnabled,
                            onCheckedChange = onAutostartChanged,
                            enabled = autostartSupported && !autostartBusy,
                            colors = switchColors,
                            modifier = Modifier.semantics { contentDescription = "开机自动启动" },
                        )
                    }

                    DesktopDialogCardRow(
                        title = "关闭窗口时驻留托盘",
                        subtitle = if (!trayAvailable) "当前环境无可用托盘，关闭时直接退出" else if (closeToTray) "关闭窗口后继续运行，可从托盘退出" else "关闭窗口时直接退出",
                    ) {
                        Switch(
                            checked = closeToTray,
                            onCheckedChange = onCloseToTrayChanged,
                            enabled = trayAvailable,
                            colors = switchColors,
                            modifier = Modifier.semantics { contentDescription = "关闭窗口时驻留托盘" },
                        )
                    }

                    DesktopDialogCardRow(
                        title = "上课提醒",
                        subtitle = if (trayAvailable) "课前通过系统托盘弹出通知" else "需系统托盘支持",
                    ) {
                        Switch(
                            checked = reminderEnabled,
                            onCheckedChange = onReminderEnabledChanged,
                            enabled = trayAvailable,
                            colors = switchColors,
                            modifier = Modifier.semantics { contentDescription = "上课提醒" },
                        )
                    }

                    DesktopDialogCardRow(
                        title = "提醒提前量",
                        subtitle = "开课前触发通知的提前分钟数",
                    ) {
                        Box {
                            DesktopSecondaryButton(
                                text = "提前 $reminderLeadMinutes 分钟",
                                enabled = trayAvailable && reminderEnabled,
                                onClick = { leadMenu = true },
                            )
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
                    DesktopQuietHoursSettings(
                        silence = reminderSilence,
                        onChange = onReminderSilenceChanged,
                        switchColors = switchColors,
                    )
                }
            }

            DesktopSettingsSection.ACCOUNT -> {
                Column(
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "账号与写操作风险协议",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )

                    accountFeedback?.let { msg ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.primarySoft, RoundedCornerShape(8.dp))
                                .border(0.75.dp, palette.primaryBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(msg, fontSize = 12.sp, color = palette.primary)
                        }
                    }

                    DesktopDialogCardRow(
                        title = "全局共享 CAS 登录态",
                        subtitle = if (hasSharedCasProfile) {
                            "已保存隔离浏览器配置，校内插件可免重复登录静默换票"
                        } else {
                            "当前尚未保存共享 CAS 登录态（首次任一插件登录后自动启用）"
                        },
                    ) {
                        DesktopSecondaryButton(
                            text = "清除共享会话",
                            enabled = hasSharedCasProfile,
                            accent = palette.danger,
                            onClick = {
                                onClearSharedCasProfile()
                                accountFeedback = "已清除全局共享 CAS 登录会话"
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }

                    DesktopDialogCardRow(
                        title = "写操作风险协议",
                        subtitle = if (writeConsentAccepted) {
                            "已同意协议 v$writeConsentVersion，可随时撤销并改用原网页办理"
                        } else {
                            "尚未同意写操作风险协议（执行评教、选课、预约等写操作前需先同意）"
                        },
                    ) {
                        if (writeConsentAccepted) {
                            DesktopSecondaryButton(
                                text = "撤销同意",
                                accent = palette.danger,
                                onClick = {
                                    onRevokeWriteConsent()
                                    accountFeedback = "已撤销写操作风险协议确认"
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            )
                        } else {
                            DesktopPrimaryButton(
                                text = "阅读并同意",
                                onClick = {
                                    onAcceptWriteConsent()
                                    accountFeedback = "已同意写操作风险协议 v$writeConsentVersion"
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.subtleSurface.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "风险与合规声明",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary,
                        )
                        Text(
                            text = writeConsentSummary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = palette.textPrimary,
                        )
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
                            text = "点击按键开始录制，自动拦截冲突组合键",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        DesktopSecondaryButton(
                            text = "恢复默认",
                            enabled = shortcutBindings.isCustomized,
                            onClick = {
                                recordingAction = null
                                onShortcutBindingsChanged(shortcutBindings.resetToDefault())
                                shortcutFeedback = "已恢复全部默认快捷键"
                                shortcutFeedbackIsError = false
                            },
                        )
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
                                .background(palette.primarySoft, RoundedCornerShape(10.dp))
                                .border(1.dp, palette.primaryBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "正在录制「${activeRecording.displayName}」：请按下新的组合键（Esc 取消）",
                                fontSize = 12.sp,
                                color = palette.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            DesktopGhostButton(text = "取消", onClick = { recordingAction = null })
                        }
                    }

                    shortcutFeedback?.let { msg ->
                        val bg = if (shortcutFeedbackIsError) palette.dangerSoft else palette.primarySoft
                        val fg = if (shortcutFeedbackIsError) palette.danger else palette.primary
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg, RoundedCornerShape(8.dp))
                                .border(0.75.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(msg, fontSize = 12.sp, color = fg)
                        }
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
                            DesktopDialogCardRow(
                                title = action.displayName + if (isModified) "（已自定义）" else "",
                                subtitle = if (action.isGlobal) "全局生效" else "课表页生效",
                            ) {
                                Box(
                                    modifier = Modifier,
                                ) {
                                    if (isRecording) {
                                        DesktopPrimaryButton(
                                            text = "请按键…",
                                            onClick = {
                                                recordingAction = null
                                                shortcutFeedback = null
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    } else {
                                        DesktopSecondaryButton(
                                            text = current.displayLabel(),
                                            onClick = {
                                                recordingAction = action
                                                shortcutFeedback = null
                                                shortcutFeedbackIsError = false
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DesktopSettingsSection.ABOUT -> {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DiagnosticRow("应用版本", "$APP_NAME v${BuildInfo.version}")
                    DiagnosticRow("宿主插件契约", "Desktop API v$DESKTOP_API_VERSION")
                    DiagnosticRow("JDK 运行时", "${System.getProperty("java.version")} (${System.getProperty("java.vendor")})")
                    DiagnosticRow("操作系统", "${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
                    DiagnosticRow("java.home", System.getProperty("java.home"))
                    if (!pluginsDirPath.isNullOrBlank()) {
                        DiagnosticRow("插件目录", pluginsDirPath)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    val palette = DesktopDesign.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.subtleSurface.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textSecondary,
            modifier = Modifier.widthIn(min = 84.dp),
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            color = palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}


@Composable
private fun DesktopQuietHoursSettings(
    silence: DesktopReminderSilence,
    onChange: (DesktopReminderSilence) -> Unit,
    switchColors: androidx.compose.material.SwitchColors,
) {
    var startText by remember(silence.start) {
        mutableStateOf(silence.start?.let(DesktopReminderSilence::formatTime) ?: "22:30")
    }
    var endText by remember(silence.end) {
        mutableStateOf(silence.end?.let(DesktopReminderSilence::formatTime) ?: "07:30")
    }
    val start = DesktopReminderSilence.parseTime(startText)
    val end = DesktopReminderSilence.parseTime(endText)
    val valid = start != null && end != null && start != end
    val edited = start != silence.start || end != silence.end

    DesktopDialogCardRow(title = "免打扰时段", subtitle = "按本地时间静音，支持跨午夜，不影响托盘倒计时") {
        Switch(
            checked = silence.hasQuietHours,
            onCheckedChange = { enable ->
                val range = if (valid) start to end else LocalTime.of(22, 30) to LocalTime.of(7, 30)
                onChange(silence.copy(start = if (enable) range.first else null, end = if (enable) range.second else null))
            },
            colors = switchColors,
            modifier = Modifier.semantics { contentDescription = "免打扰时段" },
        )
    }
    if (silence.hasQuietHours) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            DesktopTextField(
                value = startText,
                onValueChange = { startText = it.take(5) },
                label = "开始 (HH:mm)",
                placeholder = "22:30",
                isError = start == null || start == end,
                height = 34.dp,
                textStyleExtra = TabularNumeralStyle,
                modifier = Modifier.weight(1f),
            )
            DesktopTextField(
                value = endText,
                onValueChange = { endText = it.take(5) },
                label = "结束 (HH:mm)",
                placeholder = "07:30",
                isError = end == null || start == end,
                height = 34.dp,
                textStyleExtra = TabularNumeralStyle,
                modifier = Modifier.weight(1f),
            )
            DesktopSecondaryButton(
                text = "应用",
                enabled = valid && edited,
                onClick = { if (valid) onChange(silence.copy(start = start, end = end)) },
            )
        }
        if (!valid) {
            Text(
                text = "请输入不同的开始和结束时间，例如 22:30 到 07:30",
                color = MaterialTheme.colors.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        } else if (edited) {
            Text(
                text = "点击「应用」保存时段",
                color = DesktopDesign.palette.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
    DesktopDialogCardRow(title = "周末静音", subtitle = "周六和周日不弹出上课提醒") {
        Switch(
            checked = silence.muteWeekends,
            onCheckedChange = { onChange(silence.copy(muteWeekends = it)) },
            colors = switchColors,
            modifier = Modifier.semantics { contentDescription = "周末静音" },
        )
    }
}
