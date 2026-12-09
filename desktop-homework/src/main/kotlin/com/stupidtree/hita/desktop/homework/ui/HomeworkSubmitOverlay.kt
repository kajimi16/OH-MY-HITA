package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.SubmitErrorInfo
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCalloutBanner
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import javax.swing.JFileChooser

@Composable
internal fun SubmitReportOverlay(
    item: HomeworkItem,
    selectedFile: File?,
    validationError: String?,
    note: String,
    submitting: Boolean,
    receipt: SubmissionReceipt?,
    submitError: SubmitErrorInfo?,
    onNoteChanged: (String) -> Unit,
    onPickFile: () -> Unit,
    onConfirmSubmit: () -> Unit,
    onReauthRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = pluginUiTokens()
    val now = System.currentTimeMillis()
    val deadlineWarning = item.dueAtMillis?.let { due ->
        when {
            due < now -> "注意：该作业已超过截止时间（${formatDateTime(due)}），提交后将记为「逾期已提交」或可能被服务端拒绝。"
            due - now <= TWENTY_FOUR_HOURS_MILLIS -> "提醒：距截止时间不足 24 小时（${formatDateTime(due)}），请核对文件后尽快提交。"
            else -> null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(enabled = !submitting, onClick = onDismiss)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .background(t.elevated, RoundedCornerShape(12.dp))
                .border(1.dp, t.border, RoundedCornerShape(12.dp))
                .clickable(enabled = false, onClick = {})
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "提交实验报告确认",
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("目标平台：${item.platform.displayName}", fontSize = 13.sp, color = t.textPrimary)
                Text("所属课程：${item.courseTitle}", fontSize = 13.sp, color = t.textPrimary)
                Text("目标作业：${item.title}", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                Text(
                    text = "截止时间：${item.dueAtMillis?.let(::formatDateTime) ?: "未设置"}",
                    style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                )
            }

            if (deadlineWarning != null) {
                val overdue = (item.dueAtMillis ?: Long.MAX_VALUE) < now
                PluginCalloutBanner(
                    text = deadlineWarning,
                    tone = if (overdue) PluginBadgeTone.DANGER else PluginBadgeTone.URGENT,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PluginButton(
                    text = if (selectedFile == null) "选择本地文件" else "重新选择文件",
                    onClick = onPickFile,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !submitting,
                    height = 32.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (selectedFile != null) {
                        Text(
                            text = "${selectedFile.name}（${SafeFileSupport.formatByteSize(selectedFile.length())}）",
                            style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = selectedFile.absolutePath,
                            fontSize = 11.sp,
                            color = t.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = "支持 PDF、Markdown、ZIP / TAR.GZ 等实验报告与归档文件（单文件上限 50 MB）",
                            style = tnumTextStyle(fontSize = 12.sp, color = t.textMuted),
                        )
                    }
                }
            }

            if (!validationError.isNullOrBlank()) {
                Text(validationError, fontSize = 12.sp, color = t.dangerText)
            }

            PluginTextField(
                value = note,
                onValueChange = onNoteChanged,
                label = "提交备注（可选）",
                placeholder = "可填写本次实验报告补充说明",
                enabled = !submitting,
                height = 36.dp,
                visualTransformation = VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(),
            )

            PluginAsyncProgressLine(busy = submitting)
            if (submitting) {
                Text("正在上传提交实验报告，请稍候…", fontSize = 12.sp, color = t.textSecondary)
            }

            if (receipt != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.successBg, RoundedCornerShape(8.dp))
                        .border(1.dp, t.successText.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("提交成功回执", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.successText)
                    Text("提交编号：#${receipt.submissionId}", style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary))
                    Text("服务端时间：${formatDateTime(receipt.submittedAtMillis)}", style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary))
                    Text("提交状态：${receipt.status}", fontSize = 12.sp, color = t.textPrimary)
                    Text(
                        text = "文件：${receipt.fileName}（${SafeFileSupport.formatByteSize(receipt.fileSizeBytes)}）",
                        style = tnumTextStyle(fontSize = 11.sp, color = t.textSecondary),
                    )
                    receipt.message?.let { Text("说明：$it", fontSize = 11.sp, color = t.textSecondary) }
                }
            }

            if (submitError != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.dangerBg, RoundedCornerShape(8.dp))
                        .border(1.dp, t.dangerText.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("提交失败：${submitError.message}", fontSize = 12.sp, color = t.dangerText)
                    if (submitError.requiresReauth) {
                        PluginButton(
                            text = "前往重新连接 ${item.platform.displayName}",
                            onClick = onReauthRequested,
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            height = 30.dp,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginButton(
                    text = if (receipt != null) "完成" else "取消",
                    onClick = onDismiss,
                    variant = PluginButtonVariant.GHOST,
                    enabled = !submitting,
                    height = 32.dp,
                )
                Spacer(Modifier.width(8.dp))
                PluginButton(
                    text = if (submitError != null) "重试提交" else "确认提交实验报告",
                    onClick = onConfirmSubmit,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !submitting && selectedFile != null && validationError == null,
                    height = 32.dp,
                )
            }
        }
    }
}

internal fun chooseUploadFile(title: String): File? = runCatching {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isVisible = true
    val dir = dialog.directory ?: return@runCatching null
    val name = dialog.file ?: return@runCatching null
    File(dir, name)
}.getOrNull()

internal fun chooseSaveDirectory(title: String): File? = runCatching {
    val chooser = JFileChooser().apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile
    } else {
        null
    }
}.getOrNull()

internal fun openExternalBrowser(url: String): String = runCatching {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI(url))
        "已在系统浏览器打开 $url"
    } else {
        "当前桌面环境不支持自动打开浏览器，请手动访问：$url"
    }
}.getOrElse {
    "无法自动拉起浏览器，请手动访问：$url"
}
