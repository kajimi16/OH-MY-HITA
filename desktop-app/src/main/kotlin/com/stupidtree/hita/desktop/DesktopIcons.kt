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
}
