package com.stupidtree.hita.desktop

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
import java.io.File
import javax.imageio.ImageIO

/** 运行时探测到的系统 CJK 字体文件。 */
data class CjkFontFiles(
    val regular: File,
    val bold: File? = null,
)

private data class FontCandidate(
    val regularName: String,
    val boldName: String? = null,
)

private val WINDOWS_FONT_CANDIDATES = listOf(
    FontCandidate("msyh.ttc", "msyhbd.ttc"),
    FontCandidate("msyh.ttf", "msyhbd.ttf"),
    FontCandidate("Deng.ttf", "Dengb.ttf"),
    FontCandidate("simhei.ttf", null),
    FontCandidate("simsun.ttc", null),
)

private val MACOS_FONT_CANDIDATES = listOf(
    FontCandidate("PingFang.ttc", null),
    FontCandidate("STHeiti Medium.ttc", null),
    FontCandidate("Hiragino Sans GB.ttc", null),
)

private val LINUX_FONT_CANDIDATES = listOf(
    FontCandidate("NotoSansCJK-Regular.ttc", "NotoSansCJK-Bold.ttc"),
    FontCandidate("NotoSansCJKSC-Regular.otf", "NotoSansCJKSC-Bold.otf"),
    FontCandidate("wqy-zenhei.ttc", null),
)

private const val DESKTOP_ICON_RESOURCE = "desktop-icon.png"

/**
 * 配置桌面端跨平台显示属性（在 `application {}` 创建 AWT 窗口前调用）。
 *
 * 注意保留 JVM 原生 HiDPI 缩放能力，不强行压平 `sun.java2d.uiScale`。
 */
fun configurePlatformDisplayProperties(
    osName: String = System.getProperty("os.name", ""),
) {
    if (DesktopPaths.detectOs(osName) == DesktopOs.MACOS) {
        System.setProperty("apple.awt.application.name", APP_NAME)
    }
}

/**
 * 按操作系统优先级查找本地 CJK 系统字体文件，解决 Windows / Linux 中文渲染为方框或回退异常的问题。
 */
fun resolveCjkFontFiles(
    osName: String = System.getProperty("os.name", ""),
    env: Map<String, String> = System.getenv(),
    extraDirs: List<File> = emptyList(),
): CjkFontFiles? {
    val os = DesktopPaths.detectOs(osName)
    val dirs = buildList {
        addAll(extraDirs.filter { it.isDirectory })
        when (os) {
            DesktopOs.WINDOWS -> {
                val winDir = env["WINDIR"]?.trim()?.takeIf { it.isNotEmpty() } ?: """C:\Windows"""
                add(File(winDir, "Fonts"))
            }
            DesktopOs.MACOS -> {
                add(File("/System/Library/Fonts"))
                add(File("/System/Library/Fonts/Supplemental"))
                add(File("/Library/Fonts"))
            }
            DesktopOs.LINUX -> {
                add(File("/usr/share/fonts/opentype/noto"))
                add(File("/usr/share/fonts/noto-cjk"))
                add(File("/usr/share/fonts/truetype/wqy"))
                add(File("/usr/share/fonts/truetype/noto"))
            }
        }
    }
    val candidates = when (os) {
        DesktopOs.WINDOWS -> WINDOWS_FONT_CANDIDATES
        DesktopOs.MACOS -> MACOS_FONT_CANDIDATES
        DesktopOs.LINUX -> LINUX_FONT_CANDIDATES
    }
    for (dir in dirs) {
        for (candidate in candidates) {
            val regular = File(dir, candidate.regularName)
            if (!regular.isFile) continue
            val bold = candidate.boldName?.let { File(dir, it) }?.takeIf { it.isFile }
            return CjkFontFiles(regular = regular, bold = bold)
        }
    }
    return null
}

/** 加载桌面端默认字体族：命中系统 CJK 字体则显式注册，否则安全回退 [FontFamily.Default]。 */
fun resolveDesktopFontFamily(
    fontFiles: CjkFontFiles? = resolveCjkFontFiles(),
): FontFamily {
    if (fontFiles == null) return FontFamily.Default
    return runCatching {
        val fonts = buildList {
            add(Font(file = fontFiles.regular, weight = FontWeight.Normal))
            val boldFile = fontFiles.bold
            if (boldFile != null) {
                add(Font(file = boldFile, weight = FontWeight.Bold))
                add(Font(file = boldFile, weight = FontWeight.SemiBold))
            }
        }
        FontFamily(fonts)
    }.getOrDefault(FontFamily.Default)
}

/** 从打包资源加载桌面窗口图标；未打包或读取异常时安全返回 `null`。 */
fun loadDesktopWindowIcon(
    classLoader: ClassLoader = DesktopOs::class.java.classLoader,
): Painter? = runCatching {
    val stream = classLoader.getResourceAsStream(DESKTOP_ICON_RESOURCE) ?: return@runCatching null
    stream.use { input ->
        val buffered = ImageIO.read(input) ?: return@runCatching null
        BitmapPainter(buffered.toComposeImageBitmap())
    }
}.getOrNull()
