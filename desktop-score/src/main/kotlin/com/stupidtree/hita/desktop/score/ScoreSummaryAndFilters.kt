package com.stupidtree.hita.desktop.score

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun ScoreFilterBarCard(
    uiState: ScoreUiState,
    controller: ScoreController,
) {
    val t = pluginUiTokens()
    PluginCard(padding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("学期", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                PluginFilterChip(
                    text = "全部学期",
                    selected = uiState.selectedTermKey == ScoreAnalytics.ALL_TERMS_KEY,
                    enabled = !uiState.busy,
                    onClick = { controller.selectTerm(ScoreAnalytics.ALL_TERMS_KEY) },
                )
                for (term in uiState.terms) {
                    val suffix = if (term.isCurrent) " · 当前" else ""
                    PluginFilterChip(
                        text = "${term.displayName}$suffix",
                        selected = uiState.selectedTermKey == term.termKey,
                        enabled = !uiState.busy,
                        onClick = { controller.selectTerm(term.termKey) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("性质", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                for (prop in CoursePropertyFilter.entries) {
                    PluginFilterChip(
                        text = prop.label,
                        selected = uiState.propertyFilter == prop,
                        onClick = { controller.selectPropertyFilter(prop) },
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("排序", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textMuted)
                for (sort in ScoreSortOption.entries) {
                    PluginFilterChip(
                        text = sort.label,
                        selected = uiState.sortOption == sort,
                        onClick = { controller.selectSortOption(sort) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ScoreHeroSummaryCard(
    uiState: ScoreUiState,
    palette: ScoreVisualPalette,
    onResetExcluded: () -> Unit,
) {
    val t = pluginUiTokens()
    val summary = uiState.summary
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "学业总览 · ${uiState.activeTermLabel}",
                        style = tnumTextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                    )
                    uiState.officialSummary?.takeIf { it.hasContent }?.let { official ->
                        val rankText = official.formattedRank()?.let { " · 专业排名 $it" }.orEmpty()
                        Text(
                            text = "教务官方学分绩：${official.gpa.ifBlank { "-" }}$rankText",
                            style = tnumTextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.primary),
                        )
                    }
                }
                if (summary.excludedCourseCount > 0) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginBadge(
                            text = "模拟 GPA：已排除 ${summary.excludedCourseCount} 门",
                            tone = PluginBadgeTone.WARNING,
                        )
                        PluginButton(
                            text = "恢复全部",
                            variant = PluginButtonVariant.OUTLINE,
                            onClick = onResetExcluded,
                            height = 28.dp,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "4.0 GPA",
                    value = ScoreAnalytics.formatDecimal(summary.gpa40),
                    subtitle = "计入 ${summary.gpaCourseCount} 门",
                    accent = palette.excellent,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "4.3 GPA",
                    value = ScoreAnalytics.formatDecimal(summary.gpa43),
                    subtitle = "学分权重 ${ScoreAnalytics.formatCredits(summary.gpaCredits)}",
                    accent = palette.good,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "加权平均分",
                    value = ScoreAnalytics.formatDecimal(summary.weightedAverage),
                    subtitle = "百分制折算",
                    accent = t.primary,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "已修 / 总学分",
                    value = "${ScoreAnalytics.formatCredits(summary.earnedCredits)} / ${ScoreAnalytics.formatCredits(summary.totalCredits)}",
                    subtitle = "含 P/通过学分",
                    accent = t.textPrimary,
                )
                KpiMetricTile(
                    modifier = Modifier.weight(1f),
                    title = "通过门数",
                    value = "${summary.passedCount} / ${summary.activeCourseCount}",
                    subtitle = "不及格 ${summary.failedCount} · 免计 ${summary.exemptCount}",
                    accent = if (summary.failedCount > 0) palette.fail else palette.excellent,
                )
            }

            if (summary.activeCourseCount > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(t.subtleSurface, RoundedCornerShape(4.dp)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (band in ScoreBand.entries) {
                            val count = summary.gradeDistribution[band] ?: 0
                            if (count > 0) {
                                Box(
                                    modifier = Modifier
                                        .weight(count.toFloat())
                                        .fillMaxSize()
                                        .background(palette.colorFor(band), RoundedCornerShape(3.dp)),
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for (band in ScoreBand.entries) {
                            val count = summary.gradeDistribution[band] ?: 0
                            if (count > 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(palette.colorFor(band), RoundedCornerShape(4.dp)),
                                    )
                                    Text(
                                        text = "${band.label}: $count",
                                        style = tnumTextStyle(fontSize = 11.sp, color = t.textSecondary),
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
private fun KpiMetricTile(
    modifier: Modifier,
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
) {
    val t = pluginUiTokens()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(t.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, t.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text = title, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.textSecondary)
        Text(text = value, style = tnumTextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = accent))
        Text(text = subtitle, style = tnumTextStyle(fontSize = 11.sp, color = t.textMuted))
    }
}

/** 浅色 / 深色主题自适应语义色板。 */
internal data class ScoreVisualPalette(
    val excellent: Color,
    val good: Color,
    val medium: Color,
    val pass: Color,
    val fail: Color,
    val exempt: Color,
) {
    fun colorFor(band: ScoreBand): Color = when (band) {
        ScoreBand.EXCELLENT -> excellent
        ScoreBand.GOOD -> good
        ScoreBand.MEDIUM -> medium
        ScoreBand.PASS -> pass
        ScoreBand.FAIL -> fail
        ScoreBand.EXEMPT -> exempt
    }

    companion object {
        fun forTheme(isLight: Boolean): ScoreVisualPalette = if (isLight) {
            ScoreVisualPalette(
                excellent = Color(0xFF166534),
                good = Color(0xFF1D4ED8),
                medium = Color(0xFF92400E),
                pass = Color(0xFF475569),
                fail = Color(0xFFB91C1C),
                exempt = Color(0xFF6D28D9),
            )
        } else {
            ScoreVisualPalette(
                excellent = Color(0xFF6EE7B7),
                good = Color(0xFF93C5FD),
                medium = Color(0xFFFCD34D),
                pass = Color(0xFFCBD5E1),
                fail = Color(0xFFFCA5A5),
                exempt = Color(0xFFC084FC),
            )
        }
    }
}
