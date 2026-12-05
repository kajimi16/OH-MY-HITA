package com.stupidtree.hitax.shell

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentContainerView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.HazeState
import androidx.compose.runtime.staticCompositionLocalOf
import com.stupidtree.hitax.shell.style.AppleGlassPanel
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.livedata.observeAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.text.style.TextOverflow
import com.stupidtree.hita.api.FeedbackEvent
import com.stupidtree.hita.api.FeedbackService
import com.stupidtree.hita.api.HapticType
import com.stupidtree.hita.api.MotionController
import com.stupidtree.hita.api.MotionEasing
import com.stupidtree.hita.api.MotionTokens
import com.stupidtree.hita.api.TimetableService
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.plugin.EasContracts
import com.stupidtree.hitax.campus.CampusCatalog
import com.stupidtree.hitax.R
import com.stupidtree.hitax.data.model.timetable.EventItem
import com.stupidtree.hitax.shell.homework.HomeworkRepository
import com.stupidtree.hitax.shell.homework.HomeworkScreen
import com.stupidtree.hitax.agent.AgentChatViewModel
import com.stupidtree.hitax.shell.agent.AgentChatScreen
import com.stupidtree.hitax.shell.homework.HomeworkViewModel
import com.stupidtree.hitax.shell.news.ShellNewsPage
import com.stupidtree.hitax.shell.style.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 独立 Preset Shell 入口：不经过 MainActivity 的固定四页壳。
 * 当前里程碑：五 tab 导航 + 真实今日课程页（数据来自 TimetableService）。
 */
class PresetShellActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SHELL_ID = "shellId"
    }

    private var redirectedBack = false
    private var resumeRevision by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        if (redirectedBack || isFinishing) return
        resumeRevision++
        val shell = com.stupidtree.hitax.market.PresetStateStore.activeShell(this)
        val current = intent.getStringExtra(EXTRA_SHELL_ID)
        if (shell.isNullOrBlank() || (current != null && shell != current)) {
            redirectedBack = true
            startActivity(
                android.content.Intent(this, com.stupidtree.hitax.ui.main.MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.apply {
            statusBarColor = android.graphics.Color.TRANSPARENT
            navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        val service = (application as HApplication).pluginHost.service(TimetableService.KEY)
        val homeworkViewModel = HomeworkViewModel(HomeworkRepository(application))
        val agentViewModel = AgentChatViewModel(application)
        setContent {
            val dark = isSystemInDarkTheme()
            LaunchedEffect(dark) {
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            val style = (application as HApplication).pluginHost
                .service(com.stupidtree.hita.api.ThemeController.KEY)?.themeStyle() ?: "classic"
            val hazeState = remember { dev.chrisbanes.haze.HazeState() }
            var appearance by remember { mutableStateOf(ShellAppearanceStore.read(this@PresetShellActivity)) }
            HitaComposeTheme(style = style, dark = dark, appearance = appearance) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    HitaAndroidShell(
                        service, homeworkViewModel, agentViewModel, style, dark, hazeState,
                        appearance, resumeRevision,
                    ) { newAppearance ->
                        ShellAppearanceStore.save(this@PresetShellActivity, newAppearance)
                        appearance = newAppearance
                    }
                }
            }
        }
    }
}

@Composable
private fun shellSecondary(): Color =
    if (isSystemInDarkTheme()) Color(0xFFC2C8D2) else Color(0xFF6B7280)

@Composable
private fun shellTertiary(): Color =
    if (isSystemInDarkTheme()) Color(0xFFAEB6C2) else Color(0xFF9CA3AF)

private fun MotionEasing.toComposeEasing(): Easing = when (this) {
    MotionEasing.EMPHASIZED -> LinearOutSlowInEasing
    MotionEasing.LINEAR -> LinearEasing
    else -> FastOutSlowInEasing
}

private enum class ShellTarget {
    TODO,
    TODAY,
    TIMETABLE,
    ASSISTANT,
    NEWS,
    MORE,
    PLUGIN,
    UNAVAILABLE,
}

private data class ShellTab(
    val id: String,
    val title: String,
    val iconRes: Int,
    val target: ShellTarget,
    val pluginTab: com.stupidtree.hita.api.MainTabSpec? = null,
    /** 提供该 tab 的 UI 插件 id；多 tab 插件不能拿 tab id 当插件 id。 */
    val pluginId: String? = null,
)

private fun defaultShellTabs(): List<ShellTab> = listOf(
    ShellTab("com.stupidtree.hita.ui.homework", "待办", R.drawable.ic_baseline_check_24, ShellTarget.TODO),
    ShellTab("hita.timeline", "今日", R.drawable.ic_nav_today, ShellTarget.TODAY),
    ShellTab("hita.timetable", "时间表", R.drawable.ic_nav_timetable, ShellTarget.TIMETABLE),
    ShellTab("com.stupidtree.hita.ui.ai", "助手", R.drawable.ic_baseline_toys_24, ShellTarget.ASSISTANT),
    ShellTab("com.stupidtree.hita.ui.news", "资讯", R.drawable.ic_nav_blog, ShellTarget.NEWS),
    ShellTab("hita.more", "更多", R.drawable.ic_nav_navigation, ShellTarget.MORE),
)

/** 读取当前整合包/本地布局；无数据时回退到 0.7.3 的固定六页。 */
private fun loadShellTabs(
    context: android.content.Context,
    appearance: ShellAppearance,
    pluginTabs: List<com.stupidtree.hitax.uiplugin.UiPluginManager.InstalledMainTab>,
): List<ShellTab> {
    val stored = com.stupidtree.hitax.market.PresetLayoutStore.tabs(context)
    val effective = stored.filter {
        it.visible != false || it.required == true || it.id == "hita.more"
    }
    val base = if (effective.isEmpty()) {
        defaultShellTabs().map { it.copy(iconRes = appearance.iconFor(it.id, null) ?: it.iconRes) }
    } else effective.sortedBy { it.order }.map { spec ->
        val pluginTab = matchShellTab(spec.id, pluginTabs, { it.plugin.id }, { it.spec.id })
        val target = when (spec.id) {
            "com.stupidtree.hita.ui.homework" -> ShellTarget.TODO
            "hita.timeline" -> ShellTarget.TODAY
            "hita.timetable", "com.stupidtree.hita.ui.timetable" -> ShellTarget.TIMETABLE
            "com.stupidtree.hita.ui.ai" -> ShellTarget.ASSISTANT
            "com.stupidtree.hita.ui.news" -> ShellTarget.NEWS
            "hita.more" -> ShellTarget.MORE
            else -> if (pluginTab != null) ShellTarget.PLUGIN else ShellTarget.UNAVAILABLE
        }
        val fallbackIcon = when (target) {
            ShellTarget.TODO -> R.drawable.ic_baseline_check_24
            ShellTarget.TODAY -> R.drawable.ic_nav_today
            ShellTarget.TIMETABLE -> R.drawable.ic_nav_timetable
            ShellTarget.ASSISTANT -> R.drawable.ic_baseline_toys_24
            ShellTarget.NEWS -> R.drawable.ic_nav_blog
            ShellTarget.MORE -> R.drawable.ic_nav_navigation
            ShellTarget.PLUGIN -> R.drawable.ic_nav_plugin
            ShellTarget.UNAVAILABLE -> R.drawable.ic_nav_plugin
        }
        ShellTab(
            id = spec.id,
            title = spec.title?.takeIf { it.isNotBlank() } ?: pluginTab?.spec?.title ?: spec.id,
            iconRes = appearance.iconFor(spec.id, spec.iconAsset) ?: fallbackIcon,
            target = target,
            pluginTab = pluginTab?.spec,
            pluginId = pluginTab?.plugin?.id,
        )
    }
    val extras = appearance.addedTabs.mapNotNull { id ->
        val entry = pluginTabs.firstOrNull { customShellTabKey(it.plugin.id, it.spec.id) == id }
            ?: return@mapNotNull null
        if (base.any { it.pluginId == entry.plugin.id && it.pluginTab?.id == entry.spec.id }) {
            return@mapNotNull null
        }
        ShellTab(
            id = id,
            title = entry.spec.title,
            iconRes = appearance.iconFor(id, entry.spec.iconAsset) ?: R.drawable.ic_nav_plugin,
            target = ShellTarget.PLUGIN,
            pluginTab = entry.spec,
            pluginId = entry.plugin.id,
        )
    }
    return base + extras
}

private val LocalTodayGlassSource = staticCompositionLocalOf<HazeState?> { null }

@Composable
private fun HitaAndroidShell(
    service: TimetableService?,
    homeworkViewModel: HomeworkViewModel,
    agentViewModel: AgentChatViewModel,
    style: String,
    dark: Boolean,
    hazeState: dev.chrisbanes.haze.HazeState?,
    appearance: ShellAppearance,
    resumeRevision: Int,
    onAppearanceChange: (ShellAppearance) -> Unit,
) {
    val shellContext = androidx.compose.ui.platform.LocalContext.current
    val pluginTabs = remember(shellContext, resumeRevision) {
        runCatching {
            com.stupidtree.hitax.uiplugin.UiPluginManager(shellContext).embeddableMainTabs()
        }.getOrDefault(emptyList())
    }
    val tabs = remember(shellContext, appearance.icons, appearance.addedTabs, pluginTabs, resumeRevision) {
        loadShellTabs(shellContext, appearance, pluginTabs)
    }
    var editAppearance by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable {
        mutableStateOf(tabs.firstOrNull { it.id == "hita.timeline" }?.id ?: tabs.firstOrNull()?.id)
    }
    if (editAppearance) {
        ShellAppearancePage(
            current = appearance,
            tabs = tabs.map { ShellIconOption(it.id, it.title, it.iconRes) },
            plugins = pluginTabs.mapNotNull {
                val id = customShellTabKey(it.plugin.id, it.spec.id)
                if (id.length > 300 || tabs.any { tab ->
                        tab.id != id && tab.pluginId == it.plugin.id && tab.pluginTab?.id == it.spec.id
                    }) null else ShellPluginOption(id, it.spec.title)
            }.distinctBy { it.key },
            onChange = onAppearanceChange,
            onBack = { editAppearance = false },
        )
        return
    }
    var authRevision by remember { mutableIntStateOf(0) }
    var showEasLogin by remember { mutableStateOf(false) }
    var selectedEvents by remember { mutableStateOf<List<EventItem>?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val easAuth = remember(shellContext) {
        (shellContext.applicationContext as? HApplication)?.pluginHost
            ?.service(com.stupidtree.hita.api.EasAuthService.KEY)
    }
    val webLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            authRevision++
            android.widget.Toast.makeText(shellContext, "已连接深圳教务 Web 会话", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun openShellAccount() {
        val activity = shellContext as? androidx.fragment.app.FragmentActivity
        val eas = EasContracts.ui(shellContext)
        when {
            easAuth != null -> showEasLogin = true
            activity != null && eas != null -> eas.openAccount(activity)
            else -> webLoginLauncher.launch(
                android.content.Intent(shellContext, ShellEasWebLoginActivity::class.java),
            )
        }
    }
    val selected = tabs.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 } ?: 0
    var drawerOpen by remember { mutableStateOf(false) }
    val drawerProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (drawerOpen) 1f else 0f,
        animationSpec = if (style == "apple_glass") {
            androidx.compose.animation.core.tween(
                durationMillis = ShellMotion.drawerDurationMs(style, drawerOpen),
                easing = if (drawerOpen) {
                    androidx.compose.animation.core.LinearOutSlowInEasing
                } else {
                    androidx.compose.animation.core.FastOutLinearInEasing
                },
            )
        } else {
            androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 300f)
        },
        label = "drawer_progress",
    )
    val density = LocalDensity.current
    val drawerWidthPx = with(density) { 260.dp.toPx() }
    val hostApplication = shellContext.applicationContext as? HApplication
    val motion = remember(hostApplication) {
        hostApplication?.pluginHost?.service(MotionController.KEY)
    }
    val motionLive = remember(motion) {
        motion?.observe() ?: androidx.lifecycle.MutableLiveData(MotionTokens())
    }
    val motionTokens by motionLive.observeAsState(MotionTokens())
    val feedback = remember(hostApplication) {
        hostApplication?.pluginHost?.service(FeedbackService.KEY)
    }
    val tabEasing = motionTokens.easing.toComposeEasing()
    val tabSpec = tween<Float>(
        durationMillis = if (motionTokens.enabled) motionTokens.durationShortMs else 0,
        easing = tabEasing,
    )
    var showUsageConsent by remember {
        mutableStateOf(!com.stupidtree.hitax.data.source.preference.UsageStatsStore.hasAsked(shellContext))
    }
    if (showUsageConsent) {
        AlertDialog(
            onDismissRequest = {
                com.stupidtree.hitax.data.source.preference.UsageStatsStore.markAsked(shellContext)
                showUsageConsent = false
            },
            title = { Text("匿名使用统计") },
            text = {
                Text(
                    "是否允许上报匿名安装 ID、版本、事件名、页面和插件 ID？" +
                        "不会上报账号、学号、姓名、课程内容或自由文本。默认关闭，可随时在更多页关闭或清除。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    com.stupidtree.hitax.data.source.preference.UsageStatsStore.setEnabled(shellContext, true)
                    com.stupidtree.hitax.analytics.UsageAnalytics.record(
                        shellContext, com.stupidtree.hitax.analytics.UsageEventAllowlist.APP_OPEN
                    )
                    showUsageConsent = false
                }) { Text("允许匿名统计") }
            },
            dismissButton = {
                TextButton(onClick = {
                    com.stupidtree.hitax.data.source.preference.UsageStatsStore.markAsked(shellContext)
                    showUsageConsent = false
                }) { Text("暂不") }
            },
        )
    }
    val screenNames = mapOf(
        ShellTarget.TODO to "todo",
        ShellTarget.TODAY to "today",
        ShellTarget.TIMETABLE to "timetable",
        ShellTarget.ASSISTANT to "assistant",
        ShellTarget.NEWS to "news",
        ShellTarget.MORE to "more",
    )
    LaunchedEffect(selected, tabs) {
        screenNames[tabs.getOrNull(selected)?.target]?.let { screen ->
            com.stupidtree.hitax.analytics.UsageAnalytics.record(
                shellContext,
                com.stupidtree.hitax.analytics.UsageEventAllowlist.SCREEN_VIEW,
                screen = screen,
            )
        }
    }
    BackHandler(enabled = drawerOpen) { drawerOpen = false }
    val tabSwipe = rememberTabSwipe(
        enabled = tabs.getOrNull(selected)?.target != ShellTarget.TIMETABLE,
        currentIndex = selected,
        pageCount = tabs.size,
        onSelect = { index ->
            tabs.getOrNull(index)?.let { tab ->
                selectedId = tab.id
                feedback?.play(FeedbackEvent.TAB)
            }
        },
    )
    val overlayHaze = hazeState?.takeIf { style == "apple_glass" }
    val todayHaze = remember(overlayHaze) { overlayHaze?.let { HazeState() } }
    val drawerTransform = Modifier.graphicsLayer {
        val scale = ShellMotion.drawerScale(style, drawerProgress)
        scaleX = scale
        scaleY = scale
        translationX = ShellMotion.drawerOffsetPx(style, drawerProgress, drawerWidthPx, density.density)
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
    }
    Box(Modifier.fillMaxSize()) {
        // Dock 与抽屉采样全屏内容。玻璃模式下背景不随抽屉滑走，
        // 右侧露出的区域仍有可采样画面，而不是只剩一层颜色。
        Box(
            Modifier.fillMaxSize()
                .then(if (overlayHaze != null) Modifier.haze(overlayHaze) else drawerTransform),
        ) {
            // Haze 0.7 在采集层绘制模糊；今日卡片只采样独立背景，避免模糊自身文字。
            Box(Modifier.fillMaxSize().then(if (todayHaze != null) Modifier.haze(todayHaze) else Modifier)) {
                ShellBackdrop(style, dark)
            }
            Box(
                Modifier.fillMaxSize()
                    .then(if (overlayHaze != null) drawerTransform else Modifier)
                    .statusBarsPadding()
                    .then(tabSwipe.modifier)
                    .graphicsLayer {
                        translationX = tabSwipe.offset.value
                        alpha = tabSwipe.alpha.value
                    },
            ) {
                AnimatedContent(
                    targetState = selected,
                    transitionSpec = { fadeIn(tabSpec) togetherWith fadeOut(tabSpec) },
                    label = "shell_tab",
                ) { index ->
                    val tab = tabs.getOrNull(index)
                    when (tab?.target) {
                        ShellTarget.TODO -> HomeworkScreen(homeworkViewModel)
                        ShellTarget.TODAY -> CompositionLocalProvider(LocalTodayGlassSource provides todayHaze) {
                            TodayPage(
                                service = service,
                                homeworkViewModel = homeworkViewModel,
                                motionTokens = motionTokens,
                                style = style,
                                refreshTick = refreshTick,
                                onOpenEvent = { selectedEvents = it },
                                onOpenDrawer = { drawerOpen = true },
                                onOpenTodo = {
                                    tabs.firstOrNull { it.target == ShellTarget.TODO }?.let { selectedId = it.id }
                                },
                            )
                        }
                        ShellTarget.TIMETABLE -> TimetablePage(
                            service = service,
                            motionTokens = motionTokens,
                            style = style,
                            refreshTick = refreshTick,
                            onOpenEvent = { selectedEvents = it },
                        )
                        ShellTarget.ASSISTANT -> Box(
                            Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 74.dp),
                        ) {
                            AgentChatScreen(
                                agentViewModel,
                                remember(service) {
                                    runCatching { service?.getRecentTimetable()?.value?.id }.getOrNull()
                                },
                            )
                        }
                        ShellTarget.NEWS -> ShellNewsPage()
                        ShellTarget.MORE -> MorePage(
                            service,
                            feedback = feedback,
                            authRevision = authRevision,
                            onOpenAccount = ::openShellAccount,
                            onOpenDrawer = { drawerOpen = true },
                            onOpenAppearance = { editAppearance = true },
                        )
                        ShellTarget.PLUGIN -> tab.pluginTab?.let {
                            Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 70.dp)) {
                                RuntimeUiTabPage(tab.pluginId ?: tab.id, it, tab.title, resumeRevision) {
                                    selectedId = tabs.firstOrNull { candidate -> candidate.target == ShellTarget.TODAY }?.id
                                        ?: tabs.firstOrNull { candidate -> candidate.target != ShellTarget.PLUGIN }?.id
                                }
                            }
                        } ?: UnavailableShellPage(tab.title)
                        ShellTarget.UNAVAILABLE -> UnavailableShellPage(tab.title)
                        null -> Unit
                    }
                }
            }
        }
        Box(
            Modifier.fillMaxSize()
                .then(drawerTransform)
                // The Dock is excluded from the Haze source; fade it behind the glass drawer
                // rather than showing its sharp labels through the drawer's footer.
                .then(if (overlayHaze != null) Modifier.graphicsLayer { alpha = 1f - drawerProgress } else Modifier)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val availableWidth = LocalConfiguration.current.screenWidthDp.dp - 32.dp
            val tabWidth = minOf(60.dp, availableWidth / tabs.size.coerceAtLeast(1))
            val barWidth = tabWidth * tabs.size + 8.dp
            val density = LocalDensity.current
            val tabWidthPx = with(density) { tabWidth.toPx() }
            val barWidthPx = with(density) { barWidth.toPx() }
            val paddingPx = with(density) { 4.dp.toPx() }
            val dock = rememberShellDockState(
                selected = selected,
                onSelect = { index ->
                    tabs.getOrNull(index)?.let { tab ->
                        selectedId = tab.id
                        feedback?.play(FeedbackEvent.TAB)
                    }
                },
                onTick = { feedback?.haptic(HapticType.LIGHT) },
            )
            val lensExtra = tabWidth * (dock.stretch.value * 0.5f)
            val lensHeight = 44.dp * (1f + dock.lift.value * 0.12f)
            val indicatorOffset = tabWidth * dock.lens.value - lensExtra / 2f
            val selectedNow = androidx.compose.runtime.rememberUpdatedState(selected)
            val isGlass = style == "apple_glass"
            val isCutStyle = style in setOf("cyber", "p5", "sora_cloud")
            val dockShape = hitaStyleCardShape(28.dp, 16.dp)
            val indicatorShape = hitaStyleCardShape(22.dp, 10.dp)
            val dockBase = when {
                isGlass -> AppleGlassPanel.DOCK.container(dark, overlayHaze != null)
                style == "sora_cloud" -> if (dark) Color(0xFF25221D) else SoraPaper
                else -> MaterialTheme.colorScheme.surface
            }
            val dockColor = if (isGlass) dockBase else hitaGlassContainerColor(dockBase)
            Surface(
                shape = dockShape,
                color = dockColor,
                contentColor = if (isGlass) MaterialTheme.colorScheme.onSurface else contentColorFor(dockColor),
                border = if (isGlass) null else hitaGlassCardBorder(),
                shadowElevation = when {
                    isCutStyle -> 0.dp
                    isGlass -> 12.dp
                    style == "deep_space" -> 4.dp
                    style == "sumi" -> 2.dp
                    else -> 6.dp
                },
                modifier = Modifier.width(barWidth).height(54.dp)
                    .graphicsLayer {
                        val s = ShellMotion.pressScale(
                            dock.swell.value,
                            size.maxDimension,
                            with(density) { 16.dp.toPx() },
                        )
                        scaleX = s
                        scaleY = s
                    }
                    .pointerInput(tabs.size, barWidthPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            dock.press(down.position.x, barWidthPx, tabs.size, paddingPx)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var dragged = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.pressed) {
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    if (kotlin.math.abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                                        dragged = true
                                    }
                                    if (dragged) {
                                        dock.drag(
                                            change.position.x,
                                            barWidthPx,
                                            tabs.size,
                                            paddingPx,
                                            viewConfiguration.touchSlop,
                                            size.height.toFloat(),
                                        )
                                    }
                                    change.consume()
                                } else {
                                    dock.release(
                                        tracker.calculateVelocity().x,
                                        barWidthPx,
                                        tabs.size,
                                        paddingPx,
                                        selectedNow.value,
                                    )
                                    break
                                }
                            }
                        }
                    }
                    .then(
                        if (isGlass) AppleGlassPanel.DOCK.modifier(overlayHaze, dockShape, dark)
                        else Modifier.hitaGlassCardModifier(dockShape, 8.dp),
                    ),
            ) {
                Box(Modifier.fillMaxSize().padding(4.dp)) {
                    Surface(
                        modifier = Modifier
                            .offset(x = indicatorOffset, y = -(lensHeight - 44.dp) / 2f)
                            .width(tabWidth + lensExtra)
                            .height(lensHeight),
                        shape = indicatorShape,
                        border = if (isGlass) {
                            BorderStroke(0.5.dp, Color.White.copy(alpha = if (dark) 0.22f else 0.45f))
                        } else null,
                        color = if (appearance.seed != null) MaterialTheme.colorScheme.primaryContainer else when (style) {
                            "p5" -> MaterialTheme.colorScheme.primary
                            "sora_cloud" -> Color(0xFFC94B38)
                            "sumi" -> MaterialTheme.colorScheme.secondary
                            "cyber" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                            "apple_glass" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            "deep_space" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else -> Color(0xFF3390EC).copy(alpha = 0.12f)
                        },
                    ) {}
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        val dockStyle = style in setOf("classic", "apple_glass", "deep_space")
                        val iconSize = if (dockStyle) 20.dp else 18.dp
                        tabs.forEachIndexed { index, tab ->
                            val active = selected == index
                            val tint = if (active) {
                                if (appearance.seed != null) MaterialTheme.colorScheme.onPrimaryContainer else when (style) {
                                    "apple_glass" -> AppleGlassPanel.DOCK.selectedContent(dark)
                                    "cyber", "deep_space" -> MaterialTheme.colorScheme.primary
                                    "p5" -> MaterialTheme.colorScheme.onPrimary
                                    "sora_cloud" -> SoraPaper
                                    "sumi" -> Color(0xFFF7F2E7)
                                    else -> Color(0xFF0088CC)
                                }
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                            Column(
                                Modifier
                                    .width(tabWidth)
                                    .fillMaxHeight()
                                    .clip(indicatorShape)
                                    .padding(horizontal = if (tabs.size > 6) 3.dp else 8.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    painter = painterResource(tab.iconRes),
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(iconSize),
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    tab.title,
                                    color = tint,
                                    fontSize = 10.sp,
                                    lineHeight = 10.sp,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    letterSpacing = 0.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
        ShellDrawerOverlay(
            open = drawerOpen,
            drawerProgress = drawerProgress,
            style = style,
            dark = dark,
            hazeState = overlayHaze,
            authRevision = authRevision,
            onOpenAccount = ::openShellAccount,
            onClose = { drawerOpen = false },
        )
        selectedEvents?.let { events ->
            ShellEventDetailSheet(
                events = events,
                activeStyle = style,
                service = service,
                onDismiss = { selectedEvents = null },
                onEventsChanged = { refreshTick++ },
            )
        }
        if (showEasLogin && easAuth != null) {
            EasLoginDialog(
                auth = easAuth,
                onDismiss = { showEasLogin = false },
                onSuccess = {
                    showEasLogin = false
                    authRevision++
                    android.widget.Toast.makeText(shellContext, "教务登录成功", android.widget.Toast.LENGTH_SHORT).show()
                },
                onWebLogin = {
                    showEasLogin = false
                    webLoginLauncher.launch(
                        android.content.Intent(shellContext, ShellEasWebLoginActivity::class.java),
                    )
                },
            )
        }
    }
}

@Composable
private fun ShellDrawerOverlay(
    open: Boolean,
    drawerProgress: Float,
    style: String,
    dark: Boolean,
    hazeState: dev.chrisbanes.haze.HazeState?,
    authRevision: Int,
    onOpenAccount: () -> Unit,
    onClose: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val easAuth = remember(context) {
        (context.applicationContext as? HApplication)?.pluginHost
            ?.service(com.stupidtree.hita.api.EasAuthService.KEY)
    }
    val easAccount = remember(authRevision, open, drawerProgress > 0.001f) {
        EasContracts.account(context)
    }
    val accountPrefs = remember {
        context.getSharedPreferences("local_eas_token", android.content.Context.MODE_PRIVATE)
    }
    val loggedIn = remember(authRevision, open, easAccount) {
        easAccount.loggedIn || (easAuth?.isLogin() == true)
    }
    val userName = remember(authRevision, open, easAccount, loggedIn) {
        easAuth?.accountName()?.takeIf { it.isNotBlank() }
            ?: easAccount.displayName?.takeIf { it.isNotBlank() }
            ?: if (loggedIn) {
                accountPrefs.getString("name", null)?.takeIf { it.isNotBlank() }
                    ?: accountPrefs.getString("username", null)?.takeIf { it.isNotBlank() }
                    ?: "已登录教务"
            } else {
                null
            }
    }
    val userSubtitle = remember(authRevision, open, easAccount, loggedIn) {
        val id = easAuth?.accountSubtitle()?.takeIf { it.isNotBlank() }
            ?: easAccount.subtitle?.takeIf { it.isNotBlank() }
            ?: easAccount.studentId?.takeIf { it.isNotBlank() }
            ?: accountPrefs.getString("stuId", null)?.takeIf { it.isNotBlank() }
        val grade = easAccount.grade?.takeIf { it.isNotBlank() }
            ?: accountPrefs.getString("grade", null)?.takeIf(String::isNotBlank)
            ?: id?.take(4)?.takeIf { it.length == 4 }?.plus("级")
        val details = listOf(
            easAccount.school?.takeIf { it.isNotBlank() } ?: accountPrefs.getString("school", null),
            easAccount.major?.takeIf { it.isNotBlank() } ?: accountPrefs.getString("major", null),
            grade,
        ).filterNotNull().filter(String::isNotBlank).joinToString(" · ")
        listOfNotNull(id, details.takeIf { it.isNotBlank() })
            .joinToString("\n")
            .takeIf { it.isNotBlank() }
            ?: if (loggedIn) "教务会话已连接" else null
    }
    val theme = remember {
        (context.applicationContext as? HApplication)?.pluginHost?.service(
            com.stupidtree.hita.api.ThemeController.KEY,
        )
    }
    val styleLabel = when (theme?.themeStyle()) {
        "apple_glass" -> "玻璃艺术"
        "cyber" -> "赛博朋克"
        "sora_cloud" -> "日映构成"
        "p5" -> "波普涂鸦"
        "deep_space" -> "深空星野"
        "sumi" -> "墨韵"
        else -> "经典搭配"
    }
    fun launch(className: String) {
        runCatching {
            context.startActivity(
                android.content.Intent().setClassName(context, className)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        onClose()
    }
    var showStyleMenu by remember { mutableStateOf(false) }
    val styleId = theme?.themeStyle() ?: "classic"
    val styleLabels = listOf(
        "classic" to "经典搭配",
        "apple_glass" to "玻璃艺术",
        "cyber" to "赛博朋克",
        "sora_cloud" to "日映构成",
        "p5" to "波普涂鸦",
        "deep_space" to "深空星野",
        "sumi" to "墨韵",
    )
    val drawerWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { 260.dp.toPx() }
    if (showStyleMenu) {
        AlertDialog(
            onDismissRequest = { showStyleMenu = false },
            title = { Text("界面风格") },
            text = {
                Column {
                    styleLabels.forEach { (id, label) ->
                        Text(
                            (if (id == styleId) "✓ " else "   ") + label,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    if (theme?.setThemeStyle(id) == true) {
                                        showStyleMenu = false
                                        onClose()
                                        (context as? android.app.Activity)?.recreate()
                                    }
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStyleMenu = false }) { Text("取消") } },
        )
    }
    if (drawerProgress <= 0.001f) return
    Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().background(
                    Color.Black.copy(
                        alpha = (if (style == "apple_glass") 0.14f else 0.32f) * drawerProgress,
                    ),
                )
                    .clickable(enabled = drawerProgress > 0.1f) { onClose() },
            )
            val isGlass = style == "apple_glass"
            val isCyber = style == "cyber"
            val isCutStyle = isCyber || style == "p5" || style == "sora_cloud"
            val drawerShape = when (style) {
                "cyber" -> CutCornerShape(topStart = 28.dp, bottomStart = 28.dp)
                "p5" -> CutCornerShape(topStart = 30.dp, bottomStart = 14.dp)
                "apple_glass" -> RoundedCornerShape(topStart = 32.dp, bottomStart = 32.dp)
                "sora_cloud" -> CutCornerShape(topStart = 42.dp, bottomStart = 14.dp)
                "deep_space" -> RoundedCornerShape(topStart = 30.dp, bottomStart = 30.dp)
                "sumi" -> RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
                else -> RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
            }
            val drawerColor = when {
                isGlass -> AppleGlassPanel.DRAWER.container(
                    dark,
                    hasSource = hazeState != null,
                    useLegacyVeil = android.os.Build.VERSION.SDK_INT < 32,
                )
                style == "sora_cloud" -> if (dark) Color(0xFF25221D) else SoraPaper
                else -> MaterialTheme.colorScheme.surface
            }
            Surface(
                shape = drawerShape,
                border = when {
                    isGlass || isCyber -> null
                    else -> hitaGlassCardBorder()
                },
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(260.dp)
                    .then(
                        if (isGlass) {
                            // Updating layout bounds keeps the Haze region in sync with the sliding panel.
                            Modifier.offset { IntOffset(((1f - drawerProgress) * drawerWidthPx).roundToInt(), 0) }
                        } else {
                            Modifier.graphicsLayer { translationX = (1f - drawerProgress) * drawerWidthPx }
                        },
                    )
                    .then(
                        when {
                            isGlass -> AppleGlassPanel.DRAWER.modifier(hazeState, drawerShape, dark)
                            isCyber -> Modifier.hitaCyberFlowEdge(drawerShape)
                            else -> Modifier.hitaGlassCardModifier(drawerShape, 18.dp)
                        },
                    ),
                color = drawerColor,
                contentColor = if (isGlass) MaterialTheme.colorScheme.onSurface else contentColorFor(drawerColor),
                shadowElevation = when {
                    isCutStyle || isGlass -> 0.dp
                    style == "deep_space" -> 4.dp
                    style == "sumi" -> 2.dp
                    else -> 16.dp
                },
            ) {
                Column(
                    Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                        .padding(horizontal = 16.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .clickable {
                                onClose()
                                onOpenAccount()
                            }
                            .padding(top = 78.dp, bottom = 17.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        androidx.compose.foundation.Image(
                            painter = painterResource(R.drawable.place_holder_avatar),
                            contentDescription = null,
                            modifier = Modifier.size(72.dp).clip(CircleShape),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            userName ?: "点击进行教务登录",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            userSubtitle ?: "未登录教务",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isGlass) 1f else 0.6f),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isGlass) 0.45f else 0.8f)),
                    )
                    DrawerRow(
                        title = "界面风格 · $styleLabel",
                        iconRes = R.drawable.ic_baseline_color_lens_24,
                    ) {
                        showStyleMenu = true
                    }
                    DrawerRow(
                        title = "用户协议与隐私政策",
                        iconRes = R.drawable.ic_info,
                    ) {
                        (context as? androidx.fragment.app.FragmentActivity)?.let {
                            com.stupidtree.hitax.ui.about.UserAgreementDialog()
                                .show(it.supportFragmentManager, "ua")
                        }
                        onClose()
                    }
                    DrawerRow(
                        title = "用户反馈",
                        iconRes = R.drawable.ic_baseline_edit_24,
                    ) {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://github.com/kajimi16/OH-MY-HITA/issues"),
                            )
                        )
                        onClose()
                    }
                    DrawerRow(
                        title = "关于HITA",
                        iconRes = R.drawable.logo,
                    ) {
                        context.startActivity(
                            android.content.Intent(context, com.stupidtree.hitax.ui.about.ActivityAbout::class.java)
                        )
                        onClose()
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isGlass) 0.45f else 0.8f)),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Co-authored by",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "茶蘼 | 离谱 | 北极熊 | 软糯",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "纪行 | RadiantAbyss",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Limpu 的赞赏码",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(7.dp))
                }
            }
        }
    }

@Composable
private fun DrawerRow(
    title: String,
    iconRes: Int? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 32.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            icon != null -> androidx.compose.material3.Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            iconRes != null -> androidx.compose.material3.Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun UnavailableShellPage(title: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            "$title 页面不可用",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 16.sp,
        )
    }
}

private fun contrastTextColor(background: Color): Color {
    val argb = background.toArgb()
    fun channel(value: Int): Double {
        val normalized = value / 255.0
        return if (normalized <= 0.04045) {
            normalized / 12.92
        } else {
            Math.pow((normalized + 0.055) / 1.055, 2.4)
        }
    }
    val lum = 0.2126 * channel(android.graphics.Color.red(argb)) +
        0.7152 * channel(android.graphics.Color.green(argb)) +
        0.0722 * channel(android.graphics.Color.blue(argb))
    val contrastWhite = 1.05 / (lum + 0.05)
    val contrastBlack = (lum + 0.05) / 0.05
    return if (contrastBlack >= contrastWhite) Color.Black else Color.White
}

@Composable
private fun TodayShellCard(
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surface,
    padding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    spacing: androidx.compose.ui.unit.Dp = 8.dp,
    edgeTint: Color? = null,
    elevation: androidx.compose.ui.unit.Dp = 0.dp,
    opaque: Boolean = false,
    border: BorderStroke? = hitaGlassCardBorder(),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val shape = hitaStyleCardShape(24.dp, 8.dp)
    val isDark = HitaTheme.isDark
    val glassSource = LocalTodayGlassSource.current
    val glass = glassSource != null
    val colors = when {
        glass -> CardDefaults.cardColors(
            containerColor = AppleGlassPanel.TODAY.container(isDark, hasSource = true),
            contentColor = MaterialTheme.colorScheme.onSurface,
        )
        opaque && !isDark -> CardDefaults.cardColors(containerColor = container.copy(alpha = 1f))
        else -> hitaGlassCardColors(containerColor = container, glassAlpha = 0.76f)
    }
    val cardModifier = modifier.fillMaxWidth().then(
        if (glass) AppleGlassPanel.TODAY.modifier(glassSource, shape, isDark, edgeTint)
        else Modifier.hitaGlassCardModifier(shape, elevation = elevation, edgeTint = edgeTint),
    )
    val cardElevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    if (onClick == null) {
        Card(
            modifier = cardModifier,
            shape = shape,
            colors = colors,
            elevation = cardElevation,
            border = if (glass) null else border,
        ) {
            Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
        }
    } else {
        Card(
            onClick = onClick,
            modifier = cardModifier,
            shape = shape,
            colors = colors,
            elevation = cardElevation,
            border = if (glass) null else border,
        ) {
            Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
        }
    }
}

@Composable
private fun TodayPage(
    service: TimetableService?,
    homeworkViewModel: HomeworkViewModel,
    motionTokens: MotionTokens,
    style: String,
    refreshTick: Int,
    onOpenEvent: (List<EventItem>) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenTodo: () -> Unit,
) {
    val context = LocalContext.current
    val timetableLive = remember(service) {
        service?.getRecentTimetable()
            ?: androidx.lifecycle.MutableLiveData<com.stupidtree.hitax.data.model.timetable.Timetable?>(null)
    }
    val timetable by timetableLive.observeAsState(null)
    val now = System.currentTimeMillis()
    val currentWeek = remember(timetable) {
        timetable?.getWeekNumber(System.currentTimeMillis())?.takeIf { it > 0 }
    }
    val dowText = remember { SimpleDateFormat("EEE", Locale.CHINA).format(Date()) }
    val monthDayText = remember { SimpleDateFormat("M月d日", Locale.CHINA).format(Date()) }
    val heading = if (currentWeek != null) "第${currentWeek}周 $dowText" else "$monthDayText $dowText"
    val subheading = if (currentWeek != null) monthDayText else ""
    var events by remember(service) { mutableStateOf<List<EventItem>>(emptyList()) }
    var tomorrowEvents by remember(service) { mutableStateOf<List<EventItem>>(emptyList()) }
    var upcomingExams by remember(service) { mutableStateOf<List<EventItem>>(emptyList()) }
    LaunchedEffect(service, refreshTick) {
        val loaded = withContext(Dispatchers.IO) {
            val nowMillis = System.currentTimeMillis()
            val today = runCatching { service?.getTodayEventsSync().orEmpty() }.getOrDefault(emptyList())
            val cal = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.DATE, 1)
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val tStart = cal.timeInMillis
            val tEnd = tStart + 24L * 3600 * 1000
            val tomorrow = runCatching {
                service?.getEventsDuringSync(tStart, tEnd).orEmpty()
            }.getOrDefault(emptyList())
            val exams = runCatching {
                service?.getEventsDuringSync(nowMillis, nowMillis + 60L * 24 * 3600 * 1000)
                    .orEmpty()
                    .filter { it.type == EventItem.TYPE.EXAM }
                    .sortedBy { it.from.time }
            }.getOrDefault(emptyList())
            Triple(today, tomorrow, exams)
        }
        events = loaded.first
        tomorrowEvents = loaded.second
        upcomingExams = loaded.third
    }
    val homeworkState by homeworkViewModel.state.observeAsState()
    val pendingTodos = remember(homeworkState) {
        homeworkState?.items.orEmpty()
            .filter { !it.completed }
            .sortedWith(compareBy<com.stupidtree.hitax.shell.homework.HomeworkItem> { it.plannedDate ?: "9999-99-99" }.thenBy { it.createdAt })
    }
    val sortedToday = remember(events) { events.sortedBy { it.from.time } }
    val ended = remember(sortedToday, now) { sortedToday.filter { it.to.time <= now } }
    val remaining = remember(sortedToday, now) { sortedToday.filter { it.to.time > now } }
    val allFinished = remaining.isEmpty()
    var expanded by remember { mutableStateOf(false) }
    val tomorrowLabel = remember {
        val cal = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DATE, 1) }
        val md = SimpleDateFormat("M月d日", Locale.CHINA).format(cal.time)
        val dow = SimpleDateFormat("EEE", Locale.CHINA).format(cal.time)
        "明天 · $md $dow"
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    heading,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subheading.isNotBlank()) {
                    Text(
                        subheading,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                    )
                }
            }
            IconButton(onClick = onOpenDrawer) {
                Image(
                    painter = painterResource(R.drawable.place_holder_avatar),
                    contentDescription = "个人菜单",
                    modifier = Modifier.size(30.dp).clip(CircleShape),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val agendaMode = resolveTodayAgendaMode(
                hasTimetable = timetable != null,
                hasTodayEvents = sortedToday.isNotEmpty(),
                allFinished = allFinished,
                hasTomorrowEvents = tomorrowEvents.isNotEmpty(),
            )
            when (agendaMode) {
                TodayAgendaMode.NO_TARGET -> {
                    item("no_target") {
                        TodayShellCard {
                            Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                                Text("添加你的第一张课表")
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    Modifier.padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    TextButton(onClick = {
                                        com.stupidtree.hitax.utils.ActivityUtils.startTimetableManager(context)
                                    }) {
                                        Text("新建空白课表")
                                    }
                                    TextButton(onClick = {
                                        val activity = context as? androidx.fragment.app.FragmentActivity
                                        val eas = EasContracts.ui(context)
                                        if (activity != null && eas != null) {
                                            eas.openImportTimetable(activity)
                                        } else {
                                            com.stupidtree.hitax.utils.ActivityUtils.startTimetableManager(context)
                                        }
                                    }) {
                                        Text("导入课表")
                                    }
                                    TextButton(onClick = {
                                        com.stupidtree.hitax.utils.ActivityUtils.startTimetableManager(context)
                                    }) {
                                        Text("选择课表")
                                    }
                                }
                            }
                        }
                    }
                }
                TodayAgendaMode.BOTH_EMPTY -> {
                    item("both_empty") {
                        TodayShellCard(spacing = 6.dp) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_circle_done),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    "今天暂无安排",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                "明天没有课，享受当下！",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
                TodayAgendaMode.TODAY_EMPTY_WITH_TOMORROW -> {
                    item("today_empty") {
                        TodayShellCard {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_circle_done),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    "今天暂无安排",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    item("tomorrow_header") {
                        Text(
                            tomorrowLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        )
                    }
                    items(tomorrowEvents.sortedBy { it.from.time }, key = { "tmr_${it.id}_${it.from.time}" }) { event ->
                        TodayAgendaEventCard(event = event, now = now, isTomorrow = true) {
                            onOpenEvent(listOf(event))
                        }
                    }
                }
                TodayAgendaMode.FINISHED_WITH_TODAY -> {
                    item("complete") {
                        TodayShellCard(onClick = { expanded = !expanded }) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_circle_done),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    "已结束 ${ended.size} 项安排",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (expanded) "收起" else "展开",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 13.sp,
                                )
                                Icon(
                                    painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp).rotate(if (expanded) -90f else 90f),
                                )
                            }
                        }
                    }
                    if (expanded) {
                        items(ended, key = { "today_${it.id}_${it.from.time}" }) { event ->
                            TodayAgendaEventCard(event = event, now = now, isTomorrow = false) {
                                onOpenEvent(listOf(event))
                            }
                        }
                    } else if (tomorrowEvents.isEmpty()) {
                        item("tomorrow_empty") {
                            TodayShellCard(spacing = 0.dp) {
                                Text(
                                    "明天没有课，享受当下！",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    } else {
                        item("tomorrow_header") {
                            Text(
                                tomorrowLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            )
                        }
                        items(tomorrowEvents.sortedBy { it.from.time }, key = { "tmr_${it.id}_${it.from.time}" }) { event ->
                            TodayAgendaEventCard(event = event, now = now, isTomorrow = true) {
                                onOpenEvent(listOf(event))
                            }
                        }
                    }
                }
                TodayAgendaMode.IN_PROGRESS -> {
                    if (ended.isNotEmpty()) {
                        item("ended_toggle") {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { expanded = !expanded },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "已结束 ${ended.size} 项安排",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (expanded) "收起" else "展开",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 13.sp,
                                )
                                Icon(
                                    painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp).rotate(if (expanded) -90f else 90f),
                                )
                            }
                        }
                    }
                    val shown = if (expanded) sortedToday else remaining
                    items(shown, key = { "agenda_${it.id}_${it.from.time}" }) { event ->
                        TodayAgendaEventCard(event = event, now = now, isTomorrow = false) {
                            onOpenEvent(listOf(event))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 86.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val examLines = upcomingExams.take(3).map { exam ->
                val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                val title = exam.name.replace(Regex("""^\s*[\[【]考试[\]】]\s*"""), "").trim()
                listOfNotNull(fmt.format(exam.from), title.ifBlank { exam.name }, exam.place?.takeIf { it.isNotBlank() })
                    .joinToString(" ")
            }
            TodaySummaryCard(
                label = "课表考试",
                icon = R.drawable.ic_baseline_edit_24,
                lines = examLines,
                empty = "暂无考试通知",
                style = style,
            ) {
                context.startActivity(
                    android.content.Intent(context, ShellExamActivity::class.java),
                )
            }
            val todoLines = pendingTodos.take(3).map { item ->
                listOfNotNull(item.plannedDate?.takeIf { it.isNotBlank() }, item.title).joinToString(" ")
            }
            TodaySummaryCard(
                label = "待办",
                icon = R.drawable.ic_baseline_check_24,
                lines = todoLines,
                empty = "暂无待办",
                style = style,
                onClick = onOpenTodo,
            )
        }
    }
}

@Composable
private fun TodayAgendaEventCard(
    event: EventItem,
    now: Long,
    isTomorrow: Boolean,
    onClick: () -> Unit,
) {
    val ended = !isTomorrow && event.to.time <= now
    val active = !isTomorrow && event.from.time <= now && now < event.to.time
    val accent = if (event.color != 0) Color(event.color) else MaterialTheme.colorScheme.primary
    val isDark = HitaTheme.isDark
    val container = lerp(
        MaterialTheme.colorScheme.surface.copy(alpha = 1f),
        accent,
        if (isDark) {
            if (ended) 0.16f else 0.24f
        } else {
            if (ended) 0.12f else 0.18f
        },
    )
    val strip = if (ended) accent.copy(alpha = 0.8f) else accent
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.CHINA) }
    val timeText = "${timeFmt.format(event.from)}–${timeFmt.format(event.to)}"
    val periods = if (event.type == EventItem.TYPE.CLASS && event.fromNumber > 0 && event.lastNumber >= event.fromNumber) {
        "第${event.fromNumber}-${event.lastNumber}节"
    } else null
    TodayShellCard(
        container = container,
        padding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        onClick = onClick,
        edgeTint = accent,
        elevation = if (active) 10.dp else 0.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().drawBehind {
                drawRoundRect(
                    strip,
                    Offset(0f, 6.dp.toPx()),
                    Size(4.dp.toPx(), (size.height - 12.dp.toPx()).coerceAtLeast(0f)),
                    CornerRadius(4.dp.toPx()),
                )
            }.padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (active) {
                    Row(
                        Modifier.background(
                            if (isDark) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surface.copy(alpha = 1f),
                            RoundedCornerShape(50),
                        ).padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                        Text(
                            "进行中",
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Text(
                    event.name,
                    fontSize = if (ended) 16.sp else 19.sp,
                    lineHeight = if (ended) 22.sp else 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (ended) secondary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (periods != null) "$timeText · $periods" else timeText,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = secondary,
                )
                if (ended) {
                    Text("已结束", fontSize = 12.sp, lineHeight = 16.sp, color = secondary)
                } else {
                    event.teacher?.takeIf { it.isNotBlank() }?.let {
                        Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (active) {
                    val progress = ((now - event.from.time).toFloat() / (event.to.time - event.from.time).coerceAtLeast(1L)).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp).height(3.dp).clip(CircleShape),
                        color = accent,
                        trackColor = accent.copy(alpha = 0.12f),
                    )
                }
            }
            Row(
                Modifier.widthIn(min = 72.dp, max = 104.dp)
                    .background(accent.copy(alpha = 0.12f), RoundedCornerShape(50))
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_baseline_location_24),
                    contentDescription = null,
                    tint = secondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    event.place?.takeIf { it.isNotBlank() } ?: "待定",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TodaySummaryCard(
    label: String,
    icon: Int,
    lines: List<String>,
    empty: String,
    style: String,
    onClick: () -> Unit,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val titleColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f)
    val useOpaque = style == "classic"
    val border = if (style == "classic") {
        BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
    } else {
        hitaGlassCardBorder()
    }
    TodayShellCard(
        padding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        spacing = 4.dp,
        onClick = onClick,
        elevation = 10.dp,
        opaque = useOpaque,
        border = border,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(15.dp), tint = secondary)
            Text(
                label,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = titleColor,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = secondary.copy(alpha = 0.72f),
            )
        }
        if (lines.isEmpty()) {
            Text(empty, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = secondary)
        } else {
            lines.forEach { line ->
                Text(
                    line,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = secondary,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimetablePage(
    service: TimetableService?,
    motionTokens: MotionTokens,
    style: String,
    refreshTick: Int,
    onOpenEvent: (List<EventItem>) -> Unit,
) {
    val timetableLive = remember(service) {
        service?.getRecentTimetable()
            ?: androidx.lifecycle.MutableLiveData<com.stupidtree.hitax.data.model.timetable.Timetable?>(null)
    }
    val timetable by timetableLive.observeAsState(null)
    val context = LocalContext.current
    val hostFeedback = remember(context) {
        (context.applicationContext as? HApplication)?.pluginHost?.service(FeedbackService.KEY)
    }
    val zone = java.time.ZoneId.systemDefault()
    val anchor = timetable?.startTime?.time ?: currentWeekMondayMillis()
    val lastWeek = lastTimetableWeek(anchor, timetable?.endTime?.time ?: anchor, zone)
    val baseWeek = remember(timetable?.id, anchor) {
        timetable?.getWeekNumber(System.currentTimeMillis())?.takeIf { it > 0 } ?: 1
    }.coerceIn(1, lastWeek)
    var requestedWeek by rememberSaveable(timetable?.id, anchor, baseWeek) { mutableIntStateOf(baseWeek) }
    val week = requestedWeek.coerceIn(1, lastWeek)
    fun startOfWeek(index: Int) = timetableStartDate(anchor, index, zone)
        .atStartOfDay(zone).toInstant().toEpochMilli()
    val start = startOfWeek(week)
    val end = startOfWeek(week + 1) - 1
    val eventsLive = remember(service, start, end, refreshTick) {
        service?.getEventsDuringWithColor(start, end) ?: androidx.lifecycle.MutableLiveData(null)
    }
    val eventsState by eventsLive.observeAsState(initial = null)
    val events = eventsState.orEmpty()
    val historyScope = androidx.compose.runtime.rememberCoroutineScope()
    val historyStore = remember(context) { TimetableHistoryStore(context) }
    val historyEnabled = remember(context) {
        com.stupidtree.hitax.market.PresetStateStore.activeId(context)
            ?.startsWith("hita-android-3.3.") == true
    }
    var historyVersions by remember { mutableStateOf<List<TimetableVersionRecord>>(emptyList()) }
    var historyEvents by remember { mutableStateOf<List<EventItem>>(emptyList()) }
    var showHistory by remember { mutableStateOf(false) }
    LaunchedEffect(timetable?.id, eventsState, historyEnabled) {
        val current = timetable
        if (!historyEnabled || current == null || eventsState == null || service == null) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            val all = TimetableHistoryDiff.eventsFor(
                current.id,
                service.getEventsDuringSync(
                    current.startTime.time,
                    current.endTime.time.coerceAtLeast(current.startTime.time + 20L * 7 * 24 * 3600 * 1000),
                ),
            )
            val reason = if (historyStore.versions(current.id).isEmpty()) "INITIAL" else "MANUAL"
            historyStore.record(current.id, all, reason)
            all to historyStore.versions(current.id)
        }
        historyEvents = result.first
        historyVersions = result.second
    }
    val snapshotStore = remember(context) { ShellTimetableSnapshotStore(context) }
    val snapshotKey = "${timetable?.id ?: "none"}:$week"
    var baseline by remember(snapshotKey) { mutableStateOf(snapshotStore.load(snapshotKey)) }
    var pendingSnapshot by remember(snapshotKey) { mutableStateOf<Map<String, String>?>(null) }
    var changeCount by remember(snapshotKey) { mutableIntStateOf(0) }
    LaunchedEffect(snapshotKey, eventsState) {
        val loaded = eventsState ?: return@LaunchedEffect
        val current = ShellTimetableChange.snapshot(loaded)
        val previous = baseline
        if (previous == null) {
            snapshotStore.save(snapshotKey, current)
            baseline = current
        } else if (pendingSnapshot == null) {
            val changed = ShellTimetableChange.diff(previous, current)
            if (changed > 0) {
                changeCount = changed
                pendingSnapshot = current
            } else {
                snapshotStore.save(snapshotKey, current)
                baseline = current
            }
        } else {
            val changed = ShellTimetableChange.diff(previous, current)
            if (changed > 0) {
                changeCount = changed
                pendingSnapshot = current
            } else {
                snapshotStore.save(snapshotKey, current)
                baseline = current
                pendingSnapshot = null
                changeCount = 0
            }
        }
    }

    var gridDrag by remember { mutableFloatStateOf(0f) }
    var gridDragging by remember { mutableStateOf(false) }
    val gridSpring by androidx.compose.animation.core.animateFloatAsState(
        targetValue = gridDrag,
        animationSpec = if (motionTokens.enabled && !gridDragging) {
            androidx.compose.animation.core.spring()
        } else androidx.compose.animation.core.snap(),
        label = "timetable_grid_swipe",
    )
    val currentWeekState = androidx.compose.runtime.rememberUpdatedState(week)
    val lastWeekState = androidx.compose.runtime.rememberUpdatedState(lastWeek)

    Column(Modifier.fillMaxSize()) {
        val isAppleGlass = style == "apple_glass" || hitaIsAppleGlassSurface()
        val isDark = HitaTheme.isDark
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 13.5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "第${week}周",
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                timetable?.name ?: "还没有课表",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            if (historyEnabled) {
                IconButton(
                    onClick = {
                        showHistory = true
                        timetable?.id?.let { id ->
                            historyScope.launch {
                                historyVersions = withContext(Dispatchers.IO) {
                                    historyStore.versions(id)
                                }
                            }
                        }
                    },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_history_24),
                        contentDescription = "教务版本",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(
                onClick = {
                    val body = buildString {
                        append("第").append(week).append("周 ")
                        append(timetable?.name ?: "默认课表").append("\n")
                        events.sortedBy { it.from.time }.forEach {
                            append(it.from.toString().takeLast(8).take(5)).append(" ").append(it.name).append("\n")
                        }
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(
                            android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, body)
                            }, "分享课表"
                        )
                    )
                },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_baseline_share_24),
                    contentDescription = "分享课表",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = {
                    val activity = context as? androidx.fragment.app.FragmentActivity
                    val uiService = (context.applicationContext as? HApplication)
                        ?.pluginHost?.service(com.stupidtree.hita.api.TimetableUiService.KEY)
                    if (activity != null && uiService != null) uiService.openStylePanel(activity)
                },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_theme),
                    contentDescription = "课表设置",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
            IconButton(
                onClick = {
                    val activity = context as? android.app.Activity
                    val hostUi = (context.applicationContext as? HApplication)
                        ?.pluginHost?.service(com.stupidtree.hita.api.HostUiService.KEY)
                    if (activity != null && hostUi != null) {
                        hostUi.openAddEvent(activity, timetable, week = week)
                    }
                },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_baseline_add_24),
                    contentDescription = "新增日程",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        if (week != baseWeek) {
            TextButton(
                onClick = { requestedWeek = baseWeek },
                shape = CircleShape,
                modifier = Modifier.align(Alignment.End).padding(end = 10.dp),
            ) { Text("回到本周") }
        }
        Spacer(Modifier.height(14.dp))
        val todayCalendar = java.util.Calendar.getInstance()
        if (todayCalendar.get(java.util.Calendar.HOUR_OF_DAY) < 5) {
            todayCalendar.add(java.util.Calendar.DATE, -1)
        }
        val todayIndex = (dayOfWeek(todayCalendar.timeInMillis) - 1).coerceIn(0, 6)
        val isCurrentWeek = remember(start) {
            val nowMs = System.currentTimeMillis()
            nowMs in start..end
        }
        Row(Modifier.fillMaxWidth().padding(top = 0.dp, start = 0.dp, end = 8.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    SimpleDateFormat("M月", Locale.CHINA).format(Date(start)),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { index, day ->
                val isToday = isCurrentWeek && index == todayIndex
                val inactiveCircleBg = if (isAppleGlass && !isDark) {
                    Color(0xFFE4EEF8).copy(alpha = 0.78f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val date = timetableStartDate(anchor, week, zone).plusDays(index.toLong())
                    Box(
                        Modifier.size(26.dp)
                            .clip(CircleShape)
                            .background(if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else inactiveCircleBg)
                            .then(
                                if (isToday) {
                                    Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.72f), CircleShape)
                                } else if (isAppleGlass && !isDark) {
                                    Modifier.border(0.5.dp, Color(0xFF7891AA).copy(alpha = 0.24f), CircleShape)
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            day,
                            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.94f),
                            fontWeight = FontWeight.Bold,
                            fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
                            fontSize = 10.sp,
                        )
                    }
                    Text(
                        date.dayOfMonth.toString(),
                        color = if (isToday) MaterialTheme.colorScheme.primary else shellTertiary(),
                        fontSize = 10.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        val hourHeight = 61.dp
        val gridScroll = rememberScrollState()
        val hintScope = androidx.compose.runtime.rememberCoroutineScope()
        LaunchedEffect(week) { gridScroll.scrollTo(0) }
        val hasEveningEvents = remember(events) {
            events.any { minuteOfDay(it.from.time) >= 18 * 60 + 30 }
        }
        val hideThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
        val showEveningHint by remember(hasEveningEvents, gridScroll) {
            derivedStateOf {
                hasEveningEvents && gridScroll.maxValue > 0 &&
                    gridScroll.value < gridScroll.maxValue - hideThresholdPx
            }
        }
        Box(Modifier.weight(1f)) {
        Column(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    var travelled = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { travelled = 0f; gridDragging = true },
                        onHorizontalDrag = { _, dx ->
                            travelled += dx
                            if (motionTokens.enabled) gridDrag = WeekGridSwipe.translation(
                                currentWeekState.value, lastWeekState.value, travelled, size.width.toFloat(),
                            )
                        },
                        onDragCancel = { gridDragging = false; gridDrag = 0f },
                        onDragEnd = {
                            val target = WeekGridSwipe.targetWeek(
                                currentWeekState.value, lastWeekState.value, travelled, size.width.toFloat(),
                            )
                            if (target != currentWeekState.value) {
                                requestedWeek = target
                                hostFeedback?.haptic(HapticType.LIGHT)
                            }
                            gridDragging = false
                            gridDrag = 0f
                        },
                    )
                }
                .verticalScroll(gridScroll),
        ) {
            Spacer(Modifier.height(12.dp))
            AnimatedContent(
                targetState = week,
                transitionSpec = {
                    val forward = targetState > initialState
                    val duration = if (motionTokens.enabled) motionTokens.durationMediumMs else 0
                    val easing = motionTokens.easing.toComposeEasing()
                    (slideInHorizontally(
                        animationSpec = tween<IntOffset>(durationMillis = duration, easing = easing),
                    ) { if (forward) it / 5 else -it / 5 } + fadeIn(
                        tween<Float>(durationMillis = duration, easing = easing),
                    )) togetherWith
                        (slideOutHorizontally(
                            animationSpec = tween<IntOffset>(durationMillis = duration, easing = easing),
                        ) { if (forward) -it / 5 else it / 5 } + fadeOut(
                            tween<Float>(durationMillis = duration, easing = easing),
                        ))
                },
                label = "timetable_week",
            ) { animatedWeek ->
                val animatedStart = startOfWeek(animatedWeek)
                val animatedEnd = startOfWeek(animatedWeek + 1) - 1
                val animatedEvents by remember(service, animatedStart, animatedEnd, refreshTick) {
                    service?.getEventsDuringWithColor(animatedStart, animatedEnd)
                        ?: androidx.lifecycle.MutableLiveData(emptyList<EventItem>())
                }.observeAsState(emptyList())
                val animatedIsCurrentWeek = remember(animatedStart) {
                    System.currentTimeMillis() in animatedStart..animatedEnd
                }
                val groupsByDay = remember(animatedEvents, animatedStart, zone) {
                    val monday = timetableStartDate(anchor, animatedWeek, zone)
                    List(7) { day ->
                        groupTimetableIntervals(timetableDayIntervals(animatedEvents, monday.plusDays(day.toLong()), zone))
                    }
                }
        Row(Modifier.fillMaxWidth().height(hourHeight * 14).graphicsLayer { translationX = gridSpring }) {
            Column(Modifier.width(48.dp)) {
                repeat(14) { index ->
                    Box(Modifier.fillMaxWidth().height(hourHeight), contentAlignment = Alignment.TopStart) {
                        Text("${index + 8}:00", color = shellTertiary(), fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val lineColor = if (isAppleGlass && !isDark) {
                    Color(0xFF71869C).copy(alpha = 0.32f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                }
                val halfLineColor = if (isAppleGlass && !isDark) {
                    Color(0xFF8EA1B5).copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                }
                Canvas(Modifier.fillMaxSize()) {
                    val sectionWidth = size.width / 7f
                    if (!isAppleGlass && animatedIsCurrentWeek) {
                        drawRect(
                            color = Color(0x0D000000),
                            topLeft = Offset(sectionWidth * todayIndex, 0f),
                            size = Size(sectionWidth, size.height),
                        )
                    }
                    val hourPx = hourHeight.toPx()
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(20f, 20f), 0f)
                    for (hour in 0 until 14) {
                        val halfY = hourPx * hour + hourPx * 0.5f
                        drawLine(
                            color = halfLineColor,
                            start = Offset(0f, halfY),
                            end = Offset(size.width, halfY),
                            strokeWidth = 1f,
                        )
                    }
                    for (hour in 0..14) {
                        val y = hourPx * hour
                        drawLine(
                            color = lineColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f,
                            pathEffect = dashEffect,
                        )
                    }
                }
                Row(Modifier.fillMaxSize()) {
                    repeat(7) { dayIndex ->
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            groupsByDay[dayIndex].forEach { group ->
                                val item = group.values.first()
                                val top = ((group.start - GRID_START_MINUTE) / 60f) * hourHeight.value
                                val height = ((group.end - group.start) / 60f) * hourHeight.value
                                var showActions by remember(group.values.map { it.id }) { mutableStateOf(false) }
                                val conflicts = group.values.size - 1
                                val courseTint = if (item.color != 0) Color(item.color) else Color(0xFFC24C8C)
                                val cardShape = hitaStyleCardShape(12.dp, 10.dp)
                                val titleColor = if (conflicts > 0) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else if (isAppleGlass) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
                                } else {
                                    val effectiveBg = courseTint.compositeOver(MaterialTheme.colorScheme.surface)
                                    contrastTextColor(effectiveBg)
                                }
                                val subtitleColor = if (isAppleGlass) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                                } else {
                                    titleColor.copy(alpha = 0.82f)
                                }
                                val cardFillBrush = if (style == "p5") {
                                    SolidColor(courseTint)
                                } else {
                                    Brush.verticalGradient(
                                        listOf(courseTint.copy(alpha = 0.76f), courseTint),
                                    )
                                }
                                val hasPlace = !item.place.isNullOrBlank()
                                val showPlace = conflicts == 0 && hasPlace && height >= 28f
                                val lengthScale = when {
                                    item.name.length <= 4 -> 1.15f
                                    item.name.length <= 6 -> 0.92f
                                    item.name.length <= 8 -> 0.75f
                                    else -> 0.62f
                                }
                                val placeReserveDp = if (showPlace) 14f else 0f
                                val titleAvailableDp = (height - 6f - placeReserveDp).coerceAtLeast(8f)
                                val maxTitleFromSpace = (titleAvailableDp / 1.2f).coerceAtMost(16f)
                                val titleFontSize = (13f * lengthScale)
                                    .coerceIn(7f, maxTitleFromSpace.coerceAtLeast(7f)).sp
                                val maxTitleLines = when {
                                    height < 40f -> 1
                                    height < 60f -> 2
                                    else -> 3
                                }
                                Box(
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 2.dp)
                                        .offset(y = top.dp)
                                        .height(height.dp)
                                        .then(
                                            if (conflicts > 0) {
                                                Modifier.clip(cardShape)
                                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                            } else if (isAppleGlass) {
                                                Modifier.clip(cardShape).hitaCourseCrystalGlassModifier(
                                                    shape = cardShape,
                                                    tint = courseTint,
                                                    gradientEnabled = true,
                                                    opacity = 1f,
                                                )
                                            } else {
                                                Modifier
                                                    .hitaGlassCardModifier(cardShape, elevation = 8.dp, edgeTint = courseTint)
                                                    .clip(cardShape)
                                                    .background(cardFillBrush)
                                            }
                                        )
                                        .combinedClickable(
                                            onClickLabel = if (conflicts > 0) "查看冲突课程" else "查看课程详情",
                                            onLongClickLabel = "课程快捷操作",
                                            onClick = { onOpenEvent(group.values) },
                                            onLongClick = {
                                                hostFeedback?.haptic(HapticType.LIGHT)
                                                showActions = true
                                            },
                                        ),
                                ) {
                                    Box(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 3.dp)) {
                                        if (showPlace) {
                                            Text(
                                                item.place ?: "",
                                                color = subtitleColor,
                                                fontSize = 9.5.sp,
                                                lineHeight = 11.sp,
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                                            )
                                        }
                                        Column(
                                            Modifier.fillMaxSize().padding(bottom = if (showPlace) 13.dp else 0.dp),
                                            verticalArrangement = Arrangement.Center,
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Text(
                                                if (conflicts > 0) "冲突 +$conflicts" else item.name,
                                                color = titleColor,
                                                fontSize = titleFontSize,
                                                lineHeight = (titleFontSize.value * 1.2f).sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
                                                textAlign = TextAlign.Center,
                                                maxLines = maxTitleLines,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                    DropdownMenu(expanded = showActions, onDismissRequest = { showActions = false }) {
                                        DropdownMenuItem(
                                            text = { Text(if (conflicts == 0) "查看详情" else "查看全部 ${group.values.size} 门课程") },
                                            onClick = { showActions = false; onOpenEvent(group.values) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("复制时间地点") },
                                            onClick = {
                                                showActions = false
                                                val time = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                                                val shortTime = SimpleDateFormat("HH:mm", Locale.CHINA)
                                                val text = group.values.joinToString("\n") { event ->
                                                    "${event.name} ${time.format(event.from)}–${shortTime.format(event.to)}" +
                                                        event.place?.takeUnless(String::isBlank)?.let { " · $it" }.orEmpty()
                                                }
                                                context.getSystemService(android.content.ClipboardManager::class.java)
                                                    ?.setPrimaryClip(android.content.ClipData.newPlainText("课程时间地点", text))
                                                if (android.os.Build.VERSION.SDK_INT < 33) {
                                                    android.widget.Toast.makeText(context, "已复制时间地点", android.widget.Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
            }
            Spacer(Modifier.navigationBarsPadding().height(96.dp))
        }
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 78.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (timetable == null && events.isEmpty()) {
                Button(
                    onClick = {
                        (context.applicationContext as? HApplication)?.pluginHost
                            ?.service(com.stupidtree.hita.api.HostUiService.KEY)
                            ?.openImportTimetable(context)
                    },
                    shape = CircleShape,
                ) {
                    Text("从教务导入课表")
                }
            }
            if (changeCount > 0) {
                TimetableChangePill(changeCount) {
                    pendingSnapshot?.let {
                        snapshotStore.save(snapshotKey, it)
                        baseline = it
                    }
                    pendingSnapshot = null
                    changeCount = 0
                }
            }
            if (showEveningHint) {
                TimetableEveningHintPill {
                    hintScope.launch { gridScroll.animateScrollTo(gridScroll.maxValue) }
                }
            }
        }
        }
    }
    if (showHistory && historyEnabled) {
        TimetableHistoryDialog(
            versions = historyVersions,
            currentEvents = historyEvents,
            onDismiss = { showHistory = false },
            onRestore = { version ->
                historyScope.launch {
                    val current = timetable ?: return@launch
                    val svc = service ?: return@launch
                    val all = withContext(Dispatchers.IO) {
                        TimetableHistoryDiff.eventsFor(
                            current.id,
                            svc.getEventsDuringSync(
                                current.startTime.time,
                                current.endTime.time.coerceAtLeast(
                                    current.startTime.time + 20L * 7 * 24 * 3600 * 1000,
                                ),
                            ),
                        )
                    }
                    val versions = withContext(Dispatchers.IO) {
                        historyStore.record(current.id, all, "RESTORE_BACKUP")
                        historyStore.record(current.id, version.events, "RESTORE")
                        svc.actionDeleteEvents(all)
                        svc.actionAddEvents(version.events)
                        historyStore.versions(current.id)
                    }
                    historyEvents = version.events
                    historyVersions = versions
                    showHistory = false
                }
            },
        )
    }
}

@Composable
private fun TimetableChangePill(count: Int, onDismiss: () -> Unit) {
    TimetableHintPill(
        icon = R.drawable.ic_baseline_settings_backup_restore_24,
        text = "课表已更新 · $count 处调整",
        onClick = onDismiss,
    )
}

@Composable
private fun TimetableEveningHintPill(onClick: () -> Unit) {
    TimetableHintPill(
        icon = R.drawable.ic_moon,
        text = "还有更多课程",
        onClick = onClick,
    )
}

@Composable
private fun TimetableHintPill(icon: Int, text: String, onClick: () -> Unit) {
    val pillBg = if (hitaIsAppleGlassSurface() && HitaTheme.isDark) {
        Color(0xFF1A222E).copy(alpha = 0.92f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(pillBg)
            .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun minuteOfDay(time: Long): Int {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = time
    return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
}

private fun currentWeekMondayMillis(): Long {
    val calendar = java.util.Calendar.getInstance()
    calendar.add(java.util.Calendar.DAY_OF_YEAR, 1 - dayOfWeek(calendar.timeInMillis))
    calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
    calendar.set(java.util.Calendar.MINUTE, 0)
    calendar.set(java.util.Calendar.SECOND, 0)
    calendar.set(java.util.Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun dayOfWeek(time: Long): Int {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = time
    return when (c.get(java.util.Calendar.DAY_OF_WEEK)) {
        java.util.Calendar.SUNDAY -> 7
        else -> c.get(java.util.Calendar.DAY_OF_WEEK) - 1
    }
}

@Composable
private fun MorePage(
    service: TimetableService?,
    feedback: FeedbackService?,
    authRevision: Int,
    onOpenAccount: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenAppearance: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("local_eas_token", android.content.Context.MODE_PRIVATE) }
    val easAuth = remember(context) {
        (context.applicationContext as? HApplication)?.pluginHost
            ?.service(com.stupidtree.hita.api.EasAuthService.KEY)
    }
    val easAccount = remember(authRevision) { EasContracts.account(context) }
    val loggedIn = remember(authRevision, easAccount) {
        easAccount.loggedIn || (easAuth?.isLogin() == true)
    }
    val userName = remember(authRevision, easAccount, loggedIn) {
        easAuth?.accountName()?.takeIf { it.isNotBlank() }
            ?: easAccount.displayName?.takeIf { it.isNotBlank() }
            ?: if (loggedIn) {
                prefs.getString("name", null)?.takeIf { it.isNotBlank() }
                    ?: prefs.getString("username", null)?.takeIf { it.isNotBlank() }
                    ?: "已登录教务"
            } else {
                null
            }
    }
    val userSubtitle = remember(authRevision, easAccount, loggedIn) {
        val id = easAuth?.accountSubtitle()?.takeIf { it.isNotBlank() }
            ?: easAccount.subtitle?.takeIf { it.isNotBlank() }
            ?: easAccount.studentId?.takeIf { it.isNotBlank() }
            ?: prefs.getString("stuId", null)?.takeIf { it.isNotBlank() }
        val grade = easAccount.grade?.takeIf { it.isNotBlank() }
            ?: prefs.getString("grade", null)?.takeIf(String::isNotBlank)
            ?: id?.take(4)?.takeIf { it.length == 4 }?.plus("级")
        val details = listOf(
            easAccount.school?.takeIf { it.isNotBlank() } ?: prefs.getString("school", null),
            easAccount.major?.takeIf { it.isNotBlank() } ?: prefs.getString("major", null),
            grade,
        ).filterNotNull().filter(String::isNotBlank).joinToString(" · ")
        listOfNotNull(id, details.takeIf { it.isNotBlank() })
            .joinToString("\n")
            .takeIf { it.isNotBlank() }
            ?: if (loggedIn) "教务会话已连接" else null
    }
    val timetableCountLive = remember(service) {
        service?.getTimetableCount() ?: androidx.lifecycle.MutableLiveData(0)
    }
    val timetableCount by timetableCountLive.observeAsState(0)
    fun open(className: String?) {
        if (className.isNullOrBlank()) return
        runCatching {
            context.startActivity(
                android.content.Intent().setClassName(context, className)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    fun withEas(
        onFallback: (() -> Unit)? = null,
        action: (com.stupidtree.hita.api.EasUiService, androidx.fragment.app.FragmentActivity) -> Unit,
    ) {
        val activity = context as? androidx.fragment.app.FragmentActivity
        val eas = EasContracts.ui(context)
        when {
            activity != null && eas != null -> action(eas, activity)
            onFallback != null -> onFallback()
            else -> android.widget.Toast.makeText(context, "EAS 插件未安装", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun openAccount() = onOpenAccount()
    fun openPlugin(id: String, args: android.os.Bundle? = null) {
        val installed = runCatching {
            com.stupidtree.hitax.uiplugin.UiPluginManager(context).enabled().any { it.id == id }
        }.getOrDefault(false)
        if (!installed) {
            val record = com.stupidtree.hitax.uiplugin.UiPluginStore.find(context, id)
            val disabled = record != null &&
                com.stupidtree.hitax.uiplugin.UiPluginStore.isDisabled(context, id)
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(if (disabled) "插件已停用" else "插件未安装")
                .setMessage(
                    if (disabled) "$id\n是否前往插件市场启用？"
                    else "$id\n是否前往插件市场安装？",
                )
                .setPositiveButton(if (disabled) "启用" else "安装") { _, _ ->
                    context.startActivity(
                        com.stupidtree.hitax.market.PluginMarketActivity.intent(
                            context,
                            id,
                            autoInstall = !disabled,
                        ),
                    )
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }
        runCatching {
            context.startActivity(
                android.content.Intent(context, com.stupidtree.hitax.uiplugin.PluginUiActivity::class.java)
                    .putExtra(com.stupidtree.hitax.uiplugin.PluginUiActivity.EXTRA_PLUGIN_ID, id)
                    .putExtra(com.stupidtree.hitax.uiplugin.PluginUiActivity.EXTRA_ARGUMENTS, args)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    val reminderStore = remember {
        com.stupidtree.hitax.data.source.preference.CourseReminderStore.getInstance(context)
    }
    var reminderEnabled by remember { mutableStateOf(reminderStore.isEnabled()) }
    var reminderMinutes by remember { mutableIntStateOf(reminderStore.getReminderMinutes()) }
    var endReminderEnabled by remember { mutableStateOf(reminderStore.isEndReminderEnabled()) }
    val android33 = remember(context) {
        com.stupidtree.hitax.market.PresetStateStore.activeId(context)
            ?.startsWith("hita-android-3.3.") == true
    }
    fun reminderSummary(): String {
        val base = context.getString(R.string.course_reminder_lead_summary, reminderMinutes)
        return if (android33 && endReminderEnabled) "$base · 下课前提醒" else base
    }
    var showReminderConfig by remember { mutableStateOf(false) }
    var showMoreFeaturesDialog by remember { mutableStateOf(false) }

    var usageEnabled by remember {
        mutableStateOf(com.stupidtree.hitax.data.source.preference.UsageStatsStore.isEnabled(context))
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            reminderStore.setEnabled(true)
            com.stupidtree.hitax.data.work.CourseReminderScheduler.autoSchedule(context)
            com.stupidtree.hitax.data.work.ExamReminderScheduler.autoSchedule(context)
            reminderEnabled = true
            android.widget.Toast.makeText(context, "课程提醒已开启（${reminderSummary()}）", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            reminderEnabled = false
            android.widget.Toast.makeText(context, "需要通知权限才能发送课程提醒", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    fun setReminder(enabled: Boolean) {
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        reminderStore.setEnabled(enabled)
        com.stupidtree.hitax.data.work.CourseReminderScheduler.autoSchedule(context)
        com.stupidtree.hitax.data.work.ExamReminderScheduler.autoSchedule(context)
        reminderEnabled = enabled
        android.widget.Toast.makeText(
            context,
            if (enabled) "课程提醒已开启（${reminderSummary()}）" else "课程提醒已关闭",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }
    val endReminderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            reminderStore.setEndReminderEnabled(true)
            com.stupidtree.hitax.data.work.CourseReminderScheduler.autoSchedule(context)
            com.stupidtree.hitax.data.work.ExamReminderScheduler.autoSchedule(context)
            endReminderEnabled = true
            android.widget.Toast.makeText(context, "下课前提醒已开启（默认提前5分钟）", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            endReminderEnabled = false
            android.widget.Toast.makeText(context, "需要通知权限才能发送下课前提醒", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    fun setEndReminder(enabled: Boolean) {
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            endReminderLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        reminderStore.setEndReminderEnabled(enabled)
        com.stupidtree.hitax.data.work.CourseReminderScheduler.autoSchedule(context)
        com.stupidtree.hitax.data.work.ExamReminderScheduler.autoSchedule(context)
        endReminderEnabled = enabled
        android.widget.Toast.makeText(
            context,
            if (enabled) "下课前提醒已开启（默认提前5分钟）" else "下课前提醒已关闭",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }
    val calendarScope = androidx.compose.runtime.rememberCoroutineScope()
    val syncTimetableService = remember { com.stupidtree.hitax.HitaServices.timetable(context) }
    val syncTimetable by (
        remember {
            syncTimetableService?.getRecentTimetable()
                ?: androidx.lifecycle.MutableLiveData(null)
        }
    ).observeAsState(null)
    fun runCalendarSync() {
        val service = syncTimetableService
        val timetable = syncTimetable
        if (service == null || timetable == null) {
            android.widget.Toast.makeText(context, "还没有可同步的课表", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        calendarScope.launch {
            val events = withContext(Dispatchers.IO) {
                service.getEventsDuringSync(
                    timetable.startTime.time,
                    timetable.endTime.time.coerceAtLeast(
                        timetable.startTime.time + 20L * 7 * 24 * 3600 * 1000,
                    ),
                )
            }
            val result = withContext(Dispatchers.IO) {
                com.stupidtree.hitax.calendar.CalendarSyncRepository(context)
                    .sync(timetable.id, timetable.name, events)
            }
            val message = when (result) {
                is com.stupidtree.hitax.calendar.CalendarSyncRepository.Result.Success ->
                    "已同步到系统日历：新增 ${result.inserted}，更新 ${result.updated}，删除 ${result.deleted}"
                com.stupidtree.hitax.calendar.CalendarSyncRepository.Result.PermissionDenied ->
                    "需要日历读写权限"
                com.stupidtree.hitax.calendar.CalendarSyncRepository.Result.NoWritableCalendar ->
                    "本机没有可写日历账户，请先在系统日历里添加账户"
                is com.stupidtree.hitax.calendar.CalendarSyncRepository.Result.Failed ->
                    "同步失败：${result.message}"
            }
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) runCalendarSync()
        else android.widget.Toast.makeText(context, "需要日历读写权限才能同步", android.widget.Toast.LENGTH_LONG).show()
    }
    fun requestCalendarSync() {
        val permissions = arrayOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        if (permissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        ) {
            runCalendarSync()
        } else {
            calendarPermissionLauncher.launch(permissions)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())
        .padding(start = 16.dp, end = 16.dp, top = 14.dp).navigationBarsPadding().padding(bottom = 112.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "更多",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
                modifier = Modifier.weight(1f),
            )
            val isNight = (context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val theme = (context.applicationContext as HApplication).pluginHost
                .service(com.stupidtree.hita.api.ThemeController.KEY)
            Row(Modifier.offset(x = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { theme?.setNightMode(!isNight) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_moon_auto),
                        contentDescription = "切换深浅色",
                        tint = shellSecondary(),
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Default.Menu, contentDescription = "打开抽屉", tint = shellSecondary())
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        val accountShape = hitaStyleCardShape(22.dp, 12.dp)
        Card(
            shape = accountShape,
            colors = hitaGlassCardColors(),
            border = hitaGlassCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth()
                .hitaGlassCardModifier(accountShape, 10.dp)
                .clickable { openAccount() },
        ) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (userName == null) {
                    Box(
                        modifier = Modifier.size(40.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    Image(
                        painter = painterResource(R.drawable.place_holder_avatar),
                        contentDescription = null,
                        modifier = Modifier.size(40.dp).clip(CircleShape),
                    )
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        userName ?: "未登录教务",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        userSubtitle ?: if (userName == null) "点击进行教务登录" else "",
                        color = shellSecondary(),
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
                    contentDescription = null,
                    tint = shellTertiary(),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        val managerShape = hitaStyleCardShape(22.dp, 12.dp)
        Card(
            shape = managerShape,
            colors = hitaGlassCardColors(),
            border = hitaGlassCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth().height(80.dp)
                .hitaGlassCardModifier(managerShape, 10.dp)
                .clickable {
                    com.stupidtree.hitax.utils.ActivityUtils.startTimetableManager(context)
                },
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_list),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("课表管理", color = shellSecondary(), fontSize = 12.sp, maxLines = 1)
                    Text(
                        if ((timetableCount ?: 0) == 0) "无课表" else "共${timetableCount}个课表",
                        fontSize = 14.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (android33 && userName != null) {
            MoreGroup("扩展") {
                MoreRow("校园卡", "余额与消费流水", R.drawable.ic_bx_credit) {
                    openPlugin(
                        "com.stupidtree.hita.ui.campus",
                        android.os.Bundle().apply { putString("target", "card"); putString("title", "校园卡") },
                    )
                }
                MoreRow("静音仓", "空间与预约", R.drawable.ic_baseline_access_time_24) {
                    openPlugin(
                        "com.stupidtree.hita.ui.campus",
                        android.os.Bundle().apply { putString("target", "pod"); putString("title", "静音仓") },
                    )
                }
                MoreRow("图书馆", "智慧墙与研习间", R.drawable.ic_baseline_search_24) {
                    openPlugin(
                        "com.stupidtree.hita.ui.campus",
                        android.os.Bundle().apply { putString("target", "library"); putString("title", "大学城图书馆") },
                    )
                }
                MoreRow("实验中心", "实验课进度", R.drawable.ic_circle_done) {
                    openPlugin(
                        "com.stupidtree.hita.ui.campus",
                        android.os.Bundle().apply { putString("target", "lab"); putString("title", "实验中心") },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        MoreGroup("教务功能") {
            MoreRow("考试", icon = R.drawable.ic_baseline_today_24) {
                context.startActivity(
                    android.content.Intent(context, ShellExamActivity::class.java),
                )
            }
            MoreRow("成绩管理", icon = R.drawable.ic_baseline_format_list_bulleted_24) {
                withEas(onFallback = { openPlugin("com.stupidtree.hita.ui.score") }) { eas, activity ->
                    eas.openScores(activity)
                }
            }
            MoreRow("个人成绩明细", "成绩状态 · 分项得分 · 权重折算", R.drawable.ic_baseline_format_list_bulleted_24) {
                context.startActivity(
                    android.content.Intent(context, ShenzhenGradeDetailActivity::class.java),
                )
            }
            MoreRow("空教室", icon = R.drawable.ic_baseline_location_city_24) {
                withEas(
                    onFallback = {
                        openPlugin(
                            "com.stupidtree.hita.ui.eas",
                            android.os.Bundle().apply { putString("section", "rooms") },
                        )
                    },
                ) { eas, activity -> eas.openClassroom(activity) }
            }
            MoreRow("培养方案", "完成度 · 学分类别 · 培养课组", R.drawable.ic_baseline_format_list_bulleted_24) {
                openPlugin("com.stupidtree.hita.ui.training")
            }
            MoreRow("深圳课程浏览", "教务选课池 · 全校课表（需 Web 登录）", R.drawable.ic_baseline_search_24) {
                openPlugin("com.stupidtree.hita.ui.community")
            }
        }
        Spacer(Modifier.height(8.dp))
        MoreGroup("课程资源") {
            MoreRow("查询资源", "查询三个校区的课程资料", R.drawable.ic_baseline_search_24) {
                open("com.stupidtree.hitax.ui.search.SearchActivity")
            }
            MoreRow("提交课程资料 PR", "欢迎关注 HITCS 和 HOA，谢谢喵", R.drawable.ic_baseline_edit_24) {
                val service = com.stupidtree.hitax.HitaServices.resourceUi(context)
                if (service == null) {
                    android.widget.Toast.makeText(context, "课程资源插件未安装", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    service.openSearch(context, null, submit = true)
                }
            }
            MoreRow("实用网址", "常用校内网站，点按打开", R.drawable.ic_baseline_link_24) {
                openPlugin("com.stupidtree.hita.ui.links")
            }
        }
        Spacer(Modifier.height(8.dp))
        MoreGroup("设置") {
            MoreRow(
                title = "课程提醒",
                subtitle = reminderSummary(),
                icon = R.drawable.ic_baseline_access_alarm_24,
                trailing = {
                    Switch(checked = reminderEnabled, onCheckedChange = { setReminder(it) })
                },
            ) { showReminderConfig = true }
            MoreRow(
                "实时课程",
                "上课前10分钟显示课程状态",
                R.drawable.ic_baseline_access_time_24,
            ) { com.stupidtree.hitax.livecourse.LiveCourseSettingsActivity.open(context) }
            MoreToggleRow(
                "使用统计",
                "匿名统计功能使用情况，帮助改进应用",
                R.drawable.ic_info,
                usageEnabled,
            ) { enabled ->
                com.stupidtree.hitax.data.source.preference.UsageStatsStore.setEnabled(context, enabled)
                usageEnabled = enabled
            }
            MoreRow(
                "更多功能",
                "外观 · 日历同步 · 音效与扩展",
                R.drawable.ic_menu_settings,
            ) { showMoreFeaturesDialog = true }
            MoreRow("公告", "版本更新 · 服务与故障通知", R.drawable.ic_menu_settings) {
                openPlugin("com.stupidtree.hita.ui.announcement")
            }
            MoreRow("插件市场", "切换整合包、安装或停用插件", R.drawable.ic_menu_settings) {
                context.startActivity(
                    android.content.Intent(
                        context,
                        com.stupidtree.hitax.market.PluginMarketActivity::class.java,
                    ),
                )
            }
        }
    }
    if (showReminderConfig) {
        val options = com.stupidtree.hitax.data.source.preference.CourseReminderStore.REMINDER_MINUTE_OPTIONS
        AlertDialog(
            onDismissRequest = { showReminderConfig = false },
            title = { Text("课程提醒设置") },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        context.getString(R.string.course_reminder_lead_title),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(Modifier.selectableGroup()) {
                        options.forEach { minutes ->
                            Row(
                                Modifier.fillMaxWidth().height(44.dp)
                                    .selectable(
                                        selected = minutes == reminderMinutes,
                                        role = androidx.compose.ui.semantics.Role.RadioButton,
                                        onClick = {
                                            if (minutes != reminderMinutes) {
                                                reminderStore.setReminderMinutes(minutes)
                                                reminderMinutes = reminderStore.getReminderMinutes()
                                                com.stupidtree.hitax.data.work.CourseReminderScheduler.refreshStart(context)
                                            }
                                        },
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.RadioButton(
                                    selected = minutes == reminderMinutes,
                                    onClick = null,
                                )
                                Text(context.getString(R.string.course_reminder_lead_option, minutes))
                            }
                        }
                    }
                    if (android33) {
                        HorizontalDivider()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable { setEndReminder(!endReminderEnabled) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("下课前提醒", fontSize = 14.sp)
                                Text(
                                    "下课前5分钟提醒",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                )
                            }
                            Switch(checked = endReminderEnabled, onCheckedChange = { setEndReminder(it) })
                        }
                    }
                    HorizontalDivider()
                    OutlinedButton(
                        onClick = {
                            showReminderConfig = false
                            context.startActivity(
                                android.content.Intent(
                                    context,
                                    com.stupidtree.hitax.reminder.NotificationPreferencesActivity::class.java,
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("通知渠道")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReminderConfig = false }) { Text("完成") }
            },
        )
    }
    if (showMoreFeaturesDialog) {
        AlertDialog(
            onDismissRequest = { showMoreFeaturesDialog = false },
            title = { Text("更多功能") },
            text = {
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MoreRow(
                        "外观自定义",
                        "主题色、卡片圆角与底栏图标",
                        R.drawable.ic_baseline_color_lens_24,
                        horizontalPadding = 0.dp,
                    ) {
                        showMoreFeaturesDialog = false
                        onOpenAppearance()
                    }
                    MoreRow(
                        "应用设置",
                        "外观、字体与界面",
                        R.drawable.ic_menu_settings,
                        horizontalPadding = 0.dp,
                    ) {
                        showMoreFeaturesDialog = false
                        openPlugin("com.stupidtree.hita.ui.appearance")
                    }
                    if (android33) {
                        MoreRow(
                            "同步到系统日历",
                            "将教务课程写入本机日历",
                            R.drawable.ic_baseline_date_range_24,
                            horizontalPadding = 0.dp,
                        ) {
                            showMoreFeaturesDialog = false
                            requestCalendarSync()
                        }
                    }
                    MoreRow(
                        "通知渠道",
                        "课程、成绩与待办通知的声音和震动",
                        R.drawable.ic_baseline_access_alarm_24,
                        horizontalPadding = 0.dp,
                    ) {
                        showMoreFeaturesDialog = false
                        context.startActivity(
                            android.content.Intent(
                                context,
                                com.stupidtree.hitax.reminder.NotificationPreferencesActivity::class.java,
                            ),
                        )
                    }
                    MoreRow(
                        "清除使用统计",
                        "删除本机事件队列与匿名安装 ID",
                        R.drawable.ic_baseline_delete_24,
                        horizontalPadding = 0.dp,
                    ) {
                        com.stupidtree.hitax.analytics.UsageAnalytics.clear(context)
                        android.widget.Toast.makeText(context, "使用统计已清除", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    if (android33 && userName == null) {
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Text(
                            "校园服务扩展",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                        MoreRow("校园卡", "余额与消费流水", R.drawable.ic_bx_credit, horizontalPadding = 0.dp) {
                            showMoreFeaturesDialog = false
                            openPlugin(
                                "com.stupidtree.hita.ui.campus",
                                android.os.Bundle().apply { putString("target", "card"); putString("title", "校园卡") },
                            )
                        }
                        MoreRow("静音仓", "空间与预约", R.drawable.ic_baseline_access_time_24, horizontalPadding = 0.dp) {
                            showMoreFeaturesDialog = false
                            openPlugin(
                                "com.stupidtree.hita.ui.campus",
                                android.os.Bundle().apply { putString("target", "pod"); putString("title", "静音仓") },
                            )
                        }
                        MoreRow("图书馆", "智慧墙与研习间", R.drawable.ic_baseline_search_24, horizontalPadding = 0.dp) {
                            showMoreFeaturesDialog = false
                            openPlugin(
                                "com.stupidtree.hita.ui.campus",
                                android.os.Bundle().apply { putString("target", "library"); putString("title", "大学城图书馆") },
                            )
                        }
                        MoreRow("实验中心", "实验课进度", R.drawable.ic_circle_done, horizontalPadding = 0.dp) {
                            showMoreFeaturesDialog = false
                            openPlugin(
                                "com.stupidtree.hita.ui.campus",
                                android.os.Bundle().apply { putString("target", "lab"); putString("title", "实验中心") },
                            )
                        }
                    }
                    if (feedback != null) {
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        MoreFeedbackSettings(feedback, horizontalPadding = 0.dp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoreFeaturesDialog = false }) { Text("关闭") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EasLoginDialog(
    auth: com.stupidtree.hita.api.EasAuthService,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
    onWebLogin: () -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var campusId by remember { mutableStateOf(CampusCatalog.default.id) }
    val campus = CampusCatalog.byId(campusId) ?: CampusCatalog.default
    var agreed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf<androidx.lifecycle.LiveData<com.stupidtree.component.data.DataState<Boolean>>?>(null) }
    val fallback = remember { androidx.lifecycle.MutableLiveData<com.stupidtree.component.data.DataState<Boolean>>() }
    val result by (request ?: fallback).observeAsState()
    LaunchedEffect(result) {
        val state = result ?: return@LaunchedEffect
        if (state.state == com.stupidtree.component.data.DataState.STATE.SUCCESS && state.data == true) {
            onSuccess()
        } else {
            val message = state.message.orEmpty()
            error = when {
                message.contains("timeout", ignoreCase = true) ||
                    message.contains("timed out", ignoreCase = true) ->
                    "网络超时，请检查校园网或 VPN 后重试"
                message.isBlank() -> "登录失败，请检查账号密码"
                else -> message
            }
            loading = false
        }
    }
    ModalBottomSheet(
        onDismissRequest = { if (!loading) onDismiss() },
        containerColor = if (isSystemInDarkTheme()) Color(0xFF121923) else Color(0xFFF7FAFF),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("教务认证", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("请登录教务账号以继续", fontSize = 16.sp, color = shellSecondary())
                }
                Button(
                    onClick = {
                        loading = true
                        error = null
                        request = auth.login(username.trim(), password)
                    },
                    enabled = !loading && agreed && campus.supportsApiLogin &&
                        username.isNotBlank() && password.isNotBlank(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Text(if (loading) "登录中…" else "API 登录", fontSize = 18.sp)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CampusCatalog.all.forEachIndexed { index, provider ->
                    if (index > 0) Spacer(Modifier.width(12.dp))
                    androidx.compose.material3.RadioButton(
                        selected = campus.id == provider.id,
                        onClick = { campusId = provider.id },
                        enabled = !loading,
                    )
                    Text(provider.displayName, fontSize = 14.sp, modifier = Modifier.padding(start = 2.dp))
                }
            }
            campus.unavailableNote?.let {
                Text(
                    it,
                    fontSize = 12.sp,
                    color = shellSecondary(),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (campus.supportsApiLogin) {
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                singleLine = true,
                label = { Text("学号 / 用户名") },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                singleLine = true,
                label = { Text("密码") },
                enabled = !loading,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            }
            androidx.compose.material3.OutlinedButton(
                onClick = onWebLogin,
                enabled = !loading,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Text("使用统一身份认证网页登录")
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(
                    checked = agreed,
                    onCheckedChange = { agreed = it },
                    enabled = !loading,
                )
                Text("登录即表示同意用户协议与隐私政策", fontSize = 12.sp, color = shellSecondary())
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss, enabled = !loading) { Text("稍后") }
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        }
    }

}

@Composable
internal fun MoreFeedbackSettings(
    feedback: FeedbackService,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val settingsLive = remember(feedback) { feedback.observeSettings() }
    val settings by settingsLive.observeAsState(feedback.settings())
    var volumeDraft by remember(feedback) { mutableStateOf<Float?>(null) }

    MoreToggleRow(
        stringResource(R.string.feedback_sound),
        stringResource(R.string.feedback_sound_description),
        R.drawable.ic_menu_settings,
        settings.soundEnabled,
        horizontalPadding = horizontalPadding,
    ) { enabled ->
        feedback.updateSettings(feedback.settings().copy(soundEnabled = enabled))
        if (enabled) feedback.play(FeedbackEvent.CLICK)
    }
    MoreToggleRow(
        stringResource(R.string.feedback_haptic),
        stringResource(R.string.feedback_haptic_description),
        R.drawable.ic_menu_settings,
        settings.hapticEnabled,
        horizontalPadding = horizontalPadding,
    ) { enabled ->
        feedback.updateSettings(feedback.settings().copy(hapticEnabled = enabled))
        if (enabled) feedback.haptic(HapticType.LIGHT)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding)) {
        val volume = volumeDraft ?: settings.volume
        val label = stringResource(R.string.feedback_volume)
        Text(
            stringResource(R.string.feedback_volume_value, (volume * 100f).roundToInt()),
            fontSize = 14.sp,
        )
        Slider(
            value = volume,
            onValueChange = { volumeDraft = it },
            onValueChangeFinished = {
                volumeDraft?.let {
                    feedback.updateSettings(feedback.settings().copy(volume = it))
                    feedback.play(FeedbackEvent.CLICK)
                }
                volumeDraft = null
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
private fun MoreGroup(title: String, content: @Composable () -> Unit) {
    val groupShape = hitaStyleCardShape(22.dp, 12.dp)
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        Card(
            shape = groupShape,
            colors = hitaGlassCardColors(),
            border = hitaGlassCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth()
                .hitaGlassCardModifier(groupShape, 10.dp),
        ) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun MoreRow(
    title: String,
    subtitle: String? = null,
    icon: Int,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MoreToggleRow(
    title: String,
    subtitle: String,
    icon: Int,
    checked: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clickable { onCheckedChange(!checked) }
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun MoreCard(title: String, subtitle: String, onClick: () -> Unit) {
    val shape = hitaStyleCardShape(18.dp, 10.dp)
    Card(
        shape = shape,
        colors = hitaGlassCardColors(),
        border = hitaGlassCardBorder(),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            .hitaGlassCardModifier(shape, 6.dp),
        onClick = onClick,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Text(subtitle, color = shellSecondary(), fontSize = 12.sp)
        }
    }
}
