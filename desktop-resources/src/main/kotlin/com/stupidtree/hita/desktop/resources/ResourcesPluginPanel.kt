package com.stupidtree.hita.desktop.resources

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import javax.swing.SwingUtilities

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ResourcesPluginPanel(
    controller: ResourcesController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var teacherInput by remember { mutableStateOf(uiState.teacherQuery) }
    var rainQueryInput by remember { mutableStateOf(uiState.rainQuery) }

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
    val tabItems = remember {
        ResourcesTab.entries.map { tab -> SegmentedTabItem(key = tab, label = tab.label) }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. 固定顶部控制栏（分段标签 + 状态徽章 + 2.dp 非抖动进度条）
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginSegmentedTabs(
                    items = tabItems,
                    selected = uiState.activeTab,
                    onSelect = { if (!uiState.busy) controller.selectTab(it) },
                )
                PluginBadge(
                    text = "公开校园资源免登录直连",
                    tone = PluginBadgeTone.SUCCESS,
                    showDot = true,
                )
            }
            Divider(color = t.border, thickness = 1.dp)
            PluginAsyncProgressLine(busy = uiState.busy)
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

        // 2. 可滚动主体区
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (uiState.activeTab) {
                ResourcesTab.TEACHERS -> {
                    Text(
                        text = "哈工大教师个人主页检索（homepage.hit.edu.cn）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginTextField(
                            value = teacherInput,
                            onValueChange = { teacherInput = it },
                            placeholder = "输入教师姓名（支持逗号分隔）",
                            modifier = Modifier.weight(1f),
                            enabled = !uiState.busy,
                            height = 34.dp,
                            allowClear = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    if (!uiState.busy && teacherInput.isNotBlank()) {
                                        controller.searchTeachers(teacherInput)
                                    }
                                },
                            ),
                        )
                        PluginButton(
                            text = "检索教师",
                            onClick = { controller.searchTeachers(teacherInput) },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy && teacherInput.isNotBlank(),
                            height = 34.dp,
                        )
                        if (teacherInput.isNotBlank()) {
                            PluginButton(
                                text = "拼音检索页",
                                onClick = { controller.openPhoneticFallback() },
                                variant = PluginButtonVariant.OUTLINE,
                                height = 34.dp,
                            )
                        }
                    }

                    if (uiState.teachers.isNotEmpty()) {
                        Divider(color = t.border, thickness = 1.dp)
                        uiState.teachers.forEach { teacher ->
                            val selected = uiState.selectedTeacherDetail?.summary?.id == teacher.id
                            val interaction = remember(teacher.id) { MutableInteractionSource() }
                            val hovered by interaction.collectIsHoveredAsState()
                            val rowShape = RoundedCornerShape(10.dp)
                            val rowBg = when {
                                selected -> t.selectedSurface
                                hovered -> t.hoverSurface
                                else -> t.card
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                                    .clip(rowShape)
                                    .background(rowBg, rowShape)
                                    .then(
                                        if (!selected) {
                                            Modifier.border(1.dp, t.border, rowShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .hoverable(interaction)
                                    .clickable(
                                        interactionSource = interaction,
                                        indication = null,
                                        enabled = !uiState.busy,
                                    ) { controller.selectTeacher(teacher) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (selected) t.primary else Color.Transparent),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = teacher.name,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) t.primary else t.textPrimary,
                                    )
                                    teacher.department?.let {
                                        Text(it, fontSize = 12.sp, color = t.textSecondary)
                                    }
                                }
                                PluginButton(
                                    text = "浏览器打开",
                                    onClick = { controller.openTeacherProfile(teacher) },
                                    variant = PluginButtonVariant.OUTLINE,
                                )
                            }
                        }
                    }

                    uiState.selectedTeacherDetail?.let { detail ->
                        val detailShape = RoundedCornerShape(10.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(detailShape)
                                .background(t.subtleSurface, detailShape)
                                .border(1.dp, t.border, detailShape)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = detail.summary.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = t.textPrimary,
                            )
                            val badges = listOfNotNull(detail.position, detail.post, detail.label)
                            if (badges.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    badges.forEach { badge ->
                                        PluginBadge(
                                            text = badge,
                                            tone = PluginBadgeTone.INFO,
                                        )
                                    }
                                }
                            }
                            detail.describe?.let {
                                Text(it, fontSize = 13.sp, lineHeight = 20.sp, color = t.textPrimary)
                            }
                            if (detail.contacts.isNotEmpty()) {
                                detail.contacts.forEach { c ->
                                    Text(
                                        text = "• $c",
                                        fontSize = 12.sp,
                                        color = t.textSecondary,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                            detail.sections.forEach { sec ->
                                Divider(color = t.border, thickness = 1.dp)
                                Text(sec.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                                Text(sec.content, fontSize = 12.sp, lineHeight = 19.sp, color = t.textSecondary)
                            }
                        }
                    }
                }

                ResourcesTab.RAIN_CLASSROOM -> {
                    Text(
                        text = "深圳雨课堂 Pro 公开课程目录（course.hitsz.edu.cn）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginTextField(
                            value = rainQueryInput,
                            onValueChange = { rainQueryInput = it },
                            placeholder = "搜索公开 MOOC / SPOC 课程名称",
                            modifier = Modifier.weight(1f),
                            enabled = !uiState.busy,
                            height = 34.dp,
                            allowClear = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    if (!uiState.busy) {
                                        controller.loadRainCatalog(rainQueryInput, uiState.selectedClassifyId)
                                    }
                                },
                            ),
                        )
                        PluginButton(
                            text = "查询目录",
                            onClick = { controller.loadRainCatalog(rainQueryInput, uiState.selectedClassifyId) },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                            height = 34.dp,
                        )
                    }

                    if (uiState.rainClassifies.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PluginFilterChip(
                                text = "全部",
                                selected = uiState.selectedClassifyId == null,
                                enabled = !uiState.busy,
                                onClick = { controller.loadRainCatalog(rainQueryInput, null) },
                            )
                            uiState.rainClassifies.forEach { c ->
                                PluginFilterChip(
                                    text = c.name,
                                    selected = uiState.selectedClassifyId == c.id,
                                    enabled = !uiState.busy,
                                    onClick = { controller.loadRainCatalog(rainQueryInput, c.id) },
                                )
                            }
                        }
                    }

                    uiState.rainCourses.forEach { course ->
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
                                    text = course.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = t.textPrimary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (course.classroomId != null) {
                                        PluginButton(
                                            text = "详情",
                                            onClick = { controller.selectRainCourse(course) },
                                            variant = PluginButtonVariant.OUTLINE,
                                            enabled = !uiState.busy,
                                        )
                                    }
                                    PluginButton(
                                        text = "打开",
                                        onClick = { controller.openRainCoursePage(course) },
                                        variant = PluginButtonVariant.OUTLINE,
                                    )
                                }
                            }
                            val meta = listOfNotNull(
                                course.teacherName?.let { "主讲：$it" },
                                course.sellTypeName,
                                course.categories.takeIf { it.isNotEmpty() }?.joinToString("/"),
                                "学习人数 ${course.enrollCount}",
                            ).joinToString(" · ")
                            Text(
                                text = meta,
                                fontSize = 12.sp,
                                color = t.textMuted,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                            course.shortIntro?.let {
                                Text(
                                    text = it,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = t.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    uiState.selectedRainDetail?.let { detail ->
                        val detailShape = RoundedCornerShape(10.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(detailShape)
                                .background(t.selectedSurface, detailShape)
                                .border(1.dp, t.primaryBorder, detailShape)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "课程详情 · ${detail.name}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = t.textPrimary,
                            )
                            val stats = listOfNotNull(
                                detail.teachers.takeIf { it.isNotEmpty() }?.let { "教师：${it.joinToString("、")}" },
                                detail.credit?.let { "学分：$it" },
                                detail.hours?.let { "学时：$it" },
                            ).joinToString(" · ")
                            if (stats.isNotEmpty()) {
                                Text(
                                    text = stats,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = t.primary,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                            detail.description?.let {
                                Text(it, fontSize = 13.sp, lineHeight = 20.sp, color = t.textPrimary)
                            }
                        }
                    }
                }

                ResourcesTab.SOFTWARE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "哈工大正版软件与校验平台（zb.hit.edu.cn）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        PluginButton(
                            text = "刷新列表",
                            onClick = { controller.loadSoftwareCatalog(uiState.selectedSoftwareCategory) },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !uiState.busy,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ResourcesClient.SOFTWARE_CATEGORIES.forEach { (catId, label) ->
                            PluginFilterChip(
                                text = label,
                                selected = uiState.selectedSoftwareCategory == catId,
                                enabled = !uiState.busy,
                                onClick = { controller.loadSoftwareCatalog(catId) },
                            )
                        }
                    }

                    uiState.softwareItems.forEach { item ->
                        val shape = RoundedCornerShape(10.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(t.card, shape)
                                .border(1.dp, t.border, shape)
                                .clickable(enabled = !uiState.busy) { controller.selectSoftware(item) }
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = item.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = t.textPrimary,
                                )
                                item.category?.let {
                                    Text(it, fontSize = 12.sp, color = t.textMuted)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PluginButton(
                                    text = "查看 MD5",
                                    onClick = { controller.selectSoftware(item) },
                                    variant = PluginButtonVariant.OUTLINE,
                                    enabled = !uiState.busy,
                                )
                                PluginButton(
                                    text = "官网下载",
                                    onClick = { controller.openSoftwareDetailPage(item) },
                                    variant = PluginButtonVariant.OUTLINE,
                                )
                            }
                        }
                    }

                    uiState.selectedSoftwareDetail?.let { detail ->
                        val detailShape = RoundedCornerShape(10.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(detailShape)
                                .background(t.subtleSurface, detailShape)
                                .border(1.dp, t.border, detailShape)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${detail.item.title} · 版本与 MD5 校验",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = t.textPrimary,
                            )
                            if (detail.versions.isEmpty()) {
                                Text(
                                    text = "未在该详情页解析到内嵌版本清单，可点击「官网下载」查看。",
                                    fontSize = 12.sp,
                                    color = t.textMuted,
                                )
                            } else {
                                detail.versions.forEach { ver ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = ver.versionName,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = t.textPrimary,
                                                style = TextStyle(fontFeatureSettings = "tnum"),
                                            )
                                            ver.md5?.let { md5 ->
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text("MD5:", fontSize = 12.sp, color = t.textMuted)
                                                    Text(
                                                        text = md5,
                                                        fontSize = 12.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = t.textSecondary,
                                                    )
                                                }
                                            }
                                        }
                                        ver.md5?.let { md5 ->
                                            Spacer(Modifier.width(8.dp))
                                            PluginButton(
                                                text = "复制 MD5",
                                                onClick = { controller.copyText(md5, "${ver.versionName} MD5") },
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
        }
    }
}
