package com.stupidtree.hita.desktop.affairs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
internal fun FuwuHitTabContent(
    snapshot: FuwuSnapshot?,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    if (snapshot == null) {
        EmptySectionCard(
            title = "尚未同步校本部联动办事大厅",
            subtitle = "完成 CAS 登录后可查看校本部个人基本信息、我的申请、待办任务与通知消息。",
        )
        return
    }

    snapshot.userInfo?.let { u ->
        PluginSectionCard(title = "校本部数字身份") {
            val line1 = listOfNotNull(
                u.name?.takeIf { it.isNotBlank() },
                u.number?.takeIf { it.isNotBlank() } ?: u.username?.takeIf { it.isNotBlank() },
                u.identityType?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            Text(
                text = line1.ifBlank { "已认证用户" },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                style = TnumTextStyle,
                color = t.textPrimary,
            )
            u.departName?.takeIf { it.isNotBlank() }?.let {
                Text(it, fontSize = 12.sp, color = t.textSecondary)
            }
        }
    }

    PluginSectionCard(title = "我的待办任务（${snapshot.taskTotal}）") {
        if (snapshot.tasks.isEmpty()) {
            Text("暂无待办任务。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.tasks.forEachIndexed { idx, task ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(task.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            val meta = listOfNotNull(
                                task.appName.takeIf { it.isNotBlank() },
                                task.createTime.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (task.status.isNotBlank()) {
                                PluginBadge(text = task.status, tone = PluginBadgeTone.WARNING)
                            }
                            PluginButton(
                                text = "打开",
                                onClick = {
                                    onOpenUrl(task.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.FUWU_HIT.homeUrl, task.title)
                                },
                                variant = PluginButtonVariant.OUTLINE,
                                height = 28.dp,
                            )
                        }
                    }
                }
            }
        }
    }

    PluginSectionCard(title = "我的申请（共 ${snapshot.sessionTotal} 项 · 在办 ${snapshot.runningCount} 项）") {
        if (snapshot.sessions.isEmpty()) {
            Text("暂无申请记录。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.sessions.forEachIndexed { idx, sess ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(sess.appName, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            if (sess.createTime.isNotBlank()) {
                                Text(sess.createTime, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val isRunning = sess.status.equals("running", ignoreCase = true) || sess.status == "审批中"
                            if (sess.status.isNotBlank()) {
                                PluginBadge(
                                    text = if (sess.status.equals("running", true)) "审批中" else sess.status,
                                    tone = if (isRunning) PluginBadgeTone.INFO else PluginBadgeTone.SUCCESS,
                                )
                            }
                            PluginButton(
                                text = "打开",
                                onClick = {
                                    onOpenUrl(sess.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.FUWU_HIT.homeUrl, sess.appName)
                                },
                                variant = PluginButtonVariant.OUTLINE,
                                height = 28.dp,
                            )
                        }
                    }
                }
            }
        }
    }

    PluginSectionCard(title = "办事消息（${snapshot.messageTotal}）") {
        if (snapshot.messages.isEmpty()) {
            Text("暂无消息通知。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.messages.forEachIndexed { idx, msg ->
                    if (idx > 0) Divider(color = t.border)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                msg.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = t.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (msg.createTime.isNotBlank()) {
                                Text(msg.createTime, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        if (msg.content.isNotBlank()) {
                            Text(msg.content, fontSize = 12.sp, color = t.textSecondary)
                        }
                    }
                }
            }
        }
    }
}
