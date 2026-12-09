package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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

@Composable
internal fun ColumnScope.LibraryWallTab(
    busy: Boolean,
    webLoginAvailable: Boolean,
    result: Sample<Library>?,
    hasError: Boolean,
    onRefresh: () -> Unit,
    onQuickLogin: () -> Unit,
) {
    val t = pluginUiTokens()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PluginButton(
            text = "刷新图书馆",
            onClick = onRefresh,
            variant = PluginButtonVariant.PRIMARY,
            enabled = !busy,
        )
        if (webLoginAvailable) {
            PluginButton(
                text = "一键弹窗登录图书馆",
                onClick = onQuickLogin,
                variant = PluginButtonVariant.OUTLINE,
                enabled = !busy,
            )
        }
    }

    Column(
        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (result == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.subtleSurface, RoundedCornerShape(10.dp))
                    .border(1.dp, t.border, RoundedCornerShape(10.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "点击刷新读取智慧墙；如提示需要登录，可一键弹窗登录或在连接设置更新会话。",
                    fontSize = 13.sp,
                    color = t.textSecondary,
                )
            }
        } else {
            Timestamp(result, hasError)
            CampusCard(
                title = "图书馆在馆人数",
                detail = "当前 ${result.data.inLibrary} 人 · 今日到馆 ${result.data.visitedToday} 人次",
            )
            CampusCard(
                title = "智慧墙座位 / 静音舱占用",
                detail = "已占用 ${result.data.occupied} · 可用 ${result.data.available}",
            )
        }
    }
}
