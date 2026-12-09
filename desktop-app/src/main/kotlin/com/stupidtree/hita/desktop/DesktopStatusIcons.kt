package com.stupidtree.hita.desktop

import androidx.compose.ui.graphics.vector.ImageVector

internal object DesktopStatusIcons {

    val Refresh: ImageVector by lazy {
        desktopStrokeIcon("Refresh") {
            desktopStrokePath {
                moveTo(19.5f, 12f)
                arcTo(7.5f, 7.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 17.3f, 6.7f)
                moveTo(19.5f, 4.5f)
                verticalLineTo(8.5f)
                horizontalLineTo(15.5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        desktopStrokeIcon("Search") {
            desktopStrokePath {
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
        desktopStrokeIcon("CheckCircle") {
            desktopStrokePath {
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
        desktopStrokeIcon("Clock") {
            desktopStrokePath {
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

    val AlertCircle: ImageVector by lazy {
        desktopStrokeIcon("AlertCircle") {
            desktopStrokePath {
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
        desktopStrokeIcon("Zap") {
            desktopStrokePath {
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
        desktopStrokeIcon("Command") {
            desktopStrokePath {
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
        desktopStrokeIcon("Star") {
            desktopStrokePath {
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
        desktopStrokeIcon("BookOpen") {
            desktopStrokePath {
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
        desktopStrokeIcon("FileText") {
            desktopStrokePath {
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
        desktopStrokeIcon("Folder") {
            desktopStrokePath {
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
        desktopStrokeIcon("Copy") {
            desktopStrokePath {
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
        desktopStrokeIcon("Check") {
            desktopStrokePath {
                moveTo(5f, 12.5f)
                lineTo(9.8f, 17.2f)
                lineTo(19f, 7f)
            }
        }
    }

    val User: ImageVector by lazy {
        desktopStrokeIcon("User") {
            desktopStrokePath {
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
        desktopStrokeIcon("Camera") {
            desktopStrokePath {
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
        desktopStrokeIcon("ShieldCheck") {
            desktopStrokePath {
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
        desktopStrokeIcon("LogOut") {
            desktopStrokePath {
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

    val BrandHita: ImageVector by lazy {
        desktopStrokeIcon("BrandHita") {
            desktopStrokePath {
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

    val PluginPuzzle: ImageVector by lazy {
        desktopStrokeIcon("PluginPuzzle") {
            desktopStrokePath {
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
}
