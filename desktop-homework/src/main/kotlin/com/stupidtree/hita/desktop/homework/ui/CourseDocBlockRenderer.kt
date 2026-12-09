package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.homework.model.CourseDocBlock
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun RenderCourseDocBlock(
    courseId: String,
    docId: String,
    block: CourseDocBlock,
    uiState: HomeworkUiState,
    lastCopiedCode: String?,
    onDownloadAsset: (HomeworkAttachment) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    val t = pluginUiTokens()
    when (block) {
        is CourseDocBlock.Heading -> {
            val (size, lineH, weight) = when (block.level) {
                1 -> Triple(20.sp, 28.sp, FontWeight.Bold)
                2 -> Triple(18.sp, 26.sp, FontWeight.SemiBold)
                3 -> Triple(16.sp, 24.sp, FontWeight.SemiBold)
                else -> Triple(14.5.sp, 22.sp, FontWeight.SemiBold)
            }
            Column(
                modifier = Modifier.padding(top = if (block.level <= 2) 6.dp else 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = block.text,
                    fontSize = size,
                    lineHeight = lineH,
                    fontWeight = weight,
                    letterSpacing = if (block.level <= 2) (-0.2).sp else 0.sp,
                    color = t.textPrimary,
                )
                if (block.level <= 2) {
                    Divider(color = t.border.copy(alpha = 0.7f))
                }
            }
        }
        is CourseDocBlock.Paragraph -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (block.text.isNotBlank()) {
                    Text(
                        text = block.text,
                        fontSize = 15.sp,
                        lineHeight = 26.sp,
                        letterSpacing = 0.1.sp,
                        color = t.textPrimary,
                    )
                }
                if (block.links.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (link in block.links) {
                            PluginFilterChip(
                                text = "链接：${link.label}",
                                selected = false,
                                onClick = { onOpenInBrowser(link.href) },
                            )
                        }
                    }
                }
            }
        }
        is CourseDocBlock.BulletList -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in block.items) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("•", fontSize = 15.sp, lineHeight = 26.sp, color = t.primary, fontWeight = FontWeight.Bold)
                        Text(
                            text = item,
                            fontSize = 15.sp,
                            lineHeight = 26.sp,
                            letterSpacing = 0.1.sp,
                            color = t.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        is CourseDocBlock.OrderedList -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                block.items.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${block.start + idx}.",
                            style = tnumTextStyle(
                                fontSize = 15.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = t.primary,
                            ),
                        )
                        Text(
                            text = item,
                            fontSize = 15.sp,
                            lineHeight = 26.sp,
                            letterSpacing = 0.1.sp,
                            color = t.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        is CourseDocBlock.TaskList -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (task in block.items) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 5.dp)
                                .size(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (task.checked) t.successDot else t.card, RoundedCornerShape(4.dp))
                                .then(
                                    if (task.checked) Modifier else Modifier.border(1.5.dp, t.borderStrong, RoundedCornerShape(4.dp)),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (task.checked) {
                                Text("✓", fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                        Text(
                            text = task.text,
                            fontSize = 15.sp,
                            lineHeight = 26.sp,
                            letterSpacing = 0.1.sp,
                            color = if (task.checked) t.textSecondary else t.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        is CourseDocBlock.CodeBlock -> {
            val isCopied = lastCopiedCode == block.code
            val shape = RoundedCornerShape(8.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(t.subtleSurface, shape)
                    .border(1.dp, t.border, shape),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .background(t.hoverSurface)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = block.language?.takeIf { it.isNotBlank() } ?: "code",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = t.textSecondary,
                    )
                    Text(
                        text = if (isCopied) "已复制 ✓" else "复制代码",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isCopied) t.successText else t.primary,
                        modifier = Modifier.clickable { onCopyCode(block.code) },
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    Text(
                        text = block.code,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = t.textPrimary,
                    )
                }
            }
        }
        is CourseDocBlock.Blockquote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .background(t.subtleSurface, RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(t.primary.copy(alpha = 0.65f), RoundedCornerShape(999.dp)),
                )
                Text(
                    text = block.text,
                    fontSize = 15.sp,
                    lineHeight = 25.sp,
                    color = t.textSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        is CourseDocBlock.Callout -> {
            val (bg, fg) = when (block.kind.lowercase()) {
                "warning" -> t.warningBg to t.warningText
                "danger" -> t.dangerBg to t.dangerText
                "tip" -> t.successBg to t.successText
                else -> t.infoBg to t.infoText
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bg, RoundedCornerShape(8.dp))
                    .border(1.dp, fg.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                block.title?.let { Text(text = it, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = fg) }
                if (block.text.isNotBlank()) {
                    Text(text = block.text, fontSize = 14.sp, lineHeight = 23.sp, color = t.textPrimary)
                }
            }
        }
        is CourseDocBlock.Formula -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(6.dp))
                    .border(1.dp, t.border, RoundedCornerShape(6.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = block.latex,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = t.textPrimary,
                )
            }
        }
        is CourseDocBlock.Table -> CourseDocTableBlock(headers = block.headers, rows = block.rows)
        is CourseDocBlock.AttachmentCard -> {
            val dlKey = HomeworkController.docDownloadKey(courseId, docId, block.attachment)
            DocAttachmentRow(
                attachment = block.attachment,
                dlState = uiState.downloadStates[dlKey],
                onDownload = { onDownloadAsset(block.attachment) },
            )
        }
        is CourseDocBlock.ImageNote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "[图片] ${block.alt ?: block.attachment?.name ?: "文档插图"}",
                    fontSize = 12.sp,
                    color = t.textSecondary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                block.attachment?.let { att ->
                    PluginButton(
                        text = "下载图片",
                        onClick = { onDownloadAsset(att) },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 30.dp,
                    )
                }
            }
        }
        CourseDocBlock.HorizontalRule -> Divider(color = t.border)
    }
}

@Composable
private fun CourseDocTableBlock(
    headers: List<String>,
    rows: List<List<String>>,
) {
    val t = pluginUiTokens()
    val columnCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (columnCount == 0) return

    val columnWidths: List<Dp> = remember(headers, rows, columnCount) {
        (0 until columnCount).map { col ->
            var maxUnits = 0
            headers.getOrNull(col)?.let { maxUnits = maxOf(maxUnits, estimateTextUnits(it)) }
            for (row in rows) {
                row.getOrNull(col)?.let { maxUnits = maxOf(maxUnits, estimateTextUnits(it)) }
            }
            (maxUnits * 7.5f + 24f).dp.coerceIn(110.dp, 280.dp)
        }
    }
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, t.border, shape)
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            if (headers.isNotEmpty()) {
                Row(
                    modifier = Modifier.background(t.subtleSurface).padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (col in 0 until columnCount) {
                        Text(
                            text = headers.getOrNull(col).orEmpty(),
                            style = tnumTextStyle(
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = t.textPrimary,
                            ),
                            modifier = Modifier.width(columnWidths[col]).widthIn(min = 110.dp, max = 280.dp),
                        )
                    }
                }
                Divider(color = t.border)
            }
            rows.forEachIndexed { idx, row ->
                val rowBg = if (idx % 2 == 1) t.subtleSurface.copy(alpha = 0.55f) else t.card
                Row(
                    modifier = Modifier.background(rowBg).padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (col in 0 until columnCount) {
                        Text(
                            text = row.getOrNull(col).orEmpty(),
                            style = tnumTextStyle(fontSize = 13.sp, lineHeight = 19.sp, color = t.textPrimary),
                            modifier = Modifier.width(columnWidths[col]).widthIn(min = 110.dp, max = 280.dp),
                        )
                    }
                }
                if (idx < rows.lastIndex) {
                    Divider(color = t.border.copy(alpha = 0.7f))
                }
            }
        }
    }
}

private fun estimateTextUnits(text: String): Int {
    var units = 0
    for (ch in text) {
        units += if (ch.code > 0x7F) 2 else 1
    }
    return units
}
