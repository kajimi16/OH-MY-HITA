package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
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
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun CreditsAndPlanTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
) {
    val t = pluginUiTokens()
    var gradeInput by remember { mutableStateOf(uiState.profile?.grade.orEmpty()) }
    var versionInput by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("学分进度审计", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    PluginButton(
                        text = "刷新学分进度",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.refreshCreditProgress() },
                    )
                }

                val cp = uiState.creditProgress
                if (cp == null) {
                    Text("尚未加载学分进度。连接网页教务后点击「刷新学分进度」。", fontSize = 13.sp, color = t.textSecondary)
                } else {
                    val s = cp.summary
                    val progress = if (s.requiredCredits > 0.0) {
                        (s.completedCredits / s.requiredCredits).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Text(
                        text = "总要求 ${s.requiredCredits} 学分（${s.requiredCourses} 门） · 已完成 ${s.completedCredits} 学分 · 未完成 ${s.remainingCredits} 学分" +
                            (s.officialGpa?.let { " · 学分绩 $it" } ?: "") +
                            (if (s.rank != null && s.cohortSize != null) " · 排名 ${s.rank}/${s.cohortSize}" else ""),
                        style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary),
                    )
                    LinearProgressIndicator(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = t.primary,
                        backgroundColor = t.subtleSurface,
                    )

                    if (cp.categories.isNotEmpty()) {
                        Text("学分类别要求", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                        for (cat in cp.categories) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("${cat.categoryName}（${cat.propertyName.ifBlank { "-" }}）", fontSize = 12.sp, color = t.textPrimary)
                                Text(
                                    text = "已修 ${cat.completedCredits} / 要求 ${cat.requiredCredits}（余 ${cat.remainingCredits}）",
                                    style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                                )
                            }
                        }
                    }

                    if (cp.modules.isNotEmpty()) {
                        Text("培养方案模块课组（点击查看课程明细）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                        for (mod in cp.modules) {
                            val selected = uiState.selectedModuleId == mod.moduleId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) t.selectedSurface else t.subtleSurface, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (selected) t.primary.copy(alpha = 0.45f) else t.border, RoundedCornerShape(8.dp))
                                    .clickable { controller.selectCreditModule(mod) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = mod.moduleName,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) t.primary else t.textPrimary,
                                )
                                val (badgeText, badgeTone) = when (mod.passed) {
                                    true -> "已达标" to PluginBadgeTone.SUCCESS
                                    false -> "未达标" to PluginBadgeTone.WARNING
                                    null -> "${mod.completedCredits}/${mod.requiredCredits} 学分" to PluginBadgeTone.NEUTRAL
                                }
                                PluginBadge(text = badgeText, tone = badgeTone)
                            }
                        }
                    }

                    if (uiState.selectedModuleCourses.isNotEmpty()) {
                        Text(
                            text = "模块课程明细（${uiState.selectedModuleCourses.size} 门）",
                            style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                        )
                        for (c in uiState.selectedModuleCourses.take(30)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${c.courseCode} ${c.courseName}（${c.credits}学分）",
                                    style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary),
                                )
                                PluginBadge(
                                    text = if (c.taken) "已修 ${c.score.ifBlank { "-" }}" else "未修",
                                    tone = if (c.taken) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                                )
                            }
                        }
                    }
                }
            }
        }

        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("本研培养方案浏览", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginTextField(
                        value = gradeInput,
                        onValueChange = { gradeInput = it },
                        label = "年级代码（可选）",
                        placeholder = "如 2026",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginTextField(
                        value = versionInput,
                        onValueChange = { versionInput = it },
                        label = "版本号（可选）",
                        placeholder = "留空默认当前",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "查询本科培养方案",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.loadCurriculumPlans(isPostgraduate = false, grade = gradeInput, version = versionInput) },
                    )
                    PluginButton(
                        text = "查询研究生培养方案",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = { controller.loadCurriculumPlans(isPostgraduate = true, grade = gradeInput, version = versionInput) },
                    )
                }

                if (uiState.plans.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (plan in uiState.plans.take(15)) {
                            PluginFilterChip(
                                text = plan.planName,
                                selected = uiState.selectedPlan?.fah == plan.fah,
                                onClick = { controller.selectCurriculumPlan(plan) },
                            )
                        }
                    }
                }

                if (uiState.postgradGroups.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (g in uiState.postgradGroups) {
                            PluginFilterChip(
                                text = "${g.groupName}（${g.requiredCredits}学分）",
                                selected = uiState.selectedPostgradGroupId == g.kzid,
                                onClick = { controller.selectPostgradGroup(g) },
                            )
                        }
                    }
                }

                if (uiState.planCourses.isNotEmpty()) {
                    Text(
                        text = "方案课程共 ${uiState.planCourses.size} 门",
                        style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                    )
                    for (c in uiState.planCourses.take(40)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${c.courseCode} ${c.courseName}",
                                style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary),
                            )
                            Text(
                                text = "${c.credits}学分 · ${c.propertyName.ifBlank { c.categoryName }} · ${c.suggestedTerm.ifBlank { "-" }}",
                                style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                            )
                        }
                    }
                }
            }
        }
    }
}
