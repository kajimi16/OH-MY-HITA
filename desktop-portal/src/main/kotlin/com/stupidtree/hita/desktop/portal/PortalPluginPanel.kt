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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Divider
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    @Suppress("UNUSED_PARAMETER") apiVersion: Int,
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

    val t = pluginUiTokens()
    val connected = uiState.loggedIn && !uiState.sessionExpired

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部紧凑认证与状态条（固定于滚动区上方）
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
                    val dotColor = when {
                        uiState.sessionExpired -> t.dangerDot
                        connected -> t.successDot
                        else -> t.textMuted
                    }
                    Box(modifier = Modifier.size(7.dp).background(dotColor, CircleShape))
                    val userSummary = uiState.userProfile?.let { u ->
                        listOfNotNull(
                            u.name?.takeIf { it.isNotBlank() },
                            u.loginName?.takeIf { it.isNotBlank() },
                            u.department?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                    }.orEmpty()
                    val statusText = when {
                        uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage!!
                        uiState.sessionExpired -> "门户会话已失效，请重新认证"
                        connected -> buildString {
                            append("已连接")
                            if (userSummary.isNotBlank()) append(" · ").append(userSummary)
                            uiState.verifiedAtText?.let { append(" · 同步于 ").append(it) }
                        }
                        else -> "未连接校园门户 · 登录后可查看校园卡、通知与场地预约"
                    }
                    Text(
                        text = statusText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TnumTextStyle,
                        color = if (uiState.sessionExpired) t.dangerText else t.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (connected) {
                        PluginButton(
                            text = "刷新数据",
                            onClick = { controller.refreshAll() },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy,
                            height = 28.dp,
                        )
                        PluginButton(
                            text = "门户网页",
                            onClick = { controller.openPortalHome() },
                            variant = PluginButtonVariant.OUTLINE,
                            height = 28.dp,
                        )
                        PluginButton(
                            text = "退出",
                            onClick = {
                                manualInput = ""
                                controller.logout()
                            },
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                        )
                    } else {
                        if (controller.webLoginAvailable) {
                            PluginButton(
                                text = "CAS 登录（${controller.webLoginBrowserName ?: "内置"}）",
                                onClick = { controller.openAutoLogin() },
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !uiState.busy,
                                height = 28.dp,
                            )
                        }
                        PluginButton(
                            text = if (showManualLogin) "收起凭据" else "手动凭据",
                            onClick = { showManualLogin = !showManualLogin },
                            variant = PluginButtonVariant.OUTLINE,
                            height = 28.dp,
                        )
                        PluginButton(
                            text = "门户网页",
                            onClick = { controller.openPortalHome() },
                            variant = PluginButtonVariant.GHOST,
                            height = 28.dp,
                        )
                    }
                }
            }

            if (!connected && (showManualLogin || !controller.webLoginAvailable || uiState.sessionExpired)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.subtleSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, t.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginSegmentedTabs(
                            items = listOf(
                                SegmentedTabItem(false, "自动识别 / 令牌"),
                                SegmentedTabItem(true, "CAS 票据换票"),
                            ),
                            selected = treatAsTicket,
                            onSelect = { treatAsTicket = it },
                        )
                        Text(
                            text = if (uiState.sessionExpired) "请粘贴新的回调链接或令牌" else "凭据仅保存在本地插件目录",
                            fontSize = 11.sp,
                            color = if (uiState.sessionExpired) t.dangerText else t.textMuted,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginTextField(
                            value = manualInput,
                            onValueChange = { manualInput = it },
                            placeholder = if (treatAsTicket) {
                                "粘贴含 ?t= 的回调 URL 或票据"
                            } else {
                                "粘贴门户令牌、JSON 凭据或回调 URL"
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !uiState.busy,
                            height = 36.dp,
                            visualTransformation = PasswordVisualTransformation(),
                            allowClear = true,
                        )
                        PluginButton(
                            text = "验证并连接",
                            onClick = {
                                val raw = manualInput
                                manualInput = ""
                                controller.submitManualCredential(raw, treatAsTicket = treatAsTicket)
                            },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !uiState.busy && manualInput.isNotBlank(),
                            height = 36.dp,
                        )
                    }
                }
            }

            uiState.infoMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.SUCCESS) }
            uiState.errorMessage?.let { PluginStatusBanner(message = it, tone = PluginBadgeTone.DANGER) }

            PluginSegmentedTabs(
                items = PortalTab.entries.map { tab -> SegmentedTabItem(key = tab, label = tab.label) },
                selected = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.fillMaxWidth(),
            )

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
                )

                PortalTab.NEWS -> NewsTabSection(
                    uiState = uiState,
                    onSelectCategory = { cat, page -> controller.selectNewsCategory(cat, pageNum = page) },
                    onOpenUrl = { url, title -> controller.openExternalUrl(url, title) },
                )

                PortalTab.LIFE -> LifeTabSection(
                    uiState = uiState,
                    onRefresh = { status -> controller.refreshLife(applyStatus = status) },
                    onOpenUrl = { url, title -> controller.openExternalUrl(url, title) },
                )

                PortalTab.APPS -> AppsTabSection(
                    uiState = uiState,
                    searchQuery = appSearch,
                    onSearchChange = { appSearch = it },
                    onRefresh = { controller.refreshApps() },
                    onOpenUrl = { url, name -> controller.openExternalUrl(url, name) },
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
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = { showConsentDialog = false },
            title = {
                Text(
                    "写操作风险协议确认",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        controller.writeConsentSummary(),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = t.textPrimary,
                    )
                    Text(
                        "你也可以随时在官方网页端完成羽毛球场地预约。",
                        fontSize = 12.sp,
                        color = t.textMuted,
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "取消",
                        onClick = { showConsentDialog = false },
                        variant = PluginButtonVariant.OUTLINE,
                    )
                    PluginButton(
                        text = "打开官方预约页",
                        onClick = {
                            showConsentDialog = false
                            controller.openBadmintonBizPortal()
                        },
                        variant = PluginButtonVariant.SUBTLE,
                    )
                }
            },
            confirmButton = {
                PluginButton(
                    text = "同意风险并启用",
                    onClick = {
                        controller.acceptWriteConsent()
                        showConsentDialog = false
                    },
                    variant = PluginButtonVariant.PRIMARY,
                )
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
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校园卡余额与消费流水",
        trailing = {
            PluginButton(
                text = "查询校园卡",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        uiState.cardSummary?.let { card ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("当前校园卡余额", fontSize = 12.sp, color = t.textSecondary)
                        Text(
                            text = "￥${card.balanceYuan}",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            style = TnumTextStyle,
                            color = t.primary,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PluginBadge(
                            text = card.cardStatus,
                            tone = if ("正常" in card.cardStatus) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
                            showDot = true,
                        )
                        if (card.updatedTime.isNotBlank()) {
                            Text(
                                text = "更新于 ${card.updatedTime}",
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                    }
                }
                val spendingParts = listOfNotNull(
                    card.yesterdaySpending?.let { "昨日 ￥$it" },
                    card.weekSpending?.let { "本周 ￥$it" },
                    card.monthSpending?.let { "本月 ￥$it" },
                )
                if (spendingParts.isNotEmpty()) {
                    Divider(color = t.border)
                    Text(
                        text = spendingParts.joinToString(" · "),
                        fontSize = 12.sp,
                        style = TnumTextStyle,
                        color = t.textSecondary,
                    )
                }
            }
        } ?: Text("尚未加载校园卡余额。", fontSize = 12.sp, color = t.textMuted)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            PluginTextField(
                value = beginTimeFilter,
                onValueChange = onBeginTimeChange,
                label = "开始时间（可选）",
                placeholder = "yyyy/MM/dd HH:mm:ss",
                modifier = Modifier.weight(1f),
                height = 34.dp,
                allowClear = true,
            )
            PluginTextField(
                value = endTimeFilter,
                onValueChange = onEndTimeChange,
                label = "结束时间（可选）",
                placeholder = "yyyy/MM/dd HH:mm:ss",
                modifier = Modifier.weight(1f),
                height = 34.dp,
                allowClear = true,
            )
            PluginButton(
                text = "筛选流水",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.loggedIn && !uiState.busy,
                height = 34.dp,
            )
        }

        val page = uiState.transactionsPage
        if (page != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "流水明细 · 第 ${page.pageNum} 页 / 共 ${page.total} 条",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PluginButton(
                        text = "上一页",
                        onClick = { onRefresh((page.pageNum - 1).coerceAtLeast(1)) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = uiState.loggedIn && !uiState.busy && page.pageNum > 1,
                        height = 28.dp,
                    )
                    PluginButton(
                        text = "下一页",
                        onClick = { onRefresh(page.pageNum + 1) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = uiState.loggedIn && !uiState.busy && page.items.size >= page.pageSize,
                        height = 28.dp,
                    )
                }
            }
            if (page.items.isEmpty()) {
                Text("当前筛选范围内无流水记录。", fontSize = 12.sp, color = t.textMuted)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.subtleSurface, RoundedCornerShape(8.dp)),
                ) {
                    page.items.forEachIndexed { idx, tx ->
                        if (idx > 0) Divider(color = t.border)
                        val negative = (tx.amountFen ?: 0L) < 0L || tx.amountYuan.startsWith("-")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = tx.merchantName,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = t.textPrimary,
                                )
                                Text(
                                    text = listOfNotNull(
                                        tx.transactionName.takeIf { it.isNotBlank() },
                                        tx.effectDate.takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                    fontSize = 11.sp,
                                    style = TnumTextStyle,
                                    color = t.textMuted,
                                )
                            }
                            Text(
                                text = "${if (negative) "" else "+"}￥${tx.amountYuan}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                style = TnumTextStyle,
                                color = if (negative) t.dangerText else t.successText,
                            )
                        }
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
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校内官方资讯",
        subtitle = "同步学校各部门官方公告与新闻动态",
        trailing = {
            PluginButton(
                text = "刷新当前分类",
                onClick = { onSelectCategory(uiState.selectedNewsCategory, uiState.newsPageNum) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PortalNewsCategory.entries.forEach { cat ->
                PluginFilterChip(
                    text = cat.label,
                    selected = uiState.selectedNewsCategory == cat,
                    onClick = { onSelectCategory(cat, 1) },
                    enabled = uiState.loggedIn && !uiState.busy,
                )
            }
        }

        val items = uiState.newsByCategory[uiState.selectedNewsCategory].orEmpty()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${uiState.selectedNewsCategory.label} · 第 ${uiState.newsPageNum} 页（${items.size} 条）",
                fontSize = 12.sp,
                style = TnumTextStyle,
                color = t.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PluginButton(
                    text = "上一页",
                    onClick = { onSelectCategory(uiState.selectedNewsCategory, (uiState.newsPageNum - 1).coerceAtLeast(1)) },
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = uiState.loggedIn && !uiState.busy && uiState.newsPageNum > 1,
                    height = 28.dp,
                )
                PluginButton(
                    text = "下一页",
                    onClick = { onSelectCategory(uiState.selectedNewsCategory, uiState.newsPageNum + 1) },
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = uiState.loggedIn && !uiState.busy && items.isNotEmpty(),
                    height = 28.dp,
                )
            }
        }

        if (items.isEmpty()) {
            Text("点击上方分类标签即可加载对应官方资讯。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                items.forEachIndexed { idx, item ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = listOfNotNull(
                                    item.department.takeIf { it.isNotBlank() },
                                    item.publishTime.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        if (!item.url.isNullOrBlank()) {
                            PluginButton(
                                text = "查看原文",
                                onClick = { onOpenUrl(item.url, item.title) },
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

@Composable
private fun LifeTabSection(
    uiState: PortalUiState,
    onRefresh: (String) -> Unit,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    val borrows = uiState.bookBorrows
    PluginSectionCard(
        title = "图书借阅（${borrows?.total ?: 0}）",
        trailing = {
            PluginButton(
                text = "刷新借阅与办事",
                onClick = { onRefresh(uiState.applyStatusFilter) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        if (borrows == null) {
            Text("点击「刷新借阅与办事」获取门户图书借阅明细。", fontSize = 12.sp, color = t.textMuted)
        } else if (borrows.items.isEmpty()) {
            Text("当前无借阅记录。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                borrows.items.forEachIndexed { idx, book ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(book.bookName, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = "借出：${book.borrowDate} · 应还：${book.dueDate}",
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        PluginBadge(
                            text = book.status.ifBlank { "在借" },
                            tone = PluginBadgeTone.INFO,
                        )
                    }
                }
            }
        }
    }

    PluginSectionCard(
        title = "我的办事申请（${uiState.myApplies?.total ?: 0}）",
        trailing = {
            PluginSegmentedTabs(
                items = listOf(
                    SegmentedTabItem("0", "进行中"),
                    SegmentedTabItem("1", "已完成"),
                ),
                selected = uiState.applyStatusFilter,
                onSelect = { status ->
                    if (uiState.loggedIn && !uiState.busy) {
                        onRefresh(status)
                    }
                },
            )
        },
    ) {
        val applies = uiState.myApplies
        if (applies == null) {
            Text("点击上方「刷新借阅与办事」查看我的办事进度。", fontSize = 12.sp, color = t.textMuted)
        } else if (applies.items.isEmpty()) {
            Text("当前分类下暂无办事申请。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                applies.items.forEachIndexed { idx, apply ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(apply.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = listOfNotNull(
                                    apply.status.takeIf { it.isNotBlank() },
                                    apply.time.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        if (!apply.url.isNullOrBlank()) {
                            PluginButton(
                                text = "打开",
                                onClick = { onOpenUrl(apply.url, apply.title) },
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

@Composable
private fun AppsTabSection(
    uiState: PortalUiState,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenUrl: (String, String) -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校内应用目录",
        subtitle = "点击直达校内各业务系统入口",
        trailing = {
            PluginButton(
                text = "加载应用列表",
                onClick = onRefresh,
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
        },
    ) {
        PluginTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = "搜索应用名称或主管部门…",
            modifier = Modifier.fillMaxWidth(),
            height = 34.dp,
            allowClear = true,
        )

        val keyword = searchQuery.trim()
        val filterFn: (PortalAppEntrance) -> Boolean = { app ->
            keyword.isEmpty() ||
                app.name.contains(keyword, ignoreCase = true) ||
                app.deptName.contains(keyword, ignoreCase = true)
        }

        val hot = uiState.hotApps.filter(filterFn)
        if (hot.isNotEmpty()) {
            Text(
                text = "热门应用（${hot.size}）",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = TnumTextStyle,
                color = t.primary,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                hot.forEachIndexed { idx, app ->
                    if (idx > 0) Divider(color = t.border)
                    AppEntranceRow(app, onOpenUrl)
                }
            }
        }

        val all = uiState.allApps.filter(filterFn)
        Text(
            text = "全部应用入口（${all.size}）",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            style = TnumTextStyle,
            color = t.textPrimary,
        )
        if (all.isEmpty()) {
            Text("点击「加载应用列表」获取门户全部直达入口。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                all.forEachIndexed { idx, app ->
                    if (idx > 0) Divider(color = t.border)
                    AppEntranceRow(app, onOpenUrl)
                }
            }
        }
    }
}

@Composable
private fun AppEntranceRow(
    app: PortalAppEntrance,
    onOpenUrl: (String, String) -> Unit,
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
            Text(app.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
            val meta = listOfNotNull(
                app.deptName.takeIf { it.isNotBlank() },
                app.type.takeIf { it.isNotBlank() },
                if (app.visitsCount > 0) "访问 ${app.visitsCount}" else null,
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
            }
        }
        if (app.url.isNotBlank()) {
            PluginButton(
                text = "打开",
                onClick = { onOpenUrl(app.url, app.name) },
                variant = PluginButtonVariant.OUTLINE,
                height = 28.dp,
            )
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
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校内羽毛球场地查询与预约",
        subtitle = "次日场地每日 08:00 开放 · 提交正式预约需人工完成滑块验证",
        trailing = {
            PluginButton(
                text = "查询场地",
                onClick = onRefresh,
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
            PluginButton(
                text = "官方网页预约",
                onClick = onOpenBizBrowser,
                variant = PluginButtonVariant.OUTLINE,
            )
        },
    ) {
        PluginStatusBanner(
            message = if (uiState.writeConsentAccepted) {
                "已确认写操作风险协议：内置预约需二次弹窗确认并由人工拖动滑块验证。"
            } else {
                "内置预约写操作处于锁定状态：请先阅读并同意写操作风险协议，或使用官方网页预约。"
            },
            tone = if (uiState.writeConsentAccepted) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
            trailing = if (!uiState.writeConsentAccepted) {
                {
                    PluginButton(
                        text = "查看并同意协议",
                        onClick = onShowConsent,
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            } else {
                null
            },
        )

        uiState.lastBookingResult?.let { res ->
            PluginStatusBanner(
                message = "最近预约结果：${res.message}${res.applyId?.let { "（单号 $it）" }.orEmpty()}",
                tone = PluginBadgeTone.SUCCESS,
            )
        }

        if (uiState.badmintonCourts.isEmpty()) {
            Text("点击「查询场地」加载羽毛球馆各场地状态。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                uiState.badmintonCourts.forEach { court ->
                    val label = if (court.location.isNotBlank()) "${court.name}（${court.location}）" else court.name
                    PluginFilterChip(
                        text = label,
                        selected = court.id == uiState.selectedCourtId,
                        onClick = { onSelectCourt(court.id) },
                        enabled = !uiState.busy,
                    )
                }
            }

            val selectedCourt = uiState.badmintonCourts.firstOrNull { it.id == uiState.selectedCourtId }
            if (selectedCourt != null) {
                uiState.badmintonDays.forEach { day ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = day.date,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TnumTextStyle,
                                    color = t.textPrimary,
                                )
                                PluginBadge(
                                    text = if (day.isAvail) "可预约" else "暂未开放",
                                    tone = if (day.isAvail) PluginBadgeTone.SUCCESS else PluginBadgeTone.DANGER,
                                    showDot = true,
                                )
                            }
                            if (day.timeBlocks.isNotEmpty()) {
                                Text(
                                    text = "屏蔽：" + day.timeBlocks.joinToString(", ") { "${it.startTime}-${it.endTime}" },
                                    fontSize = 11.sp,
                                    style = TnumTextStyle,
                                    color = t.textMuted,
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
                                            .background(t.card, RoundedCornerShape(8.dp))
                                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "${slot.startTime}-${slot.endTime}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                style = TnumTextStyle,
                                                color = t.textPrimary,
                                            )
                                            Text(
                                                text = if (slot.available) "可预约" else (slot.reason ?: "不可约"),
                                                fontSize = 11.sp,
                                                color = if (slot.available) t.successText else t.textMuted,
                                            )
                                        }
                                        PluginButton(
                                            text = "预约",
                                            onClick = { onBookSlot(selectedCourt, day.date, slot) },
                                            variant = if (slot.available) PluginButtonVariant.PRIMARY else PluginButtonVariant.OUTLINE,
                                            enabled = slot.available && !uiState.busy,
                                            height = 28.dp,
                                        )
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
    val t = pluginUiTokens()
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
        title = {
            Text(
                "确认羽毛球场地预约",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "场地：${target.court.name} · ${target.date} ${target.slot.startTime}-${target.slot.endTime}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                PluginTextField(
                    value = applyName,
                    onValueChange = { applyName = it },
                    label = "申请人姓名",
                    placeholder = "请输入姓名",
                    height = 36.dp,
                )
                PluginTextField(
                    value = personId,
                    onValueChange = { personId = it },
                    label = "学工号",
                    placeholder = "请输入学工号",
                    height = 36.dp,
                )
                PluginTextField(
                    value = unitName,
                    onValueChange = { unitName = it },
                    label = "所在院系 / 单位",
                    placeholder = "请输入院系或单位",
                    height = 36.dp,
                )
                PluginTextField(
                    value = contact,
                    onValueChange = { contact = it },
                    label = "联系电话",
                    placeholder = "请输入联系电话",
                    height = 36.dp,
                )

                if (captcha != null) {
                    Divider(color = t.border)
                    Text(
                        "请手动拖动滑块对齐拼图缺口：",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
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
                        Text(
                            text = "滑块坐标（${sliderX.roundToInt()} / ${captcha.width}）",
                            fontSize = 12.sp,
                            style = TnumTextStyle,
                            color = t.textSecondary,
                        )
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
                PluginButton(
                    text = "取消",
                    onClick = onDismiss,
                    variant = PluginButtonVariant.OUTLINE,
                )
                PluginButton(
                    text = "官方网页预约",
                    onClick = {
                        onDismiss()
                        onOpenBizBrowser()
                    },
                    variant = PluginButtonVariant.SUBTLE,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "暂存草稿",
                    onClick = { onSaveDraft(buildPayload()) },
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = formValid && !busy,
                )
                if (captcha == null) {
                    PluginButton(
                        text = "获取人工滑块",
                        onClick = onRequestCaptcha,
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = formValid && !busy,
                    )
                } else {
                    PluginButton(
                        text = "提交确认预约",
                        onClick = { onConfirmWithCaptcha(buildPayload(), captcha.token, sliderX.roundToInt()) },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = formValid && !busy,
                    )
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
