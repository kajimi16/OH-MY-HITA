package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.AttachmentDownloadState
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCalloutBanner
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun CompactHomeworkRowCard(
    item: HomeworkItem,
    selected: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val accentBar = statusAccentBarFor(item, nowMillis, t)
    val tone = statusBadgeToneFor(item, nowMillis)
    val statusLabel = item.displayStatusLabel(nowMillis)
    val isUrgentSoon = item.isPendingUpcoming(nowMillis) &&
        item.dueAtMillis != null &&
        item.dueAtMillis - nowMillis <= TWENTY_FOUR_HOURS_MILLIS

    val bg = when {
        selected -> t.selectedSurface
        hovered -> t.hoverSurface.copy(alpha = 0.65f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(40.dp)
                .background(if (selected) accentBar else accentBar.copy(alpha = 0.68f), RoundedCornerShape(999.dp)),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.title,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isUrgentSoon) {
                    PluginBadge(text = "24h 内", tone = PluginBadgeTone.URGENT, tabular = true)
                }
                PluginBadge(text = statusLabel, tone = tone)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.courseTitle,
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = t.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.attachments.isNotEmpty()) {
                    Text(
                        text = "${item.attachments.size} 附件",
                        style = tnumTextStyle(
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = t.primary,
                        ),
                    )
                }
                Text(
                    text = item.platform.displayName,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = t.textMuted,
                )
            }
            val timelineColor = when {
                item.isOverdueUnsubmitted(nowMillis) -> t.dangerText
                isUrgentSoon -> t.urgentText
                else -> t.textMuted
            }
            Text(
                text = compactTimelineText(item, nowMillis),
                style = tnumTextStyle(fontSize = 11.sp, lineHeight = 15.sp, color = timelineColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun HomeworkDetailPane(
    item: HomeworkItem,
    uiState: HomeworkUiState,
    nowMillis: Long,
    modifier: Modifier,
    onDownloadAttachment: (HomeworkAttachment) -> Unit,
    onOpenSubmit: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
) {
    val t = pluginUiTokens()
    val tone = statusBadgeToneFor(item, nowMillis)
    val statusLabel = item.displayStatusLabel(nowMillis)
    val statusDescription = detailedStatusSummary(item, nowMillis)
    val statusInk = when (tone) {
        PluginBadgeTone.SUCCESS -> t.successText
        PluginBadgeTone.WARNING -> t.warningText
        PluginBadgeTone.URGENT -> t.urgentText
        PluginBadgeTone.DANGER -> t.dangerText
        PluginBadgeTone.INFO -> t.infoText
        PluginBadgeTone.NEUTRAL -> t.textSecondary
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PluginBadge(text = item.platform.displayName, tone = PluginBadgeTone.INFO)
                PluginBadge(text = statusLabel, tone = tone, showDot = true)
                item.submissionId?.let { subId ->
                    PluginBadge(text = "提交 #$subId", tone = PluginBadgeTone.NEUTRAL, tabular = true)
                }
            }
            Text(
                text = item.title,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp,
                color = t.textPrimary,
            )
            Text(text = item.courseTitle, fontSize = 13.sp, lineHeight = 18.sp, color = t.textSecondary)
        }

        PluginCalloutBanner(text = statusDescription, tone = tone)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "截止时间",
                    value = item.dueAtMillis?.let(::formatDateTime) ?: "未设置截止时间",
                )
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "当前状态",
                    value = statusLabel,
                    valueColor = statusInk,
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "提交时间",
                    value = item.submittedAtMillis?.let(::formatDateTime)
                        ?: if (item.submitted) "服务端未返回提交时间" else "尚未提交",
                )
                MetadataTile(
                    modifier = Modifier.weight(1f),
                    label = "所属平台与编号",
                    value = "${item.platform.displayName} · 作业 #${item.id}",
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = "作业与实验说明", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.textSecondary)
            Text(
                text = item.description?.takeIf { it.isNotBlank() } ?: "平台未填写文字说明。",
                fontSize = 14.sp,
                lineHeight = 23.sp,
                color = if (item.description.isNullOrBlank()) t.textMuted else t.textPrimary,
            )
        }

        if (item.attachments.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "附件与实验资料（${item.attachments.size}）",
                    style = tnumTextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.textSecondary),
                )
                for (att in item.attachments) {
                    val dlKey = HomeworkController.downloadKey(item, att)
                    AttachmentDownloadRow(
                        attachment = att,
                        dlState = uiState.downloadStates[dlKey],
                        onDownload = { onDownloadAttachment(att) },
                    )
                }
            }
        }

        Divider(color = t.border)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (item.canSubmit) {
                PluginButton(
                    text = if (item.submitted) "重新提交实验报告" else "提交实验报告",
                    onClick = onOpenSubmit,
                    variant = PluginButtonVariant.PRIMARY,
                    height = 32.dp,
                )
            } else {
                Text(text = "该作业当前已关闭提交通道", fontSize = 12.sp, color = t.textMuted)
            }
            Spacer(Modifier.weight(1f))
            item.webUrl?.let { url ->
                PluginButton(
                    text = "在浏览器打开",
                    onClick = { onOpenInBrowser(url) },
                    variant = PluginButtonVariant.OUTLINE,
                    height = 32.dp,
                )
            }
        }
    }
}

@Composable
private fun AttachmentDownloadRow(
    attachment: HomeworkAttachment,
    dlState: AttachmentDownloadState?,
    onDownload: () -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val sizeLabel = attachment.sizeBytes?.let { " (${SafeFileSupport.formatByteSize(it)})" } ?: ""
            Text(
                text = "${attachment.name}$sizeLabel",
                style = tnumTextStyle(
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.textPrimary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when (dlState) {
                is AttachmentDownloadState.Downloading -> {
                    val progressText = if (dlState.totalBytes != null && dlState.totalBytes > 0L) {
                        val pct = (dlState.downloadedBytes * 100 / dlState.totalBytes).coerceIn(0, 100)
                        "下载中 $pct%（${SafeFileSupport.formatByteSize(dlState.downloadedBytes)}）"
                    } else {
                        "下载中 ${SafeFileSupport.formatByteSize(dlState.downloadedBytes)}"
                    }
                    Text(text = progressText, style = tnumTextStyle(fontSize = 11.sp, color = t.primary))
                }
                is AttachmentDownloadState.Saved -> {
                    Text(
                        text = "已保存：${dlState.savedPath}",
                        fontSize = 11.sp,
                        color = t.successText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                is AttachmentDownloadState.Failed -> {
                    Text(
                        text = dlState.message,
                        fontSize = 11.sp,
                        color = t.dangerText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                null -> Unit
            }
        }
        PluginButton(
            text = if (dlState is AttachmentDownloadState.Failed) "重试下载" else "下载附件",
            onClick = onDownload,
            variant = PluginButtonVariant.OUTLINE,
            enabled = dlState !is AttachmentDownloadState.Downloading,
            height = 30.dp,
        )
    }
}

@Composable
private fun MetadataTile(
    modifier: Modifier,
    label: String,
    value: String,
    valueColor: Color = pluginUiTokens().textPrimary,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text = label, fontSize = 11.sp, lineHeight = 15.sp, color = t.textMuted)
        Text(
            text = value,
            style = tnumTextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
