package com.stupidtree.hita.desktop.career

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginStatusBadge
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import javax.swing.SwingUtilities

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CareerPluginPanel(
    controller: CareerController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }

    DisposableEffect(controller) {
        val unsubscribe = controller.addListener { next ->
            if (SwingUtilities.isEventDispatchThread()) {
                uiState = next
            } else {
                SwingUtilities.invokeLater { uiState = next }
            }
        }
        onDispose { unsubscribe() }
    }

    val t = pluginUiTokens()
    val keyword = uiState.searchKeyword.trim().lowercase()
    val tabItems = remember {
        CareerTab.entries.map { tab -> SegmentedTabItem(key = tab, label = tab.label) }
    }
    val jobTypeTabs = remember {
        listOf(
            SegmentedTabItem(key = "0", label = "校园招聘"),
            SegmentedTabItem(key = "1", label = "实习 / 社招"),
        )
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. 固定顶部控制区（分段标签 + 过滤输入 + 2.dp 非抖动进度条）
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginSegmentedTabs(
                        items = tabItems,
                        selected = uiState.activeTab,
                        onSelect = { if (!uiState.busy) controller.selectTab(it) },
                    )
                    PluginStatusBadge(
                        text = "已同步 ${uiState.agendaSyncedCount} 场至日程",
                        accent = t.infoText,
                        backgroundColor = t.infoBg,
                        dotColor = if (uiState.agendaSyncedCount > 0) t.successDot else null,
                        tabular = true,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "就业网官网",
                        onClick = { controller.openJobPortal() },
                        variant = PluginButtonVariant.OUTLINE,
                    )
                    PluginButton(
                        text = "刷新当前",
                        onClick = { controller.refreshActiveTab() },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                    )
                }
            }

            PluginTextField(
                value = uiState.searchKeyword,
                onValueChange = { controller.updateSearchKeyword(it) },
                placeholder = "按企业、标题、城市或地点过滤",
                allowClear = true,
                height = 34.dp,
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                Divider(color = t.border, thickness = 1.dp)
                PluginAsyncProgressLine(busy = uiState.busy)
            }
        }

        val bannerText = when {
            !uiState.errorMessage.isNullOrBlank() -> uiState.errorMessage
            uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage
            !uiState.infoMessage.isNullOrBlank() -> uiState.infoMessage
            else -> null
        }
        if (!bannerText.isNullOrBlank()) {
            PluginBanner(
                text = bannerText,
                tone = if (!uiState.errorMessage.isNullOrBlank()) PluginBadgeTone.DANGER else PluginBadgeTone.INFO,
            )
        }

        // 2. 可滚动主体内容区（无多余外层嵌套边框卡片）
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (uiState.activeTab) {
                CareerTab.TALKS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PluginButton(
                                text = "上月",
                                onClick = { controller.shiftMonth(-1) },
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                            )
                            Text(
                                text = uiState.yearMonth,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = t.textPrimary,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                            PluginButton(
                                text = "下月",
                                onClick = { controller.shiftMonth(1) },
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !uiState.busy,
                            )
                        }
                        val filteredCount = uiState.talks.count { talk ->
                            keyword.isEmpty() ||
                                talk.title.lowercase().contains(keyword) ||
                                talk.company.lowercase().contains(keyword) ||
                                (talk.venue?.lowercase()?.contains(keyword) == true)
                        }
                        Text(
                            text = "本月 $filteredCount 场 · 未来 14 天内自动同步到今日日程",
                            fontSize = 12.sp,
                            color = t.textMuted,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }

                    val filtered = uiState.talks.filter { talk ->
                        keyword.isEmpty() ||
                            talk.title.lowercase().contains(keyword) ||
                            talk.company.lowercase().contains(keyword) ||
                            (talk.venue?.lowercase()?.contains(keyword) == true)
                    }
                    if (filtered.isEmpty()) {
                        EmptyStateCard("本月暂无匹配的专场宣讲会，可点击「刷新当前」或切换月份。")
                    } else {
                        filtered.forEach { talk ->
                            val shape = RoundedCornerShape(10.dp)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(t.card, shape)
                                    .border(1.dp, t.border, shape)
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = talk.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = t.textPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    talk.format?.takeIf { it.isNotBlank() }?.let { fmt ->
                                        PluginBadge(
                                            text = fmt,
                                            tone = PluginBadgeTone.NEUTRAL,
                                        )
                                    }
                                }
                                Text(
                                    text = "${talk.date} ${talk.timeRangeText}" +
                                        (talk.venue?.let { " · 场地：$it" } ?: ""),
                                    fontSize = 13.sp,
                                    color = t.primary,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                val meta = listOfNotNull(
                                    talk.company.takeIf { it.isNotBlank() },
                                    talk.industry,
                                    talk.companyScale,
                                    talk.capacity?.let { "容纳 $it 人" },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        fontSize = 12.sp,
                                        color = t.textSecondary,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                        }
                    }
                }

                CareerTab.RECRUITMENTS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginSegmentedTabs(
                            items = jobTypeTabs,
                            selected = uiState.jobType,
                            onSelect = { if (!uiState.busy) controller.refreshRecruitments(it) },
                        )
                    }

                    val filtered = uiState.recruitments.filter { item ->
                        keyword.isEmpty() ||
                            item.title.lowercase().contains(keyword) ||
                            item.company.lowercase().contains(keyword) ||
                            (item.city?.lowercase()?.contains(keyword) == true)
                    }
                    if (filtered.isEmpty()) {
                        EmptyStateCard("暂无匹配的公开招聘信息。")
                    } else {
                        filtered.forEach { job ->
                            val shape = RoundedCornerShape(10.dp)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(t.card, shape)
                                    .border(1.dp, t.border, shape)
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (job.pinned) {
                                        PluginBadge(
                                            text = "置顶",
                                            tone = PluginBadgeTone.URGENT,
                                        )
                                    }
                                    Text(
                                        text = job.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = t.textPrimary,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    job.publishedAt?.let {
                                        Text(
                                            text = it,
                                            fontSize = 12.sp,
                                            color = t.textMuted,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                }
                                val meta = listOfNotNull(
                                    job.company.takeIf { it.isNotBlank() },
                                    listOfNotNull(job.province, job.city).distinct().joinToString(" "),
                                    job.companyNature,
                                    job.degreeTags.takeIf { it.isNotEmpty() }?.joinToString("/"),
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        fontSize = 12.sp,
                                        color = t.primary,
                                    )
                                }
                                val window = listOfNotNull(job.startDate, job.endDate).joinToString(" ~ ")
                                val extra = listOfNotNull(
                                    window.takeIf { it.isNotBlank() }?.let { "时间：$it" },
                                    job.applyChannel?.let { "投递：$it" },
                                ).joinToString(" · ")
                                if (extra.isNotBlank()) {
                                    Text(
                                        text = extra,
                                        fontSize = 12.sp,
                                        color = t.textSecondary,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                        }
                    }
                }

                CareerTab.NOTICES -> {
                    val filtered = uiState.notices.filter {
                        keyword.isEmpty() || it.title.lowercase().contains(keyword)
                    }
                    if (filtered.isEmpty()) {
                        EmptyStateCard("暂无匹配的就业通知。")
                    } else {
                        filtered.forEach { notice ->
                            val shape = RoundedCornerShape(10.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(t.card, shape)
                                    .border(1.dp, t.border, shape)
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (notice.pinned) {
                                            PluginBadge(
                                                text = "置顶",
                                                tone = PluginBadgeTone.URGENT,
                                            )
                                        }
                                        Text(
                                            text = notice.title,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = t.textPrimary,
                                        )
                                    }
                                    notice.publishedAt?.let {
                                        Text(
                                            text = "发布日期：$it",
                                            fontSize = 12.sp,
                                            color = t.textMuted,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                }
                                val openTarget = notice.targetUrl?.let { raw ->
                                    if (raw.startsWith("/")) "${CareerClient.JOB_BASE_URL}$raw" else raw
                                }
                                if (openTarget != null) {
                                    PluginButton(
                                        text = "查看",
                                        onClick = { controller.openUrl(openTarget, "通知详情") },
                                        variant = PluginButtonVariant.OUTLINE,
                                    )
                                }
                            }
                        }
                    }
                }

                CareerTab.LECTURES -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "校区官网公开学术讲座预告",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        PluginButton(
                            text = "讲座主页",
                            onClick = { controller.openLecturesPortal() },
                            variant = PluginButtonVariant.OUTLINE,
                        )
                    }
                    val filtered = uiState.lectures.filter {
                        keyword.isEmpty() || it.title.lowercase().contains(keyword)
                    }
                    if (filtered.isEmpty()) {
                        EmptyStateCard("暂无匹配的公开讲座，请点击「刷新当前」。")
                    } else {
                        filtered.forEach { lec ->
                            val shape = RoundedCornerShape(10.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(t.card, shape)
                                    .border(1.dp, t.border, shape)
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = lec.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = t.textPrimary,
                                    )
                                    lec.publishDate?.let {
                                        Text(
                                            text = "发布日期：$it",
                                            fontSize = 12.sp,
                                            color = t.textMuted,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                        )
                                    }
                                }
                                PluginButton(
                                    text = "查看详情",
                                    onClick = { controller.openUrl(lec.url, "讲座详情") },
                                    variant = PluginButtonVariant.OUTLINE,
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
private fun EmptyStateCard(message: String) {
    val t = pluginUiTokens()
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.subtleSurface, shape)
            .border(1.dp, t.border, shape)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            fontSize = 13.sp,
            color = t.textSecondary,
        )
    }
}
