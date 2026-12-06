package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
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
import java.util.Locale
import javax.swing.SwingUtilities

private enum class Panel(val label: String) { ROOM("空教室"), LIBRARY("图书馆"), PODS("静音舱") }
private data class Sample<T>(val data: T, val checked: Instant = Instant.now())
private data class RoomQuery(val date: LocalDate, val building: Building)
private data class PeriodPreset(val label: String, val first: Int, val last: Int)

private val campusZone = ZoneId.of("Asia/Shanghai")
private val updatedFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(campusZone)
private val datePillFormat = DateTimeFormatter.ofPattern("MM-dd EEE", Locale.SIMPLIFIED_CHINESE)
private val periodPresets = listOf(
    PeriodPreset("上午 1-4", 1, 4),
    PeriodPreset("下午 5-8", 5, 8),
    PeriodPreset("晚上 9-12", 9, 12),
    PeriodPreset("全天 1-12", 1, 12),
)

private data class CampusTokens(
    val isLight: Boolean,
    val cardBg: Color,
    val subtleSurface: Color,
    val border: Color,
    val borderStrong: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
)

@Composable
private fun rememberCampusTokens(): CampusTokens {
    val isLight = MaterialTheme.colors.isLight
    val onSurface = MaterialTheme.colors.onSurface
    return if (isLight) {
        CampusTokens(
            isLight = true,
            cardBg = Color(0xFFFFFFFF),
            subtleSurface = Color(0xFFF6F8FC),
            border = Color(0xFFE2E8F0),
            borderStrong = Color(0xFFCBD5E1),
            ink = onSurface,
            muted = onSurface.copy(alpha = 0.62f),
            accent = Color(0xFF0284C7),
            accentSoft = Color(0xFFE0F2FE),
            success = Color(0xFF059669),
            successSoft = Color(0xFFD1FAE5),
            warning = Color(0xFFD97706),
            warningSoft = Color(0xFFFEF3C7),
            danger = Color(0xFFDC2626),
            dangerSoft = Color(0xFFFEE2E2),
        )
    } else {
        CampusTokens(
            isLight = false,
            cardBg = Color(0xFF161D2C),
            subtleSurface = Color(0xFF1B2436),
            border = Color(0xFF283449),
            borderStrong = Color(0xFF36455F),
            ink = onSurface,
            muted = onSurface.copy(alpha = 0.65f),
            accent = Color(0xFF38BDF8),
            accentSoft = Color(0xFF0C4A6E).copy(alpha = 0.55f),
            success = Color(0xFF34D399),
            successSoft = Color(0xFF064E3B).copy(alpha = 0.55f),
            warning = Color(0xFFFBBF24),
            warningSoft = Color(0xFF78350F).copy(alpha = 0.55f),
            danger = Color(0xFFF87171),
            dangerSoft = Color(0xFF7F1D1D).copy(alpha = 0.55f),
        )
    }
}

@Composable
internal fun CampusPanel(
    backend: CampusBackend,
    today: LocalDate = LocalDate.now(campusZone),
    webLogin: DesktopWebLoginService? = null,
    sharedSessions: DesktopSharedSessionStore? = null,
) {
    val tokens = rememberCampusTokens()
    var panel by remember { mutableStateOf(Panel.ROOM) }
    var access by remember {
        val initialEas = sharedSessions?.get(DesktopSharedSessionScopes.HITSZ_EAS)?.accessToken.orEmpty()
        mutableStateOf(QueryAccess(eas = initialEas))
    }
    DisposableEffect(sharedSessions) {
        if (sharedSessions == null) {
            onDispose {}
        } else {
            val unsub = sharedSessions.addListener(DesktopSharedSessionScopes.HITSZ_EAS) { session ->
                val token = session?.accessToken.orEmpty()
                SwingUtilities.invokeLater {
                    if (token.isNotBlank()) {
                        access = QueryAccess(token, access.portal, access.gateway)
                    } else if (session == null && access.eas.isNotBlank()) {
                        access = QueryAccess("", access.portal, access.gateway)
                    }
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
    val roomCache = remember { mutableStateMapOf<RoomQuery, Sample<List<Room>>>() }
    var library by remember { mutableStateOf<Sample<Library>?>(null) }
    val podCache = remember { mutableStateMapOf<LocalDate, Sample<List<Pod>>>() }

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

    // 当教务共享会话已就绪且尚未拉取教学楼列表时自动预加载，减少额外点击。
    LaunchedEffect(access.eas) {
        if (access.eas.isNotBlank() && buildings.isEmpty() && !busy) {
            val current = access
            refresh(Panel.ROOM, { backend.buildings(current) }) { results ->
                buildings = results
                building = results.firstOrNull { it.id == building?.id } ?: results.firstOrNull()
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
                        access = QueryAccess(access.eas, header, gateway)
                        roomCache.clear()
                        podCache.clear()
                        library = null
                        errors.clear()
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

    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CampusWorkspaceHeader(
            selected = panel,
            onSelect = { panel = it },
            easConnected = access.eas.isNotBlank(),
            libraryConnected = access.portal.isNotBlank(),
            busy = busy,
            onOpenAccess = { showAccess = true },
            tokens = tokens,
        )

        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.5.dp).clip(CircleShape),
                color = tokens.accent,
                backgroundColor = tokens.accentSoft,
            )
        }

        errors[panel]?.let { message ->
            CampusErrorBanner(message = message, tokens = tokens)
        }

        when (panel) {
            Panel.ROOM -> {
                ClassroomWorkspace(
                    tokens = tokens,
                    busy = busy,
                    today = today,
                    date = date,
                    onDateChange = { date = it },
                    buildings = buildings,
                    selectedBuilding = building,
                    onSelectBuilding = { building = it },
                    first = first,
                    last = last,
                    onFirstChange = { newFirst ->
                        first = newFirst
                        last = maxOf(first, last)
                    },
                    onLastChange = { last = it },
                    onApplyPreset = { preset ->
                        first = preset.first
                        last = preset.last
                    },
                    keyword = keyword,
                    onKeywordChange = { if (it.length <= 60) keyword = it },
                    onLoadBuildings = {
                        val current = access
                        refresh(Panel.ROOM, { backend.buildings(current) }) { results ->
                            buildings = results
                            building = results.firstOrNull { it.id == building?.id } ?: results.firstOrNull()
                        }
                    },
                    onQueryRooms = {
                        val selected = building ?: return@ClassroomWorkspace
                        val key = RoomQuery(date, selected)
                        val current = access
                        refresh(Panel.ROOM, { backend.rooms(current, key.date, key.building) }) {
                            if (roomCache.size >= 20 && !roomCache.containsKey(key)) {
                                roomCache.minByOrNull { row -> row.value.checked }?.key?.let(roomCache::remove)
                            }
                            roomCache[key] = Sample(it)
                        }
                    },
                    result = building?.let { roomCache[RoomQuery(date, it)] },
                    stale = errors.containsKey(Panel.ROOM),
                )
            }

            Panel.LIBRARY -> {
                LibraryWorkspace(
                    tokens = tokens,
                    busy = busy,
                    library = library,
                    stale = errors.containsKey(Panel.LIBRARY),
                    canPopupLogin = webLogin?.available == true,
                    onRefresh = {
                        val current = access
                        refresh(Panel.LIBRARY, { backend.library(current) }) { library = Sample(it) }
                    },
                    onPopupLogin = {
                        loginLibraryInPopup(access.gateway) {
                            val updated = access
                            refresh(Panel.LIBRARY, { backend.library(updated) }) { library = Sample(it) }
                        }
                    },
                )
            }

            Panel.PODS -> {
                PodsWorkspace(
                    tokens = tokens,
                    busy = busy,
                    today = today,
                    date = date,
                    onDateChange = { date = it },
                    result = podCache[date],
                    stale = errors.containsKey(Panel.PODS),
                    canPopupLogin = webLogin?.available == true,
                    onRefresh = {
                        val day = date
                        val current = access
                        refresh(Panel.PODS, { backend.pods(current, day) }) {
                            if (podCache.size >= 14 && !podCache.containsKey(day)) {
                                podCache.minByOrNull { row -> row.value.checked }?.key?.let(podCache::remove)
                            }
                            podCache[day] = Sample(it)
                        }
                    },
                    onPopupLogin = {
                        val day = date
                        loginLibraryInPopup(access.gateway) {
                            val updated = access
                            refresh(Panel.PODS, { backend.pods(updated, day) }) {
                                podCache[day] = Sample(it)
                            }
                        }
                    },
                )
            }
        }
    }

    if (showAccess) {
        AccessDialog(
            tokens = tokens,
            value = access,
            webLogin = webLogin,
            onDismiss = { showAccess = false },
            onSave = {
                access = it
                buildings = emptyList()
                building = null
                roomCache.clear()
                podCache.clear()
                library = null
                errors.clear()
                showAccess = false
            },
        )
    }
}

@Composable
private fun CampusWorkspaceHeader(
    selected: Panel,
    onSelect: (Panel) -> Unit,
    easConnected: Boolean,
    libraryConnected: Boolean,
    busy: Boolean,
    onOpenAccess: () -> Unit,
    tokens: CampusTokens,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(tokens.subtleSurface)
                .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Panel.entries.forEach { tab ->
                val isSelected = selected == tab
                val bg = if (isSelected) tokens.cardBg else Color.Transparent
                val tabModifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .then(
                        if (isSelected) Modifier.border(1.dp, tokens.border, RoundedCornerShape(8.dp))
                        else Modifier,
                    )
                    .clickable(enabled = !busy || !isSelected) { onSelect(tab) }
                    .padding(horizontal = 16.dp, vertical = 7.dp)
                Box(modifier = tabModifier, contentAlignment = Alignment.Center) {
                    Text(
                        text = tab.label,
                        color = if (isSelected) tokens.accent else tokens.muted,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ConnectionStatusPill(
                label = if (easConnected) "教务已连接" else "教务未连接",
                connected = easConnected,
                tokens = tokens,
            )
            ConnectionStatusPill(
                label = if (libraryConnected) "图书馆已连接" else "图书馆未连接",
                connected = libraryConnected,
                tokens = tokens,
            )
            CampusSecondaryButton(
                label = "连接设置",
                enabled = !busy,
                tokens = tokens,
                onClick = onOpenAccess,
            )
        }
    }
}

@Composable
private fun ConnectionStatusPill(label: String, connected: Boolean, tokens: CampusTokens) {
    val dotColor = if (connected) tokens.success else tokens.muted.copy(alpha = 0.55f)
    val bgColor = if (connected) tokens.successSoft.copy(alpha = 0.72f) else tokens.subtleSurface
    val borderColor = if (connected) tokens.success.copy(alpha = 0.30f) else tokens.border
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        Text(
            text = label,
            color = if (connected) tokens.success else tokens.muted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun CampusErrorBanner(message: String, tokens: CampusTokens) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tokens.dangerSoft)
            .border(1.dp, tokens.danger.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(tokens.danger))
        Text(
            text = message,
            color = tokens.danger,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ClassroomWorkspace(
    tokens: CampusTokens,
    busy: Boolean,
    today: LocalDate,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    buildings: List<Building>,
    selectedBuilding: Building?,
    onSelectBuilding: (Building) -> Unit,
    first: Int,
    last: Int,
    onFirstChange: (Int) -> Unit,
    onLastChange: (Int) -> Unit,
    onApplyPreset: (PeriodPreset) -> Unit,
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onLoadBuildings: () -> Unit,
    onQueryRooms: () -> Unit,
    result: Sample<List<Room>>?,
    stale: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 统一筛选控制卡：首行选教学楼与日期，次行选节次、快捷预设、名称搜索与查询按钮
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.cardBg)
                .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CampusSecondaryButton(
                    label = "读取教学楼",
                    enabled = !busy,
                    tokens = tokens,
                    onClick = onLoadBuildings,
                )
                CampusDropdownPill(
                    title = selectedBuilding?.name ?: "选择教学楼",
                    items = buildings,
                    label = Building::name,
                    enabled = !busy,
                    tokens = tokens,
                    highlighted = selectedBuilding != null,
                    choose = onSelectBuilding,
                )
                Spacer(Modifier.width(4.dp))
                DateStepperBar(
                    date = date,
                    today = today,
                    enabled = !busy,
                    tokens = tokens,
                    select = onDateChange,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CampusDropdownPill(
                    title = "第 $first 节起",
                    items = (1..12).toList(),
                    label = { "第 $it 节" },
                    enabled = !busy,
                    tokens = tokens,
                    highlighted = true,
                    choose = onFirstChange,
                )
                Text("—", color = tokens.muted, fontSize = 12.sp)
                CampusDropdownPill(
                    title = "至第 $last 节",
                    items = (first..12).toList(),
                    label = { "第 $it 节" },
                    enabled = !busy,
                    tokens = tokens,
                    highlighted = true,
                    choose = onLastChange,
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    periodPresets.forEach { preset ->
                        val active = first == preset.first && last == preset.last
                        CampusChip(
                            label = preset.label,
                            selected = active,
                            enabled = !busy,
                            tokens = tokens,
                            onClick = { onApplyPreset(preset) },
                        )
                    }
                }

                CompactSearchField(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    placeholder = "按教室名称筛选",
                    tokens = tokens,
                    modifier = Modifier.weight(1f).widthIn(min = 140.dp),
                )

                CampusPrimaryButton(
                    label = "查询空教室",
                    enabled = !busy && selectedBuilding != null,
                    tokens = tokens,
                    onClick = onQueryRooms,
                )
            }
        }

        if (result == null) {
            GuidedEmptyCard(
                tokens = tokens,
                title = "空教室实时查询",
                subtitle = "先读取教学楼，再选星期与节次查询。",
                steps = listOf("1. 读取教学楼", "2. 选择日期与节次", "3. 点击查询空教室"),
            )
        } else {
            val shown = availableRooms(result.data, first, last, keyword)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (shown.isEmpty()) "所选条件下没有已确认空闲的教室。" else "找到 ${shown.size} 间教室",
                        color = tokens.ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    selectedBuilding?.let { b ->
                        SurfacePill(
                            text = "${b.name} · 第 $first–$last 节",
                            bg = tokens.accentSoft,
                            fg = tokens.accent,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SlotLegend(tokens = tokens)
                    Timestamp(sample = result, stale = stale, tokens = tokens)
                }
            }

            if (shown.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.cardBg)
                        .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
                        .padding(vertical = 36.dp, horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "可尝试缩短连续节次范围、清除教室名称关键词，或切换至其他教学楼与日期。",
                        color = tokens.muted,
                        fontSize = 13.sp,
                    )
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val columns = when {
                        maxWidth >= 900.dp -> 3
                        maxWidth >= 560.dp -> 2
                        else -> 1
                    }
                    val rows = remember(shown, columns) { shown.chunked(columns) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 8.dp),
                    ) {
                        items(rows, key = { row -> row.joinToString("|") { it.name } }) { rowRooms ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowRooms.forEach { room ->
                                    ClassroomGridCard(
                                        room = room,
                                        selectedRange = first..last,
                                        tokens = tokens,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columns - rowRooms.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassroomGridCard(
    room: Room,
    selectedRange: IntRange,
    tokens: CampusTokens,
    modifier: Modifier = Modifier,
) {
    val freeCount = room.free.size
    val allDayFree = freeCount == 12
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.cardBg)
            .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = room.name,
                color = tokens.ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SurfacePill(
                text = if (allDayFree) "全天空闲" else "$freeCount/12 节空闲",
                bg = if (allDayFree) tokens.successSoft else tokens.accentSoft,
                fg = if (allDayFree) tokens.success else tokens.accent,
            )
        }

        // 12 节次可视化矩阵：所选可用（天蓝实心）、其余空闲（翠绿浅底）、占用（浅灰底）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for (period in 1..12) {
                val isFree = period in room.free
                val inSelected = period in selectedRange
                val cellBg = when {
                    isFree && inSelected -> tokens.accent
                    isFree -> tokens.successSoft
                    else -> tokens.subtleSurface
                }
                val cellBorder = when {
                    isFree && inSelected -> tokens.accent
                    isFree -> tokens.success.copy(alpha = 0.35f)
                    else -> tokens.border
                }
                val textColor = when {
                    isFree && inSelected -> Color.White
                    isFree -> tokens.success
                    else -> tokens.muted.copy(alpha = 0.55f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(cellBg)
                        .border(1.dp, cellBorder, RoundedCornerShape(5.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = period.toString(),
                        color = textColor,
                        fontSize = 11.sp,
                        fontWeight = if (isFree && inSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }

        Text(
            text = "可用节次：${formatPeriodRanges(room.free)}",
            color = tokens.muted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SlotLegend(tokens: CampusTokens) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendDot(color = tokens.accent, label = "所选可用", tokens = tokens)
        LegendDot(color = tokens.success, label = "其余空闲", tokens = tokens)
        LegendDot(color = tokens.borderStrong, label = "占用", tokens = tokens)
    }
}

@Composable
private fun LegendDot(color: Color, label: String, tokens: CampusTokens) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Text(label, color = tokens.muted, fontSize = 11.5.sp)
    }
}

@Composable
private fun LibraryWorkspace(
    tokens: CampusTokens,
    busy: Boolean,
    library: Sample<Library>?,
    stale: Boolean,
    canPopupLogin: Boolean,
    onRefresh: () -> Unit,
    onPopupLogin: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.cardBg)
                .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "大学城图书馆 · 智慧墙实时状态",
                    color = tokens.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (library != null) {
                    Timestamp(sample = library, stale = stale, tokens = tokens)
                } else {
                    Text(
                        text = "只读获取在馆人次与智慧墙席位余量",
                        color = tokens.muted,
                        fontSize = 12.sp,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canPopupLogin) {
                    CampusSecondaryButton(
                        label = "一键弹窗登录图书馆",
                        enabled = !busy,
                        tokens = tokens,
                        onClick = onPopupLogin,
                    )
                }
                CampusPrimaryButton(
                    label = "刷新图书馆",
                    enabled = !busy,
                    tokens = tokens,
                    onClick = onRefresh,
                )
            }
        }

        if (library == null) {
            GuidedEmptyCard(
                tokens = tokens,
                title = "尚未读取图书馆智慧墙数据",
                subtitle = "点击刷新读取智慧墙；如提示需要登录，可一键弹窗登录或在连接设置更新会话。",
                steps = listOf("支持校内直连 / aTrust 代理", "仅读取公开及本人已登录态页面数据"),
            )
        } else {
            val data = library.data
            val totalSeats = (data.occupied + data.available).coerceAtLeast(1)
            val occupiedRatio = (data.occupied.toFloat() / totalSeats.toFloat()).coerceIn(0f, 1f)
            val occupancyPct = ((occupiedRatio * 100f).toInt()).coerceIn(0, 100)

            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // KPI 卡 1：图书馆在馆人数
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.cardBg)
                        .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "图书馆在馆人数",
                                color = tokens.ink,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            SurfacePill(
                                text = "今日累计 ${data.visitedToday} 人次",
                                bg = tokens.accentSoft,
                                fg = tokens.accent,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = data.inLibrary.toString(),
                                color = tokens.accent,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "人当前在馆",
                                color = tokens.muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "当前 ${data.inLibrary} 人 · 今日到馆 ${data.visitedToday} 人次",
                        color = tokens.muted,
                        fontSize = 13.sp,
                    )
                }

                // KPI 卡 2：智慧墙座位 / 静音舱占用
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.cardBg)
                        .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "智慧墙座位 / 静音舱占用",
                                color = tokens.ink,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            SurfacePill(
                                text = "占用率 $occupancyPct%",
                                bg = if (occupancyPct >= 85) tokens.warningSoft else tokens.successSoft,
                                fg = if (occupancyPct >= 85) tokens.warning else tokens.success,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = data.available.toString(),
                                color = tokens.success,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "个当前可用",
                                color = tokens.muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(CircleShape)
                                .background(tokens.successSoft),
                        ) {
                            if (occupiedRatio > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(occupiedRatio)
                                        .background(if (occupancyPct >= 85) tokens.warning else tokens.accent),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "已占用 ${data.occupied} · 可用 ${data.available}",
                        color = tokens.muted,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun PodsWorkspace(
    tokens: CampusTokens,
    busy: Boolean,
    today: LocalDate,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    result: Sample<List<Pod>>?,
    stale: Boolean,
    canPopupLogin: Boolean,
    onRefresh: () -> Unit,
    onPopupLogin: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.cardBg)
                .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DateStepperBar(
                date = date,
                today = today,
                enabled = !busy,
                tokens = tokens,
                select = onDateChange,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canPopupLogin) {
                    CampusSecondaryButton(
                        label = "一键弹窗登录图书馆",
                        enabled = !busy,
                        tokens = tokens,
                        onClick = onPopupLogin,
                    )
                }
                CampusPrimaryButton(
                    label = "刷新静音舱",
                    enabled = !busy,
                    tokens = tokens,
                    onClick = onRefresh,
                )
            }
        }

        if (result == null) {
            GuidedEmptyCard(
                tokens = tokens,
                title = "静音舱可用时段查询",
                subtitle = "需登录图书馆门户；可点击「一键弹窗登录图书馆」自动获取会话。仅支持查询，不支持预约。",
                steps = listOf("覆盖 08:00 – 22:00 开放时段", "支持未来一周日期切换对比"),
            )
        } else {
            val pods = result.data
            val availableCount = pods.count { it.windows.isNotEmpty() }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (pods.isEmpty()) "当天没有可显示的静音舱。" else "时段以馆方实际开放情况为准。",
                        color = tokens.ink,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (pods.isNotEmpty()) {
                        SurfacePill(
                            text = "共 ${pods.size} 间 · $availableCount 间当前可约",
                            bg = if (availableCount > 0) tokens.successSoft else tokens.subtleSurface,
                            fg = if (availableCount > 0) tokens.success else tokens.muted,
                        )
                    }
                }
                Timestamp(sample = result, stale = stale, tokens = tokens)
            }

            if (pods.isNotEmpty()) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val columns = if (maxWidth >= 660.dp) 2 else 1
                    val rows = remember(pods, columns) { pods.chunked(columns) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 8.dp),
                    ) {
                        items(rows, key = { row -> row.joinToString("|") { it.id.toString() } }) { rowPods ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowPods.forEach { pod ->
                                    PodGridCard(
                                        pod = pod,
                                        tokens = tokens,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columns - rowPods.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PodGridCard(
    pod: Pod,
    tokens: CampusTokens,
    modifier: Modifier = Modifier,
) {
    val hasOpen = pod.windows.isNotEmpty()
    val headerTitle = listOf(pod.area, pod.name).filter(String::isNotBlank).joinToString(" · ")
    val windowText = pod.windows.joinToString("　").ifEmpty { "没有已确认的空闲时段" }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.cardBg)
            .border(1.dp, tokens.border, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headerTitle,
                color = tokens.ink,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            SurfacePill(
                text = if (hasOpen) "${pod.windows.size} 个可用时段" else "暂无空闲",
                bg = if (hasOpen) tokens.successSoft else tokens.subtleSurface,
                fg = if (hasOpen) tokens.success else tokens.muted,
            )
        }

        PodTimelineBar(windows = pod.windows, tokens = tokens)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(if (hasOpen) tokens.successSoft.copy(alpha = 0.55f) else tokens.subtleSurface)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Text(
                text = windowText,
                color = if (hasOpen) tokens.success else tokens.muted,
                fontSize = 12.5.sp,
                fontWeight = if (hasOpen) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun PodTimelineBar(windows: List<String>, tokens: CampusTokens) {
    val parsedRanges = remember(windows) {
        windows.mapNotNull { slot ->
            val parts = slot.split("-")
            if (parts.size != 2) return@mapNotNull null
            val start = parseMinutes(parts[0]) ?: return@mapNotNull null
            val end = parseMinutes(parts[1]) ?: return@mapNotNull null
            start to end
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (hour in 8..21) {
                val hStart = hour * 60
                val hEnd = (hour + 1) * 60
                val open = parsedRanges.any { (s, e) -> s < hEnd && e > hStart }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (open) tokens.success else tokens.subtleSurface)
                        .border(
                            0.5.dp,
                            if (open) tokens.success.copy(alpha = 0.5f) else tokens.border,
                            RoundedCornerShape(2.dp),
                        ),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("08:00", "12:00", "16:00", "22:00").forEach { mark ->
                Text(mark, color = tokens.muted.copy(alpha = 0.72f), fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun GuidedEmptyCard(
    tokens: CampusTokens,
    title: String,
    subtitle: String,
    steps: List<String>,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.cardBg)
            .border(1.dp, tokens.border, RoundedCornerShape(14.dp))
            .padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = tokens.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
            text = subtitle,
            color = tokens.muted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            steps.forEach { step ->
                SurfacePill(text = step, bg = tokens.subtleSurface, fg = tokens.muted)
            }
        }
    }
}

@Composable
private fun <T> CampusDropdownPill(
    title: String,
    items: List<T>,
    label: (T) -> String,
    enabled: Boolean,
    tokens: CampusTokens,
    highlighted: Boolean = false,
    choose: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val active = enabled && items.isNotEmpty()
    Box {
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (highlighted && active) tokens.accentSoft.copy(alpha = 0.55f) else tokens.subtleSurface)
                .border(
                    1.dp,
                    if (highlighted && active) tokens.accent.copy(alpha = 0.35f) else tokens.border,
                    RoundedCornerShape(8.dp),
                )
                .clickable(enabled = active) { expanded = true }
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = when {
                    !active -> tokens.muted.copy(alpha = 0.5f)
                    highlighted -> tokens.accent
                    else -> tokens.ink
                },
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "▾",
                color = if (active) tokens.muted else tokens.muted.copy(alpha = 0.4f),
                fontSize = 11.sp,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 360.dp),
        ) {
            items.forEach { item ->
                DropdownMenuItem(onClick = { expanded = false; choose(item) }) {
                    Text(label(item), fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun DateStepperBar(
    date: LocalDate,
    today: LocalDate,
    enabled: Boolean,
    tokens: CampusTokens,
    select: (LocalDate) -> Unit,
) {
    val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
    val days = List(7) { monday.plusDays(it.toLong()) }
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(tokens.subtleSurface)
            .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperTextButton("上周", enabled = enabled, tokens = tokens) { select(date.minusWeeks(1)) }
        CampusDropdownPill(
            title = date.format(datePillFormat),
            items = days,
            label = { it.format(datePillFormat) },
            enabled = enabled,
            tokens = tokens,
            highlighted = date != today,
            choose = select,
        )
        StepperTextButton("下周", enabled = enabled, tokens = tokens) { select(date.plusWeeks(1)) }
        StepperTextButton("今天", enabled = enabled && date != today, tokens = tokens) { select(today) }
    }
}

@Composable
private fun StepperTextButton(
    label: String,
    enabled: Boolean,
    tokens: CampusTokens,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) tokens.accent else tokens.muted.copy(alpha = 0.45f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun CompactSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    tokens: CampusTokens,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(tokens.subtleSurface)
            .border(1.dp, if (value.isNotEmpty()) tokens.accent else tokens.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = tokens.muted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = tokens.ink, fontSize = 12.5.sp),
                cursorBrush = SolidColor(tokens.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = "✕",
                color = tokens.muted,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onValueChange("") }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CampusPrimaryButton(
    label: String,
    enabled: Boolean,
    tokens: CampusTokens,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) tokens.accent else tokens.subtleSurface)
            .then(
                if (enabled) Modifier else Modifier.border(1.dp, tokens.border, RoundedCornerShape(8.dp)),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) Color.White else tokens.muted.copy(alpha = 0.5f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun CampusSecondaryButton(
    label: String,
    enabled: Boolean,
    tokens: CampusTokens,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(tokens.cardBg)
            .border(1.dp, if (enabled) tokens.borderStrong else tokens.border, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) tokens.ink else tokens.muted.copy(alpha = 0.5f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun CampusChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    tokens: CampusTokens,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(if (selected) tokens.accentSoft else tokens.subtleSurface)
            .border(
                1.dp,
                if (selected) tokens.accent.copy(alpha = 0.4f) else tokens.border,
                CircleShape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) tokens.accent else tokens.muted,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SurfacePill(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun Timestamp(sample: Sample<*>, stale: Boolean, tokens: CampusTokens) {
    Text(
        text = (if (stale) "刷新失败，显示上次结果 · " else "") + "更新于 ${updatedFormat.format(sample.checked)}（北京时间）",
        color = if (stale) tokens.warning else tokens.muted,
        fontSize = 11.5.sp,
    )
}

@Composable
private fun AccessDialog(
    tokens: CampusTokens,
    value: QueryAccess,
    webLogin: DesktopWebLoginService? = null,
    onDismiss: () -> Unit,
    onSave: (QueryAccess) -> Unit,
) {
    // 不使用 rememberSaveable、宿主配置或日志。会话只在打开本面板期间保留。
    var eas by remember { mutableStateOf(value.eas) }
    var portal by remember { mutableStateOf(value.portal) }
    var gateway by remember { mutableStateOf(value.gateway) }
    var loginBusy by remember { mutableStateOf(false) }
    var loginStatus by remember { mutableStateOf<String?>(null) }
    val dialogScope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("连接校园服务", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "管理教务系统与图书馆门户的临时访问会话",
                    color = tokens.muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 420.dp, max = 500.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.accentSoft.copy(alpha = 0.55f))
                        .border(1.dp, tokens.accent.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = "仅使用你已授权的会话；输入仅保留在当前面板内存中，不会写入磁盘。",
                        color = tokens.accent,
                        fontSize = 12.sp,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tokens.subtleSurface)
                        .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("空教室 · 深圳教务系统", color = tokens.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = eas,
                        onValueChange = { if (it.length <= 4096) eas = it },
                        label = { Text("空教室：教务应用会话") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tokens.subtleSurface)
                        .border(1.dp, tokens.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("图书馆 & 静音舱 · 大学城图书馆", color = tokens.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = gateway, onCheckedChange = { gateway = it; portal = ""; loginStatus = null })
                        Text("使用学校 aTrust 图书馆入口", fontSize = 13.sp)
                    }
                    OutlinedTextField(
                        value = portal,
                        onValueChange = { if (it.length <= 4096) portal = it },
                        label = { Text("图书馆：所选门户的会话") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (webLogin?.available == true) {
                            Button(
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
                            ) { Text(if (loginBusy) "等待登录…" else "一键弹窗登录图书馆") }
                        }
                        TextButton(enabled = !loginBusy, onClick = { browse(libraryOrigin(gateway)) }) {
                            Text("在浏览器打开图书馆门户")
                        }
                    }
                    loginStatus?.let {
                        Text(it, color = tokens.accent, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = !loginBusy, onClick = { onSave(QueryAccess(eas, portal, gateway)) }) { Text("应用") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(enabled = !loginBusy, onClick = { onSave(QueryAccess()) }) { Text("清除会话") }
                TextButton(enabled = !loginBusy, onClick = onDismiss) { Text("取消") }
            }
        },
    )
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

private fun formatPeriodRanges(free: Set<Int>): String {
    if (free.isEmpty()) return "无"
    val sorted = free.sorted()
    val ranges = mutableListOf<String>()
    var start = sorted.first()
    var prev = start
    for (i in 1 until sorted.size) {
        val current = sorted[i]
        if (current == prev + 1) {
            prev = current
        } else {
            ranges += if (start == prev) "$start" else "$start–$prev"
            start = current
            prev = current
        }
    }
    ranges += if (start == prev) "$start" else "$start–$prev"
    return ranges.joinToString("、")
}

private fun parseMinutes(hhmm: String): Int? {
    val parts = hhmm.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return h * 60 + m
}

private fun browse(url: String) {
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url)) }
}
