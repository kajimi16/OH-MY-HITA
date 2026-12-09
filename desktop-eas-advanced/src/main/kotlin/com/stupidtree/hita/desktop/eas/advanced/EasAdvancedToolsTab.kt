package com.stupidtree.hita.desktop.eas.advanced

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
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
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

internal sealed interface PendingWriteAction {
    val title: String
    val detail: String

    data class PinFavorite(val qxdm: String, val name: String) : PendingWriteAction {
        override val title: String get() = "确认添加到教务首页收藏？"
        override val detail: String get() = "将固定教务首页快捷入口「$name（$qxdm）」。"
    }

    data class UnpinFavorite(val qxdm: String, val name: String) : PendingWriteAction {
        override val title: String get() = "确认移除教务首页收藏？"
        override val detail: String get() = "将移除教务首页快捷入口「$name（$qxdm）」。"
    }

    data class AddSchedule(
        val itemTitle: String,
        val content: String,
        val timeText: String,
        val categoryCode: String,
    ) : PendingWriteAction {
        override val title: String get() = "确认新增教务个人日程？"
        override val detail: String get() = "将向教务系统添加个人日程：\n标题：$itemTitle\n时间：$timeText"
    }

    data class DeleteSchedule(val item: EasScheduleItem) : PendingWriteAction {
        override val title: String get() = "确认删除教务个人日程？"
        override val detail: String get() = "将从教务系统删除「${item.title}（${item.timeText}）」。"
    }

    data class AddToCart(val course: MobileSelectableCourse, val modeCode: String) : PendingWriteAction {
        override val title: String get() = "确认加入选课车？"
        override val detail: String get() =
            "将提交单次选课车加入请求：\n课程：${course.courseName}（${course.courseCode}）\n选课方式：$modeCode\n请核对无误后再确认；也可随时打开原教务网页完成操作。"
    }
}

@Composable
internal fun ToolsAndWriteTabContent(
    uiState: EasAdvancedUiState,
    controller: EasAdvancedController,
    onRequestWrite: (PendingWriteAction) -> Unit,
) {
    val t = pluginUiTokens()
    var schedTitle by remember { mutableStateOf("") }
    var schedContent by remember { mutableStateOf("") }
    var schedTime by remember { mutableStateOf("2026-12-06 14:00:00") }
    var cartKeyword by remember { mutableStateOf("") }
    var selectionModeCode by remember { mutableStateOf("bx-b-b") }
    var customQxdm by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (uiState.writeConsentAccepted) t.successBg else t.warningBg, RoundedCornerShape(10.dp))
                .border(
                    1.dp,
                    if (uiState.writeConsentAccepted) t.successDot.copy(alpha = 0.35f) else t.warningDot.copy(alpha = 0.4f),
                    RoundedCornerShape(10.dp),
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (uiState.writeConsentAccepted) "写操作风险协议已确认（仍需逐次弹窗二次确认）" else "写操作已锁定：需先确认风险协议",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (uiState.writeConsentAccepted) t.successText else t.warningText,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "打开原教务网页",
                        variant = PluginButtonVariant.OUTLINE,
                        onClick = { controller.openOriginalEasWebPage() },
                    )
                    if (!uiState.writeConsentAccepted) {
                        PluginButton(
                            text = "同意风险协议并解锁",
                            variant = PluginButtonVariant.PRIMARY,
                            onClick = { controller.acceptWriteConsent() },
                        )
                    } else {
                        PluginButton(
                            text = "撤回确认",
                            variant = PluginButtonVariant.OUTLINE,
                            onClick = { controller.revokeWriteConsent() },
                        )
                    }
                }
            }
            Text(uiState.writeConsentSummary, fontSize = 12.sp, color = t.textSecondary)
        }

        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("首页收藏与个人日程", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                    PluginButton(
                        text = "刷新收藏与日程",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                        onClick = { controller.refreshToolsData() },
                    )
                }

                Text(
                    text = "我的首页收藏（${uiState.favorites.size}）",
                    style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    PluginTextField(
                        value = customQxdm,
                        onValueChange = { customQxdm = it },
                        label = "快捷入口编号",
                        placeholder = "如 1803",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginButton(
                        text = "添加收藏",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && uiState.writeConsentAccepted && customQxdm.isNotBlank(),
                        height = 36.dp,
                        onClick = { onRequestWrite(PendingWriteAction.PinFavorite(customQxdm.trim(), customQxdm.trim())) },
                    )
                }
                for (fav in uiState.favorites) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${fav.name}（${fav.qxdm}）", style = tnumTextStyle(fontSize = 13.sp, color = t.textPrimary))
                        PluginButton(
                            text = "取消收藏",
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy && uiState.writeConsentAccepted,
                            height = 28.dp,
                            onClick = { onRequestWrite(PendingWriteAction.UnpinFavorite(fav.qxdm, fav.name)) },
                        )
                    }
                }

                Divider(color = t.border)

                Text(
                    text = "个人自定义日程（${uiState.personalSchedules.size}）",
                    style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginTextField(
                        value = schedTitle,
                        onValueChange = { schedTitle = it },
                        label = "日程标题",
                        placeholder = "请输入日程标题",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginTextField(
                        value = schedTime,
                        onValueChange = { schedTime = it },
                        label = "时间",
                        placeholder = "YYYY-MM-DD HH:mm:ss",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    PluginTextField(
                        value = schedContent,
                        onValueChange = { schedContent = it },
                        label = "备注内容（可选）",
                        placeholder = "补充地点或说明",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginButton(
                        text = "新增日程",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && uiState.writeConsentAccepted && schedTitle.isNotBlank() && schedTime.isNotBlank(),
                        height = 36.dp,
                        onClick = {
                            onRequestWrite(
                                PendingWriteAction.AddSchedule(
                                    itemTitle = schedTitle.trim(),
                                    content = schedContent.trim(),
                                    timeText = schedTime.trim(),
                                    categoryCode = uiState.scheduleCategories.firstOrNull()?.code ?: "04",
                                ),
                            )
                        },
                    )
                }
                for (item in uiState.personalSchedules) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text("${item.timeText} ${item.content}", style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary))
                        }
                        PluginButton(
                            text = "删除",
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy && uiState.writeConsentAccepted,
                            height = 28.dp,
                            onClick = { onRequestWrite(PendingWriteAction.DeleteSchedule(item)) },
                        )
                    }
                }
            }
        }

        PluginCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("移动教务选课与选课车", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Text(
                    text = "仅支持单次用户主动确认提交（禁止自动刷课或轮询抢课）。需先登录移动教务并同意写操作风险协议。",
                    fontSize = 12.sp,
                    color = t.textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    PluginTextField(
                        value = cartKeyword,
                        onValueChange = { cartKeyword = it },
                        label = "检索可选课程关键词",
                        placeholder = "课程名称或代码",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    PluginTextField(
                        value = selectionModeCode,
                        onValueChange = { selectionModeCode = it },
                        label = "选课方式代码",
                        placeholder = "如 bx-b-b",
                        modifier = Modifier.weight(0.55f),
                        height = 36.dp,
                    )
                    PluginButton(
                        text = "查询可选",
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy && uiState.mobileLoggedIn,
                        height = 36.dp,
                        onClick = { controller.searchMobileSelectableCourses(cartKeyword, selectionModeCode) },
                    )
                }
                if (uiState.mobileEnrolledCourses.isNotEmpty()) {
                    Text(
                        text = "当前已选课程（${uiState.mobileEnrolledCourses.size} 门）",
                        style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary),
                    )
                    for (c in uiState.mobileEnrolledCourses.take(15)) {
                        Text(
                            text = "· ${c.courseCode} ${c.courseName}（${c.credits}学分 · ${c.teacher}）",
                            style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                        )
                    }
                }
                for (course in uiState.mobileSelectableCourses.take(25)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${course.courseCode} ${course.courseName}",
                                style = tnumTextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary),
                            )
                            Text(
                                text = "${course.credits}学分 · ${course.teacher} · ${course.schoolName}",
                                style = tnumTextStyle(fontSize = 12.sp, color = t.textSecondary),
                            )
                        }
                        PluginButton(
                            text = "加入选课车",
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !uiState.busy && uiState.mobileLoggedIn && uiState.writeConsentAccepted,
                            height = 28.dp,
                            onClick = { onRequestWrite(PendingWriteAction.AddToCart(course, selectionModeCode)) },
                        )
                    }
                }
            }
        }
    }
}
