package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.host.DesktopPluginHost
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class DesktopMarketUiState(
    val urlInput: String = DesktopConfig.DEFAULT_MARKET_INDEX_URL,
    val activeUrl: String = DesktopConfig.DEFAULT_MARKET_INDEX_URL,
    val loading: Boolean = false,
    val index: DesktopMarketIndex? = null,
    val error: String? = null,
    val installingPluginId: String? = null,
    val installProgress: String? = null,
    val installError: String? = null,
)

@Composable
internal fun DesktopMarketView(
    host: DesktopPluginHost,
    pluginsDir: File,
    installed: List<InstalledPluginInfo>,
    marketIndexUrl: String,
    onMarketIndexUrlChanged: (String) -> Unit,
    onPluginsChanged: () -> Unit,
    onSwitchToInstalled: () -> Unit,
    onPickLocalIndexFile: () -> File?,
    snackbar: SnackbarHostState,
    client: DesktopMarketClient = remember { DesktopMarketClient() },
    resolver: DesktopMarketResolver = remember { DesktopMarketResolver(DESKTOP_API_VERSION) },
    logger: DesktopLogger? = null,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var state by remember {
        mutableStateOf(
            DesktopMarketUiState(
                urlInput = marketIndexUrl,
                activeUrl = marketIndexUrl,
            ),
        )
    }
    var pendingConfirm by remember { mutableStateOf<DesktopMarketPluginPreview?>(null) }

    fun loadIndex(targetUrl: String) {
        val trimmed = targetUrl.trim()
        if (trimmed.isEmpty()) {
            state = state.copy(error = "请输入有效的索引 URL（支持 https://、http:// 或 file://）")
            return
        }
        val normalized = DesktopConfig.normalizeMarketIndexUrl(trimmed)
        if (normalized != trimmed) {
            state = state.copy(error = "不支持的索引地址协议，仅支持 https://、http:// 或 file://")
            return
        }
        onMarketIndexUrlChanged(normalized)
        state = state.copy(
            urlInput = normalized,
            activeUrl = normalized,
            loading = true,
            error = null,
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { client.fetchIndex(normalized) }
            }
            result.onSuccess { fetched ->
                state = state.copy(
                    loading = false,
                    index = fetched,
                    error = null,
                )
            }.onFailure { err ->
                val message = err.message ?: err.javaClass.simpleName
                logger?.error("[market] fetchIndex failed: $message", err)
                state = state.copy(
                    loading = false,
                    error = message,
                )
            }
        }
    }

    fun executeInstall(preview: DesktopMarketPluginPreview) {
        val plan = preview.plan ?: return
        val targetId = preview.plugin.id
        state = state.copy(
            installingPluginId = targetId,
            installProgress = "正在准备安装 ${preview.plugin.name}…",
            installError = null,
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    client.installPlan(
                        host = host,
                        pluginsDir = pluginsDir,
                        plan = plan,
                        onProgress = { msg ->
                            scope.launch {
                                if (state.installingPluginId == targetId) {
                                    state = state.copy(installProgress = msg)
                                }
                            }
                        },
                    )
                }
            }
            state = state.copy(installingPluginId = null, installProgress = null)
            result.onSuccess { outcome ->
                onPluginsChanged()
                val summary = outcome.plugins.joinToString("、") { item ->
                    val verb = if (item.updated) "更新" else "安装"
                    "$verb ${item.displayName} v${item.version}"
                }
                logger?.info("[market] installed id=$targetId: $summary")
                snackbar.showSnackbar("市场操作完成：$summary")
            }.onFailure { err ->
                val message = err.message ?: err.javaClass.simpleName
                state = state.copy(installError = message)
                logger?.error("[market] install failed id=$targetId: $message", err)
                snackbar.showSnackbar("安装失败：$message")
            }
        }
    }

    LaunchedEffect(Unit) {
        if (state.index == null && !state.loading) {
            loadIndex(marketIndexUrl)
        }
    }

    val previews = remember(state.index, installed) {
        state.index?.let { resolver.previewAll(it, installed) }.orEmpty()
    }
    val isCustomSource = state.activeUrl != DesktopConfig.DEFAULT_MARKET_INDEX_URL

    DesktopMarketContent(
        state = state,
        previews = previews,
        isCustomSource = isCustomSource,
        onUrlInputChanged = { state = state.copy(urlInput = it) },
        onRefresh = { loadIndex(state.urlInput) },
        onResetDefault = {
            loadIndex(DesktopConfig.DEFAULT_MARKET_INDEX_URL)
        },
        onPickLocalIndex = {
            val picked = onPickLocalIndexFile()
            if (picked != null) {
                loadIndex(picked.toURI().toString())
            }
        },
        onSwitchToInstalled = onSwitchToInstalled,
        onRequestInstall = { preview ->
            if (preview.plugin.trustTier.requiresConfirmation || isCustomSource) {
                pendingConfirm = preview
            } else {
                executeInstall(preview)
            }
        },
        onDismissInstallError = { state = state.copy(installError = null) },
        modifier = modifier,
    )

    val confirmTarget = pendingConfirm
    if (confirmTarget != null) {
        MarketInstallConfirmDialog(
            preview = confirmTarget,
            sourceUrl = state.activeUrl,
            isCustomSource = isCustomSource,
            onDismiss = { pendingConfirm = null },
            onConfirm = {
                pendingConfirm = null
                executeInstall(confirmTarget)
            },
        )
    }
}

@Composable
internal fun DesktopMarketContent(
    state: DesktopMarketUiState,
    previews: List<DesktopMarketPluginPreview>,
    isCustomSource: Boolean,
    onUrlInputChanged: (String) -> Unit,
    onRefresh: () -> Unit,
    onResetDefault: () -> Unit,
    onPickLocalIndex: () -> Unit,
    onSwitchToInstalled: () -> Unit,
    onRequestInstall: (DesktopMarketPluginPreview) -> Unit,
    onDismissInstallError: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.68f)
    val borderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.16f)
    val busy = state.loading || state.installingPluginId != null

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 索引源配置栏（支持自定义 URL / 镜像源 / 本地 file:// 夹具）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.urlInput,
                    onValueChange = onUrlInputChanged,
                    label = { Text("插件索引 URL（Registry v2 / file://）") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onRefresh, enabled = !busy) {
                    Text(if (state.loading) "刷新中…" else "刷新")
                }
                OutlinedButton(onClick = onPickLocalIndex, enabled = !busy) {
                    Text("本地索引…")
                }
                TextButton(
                    onClick = onResetDefault,
                    enabled = !busy && state.urlInput.trim() != DesktopConfig.DEFAULT_MARKET_INDEX_URL,
                ) {
                    Text("恢复默认")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val sourceHint = buildString {
                    append(if (isCustomSource) "当前使用自定义索引源" else "当前使用官方默认索引")
                    state.index?.let { idx ->
                        append(" · 桌面插件 ${idx.plugins.size} 个")
                        if (idx.skippedNonDesktopCount > 0) {
                            append("（已过滤移动端插件 ${idx.skippedNonDesktopCount} 个）")
                        }
                    }
                }
                Text(
                    sourceHint,
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "宿主 API v$DESKTOP_API_VERSION · SHA-256 强校验",
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                )
            }
        }

        if (state.loading || state.installProgress != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.primary.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                    .border(0.5.dp, MaterialTheme.colors.primary.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    state.installProgress ?: "正在拉取并解析插件索引…",
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colors.primary,
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        state.error?.let { err ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.error.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                    .border(1.dp, MaterialTheme.colors.error.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "索引加载失败：$err（不影响已安装插件）",
                    style = MaterialTheme.typography.body2,
                    color = MaterialTheme.colors.error,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onRefresh, enabled = !busy) {
                    Text("重试")
                }
            }
        }

        state.installError?.let { installErr ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.error.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                    .border(1.dp, MaterialTheme.colors.error.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    Text(
                        "安装插件失败：$installErr",
                        style = MaterialTheme.typography.body2,
                        color = MaterialTheme.colors.error,
                    )
                }
                OutlinedButton(onClick = onDismissInstallError) {
                    Text("关闭")
                }
            }
        }

        val warnings = state.index?.parseWarnings.orEmpty()
        if (warnings.isNotEmpty()) {
            Text(
                "索引包含 ${warnings.size} 条格式异常条目已自动跳过：${warnings.first()}",
                style = MaterialTheme.typography.caption,
                color = warningAccentColor(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 主体区域：空态 / 插件列表
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when {
                state.index == null && state.loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(1.dp, borderColor, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("正在加载在线市场索引…", style = MaterialTheme.typography.body2, color = mutedColor)
                    }
                }
                state.index == null && state.error != null -> {
                    MarketEmptyOrErrorBox(
                        title = "无法连接到插件索引源",
                        detail = "请检查网络或切换镜像/本地测试索引文件（file://），也可以在「已安装插件」页手动安装本地 .jar 插件。",
                        borderColor = borderColor,
                        mutedColor = mutedColor,
                        onPickLocalIndex = onPickLocalIndex,
                        onSwitchToInstalled = onSwitchToInstalled,
                    )
                }
                previews.isEmpty() -> {
                    val skipped = state.index?.skippedNonDesktopCount ?: 0
                    val detail = buildString {
                        if (skipped > 0) {
                            append("当前索引已包含 $skipped 个移动端插件，但 desktopPlugins[] 中暂未发布适配桌面端（JAR）的插件。\n")
                        } else {
                            append("当前索引中的 desktopPlugins[] 暂无可用条目。\n")
                        }
                        append("你可以在上方填入自定义测试索引 URL（https:// 或 file://），点击「本地索引…」选择本地索引 JSON，或切回「已安装插件」安装本地 .jar。")
                    }
                    MarketEmptyOrErrorBox(
                        title = "当前索引暂无桌面端插件",
                        detail = detail,
                        borderColor = borderColor,
                        mutedColor = mutedColor,
                        onPickLocalIndex = onPickLocalIndex,
                        onSwitchToInstalled = onSwitchToInstalled,
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (preview in previews) {
                            MarketPluginCard(
                                preview = preview,
                                isCustomSource = isCustomSource,
                                installingThis = state.installingPluginId == preview.plugin.id,
                                anyBusy = busy,
                                borderColor = borderColor,
                                mutedColor = mutedColor,
                                onInstallClick = { onRequestInstall(preview) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketEmptyOrErrorBox(
    title: String,
    detail: String,
    borderColor: Color,
    mutedColor: Color,
    onPickLocalIndex: () -> Unit,
    onSwitchToInstalled: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.SemiBold)
        Text(
            detail,
            style = MaterialTheme.typography.body2,
            color = mutedColor,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickLocalIndex) { Text("加载本地索引…") }
            OutlinedButton(onClick = onSwitchToInstalled) { Text("返回已安装插件") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarketPluginCard(
    preview: DesktopMarketPluginPreview,
    isCustomSource: Boolean,
    installingThis: Boolean,
    anyBusy: Boolean,
    borderColor: Color,
    mutedColor: Color,
    onInstallClick: () -> Unit,
) {
    val plugin = preview.plugin
    val trustColor = when (plugin.trustTier) {
        MarketTrustTier.OFFICIAL -> MaterialTheme.colors.primary
        MarketTrustTier.VERIFIED -> MaterialTheme.colors.secondary
        MarketTrustTier.COMMUNITY -> warningAccentColor()
    }
    val apiBadgeColor = if (preview.hostCompatible) {
        MaterialTheme.colors.secondary
    } else {
        MaterialTheme.colors.error
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${plugin.name}  v${plugin.version}",
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    plugin.id,
                    style = MaterialTheme.typography.caption,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val buttonLabel = when {
                installingThis -> "安装中…"
                !preview.canInstall -> "不可安装"
                preview.installStatus == MarketInstallStatus.INSTALLED_SAME -> "已安装"
                preview.installStatus == MarketInstallStatus.UPGRADE_AVAILABLE -> "更新"
                preview.installStatus == MarketInstallStatus.INSTALLED_NEWER -> "覆盖安装"
                else -> "安装"
            }
            val buttonEnabled = !anyBusy &&
                preview.canInstall &&
                preview.installStatus != MarketInstallStatus.INSTALLED_SAME

            if (preview.installStatus == MarketInstallStatus.NOT_INSTALLED ||
                preview.installStatus == MarketInstallStatus.UPGRADE_AVAILABLE
            ) {
                Button(onClick = onInstallClick, enabled = buttonEnabled) {
                    Text(buttonLabel)
                }
            } else {
                OutlinedButton(onClick = onInstallClick, enabled = buttonEnabled) {
                    Text(buttonLabel)
                }
            }
        }

        // 徽章行：信任等级 / 自定义源 / API 兼容性 / 已安装状态
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MarketBadgePill(text = plugin.trustTier.label, accent = trustColor)
            if (isCustomSource) {
                MarketBadgePill(text = "自定义源", accent = warningAccentColor())
            }
            val apiLabel = if (preview.hostCompatible) {
                "Desktop API v${plugin.requiresApi} · 兼容"
            } else {
                "需要 API v${plugin.requiresApi} · 不兼容"
            }
            MarketBadgePill(text = apiLabel, accent = apiBadgeColor)

            when (preview.installStatus) {
                MarketInstallStatus.INSTALLED_SAME ->
                    MarketBadgePill(text = "已安装 v${preview.installedVersion}", accent = MaterialTheme.colors.primary)
                MarketInstallStatus.UPGRADE_AVAILABLE ->
                    MarketBadgePill(
                        text = "当前 v${preview.installedVersion} → v${plugin.version}",
                        accent = MaterialTheme.colors.primary,
                    )
                MarketInstallStatus.INSTALLED_NEWER ->
                    MarketBadgePill(
                        text = "本地版本更高（v${preview.installedVersion}）",
                        accent = mutedColor,
                    )
                MarketInstallStatus.NOT_INSTALLED -> Unit
            }
        }

        if (plugin.description.isNotBlank()) {
            Text(
                plugin.description,
                style = MaterialTheme.typography.body2,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val metaParts = buildList {
            plugin.author?.let { add("作者：$it") }
            if (plugin.artifact.size > 0L) add("体积：${formatByteSize(plugin.artifact.size)}")
            if (plugin.artifact.sha256.length >= 12) add("SHA-256：${plugin.artifact.sha256.take(12)}…")
            if (plugin.manifest.provides.isNotEmpty()) {
                add("提供能力：${plugin.manifest.provides.joinToString(", ") { it.value }}")
            }
            plugin.repo?.let { add("仓库：$it") }
        }
        if (metaParts.isNotEmpty()) {
            Text(
                metaParts.joinToString(" · "),
                style = MaterialTheme.typography.caption,
                color = mutedColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // :plugin-resolver 依赖与兼容性解析预览区
        if (preview.canInstall) {
            val plan = requireNotNull(preview.plan)
            val planText = buildString {
                if (preview.dependencyNodes.isEmpty() && preview.reusedInstalledIds.isEmpty()) {
                    append("依赖解析通过：无额外依赖，将安装 ${plugin.id}@${plugin.version}")
                } else {
                    append("依赖解析计划（按安装顺序 ${plan.nodes.size} 项）：")
                    append(plan.nodes.joinToString(" → ") { "${it.manifest.id.value}@${it.manifest.version}" })
                    if (preview.reusedInstalledIds.isNotEmpty()) {
                        append("\n已复用本地依赖：${preview.reusedInstalledIds.joinToString(", ")}")
                    }
                }
                if (preview.warnings.isNotEmpty()) {
                    append("\n提示：")
                    append(preview.warnings.joinToString("；") { it.detail ?: it.code.name })
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.primary.copy(alpha = 0.06f), RoundedCornerShape(6.dp))
                    .border(0.5.dp, MaterialTheme.colors.primary.copy(alpha = 0.24f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    planText,
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.85f),
                )
            }
        } else {
            val errorText = preview.errorSummaries.joinToString("\n") { "• $it" }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.error.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                    .border(0.5.dp, MaterialTheme.colors.error.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    "无法安装（:plugin-resolver 校验未通过）：\n$errorText",
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colors.error,
                )
            }
        }
    }
}

@Composable
private fun MarketInstallConfirmDialog(
    preview: DesktopMarketPluginPreview,
    sourceUrl: String,
    isCustomSource: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val plugin = preview.plugin
    val planNodes = preview.plan?.nodes.orEmpty()
    val riskReason = buildList {
        if (plugin.trustTier == MarketTrustTier.COMMUNITY) add("社区未认证插件")
        if (isCustomSource) add("自定义索引源")
    }.joinToString(" / ")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认安装桌面插件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "即将安装「${plugin.name}」v${plugin.version}（${plugin.id}）。",
                    style = MaterialTheme.typography.body2,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "来源标记：$riskReason · 信任层级：${plugin.trustTier.label}",
                    style = MaterialTheme.typography.caption,
                    color = warningAccentColor(),
                )
                Text(
                    "索引源：$sourceUrl",
                    style = MaterialTheme.typography.caption,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (planNodes.isNotEmpty()) {
                    Text(
                        "安装计划（${planNodes.size} 项）：" +
                            planNodes.joinToString(" → ") { "${it.manifest.id.value}@${it.manifest.version}" },
                        style = MaterialTheme.typography.caption,
                    )
                }
                Text(
                    "SHA-256：${plugin.artifact.sha256.take(16)}…（安装前将强制完整校验）",
                    style = MaterialTheme.typography.caption,
                )
                Text(
                    "注意：桌面端 JAR 插件与宿主共享 JVM 进程权限，请仅从你信任的开发者或索引源安装。",
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colors.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text("确认安装") }
        },
    )
}

@Composable
private fun MarketBadgePill(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .background(accent.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
            .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption,
            fontWeight = FontWeight.Medium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun warningAccentColor(): Color =
    if (MaterialTheme.colors.isLight) Color(0xFFB26A00) else Color(0xFFFFB74D)

internal fun formatByteSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}
