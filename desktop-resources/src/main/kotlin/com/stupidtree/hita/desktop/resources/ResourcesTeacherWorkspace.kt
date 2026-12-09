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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginEmptyState
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun TeacherWorkspace(
    uiState: ResourcesUiState,
    teacherInput: String,
    onTeacherInputChanged: (String) -> Unit,
    controller: ResourcesController,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PluginCard(padding = 12.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginTextField(
                    value = teacherInput,
                    onValueChange = onTeacherInputChanged,
                    placeholder = "输入教师姓名（支持中英文逗号分隔多个）",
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
                    onSubmit = {
                        if (!uiState.busy && teacherInput.isNotBlank()) {
                            controller.searchTeachers(teacherInput)
                        }
                    },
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
        }

        if (uiState.teachers.isEmpty() && uiState.selectedTeacherDetail == null) {
            PluginEmptyState(
                title = "哈工大教师个人主页聚合检索",
                description = "输入教师姓名后，将自动聚合主页头像、职称头衔、学科与研究方向、脱敏还原后的真实邮箱、电话、以及「基本信息 / 科学研究 / 教学研究 / 论文著作」等全部分栏内容。",
            )
        } else {
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth >= 760.dp
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TeacherCandidateSidebar(
                            teachers = uiState.teachers,
                            selectedId = uiState.selectedTeacherDetail?.summary?.id,
                            busy = uiState.busy,
                            onSelect = { controller.selectTeacher(it) },
                            onOpenBrowser = { controller.openTeacherProfile(it) },
                            modifier = Modifier.width(268.dp).fillMaxHeight(),
                        )
                        TeacherProfileDetailPane(
                            detail = uiState.selectedTeacherDetail,
                            controller = controller,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TeacherCandidateCompactRow(
                            teachers = uiState.teachers,
                            selectedId = uiState.selectedTeacherDetail?.summary?.id,
                            busy = uiState.busy,
                            onSelect = { controller.selectTeacher(it) },
                        )
                        TeacherProfileDetailPane(
                            detail = uiState.selectedTeacherDetail,
                            controller = controller,
                            scrollable = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TeacherCandidateSidebar(
    teachers: List<TeacherSummary>,
    selectedId: String?,
    busy: Boolean,
    onSelect: (TeacherSummary) -> Unit,
    onOpenBrowser: (TeacherSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    PluginCard(
        modifier = modifier,
        padding = 12.dp,
        title = "匹配结果",
        trailing = {
            PluginBadge(text = "${teachers.size} 位", tone = PluginBadgeTone.INFO)
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(teachers, key = TeacherSummary::id) { teacher ->
                val selected = selectedId == teacher.id
                val campus = inferCampusBadge(teacher.department)
                val interaction = remember(teacher.id) { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val shape = RoundedCornerShape(10.dp)
                val bg = when {
                    selected -> t.selectedSurface
                    hovered -> t.hoverSurface
                    else -> t.subtleSurface
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .clip(shape)
                        .background(bg, shape)
                        .border(1.dp, if (selected) t.primaryBorder else t.border, shape)
                        .hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null, enabled = !busy) {
                            onSelect(teacher)
                        }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) t.primary else Color.Transparent),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = teacher.name,
                                    color = if (selected) t.primary else t.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (campus != null) {
                                    PluginBadge(
                                        text = campus,
                                        tone = if (campus == "深圳") PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                                    )
                                }
                            }
                            Text(
                                text = "主页 ↗",
                                color = t.primary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .clickable { onOpenBrowser(teacher) }
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                        teacher.department?.takeIf { it.isNotBlank() }?.let { dept ->
                            Text(
                                text = dept,
                                color = t.textMuted,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeacherCandidateCompactRow(
    teachers: List<TeacherSummary>,
    selectedId: String?,
    busy: Boolean,
    onSelect: (TeacherSummary) -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        teachers.forEach { teacher ->
            val selected = selectedId == teacher.id
            val shape = RoundedCornerShape(10.dp)
            Column(
                modifier = Modifier
                    .widthIn(min = 140.dp, max = 210.dp)
                    .clip(shape)
                    .background(if (selected) t.selectedSurface else t.card, shape)
                    .border(1.dp, if (selected) t.primaryBorder else t.border, shape)
                    .clickable(enabled = !busy) { onSelect(teacher) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = teacher.name,
                    color = if (selected) t.primary else t.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                teacher.department?.let {
                    Text(
                        text = it,
                        color = t.textMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun inferCampusBadge(department: String?): String? {
    val d = department ?: return null
    return when {
        "深圳" in d -> "深圳"
        "威海" in d -> "威海"
        else -> null
    }
}
