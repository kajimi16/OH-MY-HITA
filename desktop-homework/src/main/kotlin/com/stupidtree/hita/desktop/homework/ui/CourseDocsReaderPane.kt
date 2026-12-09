package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.AttachmentDownloadState
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCalloutBanner
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun DocReaderPane(
    modifier: Modifier,
    courseId: String,
    courseTitle: String,
    selectedDocId: String?,
    nav: CourseDocNavigation?,
    detail: CourseDocDetail?,
    loading: Boolean,
    error: String?,
    uiState: HomeworkUiState,
    copiedCodeHint: String?,
    lastCopiedCode: String?,
    onRetryDetail: (String) -> Unit,
    onDownloadAsset: (docId: String, HomeworkAttachment) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onCopyCode: (String) -> Unit,
    onDismissCopiedHint: () -> Unit,
) {
    val t = pluginUiTokens()
    Column(modifier = modifier) {
        PluginAsyncProgressLine(busy = loading)
        when {
            selectedDocId == null -> {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp)) {
                    Text(
                        text = if (nav != null && nav.items.isEmpty()) {
                            "该课程「$courseTitle」当前没有已发布的文档内容。"
                        } else {
                            "请从左侧目录树中选择一篇课程文档。"
                        },
                        fontSize = 14.sp,
                        color = t.textMuted,
                    )
                }
            }
            detail == null && loading -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("正在加载课程文档正文与附件…", fontSize = 14.sp, color = t.textSecondary)
                }
            }
            detail == null && !error.isNullOrBlank() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("加载课程文档失败：$error", fontSize = 13.sp, color = t.dangerText)
                    PluginButton(
                        text = "重新加载",
                        onClick = { onRetryDetail(selectedDocId) },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 32.dp,
                    )
                }
            }
            detail != null -> {
                val breadcrumbs = remember(nav, detail.docId) { nav?.breadcrumbFor(detail.docId).orEmpty() }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (!copiedCodeHint.isNullOrBlank()) {
                            PluginCalloutBanner(
                                text = copiedCodeHint,
                                tone = PluginBadgeTone.SUCCESS,
                                actionLabel = "关闭",
                                onAction = onDismissCopiedHint,
                            )
                        }

                        DocReaderHeader(
                            courseTitle = courseTitle,
                            breadcrumbs = breadcrumbs,
                            detail = detail,
                            loading = loading,
                            onRetry = { onRetryDetail(detail.docId) },
                            onOpenInBrowser = { onOpenInBrowser(detail.webUrl) },
                        )

                        if (detail.attachments.isNotEmpty()) {
                            DocAssetGroupCard(
                                title = "课程资料附件 (${detail.attachments.size})",
                                courseId = courseId,
                                docId = detail.docId,
                                assets = detail.attachments,
                                downloadLabel = "下载资料",
                                uiState = uiState,
                                onDownloadAsset = { att -> onDownloadAsset(detail.docId, att) },
                            )
                        }

                        Divider(color = t.border)

                        if (detail.blocks.isEmpty()) {
                            Text(
                                text = "该文档暂未包含可展示的正文内容。",
                                fontSize = 14.sp,
                                color = t.textMuted,
                            )
                        } else {
                            SelectionContainer {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    for (block in detail.blocks) {
                                        RenderCourseDocBlock(
                                            courseId = courseId,
                                            docId = detail.docId,
                                            block = block,
                                            uiState = uiState,
                                            lastCopiedCode = lastCopiedCode,
                                            onDownloadAsset = { att -> onDownloadAsset(detail.docId, att) },
                                            onOpenInBrowser = onOpenInBrowser,
                                            onCopyCode = onCopyCode,
                                        )
                                    }
                                }
                            }
                        }

                        if (detail.images.isNotEmpty()) {
                            Divider(color = t.border)
                            DocAssetGroupCard(
                                title = "文档内嵌图片 (${detail.images.size})",
                                courseId = courseId,
                                docId = detail.docId,
                                assets = detail.images,
                                downloadLabel = "保存图片",
                                uiState = uiState,
                                onDownloadAsset = { img -> onDownloadAsset(detail.docId, img) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocReaderHeader(
    courseTitle: String,
    breadcrumbs: List<String>,
    detail: CourseDocDetail,
    loading: Boolean,
    onRetry: () -> Unit,
    onOpenInBrowser: () -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val crumbText = if (breadcrumbs.isNotEmpty()) {
                "$courseTitle / ${breadcrumbs.joinToString(" / ")}"
            } else {
                courseTitle
            }
            Text(
                text = crumbText,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = t.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail.title,
                fontSize = 22.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = t.textPrimary,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PluginBadge(
                text = "v${detail.revisionNumber}",
                tone = PluginBadgeTone.INFO,
                tabular = true,
            )
            PluginButton(
                text = "刷新文档",
                onClick = onRetry,
                variant = PluginButtonVariant.OUTLINE,
                enabled = !loading,
                height = 32.dp,
            )
            PluginButton(
                text = "在浏览器打开",
                onClick = onOpenInBrowser,
                variant = PluginButtonVariant.OUTLINE,
                height = 32.dp,
            )
        }
    }
}

@Composable
private fun DocAssetGroupCard(
    title: String,
    courseId: String,
    docId: String,
    assets: List<HomeworkAttachment>,
    downloadLabel: String,
    uiState: HomeworkUiState,
    onDownloadAsset: (HomeworkAttachment) -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = tnumTextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
            ),
        )
        for (att in assets) {
            val dlKey = HomeworkController.docDownloadKey(courseId, docId, att)
            DocAttachmentRow(
                attachment = att,
                dlState = uiState.downloadStates[dlKey],
                downloadLabel = downloadLabel,
                onDownload = { onDownloadAsset(att) },
            )
        }
    }
}

@Composable
internal fun DocAttachmentRow(
    attachment: HomeworkAttachment,
    dlState: AttachmentDownloadState?,
    downloadLabel: String = "下载资料",
    onDownload: () -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.card, RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = attachment.name,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                attachment.sizeBytes?.let { sz ->
                    Text(
                        text = SafeFileSupport.formatByteSize(sz),
                        style = tnumTextStyle(fontSize = 11.sp, color = t.textMuted),
                    )
                }
                attachment.contentType?.takeIf { it.isNotBlank() }?.let { mime ->
                    PluginBadge(
                        text = mime.substringAfterLast('/'),
                        tone = PluginBadgeTone.INFO,
                    )
                }
            }
            when (dlState) {
                is AttachmentDownloadState.Downloading -> {
                    val progressText = dlState.totalBytes?.let {
                        "${SafeFileSupport.formatByteSize(dlState.downloadedBytes)} / ${SafeFileSupport.formatByteSize(it)}"
                    } ?: SafeFileSupport.formatByteSize(dlState.downloadedBytes)
                    Text(
                        text = "下载中：$progressText",
                        style = tnumTextStyle(fontSize = 11.sp, color = t.primary),
                    )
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
            text = if (dlState is AttachmentDownloadState.Failed) "重试下载" else downloadLabel,
            onClick = onDownload,
            variant = PluginButtonVariant.OUTLINE,
            enabled = dlState !is AttachmentDownloadState.Downloading,
            height = 30.dp,
        )
    }
}
