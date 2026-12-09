package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszWebLoginFactory
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginCard
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class CampusTab(val label: String) {
    ROOM("空教室"),
    LIBRARY("图书馆"),
    PODS("静音舱"),
}

internal data class Sample<T>(val data: T, val checked: Instant = Instant.now())
internal data class RoomQuery(val date: LocalDate, val building: Building)

internal val campusZone: ZoneId = ZoneId.of("Asia/Shanghai")
private val updatedFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(campusZone)
internal val EAS_WEB_COOKIE_NAMES: Set<String> = HitszWebLoginFactory.allowedWebCookies(HitszEasEndpointMode.PROXY)

internal fun queryAccessFromSharedSession(
    session: DesktopSharedSession?,
    fallback: QueryAccess = QueryAccess(),
): QueryAccess {
    if (session == null) {
        return QueryAccess(portal = fallback.portal, gateway = fallback.gateway)
    }
    val token = session.accessToken?.trim()?.takeIf { it.isNotEmpty() } ?: fallback.eas
    val cookiePairs = session.cookies.entries
        .filter { (k, v) -> k in EAS_WEB_COOKIE_NAMES && v.isNotBlank() }
        .joinToString("; ") { (k, v) -> "${k.trim()}=${v.trim()}" }
    val webCookie = cookiePairs.ifBlank { fallback.easWebCookie }
    val webProxy = if (cookiePairs.isNotBlank()) {
        session.baseUrl.contains(EAS_WEB_PROXY_HOST) ||
            session.cookies.containsKey("sdp_user_token") ||
            session.cookies.containsKey("twfid")
    } else {
        fallback.easWebProxy
    }
    return QueryAccess(
        eas = token,
        portal = fallback.portal,
        gateway = fallback.gateway,
        easWebCookie = webCookie,
        easWebProxy = webProxy,
    )
}

@Composable
internal fun <T> Choice(title: String, items: List<T>, label: (T) -> String, enabled: Boolean, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        PluginButton(
            text = title,
            onClick = { expanded = true },
            variant = PluginButtonVariant.OUTLINE,
            enabled = enabled && items.isNotEmpty(),
            height = 32.dp,
        )
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            items.forEach { item ->
                DropdownMenuItem(onClick = { expanded = false; choose(item) }) {
                    Text(text = label(item), style = tnumTextStyle(fontSize = 13.sp))
                }
            }
        }
    }
}

@Composable
internal fun DatePicker(date: LocalDate, today: LocalDate, enabled: Boolean, select: (LocalDate) -> Unit) {
    val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
    val days = List(7) { monday.plusDays(it.toLong()) }
    val format = DateTimeFormatter.ofPattern("MM-dd EEE", java.util.Locale.SIMPLIFIED_CHINESE)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        PluginButton(text = "上周", onClick = { select(date.minusWeeks(1)) }, variant = PluginButtonVariant.GHOST, enabled = enabled)
        Choice(date.format(format), days, { it.format(format) }, enabled, select)
        PluginButton(text = "下周", onClick = { select(date.plusWeeks(1)) }, variant = PluginButtonVariant.GHOST, enabled = enabled)
        PluginButton(text = "今天", onClick = { select(today) }, variant = PluginButtonVariant.SUBTLE, enabled = enabled && date != today)
    }
}

@Composable
internal fun CampusCard(title: String, detail: String) {
    val t = pluginUiTokens()
    PluginCard(padding = 12.dp) {
        Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
        Spacer(Modifier.height(3.dp))
        Text(
            text = detail,
            style = tnumTextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = t.textSecondary),
        )
    }
}

@Composable
internal fun Timestamp(sample: Sample<*>, stale: Boolean) {
    val t = pluginUiTokens()
    Text(
        text = (if (stale) "刷新失败，显示上次结果 · " else "") + "更新于 ${updatedFormat.format(sample.checked)}（北京时间）",
        style = tnumTextStyle(fontSize = 11.sp, color = if (stale) t.warningText else t.textMuted),
    )
}
