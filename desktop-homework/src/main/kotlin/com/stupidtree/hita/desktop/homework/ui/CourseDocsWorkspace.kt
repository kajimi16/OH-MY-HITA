package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.AttachmentDownloadState
import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.HomeworkUiState
import com.stupidtree.hita.desktop.homework.model.CourseDocBlock
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavNode
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocNodeKind
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.homework.model.HomeworkAttachment
import com.stupidtree.hita.desktop.homework.security.SafeFileSupport
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
internal fun CourseDocsWorkspace(
    controller: HomeworkController,
    uiState: HomeworkUiState,
    splitWorkspace: Boolean,
    tokens: HomeworkVisualTokens,
    modifier: Modifier = Modifier,
    onOpenGeniusTaLogin: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
) {
    if (!uiState.geniusTaConnected) {
        Box(modifier = modifier) {
            EmptyBox(
                title = "尚未连接 GeniusTA",
                description = "课程资料与学习文档来自 GeniusTA 平台。请先在上方登录 GeniusTA 账号后查看各门课程的讲义、实验指导文档与附件资料。",
                tokens = tokens,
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
            EmptyBox(
                title = if (uiState.geniusTaSyncing) "正在同步 GeniusTA 课程列表…" else "暂无已加入的 GeniusTA 课程",
                description = if (uiState.geniusTaSyncing) {
                    "请稍候，正在拉取你在 GeniusTA 上以学生身份加入的课程。"
                } else {
                    "未查询到你的 GeniusTA 学生课程，可点击下方按钮重新刷新。"
                },
                tokens = tokens,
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
            val first = nav?.firstDocId()
            if (first != null) {
                selectedDocByCourse = selectedDocByCourse + (activeCourseId to first)
            }
        }
    }

    LaunchedEffect(activeCourseId, selectedDocId) {
        if (selectedDocId != null) {
            controller.loadCourseDocDetailAsync(activeCourseId, selectedDocId)
        }
    }

    val detailCacheKey = selectedDocId?.let { HomeworkController.docCacheKey(activeCourseId, it) }
    val activeDetail = detailCacheKey?.let { uiState.courseDocDetails[it] }
    val detailLoading = detailCacheKey != null && detailCacheKey in uiState.courseDocDetailLoading
    val detailError = detailCacheKey?.let { uiState.courseDocDetailErrors[it] }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部课程切换栏
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
                .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("GeniusTA 课程：", style = MaterialTheme.typography.caption, color = tokens.muted)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (course in uiState.geniusTaCourses) {
                        val docCount = uiState.courseDocNavs[course.id]?.totalDocCount()
                        val label = if (docCount != null) "${course.title} ($docCount)" else course.title
                        FilterChipButton(
                            label = label,
                            selected = course.id == activeCourseId,
                            tokens = tokens,
                            onClick = { selectedCourseId = course.id },
                        )
                    }
                }
                OutlinedButton(
                    onClick = { controller.loadCourseDocsNavigationAsync(activeCourseId, forceRefresh = true) },
                    enabled = !navLoading,
                ) {
                    Text(if (navLoading) "刷新中…" else "刷新目录")
                }
            }
        }

        // Master-Detail 双栏或窄屏纵向布局
        if (splitWorkspace) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DocNavigationSidebar(
                    modifier = Modifier
                        .weight(0.34f)
                        .fillMaxHeight(),
                    courseId = activeCourseId,
                    nav = nav,
                    navLoading = navLoading,
                    navError = navError,
                    selectedDocId = selectedDocId,
                    collapsedNodeIds = collapsedNodeIds,
                    searchQuery = searchQuery,
                    searching = uiState.courseDocSearching,
                    searchError = uiState.courseDocSearchError,
                    searchHits = searchHits,
                    tokens = tokens,
                    onSearchQueryChange = { q -> searchInputByCourse = searchInputByCourse + (activeCourseId to q) },
                    onSearchSubmit = { controller.searchCourseDocsAsync(activeCourseId, searchQuery) },
                    onClearSearch = {
                        searchInputByCourse = searchInputByCourse + (activeCourseId to "")
                        controller.clearCourseDocSearch(activeCourseId)
                    },
                    onRetryNav = { controller.loadCourseDocsNavigationAsync(activeCourseId, forceRefresh = true) },
                    onToggleExpand = { nodeId ->
                        collapsedNodeIds = if (nodeId in collapsedNodeIds) {
                            collapsedNodeIds - nodeId
                        } else {
                            collapsedNodeIds + nodeId
                        }
                    },
                    onSelectDoc = { docId ->
                        selectedDocByCourse = selectedDocByCourse + (activeCourseId to docId)
                    },
                )

                DocReaderPane(
                    modifier = Modifier
                        .weight(0.66f)
                        .fillMaxHeight(),
                    courseId = activeCourseId,
                    courseTitle = activeCourse.title,
                    selectedDocId = selectedDocId,
                    nav = nav,
                    detail = activeDetail,
                    loading = detailLoading,
                    error = detailError,
                    uiState = uiState,
                    copiedCodeHint = copiedCodeHint,
                    tokens = tokens,
                    onRetryDetail = { docId ->
                        controller.loadCourseDocDetailAsync(activeCourseId, docId, forceRefresh = true)
                    },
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
                            copiedCodeHint = "已复制代码到剪贴板"
                        }
                    },
                    onDismissCopiedHint = { copiedCodeHint = null },
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DocNavigationSidebar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    courseId = activeCourseId,
                    nav = nav,
                    navLoading = navLoading,
                    navError = navError,
                    selectedDocId = selectedDocId,
                    collapsedNodeIds = collapsedNodeIds,
                    searchQuery = searchQuery,
                    searching = uiState.courseDocSearching,
                    searchError = uiState.courseDocSearchError,
                    searchHits = searchHits,
                    tokens = tokens,
                    onSearchQueryChange = { q -> searchInputByCourse = searchInputByCourse + (activeCourseId to q) },
                    onSearchSubmit = { controller.searchCourseDocsAsync(activeCourseId, searchQuery) },
                    onClearSearch = {
                        searchInputByCourse = searchInputByCourse + (activeCourseId to "")
                        controller.clearCourseDocSearch(activeCourseId)
                    },
                    onRetryNav = { controller.loadCourseDocsNavigationAsync(activeCourseId, forceRefresh = true) },
                    onToggleExpand = { nodeId ->
                        collapsedNodeIds = if (nodeId in collapsedNodeIds) {
                            collapsedNodeIds - nodeId
                        } else {
                            collapsedNodeIds + nodeId
                        }
                    },
                    onSelectDoc = { docId ->
                        selectedDocByCourse = selectedDocByCourse + (activeCourseId to docId)
                    },
                )

                DocReaderPane(
                    modifier = Modifier.fillMaxWidth(),
                    courseId = activeCourseId,
                    courseTitle = activeCourse.title,
                    selectedDocId = selectedDocId,
                    nav = nav,
                    detail = activeDetail,
                    loading = detailLoading,
                    error = detailError,
                    uiState = uiState,
                    copiedCodeHint = copiedCodeHint,
                    tokens = tokens,
                    onRetryDetail = { docId ->
                        controller.loadCourseDocDetailAsync(activeCourseId, docId, forceRefresh = true)
                    },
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
                            copiedCodeHint = "已复制代码到剪贴板"
                        }
                    },
                    onDismissCopiedHint = { copiedCodeHint = null },
                )
            }
        }
    }
}

@Composable
private fun DocNavigationSidebar(
    modifier: Modifier,
    courseId: String,
    nav: CourseDocNavigation?,
    navLoading: Boolean,
    navError: String?,
    selectedDocId: String?,
    collapsedNodeIds: Set<String>,
    searchQuery: String,
    searching: Boolean,
    searchError: String?,
    searchHits: List<CourseDocSearchHit>?,
    tokens: HomeworkVisualTokens,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onClearSearch: () -> Unit,
    onRetryNav: () -> Unit,
    onToggleExpand: (String) -> Unit,
    onSelectDoc: (String) -> Unit,
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 文档搜索栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("搜索课程文档…", style = MaterialTheme.typography.caption) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onSearchSubmit,
                enabled = !searching && searchQuery.isNotBlank(),
            ) {
                Text(if (searching) "搜索中" else "搜索")
            }
            if (searchHits != null || searchQuery.isNotBlank()) {
                TextButton(onClick = onClearSearch) {
                    Text("清空")
                }
            }
        }

        if (!searchError.isNullOrBlank()) {
            Text(searchError, style = MaterialTheme.typography.caption, color = tokens.error)
        }

        if (navLoading || searching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (searchHits != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "全文搜索结果（${searchHits.size} 条）",
                    style = MaterialTheme.typography.caption,
                    color = tokens.muted,
                )
                TextButton(onClick = onClearSearch) {
                    Text("返回目录树")
                }
            }
            Divider(color = tokens.border)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (searchHits.isEmpty()) {
                    Text(
                        "未找到匹配的已发布文档。",
                        style = MaterialTheme.typography.body2,
                        color = tokens.muted,
                        modifier = Modifier.padding(8.dp),
                    )
                } else {
                    for (hit in searchHits) {
                        val isSelected = hit.docId == selectedDocId
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    if (isSelected) tokens.primary.copy(alpha = 0.09f) else tokens.subtleSurface,
                                    RoundedCornerShape(7.dp),
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) tokens.primary else tokens.border,
                                    RoundedCornerShape(7.dp),
                                )
                                .clickable { onSelectDoc(hit.docId) }
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                hit.title,
                                style = MaterialTheme.typography.body2,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) tokens.primary else MaterialTheme.colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (hit.path.isNotEmpty()) {
                                Text(
                                    hit.path.joinToString(" / "),
                                    style = MaterialTheme.typography.caption,
                                    color = tokens.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            hit.snippets.firstOrNull()?.let { snippet ->
                                Text(
                                    snippet,
                                    style = MaterialTheme.typography.caption,
                                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.78f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            return@Column
        }

        if (!navError.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.error.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                    .border(1.dp, tokens.error.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("目录加载失败：$navError", style = MaterialTheme.typography.caption, color = tokens.error)
                OutlinedButton(onClick = onRetryNav) { Text("重试") }
            }
        } else if (nav != null && nav.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    "该课程暂未发布任何课程文档资料。",
                    style = MaterialTheme.typography.body2,
                    color = tokens.muted,
                )
            }
        } else if (nav != null) {
            Text(
                "文档目录 · 共 ${nav.totalDocCount()} 篇",
                style = MaterialTheme.typography.caption,
                color = tokens.muted,
            )
            Divider(color = tokens.border)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (node in nav.items) {
                    DocNavTreeNodeView(
                        node = node,
                        depth = 0,
                        selectedDocId = selectedDocId,
                        collapsedNodeIds = collapsedNodeIds,
                        tokens = tokens,
                        onToggleExpand = onToggleExpand,
                        onSelectDoc = onSelectDoc,
                    )
                }
            }
        }
    }
}

@Composable
private fun DocNavTreeNodeView(
    node: CourseDocNavNode,
    depth: Int,
    selectedDocId: String?,
    collapsedNodeIds: Set<String>,
    tokens: HomeworkVisualTokens,
    onToggleExpand: (String) -> Unit,
    onSelectDoc: (String) -> Unit,
) {
    val hasChildren = node.children.isNotEmpty()
    val isExpanded = node.id !in collapsedNodeIds
    val isSelected = node.docId != null && node.docId == selectedDocId
    val isFolder = node.kind == CourseDocNodeKind.CATEGORY || hasChildren
    val prefix = when {
        hasChildren && isExpanded -> "▾"
        hasChildren && !isExpanded -> "▸"
        isFolder -> "▸"
        else -> "·"
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (depth.coerceAtMost(5) * 14).dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    when {
                        isSelected -> tokens.primary.copy(alpha = 0.11f)
                        else -> Color.Transparent
                    },
                    RoundedCornerShape(6.dp),
                )
                .border(
                    width = if (isSelected) 1.dp else 0.dp,
                    color = if (isSelected) tokens.primary else Color.Transparent,
                    shape = RoundedCornerShape(6.dp),
                )
                .clickable {
                    if (node.docId != null) {
                        onSelectDoc(node.docId)
                    } else if (hasChildren) {
                        onToggleExpand(node.id)
                    }
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = prefix,
                style = MaterialTheme.typography.body2,
                fontWeight = FontWeight.Bold,
                color = if (isSelected) tokens.primary else tokens.muted,
                modifier = if (hasChildren) {
                    Modifier.clickable { onToggleExpand(node.id) }
                } else {
                    Modifier
                },
            )
            Text(
                text = node.title,
                style = MaterialTheme.typography.body2,
                fontWeight = when {
                    isSelected -> FontWeight.SemiBold
                    isFolder -> FontWeight.Medium
                    else -> FontWeight.Normal
                },
                color = when {
                    isSelected -> tokens.primary
                    isFolder && node.docId == null -> MaterialTheme.colors.onSurface.copy(alpha = 0.85f)
                    else -> MaterialTheme.colors.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        if (hasChildren && isExpanded) {
            for (child in node.children) {
                DocNavTreeNodeView(
                    node = child,
                    depth = depth + 1,
                    selectedDocId = selectedDocId,
                    collapsedNodeIds = collapsedNodeIds,
                    tokens = tokens,
                    onToggleExpand = onToggleExpand,
                    onSelectDoc = onSelectDoc,
                )
            }
        }
    }
}

@Composable
private fun DocReaderPane(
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
    tokens: HomeworkVisualTokens,
    onRetryDetail: (String) -> Unit,
    onDownloadAsset: (docId: String, HomeworkAttachment) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onCopyCode: (String) -> Unit,
    onDismissCopiedHint: () -> Unit,
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colors.surface, RoundedCornerShape(10.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(10.dp)),
    ) {
        when {
            selectedDocId == null -> {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                    Text(
                        if (nav != null && nav.items.isEmpty()) {
                            "该课程「$courseTitle」当前没有已发布的文档内容。"
                        } else {
                            "请从左侧目录树中选择一篇课程文档。"
                        },
                        style = MaterialTheme.typography.body2,
                        color = tokens.muted,
                    )
                }
            }
            detail == null && loading -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("正在加载课程文档正文与附件…", style = MaterialTheme.typography.body2, color = tokens.muted)
                }
            }
            detail == null && !error.isNullOrBlank() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("加载课程文档失败：$error", style = MaterialTheme.typography.body2, color = tokens.error)
                    OutlinedButton(onClick = { onRetryDetail(selectedDocId) }) {
                        Text("重新加载")
                    }
                }
            }
            detail != null -> {
                val breadcrumbs = remember(nav, detail.docId) { nav?.breadcrumbFor(detail.docId).orEmpty() }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (loading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (!copiedCodeHint.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tokens.success.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                                .border(1.dp, tokens.success.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(copiedCodeHint, style = MaterialTheme.typography.caption, color = tokens.success, modifier = Modifier.weight(1f))
                            TextButton(onClick = onDismissCopiedHint) { Text("关闭") }
                        }
                    }

                    // 文档头部与快捷操作
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val crumbText = if (breadcrumbs.isNotEmpty()) {
                                "$courseTitle / ${breadcrumbs.joinToString(" / ")}"
                            } else {
                                courseTitle
                            }
                            Text(
                                crumbText,
                                style = MaterialTheme.typography.caption,
                                color = tokens.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                detail.title,
                                fontSize = 19.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colors.onSurface,
                            )
                        }
                        StatusBadge("v${detail.revisionNumber}", tokens.primary)
                        OutlinedButton(
                            onClick = { onRetryDetail(detail.docId) },
                            enabled = !loading,
                        ) {
                            Text("刷新文档")
                        }
                        OutlinedButton(onClick = { onOpenInBrowser(detail.webUrl) }) {
                            Text("在浏览器打开")
                        }
                    }

                    // 顶部附件列表
                    if (detail.attachments.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                                .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "课程资料附件 (${detail.attachments.size})",
                                style = MaterialTheme.typography.subtitle2,
                                fontWeight = FontWeight.SemiBold,
                            )
                            for (att in detail.attachments) {
                                val dlKey = HomeworkController.docDownloadKey(courseId, detail.docId, att)
                                DocAttachmentRow(
                                    attachment = att,
                                    dlState = uiState.downloadStates[dlKey],
                                    tokens = tokens,
                                    onDownload = { onDownloadAsset(detail.docId, att) },
                                )
                            }
                        }
                    }

                    Divider(color = tokens.border)

                    // 正文富文本块
                    if (detail.blocks.isEmpty()) {
                        Text(
                            "该文档暂未包含可展示的正文内容。",
                            style = MaterialTheme.typography.body2,
                            color = tokens.muted,
                        )
                    } else {
                        SelectionContainer {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                for (block in detail.blocks) {
                                    RenderCourseDocBlock(
                                        courseId = courseId,
                                        docId = detail.docId,
                                        block = block,
                                        uiState = uiState,
                                        tokens = tokens,
                                        onDownloadAsset = { att -> onDownloadAsset(detail.docId, att) },
                                        onOpenInBrowser = onOpenInBrowser,
                                        onCopyCode = onCopyCode,
                                    )
                                }
                            }
                        }
                    }

                    // 内嵌图片下载区
                    if (detail.images.isNotEmpty()) {
                        Divider(color = tokens.border)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                                .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "文档内嵌图片 (${detail.images.size})",
                                style = MaterialTheme.typography.caption,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.muted,
                            )
                            for (img in detail.images) {
                                val dlKey = HomeworkController.docDownloadKey(courseId, detail.docId, img)
                                DocAttachmentRow(
                                    attachment = img,
                                    dlState = uiState.downloadStates[dlKey],
                                    tokens = tokens,
                                    downloadLabel = "保存图片",
                                    onDownload = { onDownloadAsset(detail.docId, img) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderCourseDocBlock(
    courseId: String,
    docId: String,
    block: CourseDocBlock,
    uiState: HomeworkUiState,
    tokens: HomeworkVisualTokens,
    onDownloadAsset: (HomeworkAttachment) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    when (block) {
        is CourseDocBlock.Heading -> {
            val size = when (block.level) {
                1 -> 18.sp
                2 -> 17.sp
                3 -> 16.sp
                4 -> 15.sp
                else -> 14.sp
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    block.text,
                    fontSize = size,
                    lineHeight = (size.value + 7).sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colors.onSurface,
                )
                if (block.level <= 2) {
                    Divider(color = tokens.border.copy(alpha = 0.6f))
                }
            }
        }
        is CourseDocBlock.Paragraph -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (block.text.isNotBlank()) {
                    Text(
                        block.text,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = MaterialTheme.colors.onSurface,
                    )
                }
                if (block.links.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (link in block.links) {
                            FilterChipButton(
                                label = "链接：${link.label}",
                                selected = false,
                                tokens = tokens,
                                onClick = { onOpenInBrowser(link.href) },
                            )
                        }
                    }
                }
            }
        }
        is CourseDocBlock.BulletList -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (item in block.items) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("•", fontSize = 14.sp, color = tokens.primary, fontWeight = FontWeight.Bold)
                        Text(item, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        is CourseDocBlock.OrderedList -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                block.items.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("${block.start + idx}.", fontSize = 14.sp, color = tokens.primary, fontWeight = FontWeight.SemiBold)
                        Text(item, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        is CourseDocBlock.TaskList -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (task in block.items) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            if (task.checked) "[✓]" else "[ ]",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = if (task.checked) tokens.success else tokens.muted,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(task.text, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        is CourseDocBlock.CodeBlock -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        block.language ?: "code",
                        style = MaterialTheme.typography.caption,
                        fontFamily = FontFamily.Monospace,
                        color = tokens.muted,
                    )
                    Text(
                        "复制代码",
                        style = MaterialTheme.typography.caption,
                        color = tokens.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { onCopyCode(block.code) },
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    Text(
                        block.code,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colors.onSurface,
                    )
                }
            }
        }
        is CourseDocBlock.Blockquote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.subtleSurface, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(20.dp)
                        .background(tokens.primary.copy(alpha = 0.6f), RoundedCornerShape(2.dp)),
                )
                Text(
                    block.text,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.82f),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        is CourseDocBlock.Callout -> {
            val accent = when (block.kind.lowercase()) {
                "warning" -> tokens.warning
                "danger" -> tokens.error
                "tip" -> tokens.success
                else -> tokens.primary
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accent.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                block.title?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.subtitle2,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                    )
                }
                if (block.text.isNotBlank()) {
                    Text(
                        block.text,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colors.onSurface,
                    )
                }
            }
        }
        is CourseDocBlock.Formula -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.subtleSurface, RoundedCornerShape(6.dp))
                    .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    block.latex,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = MaterialTheme.colors.onSurface,
                )
            }
        }
        is CourseDocBlock.Table -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (block.headers.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .background(tokens.primary.copy(alpha = 0.08f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        for (cell in block.headers) {
                            Text(
                                cell,
                                style = MaterialTheme.typography.caption,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(140.dp),
                            )
                        }
                    }
                }
                for (row in block.rows) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        for (cell in row) {
                            Text(
                                cell,
                                style = MaterialTheme.typography.caption,
                                modifier = Modifier.width(140.dp),
                            )
                        }
                    }
                }
            }
        }
        is CourseDocBlock.AttachmentCard -> {
            val dlKey = HomeworkController.docDownloadKey(courseId, docId, block.attachment)
            DocAttachmentRow(
                attachment = block.attachment,
                dlState = uiState.downloadStates[dlKey],
                tokens = tokens,
                onDownload = { onDownloadAsset(block.attachment) },
            )
        }
        is CourseDocBlock.ImageNote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.subtleSurface, RoundedCornerShape(6.dp))
                    .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "[图片] ${block.alt ?: block.attachment?.name ?: "文档插图"}",
                    style = MaterialTheme.typography.caption,
                    color = tokens.muted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                block.attachment?.let { att ->
                    OutlinedButton(onClick = { onDownloadAsset(att) }) {
                        Text("下载图片")
                    }
                }
            }
        }
        CourseDocBlock.HorizontalRule -> {
            Divider(color = tokens.border)
        }
    }
}

@Composable
private fun DocAttachmentRow(
    attachment: HomeworkAttachment,
    dlState: AttachmentDownloadState?,
    tokens: HomeworkVisualTokens,
    downloadLabel: String = "下载资料",
    onDownload: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
            .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    attachment.name,
                    style = MaterialTheme.typography.body2,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                attachment.sizeBytes?.let { sz ->
                    Text(
                        SafeFileSupport.formatByteSize(sz),
                        style = MaterialTheme.typography.caption,
                        color = tokens.muted,
                    )
                }
                attachment.contentType?.takeIf { it.isNotBlank() }?.let { mime ->
                    StatusBadge(mime.substringAfterLast('/'), tokens.primary)
                }
            }
            when (dlState) {
                is AttachmentDownloadState.Downloading -> {
                    val progressText = dlState.totalBytes?.let {
                        "${SafeFileSupport.formatByteSize(dlState.downloadedBytes)} / ${SafeFileSupport.formatByteSize(it)}"
                    } ?: SafeFileSupport.formatByteSize(dlState.downloadedBytes)
                    Text("下载中：$progressText", style = MaterialTheme.typography.caption, color = tokens.primary)
                }
                is AttachmentDownloadState.Saved -> {
                    Text(
                        "已保存：${dlState.savedPath}",
                        style = MaterialTheme.typography.caption,
                        color = tokens.success,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                is AttachmentDownloadState.Failed -> {
                    Text(
                        dlState.message,
                        style = MaterialTheme.typography.caption,
                        color = tokens.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                null -> Unit
            }
        }
        OutlinedButton(
            onClick = onDownload,
            enabled = dlState !is AttachmentDownloadState.Downloading,
        ) {
            Text(if (dlState is AttachmentDownloadState.Failed) "重试下载" else downloadLabel)
        }
    }
}
