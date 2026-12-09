package com.stupidtree.hita.desktop.resources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Divider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import javax.swing.SwingUtilities

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ResourcesPluginPanel(
    controller: ResourcesController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var teacherInput by remember(controller) { mutableStateOf(uiState.teacherQuery) }
    var rainQueryInput by remember(controller) { mutableStateOf(uiState.rainQuery) }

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
    val tabItems = remember {
        ResourcesTab.entries.map { tab -> SegmentedTabItem(key = tab, label = tab.label) }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginSegmentedTabs(
                    items = tabItems,
                    selected = uiState.activeTab,
                    onSelect = { if (!uiState.busy) controller.selectTab(it) },
                )
                PluginBadge(
                    text = "公开校园资源免登录直连",
                    tone = PluginBadgeTone.SUCCESS,
                    showDot = true,
                )
            }
            Divider(color = t.border, thickness = 1.dp)
            PluginAsyncProgressLine(busy = uiState.busy)
        }

        val bannerText = when {
            !uiState.errorMessage.isNullOrBlank() -> uiState.errorMessage
            uiState.busy && !uiState.busyMessage.isNullOrBlank() -> uiState.busyMessage
            !uiState.infoMessage.isNullOrBlank() -> uiState.infoMessage
            else -> null
        }
        if (!bannerText.isNullOrBlank()) {
            PluginBanner(
                text = bannerText,
                tone = if (!uiState.errorMessage.isNullOrBlank()) PluginBadgeTone.DANGER else PluginBadgeTone.INFO,
            )
        }

        when (uiState.activeTab) {
            ResourcesTab.TEACHERS -> TeacherWorkspace(
                uiState = uiState,
                teacherInput = teacherInput,
                onTeacherInputChanged = { teacherInput = it },
                controller = controller,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            ResourcesTab.RAIN_CLASSROOM -> RainClassroomWorkspace(
                uiState = uiState,
                rainQueryInput = rainQueryInput,
                onRainQueryChanged = { rainQueryInput = it },
                controller = controller,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            ResourcesTab.SOFTWARE -> SoftwareWorkspace(
                uiState = uiState,
                controller = controller,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}
