package com.stupidtree.hita.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

internal fun desktopStrokeIcon(
    name: String,
    block: ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply(block).build()

internal fun ImageVector.Builder.desktopStrokePath(
    strokeWidth: Float = 1.85f,
    pathData: PathBuilder.() -> Unit,
) {
    path(
        fill = null,
        fillAlpha = 1f,
        stroke = SolidColor(Color.Black),
        strokeAlpha = 1f,
        strokeLineWidth = strokeWidth,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        strokeLineMiter = 4f,
        pathFillType = PathFillType.NonZero,
        pathBuilder = pathData,
    )
}

/**
 * 桌面端轻量纯矢量图标库（无额外依赖），统一采用 24dp 视口与 1.8px 现代线性描边。
 */
internal object DesktopIcons {

    val Today: ImageVector get() = DesktopNavIcons.Today
    val Timetable: ImageVector get() = DesktopNavIcons.Timetable
    val Plugins: ImageVector get() = DesktopNavIcons.Plugins
    val Market: ImageVector get() = DesktopNavIcons.Market
    val Sun: ImageVector get() = DesktopNavIcons.Sun
    val Moon: ImageVector get() = DesktopNavIcons.Moon
    val Pin: ImageVector get() = DesktopNavIcons.Pin
    val Settings: ImageVector get() = DesktopNavIcons.Settings
    val Plus: ImageVector get() = DesktopNavIcons.Plus
    val Upload: ImageVector get() = DesktopNavIcons.Upload
    val Download: ImageVector get() = DesktopNavIcons.Download
    val ChevronLeft: ImageVector get() = DesktopNavIcons.ChevronLeft
    val ChevronRight: ImageVector get() = DesktopNavIcons.ChevronRight
    val ChevronDown: ImageVector get() = DesktopNavIcons.ChevronDown
    val ChevronUp: ImageVector get() = DesktopNavIcons.ChevronUp
    val Sidebar: ImageVector get() = DesktopNavIcons.Sidebar
    val ExternalOpen: ImageVector get() = DesktopNavIcons.ExternalOpen
    val ArrowLeft: ImageVector get() = DesktopNavIcons.ArrowLeft
    val Sliders: ImageVector get() = DesktopNavIcons.Sliders
    val MoreHorizontal: ImageVector get() = DesktopNavIcons.MoreHorizontal

    val Refresh: ImageVector get() = DesktopStatusIcons.Refresh
    val Search: ImageVector get() = DesktopStatusIcons.Search
    val CheckCircle: ImageVector get() = DesktopStatusIcons.CheckCircle
    val Clock: ImageVector get() = DesktopStatusIcons.Clock
    val AlertCircle: ImageVector get() = DesktopStatusIcons.AlertCircle
    val Zap: ImageVector get() = DesktopStatusIcons.Zap
    val Command: ImageVector get() = DesktopStatusIcons.Command
    val Star: ImageVector get() = DesktopStatusIcons.Star
    val BookOpen: ImageVector get() = DesktopStatusIcons.BookOpen
    val FileText: ImageVector get() = DesktopStatusIcons.FileText
    val Folder: ImageVector get() = DesktopStatusIcons.Folder
    val Copy: ImageVector get() = DesktopStatusIcons.Copy
    val Check: ImageVector get() = DesktopStatusIcons.Check
    val User: ImageVector get() = DesktopStatusIcons.User
    val Camera: ImageVector get() = DesktopStatusIcons.Camera
    val ShieldCheck: ImageVector get() = DesktopStatusIcons.ShieldCheck
    val LogOut: ImageVector get() = DesktopStatusIcons.LogOut
    val BrandHita: ImageVector get() = DesktopStatusIcons.BrandHita
    val PluginPuzzle: ImageVector get() = DesktopStatusIcons.PluginPuzzle

    val CampusBuilding: ImageVector get() = DesktopCampusIcons.CampusBuilding
    val GraduationCap: ImageVector get() = DesktopCampusIcons.GraduationCap
    val HomeworkClipboard: ImageVector get() = DesktopCampusIcons.HomeworkClipboard
    val AiSparkles: ImageVector get() = DesktopCampusIcons.AiSparkles
    val ScoreChart: ImageVector get() = DesktopCampusIcons.ScoreChart
    val OpenBook: ImageVector get() = DesktopCampusIcons.OpenBook
    val CareerBriefcase: ImageVector get() = DesktopCampusIcons.CareerBriefcase
    val CampusWifi: ImageVector get() = DesktopCampusIcons.CampusWifi
    val PortalCompass: ImageVector get() = DesktopCampusIcons.PortalCompass
    val LabFlask: ImageVector get() = DesktopCampusIcons.LabFlask
    val AffairsChecklist: ImageVector get() = DesktopCampusIcons.AffairsChecklist
    val AiCpuChip: ImageVector get() = DesktopCampusIcons.AiCpuChip
    val UtilityEnergy: ImageVector get() = DesktopCampusIcons.UtilityEnergy
    val FocusTimer: ImageVector get() = DesktopCampusIcons.FocusTimer
    val SampleCode: ImageVector get() = DesktopCampusIcons.SampleCode

    internal data class DesktopPluginIconSpec(
        val icon: ImageVector,
        val lightAccent: Color,
        val darkAccent: Color,
    ) {
        fun accent(isDark: Boolean): Color = if (isDark) darkAccent else lightAccent
    }

    private val officialPluginIcons: Map<String, DesktopPluginIconSpec> by lazy {
        mapOf(
            "com.stupidtree.hita.desktop.campus" to DesktopPluginIconSpec(
                icon = CampusBuilding,
                lightAccent = Color(0xFF0284C7),
                darkAccent = Color(0xFF38BDF8),
            ),
            "com.stupidtree.hita.desktop.eas.hitsz" to DesktopPluginIconSpec(
                icon = GraduationCap,
                lightAccent = Color(0xFF2563EB),
                darkAccent = Color(0xFF60A5FA),
            ),
            "com.stupidtree.hita.desktop.homework" to DesktopPluginIconSpec(
                icon = HomeworkClipboard,
                lightAccent = Color(0xFF059669),
                darkAccent = Color(0xFF34D399),
            ),
            "com.stupidtree.hita.desktop.ai" to DesktopPluginIconSpec(
                icon = AiSparkles,
                lightAccent = Color(0xFF0D9488),
                darkAccent = Color(0xFF2DD4BF),
            ),
            "com.stupidtree.hita.desktop.score" to DesktopPluginIconSpec(
                icon = ScoreChart,
                lightAccent = Color(0xFFD97706),
                darkAccent = Color(0xFFFBBF24),
            ),
            "com.stupidtree.hita.desktop.resources" to DesktopPluginIconSpec(
                icon = OpenBook,
                lightAccent = Color(0xFF0891B2),
                darkAccent = Color(0xFF22D3EE),
            ),
            "com.stupidtree.hita.desktop.career" to DesktopPluginIconSpec(
                icon = CareerBriefcase,
                lightAccent = Color(0xFFEA580C),
                darkAccent = Color(0xFFFB923C),
            ),
            "com.stupidtree.hita.desktop.campusnet" to DesktopPluginIconSpec(
                icon = CampusWifi,
                lightAccent = Color(0xFF3B82F6),
                darkAccent = Color(0xFF60A5FA),
            ),
            "com.stupidtree.hita.desktop.portal" to DesktopPluginIconSpec(
                icon = PortalCompass,
                lightAccent = Color(0xFF7C3AED),
                darkAccent = Color(0xFFA78BFA),
            ),
            "com.stupidtree.hita.desktop.eas.advanced" to DesktopPluginIconSpec(
                icon = LabFlask,
                lightAccent = Color(0xFF4F46E5),
                darkAccent = Color(0xFF818CF8),
            ),
            "com.stupidtree.hita.desktop.affairs" to DesktopPluginIconSpec(
                icon = AffairsChecklist,
                lightAccent = Color(0xFFE11D48),
                darkAccent = Color(0xFFFB7185),
            ),
            "com.stupidtree.hita.desktop.hiagent" to DesktopPluginIconSpec(
                icon = AiCpuChip,
                lightAccent = Color(0xFF9333EA),
                darkAccent = Color(0xFFC084FC),
            ),
            "com.stupidtree.hita.desktop.utsz" to DesktopPluginIconSpec(
                icon = UtilityEnergy,
                lightAccent = Color(0xFFC2410C),
                darkAccent = Color(0xFFF97316),
            ),
            "com.stupidtree.hita.desktop.focus" to DesktopPluginIconSpec(
                icon = FocusTimer,
                lightAccent = Color(0xFFDC2626),
                darkAccent = Color(0xFFF87171),
            ),
            "com.stupidtree.hita.desktop.sample" to DesktopPluginIconSpec(
                icon = SampleCode,
                lightAccent = Color(0xFF475569),
                darkAccent = Color(0xFF94A3B8),
            ),
        )
    }

    fun pluginIconFor(pluginId: String): DesktopPluginIconSpec? = officialPluginIcons[pluginId.trim()]
}
