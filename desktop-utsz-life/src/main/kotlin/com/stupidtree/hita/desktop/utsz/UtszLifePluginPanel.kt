package com.stupidtree.hita.desktop.utsz

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.swing.SwingUtilities

private data class PendingSportSlice(
    val projectId: String,
    val projectName: String,
    val sliceDate: String,
    val slice: UtszSportSlice,
)

@Composable
internal fun UtszLifePluginPanel(
    controller: UtszLifeController,
    @Suppress("UNUSED_PARAMETER") apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var selectedTab by remember { mutableStateOf(UtszLifeTab.UTILITY) }
    var tokenInput by remember { mutableStateOf("") }
    var cookieInput by remember { mutableStateOf("") }
    var consoleAppIdInput by remember { mutableStateOf(UtszLifeClient.DEFAULT_CONSOLE_APP_ID) }
    var monthInput by remember {
        mutableStateOf(LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM")))
    }
    var pendingSlice by remember { mutableStateOf<PendingSportSlice?>(null) }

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

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部紧凑通道状态条与功能页签（固定于滚动区上方）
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
                        text = when {
                            uiState.synjonesExpired -> "一卡通 · 已失效"
                            uiState.synjonesConnected -> "一卡通 · 已连接"
                            else -> "一卡通 · 未配置"
                        },
                        tone = when {
                            uiState.synjonesExpired -> PluginBadgeTone.DANGER
                            uiState.synjonesConnected -> PluginBadgeTone.SUCCESS
                            else -> PluginBadgeTone.NEUTRAL
                        },
                        showDot = true,
                    )
                    PluginBadge(
                        text = when {
                            uiState.sportsExpired -> "体育中心 · 已失效"
                            uiState.sportsConnected -> "体育中心 · 已连接"
                            else -> "体育中心 · 未配置"
                        },
                        tone = when {
                            uiState.sportsExpired -> PluginBadgeTone.DANGER
                            uiState.sportsConnected -> PluginBadgeTone.SUCCESS
                            else -> PluginBadgeTone.NEUTRAL
                        },
                        showDot = true,
                    )
                    val userSummary = uiState.userProfile?.let { u ->
                        listOfNotNull(
                            u.name.takeIf { it.isNotBlank() },
                            u.studentId.takeIf { it.isNotBlank() },
                            u.departmentName.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                    }.orEmpty()
                    val trailingText = when {
                        uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage!!
                        userSummary.isNotBlank() -> userSummary
                        else -> ""
                    }
                    if (trailingText.isNotBlank()) {
                        Text(
                            text = trailingText,
                            fontSize = 12.sp,
                            style = TnumTextStyle,
                            color = t.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginButton(
                        text = "连接配置",
                        onClick = { selectedTab = UtszLifeTab.AUTH },
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                    PluginButton(
                        text = "体育中心网页",
                        onClick = { controller.openSportsH5InBrowser() },
                        variant = PluginButtonVariant.GHOST,
                        height = 28.dp,
                    )
                    if (uiState.synjonesConnected || uiState.sportsConnected) {
                        PluginButton(
                            text = "清空会话",
                            onClick = {
                                tokenInput = ""
                                cookieInput = ""
                                controller.logoutAll()
                            },
                            variant = PluginButtonVariant.DANGER_OUTLINE,
                            enabled = !uiState.busy,
                            height = 28.dp,
                        )
                    }
                }
            }

            PluginSegmentedTabs(
                items = UtszLifeTab.entries.map { tab -> SegmentedTabItem(key = tab, label = tab.label) },
                selected = selectedTab,
                onSelect = { selectedTab = it },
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
            when (selectedTab) {
                UtszLifeTab.UTILITY -> UtilityTabSection(
                    uiState = uiState,
                    controller = controller,
                    onOpenAuthTab = { selectedTab = UtszLifeTab.AUTH },
                )
                UtszLifeTab.CARD -> CardTabSection(
                    uiState = uiState,
                    monthInput = monthInput,
                    onMonthChange = { monthInput = it },
                    onRefresh = { page ->
                        controller.refreshCampusCardAndBills(current = page, size = 10, month = monthInput)
                    },
                    onOpenAuthTab = { selectedTab = UtszLifeTab.AUTH },
                )
                UtszLifeTab.SPORTS -> SportsTabSection(
                    uiState = uiState,
                    controller = controller,
                    onBookSlice = { projId, projName, date, slice ->
                        pendingSlice = PendingSportSlice(projId, projName, date, slice)
                    },
                    onOpenAuthTab = { selectedTab = UtszLifeTab.AUTH },
                )
                UtszLifeTab.AUTH -> AuthGuideTabSection(
                    uiState = uiState,
                    controller = controller,
                    tokenInput = tokenInput,
                    onTokenChange = { tokenInput = it },
                    cookieInput = cookieInput,
                    onCookieChange = { cookieInput = it },
                    consoleAppIdInput = consoleAppIdInput,
                    onConsoleAppIdChange = { consoleAppIdInput = it },
                    onSubmitToken = {
                        val raw = tokenInput
                        tokenInput = ""
                        controller.importSynjonesToken(raw)
                    },
                    onSubmitCookie = {
                        val raw = cookieInput
                        cookieInput = ""
                        controller.importYktwttCookie(raw, consoleAppIdInput)
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    pendingSlice?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSlice = null },
            title = {
                Text(
                    "确认大学城体育中心场地预约",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("运动项目：${target.projectName}", fontSize = 13.sp, color = t.textPrimary)
                    Text("预约日期：${target.sliceDate}", fontSize = 13.sp, style = TnumTextStyle, color = t.textPrimary)
                    Text("场地名称：${target.slice.placeName}", fontSize = 13.sp, color = t.textPrimary)
                    Text("预约时段：${target.slice.startTime}-${target.slice.endTime}", fontSize = 13.sp, style = TnumTextStyle, color = t.textPrimary)
                    if (target.slice.priceYuan.isNotBlank()) {
                        Text("参考费用：￥${target.slice.priceYuan}", fontSize = 13.sp, style = TnumTextStyle, color = t.primary)
                    }
                    Divider(color = t.border)
                    Text(
                        text = uiState.writeConsentSummary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = t.textSecondary,
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "取消",
                        onClick = { pendingSlice = null },
                        variant = PluginButtonVariant.OUTLINE,
                    )
                    PluginButton(
                        text = "仅打开官网网页",
                        onClick = {
                            pendingSlice = null
                            controller.openSportsH5InBrowser()
                        },
                        variant = PluginButtonVariant.SUBTLE,
                    )
                }
            },
            confirmButton = {
                PluginButton(
                    text = "确认提交预约",
                    onClick = {
                        val confirmed = target
                        pendingSlice = null
                        controller.confirmSportBooking(
                            projectId = confirmed.projectId,
                            sliceDate = confirmed.sliceDate,
                            slice = confirmed.slice,
                        )
                    },
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = uiState.writeConsentAccepted && target.slice.isAvailable && !uiState.busy,
                )
            },
        )
    }
}

@Composable
private fun UtilityTabSection(
    uiState: UtszUiState,
    controller: UtszLifeController,
    onOpenAuthTab: () -> Unit,
) {
    val t = pluginUiTokens()
    val pref = uiState.roomPref
    PluginSectionCard(
        title = "宿舍水电费实时查询",
        subtitle = "支持荔园 6-10 栋、研究生公寓电/水、国际设计学院与国际校区",
        trailing = {
            if (!uiState.synjonesConnected) {
                PluginButton(
                    text = "先配置一卡通令牌",
                    onClick = onOpenAuthTab,
                    variant = PluginButtonVariant.OUTLINE,
                )
            }
            PluginButton(
                text = "查询实时余额",
                onClick = { controller.queryUtilityBalance() },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.synjonesConnected && !uiState.busy && pref.room.isNotBlank(),
            )
        },
    ) {
        // 5 种收费区域选择
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            UtszUtilityFeeItem.entries.forEach { item ->
                PluginFilterChip(
                    text = item.shortArea,
                    selected = pref.feeitemid == item.feeItemId,
                    onClick = { controller.selectUtilityFeeItem(item.feeItemId) },
                    enabled = !uiState.busy,
                )
            }
        }

        // 选择楼栋 / 楼层 / 房间
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("快速选房：", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textSecondary)
            PluginButton(
                text = "读取楼栋",
                onClick = { controller.loadUtilityCascade(level = 0) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 28.dp,
            )
            PluginButton(
                text = "读取楼层",
                onClick = { controller.loadUtilityCascade(level = 1) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 28.dp,
            )
            PluginButton(
                text = "读取房间",
                onClick = { controller.loadUtilityCascade(level = 2) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 28.dp,
            )
        }

        if (uiState.level0Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "选择楼栋 / 校区：",
                options = uiState.level0Options,
                selectedValue = pref.campus.ifBlank { pref.building },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(campus = opt.value, campusName = opt.name, building = opt.value, buildingName = opt.name)
                    }
                },
            )
        }
        if (uiState.level1Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "选择楼栋 / 楼层：",
                options = uiState.level1Options,
                selectedValue = pref.building.ifBlank { pref.floor },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(building = opt.value, buildingName = opt.name)
                    }
                },
            )
        }
        if (uiState.level2Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "选择房间：",
                options = uiState.level2Options,
                selectedValue = pref.room.ifBlank { pref.floor },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(room = opt.value, roomName = opt.name)
                    }
                },
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PluginTextField(
                value = pref.campus,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(campus = v) } },
                label = "校区（可选）",
                placeholder = "校区代码",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
            PluginTextField(
                value = pref.building,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(building = v) } },
                label = "楼栋",
                placeholder = "楼栋编号",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
            PluginTextField(
                value = pref.floor,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(floor = v) } },
                label = "楼层",
                placeholder = "楼层",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
            PluginTextField(
                value = pref.room,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(room = v) } },
                label = "房间号",
                placeholder = "房间编号",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
        }

        uiState.utilityBalance?.let { bal ->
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
                        Text(
                            text = "${bal.feeItemName} · ${bal.roomName}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        if (bal.updateDateTime.isNotBlank()) {
                            Text(
                                text = "更新于 ${bal.updateDateTime}",
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                    }
                    Text(
                        text = "￥${bal.surplusCharge}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        style = TnumTextStyle,
                        color = t.successText,
                    )
                }
                val detailParts = listOfNotNull(
                    bal.prepaidBalanceYuan?.let { "预付费 ￥$it" },
                    bal.subsidyTotalYuan?.let { "补助合计 ￥$it" },
                    bal.totalElecKwh?.let { "总用电 $it kWh" },
                    bal.totalWaterTon?.let { "总用水 $it 吨" },
                    bal.allocationElecKwh?.let { "分摊电 $it kWh" },
                    bal.allocationWaterTon?.let { "分摊水 $it 吨" },
                ).joinToString(" · ")
                if (detailParts.isNotBlank()) {
                    Text(detailParts, fontSize = 12.sp, style = TnumTextStyle, color = t.textSecondary)
                }
                if (bal.showData.isNotEmpty()) {
                    Divider(color = t.border)
                    bal.showData.forEach { (k, v) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(k, fontSize = 12.sp, color = t.textMuted)
                            Text(v, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = TnumTextStyle, color = t.textPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CascadeOptionRow(
    label: String,
    options: List<UtszCascadeOption>,
    selectedValue: String,
    onSelect: (UtszCascadeOption) -> Unit,
) {
    val t = pluginUiTokens()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 12.sp, color = t.textSecondary)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { opt ->
                PluginFilterChip(
                    text = opt.name,
                    selected = opt.value == selectedValue,
                    onClick = { onSelect(opt) },
                )
            }
        }
    }
}

@Composable
private fun CardTabSection(
    uiState: UtszUiState,
    monthInput: String,
    onMonthChange: (String) -> Unit,
    onRefresh: (Int) -> Unit,
    onOpenAuthTab: () -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "一卡通余额、消费流水与月度统计",
        trailing = {
            if (!uiState.synjonesConnected) {
                PluginButton(text = "导入令牌", onClick = onOpenAuthTab, variant = PluginButtonVariant.OUTLINE)
            }
            PluginButton(
                text = "刷新卡与账单",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.synjonesConnected && !uiState.busy,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginTextField(
                value = monthInput,
                onValueChange = onMonthChange,
                placeholder = "YYYY-MM",
                leadingText = "统计月份",
                modifier = Modifier.width(220.dp),
                height = 34.dp,
                allowClear = true,
            )
            PluginButton(
                text = "按月查询",
                onClick = { onRefresh(1) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 34.dp,
            )
        }

        if (uiState.campusCards.isEmpty()) {
            Text("暂无校园卡数据，请先配置一卡通令牌并点击「刷新卡与账单」。", fontSize = 12.sp, color = t.textMuted)
        } else {
            uiState.campusCards.forEach { card ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(t.subtleSurface, RoundedCornerShape(8.dp))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${card.cardName}（账号 ${card.account}）",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TnumTextStyle,
                                color = t.textPrimary,
                            )
                            PluginBadge(
                                text = card.statusText,
                                tone = if (card.isNormal) PluginBadgeTone.SUCCESS else PluginBadgeTone.DANGER,
                                showDot = true,
                            )
                        }
                        Text(
                            text = "过渡余额 ￥${card.unsettleAmountYuan} · 电子账户 ￥${card.elecAccamtYuan} · 有效期 ${card.expDate}",
                            fontSize = 12.sp,
                            style = TnumTextStyle,
                            color = t.textSecondary,
                        )
                    }
                    Text(
                        text = "￥${card.dbBalanceYuan}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        style = TnumTextStyle,
                        color = t.successText,
                    )
                }
            }
        }

        uiState.monthlyStats?.let { stats ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${stats.month} 月度消费统计",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TnumTextStyle,
                        color = t.textPrimary,
                    )
                    val summary = listOfNotNull(
                        stats.totalExpensesYuan?.let { "支出 ￥$it" },
                        stats.totalIncomeYuan?.let { "充值/收入 ￥$it" },
                    ).joinToString(" · ")
                    if (summary.isNotBlank()) {
                        Text(summary, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = TnumTextStyle, color = t.textSecondary)
                    }
                }
                if (stats.dailySpends.isNotEmpty()) {
                    Divider(color = t.border)
                    stats.dailySpends.take(10).forEach { d ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(d.date, fontSize = 12.sp, style = TnumTextStyle, color = t.textSecondary)
                            Text("￥${d.amountYuan}", fontSize = 12.sp, fontWeight = FontWeight.Medium, style = TnumTextStyle, color = t.textPrimary)
                        }
                    }
                }
            }
        }

        uiState.turnoverPage?.let { page ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "消费流水 · 第 ${page.current}/${page.pages.coerceAtLeast(1)} 页（共 ${page.total} 条）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PluginButton(
                        text = "上一页",
                        onClick = { onRefresh((page.current - 1).coerceAtLeast(1)) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && page.current > 1,
                        height = 28.dp,
                    )
                    PluginButton(
                        text = "下一页",
                        onClick = { onRefresh(page.current + 1) },
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !uiState.busy && page.current < page.pages,
                        height = 28.dp,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                page.records.forEachIndexed { idx, rec ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(rec.summary, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.textPrimary)
                            Text(
                                text = listOfNotNull(
                                    rec.turnoverType.takeIf { it.isNotBlank() },
                                    rec.payName.takeIf { it.isNotBlank() },
                                    rec.time.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${if (rec.tranamtFen > 0) "+" else ""}￥${rec.tranamtYuan}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                style = TnumTextStyle,
                                color = if (rec.tranamtFen < 0) t.dangerText else t.successText,
                            )
                            rec.cardBalanceYuan?.let { bal ->
                                Text("余额 ￥$bal", fontSize = 11.sp, style = TnumTextStyle, color = t.textMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsTabSection(
    uiState: UtszUiState,
    controller: UtszLifeController,
    onBookSlice: (String, String, String, UtszSportSlice) -> Unit,
    onOpenAuthTab: () -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "大学城体育中心场地与订单",
        subtitle = "可约时段绿色高亮显示 · 内置预约受风险协议与二次确认保护",
        trailing = {
            if (!uiState.sportsConnected) {
                PluginButton(text = "配置会话", onClick = onOpenAuthTab, variant = PluginButtonVariant.OUTLINE)
            }
            PluginButton(
                text = "刷新场馆与订单",
                onClick = { controller.refreshSportsOverview() },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.sportsConnected && !uiState.busy,
            )
            PluginButton(
                text = "网页打开",
                onClick = { controller.openSportsH5InBrowser() },
                variant = PluginButtonVariant.OUTLINE,
            )
        },
    ) {
        PluginStatusBanner(
            message = if (uiState.writeConsentAccepted) {
                "已同意写操作风险协议：点击可约时段可触发二次确认弹窗。"
            } else {
                "写操作已锁定：${uiState.writeConsentSummary}"
            },
            tone = if (uiState.writeConsentAccepted) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
            trailing = if (!uiState.writeConsentAccepted) {
                {
                    PluginButton(
                        text = "同意风险协议",
                        onClick = { controller.acceptWriteConsent() },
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
                message = "最近预约确认：${res.message}",
                tone = PluginBadgeTone.SUCCESS,
            )
        }

        if (uiState.vipCards.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                uiState.vipCards.forEach { vip ->
                    Column(
                        modifier = Modifier
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${vip.name}（${vip.levelName}）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        Text(
                            text = "余额 ￥${vip.totalYuan}（本金 ￥${vip.balanceYuan}）",
                            fontSize = 12.sp,
                            style = TnumTextStyle,
                            color = t.successText,
                        )
                    }
                }
            }
        }

        if (uiState.sportProjects.isEmpty()) {
            Text("请先连接体育中心会话并点击「刷新场馆与订单」。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                uiState.sportProjects.forEach { project ->
                    val priceHint = project.salePrice.takeIf { it.isNotBlank() }?.let { " ￥$it" }.orEmpty()
                    PluginFilterChip(
                        text = "${project.name}$priceHint",
                        selected = project.id == uiState.selectedProjectId,
                        onClick = { controller.selectSportProject(project.id) },
                        enabled = !uiState.busy,
                    )
                }
            }

            if (uiState.sportCalendarDays.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    uiState.sportCalendarDays.forEach { day ->
                        PluginFilterChip(
                            text = "${day.sliceDate} (${day.openNum}/${day.sliceNum})",
                            selected = day.sliceDate == uiState.selectedSliceDate,
                            onClick = { controller.selectSportDate(day.sliceDate) },
                            enabled = !uiState.busy,
                        )
                    }
                }
            }

            val selectedProj = uiState.sportProjects.firstOrNull { it.id == uiState.selectedProjectId }
            uiState.sliceMatrix?.let { matrix ->
                Text(
                    text = "${selectedProj?.name ?: "场地"} · ${matrix.sliceDate}（共 ${matrix.slices.size} 个时段，可约 ${matrix.slices.count { it.isAvailable }}）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                matrix.slices.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { slice ->
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                                    .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${slice.placeName} · ${slice.startTime}-${slice.endTime}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = TnumTextStyle,
                                        color = t.textPrimary,
                                    )
                                    val statusText = when {
                                        slice.isAvailable -> "可预约"
                                        slice.status == 300 -> "已占用"
                                        else -> "暂不可约"
                                    }
                                    Text(
                                        text = buildString {
                                            append(statusText)
                                            if (slice.priceYuan.isNotBlank()) append(" · ￥").append(slice.priceYuan)
                                        },
                                        fontSize = 11.sp,
                                        style = TnumTextStyle,
                                        color = if (slice.isAvailable) t.successText else t.textMuted,
                                    )
                                }
                                PluginButton(
                                    text = "预约",
                                    onClick = {
                                        onBookSlice(
                                            matrix.projectId,
                                            selectedProj?.name ?: "体育场馆",
                                            matrix.sliceDate,
                                            slice,
                                        )
                                    },
                                    variant = if (slice.isAvailable) PluginButtonVariant.PRIMARY else PluginButtonVariant.OUTLINE,
                                    enabled = uiState.writeConsentAccepted && slice.isAvailable && !uiState.busy,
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

        if (uiState.sportOrders.isNotEmpty()) {
            Divider(color = t.border)
            Text(
                text = "近期订场订单（${uiState.sportOrders.size}）",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = TnumTextStyle,
                color = t.textPrimary,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp)),
            ) {
                uiState.sportOrders.forEachIndexed { idx, order ->
                    if (idx > 0) Divider(color = t.border)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${order.title} ${order.placeName} ${order.date} ${order.timeRange}".trim(),
                            fontSize = 13.sp,
                            style = TnumTextStyle,
                            color = t.textPrimary,
                        )
                        PluginBadge(text = order.statusText, tone = PluginBadgeTone.NEUTRAL)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthGuideTabSection(
    uiState: UtszUiState,
    controller: UtszLifeController,
    tokenInput: String,
    onTokenChange: (String) -> Unit,
    cookieInput: String,
    onCookieChange: (String) -> Unit,
    consoleAppIdInput: String,
    onConsoleAppIdChange: (String) -> Unit,
    onSubmitToken: () -> Unit,
    onSubmitCookie: () -> Unit,
) {
    val t = pluginUiTokens()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PluginSectionCard(
            title = "通道 A：一卡通与水电费令牌",
            trailing = {
                PluginBadge(
                    text = when {
                        uiState.synjonesExpired -> "已失效"
                        uiState.synjonesConnected -> "已连接 ${uiState.verifiedAtText.orEmpty()}".trim()
                        else -> "未导入"
                    },
                    tone = when {
                        uiState.synjonesExpired -> PluginBadgeTone.DANGER
                        uiState.synjonesConnected -> PluginBadgeTone.SUCCESS
                        else -> PluginBadgeTone.WARNING
                    },
                    showDot = true,
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("获取步骤：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Text("1. 在微信打开「深圳大学城一卡通」小程序或校园卡水电页面并完成登录；", fontSize = 12.sp, color = t.textSecondary)
                Text("2. 从请求头中复制 synjones-auth 令牌（支持含 bearer 前缀或纯令牌）；", fontSize = 12.sp, color = t.textSecondary)
                Text("3. 粘贴至下方输入框并点击验证，令牌仅保存在本地受限插件目录。", fontSize = 12.sp, color = t.textSecondary)
            }
            PluginTextField(
                value = tokenInput,
                onValueChange = onTokenChange,
                label = "一卡通令牌（synjones-auth）",
                placeholder = "粘贴令牌或 bearer <token>…",
                enabled = !uiState.busy,
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                allowClear = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "验证并保存令牌",
                    onClick = onSubmitToken,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy && tokenInput.isNotBlank(),
                )
                if (uiState.synjonesConnected) {
                    PluginButton(
                        text = "清除令牌",
                        onClick = { controller.clearSynjonesSession() },
                        variant = PluginButtonVariant.DANGER_OUTLINE,
                        enabled = !uiState.busy,
                    )
                }
            }
        }

        PluginSectionCard(
            title = "通道 B：大学城体育中心会话",
            trailing = {
                PluginBadge(
                    text = when {
                        uiState.sportsExpired -> "已失效"
                        uiState.sportsConnected -> "已连接 ${uiState.sportsVerifiedAtText.orEmpty()}".trim()
                        else -> "未导入"
                    },
                    tone = when {
                        uiState.sportsExpired -> PluginBadgeTone.DANGER
                        uiState.sportsConnected -> PluginBadgeTone.SUCCESS
                        else -> PluginBadgeTone.WARNING
                    },
                    showDot = true,
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("登录与 Cookie 获取指南：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
                Text("方式 1（推荐）：点击下方「弹窗登录体育中心」，在隔离浏览器完成登录后自动提取会话；", fontSize = 12.sp, color = t.textSecondary)
                Text("方式 2（手动粘贴）：在浏览器打开体育中心网页登录后复制 Cookie 粘贴至下方。", fontSize = 12.sp, color = t.textSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (controller.webLoginAvailable) {
                    PluginButton(
                        text = "弹窗登录体育中心（${controller.webLoginBrowserName ?: "内置"}）",
                        onClick = { controller.openSportsWebLogin(consoleAppIdInput) },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !uiState.busy,
                    )
                }
                PluginButton(
                    text = "系统浏览器打开官网",
                    onClick = { controller.openSportsH5InBrowser() },
                    variant = PluginButtonVariant.OUTLINE,
                )
            }
            PluginTextField(
                value = consoleAppIdInput,
                onValueChange = onConsoleAppIdChange,
                label = "应用标识（Console-Appid）",
                placeholder = "默认 ${UtszLifeClient.DEFAULT_CONSOLE_APP_ID}",
                enabled = !uiState.busy,
                height = 36.dp,
            )
            PluginTextField(
                value = cookieInput,
                onValueChange = onCookieChange,
                label = "体育中心会话 Cookie",
                placeholder = "粘贴 SESSION=... 等 Cookie 值…",
                enabled = !uiState.busy,
                height = 36.dp,
                visualTransformation = PasswordVisualTransformation(),
                allowClear = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "验证并保存会话 Cookie",
                    onClick = onSubmitCookie,
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !uiState.busy && cookieInput.isNotBlank(),
                )
                if (uiState.sportsConnected) {
                    PluginButton(
                        text = "清除体育会话",
                        onClick = { controller.clearSportsSession() },
                        variant = PluginButtonVariant.DANGER_OUTLINE,
                        enabled = !uiState.busy,
                    )
                }
            }
        }
    }
}
