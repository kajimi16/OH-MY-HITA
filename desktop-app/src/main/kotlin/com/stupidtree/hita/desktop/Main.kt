package com.stupidtree.hita.desktop

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.Divider
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.stupidtree.hita.api.dto.TimetableDefaults
import com.stupidtree.hitax.data.model.timetable.TimeInDay
import kotlinx.coroutines.delay
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import java.util.Properties
import javax.imageio.ImageIO
import kotlin.system.exitProcess

private const val APP_NAME = "OH-MY-HITA Desktop"

private object BuildInfo {
    private val properties: Properties = Properties().apply {
        BuildInfo::class.java.getResourceAsStream("/desktop-build.properties")?.use { load(it) }
    }

    val version: String = properties.getProperty("version", "dev")
    val gradle: String = properties.getProperty("gradle", "unknown")
}

fun main(args: Array<String>) {
    val smoke = "--smoke" in args
    val screenshotPath = args.indexOf("--screenshot").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    println(
        "SMOKE_START app=$APP_NAME version=${BuildInfo.version} " +
            "jdk=${System.getProperty("java.version")} headless=${java.awt.GraphicsEnvironment.isHeadless()}",
    )

    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = APP_NAME,
            state = rememberWindowState(width = 800.dp, height = 600.dp),
        ) {
            MaterialTheme {
                Shell()
            }
        }

        if (smoke) {
            LaunchedEffect(Unit) {
                delay(2500)
                val frame = java.awt.Window.getWindows().filterIsInstance<java.awt.Frame>().firstOrNull()
                if (frame == null) {
                    println("SMOKE_FAIL no AWT frame")
                    exitProcess(1)
                }
                println(
                    "SMOKE_FRAME title='${frame.title}' size=${frame.width}x${frame.height} " +
                        "showing=${frame.isShowing} displayable=${frame.isDisplayable}",
                )
                screenshotPath?.let { path ->
                    val image = Robot().createScreenCapture(Rectangle(frame.bounds))
                    val target = File(path)
                    target.parentFile?.mkdirs()
                    ImageIO.write(image, "png", target)
                    println("SMOKE_SCREENSHOT ${target.absolutePath} ${image.width}x${image.height} exists=${target.isFile}")
                }
                println("SMOKE_OK")
                exitProcess(0)
            }
        }
    }
}

@Composable
private fun Shell() {
    val periods = remember { TimetableDefaults.periods() }
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(APP_NAME, style = MaterialTheme.typography.h4, fontWeight = FontWeight.SemiBold)
        Text(
            "版本 ${BuildInfo.version} · Gradle ${BuildInfo.gradle} · Phase 1.0 启动壳",
            style = MaterialTheme.typography.body2,
            color = Color.Gray,
        )
        Spacer(Modifier.height(8.dp))
        InfoRow("JDK", "${System.getProperty("java.version")} (${System.getProperty("java.vendor")})")
        InfoRow("运行环境", "${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
        InfoRow("java.home", System.getProperty("java.home"))
        Spacer(Modifier.height(8.dp))
        Divider()
        Spacer(Modifier.height(8.dp))
        Text("课表", style = MaterialTheme.typography.h6)
        TimetablePlaceholder(periods)

        Text(
            "Phase 1.0 · 仅启动壳，数据层与插件宿主尚未接入",
            style = MaterialTheme.typography.caption,
            color = Color.Gray,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            modifier = Modifier.width(96.dp),
            style = MaterialTheme.typography.body2,
        )
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.body2,
            color = Color.Gray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ColumnScope.TimetablePlaceholder(periods: List<com.stupidtree.hita.api.dto.TimePeriodDto>) {
    val first = periods.firstOrNull()
    val last = periods.lastOrNull()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .border(1.dp, MaterialTheme.colors.onSurface.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("空课表", style = MaterialTheme.typography.h6)
            Text(
                "共 ${periods.size} 节课时 · 来自 core-api TimetableDefaults",
                style = MaterialTheme.typography.body2,
                color = Color.Gray,
            )
            if (first != null && last != null) {
                Text(
                    "作息 ${TimeInDay(first.fromHour, first.fromMinute)} - ${TimeInDay(last.toHour, last.toMinute)}",
                    style = MaterialTheme.typography.caption,
                    color = Color.Gray,
                )
            }
        }
    }
}
