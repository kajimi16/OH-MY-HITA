package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun CalendarAndCatalogTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
) {
    val t = pluginUiTokens()
    var keyword by remember { mutableStateOf("") }
    var taskLevel by remember { mutableStateOf("1") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("学期校历", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    PluginButton(
                        text = "加载本学期校历",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.loadAcademicCalendar() },
                    )
                }
                if (uiState.calendarMonths.isEmpty()) {
                    Text("点击「加载本学期校历」查看教学周次与节假日安排。", fontSize = 13.sp, color = t.textSecondary)
                } else {
                    for (m in uiState.calendarMonths) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "${m.monthName}（${m.startDate} ~ ${m.endDate}）",
                                style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                            )
                            for (w in m.weeks) {
                                val notes = w.days.mapNotNull { d ->
                                    when {
                                        d.note.isNotBlank() -> "${d.date} ${d.note}"
                                        d.isHoliday -> "${d.date} 节假日"
                                        else -> null
                                    }
                                }
                                val rangeText = if (w.days.isNotEmpty()) "${w.days.first().date} ~ ${w.days.last().date}" else ""
                                Text(
                                    text = "第${w.weekNumber}周：$rangeText" + if (notes.isNotEmpty()) " · ${notes.joinToString("；")}" else "",
                                    style = tnumTextStyle(fontSize = 12.sp, color = if (notes.isNotEmpty()) t.warningText else t.textSecondary),
                                )
                            }
                        }
                    }
                }
            }
        }

        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("全校课程库 · 全校开课 · 抽签结果", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                PluginTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = "课程名称或代码关键词",
                    placeholder = "输入课程名或课程号检索",
                    height = 36.dp,
                    allowClear = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginButton(
                        text = "检索课程库",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.searchCatalogCourses(keyword) },
                    )
                    PluginButton(
                        text = "检索全校任务",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = { controller.searchSchoolTasks(keyword, taskLevel) },
                    )
                    PluginFilterChip(
                        text = if (taskLevel == "1") "培养层次：本科" else "培养层次：研究生",
                        selected = true,
                        onClick = { taskLevel = if (taskLevel == "1") "2" else "1" },
                    )
                    PluginButton(
                        text = "查看抽签结果",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy,
                        onClick = { controller.loadLotteryResults() },
                    )
                }

                if (uiState.schoolTasks.isNotEmpty()) {
                    Text(
                        text = "全校教学任务（${uiState.schoolTasks.size}）",
                        style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                    )
                    for (task in uiState.schoolTasks.take(30)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "${task.courseCode} ${task.courseName} · ${task.teacher.ifBlank { "-" }}",
                                style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary),
                            )
                            Text(
                                text = listOfNotNull(
                                    task.scheduleText.takeIf { it.isNotBlank() },
                                    task.classroom.takeIf { it.isNotBlank() },
                                    if (task.capacity != null && task.enrolled != null) "已选 ${task.enrolled}/${task.capacity}" else null,
                                ).joinToString(" · "),
                                style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                            )
                        }
                    }
                }

                if (uiState.catalogCourses.isNotEmpty()) {
                    Text(
                        text = "全校课程库（${uiState.catalogCourses.size}）",
                        style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                    )
                    for (c in uiState.catalogCourses.take(30)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${c.courseCode} ${c.courseName}", style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary))
                            Text("${c.credits}学分 · ${c.schoolName}", style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary))
                        }
                    }
                }

                if (uiState.lotteryResults.isNotEmpty()) {
                    Text(
                        text = "选课抽签结果（${uiState.lotteryResults.size}）",
                        style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                    )
                    for (l in uiState.lotteryResults.take(30)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${l.courseCode} ${l.courseName}",
                                    style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary),
                                )
                                Text(
                                    text = "${l.teacher} · ${l.scheduleText} · ${l.place}",
                                    style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                                )
                            }
                            PluginBadge(
                                text = "${l.status.ifBlank { "未知" }} (${l.enrolled ?: 0}/${l.capacity ?: 0})",
                                tone = PluginBadgeTone.INFO,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LimsTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
) {
    val t = pluginUiTokens()
    PluginCard(padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("实验中心课表", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    Text("自动过滤理论课与排考记录，仅保留实验排课", fontSize = 12.sp, color = t.textSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "刷新实验课表",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.refreshLimsSchedule() },
                    )
                    PluginButton(
                        text = "打开实验中心网页",
                        variant = PluginButtonVariant.OUTLINE,
                        onClick = { controller.openOriginalLimsWebPage() },
                    )
                }
            }

            uiState.limsTerm?.let { term ->
                PluginBanner(
                    text = "当前实验学期：${term.termName}" +
                        (term.currentWeek?.let { " · 当前第 $it 周" } ?: "") +
                        " · 已过滤理论课 ${uiState.limsExcludedTheoryCount} 条、排考 ${uiState.limsExcludedExamCount} 条",
                    tone = PluginBadgeTone.SUCCESS,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("合并导入到桌面课表", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                PluginTextField(
                    value = uiState.limsTermStartDateInput,
                    onValueChange = { controller.updateLimsTermStartDate(it) },
                    label = "第 1 周周一日期",
                    placeholder = "YYYY-MM-DD",
                    height = 36.dp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PluginFilterChip(
                        text = "增量合并",
                        selected = uiState.limsImportMode == DesktopTimetableImportMode.UPSERT,
                        onClick = { controller.selectLimsImportMode(DesktopTimetableImportMode.UPSERT) },
                    )
                    PluginFilterChip(
                        text = "替换实验课表",
                        selected = uiState.limsImportMode == DesktopTimetableImportMode.REPLACE_TIMETABLE,
                        onClick = { controller.selectLimsImportMode(DesktopTimetableImportMode.REPLACE_TIMETABLE) },
                    )
                    PluginButton(
                        text = "合并到桌面课表",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy && uiState.importerAvailable && uiState.limsSessions.isNotEmpty(),
                        onClick = { controller.importLimsToDesktopTimetable() },
                    )
                }
                uiState.lastLimsImportResult?.let { res ->
                    PluginBanner(
                        text = "导入结果：${res.timetableName}（新增 ${res.addedEvents}、更新 ${res.updatedEvents}、跳过重复 ${res.skippedDuplicates}）",
                        tone = PluginBadgeTone.SUCCESS,
                    )
                }
            }

            if (uiState.limsSessions.isEmpty()) {
                Text("暂无实验课记录。请在顶部「会话管理」完成实验中心登录后刷新。", fontSize = 13.sp, color = t.textSecondary)
            } else {
                for (s in uiState.limsSessions) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s.courseName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                            Text(
                                text = "周${s.dayOfWeek} 第${s.beginPeriod}-${s.endPeriod}节 · 第${s.weekExpression}周 · 实验室 ${s.room} · 教师 ${s.teacher}",
                                style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                            )
                            Text(
                                text = "${s.classCode} · ${s.department}",
                                style = tnumTextStyle(fontSize = 11.sp, color = t.textMuted),
                            )
                        }
                        PluginBadge(text = s.room.ifBlank { "实验室" }, tone = PluginBadgeTone.INFO)
                    }
                }
            }
        }
    }
}
