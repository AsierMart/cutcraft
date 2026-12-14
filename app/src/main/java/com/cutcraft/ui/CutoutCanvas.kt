package com.cutcraft.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.cutcraft.segmentation.BrushPoint
import com.cutcraft.segmentation.MaskBounds
import com.cutcraft.segmentation.MobileSamEngine
import kotlin.math.min
import kotlin.math.roundToInt

enum class StudioTool {
    AI_KEEP,
    AI_REMOVE,
    BRUSH_RESTORE,
    BRUSH_ERASE
}

/**
 * Interactive studio canvas that renders:
 * - Authentic transparency checkerboard
 * - Live cutout preview (or original photo while peeking)
 * - Optional Auto-Trim bounding box indicator
 * - Floating AI prompt markers (+ emerald / - coral)
 * - Live manual brush stroke feedback
 */
@Composable
fun CutoutCanvas(
    originalPreview: Bitmap,
    cutoutPreview: Bitmap?,
    showOriginalPeek: Boolean,
    activeTool: StudioTool,
    brushRadiusNorm: Float,
    promptPoints: List<MobileSamEngine.PromptPoint>,
    trimBounds: MaskBounds?,
    showTrimBox: Boolean,
    onAiStrokeCompleted: (points: List<BrushPoint>, isPositive: Boolean) -> Unit,
    onBrushStrokeCompleted: (points: List<BrushPoint>, isRestore: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeToolState by rememberUpdatedState(activeTool)
    val onAiStrokeDoneState by rememberUpdatedState(onAiStrokeCompleted)
    val onBrushDoneState by rememberUpdatedState(onBrushStrokeCompleted)

    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var liveStroke by remember { mutableStateOf<List<BrushPoint>>(emptyList()) }

    val displayBitmap = if (showOriginalPeek || cutoutPreview == null) originalPreview else cutoutPreview
    val imageBitmap = remember(displayBitmap) { displayBitmap.asImageBitmap() }

    fun computeFitRect(container: Size, imgW: Int, imgH: Int): Pair<Offset, Size> {
        if (container.width <= 0f || container.height <= 0f || imgW <= 0 || imgH <= 0) {
            return Offset.Zero to Size.Zero
        }
        val scale = min(container.width / imgW.toFloat(), container.height / imgH.toFloat())
        val drawW = imgW * scale
        val drawH = imgH * scale
        val left = (container.width - drawW) * 0.5f
        val top = (container.height - drawH) * 0.5f
        return Offset(left, top) to Size(drawW, drawH)
    }

    fun toNorm(pos: Offset): BrushPoint? {
        val (origin, fitSize) = computeFitRect(canvasSize, originalPreview.width, originalPreview.height)
        if (fitSize.width <= 1f || fitSize.height <= 1f) return null
        val nx = (pos.x - origin.x) / fitSize.width
        val ny = (pos.y - origin.y) / fitSize.height
        if (nx < -0.02f || nx > 1.02f || ny < -0.02f || ny > 1.02f) return null
        return BrushPoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
    }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(originalPreview) {
                    detectTapGestures { offset ->
                        val tool = activeToolState
                        val norm = toNorm(offset) ?: return@detectTapGestures
                        when (tool) {
                            StudioTool.AI_KEEP -> onAiStrokeDoneState(listOf(norm), true)
                            StudioTool.AI_REMOVE -> onAiStrokeDoneState(listOf(norm), false)
                            StudioTool.BRUSH_RESTORE -> onBrushDoneState(listOf(norm), true)
                            StudioTool.BRUSH_ERASE -> onBrushDoneState(listOf(norm), false)
                        }
                    }
                }
                .pointerInput(originalPreview) {
                    detectDragGestures(
                        onDragStart = { start ->
                            toNorm(start)?.let { liveStroke = listOf(it) }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            toNorm(change.position)?.let { pt ->
                                liveStroke = liveStroke + pt
                            }
                        },
                        onDragEnd = {
                            val tool = activeToolState
                            if (liveStroke.isNotEmpty()) {
                                when (tool) {
                                    StudioTool.AI_KEEP -> onAiStrokeDoneState(liveStroke, true)
                                    StudioTool.AI_REMOVE -> onAiStrokeDoneState(liveStroke, false)
                                    StudioTool.BRUSH_RESTORE -> onBrushDoneState(liveStroke, true)
                                    StudioTool.BRUSH_ERASE -> onBrushDoneState(liveStroke, false)
                                }
                            }
                            liveStroke = emptyList()
                        },
                        onDragCancel = {
                            liveStroke = emptyList()
                        }
                    )
                }
        ) {
            canvasSize = size
            val (origin, fitSize) = computeFitRect(size, originalPreview.width, originalPreview.height)
            if (fitSize.width <= 1f || fitSize.height <= 1f) return@Canvas

            // 1. Transparency checkerboard behind the fitted image area
            val tile = 22f
            val cols = (fitSize.width / tile).toInt() + 1
            val rows = (fitSize.height / tile).toInt() + 1
            val lightSquare = Color(0xFF334155)
            val darkSquare = Color(0xFF1E293B)

            for (r in 0 until rows) {
                val top = origin.y + r * tile
                val h = min(tile, origin.y + fitSize.height - top)
                if (h <= 0f) continue
                for (c in 0 until cols) {
                    val left = origin.x + c * tile
                    val w = min(tile, origin.x + fitSize.width - left)
                    if (w <= 0f) continue
                    drawRect(
                        color = if ((r + c) % 2 == 0) lightSquare else darkSquare,
                        topLeft = Offset(left, top),
                        size = Size(w, h)
                    )
                }
            }

            // 2. Cutout or original image
            drawImage(
                image = imageBitmap,
                dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                dstSize = IntSize(fitSize.width.roundToInt(), fitSize.height.roundToInt())
            )

            // 3. Subtle Auto-Trim bounding box guide
            if (!showOriginalPeek && showTrimBox && trimBounds != null) {
                val bx = origin.x + (trimBounds.left.toFloat() / originalPreview.width) * fitSize.width
                val by = origin.y + (trimBounds.top.toFloat() / originalPreview.height) * fitSize.height
                val bw = (trimBounds.width.toFloat() / originalPreview.width) * fitSize.width
                val bh = (trimBounds.height.toFloat() / originalPreview.height) * fitSize.height
                drawRect(
                    color = Color(0xAA14B8A6),
                    topLeft = Offset(bx, by),
                    size = Size(bw, bh),
                    style = Stroke(
                        width = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                    )
                )
            }

            // 4. Live AI highlighter or manual brush stroke overlay
            if (liveStroke.isNotEmpty()) {
                val isAiTool = activeTool == StudioTool.AI_KEEP || activeTool == StudioTool.AI_REMOVE
                val strokePx = if (isAiTool) {
                    (maxOf(fitSize.width, fitSize.height) * 0.055f).coerceIn(28f, 54f)
                } else {
                    brushRadiusNorm * maxOf(fitSize.width, fitSize.height) * 2f
                }
                val strokeColor = when (activeTool) {
                    StudioTool.AI_KEEP -> Color(0x8810B981)
                    StudioTool.AI_REMOVE -> Color(0x88FB7185)
                    StudioTool.BRUSH_RESTORE -> Color(0x9914B8A6)
                    StudioTool.BRUSH_ERASE -> Color(0x99FB7185)
                }
                if (liveStroke.size == 1) {
                    val p = liveStroke.first()
                    drawCircle(
                        color = strokeColor,
                        radius = strokePx * 0.5f,
                        center = Offset(
                            origin.x + p.normX * fitSize.width,
                            origin.y + p.normY * fitSize.height
                        )
                    )
                } else {
                    val path = Path().apply {
                        val first = liveStroke.first()
                        moveTo(origin.x + first.normX * fitSize.width, origin.y + first.normY * fitSize.height)
                        for (i in 1 until liveStroke.size) {
                            val pt = liveStroke[i]
                            lineTo(origin.x + pt.normX * fitSize.width, origin.y + pt.normY * fitSize.height)
                        }
                    }
                    drawPath(
                        path = path,
                        color = strokeColor,
                        style = Stroke(
                            width = strokePx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            // 5. AI prompt pins (+ / -)
            if (!showOriginalPeek && (activeTool == StudioTool.AI_KEEP || activeTool == StudioTool.AI_REMOVE)) {
                for (pt in promptPoints) {
                    val cx = origin.x + pt.normX * fitSize.width
                    val cy = origin.y + pt.normY * fitSize.height
                    val pinColor = if (pt.isPositive) Color(0xFF10B981) else Color(0xFFFB7185)
                    drawCircle(color = Color.White, radius = 14f, center = Offset(cx, cy))
                    drawCircle(color = pinColor, radius = 10f, center = Offset(cx, cy))
                    // Draw tiny + or - mark inside pin
                    drawLine(
                        color = Color.White,
                        start = Offset(cx - 5f, cy),
                        end = Offset(cx + 5f, cy),
                        strokeWidth = 2.6f,
                        cap = StrokeCap.Round
                    )
                    if (pt.isPositive) {
                        drawLine(
                            color = Color.White,
                            start = Offset(cx, cy - 5f),
                            end = Offset(cx, cy + 5f),
                            strokeWidth = 2.6f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
    }
}
