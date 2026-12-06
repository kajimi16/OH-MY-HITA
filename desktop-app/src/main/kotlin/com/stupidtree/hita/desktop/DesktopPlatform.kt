package com.stupidtree.hita.desktop

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.io.File
import javax.imageio.ImageIO

/** 运行时探测到的系统 CJK 字体文件。 */
data class CjkFontFiles(
    val regular: File,
    val bold: File? = null,
    val semibold: File? = null,
)

private data class FontCandidate(
    val regularName: String,
    val boldName: String? = null,
    val semiboldName: String? = null,
)

private val WINDOWS_FONT_CANDIDATES = listOf(
    FontCandidate("msyh.ttc", "msyhbd.ttc", "msyhsb.ttc"),
    FontCandidate("msyh.ttf", "msyhbd.ttf", "msyhsb.ttf"),
    FontCandidate("Deng.ttf", "Dengb.ttf"),
    FontCandidate("simhei.ttf", null),
    FontCandidate("simsun.ttc", null),
)

private val MACOS_FONT_CANDIDATES = listOf(
    FontCandidate("PingFangSC-Regular.otf", "PingFangSC-Semibold.otf", "PingFangSC-Medium.otf"),
    FontCandidate("PingFang.ttc"),
    FontCandidate("Hiragino Sans GB.ttc"),
    FontCandidate("STHeiti Light.ttc", "STHeiti Medium.ttc"),
    FontCandidate("STHeiti Medium.ttc"),
    FontCandidate("Songti.ttc"),
)

private val LINUX_FONT_CANDIDATES = listOf(
    FontCandidate("NotoSansCJK-Regular.ttc", "NotoSansCJK-Bold.ttc", "NotoSansCJK-Medium.ttc"),
    FontCandidate("NotoSansCJKSC-Regular.otf", "NotoSansCJKSC-Bold.otf", "NotoSansCJKSC-Medium.otf"),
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
 * 按操作系统优先级查找本地 CJK 系统字体文件。macOS 优先 PingFang，再回退到冬青黑体等。
 */
fun resolveCjkFontFiles(
    osName: String = System.getProperty("os.name", ""),
    env: Map<String, String> = System.getenv(),
    extraDirs: List<File> = emptyList(),
    useSystemDirs: Boolean = true,
): CjkFontFiles? {
    val os = DesktopPaths.detectOs(osName)
    val dirs = buildList {
        addAll(extraDirs.filter { it.isDirectory })
        if (useSystemDirs) when (os) {
            DesktopOs.WINDOWS -> {
                val winDir = env["WINDIR"]?.trim()?.takeIf { it.isNotEmpty() } ?: """C:\Windows"""
                add(File(winDir, "Fonts"))
            }
            DesktopOs.MACOS -> {
                add(File("/System/Library/Fonts"))
                add(File("/System/Library/Fonts/Supplemental"))
                add(File("/Library/Fonts"))
                env["HOME"]?.takeIf { it.isNotBlank() }?.let { add(File(it, "Library/Fonts")) }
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
    fun find(dir: File, candidate: FontCandidate): CjkFontFiles? {
        val regular = File(dir, candidate.regularName)
        if (!regular.isFile || !regular.canRead()) return null
        val bold = candidate.boldName?.let { File(dir, it) }?.takeIf { it.isFile && it.canRead() }
        val semibold = candidate.semiboldName?.let { File(dir, it) }?.takeIf { it.isFile && it.canRead() }
        return CjkFontFiles(regular = regular, bold = bold, semibold = semibold)
    }
    if (os == DesktopOs.MACOS) {
        // 中文优先级按字体而非安装目录决定。
        for (candidate in candidates) for (dir in dirs) find(dir, candidate)?.let { return it }
    } else {
        for (dir in dirs) for (candidate in candidates) find(dir, candidate)?.let { return it }
    }
    return null
}

internal fun desktopShortcutModifier(os: DesktopOs = DesktopPaths.detectOs()): String =
    if (os == DesktopOs.MACOS) "⌘" else "Ctrl+"

/** 加载桌面端默认字体族：命中系统 CJK 字体则显式注册，否则安全回退 [FontFamily.Default]。 */
fun resolveDesktopFontFamily(
    fontFiles: CjkFontFiles? = resolveCjkFontFiles(),
): FontFamily {
    if (fontFiles == null) return FontFamily.Default
    return runCatching {
        val fonts = buildList {
            add(Font(file = fontFiles.regular, weight = FontWeight.Normal))
            val semiboldFile = fontFiles.semibold
            val boldFile = fontFiles.bold
            if (semiboldFile != null) {
                add(Font(file = semiboldFile, weight = FontWeight.Medium))
                val semiBoldTarget = if (
                    semiboldFile.name.contains("Medium", ignoreCase = true) &&
                    boldFile != null &&
                    boldFile.name.contains("Semibold", ignoreCase = true)
                ) {
                    boldFile
                } else {
                    semiboldFile
                }
                add(Font(file = semiBoldTarget, weight = FontWeight.SemiBold))
                add(Font(file = boldFile ?: semiboldFile, weight = FontWeight.Bold))
            } else {
                add(Font(file = fontFiles.regular, weight = FontWeight.Medium))
                if (boldFile != null) {
                    add(Font(file = boldFile, weight = FontWeight.SemiBold))
                    add(Font(file = boldFile, weight = FontWeight.Bold))
                }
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

/** 屏幕可用工作区矩形（逻辑坐标，支持多显示器负坐标）。 */
data class DesktopScreenBounds(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
    val isValid: Boolean get() = width > 0 && height > 0
}

/** 经过多显示器安全校验与钳制后的窗口恢复结果。 */
data class SafeWindowPlacement(
    val x: Int?,
    val y: Int?,
    val width: Int,
    val height: Int,
    val clamped: Boolean = false,
    val usedDefaultCenter: Boolean = false,
)

/**
 * 读取当前所有显示器的可用工作区矩形（主显示器排在首位）。
 *
 * 在 headless 或 AWT 环境不可用时安全返回空列表，避免崩溃。
 */
fun queryAvailableScreenBounds(): List<DesktopScreenBounds> {
    if (GraphicsEnvironment.isHeadless()) return emptyList()
    return runCatching {
        val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val defaultDevice = runCatching { ge.defaultScreenDevice }.getOrNull()
        val devices = ge.screenDevices.toList()
        val ordered = buildList {
            if (defaultDevice != null) add(defaultDevice)
            devices.filterTo(this) { it != defaultDevice }
        }
        val toolkit = Toolkit.getDefaultToolkit()
        ordered.mapNotNull { device ->
            val config = device.defaultConfiguration ?: return@mapNotNull null
            val bounds = config.bounds
            val insets = runCatching { toolkit.getScreenInsets(config) }.getOrNull()
            val usableX = bounds.x + (insets?.left ?: 0)
            val usableY = bounds.y + (insets?.top ?: 0)
            val usableW = bounds.width - (insets?.left ?: 0) - (insets?.right ?: 0)
            val usableH = bounds.height - (insets?.top ?: 0) - (insets?.bottom ?: 0)
            val rect = if (usableW > 0 && usableH > 0) {
                DesktopScreenBounds(usableX, usableY, usableW, usableH)
            } else {
                DesktopScreenBounds(bounds.x, bounds.y, bounds.width, bounds.height)
            }
            rect.takeIf { it.isValid }
        }
    }.getOrDefault(emptyList())
}

/**
 * 纯 JVM 多显示器窗口边界安全钳制算法。
 *
 * 契约：
 * - [screens] 首位为主显示器；空列表（如 headless 环境）时回退居中默认放置且不崩溃。
 * - 支持左侧/上方副屏的负坐标：只要窗口与有效屏幕存在重叠，就将其尺寸与坐标钳制至重叠面积最大的屏幕工作区内，
 *   保证窗口标题栏与主体完全可见。
 * - 当原外接显示器已断开或坐标被篡改至所有屏幕之外时，安全回退至主显示器居中位置。
 * - 窗口尺寸超过目标屏幕工作区时自动缩放到可用工作区以内。
 */
fun clampWindowPlacement(
    savedX: Int?,
    savedY: Int?,
    savedWidth: Int,
    savedHeight: Int,
    screens: List<DesktopScreenBounds>,
    minWidth: Int = DesktopConfig.MIN_WINDOW_WIDTH_DP,
    minHeight: Int = DesktopConfig.MIN_WINDOW_HEIGHT_DP,
): SafeWindowPlacement {
    val safeMinW = minWidth.coerceAtLeast(1)
    val safeMinH = minHeight.coerceAtLeast(1)
    val reqW = if (savedWidth > 0) savedWidth.coerceAtLeast(safeMinW) else DesktopConfig.DEFAULT_WINDOW_WIDTH_DP
    val reqH = if (savedHeight > 0) savedHeight.coerceAtLeast(safeMinH) else DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP

    val validScreens = screens.filter { it.isValid }
    if (validScreens.isEmpty()) {
        return SafeWindowPlacement(
            x = null,
            y = null,
            width = reqW,
            height = reqH,
            clamped = savedX != null || savedY != null || reqW != savedWidth || reqH != savedHeight,
            usedDefaultCenter = true,
        )
    }

    fun fitSize(screen: DesktopScreenBounds): Pair<Int, Int> {
        val effectiveMinW = safeMinW.coerceAtMost(screen.width)
        val effectiveMinH = safeMinH.coerceAtMost(screen.height)
        return reqW.coerceIn(effectiveMinW, screen.width) to reqH.coerceIn(effectiveMinH, screen.height)
    }

    val primary = validScreens.first()
    if (savedX == null || savedY == null) {
        val (w, h) = fitSize(primary)
        return SafeWindowPlacement(
            x = null,
            y = null,
            width = w,
            height = h,
            clamped = w != savedWidth || h != savedHeight,
            usedDefaultCenter = true,
        )
    }

    fun overlapArea(screen: DesktopScreenBounds): Long {
        val ox1 = maxOf(savedX.toLong(), screen.x.toLong())
        val oy1 = maxOf(savedY.toLong(), screen.y.toLong())
        val ox2 = minOf(savedX.toLong() + reqW.toLong(), screen.right.toLong())
        val oy2 = minOf(savedY.toLong() + reqH.toLong(), screen.bottom.toLong())
        val ow = (ox2 - ox1).coerceAtLeast(0L)
        val oh = (oy2 - oy1).coerceAtLeast(0L)
        return ow * oh
    }

    var bestScreen: DesktopScreenBounds? = null
    var bestOverlap = 0L
    for (screen in validScreens) {
        val area = overlapArea(screen)
        if (area > bestOverlap) {
            bestOverlap = area
            bestScreen = screen
        }
    }

    if (bestScreen == null || bestOverlap <= 0L) {
        val (w, h) = fitSize(primary)
        val centeredX = primary.x + (primary.width - w) / 2
        val centeredY = primary.y + (primary.height - h) / 2
        return SafeWindowPlacement(
            x = centeredX,
            y = centeredY,
            width = w,
            height = h,
            clamped = true,
            usedDefaultCenter = true,
        )
    }

    val (w, h) = fitSize(bestScreen)
    val clampedX = savedX.coerceIn(bestScreen.x, bestScreen.right - w)
    val clampedY = savedY.coerceIn(bestScreen.y, bestScreen.bottom - h)
    val changed = clampedX != savedX || clampedY != savedY || w != savedWidth || h != savedHeight
    return SafeWindowPlacement(
        x = clampedX,
        y = clampedY,
        width = w,
        height = h,
        clamped = changed,
        usedDefaultCenter = false,
    )
}
