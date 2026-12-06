package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Checkbox
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.api.dto.EventDto
import com.stupidtree.hita.desktop.data.DesktopEventDetails
import com.stupidtree.hita.desktop.data.DesktopEventDraft
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private val eventTimeFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
    .withResolverStyle(ResolverStyle.STRICT)

internal fun formatEventTime(epoch: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(epoch).atZone(zone).format(eventTimeFormat)

internal fun parseEventTime(text: String, zone: ZoneId = ZoneId.systemDefault()): Long {
    val local = try {
        LocalDateTime.parse(text.trim(), eventTimeFormat)
    } catch (_: java.time.DateTimeException) {
        throw IllegalArgumentException("时间格式为 YYYY-MM-DD HH:mm，请输入有效日期和时间")
    }
    val offsets = zone.rules.getValidOffsets(local)
    require(offsets.size == 1) { "此时间受夏令时切换影响，请选择其他时刻" }
    return local.toInstant(offsets.single()).toEpochMilli()
}

@Composable
internal fun TimetableNameDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建课表", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            DesktopTextField(
                value = name,
                onValueChange = { if (it.length <= 80) name = it },
                label = "课表名称",
                placeholder = "例如：2026 秋季学期",
                modifier = Modifier.fillMaxWidth().widthIn(min = 320.dp),
            )
        },
        dismissButton = { DesktopGhostButton(text = "取消", onClick = onDismiss) },
        confirmButton = {
            DesktopPrimaryButton(text = "新建", onClick = { onCreate(name) }, enabled = name.isNotBlank())
        },
    )
}

@Composable
internal fun TimetableEventEditor(
    event: EventDto?,
    details: DesktopEventDetails?,
    defaultFrom: Long,
    onDismiss: () -> Unit,
    onSave: (DesktopEventDraft) -> Unit,
) {
    val palette = DesktopDesign.palette
    var name by remember(event?.id) { mutableStateOf(event?.name.orEmpty()) }
    var place by remember(event?.id) { mutableStateOf(event?.place.orEmpty()) }
    var teacher by remember(event?.id) { mutableStateOf(event?.teacher.orEmpty()) }
    var note by remember(event?.id) { mutableStateOf(details?.note.orEmpty()) }
    var start by remember(event?.id) { mutableStateOf(formatEventTime(event?.from ?: defaultFrom)) }
    var end by remember(event?.id) { mutableStateOf(formatEventTime(event?.to ?: (defaultFrom + 60 * 60 * 1000))) }
    val imported = event != null && details?.manual != true
    var isClass by remember(event?.id) { mutableStateOf(event?.type == "CLASS") }
    var error by remember(event?.id) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (event == null) "新建课程或日程" else "编辑日程",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
        },
        text = {
            Column(
                Modifier.widthIn(min = 420.dp).heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DesktopTextField(
                    value = name,
                    onValueChange = { if (it.length <= 120) name = it },
                    label = "名称",
                    placeholder = "请输入课程或日程名称",
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopTextField(
                        value = start,
                        onValueChange = { if (it.length <= 24) start = it },
                        label = "开始时间",
                        placeholder = "YYYY-MM-DD HH:mm",
                        textStyleExtra = TabularNumeralStyle,
                        modifier = Modifier.weight(1f),
                    )
                    DesktopTextField(
                        value = end,
                        onValueChange = { if (it.length <= 24) end = it },
                        label = "结束时间",
                        placeholder = "YYYY-MM-DD HH:mm",
                        textStyleExtra = TabularNumeralStyle,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "本地时间格式 · YYYY-MM-DD HH:mm",
                    fontSize = 11.sp,
                    color = palette.textMuted,
                    style = TabularNumeralStyle,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopTextField(
                        value = place,
                        onValueChange = { if (it.length <= 120) place = it },
                        label = "地点（可选）",
                        placeholder = "例如：T2-301",
                        modifier = Modifier.weight(1f),
                    )
                    DesktopTextField(
                        value = teacher,
                        onValueChange = { if (it.length <= 120) teacher = it },
                        label = "教师（可选）",
                        placeholder = "任课教师姓名",
                        modifier = Modifier.weight(1f),
                    )
                }
                DesktopTextField(
                    value = note,
                    onValueChange = { if (it.length <= 2000) note = it },
                    label = "备注（可选）",
                    placeholder = "补充说明、作业或教室备注…",
                    singleLine = false,
                    maxLines = 4,
                    height = 76.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (imported) {
                    Text(
                        text = "修改仅保存在本机；重新同步教务课表时可能被原来源覆盖。",
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { isClass = !isClass },
                    ) {
                        Checkbox(checked = isClass, onCheckedChange = { isClass = it })
                        Text("标为课程", fontSize = 13.sp, color = palette.textPrimary)
                    }
                }
                error?.let {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.dangerBg, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(it, fontSize = 12.sp, color = palette.dangerText)
                    }
                }
            }
        },
        dismissButton = { DesktopGhostButton(text = "取消", onClick = onDismiss) },
        confirmButton = {
            DesktopPrimaryButton(
                text = "保存",
                enabled = name.isNotBlank(),
                onClick = {
                    val result = runCatching {
                        val from = event?.from?.takeIf { formatEventTime(it) == start.trim() } ?: parseEventTime(start)
                        val to = event?.to?.takeIf { formatEventTime(it) == end.trim() } ?: parseEventTime(end)
                        require(from > 0 && to > from) { "结束时间必须晚于开始时间" }
                        DesktopEventDraft(name, place, teacher, note, from, to, isClass)
                    }
                    result.onSuccess(onSave).onFailure { error = it.message }
                },
            )
        },
    )
}

@Composable
internal fun TimetableEventDetail(
    event: EventDto,
    details: DesktopEventDetails?,
    weekLabel: String,
    onDismiss: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val swatch = courseColorFor(event.name, palette.isDark)
    val isManual = details?.manual == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = {
            Column(
                Modifier.widthIn(min = 420.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 色调顶栏横幅
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(swatch.background, RoundedCornerShape(10.dp))
                        .border(1.dp, swatch.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DesktopVectorBadge(
                        icon = if (event.type == "CLASS") DesktopIcons.BookOpen else DesktopIcons.Clock,
                        accent = swatch.accentBar,
                        contentDescription = event.name,
                        size = 36.dp,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = event.name,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = swatch.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DesktopBadge(
                                text = if (event.type == "CLASS") "课程" else "日程",
                                accent = swatch.title,
                                backgroundColor = palette.card.copy(alpha = 0.72f),
                            )
                            DesktopBadge(
                                text = if (isManual) "本机日程" else "导入课程 · 可在本机编辑",
                                accent = swatch.subtitle,
                                backgroundColor = palette.card.copy(alpha = 0.72f),
                            )
                        }
                    }
                }

                // 2x2 细线元数据卡片网格
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailMetaTile(
                            label = "上课时间",
                            value = "${formatEventTime(event.from)} – ${formatEventTime(event.to).substringAfter(' ')}",
                            modifier = Modifier.weight(1f),
                        )
                        DetailMetaTile(
                            label = "教学周次",
                            value = weekLabel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailMetaTile(
                            label = "教室地点",
                            value = event.place?.ifBlank { null } ?: "未填写",
                            modifier = Modifier.weight(1f),
                        )
                        DetailMetaTile(
                            label = "任课教师",
                            value = event.teacher?.ifBlank { null } ?: "未填写",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // 备注区
                val noteText = details?.note?.ifBlank { null }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.subtleSurface, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "备注",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textMuted,
                    )
                    Text(
                        text = noteText ?: "暂无备注",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = if (noteText != null) palette.textPrimary else palette.textMuted,
                    )
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isManual) {
                    DesktopSecondaryButton(
                        text = "删除",
                        accent = palette.dangerText,
                        onClick = onDelete,
                    )
                }
                if (onEdit != null) {
                    DesktopSecondaryButton(text = "编辑日程", onClick = onEdit)
                }
            }
        },
        confirmButton = { DesktopPrimaryButton(text = "关闭", onClick = onDismiss) },
    )
}

@Composable
private fun DetailMetaTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    Column(
        modifier = modifier
            .background(palette.subtleSurface, RoundedCornerShape(8.dp))
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textMuted,
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            style = TabularNumeralStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TimetableConfirmDelete(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val palette = DesktopDesign.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary) },
        text = { Text(message, fontSize = 13.sp, color = palette.textSecondary, lineHeight = 19.sp) },
        dismissButton = { DesktopGhostButton(text = "取消", onClick = onDismiss) },
        confirmButton = {
            DesktopSecondaryButton(
                text = "确认删除",
                accent = palette.dangerText,
                onClick = onConfirm,
            )
        },
    )
}
