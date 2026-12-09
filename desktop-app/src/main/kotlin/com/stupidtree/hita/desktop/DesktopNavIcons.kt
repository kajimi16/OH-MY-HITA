package com.stupidtree.hita.desktop

import androidx.compose.ui.graphics.vector.ImageVector

internal object DesktopNavIcons {

    val Today: ImageVector by lazy {
        desktopStrokeIcon("Today") {
            desktopStrokePath {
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
            desktopStrokePath {
                moveTo(16f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 8f, 12f)
                arcTo(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = true, 16f, 12f)
                close()
            }
        }
    }

    val Timetable: ImageVector by lazy {
        desktopStrokeIcon("Timetable") {
            desktopStrokePath {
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
        desktopStrokeIcon("Plugins") {
            desktopStrokePath {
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
        desktopStrokeIcon("Market") {
            desktopStrokePath {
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
        desktopStrokeIcon("Sun") {
            desktopStrokePath {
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
        desktopStrokeIcon("Moon") {
            desktopStrokePath {
                moveTo(20f, 14.5f)
                arcTo(7.5f, 7.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.5f, 4f)
                arcTo(6f, 6f, 0f, isMoreThanHalf = false, isPositiveArc = false, 20f, 14.5f)
                close()
            }
        }
    }

    val Pin: ImageVector by lazy {
        desktopStrokeIcon("Pin") {
            desktopStrokePath {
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
        desktopStrokeIcon("Settings") {
            desktopStrokePath {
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
        desktopStrokeIcon("Plus") {
            desktopStrokePath {
                moveTo(12f, 5f)
                verticalLineTo(19f)
                moveTo(5f, 12f)
                horizontalLineTo(19f)
            }
        }
    }

    val Upload: ImageVector by lazy {
        desktopStrokeIcon("Upload") {
            desktopStrokePath {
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
        desktopStrokeIcon("Download") {
            desktopStrokePath {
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
        desktopStrokeIcon("ChevronLeft") {
            desktopStrokePath {
                moveTo(15f, 6f)
                lineTo(9f, 12f)
                lineTo(15f, 18f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        desktopStrokeIcon("ChevronRight") {
            desktopStrokePath {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            }
        }
    }

    val ChevronDown: ImageVector by lazy {
        desktopStrokeIcon("ChevronDown") {
            desktopStrokePath {
                moveTo(6f, 9f)
                lineTo(12f, 15f)
                lineTo(18f, 9f)
            }
        }
    }

    val ChevronUp: ImageVector by lazy {
        desktopStrokeIcon("ChevronUp") {
            desktopStrokePath {
                moveTo(6f, 15f)
                lineTo(12f, 9f)
                lineTo(18f, 15f)
            }
        }
    }

    val Sidebar: ImageVector by lazy {
        desktopStrokeIcon("Sidebar") {
            desktopStrokePath {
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
        desktopStrokeIcon("ExternalOpen") {
            desktopStrokePath {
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

    val ArrowLeft: ImageVector by lazy {
        desktopStrokeIcon("ArrowLeft") {
            desktopStrokePath {
                moveTo(19f, 12f)
                horizontalLineTo(5f)
                moveTo(11f, 6f)
                lineTo(5f, 12f)
                lineTo(11f, 18f)
            }
        }
    }

    val Sliders: ImageVector by lazy {
        desktopStrokeIcon("Sliders") {
            desktopStrokePath {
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

    val MoreHorizontal: ImageVector by lazy {
        desktopStrokeIcon("MoreHorizontal") {
            desktopStrokePath(strokeWidth = 2.4f) {
                moveTo(6f, 12f)
                lineTo(6.01f, 12f)
                moveTo(12f, 12f)
                lineTo(12.01f, 12f)
                moveTo(18f, 12f)
                lineTo(18.01f, 12f)
            }
        }
    }
}
