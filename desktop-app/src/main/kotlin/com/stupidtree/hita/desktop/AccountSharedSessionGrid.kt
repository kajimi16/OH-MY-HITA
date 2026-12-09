package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import com.stupidtree.hita.desktop.host.RegisteredDesktopPanel

private val EAS_REUSE_PLUGIN_DESCRIPTIONS = linkedMapOf(
    "com.stupidtree.hita.desktop.eas.hitsz" to "学期课表拉取与同步",
    "com.stupidtree.hita.desktop.score" to "成绩单与绩点统计",
    "com.stupidtree.hita.desktop.eas.advanced" to "培养方案与选课工具",
    "com.stupidtree.hita.desktop.campus" to "空教室与校园生活服务",
    "com.stupidtree.hita.desktop.resources" to "课程资料与教学资源",
    "com.stupidtree.hita.desktop.career" to "校园招聘与宣讲会",
)

@Composable
internal fun CrossPluginReuseCard(
    installedPlugins: List<InstalledPluginInfo>,
    connected: Boolean,
) {
    val palette = DesktopDesign.palette
    val installedById = remember(installedPlugins) {
        installedPlugins.associateBy { it.record.id.trim() }
    }
    val supportedInstalled = remember(installedById) {
        EAS_REUSE_PLUGIN_DESCRIPTIONS.keys.mapNotNull { id ->
            installedById[id]?.let { info -> info to EAS_REUSE_PLUGIN_DESCRIPTIONS.getValue(id) }
        }
    }

    DesktopCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "全局会话自动复用",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "已安装的教务与校园扩展会自动共享此处认证状态，无需在各个面板重复登录。",
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                }
                DesktopBadge(
                    text = if (connected) "已就绪 · ${supportedInstalled.size} 项" else "未登录 · ${supportedInstalled.size} 项",
                    accent = if (connected) palette.successText else palette.textSecondary,
                    backgroundColor = if (connected) palette.successBg else palette.subtleSurface,
                    dotColor = if (connected) palette.successDot else palette.textMuted,
                )
            }

            if (supportedInstalled.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = "当前尚未安装支持全局教务免密复用的扩展，可在「插件中心 → 在线市场」按需安装。",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                    )
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val twoColumn = maxWidth >= 580.dp
                    if (twoColumn) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            supportedInstalled.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    pair.forEach { (info, desc) ->
                                        PluginReuseTile(
                                            info = info,
                                            description = desc,
                                            connected = connected,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            supportedInstalled.forEach { (info, desc) ->
                                PluginReuseTile(
                                    info = info,
                                    description = desc,
                                    connected = connected,
                                    modifier = Modifier.fillMaxWidth(),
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
private fun PluginReuseTile(
    info: InstalledPluginInfo,
    description: String,
    connected: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    Row(
        modifier = modifier
            .background(palette.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DesktopPluginBadge(
            pluginId = info.record.id,
            label = info.displayName,
            size = 32.dp,
            selected = connected,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = info.displayName,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = description,
                fontSize = 11.5.sp,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DesktopBadge(
            text = if (connected) "已就绪 · 自动免密复用" else "待登录后自动启用",
            accent = if (connected) palette.successText else palette.textSecondary,
            backgroundColor = if (connected) palette.successBg else palette.card,
            dotColor = if (connected) palette.successDot else palette.textMuted,
        )
    }
}

/**
 * 侧边栏手动置顶管理对话框：显式勾选、取消及调整置顶顺序。
 */
@Composable
internal fun ManagePinnedPanelsDialog(
    pluginPanels: List<RegisteredDesktopPanel>,
    pinnedPanelIds: List<String>,
    maxPinned: Int = DesktopConfig.MAX_PINNED_PANEL_IDS,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val panelById = remember(pluginPanels) { pluginPanels.associateBy { it.entry.id } }
    var draftPinned by remember(pluginPanels, pinnedPanelIds, maxPinned) {
        mutableStateOf(
            DesktopConfig.normalizePanelIds(
                pinnedPanelIds.filter { it in panelById },
                maxPinned,
            ),
        )
    }
    val pinnedPanels = remember(draftPinned, panelById) {
        draftPinned.mapNotNull { panelById[it] }
    }
    val pinnedSet = remember(draftPinned) { draftPinned.toSet() }
    val unpinnedPanels = remember(pluginPanels, pinnedSet) {
        pluginPanels.filterNot { it.entry.id in pinnedSet }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "管理侧边栏置顶",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                DesktopBadge(
                    text = "已置顶 ${draftPinned.size} / $maxPinned",
                    accent = if (draftPinned.isNotEmpty()) palette.primary else palette.textSecondary,
                    backgroundColor = if (draftPinned.isNotEmpty()) palette.primarySoft else palette.subtleSurface,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .widthIn(min = 460.dp, max = 520.dp)
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "固定常用扩展到侧边栏顶部并自由调整顺序，日常点击切换面板不会再打乱列表。",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "已置顶 (${pinnedPanels.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TabularNumeralStyle,
                        color = palette.textSecondary,
                    )
                    if (pinnedPanels.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = "暂未置顶任何扩展，从下方列表中点击「置顶」即可添加。",
                                fontSize = 12.sp,
                                color = palette.textMuted,
                            )
                        }
                    } else {
                        pinnedPanels.forEachIndexed { idx, panel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.selectedSurface.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .border(1.dp, palette.primaryBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DesktopPluginBadge(
                                    pluginId = panel.pluginId,
                                    label = panel.entry.title,
                                    size = 26.dp,
                                    selected = true,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = panel.entry.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = panel.pluginName,
                                        fontSize = 11.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                DesktopGhostButton(
                                    text = "上移",
                                    enabled = idx > 0,
                                    onClick = {
                                        if (idx > 0) {
                                            val mutable = draftPinned.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx - 1, item)
                                            draftPinned = mutable
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                                )
                                DesktopGhostButton(
                                    text = "下移",
                                    enabled = idx < pinnedPanels.lastIndex,
                                    onClick = {
                                        if (idx < pinnedPanels.lastIndex) {
                                            val mutable = draftPinned.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx + 1, item)
                                            draftPinned = mutable
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                                )
                                DesktopGhostButton(
                                    text = "取消置顶",
                                    color = palette.dangerText,
                                    onClick = {
                                        draftPinned = draftPinned.filterNot { it == panel.entry.id }
                                    },
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    if (unpinnedPanels.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "可置顶扩展 (${unpinnedPanels.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TabularNumeralStyle,
                            color = palette.textSecondary,
                        )
                        unpinnedPanels.forEach { panel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.subtleSurface.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DesktopPluginBadge(
                                    pluginId = panel.pluginId,
                                    label = panel.entry.title,
                                    size = 26.dp,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = panel.entry.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = panel.pluginName,
                                        fontSize = 11.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                DesktopSecondaryButton(
                                    text = if (draftPinned.size < maxPinned) "置顶" else "已达上限",
                                    enabled = draftPinned.size < maxPinned,
                                    onClick = {
                                        if (draftPinned.size < maxPinned && panel.entry.id !in draftPinned) {
                                            draftPinned = draftPinned + panel.entry.id
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            DesktopGhostButton(text = "取消", onClick = onDismiss)
        },
        confirmButton = {
            DesktopPrimaryButton(
                text = "保存置顶",
                icon = DesktopIcons.Check,
                onClick = { onSave(DesktopConfig.normalizePanelIds(draftPinned, maxPinned)) },
            )
        },
    )
}
