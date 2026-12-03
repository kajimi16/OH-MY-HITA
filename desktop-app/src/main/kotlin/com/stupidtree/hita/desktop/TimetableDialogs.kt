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
import androidx.compose.ui.unit.dp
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
        title = { Text("新建课表") },
        text = {
            OutlinedTextField(value = name, onValueChange = { if (it.length <= 80) name = it },
                label = { Text("课表名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = { Button(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text("新建") } },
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
    var name by remember(event?.id) { mutableStateOf(event?.name.orEmpty()) }
    var place by remember(event?.id) { mutableStateOf(event?.place.orEmpty()) }
    var teacher by remember(event?.id) { mutableStateOf(event?.teacher.orEmpty()) }
    var note by remember(event?.id) { mutableStateOf(details?.note.orEmpty()) }
    var start by remember(event?.id) { mutableStateOf(formatEventTime(event?.from ?: defaultFrom)) }
    var end by remember(event?.id) { mutableStateOf(formatEventTime(event?.to ?: (defaultFrom + 60 * 60 * 1000))) }
    var isClass by remember(event?.id) { mutableStateOf(event?.type == "CLASS") }
    var error by remember(event?.id) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (event == null) "新建课程或日程" else "编辑日程") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(name, { if (it.length <= 120) name = it }, label = { Text("名称") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(start, { if (it.length <= 24) start = it }, label = { Text("开始时间") },
                        singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(end, { if (it.length <= 24) end = it }, label = { Text("结束时间") },
                        singleLine = true, modifier = Modifier.weight(1f))
                }
                Text("本地时间 · YYYY-MM-DD HH:mm", style = MaterialTheme.typography.caption)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(place, { if (it.length <= 120) place = it }, label = { Text("地点（可选）") },
                        singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(teacher, { if (it.length <= 120) teacher = it }, label = { Text("教师（可选）") },
                        singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(note, { if (it.length <= 2000) note = it }, label = { Text("备注（可选）") },
                    modifier = Modifier.fillMaxWidth(), maxLines = 4)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isClass, onCheckedChange = { isClass = it })
                    Text("标为课程")
                }
                error?.let { Text(it, color = MaterialTheme.colors.error) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    val result = runCatching {
                        val from = parseEventTime(start)
                        val to = parseEventTime(end)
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
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(event.name) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("时间：${formatEventTime(event.from)} ～ ${formatEventTime(event.to)}")
                Text("周次：$weekLabel")
                Text("地点：${event.place?.ifBlank { null } ?: "未填写"}")
                Text("教师：${event.teacher?.ifBlank { null } ?: "未填写"}")
                Text("备注：${details?.note?.ifBlank { null } ?: "无"}")
                if (details?.manual != true) Text("导入的课程仅供查看", style = MaterialTheme.typography.caption)
            }
        },
        dismissButton = {
            if (details?.manual == true) {
                Row {
                    TextButton(onClick = onDelete) { Text("删除") }
                    TextButton(onClick = onEdit) { Text("编辑") }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
internal fun TimetableConfirmDelete(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = { Button(onClick = onConfirm) { Text("确认删除") } },
    )
}
