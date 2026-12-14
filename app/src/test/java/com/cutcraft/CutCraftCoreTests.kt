package com.cutcraft

import com.cutcraft.export.SvgVectorTracer
import com.cutcraft.segmentation.AlphaMask
import com.cutcraft.segmentation.BrushPoint
import com.cutcraft.segmentation.BrushStroke
import com.cutcraft.segmentation.MaskRefineParams
import com.cutcraft.segmentation.MaskRefiner
import com.cutcraft.segmentation.MobileSamEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class CutCraftCoreTests {

    private fun packRgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun mobileSamSegmentsRectangularPortraitAndLandscapeAccurately() {
        val assetsDir = File("src/main/assets")
        val encoderFile = File(assetsDir, "mobile_sam.encoder.onnx")
        val decoderFile = File(assetsDir, "mobile_sam.decoder.onnx")
        assertTrue("Encoder ONNX missing", encoderFile.exists())
        assertTrue("Decoder ONNX missing", decoderFile.exists())

        // Non-square 3:2 landscape image (1024 x 680) with a centered dark circle/oval subject on light studio backdrop
        val origW = 1024
        val origH = 680
        val (scaledW, scaledH) = MobileSamEngine.computeScaledDimensions(origW, origH)
        assertEquals(1024, scaledW)
        assertEquals(680, scaledH)

        val cx = origW * 0.52f
        val cy = origH * 0.48f
        val rx = origW * 0.22f
        val ry = origH * 0.30f

        val gt = BooleanArray(origW * origH)
        val pixels = IntArray(origW * origH) { idx ->
            val x = idx % origW
            val y = idx / origW
            val dx = (x - cx) / rx
            val dy = (y - cy) / ry
            val inside = dx * dx + dy * dy <= 1f
            gt[idx] = inside
            if (inside) packRgb(28, 42, 60) else packRgb(242, 244, 247)
        }

        MobileSamEngine(encoderFile.absolutePath, decoderFile.absolutePath).use { sam ->
            val encoded = sam.encodeLetterboxed(
                scaledArgbPixels = pixels,
                scaledWidth = scaledW,
                scaledHeight = scaledH,
                origWidth = origW,
                origHeight = origH
            )
            val logits = sam.decodeLogits(
                encoded = encoded,
                points = listOf(
                    MobileSamEngine.PromptPoint(0.52f, 0.48f, isPositive = true),
                    MobileSamEngine.PromptPoint(0.05f, 0.05f, isPositive = false)
                )
            )
            val alphaMask = MaskRefiner.buildAlphaMask(
                raw = logits,
                targetWidth = origW,
                targetHeight = origH,
                params = MaskRefineParams(edgeShift = 0f, feather = 0.15f)
            )

            var inter = 0
            var union = 0
            for (i in gt.indices) {
                val pred = (alphaMask.alpha[i].toInt() and 0xFF) >= 128
                if (pred && gt[i]) inter++
                if (pred || gt[i]) union++
            }
            val iou = inter.toFloat() / union.toFloat()
            println("Rectangular 1024x680 MobileSAM IoU = $iou")
            assertTrue("Expected rectangular IoU > 0.92, got $iou", iou > 0.92f)

            // Verify tight auto-trim bounds match the oval closely
            val bounds = alphaMask.computeTightBounds()
            assertNotNull(bounds)
            assertTrue("Trim width should be smaller than full width", bounds!!.width < origW * 0.6f)
            assertTrue("Trim height should be smaller than full height", bounds.height < origH * 0.75f)
        }
    }

    @Test
    fun maskRefinerAppliesEdgeShiftInvertAndManualBrush() {
        val w = 100
        val h = 100
        val logits = FloatArray(64 * 64) { i ->
            val x = i % 64
            val y = i / 64
            val dist = hypot((x - 32).toFloat(), (y - 32).toFloat())
            14f - dist // positive inside radius 14, negative outside
        }
        val raw = MobileSamEngine.RawMaskLogits(
            logitWidth = 64,
            logitHeight = 64,
            validWidthFraction = 1f,
            validHeightFraction = 1f,
            logits = logits,
            predictedIoU = 0.95f
        )

        val base = MaskRefiner.buildAlphaMask(raw, w, h, MaskRefineParams(edgeShift = 0f, feather = 0f))
        val expanded = MaskRefiner.buildAlphaMask(raw, w, h, MaskRefineParams(edgeShift = 0.8f, feather = 0f))
        val tightened = MaskRefiner.buildAlphaMask(raw, w, h, MaskRefineParams(edgeShift = -0.8f, feather = 0f))
        val inverted = MaskRefiner.buildAlphaMask(raw, w, h, MaskRefineParams(inverted = true, feather = 0f))

        assertTrue(expanded.coverageRatio() > base.coverageRatio())
        assertTrue(tightened.coverageRatio() < base.coverageRatio())
        assertTrue(inverted.alphaAt(5, 5) > 200)
        assertTrue(inverted.alphaAt(50, 50) < 50)

        // Manual restore brush in top-left corner brings alpha to 255
        val brushed = MaskRefiner.buildAlphaMask(
            raw = raw,
            targetWidth = w,
            targetHeight = h,
            params = MaskRefineParams(feather = 0f),
            brushStrokes = listOf(
                BrushStroke(
                    points = listOf(BrushPoint(0.1f, 0.1f), BrushPoint(0.15f, 0.15f)),
                    radiusNorm = 0.08f,
                    isRestore = true
                )
            )
        )
        assertTrue("Restored brush pixel should be opaque", brushed.alphaAt(12, 12) >= 240)
    }

    @Test
    fun svgVectorTracerProducesValidClipPathAndMultiLayerVectorSvg() {
        val w = 120
        val h = 100
        val alpha = ByteArray(w * h)
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val inside = x in 20..99 && y in 15..84
                alpha[idx] = if (inside) 255.toByte() else 0
                pixels[idx] = when {
                    !inside -> 0
                    x < 60 -> packRgb(20, 184, 166) // Teal left half
                    else -> packRgb(245, 158, 11)   // Amber right half
                }
            }
        }
        val mask = AlphaMask(w, h, alpha)

        val pathData = SvgVectorTracer.traceMaskToPathData(mask)
        assertTrue("Path data should start with M", pathData.startsWith("M"))
        assertTrue("Path data should contain smooth quadratic curves Q", pathData.contains(" Q"))
        assertTrue("Path data should be closed with Z", pathData.endsWith("Z"))

        val clipSvg = SvgVectorTracer.buildEditableClipPathSvg(
            width = w,
            height = h,
            pngBase64 = "AAAA",
            maskPathData = pathData,
            outlineHexColor = "#FFFFFF",
            outlineStrokeWidth = 4f
        )
        assertTrue(clipSvg.contains("<clipPath id=\"cutcraft-mask\""))
        assertTrue(clipSvg.contains("id=\"sticker-outline\""))
        assertTrue(clipSvg.contains("id=\"editable-vector-contour\""))

        val layersSvg = SvgVectorTracer.buildPureVectorSvg(
            argbPixels = pixels,
            width = w,
            height = h,
            mask = mask,
            numColors = 2
        )
        assertTrue(layersSvg.contains("id=\"color-layer-1\""))
        assertTrue(layersSvg.contains("id=\"color-layer-2\""))
        assertTrue("Pure vector SVG must not contain raster <image>", !layersSvg.contains("<image"))

        val silhouetteSvg = SvgVectorTracer.buildPureVectorSvg(
            argbPixels = pixels,
            width = w,
            height = h,
            mask = mask,
            numColors = 1
        )
        assertTrue(silhouetteSvg.contains("id=\"silhouette\""))
        assertTrue(silhouetteSvg.contains("fill-rule=\"evenodd\""))
    }

    @Test
    fun swipeStrokeSamplesEvenlySpacedAiPrompts() {
        val longSwipe = (0..20).map { i ->
            BrushPoint(0.1f + i * 0.03f, 0.2f + i * 0.01f)
        }
        val negPrompts = MobileSamEngine.promptsFromSwipeStroke(longSwipe, isPositive = false)
        assertTrue("Long negative swipe should sample 2..5 points, got ${negPrompts.size}", negPrompts.size in 2..5)
        assertTrue("All sampled points must be negative", negPrompts.all { !it.isPositive })

        val singleTap = listOf(BrushPoint(0.5f, 0.5f))
        val tapPrompts = MobileSamEngine.promptsFromSwipeStroke(singleTap, isPositive = true)
        assertEquals(1, tapPrompts.size)
        assertTrue(tapPrompts.first().isPositive)
    }
}
