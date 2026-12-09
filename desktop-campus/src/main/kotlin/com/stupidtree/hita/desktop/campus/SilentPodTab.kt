package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import java.time.LocalDate

@Composable
internal fun ColumnScope.SilentPodTab(
    date: LocalDate,
    today: LocalDate,
    busy: Boolean,
    webLoginAvailable: Boolean,
    result: Sample<List<Pod>>?,
    hasError: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onQuickLogin: () -> Unit,
    onRefresh: () -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DatePicker(date, today, !busy, onSelectDate)
        Spacer(Modifier.weight(1f))
        if (webLoginAvailable) {
            PluginButton(
                text = "一键弹窗登录图书馆",
                onClick = onQuickLogin,
                variant = PluginButtonVariant.OUTLINE,
                enabled = !busy,
            )
        }
        PluginButton(
            text = "刷新静音舱",
            onClick = onRefresh,
            variant = PluginButtonVariant.PRIMARY,
            enabled = !busy,
        )
    }

    if (result == null) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(t.subtleSurface, RoundedCornerShape(10.dp))
                .border(1.dp, t.border, RoundedCornerShape(10.dp))
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "需登录图书馆门户；可点击「一键弹窗登录图书馆」自动获取会话。仅支持查询，不支持预约。",
                fontSize = 13.sp,
                color = t.textSecondary,
            )
        }
        return
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (result.data.isEmpty()) "当天没有可显示的静音舱。" else "时段以馆方实际开放情况为准。",
            fontSize = 12.sp,
            color = t.textSecondary,
        )
        Timestamp(result, hasError)
    }
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(result.data, key = Pod::id) { pod ->
            CampusCard(
                title = listOf(pod.area, pod.name).filter(String::isNotBlank).joinToString(" · "),
                detail = pod.windows.joinToString("　").ifEmpty { "没有已确认的空闲时段" },
            )
        }
    }
}
