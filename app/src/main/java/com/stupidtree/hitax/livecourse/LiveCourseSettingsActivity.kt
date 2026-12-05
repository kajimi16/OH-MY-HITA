package com.stupidtree.hitax.livecourse

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager

/** One host-owned configuration page shared by the shell and the existing ui-live plugin. */
class LiveCourseSettingsActivity : AppCompatActivity() {
    private var revision by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        revision++
        LiveCourseCoordinator.refresh(this, allowGuard = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val activity = this@LiveCourseSettingsActivity
            var options by remember { mutableStateOf(LiveCourseSettings.read(activity)) }
            fun change(transform: (LiveCourseOptions) -> LiveCourseOptions) {
                LiveCourseSettings.update(activity, transform)
                options = LiveCourseSettings.read(activity)
                revision++
            }
            val notification = remember(revision) { LiveCourseNotifications.allowed(activity) }
            val exact = remember(revision) { LiveCourseAlarm.canExact(activity) }
            val promotion = remember(revision) {
                Build.VERSION.SDK_INT >= 36 &&
                    getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
            }
            val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                revision++
                LiveCourseCoordinator.refresh(activity, allowGuard = true)
                if (!it) openNotificationSettings()
            }
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { finish() }) { Text("返回") }
                            Text("实况课表设置", style = MaterialTheme.typography.headlineSmall)
                        }
                        LiveOption("实况课表", "关闭后立即停止通知和闹钟，保留尚未开始的手动安排。", options.enabled) {
                            change { value -> value.copy(enabled = it) }
                        }
                        LiveOption("自动跟踪普通课程", "从当前课表读取。关闭时仍可由直播课插件手动添加。", options.includeRegular) {
                            change { value -> value.copy(includeRegular = it) }
                        }
                        LiveOption("下课后立即收起", "关闭时仅额外显示 5 分钟「已下课」，不会继续运行前台服务。", options.autoDismiss) {
                            change { value -> value.copy(autoDismiss = it) }
                        }
                        HorizontalDivider()
                        Text("提前时间", style = MaterialTheme.typography.titleMedium)
                        Text("普通课默认提前 10 分钟。选择一个时间后，也会覆盖「直播课」插件的默认 5 分钟。")
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { menu = true }) {
                                Text(options.leadOverride?.let { "提前 $it 分钟" } ?: "跟随默认")
                            }
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                listOf(null, 0, 5, 10, 15, 20, 30, 45, 60).forEach { minutes ->
                                    DropdownMenuItem(
                                        text = { Text(minutes?.let { if (it == 0) "上课时显示" else "提前 $it 分钟" } ?: "跟随默认") },
                                        onClick = { menu = false; change { it.copy(leadOverride = minutes) } },
                                    )
                                }
                            }
                        }
                        HorizontalDivider()
                        Text("系统权限", style = MaterialTheme.typography.titleMedium)
                        Text(if (notification) "通知可用" else "通知被关闭，实况课表不会显示。")
                        OutlinedButton(onClick = {
                            if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else openNotificationSettings()
                        }) { Text("管理通知") }
                        Text(if (exact) "精确闹钟可用" else "精确闹钟未允许：会尽力显示普通通知，提醒可能延迟。")
                        if (Build.VERSION.SDK_INT >= 31 && !exact) {
                            OutlinedButton(onClick = {
                                launchSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                            }) { Text("允许精确闹钟") }
                        }
                        if (Build.VERSION.SDK_INT >= 36) {
                            Text(if (promotion) "系统允许实况展示；胶囊是否显示由系统决定。"
                            else "实况展示未开启，仍会使用通知栏的进度通知。")
                            OutlinedButton(onClick = {
                                if (!launchSettings(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))) {
                                    openNotificationSettings()
                                }
                            }) { Text("管理实况展示") }
                        } else {
                            Text("这个 Android 版本使用通知栏倒计时和进度条。")
                        }
                    }
                }
            }
        }
    }

    private fun openNotificationSettings() {
        val opened = Build.VERSION.SDK_INT >= 26 && launchSettings(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )
        if (!opened) launchSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun launchSettings(intent: Intent): Boolean =
        try { startActivity(intent); true }
        catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "当前设备没有此设置入口", Toast.LENGTH_SHORT).show()
            false
        }

    companion object {
        fun open(context: Context) {
            context.startActivity(Intent(context, LiveCourseSettingsActivity::class.java))
        }
    }
}

@Composable
private fun LiveOption(title: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onCheckedChange = change)
    }
}
