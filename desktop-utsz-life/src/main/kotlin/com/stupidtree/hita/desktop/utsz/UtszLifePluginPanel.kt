package com.stupidtree.hita.desktop.utsz

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginStatusBanner
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.swing.SwingUtilities

internal data class PendingSportSlice(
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

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UtszStatusHeaderBar(
                uiState = uiState,
                onOpenAuth = { selectedTab = UtszLifeTab.AUTH },
                onOpenSportsH5 = { controller.openSportsH5InBrowser() },
                onLogoutAll = {
                    tokenInput = ""
                    cookieInput = ""
                    controller.logoutAll()
                },
            )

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
        SportBookingConfirmDialog(
            target = target,
            uiState = uiState,
            onDismiss = { pendingSlice = null },
            onOpenH5 = {
                pendingSlice = null
                controller.openSportsH5InBrowser()
            },
            onConfirm = {
                pendingSlice = null
                controller.confirmSportBooking(
                    projectId = target.projectId,
                    sliceDate = target.sliceDate,
                    slice = target.slice,
                )
            },
        )
    }
}

@Composable
private fun UtszStatusHeaderBar(
    uiState: UtszUiState,
    onOpenAuth: () -> Unit,
    onOpenSportsH5: () -> Unit,
    onLogoutAll: () -> Unit,
) {
    val t = pluginUiTokens()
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
                onClick = onOpenAuth,
                variant = PluginButtonVariant.OUTLINE,
                height = 28.dp,
            )
            PluginButton(
                text = "体育中心网页",
                onClick = onOpenSportsH5,
                variant = PluginButtonVariant.GHOST,
                height = 28.dp,
            )
            if (uiState.synjonesConnected || uiState.sportsConnected) {
                PluginButton(
                    text = "清空会话",
                    onClick = onLogoutAll,
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !uiState.busy,
                    height = 28.dp,
                )
            }
        }
    }
}

@Composable
private fun SportBookingConfirmDialog(
    target: PendingSportSlice,
    uiState: UtszUiState,
    onDismiss: () -> Unit,
    onOpenH5: () -> Unit,
    onConfirm: () -> Unit,
) {
    val t = pluginUiTokens()
    AlertDialog(
        onDismissRequest = onDismiss,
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
                    onClick = onDismiss,
                    variant = PluginButtonVariant.OUTLINE,
                )
                PluginButton(
                    text = "仅打开官网网页",
                    onClick = onOpenH5,
                    variant = PluginButtonVariant.SUBTLE,
                )
            }
        },
        confirmButton = {
            PluginButton(
                text = "确认提交预约",
                onClick = onConfirm,
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.writeConsentAccepted && target.slice.isAvailable && !uiState.busy,
            )
        },
    )
}
