package com.stupidtree.hita.desktop.homework.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
            val first = nav?.firstDocId()
            if (first != null) {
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

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部课程切换条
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
                        label = label,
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

        // Master-Detail 双栏（单一内嵌容器 + 1dp 垂直分割线）或窄屏纵向布局
        if (splitWorkspace) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.card, RoundedCornerShape(10.dp))
                    .border(1.dp, t.border, RoundedCornerShape(10.dp)),
            ) {
                DocNavigationSidebar(
                    modifier = Modifier
                        .weight(0.32f)
                        .fillMaxHeight()
                        .padding(10.dp),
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

                // 1.dp 垂直分割线
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(t.border),
                )

                DocReaderPane(
                    modifier = Modifier
                        .weight(0.68f)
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
                    lastCopiedCode = lastCopiedCode,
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
                    DocNavigationSidebar(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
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
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.card, RoundedCornerShape(10.dp))
                        .border(1.dp, t.border, RoundedCornerShape(10.dp)),
                ) {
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
                        lastCopiedCode = lastCopiedCode,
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
            }
        }
    }
}

@Composable
private fun DocNavigationSidebar(
    modifier: Modifier,
    nav: CourseDocNavigation?,
    navLoading: Boolean,
    navError: String?,
    selectedDocId: String?,
    collapsedNodeIds: Set<String>,
    searchQuery: String,
    searching: Boolean,
    searchError: String?,
    searchHits: List<CourseDocSearchHit>?,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onClearSearch: () -> Unit,
    onRetryNav: () -> Unit,
    onToggleExpand: (String) -> Unit,
    onSelectDoc: (String) -> Unit,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 紧凑 32dp 搜索栏（Enter 提交搜索）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PluginTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = "搜索课程文档…",
                height = 32.dp,
                allowClear = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                onSubmit = onSearchSubmit,
                modifier = Modifier.weight(1f),
            )
            PluginButton(
                text = if (searching) "搜索中" else "搜索",
                onClick = onSearchSubmit,
                variant = PluginButtonVariant.SUBTLE,
                enabled = !searching && searchQuery.isNotBlank(),
                height = 32.dp,
            )
            if (searchHits != null) {
                PluginButton(
                    text = "返回",
                    onClick = onClearSearch,
                    variant = PluginButtonVariant.GHOST,
                    height = 32.dp,
                )
            }
        }

        if (!searchError.isNullOrBlank()) {
            Text(searchError, fontSize = 11.sp, color = t.dangerText)
        }

        PluginAsyncProgressLine(busy = navLoading || searching)

        if (searchHits != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "全文搜索结果（${searchHits.size} 条）",
                    style = tnumTextStyle(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = t.textMuted,
                    ),
                )
                PluginButton(
                    text = "返回目录树",
                    onClick = onClearSearch,
                    variant = PluginButtonVariant.GHOST,
                    height = 26.dp,
                )
            }
            Divider(color = t.border)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (searchHits.isEmpty()) {
                    Text(
                        text = "未找到匹配的已发布文档。",
                        fontSize = 13.sp,
                        color = t.textMuted,
                        modifier = Modifier.padding(8.dp),
                    )
                } else {
                    for (hit in searchHits) {
                        val isSelected = hit.docId == selectedDocId
                        val interaction = remember(hit.docId) { MutableInteractionSource() }
                        val hovered by interaction.collectIsHoveredAsState()
                        val bg = when {
                            isSelected -> t.selectedSurface
                            hovered -> t.hoverSurface
                            else -> t.subtleSurface
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(bg, RoundedCornerShape(7.dp))
                                .hoverable(interaction)
                                .clickable(interactionSource = interaction, indication = null) { onSelectDoc(hit.docId) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = hit.title,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSelected) t.primary else t.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (hit.path.isNotEmpty()) {
                                Text(
                                    text = hit.path.joinToString(" / "),
                                    fontSize = 11.sp,
                                    color = t.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            hit.snippets.firstOrNull()?.let { snippet ->
                                Text(
                                    text = snippet,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = t.textSecondary,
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
                    .background(t.dangerBg, RoundedCornerShape(8.dp))
                    .border(1.dp, t.dangerText.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("目录加载失败：$navError", fontSize = 12.sp, color = t.dangerText)
                PluginButton(
                    text = "重试",
                    onClick = onRetryNav,
                    variant = PluginButtonVariant.OUTLINE,
                    height = 28.dp,
                )
            }
        } else if (nav != null && nav.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    text = "该课程暂未发布任何课程文档资料。",
                    fontSize = 13.sp,
                    color = t.textMuted,
                )
            }
        } else if (nav != null) {
            Text(
                text = "文档目录 · 共 ${nav.totalDocCount()} 篇",
                style = tnumTextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.textMuted,
                ),
            )
            Divider(color = t.border)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (node in nav.items) {
                    DocNavTreeNodeView(
                        node = node,
                        depth = 0,
                        selectedDocId = selectedDocId,
                        collapsedNodeIds = collapsedNodeIds,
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
    onToggleExpand: (String) -> Unit,
    onSelectDoc: (String) -> Unit,
) {
    val t = pluginUiTokens()
    val hasChildren = node.children.isNotEmpty()
    val isExpanded = node.id !in collapsedNodeIds
    val isSelected = node.docId != null && node.docId == selectedDocId
    val isFolder = node.kind == CourseDocNodeKind.CATEGORY || hasChildren

    val interaction = remember(node.id) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        isSelected -> t.selectedSurface
        hovered -> t.hoverSurface
        else -> Color.Transparent
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (depth.coerceAtMost(5) * 14).dp)
                .defaultMinSize(minHeight = 32.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(bg, RoundedCornerShape(6.dp))
                .hoverable(interaction)
                .clickable(interactionSource = interaction, indication = null) {
                    if (node.docId != null) {
                        onSelectDoc(node.docId)
                    } else if (hasChildren) {
                        onToggleExpand(node.id)
                    }
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (isFolder || hasChildren) {
                val chevron = if (hasChildren && isExpanded) "▾" else "▸"
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .then(
                            if (hasChildren) {
                                Modifier.clickable { onToggleExpand(node.id) }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = chevron,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) t.primary else t.textMuted,
                    )
                }
            } else {
                Box(
                    modifier = Modifier.size(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .background(
                                if (isSelected) t.primary else t.borderStrong,
                                CircleShape,
                            ),
                    )
                }
            }
            Text(
                text = node.title,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = when {
                    isSelected -> FontWeight.SemiBold
                    isFolder -> FontWeight.Medium
                    else -> FontWeight.Normal
                },
                color = when {
                    isSelected -> t.primary
                    isFolder && node.docId == null -> t.textSecondary
                    else -> t.textPrimary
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
                    // 限制阅读列最大宽度 760dp，提升长文扫视体验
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

                        // 文档头部与快捷操作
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
                                    onClick = { onRetryDetail(detail.docId) },
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !loading,
                                    height = 32.dp,
                                )
                                PluginButton(
                                    text = "在浏览器打开",
                                    onClick = { onOpenInBrowser(detail.webUrl) },
                                    variant = PluginButtonVariant.OUTLINE,
                                    height = 32.dp,
                                )
                            }
                        }

                        // 顶部附件列表
                        if (detail.attachments.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "课程资料附件 (${detail.attachments.size})",
                                    style = tnumTextStyle(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = t.textPrimary,
                                    ),
                                )
                                for (att in detail.attachments) {
                                    val dlKey = HomeworkController.docDownloadKey(courseId, detail.docId, att)
                                    DocAttachmentRow(
                                        attachment = att,
                                        dlState = uiState.downloadStates[dlKey],
                                        onDownload = { onDownloadAsset(detail.docId, att) },
                                    )
                                }
                            }
                        }

                        Divider(color = t.border)

                        // 正文富文本块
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

                        // 内嵌图片下载区
                        if (detail.images.isNotEmpty()) {
                            Divider(color = t.border)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "文档内嵌图片 (${detail.images.size})",
                                    style = tnumTextStyle(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = t.textSecondary,
                                    ),
                                )
                                for (img in detail.images) {
                                    val dlKey = HomeworkController.docDownloadKey(courseId, detail.docId, img)
                                    DocAttachmentRow(
                                        attachment = img,
                                        dlState = uiState.downloadStates[dlKey],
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
}

@Composable
private fun RenderCourseDocBlock(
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (link in block.links) {
                            PluginFilterChip(
                                label = "链接：${link.label}",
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
                        Text(
                            text = "•",
                            fontSize = 15.sp,
                            lineHeight = 26.sp,
                            color = t.primary,
                            fontWeight = FontWeight.Bold,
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
                                .background(
                                    if (task.checked) t.successDot else t.card,
                                    RoundedCornerShape(4.dp),
                                )
                                .then(
                                    if (task.checked) {
                                        Modifier
                                    } else {
                                        Modifier.border(1.5.dp, t.borderStrong, RoundedCornerShape(4.dp))
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (task.checked) {
                                Text(
                                    text = "✓",
                                    fontSize = 11.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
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
                // 30dp 顶部代码块标题条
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
                block.title?.let {
                    Text(
                        text = it,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                    )
                }
                if (block.text.isNotBlank()) {
                    Text(
                        text = block.text,
                        fontSize = 14.sp,
                        lineHeight = 23.sp,
                        color = t.textPrimary,
                    )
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
        is CourseDocBlock.Table -> {
            CourseDocTableBlock(headers = block.headers, rows = block.rows)
        }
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
        CourseDocBlock.HorizontalRule -> {
            Divider(color = t.border)
        }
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
            headers.getOrNull(col)?.let { cell ->
                maxUnits = maxOf(maxUnits, estimateTextUnits(cell))
            }
            for (row in rows) {
                row.getOrNull(col)?.let { cell ->
                    maxUnits = maxOf(maxUnits, estimateTextUnits(cell))
                }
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
                    modifier = Modifier
                        .background(t.subtleSurface)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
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
                            modifier = Modifier
                                .width(columnWidths[col])
                                .widthIn(min = 110.dp, max = 280.dp),
                        )
                    }
                }
                Divider(color = t.border)
            }
            rows.forEachIndexed { idx, row ->
                val rowBg = if (idx % 2 == 1) t.subtleSurface.copy(alpha = 0.55f) else t.card
                Row(
                    modifier = Modifier
                        .background(rowBg)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (col in 0 until columnCount) {
                        Text(
                            text = row.getOrNull(col).orEmpty(),
                            style = tnumTextStyle(
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = t.textPrimary,
                            ),
                            modifier = Modifier
                                .width(columnWidths[col])
                                .widthIn(min = 110.dp, max = 280.dp),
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

@Composable
private fun DocAttachmentRow(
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
