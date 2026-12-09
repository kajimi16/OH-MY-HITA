package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.uikit.PluginAsyncProgressLine
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginBanner
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginSegmentedTabs
import com.stupidtree.hita.desktop.uikit.SegmentedTabItem
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
internal fun CampusPanel(
    backend: CampusBackend,
    today: LocalDate = LocalDate.now(campusZone),
    webLogin: DesktopWebLoginService? = null,
    sharedSessions: DesktopSharedSessionStore? = null,
) {
    val t = pluginUiTokens()
    var panel by remember { mutableStateOf(CampusTab.ROOM) }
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
    val errors = remember { mutableStateMapOf<CampusTab, String>() }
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
                val res = withContext(Dispatchers.IO) { backend.roomDetails(currentAccess, targetDate, target) }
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
                val result = withContext(Dispatchers.IO) { service.login(buildEasWebLoginRequest(proxy)) }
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
                    DesktopWebLoginResult.Cancelled -> detailErrorMsg = "已取消网页教务登录。"
                    is DesktopWebLoginResult.Unavailable -> detailErrorMsg = result.reason
                    is DesktopWebLoginResult.Failed -> detailErrorMsg = result.reason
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

    fun <T> refresh(tab: CampusTab, fetch: () -> T, receive: (T) -> Unit) {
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
                val result = withContext(Dispatchers.IO) { service.login(buildLibraryLoginRequest(gateway)) }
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
                    items = remember { CampusTab.entries.map { SegmentedTabItem(it, it.label) } },
                    selected = panel,
                    onSelect = { panel = it },
                )
                Text(text = "只读实时查询", fontSize = 11.sp, color = t.textMuted)
            }

            PluginAsyncProgressLine(busy = busy)
        }

        errors[panel]?.let { PluginBanner(text = it, tone = PluginBadgeTone.DANGER) }

        when (panel) {
            CampusTab.ROOM -> EmptyClassroomTab(
                buildings = buildings,
                building = building,
                date = date,
                today = today,
                first = first,
                last = last,
                keyword = keyword,
                roomFilter = roomFilter,
                busy = busy,
                result = building?.let { roomCache[RoomQuery(date, it)] },
                hasError = errors.containsKey(CampusTab.ROOM),
                onReadBuildings = {
                    val current = access
                    refresh(CampusTab.ROOM, { backend.buildings(current) }) { results ->
                        buildings = results
                        building = results.firstOrNull { it.id == building?.id } ?: results.firstOrNull()
                    }
                },
                onSelectBuilding = { building = it },
                onSelectDate = { date = it },
                onSelectFirst = { first = it; last = maxOf(first, last) },
                onSelectLast = { last = it },
                onKeywordChange = { if (it.length <= 60) keyword = it },
                onQueryRooms = {
                    val selected = building ?: return@EmptyClassroomTab
                    val key = RoomQuery(date, selected)
                    val current = access
                    refresh(CampusTab.ROOM, { backend.rooms(current, key.date, key.building) }) {
                        if (roomCache.size >= 20 && !roomCache.containsKey(key)) {
                            roomCache.minByOrNull { row -> row.value.checked }?.key?.let(roomCache::remove)
                        }
                        roomCache[key] = Sample(it)
                    }
                },
                onSelectFilter = { roomFilter = it },
                onInspectRoom = { room ->
                    inspectingRoom = room
                    loadRoomDetails(room)
                },
            )

            CampusTab.LIBRARY -> LibraryWallTab(
                busy = busy,
                webLoginAvailable = webLogin?.available == true,
                result = library,
                hasError = errors.containsKey(CampusTab.LIBRARY),
                onRefresh = {
                    val current = access
                    refresh(CampusTab.LIBRARY, { backend.library(current) }) { library = Sample(it) }
                },
                onQuickLogin = {
                    loginLibraryInPopup(access.gateway) {
                        val updated = access
                        refresh(CampusTab.LIBRARY, { backend.library(updated) }) { library = Sample(it) }
                    }
                },
            )

            CampusTab.PODS -> SilentPodTab(
                date = date,
                today = today,
                busy = busy,
                webLoginAvailable = webLogin?.available == true,
                result = podCache[date],
                hasError = errors.containsKey(CampusTab.PODS),
                onSelectDate = { date = it },
                onQuickLogin = {
                    val day = date
                    loginLibraryInPopup(access.gateway) {
                        val updated = access
                        refresh(CampusTab.PODS, { backend.pods(updated, day) }) { podCache[day] = Sample(it) }
                    }
                },
                onRefresh = {
                    val day = date
                    val current = access
                    refresh(CampusTab.PODS, { backend.pods(current, day) }) {
                        if (podCache.size >= 14 && !podCache.containsKey(day)) {
                            podCache.minByOrNull { row -> row.value.checked }?.key?.let(podCache::remove)
                        }
                        podCache[day] = Sample(it)
                    }
                },
            )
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
        RoomDetailDialog(
            room = targetRoom,
            date = date,
            detail = detailCache[date to targetRoom.id]?.data,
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
