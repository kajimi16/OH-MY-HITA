package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Checkbox
import androidx.compose.material.Divider
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class Panel(val label: String) { ROOM("空教室"), LIBRARY("图书馆"), PODS("静音舱") }
private data class Sample<T>(val data: T, val checked: Instant = Instant.now())
private data class RoomQuery(val date: LocalDate, val building: Building)
private val campusZone = ZoneId.of("Asia/Shanghai")
private val updatedFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(campusZone)

private val EAS_WEB_COOKIE_NAMES = setOf("SESSION", "JSESSIONID", "route", "sdp_user_token", "twfid")
private val WEEKDAY_CN = listOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun queryAccessFromSharedSession(
    session: com.stupidtree.hita.desktop.api.DesktopSharedSession?,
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
internal fun CampusPanel(
    backend: CampusBackend,
    today: LocalDate = LocalDate.now(campusZone),
    webLogin: DesktopWebLoginService? = null,
    sharedSessions: DesktopSharedSessionStore? = null,
) {
    val t = pluginUiTokens()
    var panel by remember { mutableStateOf(Panel.ROOM) }
    var access by remember {
        mutableStateOf(queryAccessFromSharedSession(sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)))
    }
    DisposableEffect(sharedSessions) {
        if (sharedSessions == null) {
            onDispose {}
        } else {
            val unsub = sharedSessions.addListener(DesktopSharedSessionScopes.HITSZ_EAS) { session ->
                javax.swing.SwingUtilities.invokeLater {
                    access = queryAccessFromSharedSession(session, access)
                }
            }
            onDispose { unsub() }
        }
    }
    var showAccess by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val errors = remember { mutableStateMapOf<Panel, String>() }
    val scope = rememberCoroutineScope()

    var buildings by remember { mutableStateOf(emptyList<Building>()) }
    var building by remember { mutableStateOf<Building?>(null) }
    var date by remember { mutableStateOf(today) }
    var first by remember { mutableIntStateOf(1) }
    var last by remember { mutableIntStateOf(2) }
    var keyword by remember { mutableStateOf("") }
    var roomFilter by remember { mutableStateOf(RoomViewFilter.FREE_ONLY) }
    val roomCache = remember { mutableStateMapOf<RoomQuery, Sample<List<Room>>>() }
    val detailCache = remember { mutableStateMapOf<Pair<LocalDate, String>, Sample<RoomDetailResult>>() }
    var inspectingRoom by remember { mutableStateOf<Room?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<CampusFailure?>(null) }
    var detailErrorMsg by remember { mutableStateOf<String?>(null) }
    var easWebLoginBusy by remember { mutableStateOf(false) }
    var library by remember { mutableStateOf<Sample<Library>?>(null) }
    val podCache = remember { mutableStateMapOf<LocalDate, Sample<List<Pod>>>() }

    fun loadRoomDetails(target: Room, currentAccess: QueryAccess = access, force: Boolean = false) {
        val cacheKey = date to target.id
        if (!force && detailCache.containsKey(cacheKey)) {
            detailError = null
            detailErrorMsg = null
            detailLoading = false
            return
        }
        if (currentAccess.easWebCookie.isBlank()) {
            detailError = CampusFailure.SESSION
            detailErrorMsg = null
            detailLoading = false
            return
        }
        detailLoading = true
        detailError = null
        detailErrorMsg = null
        val targetDate = date
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    backend.roomDetails(currentAccess, targetDate, target)
                }
                detailCache[targetDate to target.id] = Sample(res)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: CampusQueryException) {
                detailError = failure.kind
                detailErrorMsg = when (failure.kind) {
                    CampusFailure.SESSION -> "网页教务会话已失效或尚未登录。"
                    CampusFailure.NETWORK -> "连接网页教务失败，请检查校园网或切换代理入口。"
                    CampusFailure.RESPONSE -> "教室借用与课表接口未返回有效数据。"
                }
            } catch (_: Exception) {
                detailError = CampusFailure.RESPONSE
                detailErrorMsg = "读取教室详情失败，请重试。"
            } finally {
                detailLoading = false
            }
        }
    }

    fun loginEasWebInPopup(proxy: Boolean, onCaptured: (QueryAccess) -> Unit) {
        val service = webLogin
        if (easWebLoginBusy || service == null || !service.available) return
        easWebLoginBusy = true
        detailErrorMsg = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    service.login(buildEasWebLoginRequest(proxy))
                }
                when (result) {
                    is DesktopWebLoginResult.Completed -> {
                        val header = result.cookies.entries
                            .filter { (k, v) -> k in EAS_WEB_COOKIE_NAMES && v.isNotBlank() }
                            .joinToString("; ") { "${it.key}=${it.value}" }
                        if (header.isBlank()) {
                            detailError = CampusFailure.SESSION
                            detailErrorMsg = "未获取到网页教务 Cookie，请重试或手动粘贴。"
                        } else {
                            val updated = QueryAccess(
                                eas = access.eas,
                                portal = access.portal,
                                gateway = access.gateway,
                                easWebCookie = header,
                                easWebProxy = proxy,
                            )
                            access = updated
                            detailCache.clear()
                            detailError = null
                            detailErrorMsg = null
                            onCaptured(updated)
                        }
                    }
                    DesktopWebLoginResult.Cancelled -> {
                        detailErrorMsg = "已取消网页教务登录。"
                    }
                    is DesktopWebLoginResult.Unavailable -> {
                        detailErrorMsg = result.reason
                    }
                    is DesktopWebLoginResult.Failed -> {
                        detailErrorMsg = result.reason
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                detailErrorMsg = "网页教务独立登录失败，可点击手动粘贴 Cookie。"
            } finally {
                easWebLoginBusy = false
            }
        }
    }

    fun <T> refresh(tab: Panel, fetch: () -> T, receive: (T) -> Unit) {
        if (busy) return
        busy = true
        errors.remove(tab)
        scope.launch {
            try {
                receive(withContext(Dispatchers.IO) { fetch() })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: CampusQueryException) {
                errors[tab] = when (failure.kind) {
                    CampusFailure.SESSION -> "未连接或会话已失效。请更新对应站点会话后重试。"
                    CampusFailure.NETWORK -> "连接失败。请检查校园网或所选入口，稍后重试。"
                    CampusFailure.RESPONSE -> "服务未返回有效数据，请稍后重试。"
                }
            } catch (_: Exception) {
                errors[tab] = "读取失败，请重试。"
            } finally {
                busy = false
            }
        }
    }

    fun loginLibraryInPopup(gateway: Boolean, onCaptured: (String) -> Unit) {
        val service = webLogin
        if (busy || service == null || !service.available) return
        busy = true
        errors.remove(panel)
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    service.login(buildLibraryLoginRequest(gateway))
                }
                when (result) {
                    is DesktopWebLoginResult.Completed -> {
                        val header = result.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                        access = QueryAccess(
                            eas = access.eas,
                            portal = header,
                            gateway = gateway,
                            easWebCookie = access.easWebCookie,
                            easWebProxy = access.easWebProxy,
                        )
                        roomCache.clear(); podCache.clear(); library = null; errors.clear()
                        onCaptured(header)
                    }
                    DesktopWebLoginResult.Cancelled -> Unit
                    is DesktopWebLoginResult.Unavailable -> errors[panel] = result.reason
                    is DesktopWebLoginResult.Failed -> errors[panel] = result.reason
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errors[panel] = "图书馆独立登录失败，可改用系统浏览器手动复制 Cookie。"
            } finally {
                busy = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 顶部粘性工具栏：连接状态 + Segmented Tabs + 2.dp 非抖动进度条
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.subtleSurface, RoundedCornerShape(10.dp))
                    .border(1.dp, t.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "深圳校区 · 大学城图书馆",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = t.textSecondary,
                    )
                    PluginBadge(
                        text = if (access.eas.isNotBlank()) "教务已连" else "教务未连",
                        tone = if (access.eas.isNotBlank()) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                        showDot = true,
                    )
                    PluginBadge(
                        text = if (access.portal.isNotBlank()) "图书馆已连" else "图书馆未连",
                        tone = if (access.portal.isNotBlank()) PluginBadgeTone.SUCCESS else PluginBadgeTone.NEUTRAL,
                        showDot = true,
                    )
                }
                PluginButton(
                    text = "连接设置",
                    onClick = { showAccess = true },
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = !busy,
                    height = 28.dp,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PluginSegmentedTabs(
                    items = remember { Panel.entries.map { SegmentedTabItem(it, it.label) } },
                    selected = panel,
                    onSelect = { panel = it },
                )
                Text(
                    text = "只读实时查询",
                    fontSize = 11.sp,
                    color = t.textMuted,
                )
            }

            PluginAsyncProgressLine(busy = busy)
        }

        errors[panel]?.let {
            PluginBanner(text = it, tone = PluginBadgeTone.DANGER)
        }

        when (panel) {
            Panel.ROOM -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.card, RoundedCornerShape(10.dp))
                        .border(1.dp, t.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginButton(
                            text = "读取教学楼",
                            onClick = {
                                val current = access
                                refresh(Panel.ROOM, { backend.buildings(current) }) { results ->
                                    buildings = results
                                    building = results.firstOrNull { it.id == building?.id } ?: results.firstOrNull()
                                }
                            },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !busy,
                        )
                        Choice(building?.name ?: "选择教学楼", buildings, Building::name, !busy) { building = it }
                        Spacer(Modifier.weight(1f))
                        DatePicker(date, today, !busy) { date = it }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Choice("第 $first 节起", (1..12).toList(), { "第 $it 节" }, !busy) {
                            first = it
                            last = maxOf(first, last)
                        }
                        Choice("至第 $last 节", (first..12).toList(), { "第 $it 节" }, !busy) { last = it }
                        PluginTextField(
                            value = keyword,
                            onValueChange = { if (it.length <= 60) keyword = it },
                            placeholder = "按教室名称筛选（如 B108）",
                            modifier = Modifier.weight(1f),
                            height = 32.dp,
                            allowClear = true,
                        )
                        PluginButton(
                            text = "查询空教室",
                            onClick = {
                                val selected = building ?: return@PluginButton
                                val key = RoomQuery(date, selected)
                                val current = access
                                refresh(Panel.ROOM, { backend.rooms(current, key.date, key.building) }) {
                                    if (roomCache.size >= 20 && !roomCache.containsKey(key)) {
                                        roomCache.minByOrNull { row -> row.value.checked }?.key?.let(roomCache::remove)
                                    }
                                    roomCache[key] = Sample(it)
                                }
                            },
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !busy && building != null,
                        )
                    }
                }

                val result = building?.let { roomCache[RoomQuery(date, it)] }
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
                            text = "先读取教学楼，再选星期与节次查询。",
                            fontSize = 13.sp,
                            color = t.textSecondary,
                        )
                    }
                } else {
                    val freeCount = filterRooms(result.data, RoomViewFilter.FREE_ONLY, first, last, keyword).size
                    val allCount = filterRooms(result.data, RoomViewFilter.ALL, first, last, keyword).size
                    val borrowedCount = filterRooms(result.data, RoomViewFilter.BORROWED, first, last, keyword).size
                    val occupiedCount = filterRooms(result.data, RoomViewFilter.OCCUPIED, first, last, keyword).size
                    val shown = filterRooms(result.data, roomFilter, first, last, keyword)
                    val hasDetailedData = result.data.any { it.detailed }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val tabItems = remember(freeCount, allCount, borrowedCount, occupiedCount) {
                            listOf(
                                SegmentedTabItem(RoomViewFilter.FREE_ONLY, RoomViewFilter.FREE_ONLY.label, badgeCount = freeCount),
                                SegmentedTabItem(RoomViewFilter.ALL, RoomViewFilter.ALL.label, badgeCount = allCount),
                                SegmentedTabItem(
                                    RoomViewFilter.BORROWED,
                                    RoomViewFilter.BORROWED.label,
                                    badgeCount = borrowedCount,
                                    badgeWarning = borrowedCount > 0,
                                ),
                                SegmentedTabItem(RoomViewFilter.OCCUPIED, RoomViewFilter.OCCUPIED.label, badgeCount = occupiedCount),
                            )
                        }
                        PluginSegmentedTabs(
                            items = tabItems,
                            selected = roomFilter,
                            onSelect = { roomFilter = it },
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LegendDot("空", t.successDot)
                            LegendDot("排课", t.infoText)
                            LegendDot("借用", t.warningDot)
                            LegendDot("考试", t.dangerDot)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val summaryText = when {
                            shown.isNotEmpty() -> "找到 ${shown.size} 间教室"
                            roomFilter == RoomViewFilter.FREE_ONLY -> "所选条件下没有已确认空闲的教室。"
                            roomFilter == RoomViewFilter.BORROWED -> "所选时段内暂无被借用的教室。"
                            roomFilter == RoomViewFilter.OCCUPIED -> "所选时段内暂无占用教室。"
                            else -> "暂无匹配的教室。"
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = summaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = t.textPrimary,
                            )
                            PluginBadge(
                                text = if (hasDetailedData) "单节排课/借用/考试" else "仅双节忙闲",
                                tone = if (hasDetailedData) PluginBadgeTone.INFO else PluginBadgeTone.NEUTRAL,
                            )
                        }
                        Timestamp(result, errors.containsKey(Panel.ROOM))
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(shown, key = Room::name) { room ->
                            RoomOccupancyCard(
                                room = room,
                                selectedFirst = first,
                                selectedLast = last,
                                onClick = {
                                    inspectingRoom = room
                                    loadRoomDetails(room)
                                },
                            )
                        }
                    }
                }
            }

            Panel.LIBRARY -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginButton(
                        text = "刷新图书馆",
                        onClick = {
                            val current = access
                            refresh(Panel.LIBRARY, { backend.library(current) }) { library = Sample(it) }
                        },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !busy,
                    )
                    if (webLogin?.available == true) {
                        PluginButton(
                            text = "一键弹窗登录图书馆",
                            onClick = {
                                loginLibraryInPopup(access.gateway) {
                                    val updated = access
                                    refresh(Panel.LIBRARY, { backend.library(updated) }) { library = Sample(it) }
                                }
                            },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !busy,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val result = library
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
                        Timestamp(result, errors.containsKey(Panel.LIBRARY))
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

            Panel.PODS -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DatePicker(date, today, !busy) { date = it }
                    Spacer(Modifier.weight(1f))
                    if (webLogin?.available == true) {
                        PluginButton(
                            text = "一键弹窗登录图书馆",
                            onClick = {
                                val day = date
                                loginLibraryInPopup(access.gateway) {
                                    val updated = access
                                    refresh(Panel.PODS, { backend.pods(updated, day) }) {
                                        podCache[day] = Sample(it)
                                    }
                                }
                            },
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !busy,
                        )
                    }
                    PluginButton(
                        text = "刷新静音舱",
                        onClick = {
                            val day = date
                            val current = access
                            refresh(Panel.PODS, { backend.pods(current, day) }) {
                                if (podCache.size >= 14 && !podCache.containsKey(day)) {
                                    podCache.minByOrNull { row -> row.value.checked }?.key?.let(podCache::remove)
                                }
                                podCache[day] = Sample(it)
                            }
                        },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = !busy,
                    )
                }

                val result = podCache[date]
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
                } else {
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
                        Timestamp(result, errors.containsKey(Panel.PODS))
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
            }
        }
    }

    if (showAccess) {
        AccessDialog(
            value = access,
            webLogin = webLogin,
            onDismiss = { showAccess = false },
            onSave = {
                access = it
                buildings = emptyList(); building = null
                roomCache.clear(); detailCache.clear(); podCache.clear(); library = null; errors.clear()
                showAccess = false
                inspectingRoom?.let { activeRoom ->
                    if (it.easWebCookie.isNotBlank()) {
                        loadRoomDetails(activeRoom, currentAccess = it, force = true)
                    }
                }
            },
        )
    }

    inspectingRoom?.let { targetRoom ->
        val cachedDetail = detailCache[date to targetRoom.id]?.data
        RoomDetailDialog(
            room = targetRoom,
            date = date,
            detail = cachedDetail,
            loading = detailLoading,
            loginBusy = easWebLoginBusy,
            errorKind = detailError,
            errorMessage = detailErrorMsg,
            hasWebCookie = access.easWebCookie.isNotBlank(),
            webLoginAvailable = webLogin?.available == true,
            onQuickLogin = { useProxy ->
                loginEasWebInPopup(useProxy) { updatedAccess ->
                    loadRoomDetails(targetRoom, currentAccess = updatedAccess, force = true)
                }
            },
            onOpenSettings = { showAccess = true },
            onRefresh = { loadRoomDetails(targetRoom, force = true) },
            onDismiss = {
                inspectingRoom = null
                detailError = null
                detailErrorMsg = null
            },
        )
    }
}

@Composable
private fun <T> Choice(title: String, items: List<T>, label: (T) -> String, enabled: Boolean, choose: (T) -> Unit) {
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
                    Text(
                        text = label(item),
                        fontSize = 13.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
    }
}

@Composable
private fun DatePicker(date: LocalDate, today: LocalDate, enabled: Boolean, select: (LocalDate) -> Unit) {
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
private fun LegendDot(label: String, color: Color) {
    val t = pluginUiTokens()
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape),
        )
        Text(text = label, fontSize = 11.5.sp, color = t.textSecondary)
    }
}

@Composable
private fun RoomOccupancyCard(
    room: Room,
    selectedFirst: Int,
    selectedLast: Int,
    onClick: () -> Unit,
) {
    val t = pluginUiTokens()
    val borrowPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.BORROW }
    val classPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.CLASS }
    val examPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.EXAM }
    val otherPeriods = (1..12).filter { room.occupied[it]?.kind == RoomOccupancyKind.OTHER }

    PluginCard(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        padding = 12.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = room.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    room.capacity?.let { cap ->
                        PluginBadge(text = "$cap 座", tone = PluginBadgeTone.NEUTRAL)
                    }
                    if (room.borrowable == true) {
                        PluginBadge(text = "可借", tone = PluginBadgeTone.INFO)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (borrowPeriods.isNotEmpty()) {
                        PluginBadge(
                            text = "借用 ${borrowPeriods.size} 节",
                            tone = PluginBadgeTone.WARNING,
                            showDot = true,
                        )
                    }
                    if (examPeriods.isNotEmpty()) {
                        PluginBadge(
                            text = "考试 ${examPeriods.size} 节",
                            tone = PluginBadgeTone.DANGER,
                            showDot = true,
                        )
                    }
                    if (classPeriods.isNotEmpty()) {
                        PluginBadge(
                            text = "排课 ${classPeriods.size} 节",
                            tone = PluginBadgeTone.INFO,
                        )
                    }
                    if (otherPeriods.isNotEmpty()) {
                        PluginBadge(
                            text = "占用 ${otherPeriods.size} 节",
                            tone = PluginBadgeTone.NEUTRAL,
                        )
                    }
                    if (room.occupied.isEmpty() && room.free.size == 12) {
                        PluginBadge(text = "全天空闲", tone = PluginBadgeTone.SUCCESS)
                    }
                }
            }

            // 1-12 节单节占用状态条（选中查询节次范围高亮边框）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (period in 1..12) {
                    val occ = room.occupied[period]
                    val isFree = period in room.free
                    val inSelectedWindow = period in selectedFirst..selectedLast
                    val cellBg: Color
                    val cellFg: Color
                    val shortTag: String
                    when {
                        occ != null -> {
                            shortTag = occ.kind.shortLabel
                            when (occ.kind) {
                                RoomOccupancyKind.BORROW -> {
                                    cellBg = t.warningBg
                                    cellFg = t.warningText
                                }
                                RoomOccupancyKind.EXAM -> {
                                    cellBg = t.dangerBg
                                    cellFg = t.dangerText
                                }
                                RoomOccupancyKind.CLASS -> {
                                    cellBg = t.infoBg
                                    cellFg = t.infoText
                                }
                                RoomOccupancyKind.OTHER -> {
                                    cellBg = t.subtleSurface
                                    cellFg = t.textSecondary
                                }
                            }
                        }
                        isFree -> {
                            shortTag = "空"
                            cellBg = t.successBg
                            cellFg = t.successText
                        }
                        else -> {
                            shortTag = "—"
                            cellBg = t.subtleSurface
                            cellFg = t.textMuted
                        }
                    }
                    val cellShape = RoundedCornerShape(6.dp)
                    val borderStroke = if (inSelectedWindow) {
                        Modifier.border(1.2.dp, cellFg.copy(alpha = 0.45f), cellShape)
                    } else {
                        Modifier.border(0.6.dp, t.border, cellShape)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(cellShape)
                            .background(cellBg, cellShape)
                            .then(borderStroke)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = period.toString(),
                            fontSize = 10.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = cellFg.copy(alpha = 0.8f),
                            maxLines = 1,
                        )
                        Text(
                            text = shortTag,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = cellFg,
                            maxLines = 1,
                        )
                    }
                }
            }

            val detailParts = buildList {
                if (room.free.isNotEmpty()) add("可用节次：${formatPeriodRanges(room.free)}")
                if (borrowPeriods.isNotEmpty()) add("借用：第 ${formatPeriodRanges(borrowPeriods)} 节")
                if (classPeriods.isNotEmpty()) add("排课：第 ${formatPeriodRanges(classPeriods)} 节")
                if (examPeriods.isNotEmpty()) add("考试：第 ${formatPeriodRanges(examPeriods)} 节")
                if (otherPeriods.isNotEmpty()) add("占用：第 ${formatPeriodRanges(otherPeriods)} 节")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = detailParts.joinToString(" · "),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = t.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (room.occupied.isNotEmpty()) "查看借用/排课详情 →" else "查看详情 →",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

private enum class DetailScopeTab(val label: String) {
    DAY("当天安排"),
    SEMESTER("本学期全部"),
}

@Composable
private fun RoomDetailDialog(
    room: Room,
    date: LocalDate,
    detail: RoomDetailResult?,
    loading: Boolean,
    loginBusy: Boolean,
    errorKind: CampusFailure?,
    errorMessage: String?,
    hasWebCookie: Boolean,
    webLoginAvailable: Boolean,
    onQuickLogin: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = pluginUiTokens()
    var scopeTab by remember(room.id) { mutableStateOf(DetailScopeTab.DAY) }
    val dateText = remember(date) {
        date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd EEE", java.util.Locale.SIMPLIFIED_CHINESE))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = t.card,
        contentColor = t.textPrimary,
        title = {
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
                        text = "${room.name} 借用与占用详情",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    room.capacity?.let { PluginBadge(text = "$it 座", tone = PluginBadgeTone.NEUTRAL) }
                    if (room.borrowable == true) PluginBadge(text = "可借", tone = PluginBadgeTone.INFO)
                }
                Text(
                    text = buildString {
                        append(dateText)
                        detail?.week?.let { append(" · 第 $it 周") }
                    },
                    fontSize = 12.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = t.textSecondary,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 480.dp, max = 660.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PluginAsyncProgressLine(busy = loading || loginBusy)

                if (errorKind == CampusFailure.SESSION || (!hasWebCookie && detail == null && !loading)) {
                    PluginBanner(
                        text = "查看借用人姓名、联系电话与借用原因需要网页教务（jw.hitsz.edu.cn）会话（移动端接口仅提供排课/借用类型标记）。",
                        tone = PluginBadgeTone.INFO,
                    )
                    if (!errorMessage.isNullOrBlank()) {
                        PluginBanner(text = errorMessage, tone = PluginBadgeTone.WARNING)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (webLoginAvailable) {
                            PluginButton(
                                text = if (loginBusy) "等待网页教务登录…" else "一键登录网页教务（校内直连）",
                                variant = PluginButtonVariant.PRIMARY,
                                enabled = !loginBusy,
                                onClick = { onQuickLogin(false) },
                            )
                            PluginButton(
                                text = "校外代理登录",
                                variant = PluginButtonVariant.OUTLINE,
                                enabled = !loginBusy,
                                onClick = { onQuickLogin(true) },
                            )
                        }
                        PluginButton(
                            text = "手动粘贴 Cookie",
                            variant = PluginButtonVariant.SUBTLE,
                            enabled = !loginBusy,
                            onClick = onOpenSettings,
                        )
                    }
                } else if (errorMessage != null) {
                    PluginBanner(text = errorMessage, tone = PluginBadgeTone.DANGER)
                }

                if (detail != null) {
                    val dayEntries = remember(detail) {
                        filterRoomDetails(
                            entries = detail.entries,
                            week = detail.week,
                            dayOfWeek = detail.dayOfWeek,
                            allSemester = false,
                        )
                    }
                    val semesterEntries = remember(detail) {
                        filterRoomDetails(
                            entries = detail.entries,
                            week = detail.week,
                            dayOfWeek = detail.dayOfWeek,
                            allSemester = true,
                        )
                    }
                    val visibleEntries = if (scopeTab == DetailScopeTab.DAY) dayEntries else semesterEntries
                    val hasBorrowedInDay = dayEntries.any { it.kind == RoomOccupancyKind.BORROW }
                    val tabs = remember(dayEntries.size, semesterEntries.size, hasBorrowedInDay) {
                        listOf(
                            SegmentedTabItem(
                                DetailScopeTab.DAY,
                                DetailScopeTab.DAY.label,
                                badgeCount = dayEntries.size,
                                badgeWarning = hasBorrowedInDay,
                            ),
                            SegmentedTabItem(
                                DetailScopeTab.SEMESTER,
                                DetailScopeTab.SEMESTER.label,
                                badgeCount = semesterEntries.size,
                            ),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginSegmentedTabs(
                            items = tabs,
                            selected = scopeTab,
                            onSelect = { scopeTab = it },
                        )
                        detail.termLabel?.let {
                            Text(text = it, fontSize = 11.5.sp, color = t.textMuted)
                        }
                    }

                    if (visibleEntries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(t.subtleSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, t.border, RoundedCornerShape(10.dp))
                                .padding(20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (scopeTab == DetailScopeTab.DAY) {
                                    "当天未查询到排课或借用记录。"
                                } else {
                                    "本学期未查询到该教室的场地课表记录。"
                                },
                                fontSize = 12.5.sp,
                                color = t.textSecondary,
                            )
                        }
                    } else {
                        SelectionContainer {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                visibleEntries.forEach { entry ->
                                    RoomDetailEntryCard(
                                        entry = entry,
                                        showWeekday = scopeTab == DetailScopeTab.SEMESTER,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.padding(end = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasWebCookie) {
                    PluginButton(
                        text = "刷新详情",
                        variant = PluginButtonVariant.SUBTLE,
                        enabled = !loading && !loginBusy,
                        onClick = onRefresh,
                    )
                }
                PluginButton(
                    text = "关闭",
                    variant = PluginButtonVariant.PRIMARY,
                    onClick = onDismiss,
                )
            }
        },
    )
}

@Composable
private fun RoomDetailEntryCard(
    entry: RoomDetailEntry,
    showWeekday: Boolean,
) {
    val t = pluginUiTokens()
    val tone = when (entry.kind) {
        RoomOccupancyKind.BORROW -> PluginBadgeTone.WARNING
        RoomOccupancyKind.EXAM -> PluginBadgeTone.DANGER
        RoomOccupancyKind.CLASS -> PluginBadgeTone.INFO
        RoomOccupancyKind.OTHER -> PluginBadgeTone.NEUTRAL
    }
    val dayName = WEEKDAY_CN.getOrElse(entry.weekday) { "周${entry.weekday}" }
    val slotTitle = if (showWeekday) "$dayName · 第 ${entry.period} 节" else "第 ${entry.period} 节"

    PluginCard(padding = 10.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PluginBadge(text = slotTitle, tone = PluginBadgeTone.NEUTRAL)
                    PluginBadge(
                        text = entry.kind.label,
                        tone = tone,
                        showDot = entry.kind == RoomOccupancyKind.BORROW || entry.kind == RoomOccupancyKind.EXAM,
                    )
                }
                if (entry.weeks.isNotEmpty()) {
                    PluginBadge(
                        text = "第 ${formatWeekRanges(entry.weeks)} 周",
                        tone = PluginBadgeTone.NEUTRAL,
                    )
                }
            }

            if (entry.borrower != null) {
                Text(
                    text = "借用人：${entry.borrower}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
            }
            if (entry.phone != null) {
                Text(
                    text = "联系电话：${entry.phone}",
                    fontSize = 12.5.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = t.textPrimary,
                )
            }
            if (entry.reason != null) {
                Text(
                    text = "借用原因：${entry.reason}",
                    fontSize = 12.5.sp,
                    color = t.textPrimary,
                )
            }
            if (entry.kind != RoomOccupancyKind.BORROW && !entry.title.isNullOrBlank()) {
                Text(
                    text = buildString {
                        append(entry.title)
                        entry.courseCode?.takeIf(String::isNotBlank)?.let { append("（$it）") }
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.textPrimary,
                )
            }
            if (!entry.teacher.isNullOrBlank()) {
                Text(
                    text = "授课教师：${entry.teacher}",
                    fontSize = 12.sp,
                    color = t.textSecondary,
                )
            }
            if (entry.rawText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(t.subtleSurface, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = entry.rawText,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = t.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CampusCard(title: String, detail: String) {
    val t = pluginUiTokens()
    PluginCard(padding = 12.dp) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.textPrimary,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = detail,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            color = t.textSecondary,
        )
    }
}

@Composable
private fun Timestamp(sample: Sample<*>, stale: Boolean) {
    val t = pluginUiTokens()
    Text(
        text = (if (stale) "刷新失败，显示上次结果 · " else "") + "更新于 ${updatedFormat.format(sample.checked)}（北京时间）",
        fontSize = 11.sp,
        style = TextStyle(fontFeatureSettings = "tnum"),
        color = if (stale) t.warningText else t.textMuted,
    )
}

@Composable
private fun AccessDialog(
    value: QueryAccess,
    webLogin: DesktopWebLoginService? = null,
    onDismiss: () -> Unit,
    onSave: (QueryAccess) -> Unit,
) {
    val t = pluginUiTokens()
    // 不使用 rememberSaveable、宿主配置或日志。会话只在打开本面板期间保留。
    var eas by remember { mutableStateOf(value.eas) }
    var easWebCookie by remember { mutableStateOf(value.easWebCookie) }
    var easWebProxy by remember { mutableStateOf(value.easWebProxy) }
    var portal by remember { mutableStateOf(value.portal) }
    var gateway by remember { mutableStateOf(value.gateway) }
    var loginBusy by remember { mutableStateOf(false) }
    var loginStatus by remember { mutableStateOf<String?>(null) }
    val dialogScope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = t.card,
        contentColor = t.textPrimary,
        title = {
            Text("连接校园服务", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "只使用你已授权的会话。输入仅留在本面板内存，不写入磁盘。",
                    fontSize = 12.sp,
                    color = t.textSecondary,
                )
                PluginTextField(
                    value = eas,
                    onValueChange = { if (it.length <= 4096) eas = it },
                    label = "空教室：教务应用会话（mjw）",
                    placeholder = "自动同步或粘贴 Bearer 令牌",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Divider(color = t.border)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.clickable { easWebProxy = !easWebProxy; loginStatus = null },
                ) {
                    Checkbox(easWebProxy, { easWebProxy = it; loginStatus = null })
                    Text("借用详情使用校外代理（jw-hitsz-edu-cn）", fontSize = 13.sp, color = t.textPrimary)
                }
                PluginTextField(
                    value = easWebCookie,
                    onValueChange = { if (it.length <= 4096) easWebCookie = it },
                    label = "借用人/原因详情：网页教务 Cookie（jw.hitsz.edu.cn）",
                    placeholder = "一键弹窗登录或粘贴 SESSION / JSESSIONID Cookie",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (webLogin?.available == true) {
                        PluginButton(
                            text = if (loginBusy) "等待登录…" else "一键弹窗登录网页教务",
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !loginBusy,
                            onClick = {
                                loginBusy = true
                                loginStatus = "正在打开网页教务独立登录窗…"
                                val useProxy = easWebProxy
                                dialogScope.launch {
                                    try {
                                        val res = withContext(Dispatchers.IO) {
                                            webLogin.login(buildEasWebLoginRequest(useProxy))
                                        }
                                        when (res) {
                                            is DesktopWebLoginResult.Completed -> {
                                                easWebCookie = res.cookies.entries
                                                    .filter { (k, v) -> k in EAS_WEB_COOKIE_NAMES && v.isNotBlank() }
                                                    .joinToString("; ") { "${it.key}=${it.value}" }
                                                loginStatus = "已自动捕获网页教务 Cookie，点击「应用」生效。"
                                            }
                                            DesktopWebLoginResult.Cancelled -> loginStatus = "已取消网页教务登录。"
                                            is DesktopWebLoginResult.Unavailable -> loginStatus = res.reason
                                            is DesktopWebLoginResult.Failed -> loginStatus = res.reason
                                        }
                                    } finally {
                                        loginBusy = false
                                    }
                                }
                            },
                        )
                    }
                }
                Divider(color = t.border)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.clickable { gateway = !gateway; portal = ""; loginStatus = null },
                ) {
                    Checkbox(gateway, { gateway = it; portal = ""; loginStatus = null })
                    Text("使用学校 aTrust 图书馆入口", fontSize = 13.sp, color = t.textPrimary)
                }
                PluginTextField(
                    value = portal,
                    onValueChange = { if (it.length <= 4096) portal = it },
                    label = "图书馆：所选门户的会话",
                    placeholder = "点击下方一键登录或粘贴门户 Cookie",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (webLogin?.available == true) {
                        PluginButton(
                            text = if (loginBusy) "等待登录…" else "一键弹窗登录图书馆",
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !loginBusy,
                            onClick = {
                                loginBusy = true
                                loginStatus = "正在打开图书馆独立登录窗…"
                                val currentGateway = gateway
                                dialogScope.launch {
                                    try {
                                        val res = withContext(Dispatchers.IO) {
                                            webLogin.login(buildLibraryLoginRequest(currentGateway))
                                        }
                                        when (res) {
                                            is DesktopWebLoginResult.Completed -> {
                                                portal = res.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                                                loginStatus = "已自动捕获图书馆会话，点击「应用」生效。"
                                            }
                                            DesktopWebLoginResult.Cancelled -> loginStatus = "已取消独立登录。"
                                            is DesktopWebLoginResult.Unavailable -> loginStatus = res.reason
                                            is DesktopWebLoginResult.Failed -> loginStatus = res.reason
                                        }
                                    } finally {
                                        loginBusy = false
                                    }
                                }
                            },
                        )
                    }
                    PluginButton(
                        text = "在浏览器打开图书馆门户",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !loginBusy,
                        onClick = { browse(libraryOrigin(gateway)) },
                    )
                }
                loginStatus?.let {
                    Text(it, fontSize = 12.sp, color = t.textSecondary)
                }
            }
        },
        confirmButton = {
            Row(modifier = Modifier.padding(end = 8.dp, bottom = 8.dp)) {
                PluginButton(
                    text = "应用",
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !loginBusy,
                    onClick = { onSave(QueryAccess(eas, portal, gateway, easWebCookie, easWebProxy)) },
                )
            }
        },
        dismissButton = {
            Row(
                modifier = Modifier.padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PluginButton(
                    text = "清除会话",
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !loginBusy,
                    onClick = { onSave(QueryAccess()) },
                )
                PluginButton(
                    text = "取消",
                    variant = PluginButtonVariant.GHOST,
                    enabled = !loginBusy,
                    onClick = onDismiss,
                )
            }
        },
    )
}

internal fun buildEasWebLoginRequest(proxy: Boolean): DesktopWebLoginRequest {
    val host = if (proxy) EAS_WEB_PROXY_HOST else EAS_WEB_HOST
    val blocked = setOf("login", "authserver", "/portal", "/authentication/require", "/trust", "caslogin", "/logout")
    return if (!proxy) {
        DesktopWebLoginRequest(
            title = "深圳教务 · 一键登录",
            entryUrl = "https://ids.hit.edu.cn/authserver/login?service=https%3A%2F%2F$EAS_WEB_HOST%2FcasLogin",
            targetHosts = setOf(EAS_WEB_HOST),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = blocked,
            cookieDomains = setOf(EAS_WEB_HOST),
            requiredCookieNames = emptySet(),
            allowedCookieNames = EAS_WEB_COOKIE_NAMES,
            requiredCookiePath = "/",
            requireSecureCookies = false,
            requiredCookieAnyOf = listOf(
                setOf("SESSION"),
                setOf("JSESSIONID", "route"),
                setOf("JSESSIONID"),
            ),
            allowHttpTargetLanding = true,
        )
    } else {
        DesktopWebLoginRequest(
            title = "深圳教务（校外代理）· 一键登录",
            entryUrl = "https://$host/authentication/main",
            targetHosts = setOf(host),
            targetPathPrefixes = emptySet(),
            blockedPathSubstrings = blocked,
            cookieDomains = setOf(host, "hitsz.edu.cn"),
            requiredCookieNames = setOf("SESSION"),
            allowedCookieNames = EAS_WEB_COOKIE_NAMES,
            requiredCookiePath = null,
            requireSecureCookies = false,
        )
    }
}

internal fun buildLibraryLoginRequest(gateway: Boolean): DesktopWebLoginRequest {
    val host = if (gateway) LIBRARY_GATEWAY else LIBRARY_HOST
    return DesktopWebLoginRequest(
        title = if (gateway) "图书馆（aTrust）· 一键登录" else "大学城图书馆 · 一键登录",
        entryUrl = "${libraryOrigin(gateway)}/space-reservation-fg/?locale=zh_CN",
        targetHosts = setOf(host),
        targetPathPrefixes = setOf("/space-reservation-fg"),
        blockedPathSubstrings = setOf("channelauth", "authserver", "/login"),
        cookieDomains = if (gateway) setOf(host, "hitsz.edu.cn") else setOf(host),
        requiredCookieNames = setOf("pima.space-reservation-fg.sid"),
        allowedCookieNames = if (gateway) emptySet() else setOf("pima.space-reservation-fg.sid"),
        requireSecureCookies = false,
    )
}

private fun browse(url: String) {
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url)) }
}
