package com.stupidtree.hitax.shell

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.stupidtree.component.data.DataState
import com.stupidtree.hita.api.EasAuthService
import com.stupidtree.hita.api.ScoreEntry
import com.stupidtree.hita.api.ScoreReport
import com.stupidtree.hita.api.ScoreService
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.R
import com.stupidtree.hitax.data.model.eas.TermItem
import com.stupidtree.hitax.plugin.EasContracts
import com.stupidtree.hitax.shell.style.hitaGlassCardBorder
import com.stupidtree.hitax.shell.style.hitaGlassCardColors
import com.stupidtree.hitax.shell.style.hitaGlassCardModifier

/**
 * 个人成绩明细页：对齐上游 `ShenzhenGradeAnalysisActivity` 的 Material3 页面布局，
 * 通过宿主 `ScoreService` 与 `EasAuthService` 契约查询并展示课程成绩及明细。
 */
class ShenzhenGradeDetailActivity : AppCompatActivity() {

    private var refreshNonce by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        refreshNonce++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.apply {
            statusBarColor = android.graphics.Color.TRANSPARENT
            navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        val host = (application as? HApplication)?.pluginHost
        val scoreService = host?.service(ScoreService.KEY)
        val easAuth = host?.service(EasAuthService.KEY)

        setContent {
            val dark = isSystemInDarkTheme()
            LaunchedEffect(dark) {
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            HitaComposeTheme(dark = dark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    ShenzhenGradeDetailScreen(
                        scoreService = scoreService,
                        easAuth = easAuth,
                        refreshNonce = refreshNonce,
                        hasSession = {
                            easAuth?.isLogin() == true || EasContracts.account(this).loggedIn
                        },
                        onConnectWeb = ::connectWebSession,
                        onRefresh = { refreshNonce++ },
                        onClose = { finish() },
                    )
                }
            }
        }
    }

    private fun connectWebSession() {
        val webLoginClass = runCatching {
            Class.forName("com.stupidtree.hitax.ui.eas.login.ShenzhenWebLoginActivity")
        }.getOrNull()
        if (webLoginClass != null) {
            startActivity(Intent(this, webLoginClass))
            return
        }
        val easUi = EasContracts.ui(this)
        if (easUi != null) {
            easUi.openAccount(this)
        } else {
            startActivity(Intent(this, ShellEasWebLoginActivity::class.java))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShenzhenGradeDetailScreen(
    scoreService: ScoreService?,
    easAuth: EasAuthService?,
    refreshNonce: Int,
    hasSession: () -> Boolean,
    onConnectWeb: () -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val loggedIn = remember(refreshNonce, easAuth) { hasSession() }
    var selectedTerm by remember { mutableStateOf<TermItem?>(null) }
    var selectedEntry by remember { mutableStateOf<ScoreEntry?>(null) }
    var showTermPicker by remember { mutableStateOf(false) }

    BackHandler(enabled = selectedEntry != null) {
        selectedEntry = null
    }

    val termsLive: LiveData<DataState<List<TermItem>>> = remember(scoreService, loggedIn, refreshNonce) {
        if (scoreService != null && loggedIn) {
            scoreService.terms()
        } else {
            MutableLiveData()
        }
    }
    val termsState by termsLive.observeAsState()
    val terms = termsState?.data.orEmpty()

    LaunchedEffect(terms) {
        if (terms.isNotEmpty()) {
            val current = selectedTerm
            val matched = current?.let { existing ->
                terms.firstOrNull { it.yearCode == existing.yearCode && it.termCode == existing.termCode }
            }
            selectedTerm = matched ?: terms.firstOrNull { it.isCurrent } ?: terms.first()
        }
    }

    val reportLive: LiveData<DataState<ScoreReport>> = remember(scoreService, loggedIn, selectedTerm, refreshNonce) {
        val term = selectedTerm
        if (scoreService != null && loggedIn && term != null) {
            scoreService.report(term, includeResit = true)
        } else {
            MutableLiveData()
        }
    }
    val reportState by reportLive.observeAsState()

    val isNotLoggedIn = !loggedIn ||
        termsState?.state == DataState.STATE.NOT_LOGGED_IN ||
        termsState?.state == DataState.STATE.TOKEN_INVALID ||
        reportState?.state == DataState.STATE.NOT_LOGGED_IN ||
        reportState?.state == DataState.STATE.TOKEN_INVALID

    val isFailed = !isNotLoggedIn && (
        termsState?.state == DataState.STATE.FETCH_FAILED ||
            reportState?.state == DataState.STATE.FETCH_FAILED
        )

    val loading = loggedIn && scoreService != null && !isNotLoggedIn && !isFailed && (
        termsState == null ||
            termsState?.state == DataState.STATE.NOTHING ||
            (selectedTerm != null && (reportState == null || reportState?.state == DataState.STATE.NOTHING))
        )

    if (showTermPicker && terms.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showTermPicker = false },
            title = { Text("选择学期") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    terms.forEach { term ->
                        val isSelected = selectedTerm?.yearCode == term.yearCode &&
                            selectedTerm?.termCode == term.termCode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clickable {
                                    selectedTerm = term
                                    showTermPicker = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(formatFullTermName(term), fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTermPicker = false }) { Text("取消") }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding(),
    ) {
        TopAppBar(
            title = {
                Text(
                    text = selectedEntry?.courseName ?: "个人成绩明细",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        if (selectedEntry != null) selectedEntry = null else onClose()
                    },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
                        contentDescription = "返回",
                        modifier = Modifier.rotate(180f),
                    )
                }
            },
            actions = {
                IconButton(onClick = onRefresh) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            painterResource(R.drawable.ic_baseline_settings_backup_restore_24),
                            contentDescription = "刷新",
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
        )

        when {
            scoreService == null -> StateCard(
                message = "教务服务暂不可用，请确认已安装教务插件",
                action = null,
                onAction = null,
            )
            isNotLoggedIn -> StateCard(
                message = termsState?.message?.takeIf { it.isNotBlank() }
                    ?: reportState?.message?.takeIf { it.isNotBlank() }
                    ?: "请先连接深圳 Web 教务",
                action = "连接 Web 教务",
                onAction = onConnectWeb,
            )
            isFailed -> StateCard(
                message = reportState?.message?.takeIf { it.isNotBlank() }
                    ?: termsState?.message?.takeIf { it.isNotBlank() }
                    ?: "数据加载失败",
                action = "重试",
                onAction = onRefresh,
            )
            selectedEntry != null -> PersonalGradeContent(entry = selectedEntry!!)
            termsState?.state == DataState.STATE.SUCCESS && selectedTerm == null -> StateCard(
                message = "没有可用学期",
                action = "刷新",
                onAction = onRefresh,
            )
            reportState?.state == DataState.STATE.SUCCESS -> CourseListContent(
                term = selectedTerm,
                entries = reportState?.data?.entries.orEmpty(),
                onSelectTerm = { showTermPicker = true },
                onCourseClick = { selectedEntry = it },
            )
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun CourseListContent(
    term: TermItem?,
    entries: List<ScoreEntry>,
    onSelectTerm: () -> Unit,
    onCourseClick: (ScoreEntry) -> Unit,
) {
    val summary = remember(entries) { computeGradeSummary(entries) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("summary") {
            GradeCard {
                Text("成绩汇总", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    GradeMetric("加权均分", summary.weightedAverage?.let(::formatGradeValue) ?: "--")
                    GradeMetric("课程数", summary.courseCount.toString())
                    GradeMetric("计入学分", formatGradeValue(summary.includedCredits))
                }
                if (!summary.hasNumericScores && entries.isNotEmpty()) {
                    Text(
                        "教务暂未返回个人数字成绩，暂时无法计算加权均分和计入学分。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
        item("term_picker") {
            OutlinedButton(onClick = onSelectTerm, modifier = Modifier.fillMaxWidth()) {
                Text(term?.let(::formatFullTermName) ?: "选择学期")
            }
            Text(
                "已公布课程可查看分项得分；提前可见和已选课程会保留在列表中。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        if (entries.isEmpty()) {
            item("empty") {
                StateCard("该学期没有可分析的课程", null, null)
            }
        }
        items(entries, key = { "${it.courseName}-${it.termName}-${it.credits}-${it.score}" }) { entry ->
            val published = isShenzhenScorePublished(entry)
            val shape = RoundedCornerShape(16.dp)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (published) 1f else 0.72f)
                    .hitaGlassCardModifier(shape)
                    .clickable(enabled = published) { onCourseClick(entry) },
                shape = shape,
                colors = hitaGlassCardColors(),
                border = hitaGlassCardBorder(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            entry.courseName.ifBlank { "未知课程" },
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        GradeStatusPill(published = published)
                    }
                    val subtitle = listOfNotNull(
                        entry.termName?.takeIf { it.isNotBlank() },
                        if (entry.credits > 0) "${entry.credits} 学分" else null,
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                    }
                    if (published) {
                        Text(
                            "我的成绩 ${formatGradeValue(entry.score.toDouble())}",
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "查看分项",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.End).padding(top = 4.dp),
                        )
                    } else {
                        Text(
                            "暂时没有可查看的成绩分项",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeStatusPill(published: Boolean) {
    val (text, color) = if (published) {
        "已公布" to MaterialTheme.colorScheme.primary
    } else {
        "已选" to MaterialTheme.colorScheme.secondary
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            color = color,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PersonalGradeContent(entry: ScoreEntry) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("overview") {
            GradeCard {
                Text("个人分项成绩", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "以下数据来自教务系统，可用于核对各分项得分及最终折算结果。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                if (isShenzhenScorePublished(entry)) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "按分项权重折算 ${formatGradeValue(entry.score.toDouble())} 分",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        item("total_component") {
            GradeCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("总评成绩", fontWeight = FontWeight.SemiBold)
                    Text("占比 100.0%")
                }
                Text(
                    if (isShenzhenScorePublished(entry)) {
                        "${formatGradeValue(entry.score.toDouble())} / 100.0"
                    } else {
                        "-- / 100.0"
                    },
                )
                if (entry.credits > 0) {
                    Text(
                        "课程学分 ${entry.credits}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        item("rule_footer") {
            Text(
                "折算规则：每项先按满分换算为百分制，再乘以该项权重；总权重不等于 100% 时归一化。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun GradeCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Card(
        modifier = Modifier.fillMaxWidth().hitaGlassCardModifier(shape),
        shape = shape,
        colors = hitaGlassCardColors(),
        border = hitaGlassCardBorder(),
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun GradeMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
}

@Composable
private fun StateCard(message: String, action: String?, onAction: (() -> Unit)?) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        GradeCard {
            Text(message)
            if (action != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                Button(onClick = onAction, modifier = Modifier.fillMaxWidth()) {
                    Text(action)
                }
            }
        }
    }
}
