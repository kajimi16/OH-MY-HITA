package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Icon
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Text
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
import androidx.compose.ui.unit.sp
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
    val palette = DesktopDesign.palette
    val busy = state.loading || state.installingPluginId != null
    var query by remember { mutableStateOf("") }
    var showSourceConfig by remember(isCustomSource) { mutableStateOf(isCustomSource) }

    val filteredPreviews = remember(previews, query) {
        val q = query.trim()
        if (q.isEmpty()) previews
        else previews.filter { preview ->
            val p = preview.plugin
            p.name.contains(q, ignoreCase = true) ||
                p.id.contains(q, ignoreCase = true) ||
                p.description.contains(q, ignoreCase = true) ||
                (p.author?.contains(q, ignoreCase = true) == true) ||
                p.tags.any { it.contains(q, ignoreCase = true) }
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部精简状态条 + 搜索框 + 可折叠索引源设置
        DesktopCard(padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DesktopBadge(
                        text = if (isCustomSource) "自定义源" else "官方索引",
                        accent = if (isCustomSource) palette.warning else palette.primary,
                    )
                    val summaryText = buildString {
                        state.index?.let { idx ->
                            append("桌面插件 ${idx.plugins.size} 个")
                            if (idx.skippedNonDesktopCount > 0) {
                                append(" · 已过滤移动端 ${idx.skippedNonDesktopCount} 个")
                            }
                        } ?: append("Registry v2 · SHA-256 强校验")
                    }
                    Text(
                        text = summaryText,
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    DesktopSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索插件名、描述或作者…",
                        modifier = Modifier.width(240.dp),
                    )
                    DesktopSecondaryButton(
                        text = if (state.loading) "刷新中…" else "刷新",
                        icon = DesktopIcons.Refresh,
                        enabled = !busy,
                        onClick = onRefresh,
                    )
                    DesktopGhostButton(
                        text = if (showSourceConfig) "收起配置" else "源配置",
                        color = if (showSourceConfig) palette.primary else palette.textSecondary,
                        onClick = { showSourceConfig = !showSourceConfig },
                    )
                }

                if (showSourceConfig || state.error != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DesktopTextField(
                            value = state.urlInput,
                            onValueChange = onUrlInputChanged,
                            label = "插件索引 URL（https:// 或 file://）",
                            placeholder = "输入插件市场索引地址…",
                            enabled = !busy,
                            height = 34.dp,
                            modifier = Modifier.weight(1f),
                        )
                        DesktopSecondaryButton(
                            text = "应用",
                            enabled = !busy,
                            onClick = onRefresh,
                        )
                        DesktopSecondaryButton(
                            text = "本地 JSON…",
                            enabled = !busy,
                            onClick = onPickLocalIndex,
                        )
                        DesktopGhostButton(
                            text = "恢复默认",
                            enabled = !busy && state.urlInput.trim() != DesktopConfig.DEFAULT_MARKET_INDEX_URL,
                            onClick = onResetDefault,
                        )
                    }
                }
                DesktopAsyncProgressLine(busy = busy)
            }
        }

        if (state.installProgress != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.infoBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.primaryBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = state.installProgress,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.infoText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        state.error?.let { err ->
            DesktopCard(
                backgroundColor = palette.dangerSoft,
                borderColor = palette.danger.copy(alpha = 0.4f),
                padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(DesktopIcons.AlertCircle, contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
                    Text(
                        text = "索引加载失败：$err（不影响已安装插件）",
                        fontSize = 13.sp,
                        color = palette.danger,
                        modifier = Modifier.weight(1f),
                    )
                    DesktopSecondaryButton(text = "重试", enabled = !busy, accent = palette.danger, onClick = onRefresh)
                }
            }
        }

        state.installError?.let { installErr ->
            DesktopCard(
                backgroundColor = palette.dangerSoft,
                borderColor = palette.danger.copy(alpha = 0.4f),
                padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(DesktopIcons.AlertCircle, contentDescription = null, tint = palette.danger, modifier = Modifier.size(18.dp))
                    SelectionContainer(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "安装插件失败：$installErr",
                            fontSize = 13.sp,
                            color = palette.danger,
                        )
                    }
                    DesktopSecondaryButton(text = "关闭", accent = palette.danger, onClick = onDismissInstallError)
                }
            }
        }

        val warnings = state.index?.parseWarnings.orEmpty()
        if (warnings.isNotEmpty()) {
            Text(
                text = "索引包含 ${warnings.size} 条格式异常条目已自动跳过：${warnings.first()}",
                fontSize = 12.sp,
                color = palette.warning,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 主体区域：空态 / 响应式卡片网格
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when {
                state.index == null && state.loading -> {
                    DesktopEmptyState(
                        icon = DesktopIcons.Refresh,
                        title = "正在连接插件索引源",
                        subtitle = "正在拉取桌面端插件清单与依赖校验信息…",
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                state.index == null && state.error != null -> {
                    DesktopEmptyState(
                        icon = DesktopIcons.AlertCircle,
                        title = "无法连接到插件索引源",
                        subtitle = "请检查网络或代理设置，或点击「本地 JSON…」选择离线索引，也可以返回「已安装插件」安装本地 JAR。",
                        actionLabel = "加载本地索引…",
                        onAction = onPickLocalIndex,
                        secondaryActionLabel = "返回已安装",
                        onSecondaryAction = onSwitchToInstalled,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                previews.isEmpty() -> {
                    val skipped = state.index?.skippedNonDesktopCount ?: 0
                    val detail = buildString {
                        if (skipped > 0) {
                            append("当前索引包含 $skipped 个移动端插件，暂未包含桌面端（JAR）条目。")
                        } else {
                            append("当前索引中暂无可用桌面端插件。")
                        }
                    }
                    DesktopEmptyState(
                        icon = DesktopIcons.Market,
                        title = "暂无桌面端插件",
                        subtitle = detail,
                        actionLabel = "加载本地索引…",
                        onAction = onPickLocalIndex,
                        secondaryActionLabel = "返回已安装",
                        onSecondaryAction = onSwitchToInstalled,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                filteredPreviews.isEmpty() -> {
                    DesktopEmptyState(
                        icon = DesktopIcons.Search,
                        title = "未找到匹配的插件",
                        subtitle = "没有符合「$query」的桌面插件。",
                        actionLabel = "清空搜索",
                        onAction = { query = "" },
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                else -> {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val twoColumn = maxWidth >= 700.dp
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (twoColumn) {
                                val rows = filteredPreviews.chunked(2)
                                for (rowItems in rows) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        for (preview in rowItems) {
                                            MarketPluginCard(
                                                preview = preview,
                                                isCustomSource = isCustomSource,
                                                installingThis = state.installingPluginId == preview.plugin.id,
                                                anyBusy = busy,
                                                onInstallClick = { onRequestInstall(preview) },
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                            )
                                        }
                                        if (rowItems.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                for (preview in filteredPreviews) {
                                    MarketPluginCard(
                                        preview = preview,
                                        isCustomSource = isCustomSource,
                                        installingThis = state.installingPluginId == preview.plugin.id,
                                        anyBusy = busy,
                                        onInstallClick = { onRequestInstall(preview) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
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
    onInstallClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val plugin = preview.plugin
    val trustColor = when (plugin.trustTier) {
        MarketTrustTier.OFFICIAL -> palette.primary
        MarketTrustTier.VERIFIED -> palette.secondary
        MarketTrustTier.COMMUNITY -> palette.warning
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

    DesktopCard(
        modifier = modifier,
        padding = PaddingValues(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DesktopPluginBadge(
                    pluginId = plugin.id,
                    label = plugin.name,
                    size = 40.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = plugin.name,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        DesktopBadge(
                            text = "v${plugin.version}",
                            accent = palette.textSecondary,
                            backgroundColor = palette.subtleSurface,
                        )
                    }
                    Text(
                        text = plugin.id,
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (preview.installStatus == MarketInstallStatus.NOT_INSTALLED ||
                    preview.installStatus == MarketInstallStatus.UPGRADE_AVAILABLE
                ) {
                    DesktopPrimaryButton(
                        text = buttonLabel,
                        icon = DesktopIcons.Download,
                        enabled = buttonEnabled,
                        onClick = onInstallClick,
                    )
                } else {
                    DesktopSecondaryButton(
                        text = buttonLabel,
                        enabled = buttonEnabled,
                        onClick = onInstallClick,
                    )
                }
            }

            if (plugin.description.isNotBlank()) {
                Text(
                    text = plugin.description,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = palette.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DesktopBadge(text = plugin.trustTier.label, accent = trustColor)
                if (isCustomSource) {
                    DesktopBadge(text = "自定义源", accent = palette.warningText, backgroundColor = palette.warningBg)
                }
                DesktopBadge(
                    text = if (preview.hostCompatible) "兼容桌面端" else "需要更高版本宿主",
                    accent = if (preview.hostCompatible) palette.successText else palette.dangerText,
                    backgroundColor = if (preview.hostCompatible) palette.successBg else palette.dangerBg,
                )
                when (preview.installStatus) {
                    MarketInstallStatus.INSTALLED_SAME ->
                        DesktopBadge(text = "已安装 v${preview.installedVersion}", accent = palette.infoText, backgroundColor = palette.infoBg)
                    MarketInstallStatus.UPGRADE_AVAILABLE ->
                        DesktopBadge(text = "可升级 ${preview.installedVersion} → ${plugin.version}", accent = palette.infoText, backgroundColor = palette.infoBg)
                    MarketInstallStatus.INSTALLED_NEWER ->
                        DesktopBadge(text = "本地更高 v${preview.installedVersion}", accent = palette.textMuted, backgroundColor = palette.subtleSurface)
                    MarketInstallStatus.NOT_INSTALLED -> Unit
                }
            }

            Spacer(Modifier.weight(1f, fill = true))

            val metaParts = buildList {
                plugin.author?.let { add(it) }
                if (plugin.artifact.size > 0L) add(formatByteSize(plugin.artifact.size))
                if (plugin.artifact.sha256.length >= 10) add("SHA ${plugin.artifact.sha256.take(10)}…")
            }
            if (metaParts.isNotEmpty() || !preview.canInstall) {
                if (preview.canInstall) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        fontSize = 11.5.sp,
                        style = TabularNumeralStyle,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    val errorText = preview.errorSummaries.joinToString("；")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.dangerBg, RoundedCornerShape(8.dp))
                            .border(0.75.dp, palette.dangerText.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "无法安装：$errorText",
                            fontSize = 11.5.sp,
                            color = palette.dangerText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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
    val palette = DesktopDesign.palette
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "即将安装「${plugin.name}」v${plugin.version}（${plugin.id}）。",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                )
                Text(
                    text = "来源标记：$riskReason · 信任层级：${plugin.trustTier.label}",
                    fontSize = 12.sp,
                    color = palette.warning,
                )
                Text(
                    text = "索引源：$sourceUrl",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (planNodes.isNotEmpty()) {
                    Text(
                        text = "安装计划（${planNodes.size} 项）：" +
                            planNodes.joinToString(" → ") { "${it.manifest.id.value}@${it.manifest.version}" },
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                }
                Text(
                    text = "SHA-256：${plugin.artifact.sha256.take(16)}…（安装前将强制完整校验）",
                    fontSize = 12.sp,
                    color = palette.textMuted,
                )
                Text(
                    text = "注意：桌面端 JAR 插件与宿主共享 JVM 进程权限，请仅从你信任的开发者或索引源安装。",
                    fontSize = 12.sp,
                    color = palette.danger,
                )
            }
        },
        dismissButton = {
            DesktopGhostButton(text = "取消", onClick = onDismiss)
        },
        confirmButton = {
            DesktopPrimaryButton(text = "确认安装", onClick = onConfirm)
        },
    )
}

internal fun formatByteSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}
