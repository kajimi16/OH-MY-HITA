package com.stupidtree.hita.desktop.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 示例插件的交互式 Compose UI 面板。
 *
 * 独立放在单独文件中，避免纯宿主加载测试在未进入 UI 组合时提前解析 Material/Foundation 类。
 */
@Composable
internal fun SamplePluginPanel(
    pluginId: String,
    apiVersion: Int,
    importerAvailable: Boolean,
    initialCount: Int,
    initialAgendaEnabled: Boolean,
    onCountChanged: (Int) -> Unit,
    onAgendaEnabledChanged: (Boolean) -> Unit,
) {
    var count by remember { mutableStateOf(initialCount) }
    var agendaEnabled by remember { mutableStateOf(initialAgendaEnabled) }
    val borderColor = MaterialTheme.colors.onSurface.copy(alpha = 0.16f)
    val mutedColor = MaterialTheme.colors.onSurface.copy(alpha = 0.68f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "Sample Desktop Plugin（API v$apiVersion）",
                style = MaterialTheme.typography.h6,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "插件 ID：$pluginId · 运行于宿主共享 Compose Desktop 运行时（插件侧 compileOnly）",
                style = MaterialTheme.typography.body2,
                color = mutedColor,
            )
            Text(
                if (importerAvailable) {
                    "宿主扩展服务：DesktopTimetableImporter 已就绪（可供教务插件安全导入课表）"
                } else {
                    "宿主扩展服务：DesktopTimetableImporter 当前未注册"
                },
                style = MaterialTheme.typography.caption,
                color = if (importerAvailable) MaterialTheme.colors.secondary else mutedColor,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "交互状态演示",
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "当前计数：$count",
                style = MaterialTheme.typography.body1,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        count += 1
                        onCountChanged(count)
                    },
                ) {
                    Text("计数 +1")
                }
                OutlinedButton(
                    onClick = {
                        count = 0
                        onCountChanged(0)
                    },
                    enabled = count != 0,
                ) {
                    Text("重置")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colors.surface, RoundedCornerShape(8.dp))
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "向「今日日程」注入示例 DDL",
                    style = MaterialTheme.typography.subtitle1,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (agendaEnabled) {
                        "已开启：切换到「今日日程」页即可看到本插件贡献的示例 DDL；卸载插件后会自动清除。"
                    } else {
                        "已关闭：点击右侧开关可实时向「今日日程」发布一条示例 DDL。"
                    },
                    style = MaterialTheme.typography.body2,
                    color = mutedColor,
                )
            }
            Switch(
                checked = agendaEnabled,
                onCheckedChange = { next ->
                    agendaEnabled = next
                    onAgendaEnabledChanged(next)
                },
            )
        }
    }
}
