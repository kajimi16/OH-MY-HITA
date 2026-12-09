package com.stupidtree.hita.desktop.affairs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSectionCard
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun XuegongTabContent(
    snapshot: XuegongSnapshot?,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    if (snapshot == null) {
        EmptySectionCard(
            title = "尚未同步学工系统数据",
            subtitle = "完成 CAS 登录后可查看辅导员信息、我的待办、申请审批时间线、奖学金/荣誉历史与请假记录。",
        )
        return
    }

    snapshot.profile?.let { p ->
        PluginSectionCard(
            title = "学工档案与辅导员",
            trailing = {
                PluginBadge(
                    text = "未读消息 ${snapshot.unreadCount}",
                    tone = if (snapshot.unreadCount > 0) PluginBadgeTone.WARNING else PluginBadgeTone.SUCCESS,
                    showDot = true,
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val identity = listOfNotNull(
                    p.name?.takeIf { it.isNotBlank() },
                    p.userId?.takeIf { it.isNotBlank() },
                    p.studentType?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Text(
                    text = identity.ifBlank { "学生信息" },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                val collegeLine = listOfNotNull(
                    p.collegeName?.takeIf { it.isNotBlank() },
                    p.grade?.takeIf { it.isNotBlank() }?.let { "${it}级" },
                    p.counselorName?.takeIf { it.isNotBlank() }?.let { "辅导员：$it" },
                ).joinToString(" · ")
                if (collegeLine.isNotBlank()) {
                    Text(
                        text = collegeLine,
                        fontSize = 12.sp,
                        style = TnumTextStyle,
                        color = t.textSecondary,
                    )
                }
            }
        }
    }

    PluginSectionCard(title = "我的待办（${snapshot.todos.size}）") {
        if (snapshot.todos.isEmpty()) {
            Text("暂无待处理学工待办。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.todos.forEachIndexed { idx, todo ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(todo.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            val meta = listOfNotNull(
                                todo.type.takeIf { it.isNotBlank() },
                                todo.time.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            PluginBadge(text = todo.status, tone = PluginBadgeTone.WARNING)
                            todo.url?.takeIf { it.isNotBlank() }?.let { url ->
                                PluginButton(
                                    text = "处理",
                                    onClick = { onOpenUrl(url, todo.title) },
                                    variant = PluginButtonVariant.OUTLINE,
                                    height = 28.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    PluginSectionCard(title = "我的申请审批流（${snapshot.applications.size}）") {
        if (snapshot.applications.isEmpty()) {
            Text("暂无申请审批记录。", fontSize = 12.sp, color = t.textMuted)
        } else {
            snapshot.applications.forEach { app ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.subtleSurface, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(app.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                            val meta = listOfNotNull(
                                app.type.takeIf { it.isNotBlank() },
                                app.currentStepLabel.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.primary)
                            }
                        }
                        PluginButton(
                            text = "打开原网页",
                            onClick = {
                                onOpenUrl(app.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.XUEGONG.homeUrl, app.title)
                            },
                            variant = PluginButtonVariant.OUTLINE,
                            height = 28.dp,
                        )
                    }
                    if (app.steps.isNotEmpty()) {
                        ApprovalTimeline(steps = app.steps)
                    }
                }
            }
        }
    }

    PluginSectionCard(title = "请假 / 销假记录（${snapshot.leaveRecords.size}）") {
        if (snapshot.leaveRecords.isEmpty()) {
            Text("暂无请假记录。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.leaveRecords.forEachIndexed { idx, item ->
                    if (idx > 0) Divider(color = t.border)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                item.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = t.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (item.status.isNotBlank()) {
                                PluginBadge(
                                    text = item.status,
                                    tone = if ("通过" in item.status || "完成" in item.status) {
                                        PluginBadgeTone.SUCCESS
                                    } else {
                                        PluginBadgeTone.WARNING
                                    },
                                )
                            }
                        }
                        val meta = listOfNotNull(
                            item.formName.takeIf { it.isNotBlank() },
                            item.deptName.takeIf { it.isNotBlank() },
                            item.createdTime.takeIf { it.isNotBlank() },
                            item.handler.takeIf { it.isNotBlank() }?.let { "审批人：$it" },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                        }
                        if (item.opinion.isNotBlank()) {
                            Text("意见：${item.opinion}", fontSize = 11.sp, color = t.textSecondary)
                        }
                    }
                }
            }
        }
    }

    PluginSectionCard(title = "奖学金与荣誉称号历史") {
        if (snapshot.scholarships.isEmpty() && snapshot.honors.isEmpty()) {
            Text("暂无奖学金或荣誉称号记录。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.scholarships.forEachIndexed { idx, s ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("奖学金 · ${s.name}", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            val meta = listOfNotNull(
                                s.year.takeIf { it.isNotBlank() },
                                s.level.takeIf { it.isNotBlank() },
                                s.amount.takeIf { it.isNotBlank() }?.let { "￥$it" },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        if (s.status.isNotBlank()) {
                            PluginBadge(text = s.status, tone = PluginBadgeTone.SUCCESS)
                        }
                    }
                }
                snapshot.honors.forEachIndexed { idx, h ->
                    if (idx > 0 || snapshot.scholarships.isNotEmpty()) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("荣誉称号 · ${h.name}", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            val meta = listOfNotNull(
                                h.year.takeIf { it.isNotBlank() },
                                h.level.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        if (h.status.isNotBlank()) {
                            PluginBadge(text = h.status, tone = PluginBadgeTone.SUCCESS)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalTimeline(steps: List<XuegongApprovalStep>) {
    val t = pluginUiTokens()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { idx, step ->
            val dotColor = when (step.state) {
                ApprovalStepState.COMPLETED -> t.successDot
                ApprovalStepState.CURRENT -> t.primary
                ApprovalStepState.UPCOMING -> t.borderStrong
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(modifier = Modifier.size(9.dp).background(dotColor, CircleShape))
                    if (idx < steps.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(1.5.dp)
                                .height(18.dp)
                                .background(dotColor.copy(alpha = 0.45f)),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val stateLabel = when (step.state) {
                        ApprovalStepState.COMPLETED -> "已完成"
                        ApprovalStepState.CURRENT -> "当前节点"
                        ApprovalStepState.UPCOMING -> "待处理"
                    }
                    Text(
                        text = "${step.name} · $stateLabel",
                        fontSize = 12.sp,
                        fontWeight = if (step.state == ApprovalStepState.CURRENT) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (step.state == ApprovalStepState.UPCOMING) t.textMuted else t.textPrimary,
                    )
                    val detail = listOfNotNull(
                        step.handler.takeIf { it.isNotBlank() },
                        step.time.takeIf { it.isNotBlank() },
                        step.opinion.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (detail.isNotBlank()) {
                        Text(detail, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                    }
                }
            }
        }
    }
}
