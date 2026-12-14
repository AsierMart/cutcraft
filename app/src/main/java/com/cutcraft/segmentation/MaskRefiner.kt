package com.cutcraft.segmentation

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class MaskRefineParams(
    /** -1f (tighten/erode halo) to +1f (expand mask) */
    val edgeShift: Float = 0f,
    /** 0f (crisp cutout) to 1f (soft feathered edges) */
    val feather: Float = 0.2f,
    /** Invert foreground and background */
    val inverted: Boolean = false
)

data class BrushPoint(val normX: Float, val normY: Float)

data class BrushStroke(
    val points: List<BrushPoint>,
    /** Brush radius as fraction of max(width, height) */
    val radiusNorm: Float,
    /** true = restore foreground (255), false = erase to transparent (0) */
    val isRestore: Boolean
)

/**
 * Pure JVM/Android alpha mask synthesis and edge refinement pipeline.
 * Produces smooth anti-aliased alpha masks from MobileSAM raw logits at any resolution
 * (fast live preview or full 4K Ultra HD export) and supports manual restore/erase brush strokes.
 */
object MaskRefiner {

    fun buildAlphaMask(
        raw: MobileSamEngine.RawMaskLogits,
        targetWidth: Int,
        targetHeight: Int,
        params: MaskRefineParams = MaskRefineParams(),
        brushStrokes: List<BrushStroke> = emptyList()
    ): AlphaMask {
        val out = ByteArray(targetWidth * targetHeight)
        val outW = raw.logitWidth
        val outH = raw.logitHeight
        val logits = raw.logits

        // Map target pixel coordinates strictly inside the valid (unpadded) sub-rectangle of the 256x256 logit grid
        val maxLogitX = (outW * raw.validWidthFraction - 1f).coerceIn(0f, (outW - 1).toFloat())
        val maxLogitY = (outH * raw.validHeightFraction - 1f).coerceIn(0f, (outH - 1).toFloat())
        val scaleX = if (targetWidth > 1) maxLogitX / (targetWidth - 1).toFloat() else 0f
        val scaleY = if (targetHeight > 1) maxLogitY / (targetHeight - 1).toFloat() else 0f

        // Edge shift translates to a logit threshold offset (-3.0..+3.0)
        val bias = params.edgeShift.coerceIn(-1f, 1f) * 3.0f
        // Feather controls sigmoid slope: low feather = crisp subpixel anti-aliasing, high feather = softer transition
        val sharpness = 2.6f - params.feather.coerceIn(0f, 1f) * 1.9f
        val invert = params.inverted

        for (y in 0 until targetHeight) {
            val fy = y * scaleY
            val y0 = fy.toInt().coerceIn(0, outH - 1)
            val y1 = (y0 + 1).coerceAtMost(outH - 1)
            val wy = fy - y0
            val row0 = y0 * outW
            val row1 = y1 * outW
            val dstRow = y * targetWidth

            for (x in 0 until targetWidth) {
                val fx = x * scaleX
                val x0 = fx.toInt().coerceIn(0, outW - 1)
                val x1 = (x0 + 1).coerceAtMost(outW - 1)
                val wx = fx - x0

                val v00 = logits[row0 + x0]
                val v10 = logits[row0 + x1]
                val v01 = logits[row1 + x0]
                val v11 = logits[row1 + x1]

                val top = v00 + (v10 - v00) * wx
                val bot = v01 + (v11 - v01) * wx
                val logit = (top + (bot - top) * wy) + bias

                val prob = sigmoid(logit * sharpness)
                val finalProb = if (invert) 1f - prob else prob
                // Snap very low/high noise to clean 0 or 255 so transparent background stays 100% clean
                val alphaInt = when {
                    finalProb < 0.03f -> 0
                    finalProb > 0.97f -> 255
                    else -> (finalProb * 255f).roundToInt().coerceIn(0, 255)
                }
                out[dstRow + x] = alphaInt.toByte()
            }
        }

        // Apply optional separable box feather blur for smooth studio transitions
        val blurRadius = ((params.feather.coerceIn(0f, 1f) - 0.15f).coerceAtLeast(0f) * max(targetWidth, targetHeight) * 0.008f).roundToInt()
        val smoothed = if (blurRadius >= 1) {
            separableBoxBlur(out, targetWidth, targetHeight, blurRadius.coerceAtMost(12))
        } else {
            out
        }

        // Apply manual user restore/erase brush strokes on top
        if (brushStrokes.isNotEmpty()) {
            applyBrushStrokes(smoothed, targetWidth, targetHeight, brushStrokes)
        }

        return AlphaMask(targetWidth, targetHeight, smoothed)
    }

    /**
     * Composites [sourceArgb] pixels with [mask] and performs subtle color decontamination on
     * semi-transparent edge pixels to eliminate background color spill/halos.
     */
    fun applyMaskToPixels(
        sourceArgb: IntArray,
        mask: AlphaMask,
        decontaminateEdges: Boolean = true
    ): IntArray {
        val w = mask.width
        val h = mask.height
        require(sourceArgb.size == w * h) { "Source pixel array must match AlphaMask dimensions." }

        val out = IntArray(w * h)
        val alphaArr = mask.alpha

        for (i in out.indices) {
            val a = alphaArr[i].toInt() and 0xFF
            if (a == 0) {
                out[i] = 0
            } else {
                out[i] = (a shl 24) or (sourceArgb[i] and 0x00FFFFFF)
            }
        }

        if (!decontaminateEdges) return out

        // On semi-transparent boundary pixels (10..240), blend RGB toward nearby opaque foreground pixels
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val a = alphaArr[idx].toInt() and 0xFF
                if (a in 10..240) {
                    var sumR = 0
                    var sumG = 0
                    var sumB = 0
                    var count = 0
                    for (dy in -2..2) {
                        val ny = (y + dy).coerceIn(0, h - 1)
                        val nRow = ny * w
                        for (dx in -2..2) {
                            val nx = (x + dx).coerceIn(0, w - 1)
                            val nIdx = nRow + nx
                            if ((alphaArr[nIdx].toInt() and 0xFF) >= 245) {
                                val px = sourceArgb[nIdx]
                                sumR += (px ushr 16) and 0xFF
                                sumG += (px ushr 8) and 0xFF
                                sumB += px and 0xFF
                                count++
                            }
                        }
                    }
                    if (count > 0) {
                        val fgR = sumR / count
                        val fgG = sumG / count
                        val fgB = sumB / count
                        val orig = sourceArgb[idx]
                        val oR = (orig ushr 16) and 0xFF
                        val oG = (orig ushr 8) and 0xFF
                        val oB = orig and 0xFF
                        // Weight foreground neighbor more strongly as pixel becomes more transparent
                        val t = (1f - a / 255f) * 0.72f
                        val r = (oR * (1f - t) + fgR * t).roundToInt().coerceIn(0, 255)
                        val g = (oG * (1f - t) + fgG * t).roundToInt().coerceIn(0, 255)
                        val b = (oB * (1f - t) + fgB * t).roundToInt().coerceIn(0, 255)
                        out[idx] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }
        return out
    }

    private fun applyBrushStrokes(
        alpha: ByteArray,
        width: Int,
        height: Int,
        strokes: List<BrushStroke>
    ) {
        val maxDim = max(width, height).toFloat()
        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            val radiusPx = (stroke.radiusNorm * maxDim).coerceAtLeast(2f)
            val softInner = radiusPx * 0.72f

            fun stamp(cx: Float, cy: Float) {
                val minX = max(0, (cx - radiusPx).toInt())
                val maxX = min(width - 1, (cx + radiusPx).toInt() + 1)
                val minY = max(0, (cy - radiusPx).toInt())
                val maxY = min(height - 1, (cy + radiusPx).toInt() + 1)
                val rSq = radiusPx * radiusPx
                for (y in minY..maxY) {
                    val dy = y - cy
                    val row = y * width
                    for (x in minX..maxX) {
                        val dx = x - cx
                        val distSq = dx * dx + dy * dy
                        if (distSq <= rSq) {
                            val dist = sqrt(distSq)
                            val strength = if (dist <= softInner) {
                                1f
                            } else {
                                (1f - (dist - softInner) / (radiusPx - softInner).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                            }
                            val cur = alpha[row + x].toInt() and 0xFF
                            val target = if (stroke.isRestore) 255 else 0
                            val next = (cur + (target - cur) * strength).roundToInt().coerceIn(0, 255)
                            alpha[row + x] = next.toByte()
                        }
                    }
                }
            }

            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                stamp(p.normX * width, p.normY * height)
            } else {
                val step = (radiusPx * 0.35f).coerceAtLeast(1.5f)
                for (i in 0 until stroke.points.size - 1) {
                    val x0 = stroke.points[i].normX * width
                    val y0 = stroke.points[i].normY * height
                    val x1 = stroke.points[i + 1].normX * width
                    val y1 = stroke.points[i + 1].normY * height
                    val dx = x1 - x0
                    val dy = y1 - y0
                    val dist = sqrt(dx * dx + dy * dy)
                    val steps = max(1, (dist / step).roundToInt())
                    for (s in 0..steps) {
                        val t = s.toFloat() / steps.toFloat()
                        stamp(x0 + dx * t, y0 + dy * t)
                    }
                }
            }
        }
    }

    private fun separableBoxBlur(src: ByteArray, width: Int, height: Int, radius: Int): ByteArray {
        val temp = ByteArray(src.size)
        val dst = ByteArray(src.size)
        val window = radius * 2 + 1

        // Horizontal pass
        for (y in 0 until height) {
            val row = y * width
            var sum = 0
            for (k in -radius..radius) {
                sum += src[row + k.coerceIn(0, width - 1)].toInt() and 0xFF
            }
            for (x in 0 until width) {
                temp[row + x] = (sum / window).coerceIn(0, 255).toByte()
                val removeX = (x - radius).coerceIn(0, width - 1)
                val addX = (x + radius + 1).coerceIn(0, width - 1)
                sum += (src[row + addX].toInt() and 0xFF) - (src[row + removeX].toInt() and 0xFF)
            }
        }

        // Vertical pass
        for (x in 0 until width) {
            var sum = 0
            for (k in -radius..radius) {
                sum += temp[k.coerceIn(0, height - 1) * width + x].toInt() and 0xFF
            }
            for (y in 0 until height) {
                dst[y * width + x] = (sum / window).coerceIn(0, 255).toByte()
                val removeY = (y - radius).coerceIn(0, height - 1)
                val addY = (y + radius + 1).coerceIn(0, height - 1)
                sum += (temp[addY * width + x].toInt() and 0xFF) - (temp[removeY * width + x].toInt() and 0xFF)
            }
        }

        return dst
    }

    private fun sigmoid(x: Float): Float {
        return when {
            x >= 16f -> 1f
            x <= -16f -> 0f
            else -> (1.0 / (1.0 + exp(-x.toDouble()))).toFloat()
        }
    }
}
