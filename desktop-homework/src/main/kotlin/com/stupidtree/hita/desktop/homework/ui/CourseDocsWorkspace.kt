package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginEmptyState
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
internal fun CourseDocsWorkspace(
    controller: HomeworkController,
    uiState: HomeworkUiState,
    splitWorkspace: Boolean,
    modifier: Modifier = Modifier,
    onOpenGeniusTaLogin: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
) {
    val t = pluginUiTokens()

    if (!uiState.geniusTaConnected) {
        Box(modifier = modifier) {
            PluginEmptyState(
                title = "尚未连接 GeniusTA",
                description = "课程资料与学习文档来自 GeniusTA 平台。请先在上方登录 GeniusTA 账号后查看各门课程的讲义、实验指导文档与附件资料。",
                actionLabel = "展开 GeniusTA 登录",
                onAction = onOpenGeniusTaLogin,
            )
        }
        return
    }

    LaunchedEffect(uiState.geniusTaConnected, uiState.geniusTaCourses.isEmpty()) {
        if (uiState.geniusTaConnected && uiState.geniusTaCourses.isEmpty() && !uiState.geniusTaSyncing) {
            controller.refreshGeniusTaAsync()
        }
    }

    if (uiState.geniusTaCourses.isEmpty()) {
        Box(modifier = modifier) {
            PluginEmptyState(
                title = if (uiState.geniusTaSyncing) "正在同步 GeniusTA 课程列表…" else "暂无已加入的 GeniusTA 课程",
                description = if (uiState.geniusTaSyncing) {
                    "请稍候，正在拉取你在 GeniusTA 上以学生身份加入的课程。"
                } else {
                    "未查询到你的 GeniusTA 学生课程，可点击下方按钮重新刷新。"
                },
                actionLabel = if (!uiState.geniusTaSyncing) "刷新 GeniusTA 课程" else null,
                onAction = if (!uiState.geniusTaSyncing) ({ controller.refreshGeniusTaAsync() }) else null,
            )
        }
        return
    }

    var selectedCourseId by remember { mutableStateOf<String?>(null) }
    val activeCourse = remember(uiState.geniusTaCourses, selectedCourseId) {
        uiState.geniusTaCourses.firstOrNull { it.id == selectedCourseId } ?: uiState.geniusTaCourses.first()
    }
    if (activeCourse.id != selectedCourseId) {
        selectedCourseId = activeCourse.id
    }

    var selectedDocByCourse by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var collapsedNodeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var searchInputByCourse by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var copiedCodeHint by remember { mutableStateOf<String?>(null) }
    var lastCopiedCode by remember { mutableStateOf<String?>(null) }

    val activeCourseId = activeCourse.id
    val nav = uiState.courseDocNavs[activeCourseId]
    val navLoading = activeCourseId in uiState.courseDocNavLoading
    val navError = uiState.courseDocNavErrors[activeCourseId]
    val searchHits = uiState.courseDocSearchResults[activeCourseId]
    val searchQuery = searchInputByCourse[activeCourseId].orEmpty()

    LaunchedEffect(activeCourseId) {
        controller.loadCourseDocsNavigationAsync(activeCourseId)
    }

    val selectedDocId = selectedDocByCourse[activeCourseId] ?: nav?.firstDocId()
    LaunchedEffect(activeCourseId, nav) {
        if (selectedDocByCourse[activeCourseId] == null) {
            nav?.firstDocId()?.let { first ->
                selectedDocByCourse = selectedDocByCourse + (activeCourseId to first)
            }
        }
    }

    LaunchedEffect(activeCourseId, selectedDocId) {
        lastCopiedCode = null
        if (selectedDocId != null) {
            controller.loadCourseDocDetailAsync(activeCourseId, selectedDocId)
        }
    }

    val detailCacheKey = selectedDocId?.let { HomeworkController.docCacheKey(activeCourseId, it) }
    val activeDetail = detailCacheKey?.let { uiState.courseDocDetails[it] }
    val detailLoading = detailCacheKey != null && detailCacheKey in uiState.courseDocDetailLoading
    val detailError = detailCacheKey?.let { uiState.courseDocDetailErrors[it] }

    val sidebarContent: @Composable (Modifier) -> Unit = { mod ->
        DocNavigationSidebar(
            modifier = mod,
            nav = nav,
            navLoading = navLoading,
            navError = navError,
            selectedDocId = selectedDocId,
            collapsedNodeIds = collapsedNodeIds,
            searchQuery = searchQuery,
            searching = uiState.courseDocSearching,
            searchError = uiState.courseDocSearchError,
            searchHits = searchHits,
            onSearchQueryChange = { q -> searchInputByCourse = searchInputByCourse + (activeCourseId to q) },
            onSearchSubmit = {
                if (searchQuery.isNotBlank() && !uiState.courseDocSearching) {
                    controller.searchCourseDocsAsync(activeCourseId, searchQuery)
                }
            },
            onClearSearch = {
                searchInputByCourse = searchInputByCourse + (activeCourseId to "")
                controller.clearCourseDocSearch(activeCourseId)
            },
            onRetryNav = { controller.loadCourseDocsNavigationAsync(activeCourseId, forceRefresh = true) },
            onToggleExpand = { nodeId ->
                collapsedNodeIds = if (nodeId in collapsedNodeIds) collapsedNodeIds - nodeId else collapsedNodeIds + nodeId
            },
            onSelectDoc = { docId -> selectedDocByCourse = selectedDocByCourse + (activeCourseId to docId) },
        )
    }

    val readerContent: @Composable (Modifier) -> Unit = { mod ->
        DocReaderPane(
            modifier = mod,
            courseId = activeCourseId,
            courseTitle = activeCourse.title,
            selectedDocId = selectedDocId,
            nav = nav,
            detail = activeDetail,
            loading = detailLoading,
            error = detailError,
            uiState = uiState,
            copiedCodeHint = copiedCodeHint,
            lastCopiedCode = lastCopiedCode,
            onRetryDetail = { docId -> controller.loadCourseDocDetailAsync(activeCourseId, docId, forceRefresh = true) },
            onDownloadAsset = { docId, attachment ->
                val dir = chooseSaveDirectory("选择课程资料保存目录")
                if (dir != null) {
                    controller.downloadCourseDocAssetAsync(activeCourseId, docId, attachment, dir)
                }
            },
            onOpenInBrowser = onOpenInBrowser,
            onCopyCode = { code ->
                runCatching {
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(code), null)
                    lastCopiedCode = code
                    copiedCodeHint = "已复制代码到剪贴板"
                }
            },
            onDismissCopiedHint = {
                copiedCodeHint = null
                lastCopiedCode = null
            },
        )
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(t.subtleSurface, RoundedCornerShape(10.dp))
                .border(1.dp, t.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "课程",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = t.textMuted,
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (course in uiState.geniusTaCourses) {
                    val docCount = uiState.courseDocNavs[course.id]?.totalDocCount()
                    val label = if (docCount != null) "${course.title} ($docCount)" else course.title
                    PluginFilterChip(
                        text = label,
                        selected = course.id == activeCourseId,
                        onClick = { selectedCourseId = course.id },
                        tabular = true,
                    )
                }
            }
            PluginButton(
                text = if (navLoading) "刷新中…" else "刷新目录",
                onClick = { controller.loadCourseDocsNavigationAsync(activeCourseId, forceRefresh = true) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = !navLoading,
                height = 30.dp,
            )
        }

        if (splitWorkspace) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.card, RoundedCornerShape(10.dp))
                    .border(1.dp, t.border, RoundedCornerShape(10.dp)),
            ) {
                sidebarContent(Modifier.weight(0.32f).fillMaxHeight().padding(10.dp))
                Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(t.border))
                readerContent(Modifier.weight(0.68f).fillMaxHeight())
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.card, RoundedCornerShape(10.dp))
                        .border(1.dp, t.border, RoundedCornerShape(10.dp)),
                ) {
                    sidebarContent(Modifier.fillMaxWidth().padding(10.dp))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.card, RoundedCornerShape(10.dp))
                        .border(1.dp, t.border, RoundedCornerShape(10.dp)),
                ) {
                    readerContent(Modifier.fillMaxWidth())
                }
            }
        }
    }
}
