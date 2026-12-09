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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.homework.model.CourseDocNavNode
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocNodeKind
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun DocNavigationSidebar(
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
                        DocSearchHitRow(
                            hit = hit,
                            isSelected = hit.docId == selectedDocId,
                            onSelect = { onSelectDoc(hit.docId) },
                        )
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
            Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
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
private fun DocSearchHitRow(
    hit: CourseDocSearchHit,
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    val t = pluginUiTokens()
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
            .clickable(interactionSource = interaction, indication = null, onClick = onSelect)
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
                        .then(if (hasChildren) Modifier.clickable { onToggleExpand(node.id) } else Modifier),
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
                Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .background(if (isSelected) t.primary else t.borderStrong, CircleShape),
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
