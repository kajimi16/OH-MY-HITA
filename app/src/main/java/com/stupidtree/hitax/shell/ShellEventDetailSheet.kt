package com.stupidtree.hitax.shell

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.stupidtree.hita.api.HostUiService
import com.stupidtree.hita.api.TimetableService
import com.stupidtree.hita.api.TimetableUiService
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.R
import com.stupidtree.hitax.data.model.timetable.EventItem
import com.stupidtree.hitax.data.model.timetable.TermSubject
import com.stupidtree.hitax.shell.style.HitaTheme
import com.stupidtree.hitax.utils.TimeTools
import java.util.Calendar

private val CLASSIC_COURSE_PALETTE_LIGHT = listOf(
    Color(0xFFD95867),
    Color(0xFFC75B41),
    Color(0xFFB87D23),
    Color(0xFF2E8B3D),
    Color(0xFF258667),
    Color(0xFF386FD6),
    Color(0xFF7A50BC),
)

private val CLASSIC_COURSE_PALETTE_DARK = listOf(
    Color(0xFFFF7380),
    Color(0xFFE08A6E),
    Color(0xFFE8B65B),
    Color(0xFF5FCB8E),
    Color(0xFF4EC4C4),
    Color(0xFF6EA1FF),
    Color(0xFFB38AF2),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ShellEventDetailSheet(
    events: List<EventItem>,
    activeStyle: String,
    service: TimetableService?,
    onDismiss: () -> Unit,
    onEventsChanged: () -> Unit,
) {
    if (events.isEmpty()) return

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = HitaTheme.isDark
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTabIndex by remember(events) { mutableIntStateOf(0) }
    val safeIndex = selectedTabIndex.coerceIn(0, events.lastIndex)
    val event = events[safeIndex]

    val pluginHost = remember(context) {
        (context.applicationContext as? HApplication)?.pluginHost
    }

    val courseLike = event.type == EventItem.TYPE.CLASS || event.type == EventItem.TYPE.EXAM
    val subject by remember(service, event.subjectId) {
        if (service != null && event.subjectId.isNotBlank()) {
            service.getSubjectById(event.subjectId)
        } else {
            MutableLiveData<TermSubject?>(null)
        }
    }.observeAsState()

    val progress by remember(service, event.subjectId, event.from.time, courseLike) {
        if (service != null && courseLike && event.subjectId.isNotBlank()) {
            service.getProgressOfSubject(event.subjectId, event.from.time)
        } else {
            MutableLiveData<Pair<Int, Int>?>(null)
        }
    }.observeAsState()

    val storedColor = subject?.color?.takeIf { it != 0 } ?: event.color
    val courseKey = event.subjectId.ifBlank { event.name }
    val courseColor = remember(activeStyle, isDark, courseKey, storedColor) {
        resolveShellDetailCourseColor(activeStyle, isDark, courseKey, storedColor)
    }
    val palette = remember(isDark) {
        if (isDark) CLASSIC_COURSE_PALETTE_DARK else CLASSIC_COURSE_PALETTE_LIGHT
    }

    var showColorDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val sheetContainerColor = if (MaterialTheme.colorScheme.surface.alpha < 0.98f) {
        if (isDark) Color(0xFF141922) else Color(0xFFF7FAFF)
    } else {
        MaterialTheme.colorScheme.surface
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = sheetContainerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 12.dp),
        ) {
            if (events.size > 1) {
                EventTabs(
                    events = events,
                    selectedIndex = safeIndex,
                    onSelect = { selectedTabIndex = it },
                )
            }

            // 标题行：20sp Bold 课程名 + 右侧纯主色加粗文字链接「查看课程详情内容」
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        enabled = courseLike,
                        onClick = {
                            if (event.subjectId.isNotBlank()) {
                                pluginHost?.service(TimetableUiService.KEY)
                                    ?.openSubject(context, event.subjectId)
                            }
                        },
                        onLongClick = {
                            val subj = subject
                            pluginHost?.service(HostUiService.KEY)?.openCourseReadme(
                                context = context,
                                lifecycleOwner = lifecycleOwner,
                                courseCode = subj?.code,
                                courseName = subj?.name ?: event.name,
                            )
                        },
                    )
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = event.name.ifBlank { stringResource(com.stupidtree.style.R.string.none) },
                    style = MaterialTheme.typography.titleLarge,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (courseLike) {
                    Text(
                        text = stringResource(R.string.dialog_view_course_detail),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .combinedClickable(
                                onClick = {
                                    if (event.subjectId.isNotBlank()) {
                                        pluginHost?.service(TimetableUiService.KEY)
                                            ?.openSubject(context, event.subjectId)
                                    }
                                },
                                onLongClick = {
                                    val subj = subject
                                    pluginHost?.service(HostUiService.KEY)?.openCourseReadme(
                                        context = context,
                                        lifecycleOwner = lifecycleOwner,
                                        courseCode = subj?.code,
                                        courseName = subj?.name ?: event.name,
                                    )
                                },
                            )
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }

            // 教师（非 CLASS/EXAM 隐藏）
            if (courseLike) {
                val teachers = remember(event.teacher) { splitTeachers(event.teacher) }
                DetailInfoRow(
                    iconRes = R.drawable.ic_shell_event_teacher,
                    label = stringResource(R.string.dialog_teacher),
                ) {
                    if (teachers.isEmpty()) {
                        Text(
                            text = stringResource(com.stupidtree.style.R.string.none),
                            fontSize = 19.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        teachers.forEach { teacherName ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            pluginHost?.service(HostUiService.KEY)
                                                ?.openCourseResourceSearch(
                                                    context = context,
                                                    keyword = teacherName,
                                                    submit = false,
                                                )
                                        },
                                        onLongClick = {
                                            pluginHost?.service(HostUiService.KEY)
                                                ?.openTeacherHomepage(context, teacherName)
                                        },
                                    )
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = teacherName,
                                    fontSize = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    painter = painterResource(R.drawable.ic_baseline_search_24),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .padding(start = 4.dp)
                                        .size(20.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }

            // 教室 / 地点
            DetailInfoRow(
                iconRes = R.drawable.ic_shell_event_location,
                label = if (courseLike) {
                    stringResource(R.string.dialog_classroom)
                } else {
                    stringResource(R.string.exam_location)
                },
            ) {
                Text(
                    text = event.place?.takeIf { it.isNotBlank() }
                        ?: stringResource(com.stupidtree.style.R.string.none),
                    fontSize = 19.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // 时间（HH:mm-HH:mm）
            DetailInfoRow(
                iconRes = R.drawable.ic_shell_event_time,
                label = stringResource(R.string.dialog_time),
            ) {
                Text(
                    text = "${TimeTools.printTime(event.from.time)}-${TimeTools.printTime(event.to.time)}",
                    fontSize = 19.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // 节数
            val numberStr = remember(event.fromNumber, event.lastNumber) {
                if (event.lastNumber > 0) {
                    (event.fromNumber until event.fromNumber + event.lastNumber)
                        .joinToString(separator = ", ")
                } else {
                    ""
                }
            }
            if (numberStr.isNotEmpty()) {
                DetailInfoRow(
                    iconRes = R.drawable.ic_shell_event_time,
                    label = stringResource(R.string.dialog_period),
                ) {
                    Text(
                        text = numberStr,
                        fontSize = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // 日期
            DetailInfoRow(
                iconRes = R.drawable.ic_shell_event_date,
                label = stringResource(R.string.dialog_date),
            ) {
                val dateText = remember(context, event.from.time) {
                    val cal = Calendar.getInstance().apply { timeInMillis = event.from.time }
                    TimeTools.getDateString(context, cal, false, TimeTools.TTY_FOLLOWING)
                }
                Text(
                    text = dateText,
                    fontSize = 19.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // 该课时进度（仅 CLASS/EXAM）
            if (courseLike) {
                val progressValue = progress?.let { (current, total) ->
                    if (total > 0) ((current + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                } ?: 0f
                val progressText = progress?.let { (current, _) ->
                    "为本科目的第${current + 1}次课"
                } ?: ""

                DetailInfoRow(
                    iconRes = R.drawable.ic_shell_event_progress,
                    label = stringResource(R.string.dialog_this_course_s),
                ) {
                    Text(
                        text = progressText,
                        fontSize = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    LinearProgressIndicator(
                        progress = { progressValue },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        color = courseColor,
                        trackColor = courseColor.copy(alpha = 0.18f),
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }

            // 底部操作栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.weight(1f))
                if (courseLike && activeStyle == "classic") {
                    Button(
                        onClick = { showColorDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.course_change_color),
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                IconButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_shell_event_delete),
                        contentDescription = stringResource(R.string.menu_delete),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    if (showColorDialog) {
        ShellCoursePaletteDialog(
            palette = palette,
            selectedColor = courseColor,
            onSelected = { color ->
                val targetSubjectId = subject?.id?.takeIf { it.isNotBlank() } ?: event.subjectId
                if (targetSubjectId.isNotBlank()) {
                    service?.actionChangeSubjectColor(targetSubjectId, color.toArgb())
                    onEventsChanged()
                }
                showColorDialog = false
            },
            onDismiss = { showColorDialog = false },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(com.stupidtree.style.R.string.dialog_title_sure_delete)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        service?.actionDeleteEvents(listOf(event))
                        onEventsChanged()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun EventTabs(
    events: List<EventItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val noneText = stringResource(com.stupidtree.style.R.string.none)
    val content: @Composable () -> Unit = {
        events.forEachIndexed { index, item ->
            Tab(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                text = {
                    Text(
                        text = item.name.ifBlank { noneText },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
    if (events.size > 3) {
        SecondaryScrollableTabRow(
            selectedTabIndex = selectedIndex,
            edgePadding = 16.dp,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
            tabs = content,
        )
    } else {
        SecondaryTabRow(
            selectedTabIndex = selectedIndex,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary,
            tabs = content,
        )
    }
}

@Composable
private fun DetailInfoRow(
    iconRes: Int,
    label: String,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp),
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            content()
        }
    }
}

@Composable
private fun ShellCoursePaletteDialog(
    palette: List<Color>,
    selectedColor: Color,
    onSelected: (Color) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .widthIn(min = 280.dp, max = 380.dp),
        title = {
            Text(
                text = "选择课程颜色",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "颜色来自当前基础配色；切换基础配色后，课程气泡会同步映射。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    palette.forEachIndexed { index, color ->
                        val selected = color.toArgb() == selectedColor.toArgb()
                        val shape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .semantics { contentDescription = "课程颜色 ${index + 1}" }
                                .clip(shape)
                                .background(color, shape)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                    },
                                    shape = shape,
                                )
                                .clickable { onSelected(color) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Text(
                                    text = "✓",
                                    color = if (color.luminance() > 0.48f) Color.Black else Color.White,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 20.sp,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

private fun resolveShellDetailCourseColor(
    activeStyle: String,
    isDark: Boolean,
    courseKey: String,
    storedColor: Int,
): Color {
    val palette = when (activeStyle) {
        "apple_glass" -> if (isDark) {
            listOf(
                Color(0xFFFF453A), Color(0xFFFFD60A), Color(0xFF30D158),
                Color(0xFF64D2FF), Color(0xFF0A84FF), Color(0xFFBF5AF2),
            )
        } else {
            listOf(
                Color(0xFFFF3B30), Color(0xFFFF9F0A), Color(0xFF34C759),
                Color(0xFF00C7BE), Color(0xFF007AFF), Color(0xFFAF52DE),
            )
        }
        "cyber" -> if (isDark) {
            listOf(
                Color(0xFFFF2E88), Color(0xFFFFCA28), Color(0xFFA3FF12),
                Color(0xFF365CFF), Color(0xFF00A8FF), Color(0xFFE936FF),
            )
        } else {
            listOf(
                Color(0xFFD41464), Color(0xFF9A6500), Color(0xFF4F8500),
                Color(0xFF2347D8), Color(0xFF006FBB), Color(0xFFB419C6),
            )
        }
        "sora_cloud" -> listOf(
            Color(0xFFC94B38), Color(0xFFD2A23C), Color(0xFF315D6D),
            Color(0xFFA84938), Color(0xFF486F7A), Color(0xFFB8773D),
        )
        "p5" -> listOf(Color(0xFFE60012), Color(0xFFB50020))
        "deep_space" -> listOf(
            Color(0xFFE3C878), Color(0xFF9B8EC4), Color(0xFFC48A9B),
            Color(0xFFD9A95E), Color(0xFF7FA0BD), Color(0xFF8A94AE),
        )
        "sumi" -> listOf(Color(0xFF3F5F54))
        else -> {
            if (storedColor != 0) return Color(storedColor)
            if (isDark) CLASSIC_COURSE_PALETTE_DARK else CLASSIC_COURSE_PALETTE_LIGHT
        }
    }
    return palette[Math.floorMod(courseKey.hashCode(), palette.size)]
}

private fun splitTeachers(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(Regex("[,，、]"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}
