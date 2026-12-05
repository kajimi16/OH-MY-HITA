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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Tab
import androidx.compose.material.TabRow
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities

@Composable
internal fun AffairsPluginPanel(
    controller: AffairsController,
    apiVersion: Int,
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

    val isLight = MaterialTheme.colors.isLight
    val surface = MaterialTheme.colors.surface
    val onSurface = MaterialTheme.colors.onSurface
    val border = onSurface.copy(alpha = if (isLight) 0.14f else 0.22f)
    val muted = onSurface.copy(alpha = 0.66f)
    val subtleBg = onSurface.copy(alpha = if (isLight) 0.04f else 0.08f)
    val primary = MaterialTheme.colors.primary
    val error = MaterialTheme.colors.error
    val okColor = if (isLight) Color(0xFF15803D) else Color(0xFF4ADE80)
    val warnColor = if (isLight) Color(0xFFB45309) else Color(0xFFFBBF24)

    val activeService = selectedTab.service
    val activeAuth = uiState.authFor(activeService)
    val totalPending = uiState.totalPendingCount()
    val anyLoggedIn = AffairsServiceKind.entries.any { uiState.authFor(it).loggedIn }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部总览与快捷操作卡片
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "学工与一站式待办",
                            style = MaterialTheme.typography.h6,
                            fontWeight = FontWeight.Bold,
                        )
                        StatusBadge(
                            text = "待办 $totalPending 项",
                            color = if (totalPending > 0) warnColor else okColor,
                        )
                    }
                    val connectedNames = AffairsServiceKind.entries
                        .filter { uiState.authFor(it).loggedIn && !uiState.authFor(it).sessionExpired }
                        .joinToString(" · ") { it.label }
                    val statusLine = buildString {
                        append("纯 JVM 桌面插件 · Desktop API v").append(apiVersion)
                        if (connectedNames.isNotBlank()) {
                            append(" · 已连接：").append(connectedNames)
                        } else {
                            append(" · 支持学工 / 深圳一站式 / 校本部联动")
                        }
                    }
                    Text(text = statusLine, style = MaterialTheme.typography.caption, color = muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (anyLoggedIn) {
                        Button(onClick = { controller.refreshAll() }, enabled = !uiState.busy) {
                            Text("全部刷新")
                        }
                    }
                    OutlinedButton(onClick = { controller.openOriginalWebPage(activeService) }) {
                        Text("打开原网页")
                    }
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let { Text(it, style = MaterialTheme.typography.caption, color = primary) }
            }

            uiState.infoMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = okColor) }
            uiState.errorMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = error) }
        }

        // 3 个子系统页签（含待办计数徽章）
        TabRow(selectedTabIndex = selectedTab.ordinal) {
            AffairsTab.entries.forEach { tab ->
                val count = uiState.pendingCountFor(tab.service)
                Tab(
                    selected = selectedTab == tab,
                    onClick = {
                        selectedTab = tab
                        showManualCookie = false
                    },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(tab.label)
                            if (count > 0) {
                                StatusBadge(
                                    text = count.toString(),
                                    color = warnColor,
                                )
                            }
                        }
                    },
                )
            }
        }

        // 当前子系统认证卡片
        DomainAuthCard(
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
            surface = surface,
            border = border,
            muted = muted,
            primary = primary,
            error = error,
            okColor = okColor,
        )

        // 页签内容区域
        when (selectedTab) {
            AffairsTab.XUEGONG -> XuegongTabContent(
                snapshot = uiState.xuegong,
                onOpenUrl = { url, label ->
                    controller.openExternalUrl(url, label, AffairsServiceKind.XUEGONG)
                },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
                okColor = okColor,
                warnColor = warnColor,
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
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
                okColor = okColor,
                warnColor = warnColor,
            )

            AffairsTab.FUWU_HIT -> FuwuHitTabContent(
                snapshot = uiState.fuwuHit,
                onOpenUrl = { url, label ->
                    controller.openExternalUrl(url, label, AffairsServiceKind.FUWU_HIT)
                },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
                okColor = okColor,
                warnColor = warnColor,
            )
        }
    }
}

@Composable
private fun DomainAuthCard(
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
    surface: Color,
    border: Color,
    muted: Color,
    primary: Color,
    error: Color,
    okColor: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(10.dp))
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${service.label}（${service.host}）",
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.SemiBold,
                )
                val desc = when {
                    auth.sessionExpired -> "会话已过期（302/401/403），请重新通过 CAS 登录或粘贴新 Cookie"
                    auth.loggedIn -> buildString {
                        append("已连接")
                        auth.userDisplayName?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                        auth.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                    }
                    else -> "支持共享 CAS 静默复用或手动粘贴会话 Cookie"
                }
                Text(
                    text = desc,
                    style = MaterialTheme.typography.caption,
                    color = when {
                        auth.sessionExpired -> error
                        auth.loggedIn -> okColor
                        else -> muted
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (auth.loggedIn && !auth.sessionExpired) {
                    Button(onClick = onRefresh, enabled = !busy) {
                        Text("刷新")
                    }
                    OutlinedButton(onClick = onOpenWeb) {
                        Text("打开原网页")
                    }
                    OutlinedButton(
                        onClick = onLogout,
                        enabled = !busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                    ) {
                        Text("退出")
                    }
                } else {
                    if (webLoginAvailable) {
                        Button(onClick = onAutoLogin, enabled = !busy) {
                            Text("CAS 登录（${webLoginBrowserName ?: "内置"}）")
                        }
                    }
                    OutlinedButton(onClick = onToggleManual) {
                        Text(if (showManual) "收起 Cookie" else "手动 Cookie")
                    }
                    OutlinedButton(onClick = onOpenWeb) {
                        Text("打开原网页")
                    }
                }
            }
        }

        if ((!auth.loggedIn || auth.sessionExpired) && showManual) {
            OutlinedTextField(
                value = manualCookieInput,
                onValueChange = onCookieChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !busy,
                label = { Text("粘贴 ${service.host} 的 Cookie（如 JSESSIONID=...）") },
                visualTransformation = PasswordVisualTransformation(),
            )
            if (service == AffairsServiceKind.FUWU_HIT) {
                OutlinedTextField(
                    value = manualSignKeyInput,
                    onValueChange = onSignKeyChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                    label = { Text("可选：sign-key 请求头（如接口要求时填写）") },
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSubmitManual,
                    enabled = !busy && manualCookieInput.isNotBlank(),
                ) {
                    Text("验证并连接${service.label}")
                }
            }
        }
    }
}

@Composable
private fun XuegongTabContent(
    snapshot: XuegongSnapshot?,
    onOpenUrl: (String, String) -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    warnColor: Color,
) {
    if (snapshot == null) {
        EmptySectionCard(
            title = "尚未同步学工系统数据",
            subtitle = "完成 CAS 登录后可查看辅导员信息、我的待办、申请审批时间线、奖学金/荣誉历史与请假记录。",
            surface = surface,
            border = border,
            muted = muted,
        )
        return
    }

    // 基本信息与未读消息
    snapshot.profile?.let { p ->
        SectionCard(title = "学工档案与辅导员", surface = surface, border = border) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val identity = listOfNotNull(
                        p.name?.takeIf { it.isNotBlank() },
                        p.userId?.takeIf { it.isNotBlank() },
                        p.studentType?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    Text(identity.ifBlank { "学生信息" }, fontWeight = FontWeight.SemiBold)
                    val collegeLine = listOfNotNull(
                        p.collegeName?.takeIf { it.isNotBlank() },
                        p.grade?.takeIf { it.isNotBlank() }?.let { "${it}级" },
                        p.counselorName?.takeIf { it.isNotBlank() }?.let { "辅导员：$it" },
                    ).joinToString(" · ")
                    if (collegeLine.isNotBlank()) {
                        Text(collegeLine, style = MaterialTheme.typography.body2, color = muted)
                    }
                }
                StatusBadge(
                    text = "未读消息 ${snapshot.unreadCount}",
                    color = if (snapshot.unreadCount > 0) warnColor else okColor,
                )
            }
        }
    }

    // 我的待办
    SectionCard(
        title = "我的待办（${snapshot.todos.size}）",
        surface = surface,
        border = border,
    ) {
        if (snapshot.todos.isEmpty()) {
            Text("暂无待处理学工待办。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            snapshot.todos.forEach { todo ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(todo.title, fontWeight = FontWeight.Medium)
                        val meta = listOfNotNull(
                            todo.type.takeIf { it.isNotBlank() },
                            todo.time.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.caption, color = muted)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusBadge(text = todo.status, color = warnColor)
                        todo.url?.takeIf { it.isNotBlank() }?.let { url ->
                            OutlinedButton(onClick = { onOpenUrl(url, todo.title) }) {
                                Text("打开原网页")
                            }
                        }
                    }
                }
            }
        }
    }

    // 我的申请审批时间线
    SectionCard(
        title = "我的申请审批流（${snapshot.applications.size}）",
        surface = surface,
        border = border,
    ) {
        if (snapshot.applications.isEmpty()) {
            Text("暂无申请审批记录。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            snapshot.applications.forEach { app ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(app.title, fontWeight = FontWeight.SemiBold)
                            val meta = listOfNotNull(
                                app.type.takeIf { it.isNotBlank() },
                                app.currentStepLabel.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, style = MaterialTheme.typography.caption, color = primary)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                onOpenUrl(app.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.XUEGONG.homeUrl, app.title)
                            },
                        ) {
                            Text("打开原网页")
                        }
                    }
                    if (app.steps.isNotEmpty()) {
                        ApprovalTimeline(
                            steps = app.steps,
                            muted = muted,
                            primary = primary,
                            okColor = okColor,
                            border = border,
                        )
                    }
                }
            }
        }
    }

    // 请假 / 销假记录
    SectionCard(
        title = "请假 / 销假记录（${snapshot.leaveRecords.size}）",
        surface = surface,
        border = border,
    ) {
        if (snapshot.leaveRecords.isEmpty()) {
            Text("暂无请假记录。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            snapshot.leaveRecords.forEach { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(item.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (item.status.isNotBlank()) {
                            StatusBadge(
                                text = item.status,
                                color = if ("通过" in item.status || "完成" in item.status) okColor else warnColor,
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
                        Text(meta, style = MaterialTheme.typography.caption, color = muted)
                    }
                    if (item.opinion.isNotBlank()) {
                        Text("意见：${item.opinion}", style = MaterialTheme.typography.caption, color = muted)
                    }
                }
            }
        }
    }

    // 奖学金与荣誉称号历史
    SectionCard(
        title = "奖学金与荣誉称号历史",
        surface = surface,
        border = border,
    ) {
        if (snapshot.scholarships.isEmpty() && snapshot.honors.isEmpty()) {
            Text("暂无奖学金或荣誉称号记录。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            snapshot.scholarships.forEach { s ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("奖学金 · ${s.name}", fontWeight = FontWeight.Medium)
                        val meta = listOfNotNull(
                            s.year.takeIf { it.isNotBlank() },
                            s.level.takeIf { it.isNotBlank() },
                            s.amount.takeIf { it.isNotBlank() }?.let { "￥$it" },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.caption, color = muted)
                        }
                    }
                    if (s.status.isNotBlank()) {
                        StatusBadge(text = s.status, color = okColor)
                    }
                }
            }
            snapshot.honors.forEach { h ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("荣誉称号 · ${h.name}", fontWeight = FontWeight.Medium)
                        val meta = listOfNotNull(
                            h.year.takeIf { it.isNotBlank() },
                            h.level.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.caption, color = muted)
                        }
                    }
                    if (h.status.isNotBlank()) {
                        StatusBadge(text = h.status, color = okColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalTimeline(
    steps: List<XuegongApprovalStep>,
    muted: Color,
    primary: Color,
    okColor: Color,
    border: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { idx, step ->
            val dotColor = when (step.state) {
                ApprovalStepState.COMPLETED -> okColor
                ApprovalStepState.CURRENT -> primary
                ApprovalStepState.UPCOMING -> border
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(dotColor, CircleShape),
                    )
                    if (idx < steps.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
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
                        style = MaterialTheme.typography.body2,
                        fontWeight = if (step.state == ApprovalStepState.CURRENT) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (step.state == ApprovalStepState.UPCOMING) muted else MaterialTheme.colors.onSurface,
                    )
                    val detail = listOfNotNull(
                        step.handler.takeIf { it.isNotBlank() },
                        step.time.takeIf { it.isNotBlank() },
                        step.opinion.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (detail.isNotBlank()) {
                        Text(detail, style = MaterialTheme.typography.caption, color = muted)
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
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    warnColor: Color,
) {
    if (snapshot == null) {
        EmptySectionCard(
            title = "尚未同步深圳一站式服务大厅",
            subtitle = "完成 CAS 登录后可查看我的待办/已办/我发起的事项、推荐服务并检索约 150 项校内办事服务。",
            surface = surface,
            border = border,
            muted = muted,
        )
        return
    }

    // 我的待办 / 已办 / 发起切换
    SectionCard(title = "个人办事箱", surface = surface, border = border) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val boxConfigs = listOf(
                Triple(IhitszTaskBox.NEED, snapshot.needTasks.count, warnColor),
                Triple(IhitszTaskBox.DONE, snapshot.doneTasks.count, okColor),
                Triple(IhitszTaskBox.MY_INITIATED, snapshot.myTasks.count, primary),
            )
            boxConfigs.forEach { (box, count, badgeColor) ->
                val active = selectedBox == box
                OutlinedButton(
                    onClick = { onSelectBox(box) },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (active) primary else muted,
                    ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(box.label, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                        StatusBadge(text = count.toString(), color = badgeColor)
                    }
                }
            }
        }

        val currentPage = when (selectedBox) {
            IhitszTaskBox.NEED -> snapshot.needTasks
            IhitszTaskBox.DONE -> snapshot.doneTasks
            IhitszTaskBox.MY_INITIATED -> snapshot.myTasks
        }
        if (currentPage.items.isEmpty()) {
            Text("「${selectedBox.label}」暂无事项。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            currentPage.items.forEach { task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(task.title, fontWeight = FontWeight.Medium)
                        val meta = listOfNotNull(
                            task.appName.takeIf { it.isNotBlank() },
                            task.createDate.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.caption, color = muted)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (task.status.isNotBlank()) {
                            StatusBadge(
                                text = task.status,
                                color = if (selectedBox == IhitszTaskBox.DONE) okColor else warnColor,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onOpenUrl(task.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.IHITSZ.homeUrl, task.title)
                            },
                        ) {
                            Text("打开原网页")
                        }
                    }
                }
            }
        }
    }

    // 推荐服务
    if (snapshot.recommendedServices.isNotEmpty()) {
        SectionCard(title = "推荐服务（${snapshot.recommendedServices.size}）", surface = surface, border = border) {
            snapshot.recommendedServices.forEach { srv ->
                ServiceCatalogRow(
                    item = srv,
                    subtleBg = subtleBg,
                    muted = muted,
                    okColor = okColor,
                    onOpenGuide = { onOpenUrl(srv.guideUrl, srv.name) },
                )
            }
        }
    }

    // 服务目录检索
    SectionCard(
        title = "一站式服务目录检索（共 ${snapshot.catalogPage.count} 项）",
        surface = surface,
        border = border,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = catalogQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                enabled = !busy,
                label = { Text("输入服务名称关键词搜索（如：在读证明、固定IP）") },
            )
            Button(
                onClick = { onSearchCatalog(1) },
                enabled = !busy,
            ) {
                Text("搜索")
            }
        }

        val cat = snapshot.catalogPage
        if (cat.items.isEmpty()) {
            Text("未检索到匹配的服务条目。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            cat.items.forEach { srv ->
                ServiceCatalogRow(
                    item = srv,
                    subtleBg = subtleBg,
                    muted = muted,
                    okColor = okColor,
                    onOpenGuide = { onOpenUrl(srv.guideUrl, srv.name) },
                )
            }
            if (cat.totalPages > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "第 ${cat.pageNo} / ${cat.totalPages} 页",
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onSearchCatalog((cat.pageNo - 1).coerceAtLeast(1)) },
                            enabled = !busy && cat.pageNo > 1,
                        ) {
                            Text("上一页")
                        }
                        OutlinedButton(
                            onClick = { onSearchCatalog(cat.pageNo + 1) },
                            enabled = !busy && cat.pageNo < cat.totalPages,
                        ) {
                            Text("下一页")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceCatalogRow(
    item: IhitszServiceItem,
    subtleBg: Color,
    muted: Color,
    okColor: Color,
    onOpenGuide: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(subtleBg, RoundedCornerShape(8.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, fontWeight = FontWeight.Medium)
            val meta = listOfNotNull(
                item.deptName.takeIf { it.isNotBlank() },
                item.role.takeIf { it.isNotBlank() },
                item.way.takeIf { it.isNotBlank() }?.let { if (it == "xsbl") "线上办理" else it },
                item.evaluateScore.takeIf { it.isNotBlank() }?.let { "评分 $it" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.caption, color = muted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.way == "xsbl") {
                StatusBadge(text = "线上可办", color = okColor)
            }
            OutlinedButton(onClick = onOpenGuide) {
                Text("打开原网页")
            }
        }
    }
}

@Composable
private fun FuwuHitTabContent(
    snapshot: FuwuSnapshot?,
    onOpenUrl: (String, String) -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    warnColor: Color,
) {
    if (snapshot == null) {
        EmptySectionCard(
            title = "尚未同步校本部联动办事大厅",
            subtitle = "完成 CAS 登录后可查看 fuwu.hit.edu.cn 个人基本信息、我的申请、待办任务与通知消息。",
            surface = surface,
            border = border,
            muted = muted,
        )
        return
    }

    snapshot.userInfo?.let { u ->
        SectionCard(title = "校本部数字身份", surface = surface, border = border) {
            val line1 = listOfNotNull(
                u.name?.takeIf { it.isNotBlank() },
                u.number?.takeIf { it.isNotBlank() } ?: u.username?.takeIf { it.isNotBlank() },
                u.identityType?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            Text(line1.ifBlank { "已认证用户" }, fontWeight = FontWeight.SemiBold)
            u.departName?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.body2, color = muted)
            }
        }
    }

    // 我的任务
    SectionCard(
        title = "我的待办任务（${snapshot.taskTotal}）",
        surface = surface,
        border = border,
    ) {
        if (snapshot.tasks.isEmpty()) {
            Text("暂无待办任务。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            snapshot.tasks.forEach { task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(task.title, fontWeight = FontWeight.Medium)
                        val meta = listOfNotNull(
                            task.appName.takeIf { it.isNotBlank() },
                            task.createTime.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.caption, color = muted)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (task.status.isNotBlank()) {
                            StatusBadge(text = task.status, color = warnColor)
                        }
                        OutlinedButton(
                            onClick = {
                                onOpenUrl(task.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.FUWU_HIT.homeUrl, task.title)
                            },
                        ) {
                            Text("打开原网页")
                        }
                    }
                }
            }
        }
    }

    // 我的申请
    SectionCard(
        title = "我的申请（共 ${snapshot.sessionTotal} 项 · 在办 ${snapshot.runningCount} 项）",
        surface = surface,
        border = border,
    ) {
        if (snapshot.sessions.isEmpty()) {
            Text("暂无申请记录。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            snapshot.sessions.forEach { sess ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(sess.appName, fontWeight = FontWeight.Medium)
                        if (sess.createTime.isNotBlank()) {
                            Text(sess.createTime, style = MaterialTheme.typography.caption, color = muted)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val isRunning = sess.status.equals("running", ignoreCase = true) || sess.status == "审批中"
                        if (sess.status.isNotBlank()) {
                            StatusBadge(
                                text = if (sess.status.equals("running", true)) "审批中" else sess.status,
                                color = if (isRunning) primary else okColor,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onOpenUrl(sess.url?.takeIf { it.isNotBlank() } ?: AffairsServiceKind.FUWU_HIT.homeUrl, sess.appName)
                            },
                        ) {
                            Text("打开原网页")
                        }
                    }
                }
            }
        }
    }

    // 消息通知
    SectionCard(
        title = "办事消息（${snapshot.messageTotal}）",
        surface = surface,
        border = border,
    ) {
        if (snapshot.messages.isEmpty()) {
            Text("暂无消息通知。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            snapshot.messages.forEachIndexed { idx, msg ->
                if (idx > 0) Divider(color = border)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (msg.createTime.isNotBlank()) {
                            Text(msg.createTime, style = MaterialTheme.typography.caption, color = muted)
                        }
                    }
                    if (msg.content.isNotBlank()) {
                        Text(msg.content, style = MaterialTheme.typography.body2, color = muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    surface: Color,
    border: Color,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(10.dp))
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.subtitle1,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}

@Composable
private fun EmptySectionCard(
    title: String,
    subtitle: String,
    surface: Color,
    border: Color,
    muted: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(10.dp))
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.body2, color = muted)
    }
}

@Composable
private fun StatusBadge(
    text: String,
    color: Color,
) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}
