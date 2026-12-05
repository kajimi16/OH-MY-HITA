package com.stupidtree.hita.desktop.portal

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Slider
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

private data class PendingBadmintonSlot(
    val court: BadmintonCourt,
    val date: String,
    val slot: BadmintonSlot,
)

@Composable
internal fun PortalPluginPanel(
    controller: PortalController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var selectedTab by remember { mutableStateOf(PortalTab.CARD) }
    var manualInput by remember { mutableStateOf("") }
    var treatAsTicket by remember { mutableStateOf(false) }
    var showManualLogin by remember { mutableStateOf(false) }
    var beginTimeFilter by remember { mutableStateOf("") }
    var endTimeFilter by remember { mutableStateOf("") }
    var appSearch by remember { mutableStateOf("") }
    var showConsentDialog by remember { mutableStateOf(false) }
    var pendingSlot by remember { mutableStateOf<PendingBadmintonSlot?>(null) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部连接与认证卡片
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "校园门户与生活（dxcdp.hitsz.edu.cn）",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                    )
                    val userSummary = uiState.userProfile?.let { u ->
                        listOfNotNull(
                            u.name?.takeIf { it.isNotBlank() },
                            u.loginName?.takeIf { it.isNotBlank() },
                            u.department?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                    }.orEmpty()
                    val statusLine = buildString {
                        append("纯 JVM 桌面插件 · Desktop API v").append(apiVersion)
                        if (userSummary.isNotBlank()) append(" · ").append(userSummary)
                        uiState.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                    }
                    Text(text = statusLine, style = MaterialTheme.typography.caption, color = muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uiState.loggedIn && !uiState.sessionExpired) {
                        Button(onClick = { controller.refreshAll() }, enabled = !uiState.busy) {
                            Text("刷新数据")
                        }
                        OutlinedButton(onClick = { controller.openPortalHome() }) {
                            Text("门户网页")
                        }
                        OutlinedButton(
                            onClick = {
                                manualInput = ""
                                controller.logout()
                            },
                            enabled = !uiState.busy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                        ) {
                            Text("退出门户")
                        }
                    } else {
                        if (controller.webLoginAvailable) {
                            Button(onClick = { controller.openAutoLogin() }, enabled = !uiState.busy) {
                                Text("一键 CAS 登录（${controller.webLoginBrowserName ?: "内置"}）")
                            }
                        }
                        OutlinedButton(onClick = { showManualLogin = !showManualLogin }) {
                            Text(if (showManualLogin) "收起手动凭据" else "手动粘贴凭据")
                        }
                        OutlinedButton(onClick = { controller.openPortalHome() }) {
                            Text("门户网页")
                        }
                    }
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let { Text(it, style = MaterialTheme.typography.caption, color = primary) }
            }

            if (!uiState.loggedIn || uiState.sessionExpired) {
                Text(
                    text = if (uiState.sessionExpired) {
                        "门户会话已失效或超时，请重新通过 CAS 认证或粘贴新的回调 ?t= / token。"
                    } else {
                        "登录后可查询校园卡余额与流水、6 类官方通知、图书借阅、办事进度、校内应用及羽毛球场地。"
                    },
                    style = MaterialTheme.typography.body2,
                    color = if (uiState.sessionExpired) error else muted,
                )
                if (showManualLogin || !controller.webLoginAvailable || uiState.sessionExpired) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { treatAsTicket = false },
                            colors = if (!treatAsTicket) {
                                ButtonDefaults.outlinedButtonColors(contentColor = primary)
                            } else {
                                ButtonDefaults.outlinedButtonColors(contentColor = muted)
                            },
                        ) {
                            Text("自动识别 / Token")
                        }
                        OutlinedButton(
                            onClick = { treatAsTicket = true },
                            colors = if (treatAsTicket) {
                                ButtonDefaults.outlinedButtonColors(contentColor = primary)
                            } else {
                                ButtonDefaults.outlinedButtonColors(contentColor = muted)
                            },
                        ) {
                            Text("CAS 票据 t 换票")
                        }
                    }
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !uiState.busy,
                        label = {
                            Text(
                                if (treatAsTicket) {
                                    "粘贴含 ?t= 的回调 URL 或裸票据 t"
                                } else {
                                    "粘贴门户 token、{\"value\":\"...\"} 或含 ?t= 的回调 URL"
                                },
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Button(
                        onClick = {
                            val raw = manualInput
                            manualInput = ""
                            controller.submitManualCredential(raw, treatAsTicket = treatAsTicket)
                        },
                        enabled = !uiState.busy && manualInput.isNotBlank(),
                    ) {
                        Text("验证并连接门户")
                    }
                }
            }

            uiState.infoMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = okColor) }
            uiState.errorMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = error) }
        }

        // 功能标签页
        TabRow(selectedTabIndex = selectedTab.ordinal) {
            PortalTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = { Text(tab.label) },
                )
            }
        }

        when (selectedTab) {
            PortalTab.CARD -> CardTabSection(
                uiState = uiState,
                beginTimeFilter = beginTimeFilter,
                endTimeFilter = endTimeFilter,
                onBeginTimeChange = { beginTimeFilter = it },
                onEndTimeChange = { endTimeFilter = it },
                onRefresh = { page ->
                    controller.refreshCard(
                        pageNum = page,
                        beginTime = beginTimeFilter.takeIf { it.isNotBlank() },
                        endTime = endTimeFilter.takeIf { it.isNotBlank() },
                    )
                },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
                okColor = okColor,
                error = error,
            )

            PortalTab.NEWS -> NewsTabSection(
                uiState = uiState,
                onSelectCategory = { cat, page -> controller.selectNewsCategory(cat, pageNum = page) },
                onOpenUrl = { url, title -> controller.openExternalUrl(url, title) },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
            )

            PortalTab.LIFE -> LifeTabSection(
                uiState = uiState,
                onRefresh = { status -> controller.refreshLife(applyStatus = status) },
                onOpenUrl = { url, title -> controller.openExternalUrl(url, title) },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
            )

            PortalTab.APPS -> AppsTabSection(
                uiState = uiState,
                searchQuery = appSearch,
                onSearchChange = { appSearch = it },
                onRefresh = { controller.refreshApps() },
                onOpenUrl = { url, name -> controller.openExternalUrl(url, name) },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
            )

            PortalTab.BADMINTON -> BadmintonTabSection(
                uiState = uiState,
                onRefresh = { controller.refreshBadminton() },
                onSelectCourt = { id -> controller.selectBadmintonCourt(id) },
                onOpenBizBrowser = { controller.openBadmintonBizPortal() },
                onShowConsent = { showConsentDialog = true },
                onBookSlot = { court, date, slot ->
                    if (!controller.isWriteConsentAccepted()) {
                        showConsentDialog = true
                    } else {
                        pendingSlot = PendingBadmintonSlot(court, date, slot)
                    }
                },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
                okColor = okColor,
                warnColor = warnColor,
                error = error,
            )
        }
    }

    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = { showConsentDialog = false },
            title = { Text("写操作风险协议确认") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(controller.writeConsentSummary(), style = MaterialTheme.typography.body2)
                    Text(
                        "你也可以随时点击「浏览器打开预约页 (/biz/)」在官方网页端完成预约。",
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showConsentDialog = false }) { Text("取消") }
                    OutlinedButton(onClick = {
                        showConsentDialog = false
                        controller.openBadmintonBizPortal()
                    }) {
                        Text("打开 /biz/ 网页")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        controller.acceptWriteConsent()
                        showConsentDialog = false
                    },
                ) {
                    Text("同意风险并启用")
                }
            },
        )
    }

    pendingSlot?.let { target ->
        BadmintonBookingConfirmDialog(
            target = target,
            user = uiState.badmintonUser,
            profile = uiState.userProfile,
            captcha = uiState.badmintonCaptcha,
            busy = uiState.busy,
            onDismiss = {
                controller.clearBadmintonCaptcha()
                pendingSlot = null
            },
            onOpenBizBrowser = { controller.openBadmintonBizPortal() },
            onSaveDraft = { payload ->
                controller.saveBadmintonDraft(payload)
                pendingSlot = null
            },
            onRequestCaptcha = { controller.requestBadmintonCaptcha() },
            onConfirmWithCaptcha = { payload, token, x ->
                controller.verifyAndConfirmBadmintonBooking(payload, token, x)
                pendingSlot = null
            },
        )
    }
}

@Composable
private fun CardTabSection(
    uiState: PortalUiState,
    beginTimeFilter: String,
    endTimeFilter: String,
    onBeginTimeChange: (String) -> Unit,
    onEndTimeChange: (String) -> Unit,
    onRefresh: (Int) -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    error: Color,
) {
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
            Text("校园卡余额与消费流水", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
            Button(onClick = { onRefresh(1) }, enabled = uiState.loggedIn && !uiState.busy) {
                Text("查询校园卡")
            }
        }

        uiState.cardSummary?.let { card ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(subtleBg, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "当前余额：￥${card.balanceYuan}（卡状态：${card.cardStatus}）",
                    style = MaterialTheme.typography.h6,
                    fontWeight = FontWeight.Bold,
                    color = primary,
                )
                val spendingParts = listOfNotNull(
                    card.yesterdaySpending?.let { "昨日 ￥$it" },
                    card.weekSpending?.let { "本周 ￥$it" },
                    card.monthSpending?.let { "本月 ￥$it" },
                )
                if (spendingParts.isNotEmpty()) {
                    Text(spendingParts.joinToString(" · "), style = MaterialTheme.typography.body2)
                }
                if (card.updatedTime.isNotBlank()) {
                    Text("卡务更新时间：${card.updatedTime}", style = MaterialTheme.typography.caption, color = muted)
                }
            }
        } ?: Text("尚未加载校园卡余额。", style = MaterialTheme.typography.body2, color = muted)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = beginTimeFilter,
                onValueChange = onBeginTimeChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("开始时间（可选 yyyy/MM/dd HH:mm:ss）") },
            )
            OutlinedTextField(
                value = endTimeFilter,
                onValueChange = onEndTimeChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("结束时间（可选 yyyy/MM/dd HH:mm:ss）") },
            )
        }

        val page = uiState.transactionsPage
        if (page != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("流水明细（第 ${page.pageNum} 页 / 共 ${page.total} 条）", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onRefresh((page.pageNum - 1).coerceAtLeast(1)) },
                        enabled = uiState.loggedIn && !uiState.busy && page.pageNum > 1,
                    ) { Text("上一页") }
                    OutlinedButton(
                        onClick = { onRefresh(page.pageNum + 1) },
                        enabled = uiState.loggedIn && !uiState.busy && page.items.size >= page.pageSize,
                    ) { Text("下一页") }
                }
            }
            if (page.items.isEmpty()) {
                Text("当前筛选范围内无流水记录。", style = MaterialTheme.typography.body2, color = muted)
            } else {
                page.items.forEach { tx ->
                    val negative = (tx.amountFen ?: 0L) < 0L || tx.amountYuan.startsWith("-")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(8.dp))
                            .border(1.dp, border, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tx.merchantName, fontWeight = FontWeight.Medium)
                            Text(
                                text = listOfNotNull(
                                    tx.transactionName.takeIf { it.isNotBlank() },
                                    tx.effectDate.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.caption,
                                color = muted,
                            )
                        }
                        Text(
                            text = "${if (negative) "" else "+"}￥${tx.amountYuan}",
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (negative) error else okColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NewsTabSection(
    uiState: PortalUiState,
    onSelectCategory: (PortalNewsCategory, Int) -> Unit,
    onOpenUrl: (String, String) -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
) {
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
            Text("校内官方资讯（6 类 JSON 订阅源）", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
            Button(
                onClick = { onSelectCategory(uiState.selectedNewsCategory, uiState.newsPageNum) },
                enabled = uiState.loggedIn && !uiState.busy,
            ) {
                Text("刷新当前分类")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PortalNewsCategory.entries.forEach { cat ->
                val selected = uiState.selectedNewsCategory == cat
                OutlinedButton(
                    onClick = { onSelectCategory(cat, 1) },
                    enabled = uiState.loggedIn && !uiState.busy,
                    colors = if (selected) {
                        ButtonDefaults.outlinedButtonColors(
                            backgroundColor = primary.copy(alpha = 0.12f),
                            contentColor = primary,
                        )
                    } else {
                        ButtonDefaults.outlinedButtonColors(contentColor = muted)
                    },
                ) {
                    Text(cat.label)
                }
            }
        }

        val items = uiState.newsByCategory[uiState.selectedNewsCategory].orEmpty()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${uiState.selectedNewsCategory.label} · 第 ${uiState.newsPageNum} 页（${items.size} 条）", style = MaterialTheme.typography.caption, color = muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onSelectCategory(uiState.selectedNewsCategory, (uiState.newsPageNum - 1).coerceAtLeast(1)) },
                    enabled = uiState.loggedIn && !uiState.busy && uiState.newsPageNum > 1,
                ) { Text("上一页") }
                OutlinedButton(
                    onClick = { onSelectCategory(uiState.selectedNewsCategory, uiState.newsPageNum + 1) },
                    enabled = uiState.loggedIn && !uiState.busy && items.isNotEmpty(),
                ) { Text("下一页") }
            }
        }

        if (items.isEmpty()) {
            Text("点击上方分类按钮即可加载对应官方资讯。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            items.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, fontWeight = FontWeight.Medium)
                        Text(
                            text = listOfNotNull(
                                item.department.takeIf { it.isNotBlank() },
                                item.publishTime.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                    }
                    if (!item.url.isNullOrBlank()) {
                        OutlinedButton(onClick = { onOpenUrl(item.url, item.title) }) {
                            Text("查看原文")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LifeTabSection(
    uiState: PortalUiState,
    onRefresh: (String) -> Unit,
    onOpenUrl: (String, String) -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
) {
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
            Text("图书借阅与个人办事申请", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
            Button(
                onClick = { onRefresh(uiState.applyStatusFilter) },
                enabled = uiState.loggedIn && !uiState.busy,
            ) { Text("刷新借阅与办事") }
        }

        val borrows = uiState.bookBorrows
        Text("图书借阅（${borrows?.total ?: 0}）", fontWeight = FontWeight.SemiBold)
        if (borrows == null) {
            Text("点击「刷新借阅与办事」获取门户图书借阅明细。", style = MaterialTheme.typography.body2, color = muted)
        } else if (borrows.items.isEmpty()) {
            Text("当前无借阅记录。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            borrows.items.forEach { book ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(book.bookName, fontWeight = FontWeight.Medium)
                        Text(
                            text = "借出：${book.borrowDate} · 应还：${book.dueDate}",
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                    }
                    Text(book.status.ifBlank { "在借" }, color = primary, fontWeight = FontWeight.Medium)
                }
            }
        }

        Divider(color = border)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("我的办事申请（${uiState.myApplies?.total ?: 0}）", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onRefresh("0") },
                    enabled = uiState.loggedIn && !uiState.busy,
                    colors = if (uiState.applyStatusFilter == "0") {
                        ButtonDefaults.outlinedButtonColors(contentColor = primary)
                    } else {
                        ButtonDefaults.outlinedButtonColors(contentColor = muted)
                    },
                ) { Text("进行中") }
                OutlinedButton(
                    onClick = { onRefresh("1") },
                    enabled = uiState.loggedIn && !uiState.busy,
                    colors = if (uiState.applyStatusFilter == "1") {
                        ButtonDefaults.outlinedButtonColors(contentColor = primary)
                    } else {
                        ButtonDefaults.outlinedButtonColors(contentColor = muted)
                    },
                ) { Text("已完成") }
            }
        }

        val applies = uiState.myApplies
        if (applies == null) {
            Text("点击「刷新借阅与办事」查看我的办事进度。", style = MaterialTheme.typography.body2, color = muted)
        } else if (applies.items.isEmpty()) {
            Text("当前分类下暂无办事申请。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            applies.items.forEach { apply ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(apply.title, fontWeight = FontWeight.Medium)
                        Text(
                            text = listOfNotNull(
                                apply.status.takeIf { it.isNotBlank() },
                                apply.time.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                    }
                    if (!apply.url.isNullOrBlank()) {
                        OutlinedButton(onClick = { onOpenUrl(apply.url, apply.title) }) {
                            Text("打开")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppsTabSection(
    uiState: PortalUiState,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenUrl: (String, String) -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
) {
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
            Text("校内应用目录（点击直达浏览器）", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
            Button(onClick = onRefresh, enabled = uiState.loggedIn && !uiState.busy) {
                Text("加载应用列表")
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("搜索应用名称或主管部门") },
        )

        val keyword = searchQuery.trim()
        val filterFn: (PortalAppEntrance) -> Boolean = { app ->
            keyword.isEmpty() ||
                app.name.contains(keyword, ignoreCase = true) ||
                app.deptName.contains(keyword, ignoreCase = true)
        }

        val hot = uiState.hotApps.filter(filterFn)
        if (hot.isNotEmpty()) {
            Text("热门应用（${hot.size}）", fontWeight = FontWeight.SemiBold, color = primary)
            hot.forEach { app ->
                AppEntranceRow(app, onOpenUrl, subtleBg, border, muted)
            }
            Divider(color = border)
        }

        val all = uiState.allApps.filter(filterFn)
        Text("全部应用入口（${all.size}）", fontWeight = FontWeight.SemiBold)
        if (all.isEmpty()) {
            Text("点击「加载应用列表」获取门户全部直达入口。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            all.forEach { app ->
                AppEntranceRow(app, onOpenUrl, subtleBg, border, muted)
            }
        }
    }
}

@Composable
private fun AppEntranceRow(
    app: PortalAppEntrance,
    onOpenUrl: (String, String) -> Unit,
    subtleBg: Color,
    border: Color,
    muted: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(subtleBg, RoundedCornerShape(8.dp))
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(app.name, fontWeight = FontWeight.Medium)
            val meta = listOfNotNull(
                app.deptName.takeIf { it.isNotBlank() },
                app.type.takeIf { it.isNotBlank() },
                if (app.visitsCount > 0) "访问 ${app.visitsCount}" else null,
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.caption, color = muted)
            }
        }
        if (app.url.isNotBlank()) {
            OutlinedButton(onClick = { onOpenUrl(app.url, app.name) }) {
                Text("打开")
            }
        }
    }
}

@Composable
private fun BadmintonTabSection(
    uiState: PortalUiState,
    onRefresh: () -> Unit,
    onSelectCourt: (String) -> Unit,
    onOpenBizBrowser: () -> Unit,
    onShowConsent: () -> Unit,
    onBookSlot: (BadmintonCourt, String, BadmintonSlot) -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
    warnColor: Color,
    error: Color,
) {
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("校内羽毛球场地查询与预约（dxcdp /biz/）", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
                Text("次日场地每日 08:00 开放；提交正式预约需人工完成滑块验证。", style = MaterialTheme.typography.caption, color = muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRefresh, enabled = uiState.loggedIn && !uiState.busy) {
                    Text("查询场地与时段")
                }
                OutlinedButton(onClick = onOpenBizBrowser) {
                    Text("浏览器打开预约页 (/biz/)")
                }
            }
        }

        // 写操作风险协议拦截横幅
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (uiState.writeConsentAccepted) okColor.copy(alpha = 0.08f) else warnColor.copy(alpha = 0.12f),
                    RoundedCornerShape(8.dp),
                )
                .border(
                    1.dp,
                    if (uiState.writeConsentAccepted) okColor.copy(alpha = 0.35f) else warnColor.copy(alpha = 0.45f),
                    RoundedCornerShape(8.dp),
                )
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (uiState.writeConsentAccepted) {
                    "已确认宿主写操作风险协议：内置预约需二次弹窗确认并由人工拖动滑块验证。"
                } else {
                    "内置预约写操作处于锁定状态：请先阅读并同意写操作风险协议，或直接使用右侧浏览器预约。"
                },
                style = MaterialTheme.typography.caption,
                color = if (uiState.writeConsentAccepted) okColor else warnColor,
                modifier = Modifier.weight(1f),
            )
            if (!uiState.writeConsentAccepted) {
                OutlinedButton(onClick = onShowConsent) {
                    Text("查看并同意协议")
                }
            }
        }

        uiState.lastBookingResult?.let { res ->
            Text(
                text = "最近预约结果：${res.message}${res.applyId?.let { "（单号 $it）" }.orEmpty()}",
                style = MaterialTheme.typography.body2,
                color = okColor,
            )
        }

        if (uiState.badmintonCourts.isEmpty()) {
            Text("点击「查询场地与时段」加载羽毛球馆各场地状态。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                uiState.badmintonCourts.forEach { court ->
                    val selected = court.id == uiState.selectedCourtId
                    OutlinedButton(
                        onClick = { onSelectCourt(court.id) },
                        enabled = !uiState.busy,
                        colors = if (selected) {
                            ButtonDefaults.outlinedButtonColors(
                                backgroundColor = primary.copy(alpha = 0.12f),
                                contentColor = primary,
                            )
                        } else {
                            ButtonDefaults.outlinedButtonColors(contentColor = muted)
                        },
                    ) {
                        Text(if (court.location.isNotBlank()) "${court.name}（${court.location}）" else court.name)
                    }
                }
            }

            val selectedCourt = uiState.badmintonCourts.firstOrNull { it.id == uiState.selectedCourtId }
            if (selectedCourt != null) {
                uiState.badmintonDays.forEach { day ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(subtleBg, RoundedCornerShape(8.dp))
                            .border(1.dp, border, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${day.date} · ${if (day.isAvail) "可预约" else "暂未开放"}",
                                fontWeight = FontWeight.SemiBold,
                                color = if (day.isAvail) okColor else error,
                            )
                            if (day.timeBlocks.isNotEmpty()) {
                                Text(
                                    text = "屏蔽：" + day.timeBlocks.joinToString(", ") { "${it.startTime}-${it.endTime}" },
                                    style = MaterialTheme.typography.caption,
                                    color = muted,
                                )
                            }
                        }

                        day.slots.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { slot ->
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .background(surface, RoundedCornerShape(6.dp))
                                            .border(1.dp, border, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column {
                                            Text(
                                                text = "${slot.startTime}-${slot.endTime}",
                                                fontWeight = FontWeight.Medium,
                                                fontFamily = FontFamily.Monospace,
                                            )
                                            Text(
                                                text = if (slot.available) "可预约" else (slot.reason ?: "不可约"),
                                                style = MaterialTheme.typography.caption,
                                                color = if (slot.available) okColor else muted,
                                            )
                                        }
                                        Button(
                                            onClick = { onBookSlot(selectedCourt, day.date, slot) },
                                            enabled = slot.available && !uiState.busy,
                                        ) {
                                            Text("预约")
                                        }
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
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
private fun BadmintonBookingConfirmDialog(
    target: PendingBadmintonSlot,
    user: BadmintonUserInfo?,
    profile: PortalUserProfile?,
    captcha: BadmintonCaptchaChallenge?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onOpenBizBrowser: () -> Unit,
    onSaveDraft: (BadmintonBookingPayload) -> Unit,
    onRequestCaptcha: () -> Unit,
    onConfirmWithCaptcha: (BadmintonBookingPayload, String, Int) -> Unit,
) {
    var applyName by remember(user, profile) {
        mutableStateOf(user?.name?.ifBlank { profile?.name.orEmpty() } ?: profile?.name.orEmpty())
    }
    var personId by remember(user, profile) {
        mutableStateOf(user?.personId?.ifBlank { profile?.loginName.orEmpty() } ?: profile?.loginName.orEmpty())
    }
    var unitName by remember(user, profile) {
        mutableStateOf(user?.unitName?.ifBlank { profile?.department.orEmpty() } ?: profile?.department.orEmpty())
    }
    var contact by remember(user) { mutableStateOf(user?.contact.orEmpty()) }
    var sliderX by remember(captcha) { mutableStateOf(0f) }

    fun buildPayload() = BadmintonBookingPayload(
        applyName = applyName.trim(),
        personId = personId.trim(),
        applyUnitName = unitName.trim(),
        contact = contact.trim(),
        bdmId = target.court.id,
        bdmName = target.court.name,
        bookingDate = target.date,
        bookingTime = target.slot.bookingTime,
        bookingCategory = "1",
    )

    val formValid = applyName.isNotBlank() && personId.isNotBlank() && unitName.isNotBlank() && contact.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认羽毛球场地预约") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("场地：${target.court.name}")
                Text("日期与时段：${target.date} ${target.slot.startTime}-${target.slot.endTime}")
                OutlinedTextField(
                    value = applyName,
                    onValueChange = { applyName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("申请人姓名") },
                )
                OutlinedTextField(
                    value = personId,
                    onValueChange = { personId = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("学工号") },
                )
                OutlinedTextField(
                    value = unitName,
                    onValueChange = { unitName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("所在院系 / 单位") },
                )
                OutlinedTextField(
                    value = contact,
                    onValueChange = { contact = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("联系电话") },
                )

                if (captcha != null) {
                    Divider()
                    Text("请手动拖动滑块对齐拼图缺口：", fontWeight = FontWeight.SemiBold)
                    val bgBitmap = remember(captcha.bgDataUri) { decodeDataUriBitmap(captcha.bgDataUri) }
                    val sliderBitmap = remember(captcha.sliderDataUri) { decodeDataUriBitmap(captcha.sliderDataUri) }
                    if (bgBitmap != null) {
                        Box(
                            modifier = Modifier
                                .width(captcha.width.coerceIn(200, 420).dp)
                                .height(160.dp),
                        ) {
                            Image(
                                bitmap = bgBitmap,
                                contentDescription = "滑块背景",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.FillBounds,
                            )
                            if (sliderBitmap != null) {
                                Image(
                                    bitmap = sliderBitmap,
                                    contentDescription = "滑块拼图",
                                    modifier = Modifier
                                        .offset { IntOffset(sliderX.roundToInt(), captcha.y) }
                                        .width(captcha.blockSize.dp)
                                        .height(captcha.blockSize.dp),
                                )
                            }
                        }
                    } else {
                        Text("滑块坐标（${sliderX.roundToInt()} / ${captcha.width}）", style = MaterialTheme.typography.caption)
                    }
                    Slider(
                        value = sliderX,
                        onValueChange = { sliderX = it },
                        valueRange = 0f..captcha.width.coerceAtLeast(100).toFloat(),
                    )
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss) { Text("取消") }
                OutlinedButton(onClick = {
                    onDismiss()
                    onOpenBizBrowser()
                }) { Text("网页预约 (/biz/)") }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onSaveDraft(buildPayload()) },
                    enabled = formValid && !busy,
                ) {
                    Text("暂存草稿")
                }
                if (captcha == null) {
                    Button(
                        onClick = onRequestCaptcha,
                        enabled = formValid && !busy,
                    ) {
                        Text("获取人工滑块")
                    }
                } else {
                    Button(
                        onClick = { onConfirmWithCaptcha(buildPayload(), captcha.token, sliderX.roundToInt()) },
                        enabled = formValid && !busy,
                    ) {
                        Text("提交确认预约")
                    }
                }
            }
        },
    )
}

private fun decodeDataUriBitmap(dataUri: String): ImageBitmap? {
    val clean = dataUri.trim()
    if (clean.isEmpty()) return null
    val base64Part = clean.substringAfter("base64,", clean)
    return runCatching {
        val bytes = Base64.getDecoder().decode(base64Part)
        ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
    }.getOrNull()
}
