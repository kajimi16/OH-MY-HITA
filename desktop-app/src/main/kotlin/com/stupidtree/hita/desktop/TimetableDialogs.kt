package com.stupidtree.hita.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Checkbox
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
        title = { Text("新建课表", fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 80) name = it },
                label = { Text("课表名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Button(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text("新建") }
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
        title = { Text(if (event == null) "新建课程或日程" else "编辑日程", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 120) name = it },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = start,
                        onValueChange = { if (it.length <= 24) start = it },
                        label = { Text("开始时间") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = end,
                        onValueChange = { if (it.length <= 24) end = it },
                        label = { Text("结束时间") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("本地时间 · YYYY-MM-DD HH:mm", fontSize = 11.5.sp, color = palette.textMuted)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = place,
                        onValueChange = { if (it.length <= 120) place = it },
                        label = { Text("地点（可选）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = teacher,
                        onValueChange = { if (it.length <= 120) teacher = it },
                        label = { Text("教师（可选）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 2000) note = it },
                    label = { Text("备注（可选）") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
                if (imported) {
                    Text("修改仅保存在本机；重新同步时可能被原来源覆盖。", fontSize = 12.sp, color = palette.textMuted)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isClass, onCheckedChange = { isClass = it })
                        Text("标为课程", fontSize = 13.sp, color = palette.textPrimary)
                    }
                }
                error?.let { Text(it, fontSize = 12.sp, color = palette.danger) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Button(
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
            ) { Text("保存") }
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DesktopMonogramBadge(label = event.name, seed = event.name, size = 30.dp)
                Text(event.name, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            }
        },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DetailLine("时间", "${formatEventTime(event.from)} ～ ${formatEventTime(event.to)}")
                DetailLine("周次", weekLabel)
                DetailLine("地点", event.place?.ifBlank { null } ?: "未填写")
                DetailLine("教师", event.teacher?.ifBlank { null } ?: "未填写")
                DetailLine("备注", details?.note?.ifBlank { null } ?: "无")
                if (details?.manual != true) {
                    DesktopBadge(text = "导入的课程 · 可在本机编辑", accent = swatch.accentBar)
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (details?.manual == true) TextButton(onClick = onDelete) { Text("删除", color = palette.danger) }
                if (onEdit != null) TextButton(onClick = onEdit) { Text("编辑") }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    val palette = DesktopDesign.palette
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = palette.textMuted)
        Text(value, fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun TimetableConfirmDelete(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val palette = DesktopDesign.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message, fontSize = 13.5.sp, color = palette.textSecondary) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(backgroundColor = palette.danger, contentColor = Color.White),
            ) { Text("确认删除") }
        },
    )
}
