package com.stupidtree.hitax.market

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.api.HITA_API_VERSION
import com.stupidtree.hita.kernel.PluginHost
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PluginDiagnosticsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as HApplication
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = scheme) {
                var refresh by remember { mutableIntStateOf(0) }
                var report by remember { mutableStateOf<PluginDiagnosticsReport?>(null) }
                var loadFailed by remember { mutableStateOf(false) }
                LaunchedEffect(refresh) {
                    report = null
                    loadFailed = false
                    try {
                        val snapshot = app.pluginHost.diagnostics()
                        report = withContext(Dispatchers.IO) { collectPluginDiagnostics(app, snapshot) }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        loadFailed = true
                    }
                }
                DiagnosticsScreen(
                    report = report,
                    loadFailed = loadFailed,
                    onRefresh = { refresh++ },
                    onBack = ::finish,
                    onCopy = { current -> copyReport(current.redactedJson(HITA_API_VERSION)) },
                )
            }
        }
    }

    private fun copyReport(json: String) {
        val clip = ClipData.newPlainText("HITA 插件诊断摘要", json)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(clip)
        Toast.makeText(this, "已复制脱敏诊断摘要", Toast.LENGTH_SHORT).show()
    }
}

private val displayedStates = listOf(
    DiagnosticState.RUNNING, DiagnosticState.AVAILABLE, DiagnosticState.WAITING,
    DiagnosticState.DEGRADED, DiagnosticState.FAILED, DiagnosticState.DISABLED,
    DiagnosticState.BLOCKED, DiagnosticState.INACTIVE,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiagnosticsScreen(
    report: PluginDiagnosticsReport?,
    loadFailed: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onCopy: (PluginDiagnosticsReport) -> Unit,
) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.market_diagnostics)) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回插件市场") }
            },
            actions = {
                TextButton(enabled = report != null, onClick = { report?.let(onCopy) }) { Text("复制摘要") }
            },
        )
    }) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("依赖与信任状态", style = MaterialTheme.typography.titleLarge)
                    Text("可查看插件实际提供的服务与缺少的依赖。UI 插件按需打开，「可由宿主打开」不代表正在运行。")
                    Text(
                        "未验证表示不在宿主可信白名单；只使用你信任的来源。复制的 JSON 只包含状态和匿名依赖关系，不包含原始标识、路径或错误文本。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onRefresh, enabled = report != null || loadFailed) { Text("刷新快照") }
                }
            }
            if (report == null) {
                item {
                    if (loadFailed) Text("读取诊断失败，请刷新重试。", color = MaterialTheme.colorScheme.error)
                    else CircularProgressIndicator()
                }
            } else {
                val kinds = report.rows.groupingBy { it.kind }.eachCount()
                item {
                    Text(DiagnosticKind.entries.joinToString(" · ") { "${it.label} ${kinds[it] ?: 0}" })
                    Text("未验证 ${report.rows.count { it.trust == DiagnosticTrust.UNVERIFIED }} 项")
                }
                for (state in displayedStates) {
                    val rows = report.rows.filter { it.state == state }
                    item { DiagnosticsHeading(state.label, rows.size) }
                    if (rows.isEmpty()) item { Text("暂无", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(rows) { PluginStatusCard(it, report.bindings) }
                }
                item { DiagnosticsHeading("服务提供关系", report.bindings.size) }
                if (report.bindings.isEmpty()) item { Text("暂无服务提供者") }
                items(report.bindings) { Text("${safeDiagnosticLabel(it.service)} ← ${providerLabel(it.provider)}") }
                item { DiagnosticsHeading("服务提供冲突", report.conflicts.size) }
                if (report.conflicts.isEmpty()) item { Text("暂无冲突") }
                items(report.conflicts) {
                    Card { Column(Modifier.padding(12.dp)) {
                        Text(safeDiagnosticLabel(it.service), style = MaterialTheme.typography.titleMedium)
                        Text("生效：${providerLabel(it.active)}")
                        Text("被拒绝：${providerLabel(it.rejected)}")
                    } }
                }
                if (report.mismatches.isNotEmpty()) {
                    item { DiagnosticsHeading("声明与实际不一致", report.mismatches.size) }
                    items(report.mismatches) {
                        Text("${safeDiagnosticLabel(it.plugin)} 声明 ${safeDiagnosticLabel(it.service)}，" +
                            "实际：${it.provider?.let(::providerLabel) ?: "未提供"}")
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsHeading(title: String, count: Int) {
    Text("$title（$count）", style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun PluginStatusCard(row: DiagnosticRow, bindings: List<DiagnosticBinding>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(row.kind.label, style = MaterialTheme.typography.labelLarge)
                Text(row.trust.label, color = if (row.trust == DiagnosticTrust.UNVERIFIED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(safeDiagnosticLabel(row.id), style = MaterialTheme.typography.titleSmall)
            row.version?.let { Text("版本 ${safeDiagnosticLabel(it)}", style = MaterialTheme.typography.bodySmall) }
            val byService = bindings.associateBy { it.service }
            row.requires.forEach { service ->
                Text("依赖：${safeDiagnosticLabel(service)} ← ${byService[service]?.provider?.let(::providerLabel) ?: "暂无提供者"}")
            }
            if (row.pluginDependencies.isNotEmpty()) {
                Text("界面插件依赖：${row.pluginDependencies.joinToString("、", transform = ::safeDiagnosticLabel)}")
            }
            if (row.provides.isNotEmpty()) Text("实际提供：${row.provides.joinToString("、", transform = ::safeDiagnosticLabel)}")
            if (row.declaredCapabilities.isNotEmpty()) {
                Text("声明的 UI 能力：${row.declaredCapabilities.joinToString("、", transform = ::safeDiagnosticLabel)}")
            }
            row.reasons.forEach {
                Text(it.code.label + (it.target?.let { key -> "：${safeDiagnosticLabel(key)}" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun providerLabel(id: String): String =
    if (id == PluginHost.HOST_PROVIDER) "宿主" else safeDiagnosticLabel(id)
