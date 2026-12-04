package com.stupidtree.hitax.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.stupidtree.hitax.market.BuiltinTabIcons

internal data class ShellIconOption(val id: String, val title: String, val renderedIcon: Int)
internal data class ShellPluginOption(val key: String, val title: String)

private val iconTitles = mapOf(
    "check" to "待办", "today" to "今日", "timetable" to "课表", "toys" to "助手",
    "blog" to "资讯", "navigation" to "更多", "plugin" to "插件",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShellAppearancePage(
    current: ShellAppearance,
    tabs: List<ShellIconOption>,
    plugins: List<ShellPluginOption>,
    onChange: (ShellAppearance) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var seedText by rememberSaveable(current.seed) { mutableStateOf(current.seed?.let(::formatShellSeed).orEmpty()) }
    val parsed = parseShellSeed(seedText)
    var resetOpen by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        TopAppBar(
            title = { Text("外观自定义") },
            navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("主题色", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = seedText,
                onValueChange = { if (it.length <= 16) seedText = it },
                label = { Text("HEX 颜色（如 #8D3EB4）") },
                isError = seedText.isNotBlank() && parsed == null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("仅覆盖高亮色，保留当前主题的底色和风格。") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = parsed != null, onClick = { onChange(current.copy(seed = parsed)) }) {
                    Text("应用颜色")
                }
                TextButton(enabled = current.seed != null || seedText.isNotEmpty(), onClick = {
                    seedText = ""
                    onChange(current.copy(seed = null))
                }) { Text("跟随主题色") }
            }
            Text("卡片圆角", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShellCorners.entries.forEach { choice ->
                    FilterChip(
                        selected = current.corners == choice,
                        onClick = { onChange(current.copy(corners = choice)) },
                        label = { Text(choice.title) },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("底栏图标", style = MaterialTheme.typography.titleMedium)
            for (tab in tabs) {
                key(tab.id) {
                    ShellIconRow(tab, current.icons[tab.id]) { icon ->
                        val icons = if (icon == null) current.icons - tab.id else current.icons + (tab.id to icon)
                        onChange(current.copy(icons = icons))
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("插件槽位", style = MaterialTheme.typography.titleMedium)
            Text("从已安装且可用的界面插件添加，最多两个。停用或卸载后保留配置，恢复插件后可继续使用。")
            for (id in current.addedTabs) {
                val title = plugins.firstOrNull { it.key == id }?.title ?: "插件当前不可用"
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f))
                    TextButton(onClick = {
                        onChange(current.copy(addedTabs = current.addedTabs - id, icons = current.icons - id))
                    }) { Text("移除") }
                }
            }
            var addOpen by remember { mutableStateOf(false) }
            val candidates = plugins.filterNot { it.key in current.addedTabs }
            Box {
                OutlinedButton(
                    onClick = { addOpen = true },
                    enabled = candidates.isNotEmpty() && current.addedTabs.size < ShellAppearanceStore.MAX_EXTRA_TABS,
                ) { Text("添加界面插件") }
                DropdownMenu(expanded = addOpen, onDismissRequest = { addOpen = false }) {
                    candidates.forEach { plugin ->
                        DropdownMenuItem(
                            text = { Text(plugin.title) },
                            onClick = {
                                addOpen = false
                                onChange(current.copy(addedTabs = current.addedTabs + plugin.key))
                            },
                        )
                    }
                }
            }
            if (plugins.isEmpty()) Text("没有可用插件，可在插件市场安装或启用。")
            TextButton(onClick = { resetOpen = true }) { Text("恢复默认外观") }
        }
    }
    if (resetOpen) {
        AlertDialog(
            onDismissRequest = { resetOpen = false },
            title = { Text("恢复默认外观？") },
            text = { Text("清除主题色、圆角、底栏图标和手动添加的槽位，不会卸载插件。") },
            confirmButton = {
                TextButton(onClick = {
                    resetOpen = false
                    seedText = ""
                    onChange(ShellAppearance())
                }) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { resetOpen = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ShellIconRow(tab: ShellIconOption, selected: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(tab.renderedIcon), contentDescription = null, modifier = Modifier.size(20.dp))
        Text(tab.title, Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) {
                val title = BuiltinTabIcons.parseName(selected)?.let(iconTitles::get)
                Text(title?.let { "图标：$it" } ?: "更换图标")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("默认图标") }, onClick = {
                    open = false
                    onSelect(null)
                })
                BuiltinTabIcons.available().forEach { name ->
                    val value = BuiltinTabIcons.PREFIX + name
                    val icon = BuiltinTabIcons.resolve(value) ?: return@forEach
                    DropdownMenuItem(
                        text = { Text(iconTitles[name] ?: name) },
                        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
                        onClick = { open = false; onSelect(value) },
                    )
                }
            }
        }
    }
}
