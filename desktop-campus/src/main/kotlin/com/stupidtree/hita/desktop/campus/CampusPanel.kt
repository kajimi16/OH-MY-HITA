package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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

@Composable
internal fun CampusPanel(
    backend: CampusBackend,
    today: LocalDate = LocalDate.now(campusZone),
    webLogin: DesktopWebLoginService? = null,
    sharedSessions: DesktopSharedSessionStore? = null,
) {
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
                javax.swing.SwingUtilities.invokeLater {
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

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("校园服务", style = MaterialTheme.typography.h5)
                Text("深圳校区 / 大学城图书馆 · 只读查询", style = MaterialTheme.typography.caption)
            }
            OutlinedButton(enabled = !busy, onClick = { showAccess = true }) { Text("连接设置") }
        }
        TabRow(panel.ordinal) {
            Panel.entries.forEach { tab ->
                Tab(panel == tab, { panel = tab }, text = { Text(tab.label) })
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        errors[panel]?.let { Text(it, color = MaterialTheme.colors.error) }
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
        when (panel) {
            Panel.ROOM -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(enabled = !busy, onClick = {
                        val current = access
                        refresh(Panel.ROOM, { backend.buildings(current) }) { results ->
                            buildings = results
                            building = results.firstOrNull { it.id == building?.id } ?: results.firstOrNull()
                        }
                    }) { Text("读取教学楼") }
                    Choice(building?.name ?: "选择教学楼", buildings, Building::name, !busy) { building = it }
                    DatePicker(date, today, !busy) { date = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Choice("第 $first 节起", (1..12).toList(), { "第 $it 节" }, !busy) {
                        first = it
                        last = maxOf(first, last)
                    }
                    Choice("至第 $last 节", (first..12).toList(), { "第 $it 节" }, !busy) { last = it }
                    Button(enabled = !busy && building != null, onClick = {
                        val key = RoomQuery(date, building ?: return@Button)
                        val current = access
                        refresh(Panel.ROOM, { backend.rooms(current, key.date, key.building) }) {
                            if (roomCache.size >= 20 && !roomCache.containsKey(key)) {
                                roomCache.minByOrNull { row -> row.value.checked }?.key?.let(roomCache::remove)
                            }
                            roomCache[key] = Sample(it)
                        }
                    }) { Text("查询空教室") }
                }
                OutlinedTextField(
                    keyword, { if (it.length <= 60) keyword = it }, Modifier.fillMaxWidth(),
                    label = { Text("按教室名称筛选") }, singleLine = true,
                )
                val result = building?.let { roomCache[RoomQuery(date, it)] }
                if (result == null) Text("先读取教学楼，再选星期与节次查询。")
                else {
                    val shown = availableRooms(result.data, first, last, keyword)
                    Timestamp(result, errors.containsKey(Panel.ROOM))
                    Text(if (shown.isEmpty()) "所选条件下没有已确认空闲的教室。" else "找到 ${shown.size} 间教室")
                    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(shown, key = Room::name) { room ->
                            CampusCard(room.name, "可用节次：${room.free.sorted().joinToString("、")}")
                        }
                    }
                }
            }
            Panel.LIBRARY -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !busy, onClick = {
                        val current = access
                        refresh(Panel.LIBRARY, { backend.library(current) }) { library = Sample(it) }
                    }) { Text("刷新图书馆") }
                    if (webLogin?.available == true) {
                        OutlinedButton(enabled = !busy, onClick = {
                            loginLibraryInPopup(access.gateway) {
                                val updated = access
                                refresh(Panel.LIBRARY, { backend.library(updated) }) { library = Sample(it) }
                            }
                        }) { Text("一键弹窗登录图书馆") }
                    }
                }
                val result = library
                if (result == null) Text("点击刷新读取智慧墙；如提示需要登录，可一键弹窗登录或在连接设置更新会话。")
                else {
                    Timestamp(result, errors.containsKey(Panel.LIBRARY))
                    CampusCard("图书馆在馆人数", "当前 ${result.data.inLibrary} 人 · 今日到馆 ${result.data.visitedToday} 人次")
                    CampusCard("智慧墙座位 / 静音舱占用", "已占用 ${result.data.occupied} · 可用 ${result.data.available}")
                }
            }
            Panel.PODS -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DatePicker(date, today, !busy) { date = it }
                    Button(enabled = !busy, onClick = {
                        val day = date
                        val current = access
                        refresh(Panel.PODS, { backend.pods(current, day) }) {
                            if (podCache.size >= 14 && !podCache.containsKey(day)) {
                                podCache.minByOrNull { row -> row.value.checked }?.key?.let(podCache::remove)
                            }
                            podCache[day] = Sample(it)
                        }
                    }) { Text("刷新静音舱") }
                    if (webLogin?.available == true) {
                        OutlinedButton(enabled = !busy, onClick = {
                            val day = date
                            loginLibraryInPopup(access.gateway) {
                                val updated = access
                                refresh(Panel.PODS, { backend.pods(updated, day) }) {
                                    podCache[day] = Sample(it)
                                }
                            }
                        }) { Text("一键弹窗登录图书馆") }
                    }
                }
                val result = podCache[date]
                if (result == null) Text("需登录图书馆门户；可点击「一键弹窗登录图书馆」自动获取会话。仅支持查询，不支持预约。")
                else {
                    Timestamp(result, errors.containsKey(Panel.PODS))
                    Text(if (result.data.isEmpty()) "当天没有可显示的静音舱。" else "时段以馆方实际开放情况为准。")
                    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(result.data, key = Pod::id) { pod ->
                            CampusCard(
                                listOf(pod.area, pod.name).filter(String::isNotBlank).joinToString(" · "),
                                pod.windows.joinToString("　").ifEmpty { "没有已确认的空闲时段" },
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
                roomCache.clear(); podCache.clear(); library = null; errors.clear()
                showAccess = false
            },
        )
    }
}

@Composable
private fun <T> Choice(title: String, items: List<T>, label: (T) -> String, enabled: Boolean, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled && items.isNotEmpty()) { Text(title) }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            items.forEach { item ->
                DropdownMenuItem(onClick = { expanded = false; choose(item) }) { Text(label(item)) }
            }
        }
    }
}

@Composable
private fun DatePicker(date: LocalDate, today: LocalDate, enabled: Boolean, select: (LocalDate) -> Unit) {
    val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
    val days = List(7) { monday.plusDays(it.toLong()) }
    val format = DateTimeFormatter.ofPattern("MM-dd EEE", java.util.Locale.SIMPLIFIED_CHINESE)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = enabled, onClick = { select(date.minusWeeks(1)) }) { Text("上周") }
        Choice(date.format(format), days, { it.format(format) }, enabled, select)
        TextButton(enabled = enabled, onClick = { select(date.plusWeeks(1)) }) { Text("下周") }
        TextButton(enabled = enabled && date != today, onClick = { select(today) }) { Text("今天") }
    }
}

@Composable
private fun CampusCard(title: String, detail: String) {
    Card(Modifier.fillMaxWidth(), elevation = 1.dp) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.subtitle1)
            Text(detail, style = MaterialTheme.typography.body2)
        }
    }
}

@Composable
private fun Timestamp(sample: Sample<*>, stale: Boolean) {
    Text(
        (if (stale) "刷新失败，显示上次结果 · " else "") + "更新于 ${updatedFormat.format(sample.checked)}（北京时间）",
        style = MaterialTheme.typography.caption,
    )
}

@Composable
private fun AccessDialog(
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
        title = { Text("连接校园服务") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("只使用你已授权的会话。输入仅留在本面板内存，不写入磁盘。")
                OutlinedTextField(
                    eas, { if (it.length <= 4096) eas = it }, label = { Text("空教室：教务应用会话") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(gateway, { gateway = it; portal = ""; loginStatus = null })
                    Text("使用学校 aTrust 图书馆入口")
                }
                OutlinedTextField(
                    portal, { if (it.length <= 4096) portal = it }, label = { Text("图书馆：所选门户的会话") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                loginStatus?.let { Text(it, style = MaterialTheme.typography.caption) }
            }
        },
        confirmButton = {
            TextButton(enabled = !loginBusy, onClick = { onSave(QueryAccess(eas, portal, gateway)) }) { Text("应用") }
        },
        dismissButton = {
            Row {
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

private fun browse(url: String) {
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url)) }
}
