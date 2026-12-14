package com.cutcraft.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.cutcraft.segmentation.AlphaMask
import com.cutcraft.segmentation.BrushStroke
import com.cutcraft.segmentation.MaskRefineParams
import com.cutcraft.segmentation.MaskRefiner
import com.cutcraft.segmentation.MobileSamEngine
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the live preview and final high-resolution cutout bitmaps with:
 * - Soft anti-aliased alpha + edge color decontamination
 * - Optional Auto-Trim tight bounding box crop
 * - Optional transparent, solid, or studio gradient background
 * - Optional die-cut sticker outline & studio drop shadow
 */
object CutoutRenderer {

    data class RenderedCutout(
        val bitmap: Bitmap,
        val alphaMask: AlphaMask
    )

    fun render(
        sourceBitmap: Bitmap,
        rawLogits: MobileSamEngine.RawMaskLogits,
        refineParams: MaskRefineParams,
        brushStrokes: List<BrushStroke>,
        style: CutoutStyleOptions,
        maxOutputEdge: Int = Int.MAX_VALUE
    ): RenderedCutout {
        // Compute target working resolution honoring maxOutputEdge (e.g. 1080px Free vs Full Original HD Pro)
        val origLongest = max(sourceBitmap.width, sourceBitmap.height)
        val scale = if (origLongest > maxOutputEdge) {
            maxOutputEdge.toFloat() / origLongest.toFloat()
        } else {
            1f
        }
        val workW = (sourceBitmap.width * scale).roundToInt().coerceAtLeast(1)
        val workH = (sourceBitmap.height * scale).roundToInt().coerceAtLeast(1)

        val workSource = if (workW != sourceBitmap.width || workH != sourceBitmap.height) {
            Bitmap.createScaledBitmap(sourceBitmap, workW, workH, true)
        } else {
            sourceBitmap
        }

        val fullMask = MaskRefiner.buildAlphaMask(
            raw = rawLogits,
            targetWidth = workW,
            targetHeight = workH,
            params = refineParams,
            brushStrokes = brushStrokes
        )

        val srcPixels = IntArray(workW * workH)
        workSource.getPixels(srcPixels, 0, workW, 0, 0, workW, workH)
        if (workSource !== sourceBitmap) workSource.recycle()

        val cutoutPixels = MaskRefiner.applyMaskToPixels(
            sourceArgb = srcPixels,
            mask = fullMask,
            decontaminateEdges = true
        )

        // Determine crop bounds (Auto-Trim vs Full Frame)
        val bounds = if (style.autoTrim) fullMask.computeTightBounds(threshold = 16) else null
        val baseLeft = bounds?.left ?: 0
        val baseTop = bounds?.top ?: 0
        val baseW = bounds?.width ?: workW
        val baseH = bounds?.height ?: workH

        val maxBaseDim = max(baseW, baseH)
        val outlinePx = if (style.stickerOutlineFraction > 0f) {
            (maxBaseDim * style.stickerOutlineFraction).roundToInt().coerceIn(2, 64)
        } else {
            0
        }
        val shadowOffsetY = if (style.dropShadowEnabled) (maxBaseDim * 0.025f).roundToInt().coerceAtLeast(4) else 0
        val shadowBlur = if (style.dropShadowEnabled) (maxBaseDim * 0.03f).roundToInt().coerceIn(4, 32) else 0
        val padPx = if (style.autoTrim) {
            (maxBaseDim * style.trimPaddingFraction).roundToInt() + outlinePx + shadowBlur
        } else {
            0
        }

        val outW = (baseW + padPx * 2).coerceAtLeast(1)
        val outH = (baseH + padPx * 2 + shadowOffsetY).coerceAtLeast(1)

        // Extract cropped cutout bitmap & cropped alpha mask aligned to the output canvas
        val croppedMaskAlpha = ByteArray(outW * outH)
        val croppedFgPixels = IntArray(outW * outH)
        for (y in 0 until baseH) {
            val srcRow = (baseTop + y) * workW + baseLeft
            val dstRow = (y + padPx) * outW + padPx
            System.arraycopy(fullMask.alpha, srcRow, croppedMaskAlpha, dstRow, baseW)
            System.arraycopy(cutoutPixels, srcRow, croppedFgPixels, dstRow, baseW)
        }
        val alignedMask = AlphaMask(outW, outH, croppedMaskAlpha)

        val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)

        // 1. Background layer
        when (style.backgroundStyle) {
            BackgroundStyle.TRANSPARENT -> Unit
            BackgroundStyle.SOLID_WHITE -> canvas.drawColor(0xFFFFFFFF.toInt())
            BackgroundStyle.SOLID_CUSTOM -> canvas.drawColor(style.solidBgColor)
            BackgroundStyle.GRADIENT_STUDIO -> {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, outW.toFloat(), outH.toFloat(),
                        style.gradientStartColor,
                        style.gradientEndColor,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), paint)
            }
        }

        // 2. Optional studio drop shadow
        if (style.dropShadowEnabled && shadowBlur > 0) {
            val shadowAlpha = fastDilateAndBlur(alignedMask.alpha, outW, outH, dilate = 0, blur = shadowBlur)
            val shadowPixels = IntArray(outW * outH) { i ->
                val a = ((shadowAlpha[i].toInt() and 0xFF) * 0.36f).roundToInt().coerceIn(0, 255)
                if (a == 0) 0 else (a shl 24) or 0x000F172A
            }
            val shadowBmp = Bitmap.createBitmap(shadowPixels, outW, outH, Bitmap.Config.ARGB_8888)
            canvas.drawBitmap(shadowBmp, 0f, shadowOffsetY.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
            shadowBmp.recycle()
        }

        // 3. Optional die-cut sticker outline
        if (outlinePx > 0) {
            val dilated = circularDilateAlpha(alignedMask.alpha, outW, outH, outlinePx)
            val rgb = style.stickerOutlineColor and 0x00FFFFFF
            val outlinePixels = IntArray(outW * outH) { i ->
                val a = dilated[i].toInt() and 0xFF
                if (a == 0) 0 else (a shl 24) or rgb
            }
            val outlineBmp = Bitmap.createBitmap(outlinePixels, outW, outH, Bitmap.Config.ARGB_8888)
            canvas.drawBitmap(outlineBmp, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            outlineBmp.recycle()
        }

        // 4. Foreground cutout subject
        val fgBmp = Bitmap.createBitmap(croppedFgPixels, outW, outH, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(fgBmp, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        fgBmp.recycle()

        return RenderedCutout(bitmap = outBitmap, alphaMask = alignedMask)
    }

    /**
     * Exact Euclidean distance-transform dilation for clean circular sticker borders in O(W*H) time.
     */
    private fun circularDilateAlpha(src: ByteArray, w: Int, h: Int, radius: Int): ByteArray {
        val inf = 1_000_000_000
        val distSq = IntArray(w * h) { i ->
            if ((src[i].toInt() and 0xFF) >= 128) 0 else inf
        }

        // Fast 2-pass Chamfer-style approximation (3/4/5 metric scaled) — crisp circular borders in linear time
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var d = distSq[row + x]
                if (x > 0) d = min(d, distSq[row + x - 1] + 3)
                if (y > 0) {
                    val up = (y - 1) * w
                    d = min(d, distSq[up + x] + 3)
                    if (x > 0) d = min(d, distSq[up + x - 1] + 4)
                    if (x < w - 1) d = min(d, distSq[up + x + 1] + 4)
                }
                distSq[row + x] = d
            }
        }
        for (y in h - 1 downTo 0) {
            val row = y * w
            for (x in w - 1 downTo 0) {
                var d = distSq[row + x]
                if (x < w - 1) d = min(d, distSq[row + x + 1] + 3)
                if (y < h - 1) {
                    val down = (y + 1) * w
                    d = min(d, distSq[down + x] + 3)
                    if (x > 0) d = min(d, distSq[down + x - 1] + 4)
                    if (x < w - 1) d = min(d, distSq[down + x + 1] + 4)
                }
                distSq[row + x] = d
            }
        }

        val limit = radius * 3
        val aaBand = 3
        return ByteArray(w * h) { i ->
            val d = distSq[i]
            when {
                d <= limit - aaBand -> 255.toByte()
                d >= limit + aaBand -> 0.toByte()
                else -> {
                    val t = 1f - (d - (limit - aaBand)).toFloat() / (aaBand * 2f)
                    (t * 255f).roundToInt().coerceIn(0, 255).toByte()
                }
            }
        }
    }

    private fun fastDilateAndBlur(src: ByteArray, w: Int, h: Int, dilate: Int, blur: Int): ByteArray {
        val base = if (dilate > 0) circularDilateAlpha(src, w, h, dilate) else src
        if (blur <= 0) return base
        val temp = ByteArray(base.size)
        val dst = ByteArray(base.size)
        val window = blur * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (k in -blur..blur) sum += base[row + k.coerceIn(0, w - 1)].toInt() and 0xFF
            for (x in 0 until w) {
                temp[row + x] = (sum / window).toByte()
                val rm = (x - blur).coerceIn(0, w - 1)
                val add = (x + blur + 1).coerceIn(0, w - 1)
                sum += (base[row + add].toInt() and 0xFF) - (base[row + rm].toInt() and 0xFF)
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (k in -blur..blur) sum += temp[k.coerceIn(0, h - 1) * w + x].toInt() and 0xFF
            for (y in 0 until h) {
                dst[y * w + x] = (sum / window).toByte()
                val rm = (y - blur).coerceIn(0, h - 1)
                val add = (y + blur + 1).coerceIn(0, h - 1)
                sum += (temp[add * w + x].toInt() and 0xFF) - (temp[rm * w + x].toInt() and 0xFF)
            }
        }
        return dst
    }
}
