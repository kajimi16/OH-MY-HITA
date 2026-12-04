package com.stupidtree.hita.desktop

import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** AWT 托盘由 Compose Desktop 的 UI 线程创建、更新和移除。 */
internal class DesktopCourseTray private constructor(
    private val tray: SystemTray,
    private val icon: TrayIcon,
    private val nextCourse: MenuItem,
) : AutoCloseable {
    fun showUpcoming(description: String?) {
        val label = description?.let { "下节课：${it.take(70)}" } ?: "暂无即将开始的课程"
        if (nextCourse.label != label) nextCourse.label = label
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
        fun install(onOpen: () -> Unit, onQuit: () -> Unit): DesktopCourseTray? {
            if (GraphicsEnvironment.isHeadless()) return null
            return runCatching {
                if (!SystemTray.isSupported()) return null
                val tray = SystemTray.getSystemTray()
                val upcoming = MenuItem("暂无即将开始的课程").apply { isEnabled = false }
                val menu = PopupMenu().apply {
                    add(upcoming)
                    addSeparator()
                    add(MenuItem("打开主窗口").apply { addActionListener { onOpen() } })
                    add(MenuItem("退出 OH-MY-HITA").apply { addActionListener { onQuit() } })
                }
                val icon = TrayIcon(loadImage(), "OH-MY-HITA", menu).apply {
                    isImageAutoSize = true
                    addActionListener { onOpen() }
                }
                tray.add(icon)
                DesktopCourseTray(tray, icon, upcoming)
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
