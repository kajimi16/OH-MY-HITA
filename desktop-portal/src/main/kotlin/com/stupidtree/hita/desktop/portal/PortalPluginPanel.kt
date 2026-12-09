package com.stupidtree.hita.desktop.portal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.PluginStatusBanner
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import javax.swing.SwingUtilities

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

    val connected = uiState.loggedIn && !uiState.sessionExpired

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PortalStatusHeaderBar(
                uiState = uiState,
                connected = connected,
                controller = controller,
                showManualLogin = showManualLogin,
                onToggleManualLogin = { showManualLogin = !showManualLogin },
                onClearManualInput = { manualInput = "" },
            )

            if (!connected && (showManualLogin || !controller.webLoginAvailable || uiState.sessionExpired)) {
                PortalManualLoginBox(
                    uiState = uiState,
                    manualInput = manualInput,
                    treatAsTicket = treatAsTicket,
                    onManualInputChange = { manualInput = it },
                    onTreatAsTicketChange = { treatAsTicket = it },
                    onSubmit = {
                        val raw = manualInput
                        manualInput = ""
                        controller.submitManualCredential(raw, treatAsTicket = treatAsTicket)
                    },
                )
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
        PortalWriteConsentDialog(
            summary = controller.writeConsentSummary(),
            onDismiss = { showConsentDialog = false },
            onOpenBizPortal = {
                showConsentDialog = false
                controller.openBadmintonBizPortal()
            },
            onAccept = {
                controller.acceptWriteConsent()
                showConsentDialog = false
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
