package com.cutcraft.segmentation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure JVM/Android MobileSAM inference engine over ONNX Runtime with full aspect-ratio preservation.
 *
 * Key upgrades over square-cropped segmentation:
 * - Resizes the longest side to 1024 and pads right/bottom (official SAM ResizeLongestSide convention)
 *   so portrait and landscape photos keep their exact original aspect ratio without distortion or crop.
 * - Returns raw 256x256 mask logits + valid-region fractions so edge refinement, feathering, inversion,
 *   and Ultra HD upsampling run in milliseconds without re-invoking ONNX.
 */
class MobileSamEngine(
    encoderPath: String,
    decoderPath: String
) : AutoCloseable {

    data class PromptPoint(
        /** Normalized x in 0f..1f relative to the original photo width */
        val normX: Float,
        /** Normalized y in 0f..1f relative to the original photo height */
        val normY: Float,
        /** true = keep object (+), false = remove/background (-) */
        val isPositive: Boolean
    )

    data class PromptBox(
        val minNormX: Float,
        val minNormY: Float,
        val maxNormX: Float,
        val maxNormY: Float
    )

    data class EncodedImage(
        val embeddingData: FloatArray,
        val embeddingShape: LongArray,
        val origWidth: Int,
        val origHeight: Int,
        val scaledWidth: Int,
        val scaledHeight: Int,
        val samInputSize: Int
    )

    data class RawMaskLogits(
        val logitWidth: Int,
        val logitHeight: Int,
        /** Fraction of the 256-wide logit grid covered by the real image (scaledWidth / 1024f) */
        val validWidthFraction: Float,
        /** Fraction of the 256-tall logit grid covered by the real image (scaledHeight / 1024f) */
        val validHeightFraction: Float,
        val logits: FloatArray,
        val predictedIoU: Float
    )

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val encoderSession: OrtSession
    private val decoderSession: OrtSession
    private val encoderInputName: String
    private val encoderInputRank: Int

    init {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(threads)
            runCatching {
                addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
            }
        }
        encoderSession = env.createSession(encoderPath, opts)
        decoderSession = env.createSession(decoderPath, opts)

        val firstInput = encoderSession.inputInfo.entries.first()
        encoderInputName = firstInput.key
        val tensorInfo = firstInput.value.info as? TensorInfo
        encoderInputRank = tensorInfo?.shape?.size ?: 4
    }

    /**
     * Encodes an arbitrary-aspect-ratio image into reusable MobileSAM embeddings.
     * [scaledArgbPixels] must have size [scaledWidth] * [scaledHeight], where max(scaledWidth, scaledHeight) == [samInputSize].
     */
    fun encodeLetterboxed(
        scaledArgbPixels: IntArray,
        scaledWidth: Int,
        scaledHeight: Int,
        origWidth: Int,
        origHeight: Int,
        samInputSize: Int = SAM_INPUT_SIZE
    ): EncodedImage {
        require(scaledWidth in 1..samInputSize && scaledHeight in 1..samInputSize) {
            "Scaled dimensions ($scaledWidth x $scaledHeight) must fit within $samInputSize."
        }
        require(scaledArgbPixels.size == scaledWidth * scaledHeight) {
            "Pixel buffer size must equal scaledWidth * scaledHeight."
        }

        val inputTensor: OnnxTensor = if (encoderInputRank == 3) {
            // [H, W, 3] raw float32 RGB in 0..255 with SAM ImageNet-mean padding in unused area
            val data = FloatArray(samInputSize * samInputSize * 3)
            val padR = 123.675f
            val padG = 116.28f
            val padB = 103.53f
            var dst = 0
            for (y in 0 until samInputSize) {
                if (y < scaledHeight) {
                    val srcRow = y * scaledWidth
                    for (x in 0 until samInputSize) {
                        if (x < scaledWidth) {
                            val px = scaledArgbPixels[srcRow + x]
                            data[dst++] = ((px ushr 16) and 0xFF).toFloat()
                            data[dst++] = ((px ushr 8) and 0xFF).toFloat()
                            data[dst++] = (px and 0xFF).toFloat()
                        } else {
                            data[dst++] = padR
                            data[dst++] = padG
                            data[dst++] = padB
                        }
                    }
                } else {
                    for (x in 0 until samInputSize) {
                        data[dst++] = padR
                        data[dst++] = padG
                        data[dst++] = padB
                    }
                }
            }
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(data),
                longArrayOf(samInputSize.toLong(), samInputSize.toLong(), 3L)
            )
        } else {
            // [1, 3, 1024, 1024] CHW normalized with SAM ImageNet mean/std; padded area stays 0f
            val planeSize = samInputSize * samInputSize
            val data = FloatArray(3 * planeSize)
            val meanR = 123.675f
            val meanG = 116.28f
            val meanB = 103.53f
            val stdR = 58.395f
            val stdG = 57.12f
            val stdB = 57.375f

            for (y in 0 until scaledHeight) {
                val srcRow = y * scaledWidth
                val dstRow = y * samInputSize
                for (x in 0 until scaledWidth) {
                    val px = scaledArgbPixels[srcRow + x]
                    val idx = dstRow + x
                    data[idx] = (((px ushr 16) and 0xFF) - meanR) / stdR
                    data[planeSize + idx] = (((px ushr 8) and 0xFF) - meanG) / stdG
                    data[2 * planeSize + idx] = ((px and 0xFF) - meanB) / stdB
                }
            }
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(data),
                longArrayOf(1L, 3L, samInputSize.toLong(), samInputSize.toLong())
            )
        }

        inputTensor.use { tensor ->
            encoderSession.run(mapOf(encoderInputName to tensor)).use { result ->
                val embTensor = result[0] as OnnxTensor
                val embShape = embTensor.info.shape
                val embBuf = embTensor.floatBuffer
                val embArray = FloatArray(embBuf.remaining())
                embBuf.get(embArray)
                return EncodedImage(
                    embeddingData = embArray,
                    embeddingShape = embShape,
                    origWidth = origWidth,
                    origHeight = origHeight,
                    scaledWidth = scaledWidth,
                    scaledHeight = scaledHeight,
                    samInputSize = samInputSize
                )
            }
        }
    }

    /**
     * Decodes raw 256x256 logits for the given normalized prompts relative to the original photo.
     */
    fun decodeLogits(
        encoded: EncodedImage,
        points: List<PromptPoint>,
        box: PromptBox? = null
    ): RawMaskLogits {
        require(points.isNotEmpty() || box != null) { "At least one point or box prompt is required." }

        val scaleX = encoded.scaledWidth.toFloat()
        val scaleY = encoded.scaledHeight.toFloat()
        val coordsList = ArrayList<Float>()
        val labelsList = ArrayList<Float>()

        for (pt in points) {
            coordsList.add(pt.normX.coerceIn(0f, 1f) * scaleX)
            coordsList.add(pt.normY.coerceIn(0f, 1f) * scaleY)
            labelsList.add(if (pt.isPositive) 1f else 0f)
        }

        if (box != null) {
            coordsList.add(box.minNormX.coerceIn(0f, 1f) * scaleX)
            coordsList.add(box.minNormY.coerceIn(0f, 1f) * scaleY)
            labelsList.add(2f)

            coordsList.add(box.maxNormX.coerceIn(0f, 1f) * scaleX)
            coordsList.add(box.maxNormY.coerceIn(0f, 1f) * scaleY)
            labelsList.add(3f)
        } else {
            coordsList.add(0f)
            coordsList.add(0f)
            labelsList.add(-1f)
        }

        val numPrompts = labelsList.size.toLong()
        val embTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(encoded.embeddingData), encoded.embeddingShape)
        val coordsTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(coordsList.toFloatArray()), longArrayOf(1L, numPrompts, 2L))
        val labelsTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(labelsList.toFloatArray()), longArrayOf(1L, numPrompts))
        val maskInputTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(256 * 256)), longArrayOf(1L, 1L, 256L, 256L))
        val hasMaskTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(0f)), longArrayOf(1L))
        val origSizeTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(floatArrayOf(encoded.samInputSize.toFloat(), encoded.samInputSize.toFloat())),
            longArrayOf(2L)
        )

        val inputs = mutableMapOf<String, OnnxTensor>(
            "image_embeddings" to embTensor,
            "point_coords" to coordsTensor,
            "point_labels" to labelsTensor,
            "mask_input" to maskInputTensor,
            "has_mask_input" to hasMaskTensor,
            "orig_im_size" to origSizeTensor
        )

        val allowedNames = decoderSession.inputNames
        val filteredInputs = inputs.filterKeys { it in allowedNames }

        try {
            decoderSession.run(filteredInputs).use { result ->
                val masksTensor = (result.get("low_res_masks").orElse(result.get("masks").orElse(result[0]))) as OnnxTensor
                val maskShape = masksTensor.info.shape
                val numMasks = maskShape[1].toInt()
                val outH = maskShape[2].toInt()
                val outW = maskShape[3].toInt()

                val masksBuf = masksTensor.floatBuffer
                val allMasks = FloatArray(masksBuf.remaining())
                masksBuf.get(allMasks)

                var bestIdx = 0
                var bestScore = 0.85f
                if (numMasks > 1 && result.get("iou_predictions").isPresent) {
                    val iouTensor = result.get("iou_predictions").get() as OnnxTensor
                    val iouBuf = iouTensor.floatBuffer
                    val ious = FloatArray(iouBuf.remaining())
                    iouBuf.get(ious)
                    bestScore = Float.NEGATIVE_INFINITY
                    for (m in 0 until min(numMasks, ious.size)) {
                        if (ious[m] > bestScore) {
                            bestScore = ious[m]
                            bestIdx = m
                        }
                    }
                }

                val planeSize = outH * outW
                val planeOffset = bestIdx * planeSize
                val selectedLogits = FloatArray(planeSize)
                System.arraycopy(allMasks, planeOffset, selectedLogits, 0, planeSize)

                return RawMaskLogits(
                    logitWidth = outW,
                    logitHeight = outH,
                    validWidthFraction = encoded.scaledWidth.toFloat() / encoded.samInputSize.toFloat(),
                    validHeightFraction = encoded.scaledHeight.toFloat() / encoded.samInputSize.toFloat(),
                    logits = selectedLogits,
                    predictedIoU = bestScore
                )
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    override fun close() {
        encoderSession.close()
        decoderSession.close()
    }

    companion object {
        const val SAM_INPUT_SIZE = 1024

        /**
         * Computes SAM ResizeLongestSide target dimensions preserving exact aspect ratio.
         */
        fun computeScaledDimensions(origWidth: Int, origHeight: Int, longestSide: Int = SAM_INPUT_SIZE): Pair<Int, Int> {
            val scale = longestSide.toFloat() / max(origWidth, origHeight).toFloat()
            val sw = (origWidth * scale).roundToInt().coerceIn(1, longestSide)
            val sh = (origHeight * scale).roundToInt().coerceIn(1, longestSide)
            return sw to sh
        }

        /**
         * Samples well-spaced positive (+) or negative (-) MobileSAM prompt points along
         * a finger swipe/highlighter stroke so the user can slide across an entire region
         * to keep or erase it in one fluid gesture (just like EquiCut).
         */
        fun promptsFromSwipeStroke(
            stroke: List<BrushPoint>,
            isPositive: Boolean
        ): List<PromptPoint> {
            if (stroke.isEmpty()) return emptyList()
            if (stroke.size == 1) {
                val p = stroke[0]
                return listOf(PromptPoint(p.normX, p.normY, isPositive))
            }

            // Compute cumulative arc length along the stroke so samples are evenly distributed by distance
            val cumDist = FloatArray(stroke.size)
            for (i in 1 until stroke.size) {
                val dx = stroke[i].normX - stroke[i - 1].normX
                val dy = stroke[i].normY - stroke[i - 1].normY
                cumDist[i] = cumDist[i - 1] + kotlin.math.hypot(dx, dy)
            }
            val totalLen = cumDist.last()
            if (totalLen < 0.025f) {
                val mid = stroke[stroke.size / 2]
                return listOf(PromptPoint(mid.normX, mid.normY, isPositive))
            }

            // 2..6 points proportional to swipe length (~1 prompt every 0.08 normalized distance)
            val maxSamples = if (isPositive) 6 else 5
            val targetCount = ((totalLen / 0.08f).roundToInt() + 1).coerceIn(2, maxSamples)
            val sampled = ArrayList<PromptPoint>(targetCount)
            for (s in 0 until targetCount) {
                val targetD = if (targetCount == 1) 0f else totalLen * s / (targetCount - 1).toFloat()
                var idx = 0
                while (idx < stroke.size - 1 && cumDist[idx] < targetD) {
                    idx++
                }
                val p = stroke[idx]
                sampled.add(PromptPoint(p.normX, p.normY, isPositive))
            }
            return sampled
        }
    }
}
