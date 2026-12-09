package com.stupidtree.hita.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.AlertDialog
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.skia.Image as SkiaImage
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 交互式头像手动框选与缩放裁切弹窗：支持拖拽移动取景框、鼠标滚轮与滑块缩放，并实时预览双尺寸圆形效果。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AvatarCropDialog(
    source: LoadedAvatarSource,
    onPickAnother: () -> Unit,
    onConfirm: (AvatarCropSpec) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val density = LocalDensity.current
    val previewBitmap = remember(source) {
        runCatching { SkiaImage.makeFromEncoded(source.previewBytes).toComposeImageBitmap() }.getOrNull()
    }

    val stageDp = 280.dp
    val stagePx = with(density) { stageDp.toPx() }
    val srcW = source.width.coerceAtLeast(1).toFloat()
    val srcH = source.height.coerceAtLeast(1).toFloat()
    val baseScale = stagePx / minOf(srcW, srcH)

    var zoom by remember(source) { mutableStateOf(1f) }
    var panX by remember(source) { mutableStateOf(0f) }
    var panY by remember(source) { mutableStateOf(0f) }

    fun clampPan(rawX: Float, rawY: Float, targetZoom: Float): Pair<Float, Float> {
        val dispW = srcW * baseScale * targetZoom
        val dispH = srcH * baseScale * targetZoom
        val maxX = ((dispW - stagePx) / 2f).coerceAtLeast(0f)
        val maxY = ((dispH - stagePx) / 2f).coerceAtLeast(0f)
        return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
    }

    fun updateZoom(newZoom: Float) {
        val clampedZoom = newZoom.coerceIn(1f, DesktopAccountStore.MAX_AVATAR_ZOOM)
        val ratio = clampedZoom / zoom
        val (nx, ny) = clampPan(panX * ratio, panY * ratio, clampedZoom)
        zoom = clampedZoom
        panX = nx
        panY = ny
    }

    val currentCrop = remember(zoom, panX, panY, source) {
        val scale = baseScale * zoom
        AvatarCropSpec(
            centerXRatio = ((srcW / 2f - panX / scale) / srcW).coerceIn(0f, 1f),
            centerYRatio = ((srcH / 2f - panY / scale) / srcH).coerceIn(0f, 1f),
            zoom = zoom,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = palette.elevated,
        title = null,
        text = {
            Column(
                modifier = Modifier.widthIn(min = 470.dp, max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "裁切头像",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "拖拽移动取景位置，滚轮或滑块调整缩放范围",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    DesktopBadge(
                        text = "${source.width}×${source.height}",
                        accent = palette.textSecondary,
                        backgroundColor = palette.subtleSurface,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // 左侧正方形拖拽/缩放画布 + 圆形蒙版框
                    Box(
                        modifier = Modifier
                            .size(stageDp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F1216))
                            .border(1.dp, palette.borderStrong, RoundedCornerShape(12.dp))
                            .clipToBounds()
                            .pointerInput(source) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val (nx, ny) = clampPan(panX + dragAmount.x, panY + dragAmount.y, zoom)
                                    panX = nx
                                    panY = ny
                                }
                            }
                            .onPointerEvent(PointerEventType.Scroll) { event ->
                                val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if (deltaY != 0f) {
                                    updateZoom(zoom + if (deltaY < 0f) 0.18f else -0.18f)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (previewBitmap != null) {
                            val dispWDp = with(density) { (srcW * baseScale * zoom).toDp() }
                            val dispHDp = with(density) { (srcH * baseScale * zoom).toDp() }
                            Image(
                                bitmap = previewBitmap,
                                contentDescription = "待裁切头像",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .requiredSize(dispWDp, dispHDp)
                                    .offset { IntOffset(panX.roundToInt(), panY.roundToInt()) },
                            )
                        }
                        // 半透明暗角遮罩 + 清晰圆形框线 + 辅助九宫格线
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val maskPath = Path().apply {
                                fillType = PathFillType.EvenOdd
                                addRect(Rect(0f, 0f, w, h))
                                addOval(Rect(0f, 0f, w, h))
                            }
                            drawPath(maskPath, color = Color.Black.copy(alpha = 0.54f))
                            drawOval(
                                color = Color.White.copy(alpha = 0.90f),
                                topLeft = Offset(1f, 1f),
                                size = androidx.compose.ui.geometry.Size(w - 2f, h - 2f),
                                style = Stroke(width = 1.8.dp.toPx()),
                            )
                            val guideColor = Color.White.copy(alpha = 0.22f)
                            val thirdW = w / 3f
                            val thirdH = h / 3f
                            drawLine(guideColor, Offset(thirdW, 18f), Offset(thirdW, h - 18f), strokeWidth = 0.75f)
                            drawLine(guideColor, Offset(thirdW * 2f, 18f), Offset(thirdW * 2f, h - 18f), strokeWidth = 0.75f)
                            drawLine(guideColor, Offset(18f, thirdH), Offset(w - 18f, thirdH), strokeWidth = 0.75f)
                            drawLine(guideColor, Offset(18f, thirdH * 2f), Offset(w - 18f, thirdH * 2f), strokeWidth = 0.75f)
                        }
                    }

                    // 右侧实时圆形效果预览
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "实时圆形预览",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularCropPreviewTile(
                                bitmap = previewBitmap,
                                srcW = srcW,
                                srcH = srcH,
                                baseScale = baseScale,
                                stagePx = stagePx,
                                zoom = zoom,
                                panX = panX,
                                panY = panY,
                                size = 76.dp,
                                label = "个人中心 (76px)",
                            )
                            CircularCropPreviewTile(
                                bitmap = previewBitmap,
                                srcW = srcW,
                                srcH = srcH,
                                baseScale = baseScale,
                                stagePx = stagePx,
                                zoom = zoom,
                                panX = panX,
                                panY = panY,
                                size = 32.dp,
                                label = "侧边栏 (32px)",
                            )
                        }
                        DesktopSecondaryButton(
                            text = "重新选图",
                            icon = DesktopIcons.Camera,
                            onClick = onPickAnother,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // 缩放调节条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopGhostButton(
                        text = "－",
                        enabled = zoom > 1.01f,
                        onClick = { updateZoom(zoom - 0.25f) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Slider(
                        value = zoom,
                        onValueChange = { updateZoom(it) },
                        valueRange = 1f..DesktopAccountStore.MAX_AVATAR_ZOOM,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.primary,
                            activeTrackColor = palette.primary,
                            inactiveTrackColor = palette.borderStrong,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    DesktopGhostButton(
                        text = "＋",
                        enabled = zoom < DesktopAccountStore.MAX_AVATAR_ZOOM - 0.01f,
                        onClick = { updateZoom(zoom + 0.25f) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Text(
                        text = String.format(Locale.US, "%.1fx", zoom),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularNumeralStyle,
                        color = palette.textPrimary,
                        modifier = Modifier.width(34.dp),
                    )
                    DesktopGhostButton(
                        text = "重置",
                        onClick = {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        },
        dismissButton = {
            DesktopGhostButton(text = "取消", onClick = onDismiss)
        },
        confirmButton = {
            DesktopPrimaryButton(
                text = "确认裁切并保存",
                icon = DesktopIcons.Check,
                onClick = { onConfirm(currentCrop) },
            )
        },
    )
}

@Composable
private fun CircularCropPreviewTile(
    bitmap: ImageBitmap?,
    srcW: Float,
    srcH: Float,
    baseScale: Float,
    stagePx: Float,
    zoom: Float,
    panX: Float,
    panY: Float,
    size: Dp,
    label: String,
) {
    val palette = DesktopDesign.palette
    val density = LocalDensity.current
    val previewPx = with(density) { size.toPx() }
    val scaleFactor = previewPx / stagePx
    val dispWDp = with(density) { (srcW * baseScale * zoom * scaleFactor).toDp() }
    val dispHDp = with(density) { (srcH * baseScale * zoom * scaleFactor).toDp() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(palette.card, CircleShape)
                .border(1.dp, palette.borderStrong, CircleShape)
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = label,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .requiredSize(dispWDp, dispHDp)
                        .offset {
                            IntOffset(
                                (panX * scaleFactor).roundToInt(),
                                (panY * scaleFactor).roundToInt(),
                            )
                        },
                )
            }
        }
        Text(
            text = label,
            fontSize = 11.sp,
            style = TabularNumeralStyle,
            color = palette.textMuted,
        )
    }
}
