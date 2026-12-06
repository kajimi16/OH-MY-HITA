package com.stupidtree.hita.desktop.affairs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import javax.swing.SwingUtilities

@Composable
internal fun AffairsPluginPanel(
    controller: AffairsController,
    @Suppress("UNUSED_PARAMETER") apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var selectedTab by remember { mutableStateOf(AffairsTab.XUEGONG) }
    var showManualCookie by remember { mutableStateOf(false) }
    var manualCookieInput by remember { mutableStateOf("") }
    var manualSignKeyInput by remember { mutableStateOf("") }
    var catalogSearchInput by remember { mutableStateOf("") }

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
    val activeService = selectedTab.service
    val activeAuth = uiState.authFor(activeService)
    val totalPending = uiState.totalPendingCount()
    val anyLoggedIn = AffairsServiceKind.entries.any { uiState.authFor(it).loggedIn }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部紧凑总览与分系统页签（固定于滚动区上方）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PluginBadge(
                        text = "待办 $totalPending 项",
                        tone = if (totalPending > 0) PluginBadgeTone.WARNING else PluginBadgeTone.SUCCESS,
                        showDot = true,
                    )
                    val connectedNames = AffairsServiceKind.entries
                        .filter { uiState.authFor(it).loggedIn && !uiState.authFor(it).sessionExpired }
                        .joinToString(" · ") { it.label }
                    val summaryText = when {
                        uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage!!
                        connectedNames.isNotBlank() -> "已连接：$connectedNames"
                        else -> "支持学工系统、深圳一站式与校本部办事联动"
                    }
                    Text(
                        text = summaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TnumTextStyle,
                        color = t.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (anyLoggedIn) {
                        PluginButton(
                            text = "全部刷新",
                            onClick = { controller.refreshAll() },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                            height = 28.dp,
                        )
                    }
                    PluginButton(
                        text = "打开原网页",
                        onClick = { controller.openOriginalWebPage(activeService) },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            }

            PluginSegmentedTabs(
                items = AffairsTab.entries.map { tab ->
                    SegmentedTabItem(
                        key = tab,
                        label = tab.label,
                        badgeCount = uiState.pendingCountFor(tab.service),
                        badgeWarning = true,
                    )
                },
                selected = selectedTab,
                onSelect = { tab ->
                    selectedTab = tab
                    showManualCookie = false
                },
                modifier = Modifier.fillMaxWidth(),
            )

            uiState.infoMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.SUCCESS) }
            uiState.errorMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.DANGER) }

            PluginAsyncProgressLine(busy = uiState.busy)
        }

        // 主体滚动区
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DomainAuthBar(
                service = activeService,
                auth = activeAuth,
                busy = uiState.busy,
                webLoginAvailable = controller.webLoginAvailable,
                webLoginBrowserName = controller.webLoginBrowserName,
                showManual = showManualCookie || !controller.webLoginAvailable || activeAuth.sessionExpired,
                manualCookieInput = manualCookieInput,
                manualSignKeyInput = manualSignKeyInput,
                onToggleManual = { showManualCookie = !showManualCookie },
                onCookieChange = { manualCookieInput = it },
                onSignKeyChange = { manualSignKeyInput = it },
                onAutoLogin = { controller.openAutoLogin(activeService) },
                onSubmitManual = {
                    val raw = manualCookieInput
                    val key = manualSignKeyInput
                    manualCookieInput = ""
                    manualSignKeyInput = ""
                    controller.submitManualCookie(activeService, raw, key)
                },
                onRefresh = { controller.refreshService(activeService) },
                onOpenWeb = { controller.openOriginalWebPage(activeService) },
                onLogout = {
                    manualCookieInput = ""
                    manualSignKeyInput = ""
                    controller.logoutService(activeService)
                },
            )

            when (selectedTab) {
                AffairsTab.XUEGONG -> XuegongTabContent(
                    snapshot = uiState.xuegong,
                    onOpenUrl = { url, label ->
                        controller.openExternalUrl(url, label, AffairsServiceKind.XUEGONG)
                    },
                )

                AffairsTab.IHITSZ -> IhitszTabContent(
                    snapshot = uiState.ihitsz,
                    selectedBox = uiState.selectedIhitszBox,
                    catalogQuery = catalogSearchInput,
                    busy = uiState.busy,
                    onSelectBox = { controller.selectIhitszBox(it) },
                    onQueryChange = { catalogSearchInput = it },
                    onSearchCatalog = { page -> controller.searchIhitszCatalog(catalogSearchInput, pageNo = page) },
                    onOpenUrl = { url, label ->
                        controller.openExternalUrl(url, label, AffairsServiceKind.IHITSZ)
                    },
                )

                AffairsTab.FUWU_HIT -> FuwuHitTabContent(
                    snapshot = uiState.fuwuHit,
                    onOpenUrl = { url, label ->
                        controller.openExternalUrl(url, label, AffairsServiceKind.FUWU_HIT)
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun DomainAuthBar(
    service: AffairsServiceKind,
    auth: ServiceAuthUiState,
    busy: Boolean,
    webLoginAvailable: Boolean,
    webLoginBrowserName: String?,
    showManual: Boolean,
    manualCookieInput: String,
    manualSignKeyInput: String,
    onToggleManual: () -> Unit,
    onCookieChange: (String) -> Unit,
    onSignKeyChange: (String) -> Unit,
    onAutoLogin: () -> Unit,
    onSubmitManual: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: () -> Unit,
    onLogout: () -> Unit,
) {
    val t = pluginUiTokens()
    val connected = auth.loggedIn && !auth.sessionExpired
    if (connected) {
        // 已连接时折叠为单行 38.dp 细线状态条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .background(t.subtleSurface, RoundedCornerShape(8.dp))
                .border(1.dp, t.border, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(7.dp).background(t.successDot, CircleShape))
                val desc = buildString {
                    append(service.label)
                    append(" · 已连接")
                    auth.userDisplayName?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                    auth.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                }
                Text(
                    text = desc,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginButton(
                    text = "刷新",
                    onClick = onRefresh,
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !busy,
                    height = 28.dp,
                )
                PluginButton(
                    text = "原网页",
                    onClick = onOpenWeb,
                    variant = PluginButtonVariant.GHOST,
                    height = 28.dp,
                )
                PluginButton(
                    text = "退出",
                    onClick = onLogout,
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !busy,
                    height = 28.dp,
                )
            }
        }
        return
    }

    PluginSectionCard(
        title = service.label,
        subtitle = if (auth.sessionExpired) {
            "会话已过期，请重新通过 CAS 登录或粘贴新 Cookie"
        } else {
            "支持共享 CAS 静默复用或手动粘贴会话 Cookie"
        },
        trailing = {
            if (webLoginAvailable) {
                PluginButton(
                    text = "CAS 登录（${webLoginBrowserName ?: "内置"}）",
                    onClick = onAutoLogin,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !busy,
                )
            }
            PluginButton(
                text = if (showManual) "收起凭据" else "手动 Cookie",
                onClick = onToggleManual,
                variant = PluginButtonVariant.OUTLINE,
            )
            PluginButton(
                text = "原网页",
                onClick = onOpenWeb,
                variant = PluginButtonVariant.GHOST,
            )
        },
    ) {
        if (auth.sessionExpired) {
            PluginStatusBanner(
                message = "${service.label}会话已过期，需要重新认证后才可同步最新数据。",
                tone = PluginBadgeTone.DANGER,
            )
        }
        if (showManual) {
            PluginTextField(
                value = manualCookieInput,
                onValueChange = onCookieChange,
                label = "会话 Cookie",
                placeholder = "粘贴 ${service.host} 的会话 Cookie…",
                enabled = !busy,
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                allowClear = true,
            )
            if (service == AffairsServiceKind.FUWU_HIT) {
                PluginTextField(
                    value = manualSignKeyInput,
                    onValueChange = onSignKeyChange,
                    label = "签名密钥（可选）",
                    placeholder = "仅在接口要求校验时填写",
                    enabled = !busy,
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                    allowClear = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "验证并连接${service.label}",
                    onClick = onSubmitManual,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !busy && manualCookieInput.isNotBlank(),
                )
            }
        }
    }
}

@Composable
private fun XuegongTabContent(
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

@Composable
private fun IhitszTabContent(
    snapshot: IhitszSnapshot?,
    selectedBox: IhitszTaskBox,
    catalogQuery: String,
    busy: Boolean,
    onSelectBox: (IhitszTaskBox) -> Unit,
    onQueryChange: (String) -> Unit,
    onSearchCatalog: (Int) -> Unit,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    if (snapshot == null) {
        EmptySectionCard(
            title = "尚未同步深圳一站式服务大厅",
            subtitle = "完成 CAS 登录后可查看我的待办/已办/我发起的事项、推荐服务并检索约 150 项校内办事服务。",
        )
        return
    }

    PluginSectionCard(
        title = "个人办事箱",
        trailing = {
            PluginSegmentedTabs(
                items = listOf(
                    SegmentedTabItem(
                        key = IhitszTaskBox.NEED,
                        label = IhitszTaskBox.NEED.label,
                        badgeCount = snapshot.needTasks.count,
                        badgeWarning = true,
                    ),
                    SegmentedTabItem(
                        key = IhitszTaskBox.DONE,
                        label = IhitszTaskBox.DONE.label,
                        badgeCount = snapshot.doneTasks.count,
                    ),
                    SegmentedTabItem(
                        key = IhitszTaskBox.MY_INITIATED,
                        label = IhitszTaskBox.MY_INITIATED.label,
                        badgeCount = snapshot.myTasks.count,
                    ),
                ),
                selected = selectedBox,
                onSelect = onSelectBox,
            )
        },
    ) {
        val currentPage = when (selectedBox) {
            IhitszTaskBox.NEED -> snapshot.needTasks
            IhitszTaskBox.DONE -> snapshot.doneTasks
            IhitszTaskBox.MY_INITIATED -> snapshot.myTasks
        }
        if (currentPage.items.isEmpty()) {
            Text("「${selectedBox.label}」暂无事项。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                currentPage.items.forEachIndexed { idx, task ->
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
                                task.createDate.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (task.status.isNotBlank()) {
                                PluginBadge(
                                    text = task.status,
                                    tone = if (selectedBox == IhitszTaskBox.DONE) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
                                )
                            }
                            PluginButton(
                                text = "打开",
                                onClick = {
                                    onOpenUrl(task.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.IHITSZ.homeUrl, task.title)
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

    if (snapshot.recommendedServices.isNotEmpty()) {
        PluginSectionCard(title = "推荐服务（${snapshot.recommendedServices.size}）") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                snapshot.recommendedServices.forEachIndexed { idx, srv ->
                    if (idx > 0) Divider(color = t.border)
                    ServiceCatalogRow(
                        item = srv,
                        onOpenGuide = { onOpenUrl(srv.guideUrl, srv.name) },
                    )
                }
            }
        }
    }

    PluginSectionCard(title = "一站式服务目录检索（共 ${snapshot.catalogPage.count} 项）") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginTextField(
                value = catalogQuery,
                onValueChange = onQueryChange,
                placeholder = "输入服务名称关键词搜索（如：在读证明、固定IP）…",
                modifier = Modifier.weight(1f),
                enabled = !busy,
                height = 34.dp,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchCatalog(1) }),
                allowClear = true,
            )
            PluginButton(
                text = "搜索",
                onClick = { onSearchCatalog(1) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = !busy,
                height = 34.dp,
            )
        }

        val cat = snapshot.catalogPage
        if (cat.items.isEmpty()) {
            Text("未检索到匹配的服务条目。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                cat.items.forEachIndexed { idx, srv ->
                    if (idx > 0) Divider(color = t.border)
                    ServiceCatalogRow(
                        item = srv,
                        onOpenGuide = { onOpenUrl(srv.guideUrl, srv.name) },
                    )
                }
            }
            if (cat.totalPages > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "第 ${cat.pageNo} / ${cat.totalPages} 页",
                        fontSize = 12.sp,
                        style = TnumTextStyle,
                        color = t.textSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PluginButton(
                            text = "上一页",
                            onClick = { onSearchCatalog((cat.pageNo - 1).coerceAtLeast(1)) },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !busy && cat.pageNo > 1,
                            height = 28.dp,
                        )
                        PluginButton(
                            text = "下一页",
                            onClick = { onSearchCatalog(cat.pageNo + 1) },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !busy && cat.pageNo < cat.totalPages,
                            height = 28.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceCatalogRow(
    item: IhitszServiceItem,
    onOpenGuide: () -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
            val meta = listOfNotNull(
                item.deptName.takeIf { it.isNotBlank() },
                item.role.takeIf { it.isNotBlank() },
                item.way.takeIf { it.isNotBlank() }?.let { if (it == "xsbl") "线上办理" else it },
                item.evaluateScore.takeIf { it.isNotBlank() }?.let { "评分 $it" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.way == "xsbl") {
                PluginBadge(text = "线上可办", tone = PluginBadgeTone.SUCCESS)
            }
            PluginButton(
                text = "办理指南",
                onClick = onOpenGuide,
                variant = PluginButtonVariant.OUTLINE,
                height = 28.dp,
            )
        }
    }
}

@Composable
private fun FuwuHitTabContent(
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

@Composable
private fun EmptySectionCard(
    title: String,
    subtitle: String,
) {
    val t = pluginUiTokens()
    PluginSectionCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
            Text(subtitle, fontSize = 12.sp, lineHeight = 18.sp, color = t.textSecondary)
        }
    }
}
