package com.stupidtree.hita.desktop.career

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities

@Composable
internal fun CareerPluginPanel(
    controller: CareerController,
    apiVersion: Int,
) {
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }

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
    val keyword = uiState.searchKeyword.trim().lowercase()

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
                        text = "就业宣讲与学术讲座",
                        style = MaterialTheme.typography.h6,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "纯 JVM 桌面插件 · Desktop API v$apiVersion · 近期宣讲会自动接入「今日日程」",
                        style = MaterialTheme.typography.caption,
                        color = muted,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { controller.refreshActiveTab() }, enabled = !uiState.busy) {
                        Text("刷新当前")
                    }
                    OutlinedButton(onClick = { controller.openJobPortal() }) {
                        Text("就业网官网")
                    }
                }
            }

            if (uiState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                uiState.busyMessage?.let { Text(it, style = MaterialTheme.typography.caption, color = primary) }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CareerTab.entries.forEach { tab ->
                    if (uiState.activeTab == tab) {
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

            OutlinedTextField(
                value = uiState.searchKeyword,
                onValueChange = { controller.updateSearchKeyword(it) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("按企业、标题、城市或地点过滤") },
            )

            uiState.infoMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = okColor) }
            uiState.errorMessage?.let { Text(it, style = MaterialTheme.typography.body2, color = error) }
        }

        when (uiState.activeTab) {
            CareerTab.TALKS -> {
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { controller.shiftMonth(-1) }, enabled = !uiState.busy) { Text("上月") }
                            Text(uiState.yearMonth, fontWeight = FontWeight.Bold)
                            OutlinedButton(onClick = { controller.shiftMonth(1) }, enabled = !uiState.busy) { Text("下月") }
                        }
                        Text(
                            text = "已同步 ${uiState.agendaSyncedCount} 场至「今日日程」",
                            style = MaterialTheme.typography.caption,
                            color = primary,
                        )
                    }

                    val filtered = uiState.talks.filter { talk ->
                        keyword.isEmpty() ||
                            talk.title.lowercase().contains(keyword) ||
                            talk.company.lowercase().contains(keyword) ||
                            (talk.venue?.lowercase()?.contains(keyword) == true)
                    }
                    if (filtered.isEmpty()) {
                        Text("本月暂无匹配的专场宣讲会，可点击「刷新当前」或切换月份。", style = MaterialTheme.typography.body2, color = muted)
                    } else {
                        filtered.forEach { talk ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(subtleBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, border, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(talk.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "${talk.date} ${talk.timeRangeText}" +
                                        (talk.venue?.let { " · 场地：$it" } ?: "") +
                                        (talk.format?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.body2,
                                    color = primary,
                                )
                                val meta = listOfNotNull(
                                    talk.company.takeIf { it.isNotBlank() },
                                    talk.industry,
                                    talk.companyScale,
                                    talk.capacity?.let { "容纳 $it 人" },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(meta, style = MaterialTheme.typography.caption, color = muted)
                                }
                            }
                        }
                    }
                }
            }

            CareerTab.RECRUITMENTS -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("0" to "校园招聘", "1" to "实习 / 社招").forEach { (code, label) ->
                            if (uiState.jobType == code) {
                                Button(onClick = { controller.refreshRecruitments(code) }, enabled = !uiState.busy) { Text(label) }
                            } else {
                                OutlinedButton(onClick = { controller.refreshRecruitments(code) }, enabled = !uiState.busy) { Text(label) }
                            }
                        }
                    }

                    val filtered = uiState.recruitments.filter { item ->
                        keyword.isEmpty() ||
                            item.title.lowercase().contains(keyword) ||
                            item.company.lowercase().contains(keyword) ||
                            (item.city?.lowercase()?.contains(keyword) == true)
                    }
                    if (filtered.isEmpty()) {
                        Text("暂无匹配的公开招聘信息。", style = MaterialTheme.typography.body2, color = muted)
                    } else {
                        filtered.forEach { job ->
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
                                ) {
                                    Text(
                                        text = (if (job.pinned) "[置顶] " else "") + job.title,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    job.publishedAt?.let { Text(it, style = MaterialTheme.typography.caption, color = muted) }
                                }
                                val meta = listOfNotNull(
                                    job.company.takeIf { it.isNotBlank() },
                                    listOfNotNull(job.province, job.city).distinct().joinToString(" "),
                                    job.companyNature,
                                    job.degreeTags.takeIf { it.isNotEmpty() }?.joinToString("/"),
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(meta, style = MaterialTheme.typography.caption, color = primary)
                                }
                                val window = listOfNotNull(job.startDate, job.endDate).joinToString(" ~ ")
                                val extra = listOfNotNull(
                                    window.takeIf { it.isNotBlank() }?.let { "时间：$it" },
                                    job.applyChannel?.let { "投递：$it" },
                                ).joinToString(" · ")
                                if (extra.isNotBlank()) {
                                    Text(extra, style = MaterialTheme.typography.caption, color = muted)
                                }
                            }
                        }
                    }
                }
            }

            CareerTab.NOTICES -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val filtered = uiState.notices.filter {
                        keyword.isEmpty() || it.title.lowercase().contains(keyword)
                    }
                    if (filtered.isEmpty()) {
                        Text("暂无匹配的就业通知。", style = MaterialTheme.typography.body2, color = muted)
                    } else {
                        filtered.forEach { notice ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(subtleBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, border, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text((if (notice.pinned) "[置顶] " else "") + notice.title, fontWeight = FontWeight.Medium)
                                    notice.publishedAt?.let { Text("发布日期：$it", style = MaterialTheme.typography.caption, color = muted) }
                                }
                                val openTarget = notice.targetUrl?.let { raw ->
                                    if (raw.startsWith("/")) "${CareerClient.JOB_BASE_URL}$raw" else raw
                                }
                                if (openTarget != null) {
                                    OutlinedButton(onClick = { controller.openUrl(openTarget, "通知详情") }) { Text("查看") }
                                }
                            }
                        }
                    }
                }
            }

            CareerTab.LECTURES -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("校区官网公开学术讲座（www.hitsz.edu.cn/news/jzlt/list.htm）", fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = { controller.openLecturesPortal() }) { Text("讲座主页") }
                    }
                    Divider(color = border)
                    val filtered = uiState.lectures.filter {
                        keyword.isEmpty() || it.title.lowercase().contains(keyword)
                    }
                    if (filtered.isEmpty()) {
                        Text("暂无匹配的公开讲座，请点击「刷新当前」。", style = MaterialTheme.typography.body2, color = muted)
                    } else {
                        filtered.forEach { lec ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(subtleBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, border, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(lec.title, fontWeight = FontWeight.Medium)
                                    lec.publishDate?.let { Text("发布日期：$it", style = MaterialTheme.typography.caption, color = muted) }
                                }
                                OutlinedButton(onClick = { controller.openUrl(lec.url, "讲座详情") }) { Text("查看详情") }
                            }
                        }
                    }
                }
            }
        }
    }
}
