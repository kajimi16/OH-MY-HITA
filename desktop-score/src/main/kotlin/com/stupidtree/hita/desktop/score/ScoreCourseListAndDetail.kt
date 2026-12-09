package com.stupidtree.hita.desktop.score

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun ScoreCourseListCard(
    uiState: ScoreUiState,
    palette: ScoreVisualPalette,
    controller: ScoreController,
) {
    val t = pluginUiTokens()
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "课程成绩明细（${uiState.visibleCourses.size} 门）",
                    style = tnumTextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                )
                Text(
                    text = "点击课程查看明细 · 点击左侧开关试算模拟 GPA",
                    fontSize = 11.sp,
                    color = t.textMuted,
                )
            }

            if (uiState.visibleCourses.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(t.subtleSurface, RoundedCornerShape(8.dp))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (uiState.scoresByTerm.isEmpty()) {
                            "暂无成绩数据。可连接深圳教务同步，或点击上方「示例数据」立即体验。"
                        } else {
                            "当前筛选条件下没有匹配的课程成绩。"
                        },
                        fontSize = 13.sp,
                        color = t.textSecondary,
                    )
                }
            } else {
                for (item in uiState.visibleCourses) {
                    val isExcluded = item.course.id in uiState.excludedCourseIds
                    CourseScoreRow(
                        item = item,
                        excluded = isExcluded,
                        palette = palette,
                        onToggleExclude = { controller.toggleCourseExcluded(item.course.id) },
                        onClick = { controller.selectCourseDetail(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CourseScoreRow(
    item: EvaluatedCourseScore,
    excluded: Boolean,
    palette: ScoreVisualPalette,
    onToggleExclude: () -> Unit,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val c = item.course
    val bandColor = palette.colorFor(item.band)
    val rowAlpha = if (excluded) 0.45f else 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(t.subtleSurface.copy(alpha = if (excluded) 0.45f else 0.7f), RoundedCornerShape(8.dp))
            .border(1.dp, t.border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (excluded) t.hoverSurface else bandColor.copy(alpha = 0.14f),
                    RoundedCornerShape(6.dp),
                )
                .clickable { onToggleExclude() }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = if (excluded) "已排除" else "计入",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (excluded) t.textMuted else bandColor,
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = c.courseName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary.copy(alpha = rowAlpha),
                    textDecoration = if (excluded) TextDecoration.LineThrough else TextDecoration.None,
                )
                if (c.courseProperty.isNotBlank()) {
                    PluginBadge(text = c.courseProperty, tone = PluginBadgeTone.INFO)
                }
                if (item.isRetakeOrResit) {
                    PluginBadge(text = c.examNature, tone = PluginBadgeTone.WARNING)
                }
                if (item.isDeferred) {
                    PluginBadge(text = "缓考/待定", tone = PluginBadgeTone.NEUTRAL)
                }
            }
            val meta = listOfNotNull(
                c.courseCode.takeIf { it.isNotBlank() },
                "${ScoreAnalytics.formatCredits(c.credits)} 学分",
                c.termName.takeIf { it.isNotBlank() },
                c.assessMethod.takeIf { it.isNotBlank() },
                c.courseCategory.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            Text(
                text = meta,
                style = tnumTextStyle(fontSize = 12.sp, color = t.textMuted.copy(alpha = rowAlpha)),
            )
        }

        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(bandColor.copy(alpha = 0.14f * rowAlpha), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = item.displayScore,
                    style = tnumTextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = bandColor.copy(alpha = rowAlpha),
                    ),
                )
            }
            Text(
                text = if (item.countsInGpa) {
                    "GPA ${ScoreAnalytics.formatDecimal(item.gpa40)}"
                } else if (c.credits <= 0.0) {
                    "0 学分免计"
                } else {
                    "免计 GPA"
                },
                style = tnumTextStyle(fontSize = 11.sp, color = t.textMuted.copy(alpha = rowAlpha)),
            )
        }
    }
}

@Composable
internal fun CourseScoreDetailOverlay(
    item: EvaluatedCourseScore,
    palette: ScoreVisualPalette,
    onDismiss: () -> Unit,
) {
    val t = pluginUiTokens()
    val c = item.course
    val bandColor = palette.colorFor(item.band)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable { onDismiss() }
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .clip(RoundedCornerShape(12.dp))
                .background(t.card, RoundedCornerShape(12.dp))
                .border(1.dp, t.border, RoundedCornerShape(12.dp))
                .clickable(enabled = false) { }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(text = c.courseName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    Text(
                        text = listOfNotNull(
                            c.courseCode.takeIf { it.isNotBlank() },
                            c.termName.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        style = tnumTextStyle(fontSize = 12.sp, color = t.textMuted),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bandColor.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = item.displayScore,
                        style = tnumTextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = bandColor),
                    )
                }
            }

            Divider(color = t.border)

            val detailPairs = listOf(
                "课程学分" to "${ScoreAnalytics.formatCredits(c.credits)} 学分",
                "4.0 / 4.3 绩点" to if (item.countsInGpa) {
                    "${ScoreAnalytics.formatDecimal(item.gpa40)} / ${ScoreAnalytics.formatDecimal(item.gpa43)}"
                } else {
                    "免计 GPA"
                },
                "修读性质" to c.courseProperty.ifBlank { "-" },
                "课程类别" to c.courseCategory.ifBlank { "-" },
                "考核方式" to c.assessMethod.ifBlank { "-" },
                "考试性质" to c.examNature.ifBlank { "正常考试" },
                "总学时" to (c.hours?.let { "${ScoreAnalytics.formatCredits(it)} 学时" } ?: "-"),
                "开课院系" to c.schoolName.ifBlank { "-" },
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (rowPair in detailPairs.chunked(2)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for ((label, value) in rowPair) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(text = label, fontSize = 11.sp, color = t.textMuted)
                                Text(
                                    text = value,
                                    style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary),
                                )
                            }
                        }
                    }
                }
            }

            if (c.scoreBreakdown.isNotEmpty()) {
                Divider(color = t.border)
                Text(text = "分项成绩", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((partName, partScore) in c.scoreBreakdown) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(text = partName, fontSize = 11.sp, color = t.textMuted)
                            Text(
                                text = partScore,
                                style = tnumTextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.textPrimary),
                            )
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                PluginButton(text = "关闭明细", variant = PluginButtonVariant.PRIMARY, onClick = onDismiss)
            }
        }
    }
}
