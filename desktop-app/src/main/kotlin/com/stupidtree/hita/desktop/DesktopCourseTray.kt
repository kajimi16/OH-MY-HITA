package com.stupidtree.hita.desktop

import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** 纯 JVM 托盘菜单状态快照，用于同步文案与单元测试验证。 */
internal data class DesktopTrayMenuSnapshot(
    val upcomingLabel: String,
    val compactPinLabel: String,
    val alwaysOnTopLabel: String,
    val tooltip: String,
)

internal fun buildDesktopTrayMenuSnapshot(
    nextCourseDescription: String?,
    alwaysOnTop: Boolean,
    compactPinMode: Boolean,
): DesktopTrayMenuSnapshot {
    val upcomingLabel = nextCourseDescription?.let { "下节课：${it.take(70)}" } ?: "今天暂无后续课程"
    val compactPinLabel = if (compactPinMode) "取消置顶小窗" else "置顶今日小窗"
    val alwaysOnTopLabel = if (alwaysOnTop) "✓ 窗口置顶" else "窗口置顶"
    val tooltip = nextCourseDescription?.take(63) ?: when {
        compactPinMode && alwaysOnTop -> "OH-MY-HITA · 置顶今日小窗"
        compactPinMode -> "OH-MY-HITA · 今日小窗"
        alwaysOnTop -> "OH-MY-HITA · 窗口置顶"
        else -> "OH-MY-HITA"
    }
    return DesktopTrayMenuSnapshot(
        upcomingLabel = upcomingLabel,
        compactPinLabel = compactPinLabel,
        alwaysOnTopLabel = alwaysOnTopLabel,
        tooltip = tooltip,
    )
}

/** AWT 托盘由 Compose Desktop 的 UI 线程创建、更新和移除。 */
internal class DesktopCourseTray private constructor(
    private val tray: SystemTray,
    private val icon: TrayIcon,
    private val nextCourse: MenuItem,
    private val compactPinItem: MenuItem,
    private val alwaysOnTopItem: MenuItem,
) : AutoCloseable {
    private var lastUpcomingDescription: String? = null
    private var lastAlwaysOnTop: Boolean = false
    private var lastCompactPinMode: Boolean = false

    fun showUpcoming(description: String?) {
        lastUpcomingDescription = description
        applySnapshot()
    }

    fun updatePinState(alwaysOnTop: Boolean, compactPinMode: Boolean) {
        lastAlwaysOnTop = alwaysOnTop
        lastCompactPinMode = compactPinMode
        applySnapshot()
    }

    private fun applySnapshot() {
        val snapshot = buildDesktopTrayMenuSnapshot(
            nextCourseDescription = lastUpcomingDescription,
            alwaysOnTop = lastAlwaysOnTop,
            compactPinMode = lastCompactPinMode,
        )
        if (nextCourse.label != snapshot.upcomingLabel) nextCourse.label = snapshot.upcomingLabel
        if (compactPinItem.label != snapshot.compactPinLabel) compactPinItem.label = snapshot.compactPinLabel
        if (alwaysOnTopItem.label != snapshot.alwaysOnTopLabel) alwaysOnTopItem.label = snapshot.alwaysOnTopLabel
        if (icon.toolTip != snapshot.tooltip) icon.toolTip = snapshot.tooltip
    }

    fun showReminder(course: String, place: String?, startTime: String) {
        // 系统通知仅在用户启用后发送；不向日志写入课程或地点。
        val message = listOfNotNull(course, startTime, place?.takeIf(String::isNotBlank))
            .joinToString(" · ")
        runCatching {
            icon.displayMessage("OH-MY-HITA · 上课提醒", message, TrayIcon.MessageType.INFO)
        }
    }

    override fun close() {
        runCatching { tray.remove(icon) }
    }

    companion object {
        fun install(
            onOpen: () -> Unit,
            onQuit: () -> Unit,
            initialAlwaysOnTop: Boolean = false,
            initialCompactPinMode: Boolean = false,
            onToggleCompactPin: () -> Unit = {},
            onToggleAlwaysOnTop: () -> Unit = {},
        ): DesktopCourseTray? {
            if (GraphicsEnvironment.isHeadless()) return null
            return runCatching {
                if (!SystemTray.isSupported()) return null
                val tray = SystemTray.getSystemTray()
                val initial = buildDesktopTrayMenuSnapshot(
                    nextCourseDescription = null,
                    alwaysOnTop = initialAlwaysOnTop,
                    compactPinMode = initialCompactPinMode,
                )
                val upcoming = MenuItem(initial.upcomingLabel).apply { isEnabled = false }
                val compactPinItem = MenuItem(initial.compactPinLabel).apply {
                    addActionListener { onToggleCompactPin() }
                }
                val alwaysOnTopItem = MenuItem(initial.alwaysOnTopLabel).apply {
                    addActionListener { onToggleAlwaysOnTop() }
                }
                val menu = PopupMenu().apply {
                    add(upcoming)
                    addSeparator()
                    add(MenuItem("打开主窗口").apply { addActionListener { onOpen() } })
                    add(compactPinItem)
                    add(alwaysOnTopItem)
                    addSeparator()
                    add(MenuItem("退出 OH-MY-HITA").apply { addActionListener { onQuit() } })
                }
                val icon = TrayIcon(loadImage(), initial.tooltip, menu).apply {
                    isImageAutoSize = true
                    addActionListener { onOpen() }
                }
                tray.add(icon)
                DesktopCourseTray(tray, icon, upcoming, compactPinItem, alwaysOnTopItem).apply {
                    updatePinState(initialAlwaysOnTop, initialCompactPinMode)
                }
            }.getOrNull()
        }

        private fun loadImage(): BufferedImage =
            DesktopCourseTray::class.java.getResourceAsStream("/desktop-icon.png")
                ?.use { ImageIO.read(it) }
                ?: BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB).also { image ->
                    val graphics = image.createGraphics()
                    try {
                        graphics.color = Color(51, 87, 204)
                        graphics.fillOval(1, 1, 22, 22)
                        graphics.color = Color.WHITE
                        graphics.drawString("H", 8, 17)
                    } finally {
                        graphics.dispose()
                    }
                }
    }
}

internal fun shouldHideToTray(closeToTray: Boolean, trayInstalled: Boolean): Boolean =
    closeToTray && trayInstalled
