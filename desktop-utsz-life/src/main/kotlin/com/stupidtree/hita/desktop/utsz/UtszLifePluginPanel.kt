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
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
    apiVersion: Int,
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
        // 顶部状态栏卡片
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
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "大学城水电与体育（yktdt & yktwtt）",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                    )
                    val userSummary = uiState.userProfile?.let { u ->
                        listOfNotNull(
                            u.name.takeIf { it.isNotBlank() },
                            u.studentId.takeIf { it.isNotBlank() },
                            u.departmentName.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                    }.orEmpty()
                    val connSummary = buildString {
                        append("纯 JVM 桌面插件 · Desktop API v").append(apiVersion)
                        if (userSummary.isNotBlank()) append(" · ").append(userSummary)
                        append(" · 一卡通:")
                        append(
                            when {
                                uiState.synjonesExpired -> "已失效"
                                uiState.synjonesConnected -> "已连接"
                                else -> "未配置"
                            },
                        )
                        append(" · 体育中心:")
                        append(
                            when {
                                uiState.sportsExpired -> "已失效"
                                uiState.sportsConnected -> "已连接"
                                else -> "未配置"
                            },
                        )
                    }
                    Text(text = connSummary, style = MaterialTheme.typography.caption, color = muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { selectedTab = UtszLifeTab.AUTH }) {
                        Text("令牌与指南")
                    }
                    OutlinedButton(onClick = { controller.openSportsH5InBrowser() }) {
                        Text("体育中心 H5")
                    }
                    if (uiState.synjonesConnected || uiState.sportsConnected) {
                        OutlinedButton(
                            onClick = {
                                tokenInput = ""
                                cookieInput = ""
                                controller.logoutAll()
                            },
                            enabled = !uiState.busy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                        ) {
                            Text("清空会话")
                        }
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

        TabRow(selectedTabIndex = selectedTab.ordinal) {
            UtszLifeTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = { Text(tab.label) },
                )
            }
        }

        when (selectedTab) {
            UtszLifeTab.UTILITY -> UtilityTabSection(
                uiState = uiState,
                controller = controller,
                onOpenAuthTab = { selectedTab = UtszLifeTab.AUTH },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
                okColor = okColor,
            )
            UtszLifeTab.CARD -> CardTabSection(
                uiState = uiState,
                monthInput = monthInput,
                onMonthChange = { monthInput = it },
                onRefresh = { page ->
                    controller.refreshCampusCardAndBills(current = page, size = 10, month = monthInput)
                },
                onOpenAuthTab = { selectedTab = UtszLifeTab.AUTH },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                okColor = okColor,
                error = error,
            )
            UtszLifeTab.SPORTS -> SportsTabSection(
                uiState = uiState,
                controller = controller,
                onBookSlice = { projId, projName, date, slice ->
                    pendingSlice = PendingSportSlice(projId, projName, date, slice)
                },
                onOpenAuthTab = { selectedTab = UtszLifeTab.AUTH },
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                primary = primary,
                okColor = okColor,
                warnColor = warnColor,
                error = error,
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
                surface = surface,
                subtleBg = subtleBg,
                border = border,
                muted = muted,
                okColor = okColor,
                warnColor = warnColor,
                error = error,
            )
        }
    }

    pendingSlice?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSlice = null },
            title = { Text("确认大学城体育中心场地预约") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("运动项目：${target.projectName}")
                    Text("预约日期：${target.sliceDate}")
                    Text("场地名称：${target.slice.placeName}")
                    Text("时段：${target.slice.startTime}-${target.slice.endTime}")
                    if (target.slice.priceYuan.isNotBlank()) {
                        Text("参考费用：￥${target.slice.priceYuan}")
                    }
                    Divider()
                    Text(
                        text = uiState.writeConsentSummary,
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pendingSlice = null }) {
                        Text("取消")
                    }
                    OutlinedButton(onClick = {
                        pendingSlice = null
                        controller.openSportsH5InBrowser()
                    }) {
                        Text("仅打开 H5 网页")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val confirmed = target
                        pendingSlice = null
                        controller.confirmSportBooking(
                            projectId = confirmed.projectId,
                            sliceDate = confirmed.sliceDate,
                            slice = confirmed.slice,
                        )
                    },
                    enabled = uiState.writeConsentAccepted && target.slice.isAvailable && !uiState.busy,
                ) {
                    Text("确认提交预约")
                }
            },
        )
    }
}

@Composable
private fun UtilityTabSection(
    uiState: UtszUiState,
    controller: UtszLifeController,
    onOpenAuthTab: () -> Unit,
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    primary: Color,
    okColor: Color,
) {
    val pref = uiState.roomPref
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
                Text("全校 5 种宿舍水电费实时查询", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
                Text("支持荔园 6-10 栋（205）、研究生公寓电/水（202/203）、国际设计学院（204）与国际校区（221）。", style = MaterialTheme.typography.caption, color = muted)
            }
            if (!uiState.synjonesConnected) {
                OutlinedButton(onClick = onOpenAuthTab) {
                    Text("先导入 synjones-auth")
                }
            }
        }

        // 5 种 feeitemid 选择
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UtszUtilityFeeItem.entries.forEach { item ->
                val selected = pref.feeitemid == item.feeItemId
                OutlinedButton(
                    onClick = { controller.selectUtilityFeeItem(item.feeItemId) },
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
                    Text("${item.shortArea} (${item.feeItemId})")
                }
            }
        }

        // 级联选房区
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { controller.loadUtilityCascade(level = 0) },
                enabled = uiState.synjonesConnected && !uiState.busy,
            ) {
                Text("拉取第 1 级 (level=0)")
            }
            OutlinedButton(
                onClick = { controller.loadUtilityCascade(level = 1) },
                enabled = uiState.synjonesConnected && !uiState.busy,
            ) {
                Text("拉取第 2 级 (level=1)")
            }
            OutlinedButton(
                onClick = { controller.loadUtilityCascade(level = 2) },
                enabled = uiState.synjonesConnected && !uiState.busy,
            ) {
                Text("拉取第 3 级 (level=2)")
            }
        }

        if (uiState.level0Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "第 1 级选项（点选填入 building / campus）：",
                options = uiState.level0Options,
                selectedValue = pref.campus.ifBlank { pref.building },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(campus = opt.value, campusName = opt.name, building = opt.value, buildingName = opt.name)
                    }
                },
                primary = primary,
                muted = muted,
            )
        }
        if (uiState.level1Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "第 2 级选项（点选填入 building / floor）：",
                options = uiState.level1Options,
                selectedValue = pref.building.ifBlank { pref.floor },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(building = opt.value, buildingName = opt.name)
                    }
                },
                primary = primary,
                muted = muted,
            )
        }
        if (uiState.level2Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "第 3 级选项（点选填入 floor / room）：",
                options = uiState.level2Options,
                selectedValue = pref.room.ifBlank { pref.floor },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(room = opt.value, roomName = opt.name)
                    }
                },
                primary = primary,
                muted = muted,
            )
        }

        // 手动 / 持久化房间参数输入
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = pref.campus,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(campus = v) } },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("campus（可选）") },
            )
            OutlinedTextField(
                value = pref.building,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(building = v) } },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("building（楼栋 ID）") },
            )
            OutlinedTextField(
                value = pref.floor,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(floor = v) } },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("floor（楼层）") },
            )
            OutlinedTextField(
                value = pref.room,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(room = v) } },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("room（房间 ID）") },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { controller.queryUtilityBalance() },
                enabled = uiState.synjonesConnected && !uiState.busy && pref.room.isNotBlank(),
            ) {
                Text("查询实时水电余额")
            }
        }

        uiState.utilityBalance?.let { bal ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(subtleBg, RoundedCornerShape(8.dp))
                    .border(1.dp, border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${bal.feeItemName} · ${bal.roomName}", fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "当前余额 ￥${bal.surplusCharge}",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                        color = okColor,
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
                    Text(detailParts, style = MaterialTheme.typography.body2)
                }
                if (bal.showData.isNotEmpty()) {
                    Divider(color = border)
                    bal.showData.forEach { (k, v) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(k, style = MaterialTheme.typography.caption, color = muted)
                            Text(v, style = MaterialTheme.typography.caption, fontFamily = FontFamily.Monospace)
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
    primary: Color,
    muted: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.caption, color = muted)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { opt ->
                val selected = opt.value == selectedValue
                OutlinedButton(
                    onClick = { onSelect(opt) },
                    colors = if (selected) {
                        ButtonDefaults.outlinedButtonColors(
                            backgroundColor = primary.copy(alpha = 0.12f),
                            contentColor = primary,
                        )
                    } else {
                        ButtonDefaults.outlinedButtonColors(contentColor = muted)
                    },
                ) {
                    Text(opt.name)
                }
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
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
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
            Text("一卡通余额、消费流水与月度统计", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!uiState.synjonesConnected) {
                    OutlinedButton(onClick = onOpenAuthTab) { Text("导入令牌") }
                }
                Button(
                    onClick = { onRefresh(1) },
                    enabled = uiState.synjonesConnected && !uiState.busy,
                ) {
                    Text("刷新卡与账单")
                }
            }
        }

        OutlinedTextField(
            value = monthInput,
            onValueChange = onMonthChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("统计月份（YYYY-MM）") },
        )

        if (uiState.campusCards.isEmpty()) {
            Text("暂无校园卡数据，请先导入 synjones-auth 并点击「刷新卡与账单」。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            uiState.campusCards.forEach { card ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${card.cardName}（卡账号 ${card.account}）", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "状态：${card.statusText} · 过渡余额 ￥${card.unsettleAmountYuan} · 电子账户 ￥${card.elecAccamtYuan} · 有效期 ${card.expDate}",
                            style = MaterialTheme.typography.caption,
                            color = if (card.isNormal) muted else error,
                        )
                    }
                    Text(
                        text = "￥${card.dbBalanceYuan}",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                        color = okColor,
                    )
                }
            }
        }

        uiState.monthlyStats?.let { stats ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(subtleBg, RoundedCornerShape(8.dp))
                    .border(1.dp, border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("${stats.month} 月度消费统计（单位：元）", fontWeight = FontWeight.SemiBold)
                val summary = listOfNotNull(
                    stats.totalExpensesYuan?.let { "区间支出 ￥$it" },
                    stats.totalIncomeYuan?.let { "区间充值/收入 ￥$it" },
                ).joinToString(" · ")
                if (summary.isNotBlank()) {
                    Text(summary, style = MaterialTheme.typography.body2)
                }
                stats.dailySpends.take(10).forEach { d ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(d.date, style = MaterialTheme.typography.caption, fontFamily = FontFamily.Monospace)
                        Text("￥${d.amountYuan}", style = MaterialTheme.typography.caption, fontFamily = FontFamily.Monospace)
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
                Text("消费流水（第 ${page.current}/${page.pages.coerceAtLeast(1)} 页，共 ${page.total} 条）", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onRefresh((page.current - 1).coerceAtLeast(1)) },
                        enabled = !uiState.busy && page.current > 1,
                    ) { Text("上一页") }
                    OutlinedButton(
                        onClick = { onRefresh(page.current + 1) },
                        enabled = !uiState.busy && page.current < page.pages,
                    ) { Text("下一页") }
                }
            }
            page.records.forEach { rec ->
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
                        Text(rec.summary, fontWeight = FontWeight.Medium)
                        Text(
                            text = listOfNotNull(
                                rec.turnoverType.takeIf { it.isNotBlank() },
                                rec.payName.takeIf { it.isNotBlank() },
                                rec.time.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.caption,
                            color = muted,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${if (rec.tranamtFen > 0) "+" else ""}￥${rec.tranamtYuan}",
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (rec.tranamtFen < 0) error else okColor,
                        )
                        rec.cardBalanceYuan?.let { bal ->
                            Text("余额 ￥$bal", style = MaterialTheme.typography.caption, color = muted)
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("大学城体育中心场地与订单（yktwtt.utsz.edu.cn）", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
                Text("注意状态码：status=200 为可约，status=300 为已占；内置预约受写操作风险协议与二次确认弹窗保护。", style = MaterialTheme.typography.caption, color = muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!uiState.sportsConnected) {
                    OutlinedButton(onClick = onOpenAuthTab) { Text("配置会话") }
                }
                Button(
                    onClick = { controller.refreshSportsOverview() },
                    enabled = uiState.sportsConnected && !uiState.busy,
                ) {
                    Text("刷新场馆与订单")
                }
                OutlinedButton(onClick = { controller.openSportsH5InBrowser() }) {
                    Text("浏览器打开 H5")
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (uiState.writeConsentAccepted) {
                        "已同意写操作风险协议：可点击可约时段（status=200）触发二次确认弹窗。"
                    } else {
                        "写操作已锁定：${uiState.writeConsentSummary}"
                    },
                    style = MaterialTheme.typography.caption,
                    color = if (uiState.writeConsentAccepted) okColor else warnColor,
                )
            }
            if (!uiState.writeConsentAccepted) {
                OutlinedButton(onClick = { controller.acceptWriteConsent() }) {
                    Text("同意风险协议")
                }
            }
        }

        uiState.lastBookingResult?.let { res ->
            Text(
                text = "最近预约确认：${res.message}",
                style = MaterialTheme.typography.body2,
                color = okColor,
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
                            .background(subtleBg, RoundedCornerShape(8.dp))
                            .border(1.dp, border, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                    ) {
                        Text("${vip.name}（${vip.levelName}）", fontWeight = FontWeight.SemiBold)
                        Text("余额 ￥${vip.totalYuan}（本金 ￥${vip.balanceYuan}）", style = MaterialTheme.typography.caption, color = okColor)
                    }
                }
            }
        }

        // 项目列表
        if (uiState.sportProjects.isEmpty()) {
            Text("请先连接体育中心会话并点击「刷新场馆与订单」。", style = MaterialTheme.typography.body2, color = muted)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                uiState.sportProjects.forEach { project ->
                    val selected = project.id == uiState.selectedProjectId
                    OutlinedButton(
                        onClick = { controller.selectSportProject(project.id) },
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
                        val priceHint = project.salePrice.takeIf { it.isNotBlank() }?.let { " ￥$it" }.orEmpty()
                        Text("${project.name}$priceHint")
                    }
                }
            }

            if (uiState.sportCalendarDays.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    uiState.sportCalendarDays.forEach { day ->
                        val selected = day.sliceDate == uiState.selectedSliceDate
                        OutlinedButton(
                            onClick = { controller.selectSportDate(day.sliceDate) },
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
                            Text("${day.sliceDate} (${day.openNum}/${day.sliceNum})")
                        }
                    }
                }
            }

            val selectedProj = uiState.sportProjects.firstOrNull { it.id == uiState.selectedProjectId }
            uiState.sliceMatrix?.let { matrix ->
                Text(
                    text = "${selectedProj?.name ?: "场地"} · ${matrix.sliceDate}（共 ${matrix.slices.size} 个时段，可约 ${matrix.slices.count { it.isAvailable }}）",
                    fontWeight = FontWeight.SemiBold,
                )
                matrix.slices.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { slice ->
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(subtleBg, RoundedCornerShape(6.dp))
                                    .border(1.dp, border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text("${slice.placeName} · ${slice.startTime}-${slice.endTime}", fontWeight = FontWeight.Medium)
                                    Text(
                                        text = buildString {
                                            append(slice.statusLabel)
                                            if (slice.priceYuan.isNotBlank()) append(" · ￥").append(slice.priceYuan)
                                        },
                                        style = MaterialTheme.typography.caption,
                                        color = if (slice.isAvailable) okColor else error,
                                    )
                                }
                                Button(
                                    onClick = {
                                        onBookSlice(
                                            matrix.projectId,
                                            selectedProj?.name ?: "体育场馆",
                                            matrix.sliceDate,
                                            slice,
                                        )
                                    },
                                    enabled = uiState.writeConsentAccepted && slice.isAvailable && !uiState.busy,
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

        if (uiState.sportOrders.isNotEmpty()) {
            Divider(color = border)
            Text("近期订场订单（${uiState.sportOrders.size}）", fontWeight = FontWeight.SemiBold)
            uiState.sportOrders.forEach { order ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(subtleBg, RoundedCornerShape(8.dp))
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("${order.title} ${order.placeName} ${order.date} ${order.timeRange}".trim())
                    Text(order.statusText, color = muted, style = MaterialTheme.typography.caption)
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
    surface: Color,
    subtleBg: Color,
    border: Color,
    muted: Color,
    okColor: Color,
    warnColor: Color,
    error: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 通道 1：yktdt synjones-auth Bearer Token
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("通道 A：一卡通与水电费令牌（synjones-auth）", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
                Text(
                    text = when {
                        uiState.synjonesExpired -> "已失效"
                        uiState.synjonesConnected -> "已连接 (${uiState.verifiedAtText.orEmpty()})"
                        else -> "未导入"
                    },
                    style = MaterialTheme.typography.caption,
                    color = if (uiState.synjonesConnected && !uiState.synjonesExpired) okColor else warnColor,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(subtleBg, RoundedCornerShape(8.dp))
                    .border(1.dp, border, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("获取步骤指南：", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.body2)
                Text("1. 在微信打开「深圳大学城一卡通」小程序或校园卡水电 H5 页面并完成登录；", style = MaterialTheme.typography.caption, color = muted)
                Text("2. 从本地网络请求头中复制发往 yktdt.utsz.edu.cn 的 synjones-auth 值（是否带 bearer 前缀均可，系统会自动剥离并规范化）；", style = MaterialTheme.typography.caption, color = muted)
                Text("3. 粘贴至下方加密输入框并点击验证，令牌仅保存在当前用户受限权限的本地插件目录。", style = MaterialTheme.typography.caption, color = muted)
            }
            OutlinedTextField(
                value = tokenInput,
                onValueChange = onTokenChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !uiState.busy,
                label = { Text("粘贴 synjones-auth（支持 bearer <token> 或纯 token）") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSubmitToken,
                    enabled = !uiState.busy && tokenInput.isNotBlank(),
                ) {
                    Text("验证并保存 synjones-auth")
                }
                if (uiState.synjonesConnected) {
                    OutlinedButton(
                        onClick = { controller.clearSynjonesSession() },
                        enabled = !uiState.busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                    ) {
                        Text("清除令牌")
                    }
                }
            }
        }

        // 通道 2：yktwtt OAuth Cookie + H5 Popup
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("通道 B：大学城体育中心会话（yktwtt.utsz.edu.cn）", style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
                Text(
                    text = when {
                        uiState.sportsExpired -> "已失效"
                        uiState.sportsConnected -> "已连接 (${uiState.sportsVerifiedAtText.orEmpty()})"
                        else -> "未导入"
                    },
                    style = MaterialTheme.typography.caption,
                    color = if (uiState.sportsConnected && !uiState.sportsExpired) okColor else warnColor,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(subtleBg, RoundedCornerShape(8.dp))
                    .border(1.dp, border, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("登录与 Cookie 获取指南：", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.body2)
                Text("方式 1（推荐）：点击下方「H5 弹窗登录体育中心」，在隔离浏览器窗口完成 OAuth 登录后自动提取 yktwtt.utsz.edu.cn Cookie；", style = MaterialTheme.typography.caption, color = muted)
                Text("方式 2（手动粘贴）：在浏览器打开 yktwtt.utsz.edu.cn 登录后，从开发者工具 Network 复制请求头 Cookie，粘贴到下方输入框。", style = MaterialTheme.typography.caption, color = muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (controller.webLoginAvailable) {
                    Button(
                        onClick = { controller.openSportsWebLogin(consoleAppIdInput) },
                        enabled = !uiState.busy,
                    ) {
                        Text("H5 弹窗登录体育中心（${controller.webLoginBrowserName ?: "内置"}）")
                    }
                }
                OutlinedButton(onClick = { controller.openSportsH5InBrowser() }) {
                    Text("系统浏览器打开 yktwtt")
                }
            }
            OutlinedTextField(
                value = consoleAppIdInput,
                onValueChange = onConsoleAppIdChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !uiState.busy,
                label = { Text("Console-Appid（默认 d3d4at566n42vmcpjdl0）") },
            )
            OutlinedTextField(
                value = cookieInput,
                onValueChange = onCookieChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !uiState.busy,
                label = { Text("粘贴 yktwtt.utsz.edu.cn Cookie（格式如 SESSION=...; ...）") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSubmitCookie,
                    enabled = !uiState.busy && cookieInput.isNotBlank(),
                ) {
                    Text("验证并保存体育中心 Cookie")
                }
                if (uiState.sportsConnected) {
                    OutlinedButton(
                        onClick = { controller.clearSportsSession() },
                        enabled = !uiState.busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                    ) {
                        Text("清除体育会话")
                    }
                }
            }
        }
    }
}
