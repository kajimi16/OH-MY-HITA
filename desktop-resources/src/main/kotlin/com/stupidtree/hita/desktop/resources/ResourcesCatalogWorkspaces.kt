package com.stupidtree.hita.desktop.resources

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun RainClassroomWorkspace(
    uiState: ResourcesUiState,
    rainQueryInput: String,
    onRainQueryChanged: (String) -> Unit,
    controller: ResourcesController,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PluginCard(padding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        onValueChange = onRainQueryChanged,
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
                        onSubmit = {
                            if (!uiState.busy) {
                                controller.loadRainCatalog(rainQueryInput, uiState.selectedClassifyId)
                            }
                        },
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
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(uiState.rainCourses, key = RainCourseSummary::productId) { course ->
                PluginCard(padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            style = tnumTextStyle(fontSize = 12.sp, color = t.textMuted),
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
            }

            uiState.selectedRainDetail?.let { detail ->
                item(key = "rain-detail-${detail.classroomId}") {
                    PluginCard(
                        padding = PaddingValues(14.dp),
                        backgroundColor = t.selectedSurface,
                        borderColor = t.primaryBorder,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                    style = tnumTextStyle(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = t.primary,
                                    ),
                                )
                            }
                            detail.description?.let {
                                Text(it, fontSize = 13.sp, lineHeight = 20.sp, color = t.textPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SoftwareWorkspace(
    uiState: ResourcesUiState,
    controller: ResourcesController,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PluginCard(padding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(uiState.softwareItems, key = LicensedSoftwareItem::softwareId) { item ->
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
                item(key = "software-detail-${detail.item.softwareId}") {
                    PluginCard(
                        padding = PaddingValues(14.dp),
                        backgroundColor = t.subtleSurface,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                style = tnumTextStyle(
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = t.textPrimary,
                                                ),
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
