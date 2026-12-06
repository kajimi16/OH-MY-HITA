package com.stupidtree.hita.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 桌面端轻量纯矢量图标库（无额外依赖），统一采用 24dp 视口与 1.8px 现代线性描边。
 */
internal object DesktopIcons {

    private fun strokeIcon(name: String, block: androidx.compose.ui.graphics.vector.ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun androidx.compose.ui.graphics.vector.ImageVector.Builder.strokePath(
        strokeWidth: Float = 1.85f,
        pathData: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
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

    val Today: ImageVector by lazy {
        strokeIcon("Today") {
            strokePath {
                moveTo(12f, 3.5f)
                lineTo(12f, 5.5f)
                moveTo(12f, 18.5f)
                lineTo(12f, 20.5f)
                moveTo(3.5f, 12f)
                lineTo(5.5f, 12f)
                moveTo(18.5f, 12f)
                lineTo(20.5f, 12f)
                moveTo(6f, 6f)
                lineTo(7.4f, 7.4f)
                moveTo(16.6f, 16.6f)
                lineTo(18f, 18f)
                moveTo(18f, 6f)
                lineTo(16.6f, 7.4f)
                moveTo(7.4f, 16.6f)
                lineTo(6f, 18f)
            }
            strokePath {
                moveTo(16f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
                close()
            }
        }
    }

    val Timetable: ImageVector by lazy {
        strokeIcon("Timetable") {
            strokePath {
                moveTo(4f, 6f)
                horizontalLineTo(20f)
                verticalLineTo(20f)
                horizontalLineTo(4f)
                close()
                moveTo(8f, 3.5f)
                verticalLineTo(6.5f)
                moveTo(16f, 3.5f)
                verticalLineTo(6.5f)
                moveTo(4f, 10f)
                horizontalLineTo(20f)
                moveTo(9.5f, 10f)
                verticalLineTo(20f)
                moveTo(14.5f, 10f)
                verticalLineTo(20f)
                moveTo(4f, 15f)
                horizontalLineTo(20f)
            }
        }
    }

    val Plugins: ImageVector by lazy {
        strokeIcon("Plugins") {
            strokePath {
                moveTo(4f, 4f)
                horizontalLineTo(10f)
                verticalLineTo(10f)
                horizontalLineTo(4f)
                close()
                moveTo(14f, 4f)
                horizontalLineTo(20f)
                verticalLineTo(10f)
                horizontalLineTo(14f)
                close()
                moveTo(4f, 14f)
                horizontalLineTo(10f)
                verticalLineTo(20f)
                horizontalLineTo(4f)
                close()
                moveTo(14f, 14f)
                horizontalLineTo(20f)
                verticalLineTo(20f)
                horizontalLineTo(14f)
                close()
            }
        }
    }

    val Market: ImageVector by lazy {
        strokeIcon("Market") {
            strokePath {
                moveTo(5f, 9f)
                horizontalLineTo(19f)
                lineTo(18f, 20f)
                horizontalLineTo(6f)
                close()
                moveTo(8.5f, 9f)
                verticalLineTo(7f)
                arcTo(3.5f, 3.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 15.5f, 7f)
                verticalLineTo(9f)
            }
        }
    }

    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            strokePath {
                moveTo(16f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
                close()
                moveTo(12f, 2.5f)
                verticalLineTo(4.8f)
                moveTo(12f, 19.2f)
                verticalLineTo(21.5f)
                moveTo(2.5f, 12f)
                horizontalLineTo(4.8f)
                moveTo(19.2f, 12f)
                horizontalLineTo(21.5f)
                moveTo(5.3f, 5.3f)
                lineTo(6.9f, 6.9f)
                moveTo(17.1f, 17.1f)
                lineTo(18.7f, 18.7f)
                moveTo(18.7f, 5.3f)
                lineTo(17.1f, 6.9f)
                moveTo(6.9f, 17.1f)
                lineTo(5.3f, 18.7f)
            }
        }
    }

    val Moon: ImageVector by lazy {
        strokeIcon("Moon") {
            strokePath {
                moveTo(20f, 14.5f)
                arcTo(7.5f, 7.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.5f, 4f)
                arcTo(6f, 6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 20f, 14.5f)
                close()
            }
        }
    }

    val Pin: ImageVector by lazy {
        strokeIcon("Pin") {
            strokePath {
                moveTo(9f, 4f)
                horizontalLineTo(15f)
                lineTo(14f, 10f)
                lineTo(17f, 13f)
                horizontalLineTo(7f)
                lineTo(10f, 10f)
                close()
                moveTo(12f, 13f)
                verticalLineTo(20.5f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            strokePath {
                moveTo(15.2f, 12f)
                arcTo(3.2f, 3.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.8f, 12f)
                arcTo(3.2f, 3.2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.2f, 12f)
                close()
                moveTo(12f, 3.2f)
                verticalLineTo(5.4f)
                moveTo(12f, 18.6f)
                verticalLineTo(20.8f)
                moveTo(3.2f, 12f)
                horizontalLineTo(5.4f)
                moveTo(18.6f, 12f)
                horizontalLineTo(20.8f)
                moveTo(5.8f, 5.8f)
                lineTo(7.3f, 7.3f)
                moveTo(16.7f, 16.7f)
                lineTo(18.2f, 18.2f)
                moveTo(18.2f, 5.8f)
                lineTo(16.7f, 7.3f)
                moveTo(7.3f, 16.7f)
                lineTo(5.8f, 18.2f)
            }
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            strokePath {
                moveTo(12f, 5f)
                verticalLineTo(19f)
                moveTo(5f, 12f)
                horizontalLineTo(19f)
            }
        }
    }

    val Upload: ImageVector by lazy {
        strokeIcon("Upload") {
            strokePath {
                moveTo(12f, 15.5f)
                verticalLineTo(4.5f)
                moveTo(7.5f, 9f)
                lineTo(12f, 4.5f)
                lineTo(16.5f, 9f)
                moveTo(4.5f, 15.5f)
                verticalLineTo(19f)
                horizontalLineTo(19.5f)
                verticalLineTo(15.5f)
            }
        }
    }

    val Download: ImageVector by lazy {
        strokeIcon("Download") {
            strokePath {
                moveTo(12f, 4.5f)
                verticalLineTo(15.5f)
                moveTo(7.5f, 11f)
                lineTo(12f, 15.5f)
                lineTo(16.5f, 11f)
                moveTo(4.5f, 16f)
                verticalLineTo(19.5f)
                horizontalLineTo(19.5f)
                verticalLineTo(16f)
            }
        }
    }

    val ChevronLeft: ImageVector by lazy {
        strokeIcon("ChevronLeft") {
            strokePath {
                moveTo(15f, 6f)
                lineTo(9f, 12f)
                lineTo(15f, 18f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            strokePath {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            }
        }
    }

    val ChevronDown: ImageVector by lazy {
        strokeIcon("ChevronDown") {
            strokePath {
                moveTo(6f, 9f)
                lineTo(12f, 15f)
                lineTo(18f, 9f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            strokePath {
                moveTo(19.5f, 12f)
                arcTo(7.5f, 7.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17.3f, 6.7f)
                moveTo(19.5f, 4.5f)
                verticalLineTo(8.5f)
                horizontalLineTo(15.5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            strokePath {
                moveTo(16.5f, 10.5f)
                arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4.5f, 10.5f)
                arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16.5f, 10.5f)
                close()
                moveTo(15f, 15f)
                lineTo(20f, 20f)
            }
        }
    }

    val CheckCircle: ImageVector by lazy {
        strokeIcon("CheckCircle") {
            strokePath {
                moveTo(20f, 12f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 12f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20f, 12f)
                close()
                moveTo(8.5f, 12.2f)
                lineTo(11f, 14.7f)
                lineTo(15.8f, 9.6f)
            }
        }
    }

    val Clock: ImageVector by lazy {
        strokeIcon("Clock") {
            strokePath {
                moveTo(20f, 12f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 12f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20f, 12f)
                close()
                moveTo(12f, 7.5f)
                verticalLineTo(12f)
                lineTo(15f, 14f)
            }
        }
    }

    val MoreHorizontal: ImageVector by lazy {
        strokeIcon("MoreHorizontal") {
            strokePath(strokeWidth = 2.4f) {
                moveTo(6f, 12f)
                lineTo(6.01f, 12f)
                moveTo(12f, 12f)
                lineTo(12.01f, 12f)
                moveTo(18f, 12f)
                lineTo(18.01f, 12f)
            }
        }
    }

    val Sidebar: ImageVector by lazy {
        strokeIcon("Sidebar") {
            strokePath {
                moveTo(4f, 5f)
                horizontalLineTo(20f)
                verticalLineTo(19f)
                horizontalLineTo(4f)
                close()
                moveTo(9.5f, 5f)
                verticalLineTo(19f)
            }
        }
    }

    val ExternalOpen: ImageVector by lazy {
        strokeIcon("ExternalOpen") {
            strokePath {
                moveTo(14f, 5f)
                horizontalLineTo(19f)
                verticalLineTo(10f)
                moveTo(11f, 13f)
                lineTo(19f, 5f)
                moveTo(18f, 14f)
                verticalLineTo(19f)
                horizontalLineTo(5f)
                verticalLineTo(6f)
                horizontalLineTo(10f)
            }
        }
    }

    val AlertCircle: ImageVector by lazy {
        strokeIcon("AlertCircle") {
            strokePath {
                moveTo(20f, 12f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 4f, 12f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20f, 12f)
                close()
                moveTo(12f, 8f)
                verticalLineTo(12.5f)
                moveTo(12f, 16f)
                lineTo(12.01f, 16f)
            }
        }
    }

    val Zap: ImageVector by lazy {
        strokeIcon("Zap") {
            strokePath {
                moveTo(13f, 2.5f)
                lineTo(4.5f, 13.5f)
                horizontalLineTo(12f)
                lineTo(11f, 21.5f)
                lineTo(19.5f, 10.5f)
                horizontalLineTo(12f)
                close()
            }
        }
    }

    val Command: ImageVector by lazy {
        strokeIcon("Command") {
            strokePath {
                moveTo(15f, 6f)
                verticalLineTo(18f)
                arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, 17.5f, 15.5f)
                horizontalLineTo(6.5f)
                arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, 9f, 18f)
                verticalLineTo(6f)
                arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, 6.5f, 8.5f)
                horizontalLineTo(17.5f)
                arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = true, isPositiveArc = false, 15f, 6f)
                close()
            }
        }
    }

    val Star: ImageVector by lazy {
        strokeIcon("Star") {
            strokePath {
                moveTo(12f, 3.2f)
                lineTo(14.7f, 8.7f)
                lineTo(20.8f, 9.6f)
                lineTo(16.4f, 13.9f)
                lineTo(17.4f, 20f)
                lineTo(12f, 17.1f)
                lineTo(6.6f, 20f)
                lineTo(7.6f, 13.9f)
                lineTo(3.2f, 9.6f)
                lineTo(9.3f, 8.7f)
                close()
            }
        }
    }

    val BookOpen: ImageVector by lazy {
        strokeIcon("BookOpen") {
            strokePath {
                moveTo(2.5f, 4.5f)
                horizontalLineTo(8.5f)
                arcTo(3.5f, 3.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 8f)
                verticalLineTo(19.5f)
                arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, 9.5f, 17f)
                horizontalLineTo(2.5f)
                close()
                moveTo(21.5f, 4.5f)
                horizontalLineTo(15.5f)
                arcTo(3.5f, 3.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, 12f, 8f)
                verticalLineTo(19.5f)
                arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 14.5f, 17f)
                horizontalLineTo(21.5f)
                close()
            }
        }
    }

    val FileText: ImageVector by lazy {
        strokeIcon("FileText") {
            strokePath {
                moveTo(6f, 3.5f)
                horizontalLineTo(14f)
                lineTo(18.5f, 8f)
                verticalLineTo(20.5f)
                horizontalLineTo(6f)
                close()
                moveTo(14f, 3.5f)
                verticalLineTo(8f)
                horizontalLineTo(18.5f)
                moveTo(9f, 12.5f)
                horizontalLineTo(15f)
                moveTo(9f, 16f)
                horizontalLineTo(13.5f)
            }
        }
    }

    val Folder: ImageVector by lazy {
        strokeIcon("Folder") {
            strokePath {
                moveTo(3.5f, 6f)
                horizontalLineTo(9.5f)
                lineTo(11.5f, 8.5f)
                horizontalLineTo(20.5f)
                verticalLineTo(19f)
                horizontalLineTo(3.5f)
                close()
            }
        }
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy") {
            strokePath {
                moveTo(9f, 9f)
                horizontalLineTo(19.5f)
                verticalLineTo(19.5f)
                horizontalLineTo(9f)
                close()
                moveTo(15f, 9f)
                verticalLineTo(4.5f)
                horizontalLineTo(4.5f)
                verticalLineTo(15f)
                horizontalLineTo(9f)
            }
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            strokePath {
                moveTo(5f, 12.5f)
                lineTo(9.8f, 17.2f)
                lineTo(19f, 7f)
            }
        }
    }

    val ChevronUp: ImageVector by lazy {
        strokeIcon("ChevronUp") {
            strokePath {
                moveTo(6f, 15f)
                lineTo(12f, 9f)
                lineTo(18f, 15f)
            }
        }
    }

    val Sliders: ImageVector by lazy {
        strokeIcon("Sliders") {
            strokePath {
                moveTo(4f, 7f)
                horizontalLineTo(20f)
                moveTo(4f, 12f)
                horizontalLineTo(20f)
                moveTo(4f, 17f)
                horizontalLineTo(20f)
                moveTo(8f, 5f)
                verticalLineTo(9f)
                moveTo(15f, 10f)
                verticalLineTo(14f)
                moveTo(10f, 15f)
                verticalLineTo(19f)
            }
        }
    }

    val ArrowLeft: ImageVector by lazy {
        strokeIcon("ArrowLeft") {
            strokePath {
                moveTo(19f, 12f)
                horizontalLineTo(5f)
                moveTo(11f, 6f)
                lineTo(5f, 12f)
                lineTo(11f, 18f)
            }
        }
    }

    val CampusBuilding: ImageVector by lazy {
        strokeIcon("CampusBuilding") {
            strokePath {
                moveTo(3f, 20f)
                horizontalLineTo(21f)
                moveTo(5f, 20f)
                verticalLineTo(8.5f)
                lineTo(12f, 4.2f)
                lineTo(19f, 8.5f)
                verticalLineTo(20f)
                moveTo(10.2f, 20f)
                verticalLineTo(15f)
                horizontalLineTo(13.8f)
                verticalLineTo(20f)
                moveTo(8f, 11f)
                horizontalLineTo(9.8f)
                moveTo(14.2f, 11f)
                horizontalLineTo(16f)
            }
        }
    }

    val GraduationCap: ImageVector by lazy {
        strokeIcon("GraduationCap") {
            strokePath {
                moveTo(2.5f, 9.5f)
                lineTo(12f, 5f)
                lineTo(21.5f, 9.5f)
                lineTo(12f, 14f)
                close()
                moveTo(6.5f, 11.6f)
                verticalLineTo(16f)
                quadTo(12f, 19.2f, 17.5f, 16f)
                verticalLineTo(11.6f)
                moveTo(19.5f, 10.6f)
                verticalLineTo(16.5f)
                lineTo(18.5f, 18f)
            }
        }
    }

    val HomeworkClipboard: ImageVector by lazy {
        strokeIcon("HomeworkClipboard") {
            strokePath {
                moveTo(9f, 4.2f)
                horizontalLineTo(15f)
                verticalLineTo(6.8f)
                horizontalLineTo(9f)
                close()
                moveTo(9f, 5.5f)
                horizontalLineTo(6.2f)
                quadTo(4.8f, 5.5f, 4.8f, 6.9f)
                verticalLineTo(18.6f)
                quadTo(4.8f, 20f, 6.2f, 20f)
                horizontalLineTo(17.8f)
                quadTo(19.2f, 20f, 19.2f, 18.6f)
                verticalLineTo(6.9f)
                quadTo(19.2f, 5.5f, 17.8f, 5.5f)
                horizontalLineTo(15f)
                moveTo(8.5f, 13.5f)
                lineTo(11f, 16f)
                lineTo(15.8f, 10.8f)
            }
        }
    }

    val AiSparkles: ImageVector by lazy {
        strokeIcon("AiSparkles") {
            strokePath {
                moveTo(10.5f, 4.5f)
                quadTo(11.3f, 11.5f, 17.8f, 12.3f)
                quadTo(11.3f, 13.1f, 10.5f, 20.1f)
                quadTo(9.7f, 13.1f, 3.2f, 12.3f)
                quadTo(9.7f, 11.5f, 10.5f, 4.5f)
                close()
                moveTo(18.5f, 3.5f)
                verticalLineTo(7.5f)
                moveTo(16.5f, 5.5f)
                horizontalLineTo(20.5f)
            }
        }
    }

    val ScoreChart: ImageVector by lazy {
        strokeIcon("ScoreChart") {
            strokePath {
                moveTo(4f, 4.5f)
                verticalLineTo(19.5f)
                horizontalLineTo(20f)
                moveTo(8f, 19.5f)
                verticalLineTo(14.5f)
                moveTo(12.5f, 19.5f)
                verticalLineTo(11.5f)
                moveTo(17f, 19.5f)
                verticalLineTo(9f)
                moveTo(7.5f, 10.5f)
                lineTo(12f, 7.5f)
                lineTo(15.5f, 8.5f)
                lineTo(19.2f, 4.8f)
            }
        }
    }

    val OpenBook: ImageVector by lazy {
        strokeIcon("OpenBook") {
            strokePath {
                moveTo(3.2f, 6.2f)
                quadTo(8f, 5.2f, 12f, 7.5f)
                verticalLineTo(19.2f)
                quadTo(8f, 17f, 3.2f, 18f)
                close()
                moveTo(20.8f, 6.2f)
                quadTo(16f, 5.2f, 12f, 7.5f)
                verticalLineTo(19.2f)
                quadTo(16f, 17f, 20.8f, 18f)
                close()
                moveTo(6f, 10.5f)
                lineTo(9.4f, 11f)
                moveTo(6f, 13.8f)
                lineTo(9.4f, 14.3f)
                moveTo(14.6f, 11f)
                lineTo(18f, 10.5f)
            }
        }
    }

    val CareerBriefcase: ImageVector by lazy {
        strokeIcon("CareerBriefcase") {
            strokePath {
                moveTo(9f, 7.2f)
                verticalLineTo(5.6f)
                quadTo(9f, 4.6f, 10f, 4.6f)
                horizontalLineTo(14f)
                quadTo(15f, 4.6f, 15f, 5.6f)
                verticalLineTo(7.2f)
                moveTo(4.8f, 7.2f)
                horizontalLineTo(19.2f)
                quadTo(20.4f, 7.2f, 20.4f, 8.4f)
                verticalLineTo(18f)
                quadTo(20.4f, 19.2f, 19.2f, 19.2f)
                horizontalLineTo(4.8f)
                quadTo(3.6f, 19.2f, 3.6f, 18f)
                verticalLineTo(8.4f)
                quadTo(3.6f, 7.2f, 4.8f, 7.2f)
                close()
                moveTo(3.6f, 12.2f)
                horizontalLineTo(20.4f)
                moveTo(12f, 11.2f)
                verticalLineTo(13.8f)
            }
        }
    }

    val CampusWifi: ImageVector by lazy {
        strokeIcon("CampusWifi") {
            strokePath {
                moveTo(3.4f, 9.6f)
                quadTo(12f, 3.2f, 20.6f, 9.6f)
                moveTo(6.4f, 12.8f)
                quadTo(12f, 8.2f, 17.6f, 12.8f)
                moveTo(9.4f, 15.8f)
                quadTo(12f, 13.4f, 14.6f, 15.8f)
                moveTo(12f, 18.8f)
                lineTo(12.01f, 18.8f)
            }
        }
    }

    val PortalCompass: ImageVector by lazy {
        strokeIcon("PortalCompass") {
            strokePath {
                moveTo(20.5f, 12f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 3.5f, 12f)
                arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 20.5f, 12f)
                close()
                moveTo(15.4f, 8.6f)
                lineTo(13.4f, 13.4f)
                lineTo(8.6f, 15.4f)
                lineTo(10.6f, 10.6f)
                close()
            }
        }
    }

    val LabFlask: ImageVector by lazy {
        strokeIcon("LabFlask") {
            strokePath {
                moveTo(8.8f, 4.2f)
                horizontalLineTo(15.2f)
                moveTo(10f, 4.2f)
                verticalLineTo(9.6f)
                lineTo(5.2f, 17.4f)
                quadTo(4.6f, 19.5f, 6.6f, 19.5f)
                horizontalLineTo(17.4f)
                quadTo(19.4f, 19.5f, 18.8f, 17.4f)
                lineTo(14f, 9.6f)
                verticalLineTo(4.2f)
                moveTo(7.2f, 14.8f)
                horizontalLineTo(16.8f)
            }
        }
    }

    val AffairsChecklist: ImageVector by lazy {
        strokeIcon("AffairsChecklist") {
            strokePath {
                moveTo(4.2f, 7.2f)
                lineTo(6.2f, 9.2f)
                lineTo(9.4f, 5.6f)
                moveTo(12f, 7.5f)
                horizontalLineTo(19.8f)
                moveTo(4.2f, 12.6f)
                lineTo(6.2f, 14.6f)
                lineTo(9.4f, 11f)
                moveTo(12f, 12.8f)
                horizontalLineTo(19.8f)
                moveTo(5.2f, 18f)
                horizontalLineTo(8.2f)
                moveTo(12f, 18f)
                horizontalLineTo(19.8f)
            }
        }
    }

    val AiCpuChip: ImageVector by lazy {
        strokeIcon("AiCpuChip") {
            strokePath {
                moveTo(7.8f, 7f)
                horizontalLineTo(16.2f)
                quadTo(17f, 7f, 17f, 7.8f)
                verticalLineTo(16.2f)
                quadTo(17f, 17f, 16.2f, 17f)
                horizontalLineTo(7.8f)
                quadTo(7f, 17f, 7f, 16.2f)
                verticalLineTo(7.8f)
                quadTo(7f, 7f, 7.8f, 7f)
                close()
                moveTo(10.2f, 10.2f)
                horizontalLineTo(13.8f)
                verticalLineTo(13.8f)
                horizontalLineTo(10.2f)
                close()
                moveTo(9.5f, 4f)
                verticalLineTo(7f)
                moveTo(14.5f, 4f)
                verticalLineTo(7f)
                moveTo(9.5f, 17f)
                verticalLineTo(20f)
                moveTo(14.5f, 17f)
                verticalLineTo(20f)
                moveTo(4f, 9.5f)
                horizontalLineTo(7f)
                moveTo(4f, 14.5f)
                horizontalLineTo(7f)
                moveTo(17f, 9.5f)
                horizontalLineTo(20f)
                moveTo(17f, 14.5f)
                horizontalLineTo(20f)
            }
        }
    }

    val UtilityEnergy: ImageVector by lazy {
        strokeIcon("UtilityEnergy") {
            strokePath {
                moveTo(12f, 3.6f)
                quadTo(6f, 10.2f, 6f, 14.2f)
                arcTo(6f, 6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 18f, 14.2f)
                quadTo(18f, 10.2f, 12f, 3.6f)
                close()
                moveTo(12.6f, 9.6f)
                lineTo(10.4f, 13.4f)
                horizontalLineTo(13.4f)
                lineTo(11.4f, 17f)
            }
        }
    }

    val FocusTimer: ImageVector by lazy {
        strokeIcon("FocusTimer") {
            strokePath {
                moveTo(9.5f, 3.5f)
                horizontalLineTo(14.5f)
                moveTo(12f, 3.5f)
                verticalLineTo(5.8f)
                moveTo(19f, 13.5f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = true, 5f, 13.5f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = true, 19f, 13.5f)
                close()
                moveTo(12f, 9.8f)
                verticalLineTo(13.5f)
                lineTo(14.8f, 15.2f)
            }
        }
    }

    val SampleCode: ImageVector by lazy {
        strokeIcon("SampleCode") {
            strokePath {
                moveTo(8f, 8f)
                lineTo(4f, 12f)
                lineTo(8f, 16f)
                moveTo(16f, 8f)
                lineTo(20f, 12f)
                lineTo(16f, 16f)
                moveTo(13.6f, 6.4f)
                lineTo(10.4f, 17.6f)
            }
        }
    }

    val PluginPuzzle: ImageVector by lazy {
        strokeIcon("PluginPuzzle") {
            strokePath {
                moveTo(12f, 3.6f)
                lineTo(19.2f, 7.6f)
                verticalLineTo(16.4f)
                lineTo(12f, 20.4f)
                lineTo(4.8f, 16.4f)
                verticalLineTo(7.6f)
                close()
                moveTo(4.8f, 7.6f)
                lineTo(12f, 11.6f)
                lineTo(19.2f, 7.6f)
                moveTo(12f, 11.6f)
                verticalLineTo(20.4f)
            }
        }
    }

    val BrandHita: ImageVector by lazy {
        strokeIcon("BrandHita") {
            strokePath {
                moveTo(5.5f, 5f)
                verticalLineTo(19f)
                moveTo(16.5f, 10f)
                verticalLineTo(19f)
                moveTo(5.5f, 12f)
                horizontalLineTo(16.5f)
                moveTo(18.2f, 3.5f)
                verticalLineTo(7.5f)
                moveTo(16.2f, 5.5f)
                horizontalLineTo(20.2f)
            }
        }
    }

    val User: ImageVector by lazy {
        strokeIcon("User") {
            strokePath {
                moveTo(15.6f, 8f)
                arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.4f, 8f)
                arcTo(3.6f, 3.6f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.6f, 8f)
                close()
                moveTo(19f, 20f)
                verticalLineTo(18.2f)
                quadTo(19f, 14.5f, 15.2f, 14.5f)
                horizontalLineTo(8.8f)
                quadTo(5f, 14.5f, 5f, 18.2f)
                verticalLineTo(20f)
            }
        }
    }

    val Camera: ImageVector by lazy {
        strokeIcon("Camera") {
            strokePath {
                moveTo(4.8f, 19.2f)
                horizontalLineTo(19.2f)
                quadTo(20.5f, 19.2f, 20.5f, 17.9f)
                verticalLineTo(9f)
                quadTo(20.5f, 7.7f, 19.2f, 7.7f)
                horizontalLineTo(16.6f)
                lineTo(15.1f, 5.2f)
                quadTo(14.7f, 4.7f, 14f, 4.7f)
                horizontalLineTo(10f)
                quadTo(9.3f, 4.7f, 8.9f, 5.2f)
                lineTo(7.4f, 7.7f)
                horizontalLineTo(4.8f)
                quadTo(3.5f, 7.7f, 3.5f, 9f)
                verticalLineTo(17.9f)
                quadTo(3.5f, 19.2f, 4.8f, 19.2f)
                close()
                moveTo(15.3f, 13.4f)
                arcTo(3.3f, 3.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8.7f, 13.4f)
                arcTo(3.3f, 3.3f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.3f, 13.4f)
                close()
            }
        }
    }

    val ShieldCheck: ImageVector by lazy {
        strokeIcon("ShieldCheck") {
            strokePath {
                moveTo(12f, 3.4f)
                lineTo(19.2f, 6.2f)
                verticalLineTo(11.6f)
                quadTo(19.2f, 17.2f, 12f, 20.6f)
                quadTo(4.8f, 17.2f, 4.8f, 11.6f)
                verticalLineTo(6.2f)
                close()
                moveTo(8.8f, 12.1f)
                lineTo(11f, 14.3f)
                lineTo(15.4f, 9.7f)
            }
        }
    }

    val LogOut: ImageVector by lazy {
        strokeIcon("LogOut") {
            strokePath {
                moveTo(10f, 4.2f)
                horizontalLineTo(5.8f)
                quadTo(4.5f, 4.2f, 4.5f, 5.5f)
                verticalLineTo(18.5f)
                quadTo(4.5f, 19.8f, 5.8f, 19.8f)
                horizontalLineTo(10f)
                moveTo(15.5f, 8.2f)
                lineTo(19.5f, 12f)
                lineTo(15.5f, 15.8f)
                moveTo(19.5f, 12f)
                horizontalLineTo(9.5f)
            }
        }
    }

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
