package com.stupidtree.hita.desktop.resources

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities

@Composable
internal fun ResourcesPluginPanel(
    controller: ResourcesController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }
    var teacherInput by remember { mutableStateOf(uiState.teacherQuery) }
    var rainQueryInput by remember { mutableStateOf(uiState.rainQuery) }

    DisposableEffect(controller) {
        val unsubscribe = controller.addListener { next ->
            if (SwingUtilities.isEventDispatchThread()) {
                uiState = next
            } else {
                SwingUtilities.invokeLater { uiState = next }
            }
        }
        onDispose { unsubscribe() }
    }

    val isLight = MaterialTheme.colors.isLight
    val surface = MaterialTheme.colors.surface
    val onSurface = MaterialTheme.colors.onSurface
    val border = onSurface.copy(alpha = if (isLight) 0.14f else 0.22f)
    val muted = onSurface.copy(alpha = 0.66f)
    val subtleBg = onSurface.copy(alpha = if (isLight) 0.04f else 0.08f)
    val primary = MaterialTheme.colors.primary
    val error = MaterialTheme.colors.error
    val okColor = if (isLight) Color(0xFF15803D) else Color(0xFF4ADE80)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(10.dp))
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "教师与课程资源",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "纯 JVM 桌面插件 · Desktop API v$apiVersion · 公开校园资源免登录直连",
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.caption, color = primary)
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ResourcesTab.entries.forEach { tab ->
                    val active = uiState.activeTab == tab
                    if (active) {
                        Button(onClick = { controller.selectTab(tab) }, enabled = !uiState.busy) {
                            Text(tab.label)
                        }
                    } else {
                        OutlinedButton(onClick = { controller.selectTab(tab) }, enabled = !uiState.busy) {
                            Text(tab.label)
                        }
                    }
                }
            }

            uiState.infoMessage?.let { msg ->
                Text(msg, style = MaterialTheme.typography.body2, color = okColor)
            }
            uiState.errorMessage?.let { msg ->
                Text(msg, style = MaterialTheme.typography.body2, color = error)
            }
        }

        when (uiState.activeTab) {
            ResourcesTab.TEACHERS -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("哈工大教师个人主页检索（homepage.hit.edu.cn）", fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = teacherInput,
                            onValueChange = { teacherInput = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            enabled = !uiState.busy,
                            label = { Text("输入教师姓名（支持逗号分隔）") },
                        )
                        Button(
                            onClick = { controller.searchTeachers(teacherInput) },
                            enabled = !uiState.busy && teacherInput.isNotBlank(),
                        ) {
                            Text("检索教师")
                        }
                        if (teacherInput.isNotBlank()) {
                            OutlinedButton(onClick = { controller.openPhoneticFallback() }) {
                                Text("拼音检索页")
                            }
                        }
                    }

                    if (uiState.teachers.isNotEmpty()) {
                        Divider(color = border)
                        uiState.teachers.forEach { teacher ->
                            val selected = uiState.selectedTeacherDetail?.summary?.id == teacher.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (selected) primary.copy(alpha = 0.08f) else subtleBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (selected) primary else border, RoundedCornerShape(8.dp))
                                    .clickable(enabled = !uiState.busy) { controller.selectTeacher(teacher) }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(teacher.name, fontWeight = FontWeight.SemiBold)
                                    teacher.department?.let {
                                        Text(it, style = MaterialTheme.typography.caption, color = muted)
                                    }
                                }
                                OutlinedButton(onClick = { controller.openTeacherProfile(teacher) }) {
                                    Text("浏览器打开")
                                }
                            }
                        }
                    }

                    uiState.selectedTeacherDetail?.let { detail ->
                        Divider(color = border)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(subtleBg, RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = detail.summary.name,
                                style = MaterialTheme.typography.subtitle1,
                                fontWeight = FontWeight.Bold,
                            )
                            val badges = listOfNotNull(detail.position, detail.post, detail.label)
                            if (badges.isNotEmpty()) {
                                Text(badges.joinToString(" · "), style = MaterialTheme.typography.body2, color = primary)
                            }
                            detail.describe?.let {
                                Text(it, style = MaterialTheme.typography.body2)
                            }
                            if (detail.contacts.isNotEmpty()) {
                                detail.contacts.forEach { c ->
                                    Text("• $c", style = MaterialTheme.typography.caption, color = muted)
                                }
                            }
                            detail.sections.forEach { sec ->
                                Spacer(Modifier.height(4.dp))
                                Text(sec.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.body2)
                                Text(sec.content, style = MaterialTheme.typography.caption, color = onSurface.copy(alpha = 0.85f))
                            }
                        }
                    }
                }
            }

            ResourcesTab.RAIN_CLASSROOM -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("深圳雨课堂 Pro 公开课程目录（course.hitsz.edu.cn）", fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = rainQueryInput,
                            onValueChange = { rainQueryInput = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            enabled = !uiState.busy,
                            label = { Text("搜索公开 MOOC/SPOC 课程名") },
                        )
                        Button(
                            onClick = { controller.loadRainCatalog(rainQueryInput, uiState.selectedClassifyId) },
                            enabled = !uiState.busy,
                        ) {
                            Text("查询目录")
                        }
                    }

                    if (uiState.rainClassifies.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val allSelected = uiState.selectedClassifyId == null
                            OutlinedButton(
                                onClick = { controller.loadRainCatalog(rainQueryInput, null) },
                                enabled = !uiState.busy,
                            ) {
                                Text(if (allSelected) "✓ 全部" else "全部")
                            }
                            uiState.rainClassifies.forEach { c ->
                                val active = uiState.selectedClassifyId == c.id
                                OutlinedButton(
                                    onClick = { controller.loadRainCatalog(rainQueryInput, c.id) },
                                    enabled = !uiState.busy,
                                ) {
                                    Text(if (active) "✓ ${c.name}" else c.name)
                                }
                            }
                        }
                    }

                    uiState.rainCourses.forEach { course ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(subtleBg, RoundedCornerShape(8.dp))
                                .border(1.dp, border, RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = course.name,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (course.classroomId != null) {
                                        OutlinedButton(
                                            onClick = { controller.selectRainCourse(course) },
                                            enabled = !uiState.busy,
                                        ) {
                                            Text("详情")
                                        }
                                    }
                                    OutlinedButton(onClick = { controller.openRainCoursePage(course) }) {
                                        Text("打开")
                                    }
                                }
                            }
                            val meta = listOfNotNull(
                                course.teacherName?.let { "主讲：$it" },
                                course.sellTypeName,
                                course.categories.takeIf { it.isNotEmpty() }?.joinToString("/"),
                                "学习人数 ${course.enrollCount}",
                            ).joinToString(" · ")
                            Text(meta, style = MaterialTheme.typography.caption, color = muted)
                            course.shortIntro?.let {
                                Text(it, style = MaterialTheme.typography.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    uiState.selectedRainDetail?.let { detail ->
                        Divider(color = border)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(primary.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                                .border(1.dp, primary.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("课程详情 · ${detail.name}", fontWeight = FontWeight.Bold)
                            val stats = listOfNotNull(
                                detail.teachers.takeIf { it.isNotEmpty() }?.let { "教师：${it.joinToString("、")}" },
                                detail.credit?.let { "学分：$it" },
                                detail.hours?.let { "学时：$it" },
                            ).joinToString(" · ")
                            if (stats.isNotEmpty()) {
                                Text(stats, style = MaterialTheme.typography.caption, color = primary)
                            }
                            detail.description?.let { Text(it, style = MaterialTheme.typography.body2) }
                        }
                    }
                }
            }

            ResourcesTab.SOFTWARE -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("哈工大正版软件与校验平台（zb.hit.edu.cn）", fontWeight = FontWeight.SemiBold)
                        OutlinedButton(
                            onClick = { controller.loadSoftwareCatalog(uiState.selectedSoftwareCategory) },
                            enabled = !uiState.busy,
                        ) {
                            Text("刷新列表")
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ResourcesClient.SOFTWARE_CATEGORIES.forEach { (catId, label) ->
                            val selected = uiState.selectedSoftwareCategory == catId
                            OutlinedButton(
                                onClick = { controller.loadSoftwareCatalog(catId) },
                                enabled = !uiState.busy,
                            ) {
                                Text(if (selected) "✓ $label" else label)
                            }
                        }
                    }

                    uiState.softwareItems.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(subtleBg, RoundedCornerShape(8.dp))
                                .border(1.dp, border, RoundedCornerShape(8.dp))
                                .clickable(enabled = !uiState.busy) { controller.selectSoftware(item) }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold)
                                item.category?.let { Text(it, style = MaterialTheme.typography.caption, color = muted) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { controller.selectSoftware(item) },
                                    enabled = !uiState.busy,
                                ) {
                                    Text("查看 MD5")
                                }
                                OutlinedButton(onClick = { controller.openSoftwareDetailPage(item) }) {
                                    Text("官网下载")
                                }
                            }
                        }
                    }

                    uiState.selectedSoftwareDetail?.let { detail ->
                        Divider(color = border)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(subtleBg, RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("${detail.item.title} · 版本与 MD5 校验", fontWeight = FontWeight.Bold)
                            if (detail.versions.isEmpty()) {
                                Text("未在该详情页解析到内嵌版本清单，可点击「官网下载」查看。", style = MaterialTheme.typography.caption, color = muted)
                            } else {
                                detail.versions.forEach { ver ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(ver.versionName, fontWeight = FontWeight.Medium)
                                            ver.md5?.let { md5 ->
                                                Text(
                                                    text = "MD5: $md5",
                                                    style = MaterialTheme.typography.caption,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = muted,
                                                )
                                            }
                                        }
                                        ver.md5?.let { md5 ->
                                            Spacer(Modifier.width(8.dp))
                                            OutlinedButton(onClick = { controller.copyText(md5, "${ver.versionName} MD5") }) {
                                                Text("复制 MD5")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
