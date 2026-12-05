package com.stupidtree.hitax.shell

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.CalendarContract
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.stupidtree.component.data.DataState
import com.stupidtree.hita.api.EasAuthService
import com.stupidtree.hita.api.ExamService
import com.stupidtree.hita.api.ScoreService
import com.stupidtree.hita.api.TimetableService
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.R
import com.stupidtree.hitax.data.model.eas.ExamItem
import com.stupidtree.hitax.data.model.eas.TermItem
import com.stupidtree.hitax.data.model.timetable.Timetable
import com.stupidtree.hitax.plugin.EasContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.TimeZone

/**
 * 宿主原生 Compose 考试查询页，1:1 对齐上游 `HIT-A/HITA_Android` `ExamActivity.kt`：
 * 在无独立 `EasUiService`（如 `hita-android-3.3.x` 运行时插件预设）时也能直接打开完整的考试查询页。
 */
class ShellExamActivity : AppCompatActivity() {

    private var refreshNonce by mutableIntStateOf(0)
    private var pendingCalendarExams: List<ExamItem> = emptyList()

    private val calendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        val pending = pendingCalendarExams
        pendingCalendarExams = emptyList()
        if (pending.isEmpty()) return@registerForActivityResult
        if (granted.values.all { it }) {
            syncExamsToCalendarWorker(pending)
        } else {
            Toast.makeText(this, "未授予日历权限，考试没有写入", Toast.LENGTH_LONG).show()
        }
    }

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
        val examService = host?.service(ExamService.KEY)
        val scoreService = host?.service(ScoreService.KEY)
        val easAuth = host?.service(EasAuthService.KEY)
        val timetableService = host?.service(TimetableService.KEY)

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
                    ShellExamScreen(
                        examService = examService,
                        scoreService = scoreService,
                        easAuth = easAuth,
                        timetableService = timetableService,
                        refreshNonce = refreshNonce,
                        hasSession = {
                            easAuth?.isLogin() == true || EasContracts.account(this).loggedIn
                        },
                        onBack = { finish() },
                        onRefresh = { refreshNonce++ },
                        onRelogin = ::openRelogin,
                        onSyncCalendar = ::requestCalendarSync,
                    )
                }
            }
        }
    }

    private fun openRelogin() {
        val easUi = EasContracts.ui(this)
        if (easUi != null) {
            easUi.openAccount(this)
            return
        }
        val webLoginClass = runCatching {
            Class.forName("com.stupidtree.hitax.ui.eas.login.ShenzhenWebLoginActivity")
        }.getOrNull()
        if (webLoginClass != null) {
            startActivity(Intent(this, webLoginClass))
        } else {
            startActivity(Intent(this, ShellEasWebLoginActivity::class.java))
        }
    }

    private fun requestCalendarSync(exams: List<ExamItem>) {
        if (exams.isEmpty()) {
            Toast.makeText(this, "当前没有可同步的考试", Toast.LENGTH_SHORT).show()
            return
        }
        val valid = exams.any { ShellExamModel.parseExamDateTimeRange(it.examDate, it.examTime) != null }
        if (!valid) {
            Toast.makeText(this, "考试时间格式无法识别，未写入日历", Toast.LENGTH_LONG).show()
            return
        }
        val permissions = arrayOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        if (permissions.all {
                ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
            }
        ) {
            syncExamsToCalendarWorker(exams)
        } else {
            pendingCalendarExams = exams
            calendarPermissionLauncher.launch(permissions)
        }
    }

    private fun syncExamsToCalendarWorker(exams: List<ExamItem>) {
        Thread {
            val message = runCatching {
                val calendarId = writableCalendarId()
                    ?: return@runCatching "本机没有可写日历账户，请先在系统日历里添加账户"
                var inserted = 0
                var updated = 0
                var skipped = 0
                val resolver = contentResolver
                val existing = existingCalendarExams(calendarId)
                for (exam in exams) {
                    val range = ShellExamModel.parseExamDateTimeRange(exam.examDate, exam.examTime)
                    if (range == null) {
                        skipped++
                        continue
                    }
                    val (start, end) = range
                    val key = "hita:exam:${exam.memoId}:${exam.courseName.orEmpty()}@$start"
                    val title = listOfNotNull(
                        exam.courseName?.takeIf { it.isNotBlank() },
                        exam.examType?.takeIf { it.isNotBlank() }?.let { "($it)" },
                    ).joinToString(" ").ifBlank { "考试" }
                    val values = ContentValues().apply {
                        put(CalendarContract.Events.CALENDAR_ID, calendarId)
                        put(CalendarContract.Events.TITLE, title)
                        put(CalendarContract.Events.EVENT_LOCATION, exam.examLocation.orEmpty())
                        put(CalendarContract.Events.DESCRIPTION, key)
                        put(CalendarContract.Events.DTSTART, start)
                        put(CalendarContract.Events.DTEND, end)
                        put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                    }
                    val existingId = existing[key]
                    if (existingId != null) {
                        resolver.update(
                            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingId),
                            values,
                            null,
                            null,
                        )
                        updated++
                    } else {
                        resolver.insert(CalendarContract.Events.CONTENT_URI, values)
                        inserted++
                    }
                }
                "已写入日历：新增 $inserted，更新 $updated" +
                    if (skipped > 0) "，跳过 $skipped" else ""
            }.getOrElse { error ->
                "写入日历失败：${error.message ?: error::class.java.simpleName}"
            }
            runOnUiThread {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun writableCalendarId(): Long? {
        val projection = arrayOf(CalendarContract.Calendars._ID)
        contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND " +
                "${CalendarContract.Calendars.VISIBLE} = 1",
            arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "${CalendarContract.Calendars.IS_PRIMARY} DESC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0)
        }
        return null
    }

    private fun existingCalendarExams(calendarId: Long): Map<String, Long> {
        val projection = arrayOf(CalendarContract.Events._ID, CalendarContract.Events.DESCRIPTION)
        val result = LinkedHashMap<String, Long>()
        contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
            arrayOf(calendarId.toString(), "hita:exam:%"),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val desc = cursor.getString(1) ?: continue
                result[desc] = cursor.getLong(0)
            }
        }
        return result
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShellExamScreen(
    examService: ExamService?,
    scoreService: ScoreService?,
    easAuth: EasAuthService?,
    timetableService: TimetableService?,
    refreshNonce: Int,
    hasSession: () -> Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRelogin: () -> Unit,
    onSyncCalendar: (List<ExamItem>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memoStore = remember(context) { ShellExamMemoStore(context) }
    var memos by remember { mutableStateOf(memoStore.load()) }

    val loggedIn = remember(refreshNonce, easAuth) { hasSession() }

    val termsLive: LiveData<DataState<List<TermItem>>> = remember(scoreService, loggedIn, refreshNonce) {
        if (scoreService != null && loggedIn) scoreService.terms() else MutableLiveData()
    }
    val termsState by termsLive.observeAsState()
    val terms = termsState?.data.orEmpty()
    var selectedTerm by remember { mutableStateOf<TermItem?>(null) }

    LaunchedEffect(terms) {
        if (terms.isNotEmpty()) {
            val current = selectedTerm
            val matched = current?.let { existing ->
                terms.firstOrNull { it.yearCode == existing.yearCode && it.termCode == existing.termCode }
            }
            selectedTerm = matched ?: terms.firstOrNull { it.isCurrent } ?: terms.first()
        }
    }

    val examsLive: LiveData<DataState<List<ExamItem>>> = remember(examService, loggedIn, refreshNonce) {
        if (examService != null && loggedIn) examService.exams() else MutableLiveData()
    }
    val examState by examsLive.observeAsState()

    val timetablesLive: LiveData<List<Timetable>> = remember(timetableService) {
        timetableService?.getTimetables() ?: MutableLiveData(emptyList())
    }
    val timetables by timetablesLive.observeAsState(emptyList())

    var selectedType by remember { mutableStateOf(ShellExamType.ALL) }
    var showTermPicker by remember { mutableStateOf(false) }
    var showTypePicker by remember { mutableStateOf(false) }
    var showTimetablePicker by remember { mutableStateOf(false) }
    var importInProgress by remember { mutableStateOf(false) }
    var editingMemoTarget by remember { mutableStateOf<ExamItem?>(null) }
    var showMemoEditor by remember { mutableStateOf(false) }
    var detailEntry by remember { mutableStateOf<ShellExamDisplay?>(null) }
    var deleteConfirmItem by remember { mutableStateOf<ExamItem?>(null) }

    val isNotLoggedIn = !loggedIn ||
        examState?.state == DataState.STATE.NOT_LOGGED_IN ||
        examState?.state == DataState.STATE.TOKEN_INVALID
    val isFailed = !isNotLoggedIn && examState?.state == DataState.STATE.FETCH_FAILED
    val isRefreshing = loggedIn && examService != null && !isNotLoggedIn && !isFailed &&
        (examState == null || examState?.state == DataState.STATE.NOTHING)

    val remoteExams = if (examState?.state == DataState.STATE.SUCCESS) {
        examState?.data.orEmpty()
    } else {
        emptyList()
    }
    val displayedExams = remember(remoteExams, memos, selectedTerm, selectedType) {
        ShellExamModel.mergeAndFilter(remoteExams, memos, selectedTerm, selectedType)
    }

    fun executeImportIntoTimetable(timetableId: String) {
        val service = timetableService ?: run {
            Toast.makeText(context, "课表服务暂不可用", Toast.LENGTH_SHORT).show()
            return
        }
        val items = displayedExams.map { it.item }
        if (items.isEmpty()) {
            Toast.makeText(context, "当前没有可导入的考试", Toast.LENGTH_SHORT).show()
            return
        }
        importInProgress = true
        Toast.makeText(context, "正在导入考试到课表…", Toast.LENGTH_SHORT).show()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val existing = service.getEventsDuringSync(0L, Long.MAX_VALUE)
                    val plan = ShellExamModel.planImport(items, timetableId, existing)
                    if (plan.toInsert.isNotEmpty()) {
                        service.actionAddEvents(plan.toInsert)
                    }
                    plan
                }
            }
            importInProgress = false
            val plan = result.getOrNull()
            if (plan == null) {
                Toast.makeText(context, "导入考试失败", Toast.LENGTH_LONG).show()
            } else {
                val msg = when {
                    plan.toInsert.size == plan.totalCount -> "成功导入 ${plan.toInsert.size} 场考试"
                    plan.toInsert.isNotEmpty() -> "成功导入 ${plan.toInsert.size} / ${plan.totalCount} 场考试"
                    plan.skippedCount > 0 -> "考试已在课表中，无需重复导入"
                    else -> "导入考试失败"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun onImportAllClick() {
        if (importInProgress) return
        if (displayedExams.isEmpty()) {
            Toast.makeText(context, "当前没有可导入的考试", Toast.LENGTH_SHORT).show()
            return
        }
        if (timetableService == null) {
            Toast.makeText(context, "课表服务暂不可用", Toast.LENGTH_SHORT).show()
            return
        }
        when (timetables.size) {
            0 -> Toast.makeText(context, "请先创建或导入一张课表", Toast.LENGTH_SHORT).show()
            1 -> executeImportIntoTimetable(timetables.first().id)
            else -> showTimetablePicker = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(MaterialTheme.colorScheme.background),
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "考试查询",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.rotate(180f),
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        editingMemoTarget = null
                        showMemoEditor = true
                    },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_baseline_add_24),
                        contentDescription = "添加考试备忘录",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = { onSyncCalendar(displayedExams.map { it.item }) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_baseline_today_24),
                        contentDescription = "考试加入系统日历",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onRefresh) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_baseline_settings_backup_restore_24),
                            contentDescription = "刷新",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
        )

        ExamHeader(
            termText = selectedTerm?.let(::formatFullTermName).orEmpty(),
            typeText = selectedType.label,
            hasData = displayedExams.isNotEmpty(),
            importInProgress = importInProgress,
            onPickTerm = {
                if (terms.isNotEmpty()) showTermPicker = true
            },
            onPickExamType = { showTypePicker = true },
            onImportAll = ::onImportAllClick,
        )

        val errorBanner: String? = when {
            examService == null -> "教务服务暂不可用，请确认已安装教务插件"
            isNotLoggedIn -> examState?.message?.takeIf { it.isNotBlank() } ?: "请先登录教务账号"
            isFailed -> examState?.message?.takeIf { it.isNotBlank() } ?: "加载失败"
            else -> examState?.message?.takeIf { it.isNotBlank() && examState?.state != DataState.STATE.SUCCESS }
        }
        if (errorBanner != null) {
            Text(
                text = errorBanner,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (!isRefreshing && isNotLoggedIn) {
            TextButton(
                modifier = Modifier.padding(horizontal = 16.dp),
                onClick = onRelogin,
            ) {
                Text("重新登录教务")
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            if (displayedExams.isEmpty() && !isRefreshing) {
                EmptyExamView(
                    modifier = Modifier.align(Alignment.TopCenter),
                    onClick = {
                        editingMemoTarget = null
                        showMemoEditor = true
                    },
                )
            }
            if (displayedExams.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(
                            displayedExams,
                            key = { index, entry ->
                                if (entry.isMemo) "memo:${entry.item.memoId}"
                                else "exam:$index:${entry.item.courseName}|${entry.item.examDate}|${entry.item.examTime}"
                            },
                        ) { index, entry ->
                            ExamRow(
                                entry = entry,
                                showDivider = index != displayedExams.lastIndex,
                                onClick = { detailEntry = entry },
                            )
                        }
                    }
                }
            }
            if (isRefreshing && displayedExams.isEmpty()) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    if (showTermPicker && terms.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showTermPicker = false },
            title = { Text("选择学期") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                ) {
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

    if (showTypePicker) {
        AlertDialog(
            onDismissRequest = { showTypePicker = false },
            title = { Text("选择考试类型") },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    ShellExamType.entries.forEach { type ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clickable {
                                    selectedType = type
                                    showTypePicker = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selectedType == type, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(type.label, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTypePicker = false }) { Text("取消") }
            },
        )
    }

    if (showTimetablePicker && timetables.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showTimetablePicker = false },
            title = { Text("选择导入课表") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                ) {
                    timetables.forEach { table ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clickable {
                                    showTimetablePicker = false
                                    executeImportIntoTimetable(table.id)
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                table.name?.takeIf { it.isNotBlank() } ?: "未命名课表",
                                fontSize = 15.sp,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimetablePicker = false }) { Text("取消") }
            },
        )
    }

    detailEntry?.let { entry ->
        val exam = entry.item
        AlertDialog(
            onDismissRequest = { detailEntry = null },
            title = { Text(exam.courseName?.takeIf { it.isNotBlank() } ?: "考试详情") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailLine("时间", ShellExamModel.formatDateAndTime(exam).ifBlank { "待定" })
                    DetailLine("地点", exam.examLocation?.takeIf { it.isNotBlank() } ?: "地点待定")
                    DetailLine("类型", exam.examType?.takeIf { it.isNotBlank() } ?: "-")
                    DetailLine("学期", exam.termName?.takeIf { it.isNotBlank() } ?: "-")
                    exam.campusName?.takeIf { it.isNotBlank() }?.let { DetailLine("校区", it) }
                }
            },
            confirmButton = {
                Row {
                    if (entry.isMemo) {
                        TextButton(
                            onClick = {
                                detailEntry = null
                                editingMemoTarget = exam
                                showMemoEditor = true
                            },
                        ) { Text("编辑") }
                    }
                    TextButton(onClick = { detailEntry = null }) { Text("关闭") }
                }
            },
            dismissButton = if (entry.isMemo) {
                {
                    TextButton(
                        onClick = {
                            detailEntry = null
                            deleteConfirmItem = exam
                        },
                    ) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
            } else null,
        )
    }

    deleteConfirmItem?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmItem = null },
            title = { Text("删除考试备忘录？") },
            text = { Text(target.courseName.orEmpty()) },
            confirmButton = {
                TextButton(
                    onClick = {
                        memos = memoStore.delete(target.memoId)
                        deleteConfirmItem = null
                        Toast.makeText(context, "考试备忘录已删除", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmItem = null }) { Text("取消") }
            },
        )
    }

    if (showMemoEditor) {
        ExamMemoEditorDialog(
            editingItem = editingMemoTarget,
            defaultTermName = selectedTerm?.name.orEmpty(),
            defaultType = when (selectedType) {
                ShellExamType.MIDTERM -> ShellExamType.MIDTERM.label
                ShellExamType.FINAL -> ShellExamType.FINAL.label
                ShellExamType.ALL -> ""
            },
            onDismiss = {
                showMemoEditor = false
                editingMemoTarget = null
            },
            onSave = { item ->
                memos = memoStore.upsert(item)
                showMemoEditor = false
                editingMemoTarget = null
                Toast.makeText(context, "考试备忘录已保存", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            "$label：",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            modifier = Modifier.width(56.dp),
        )
        Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ExamMemoEditorDialog(
    editingItem: ExamItem?,
    defaultTermName: String,
    defaultType: String,
    onDismiss: () -> Unit,
    onSave: (ExamItem) -> Unit,
) {
    var title by remember(editingItem) { mutableStateOf(editingItem?.courseName.orEmpty()) }
    var date by remember(editingItem) { mutableStateOf(editingItem?.examDate.orEmpty()) }
    var time by remember(editingItem) { mutableStateOf(editingItem?.examTime.orEmpty()) }
    var location by remember(editingItem) { mutableStateOf(editingItem?.examLocation.orEmpty()) }
    var type by remember(editingItem) { mutableStateOf(editingItem?.examType ?: defaultType) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editingItem == null) "添加考试备忘录" else "编辑考试备忘录") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("考试/课程名称（必填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("日期（如 2026-06-20）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text("时间（如 09:00-11:00）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("地点") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = type,
                    onValueChange = { type = it },
                    label = { Text("类型（期中/期末/其他）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = title.trim()
                    if (trimmed.isEmpty()) {
                        error = "请填写考试/课程名称"
                        return@TextButton
                    }
                    val saved = ExamItem().apply {
                        if (editingItem != null) memoId = editingItem.memoId
                        courseName = trimmed
                        examDate = date.trim()
                        examTime = time.trim()
                        examLocation = location.trim()
                        examType = type.trim()
                        termName = editingItem?.termName ?: defaultTermName
                        campusName = editingItem?.campusName ?: "深圳校区"
                    }
                    onSave(saved)
                },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ExamHeader(
    termText: String,
    typeText: String,
    hasData: Boolean,
    importInProgress: Boolean,
    onPickTerm: () -> Unit,
    onPickExamType: () -> Unit,
    onImportAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExamFilterText(
                text = termText.ifBlank { "-" },
                modifier = Modifier.weight(1f),
                maxLines = 2,
                onClick = onPickTerm,
            )
            VerticalDivider(
                modifier = Modifier
                    .height(24.dp)
                    .padding(horizontal = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            ExamFilterText(
                text = typeText,
                onClick = onPickExamType,
            )
        }
        if (hasData) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                val bgColor by animateColorAsState(
                    targetValue = if (importInProgress) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    animationSpec = tween(350),
                    label = "import_bg",
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(bgColor)
                        .then(
                            if (!importInProgress) {
                                Modifier.clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                ) { onImportAll() }
                            } else {
                                Modifier
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedVisibility(
                        visible = importInProgress,
                        enter = fadeIn(tween(350)) + scaleIn(
                            initialScale = 0.5f,
                            animationSpec = spring(dampingRatio = 0.6f, stiffness = 300f),
                        ),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(modifier = Modifier.size(16.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                        }
                    }
                    Text(
                        text = "导入全部考试",
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(
                            start = if (importInProgress) 0.dp else 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = 10.dp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExamFilterText(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier.clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            painter = painterResource(R.drawable.ic_expand),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .padding(start = 4.dp)
                .size(18.dp),
        )
    }
}

@Composable
private fun EmptyExamView(
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, top = 64.dp, end = 24.dp)
            .alpha(0.8f)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.size(100.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_empty),
                contentDescription = null,
                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
                modifier = Modifier.padding(24.dp),
            )
        }
        Text(
            text = "暂无考试安排，下拉刷新试试",
            modifier = Modifier.padding(top = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExamRow(
    entry: ShellExamDisplay,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val exam = entry.item
    val examType = exam.examType.orEmpty()
    val shouldShowType = ShellExamModel.shouldShowExamType(exam)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(
                start = 16.dp,
                top = 10.dp,
                end = 16.dp,
                bottom = 10.dp,
            ),
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = exam.courseName?.takeIf { it.isNotBlank() } ?: "未知课程",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (shouldShowType) {
                    Text(
                        text = examType,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.alpha(0.6f),
                    )
                }
            }
            if (entry.isMemo) {
                Text(
                    text = "本地备忘录",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                text = ShellExamModel.formatDateAndTime(exam),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .alpha(0.6f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = exam.examLocation?.takeIf { it.isNotBlank() } ?: "地点待定",
                modifier = Modifier
                    .padding(top = 2.dp)
                    .alpha(0.6f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}
