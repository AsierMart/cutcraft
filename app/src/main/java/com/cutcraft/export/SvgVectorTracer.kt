package com.cutcraft.export

import com.cutcraft.segmentation.AlphaMask
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure JVM/Android vectorization engine that converts cutout masks and foreground images into
 * clean, lightweight, standards-compliant editable SVG files for Figma, Illustrator, Inkscape,
 * Canva, and Cricut/cutting plotters.
 *
 * Uses:
 * - Marching Squares contour extraction (preserving outer boundaries and interior holes via evenodd)
 * - Ramer-Douglas-Peucker simplification (minimal control nodes for easy editing)
 * - Smooth midpoint quadratic Bezier path emission (M ... Q ... Z)
 * - Deterministic k-means color layer quantization for multi-layer pure vector SVG output
 */
object SvgVectorTracer {

    data class Vec2(val x: Float, val y: Float)

    private data class EdgeKey(val x: Int, val y: Int)

    /**
     * Traces an [AlphaMask] into a combined SVG path `d` attribute string in `[0..targetW] x [0..targetH]` coordinates.
     */
    fun traceMaskToPathData(
        mask: AlphaMask,
        targetWidth: Float = mask.width.toFloat(),
        targetHeight: Float = mask.height.toFloat(),
        threshold: Int = 128,
        simplifyEpsilon: Float = 1.35f,
        maxTraceGrid: Int = 360
    ): String {
        val (gridW, gridH, binary) = downsampleToBinary(mask, threshold, maxTraceGrid)
        val loops = extractMarchingSquaresLoops(binary, gridW, gridH)
        if (loops.isEmpty()) return ""

        val sx = targetWidth / gridW.toFloat()
        val sy = targetHeight / gridH.toFloat()
        return loopsToSvgPathData(loops, sx, sy, simplifyEpsilon)
    }

    /**
     * Builds an editable SVG containing a true vector `<clipPath>` around the embedded PNG cutout,
     * plus an optional editable vector outline path (ideal for Figma, Illustrator, Canva, Inkscape).
     */
    fun buildEditableClipPathSvg(
        width: Int,
        height: Int,
        pngBase64: String,
        maskPathData: String,
        outlineHexColor: String? = null,
        outlineStrokeWidth: Float = 0f
    ): String {
        val sb = StringBuilder(pngBase64.length + maskPathData.length + 1024)
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append(
            """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" """ +
                """width="$width" height="$height" viewBox="0 0 $width $height">"""
        ).append('\n')
        sb.append("  <defs>\n")
        sb.append("""    <clipPath id="cutcraft-mask" clipPathUnits="userSpaceOnUse">""").append('\n')
        if (maskPathData.isNotEmpty()) {
            sb.append("""      <path d="$maskPathData" clip-rule="evenodd" />""").append('\n')
        } else {
            sb.append("""      <rect x="0" y="0" width="$width" height="$height" />""").append('\n')
        }
        sb.append("    </clipPath>\n")
        sb.append("  </defs>\n")

        if (outlineHexColor != null && outlineStrokeWidth > 0f && maskPathData.isNotEmpty()) {
            val strokeStr = formatCoord(outlineStrokeWidth * 2f)
            sb.append("""  <g id="sticker-outline">""").append('\n')
            sb.append(
                """    <path d="$maskPathData" fill="$outlineHexColor" stroke="$outlineHexColor" """ +
                    """stroke-width="$strokeStr" stroke-linejoin="round" stroke-linecap="round" fill-rule="evenodd" />"""
            ).append('\n')
            sb.append("  </g>\n")
        }

        sb.append("""  <g id="cutout-image" clip-path="url(#cutcraft-mask)">""").append('\n')
        sb.append(
            """    <image width="$width" height="$height" preserveAspectRatio="none" """ +
                """href="data:image/png;base64,$pngBase64" />"""
        ).append('\n')
        sb.append("  </g>\n")

        if (maskPathData.isNotEmpty()) {
            // Include a hidden/editable vector contour guide layer so designers can immediately grab the vector path
            sb.append("""  <g id="editable-vector-contour" fill="none" stroke="none">""").append('\n')
            sb.append("""    <path d="$maskPathData" fill-rule="evenodd" />""").append('\n')
            sb.append("  </g>\n")
        }

        sb.append("</svg>\n")
        return sb.toString()
    }

    /**
     * Generates a 100% pure vector SVG (zero raster images) either as a clean single-color silhouette
     * ([numColors] == 1) or quantized into editable multi-color vector layers ([numColors] in 2..10).
     */
    fun buildPureVectorSvg(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        mask: AlphaMask,
        numColors: Int = 6,
        silhouetteColorHex: String = "#111827",
        maxTraceGrid: Int = 260
    ): String {
        require(argbPixels.size == width * height) { "Pixel array must match dimensions." }
        require(mask.width == width && mask.height == height) { "Mask must match image dimensions." }

        val sb = StringBuilder(8192)
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append(
            """<svg xmlns="http://www.w3.org/2000/svg" width="$width" height="$height" viewBox="0 0 $width $height">"""
        ).append('\n')

        val clampedColors = numColors.coerceIn(1, 10)
        if (clampedColors == 1) {
            val pathData = traceMaskToPathData(
                mask = mask,
                targetWidth = width.toFloat(),
                targetHeight = height.toFloat(),
                simplifyEpsilon = 1.25f,
                maxTraceGrid = 360
            )
            sb.append("""  <g id="silhouette">""").append('\n')
            if (pathData.isNotEmpty()) {
                sb.append("""    <path d="$pathData" fill="$silhouetteColorHex" fill-rule="evenodd" />""").append('\n')
            }
            sb.append("  </g>\n")
            sb.append("</svg>\n")
            return sb.toString()
        }

        // Downsample image + mask onto working grid for fast, clean color quantization
        val longest = max(width, height)
        val scale = if (longest > maxTraceGrid) maxTraceGrid.toFloat() / longest.toFloat() else 1f
        val gw = (width * scale).roundToInt().coerceAtLeast(16)
        val gh = (height * scale).roundToInt().coerceAtLeast(16)

        val gridRgb = IntArray(gw * gh)
        val gridFg = BooleanArray(gw * gh)
        var fgCount = 0
        for (y in 0 until gh) {
            val sy = ((y + 0.5f) * height / gh).toInt().coerceIn(0, height - 1)
            val srcRow = sy * width
            val dstRow = y * gw
            for (x in 0 until gw) {
                val sx = ((x + 0.5f) * width / gw).toInt().coerceIn(0, width - 1)
                val idx = srcRow + sx
                val isFg = (mask.alpha[idx].toInt() and 0xFF) >= 128
                gridFg[dstRow + x] = isFg
                if (isFg) {
                    gridRgb[dstRow + x] = argbPixels[idx]
                    fgCount++
                }
            }
        }

        if (fgCount == 0) {
            sb.append("</svg>\n")
            return sb.toString()
        }

        // Quantize foreground pixels with deterministic k-means
        val (palette, assignments) = quantizeForegroundColors(gridRgb, gridFg, clampedColors)

        // Smooth isolated 1-pixel speckles via 3x3 majority filter so vector paths stay clean and editable
        val smoothedAssignments = majoritySmoothLabels(assignments, gridFg, gw, gh, palette.size)

        // Sort layers by descending area (base color first, detail highlights on top)
        val layerCounts = IntArray(palette.size)
        for (i in smoothedAssignments.indices) {
            val c = smoothedAssignments[i]
            if (c >= 0) layerCounts[c]++
        }
        val orderedLayers = palette.indices
            .filter { layerCounts[it] >= max(6, fgCount / 400) }
            .sortedByDescending { layerCounts[it] }

        val sx = width.toFloat() / gw.toFloat()
        val sy = height.toFloat() / gh.toFloat()

        // Base silhouette fill with the dominant color prevents hairline anti-alias gaps between adjacent color regions
        if (orderedLayers.isNotEmpty()) {
            val baseColorHex = toHexRgb(palette[orderedLayers.first()])
            val baseLoops = extractMarchingSquaresLoops(gridFg, gw, gh)
            val basePath = loopsToSvgPathData(baseLoops, sx, sy, simplifyEpsilon = 1.25f)
            if (basePath.isNotEmpty()) {
                sb.append("""  <g id="base-silhouette">""").append('\n')
                sb.append("""    <path d="$basePath" fill="$baseColorHex" fill-rule="evenodd" />""").append('\n')
                sb.append("  </g>\n")
            }
        }

        // Emit each editable color layer as its own named SVG group
        for ((orderIdx, clusterIdx) in orderedLayers.withIndex()) {
            val layerMask = BooleanArray(gw * gh) { smoothedAssignments[it] == clusterIdx }
            val loops = extractMarchingSquaresLoops(layerMask, gw, gh)
            val pathData = loopsToSvgPathData(loops, sx, sy, simplifyEpsilon = 1.3f)
            if (pathData.isEmpty()) continue
            val hex = toHexRgb(palette[clusterIdx])
            sb.append("""  <g id="color-layer-${orderIdx + 1}" data-color="$hex">""").append('\n')
            sb.append("""    <path d="$pathData" fill="$hex" fill-rule="evenodd" />""").append('\n')
            sb.append("  </g>\n")
        }

        sb.append("</svg>\n")
        return sb.toString()
    }

    private fun downsampleToBinary(
        mask: AlphaMask,
        threshold: Int,
        maxGrid: Int
    ): Triple<Int, Int, BooleanArray> {
        val longest = max(mask.width, mask.height)
        val scale = if (longest > maxGrid) maxGrid.toFloat() / longest.toFloat() else 1f
        val gw = (mask.width * scale).roundToInt().coerceAtLeast(8)
        val gh = (mask.height * scale).roundToInt().coerceAtLeast(8)
        val binary = BooleanArray(gw * gh)
        for (y in 0 until gh) {
            val sy = ((y + 0.5f) * mask.height / gh).toInt().coerceIn(0, mask.height - 1)
            val dstRow = y * gw
            for (x in 0 until gw) {
                val sx = ((x + 0.5f) * mask.width / gw).toInt().coerceIn(0, mask.width - 1)
                binary[dstRow + x] = mask.alphaAt(sx, sy) >= threshold
            }
        }
        return Triple(gw, gh, binary)
    }

    /**
     * Standard Marching Squares over a 1-pixel padded boolean grid so contours touching image edges
     * always form watertight closed loops.
     */
    private fun extractMarchingSquaresLoops(
        binary: BooleanArray,
        w: Int,
        h: Int
    ): List<List<Vec2>> {
        fun sample(x: Int, y: Int): Boolean {
            if (x < 0 || y < 0 || x >= w || y >= h) return false
            return binary[y * w + x]
        }

        // Half-integer coordinates doubled to ints for exact HashMap keys:
        // Cell (cx, cy) spans corners (cx, cy) to (cx+1, cy+1)
        // Edge midpoints: Top=(2*cx+1, 2*cy), Right=(2*cx+2, 2*cy+1), Bottom=(2*cx+1, 2*cy+2), Left=(2*cx, 2*cy+1)
        val adjacency = HashMap<EdgeKey, MutableList<EdgeKey>>(w * 4)

        fun addSegment(a: EdgeKey, b: EdgeKey) {
            adjacency.getOrPut(a) { ArrayList(2) }.add(b)
        }

        for (cy in -1..h) {
            for (cx in -1..w) {
                val tl = if (sample(cx, cy)) 8 else 0
                val tr = if (sample(cx + 1, cy)) 4 else 0
                val br = if (sample(cx + 1, cy + 1)) 2 else 0
                val bl = if (sample(cx, cy + 1)) 1 else 0
                val code = tl or tr or br or bl
                if (code == 0 || code == 15) continue

                val top = EdgeKey(2 * cx + 1, 2 * cy)
                val right = EdgeKey(2 * cx + 2, 2 * cy + 1)
                val bottom = EdgeKey(2 * cx + 1, 2 * cy + 2)
                val left = EdgeKey(2 * cx, 2 * cy + 1)

                // Directed segments keeping foreground consistently on one side
                when (code) {
                    1 -> addSegment(left, bottom)
                    2 -> addSegment(bottom, right)
                    3 -> addSegment(left, right)
                    4 -> addSegment(right, top)
                    5 -> {
                        addSegment(left, top)
                        addSegment(bottom, right)
                    }
                    6 -> addSegment(bottom, top)
                    7 -> addSegment(left, top)
                    8 -> addSegment(top, left)
                    9 -> addSegment(top, bottom)
                    10 -> {
                        addSegment(top, right)
                        addSegment(left, bottom)
                    }
                    11 -> addSegment(top, right)
                    12 -> addSegment(right, left)
                    13 -> addSegment(right, bottom)
                    14 -> addSegment(bottom, left)
                }
            }
        }

        val loops = ArrayList<List<Vec2>>()
        val remaining = adjacency.keys.toMutableSet()

        while (remaining.isNotEmpty()) {
            val start = remaining.first()
            val nextList = adjacency[start]
            if (nextList.isNullOrEmpty()) {
                remaining.remove(start)
                continue
            }

            val loop = ArrayList<Vec2>()
            var current = start
            var guard = 0
            val maxSteps = (w + h) * 8 + 100
            while (guard++ < maxSteps) {
                // Convert doubled grid coordinates back to pixel-center coordinates
                loop.add(Vec2((current.x + 1) * 0.5f, (current.y + 1) * 0.5f))
                val targets = adjacency[current]
                if (targets.isNullOrEmpty()) break
                val next = targets.removeAt(targets.size - 1)
                if (targets.isEmpty()) remaining.remove(current)
                current = next
                if (current == start) break
            }

            if (loop.size >= 4) {
                loops.add(loop)
            }
        }
        return loops
    }

    private fun loopsToSvgPathData(
        loops: List<List<Vec2>>,
        scaleX: Float,
        scaleY: Float,
        simplifyEpsilon: Float
    ): String {
        val sb = StringBuilder()
        for (rawLoop in loops) {
            val scaled = rawLoop.map { Vec2(it.x * scaleX, it.y * scaleY) }
            val simplified = simplifyClosedLoop(scaled, simplifyEpsilon)
            if (simplified.size < 3) continue
            // Discard tiny degenerate noise loops (< ~6 sq px)
            if (abs(polygonSignedArea(simplified)) < 6f) continue

            if (sb.isNotEmpty()) sb.append(' ')
            appendSmoothQuadraticLoop(sb, simplified)
        }
        return sb.toString()
    }

    /**
     * Emits a smooth C1-continuous closed SVG path using midpoint quadratic Bezier curves (`M ... Q ... Z`),
     * which stays faithful to corners while eliminating pixelated staircases.
     */
    private fun appendSmoothQuadraticLoop(sb: StringBuilder, pts: List<Vec2>) {
        val n = pts.size
        val last = pts[n - 1]
        val first = pts[0]
        val startMidX = (last.x + first.x) * 0.5f
        val startMidY = (last.y + first.y) * 0.5f

        sb.append('M').append(formatCoord(startMidX)).append(',').append(formatCoord(startMidY))
        for (i in 0 until n) {
            val curr = pts[i]
            val next = pts[(i + 1) % n]
            val midX = (curr.x + next.x) * 0.5f
            val midY = (curr.y + next.y) * 0.5f
            sb.append(" Q")
                .append(formatCoord(curr.x)).append(',').append(formatCoord(curr.y))
                .append(' ')
                .append(formatCoord(midX)).append(',').append(formatCoord(midY))
        }
        sb.append('Z')
    }

    private fun simplifyClosedLoop(pts: List<Vec2>, epsilon: Float): List<Vec2> {
        if (pts.size <= 4) return pts
        // Split closed loop at the two farthest vertices so RDP works symmetrically
        var idxA = 0
        var maxDistSq = -1f
        val p0 = pts[0]
        for (i in 1 until pts.size) {
            val dx = pts[i].x - p0.x
            val dy = pts[i].y - p0.y
            val d2 = dx * dx + dy * dy
            if (d2 > maxDistSq) {
                maxDistSq = d2
                idxA = i
            }
        }
        val firstHalf = rdpOpen(pts.subList(0, idxA + 1), epsilon)
        val secondHalfInput = ArrayList<Vec2>(pts.size - idxA + 1).apply {
            addAll(pts.subList(idxA, pts.size))
            add(pts[0])
        }
        val secondHalf = rdpOpen(secondHalfInput, epsilon)

        val merged = ArrayList<Vec2>(firstHalf.size + secondHalf.size)
        merged.addAll(firstHalf)
        for (i in 1 until secondHalf.size - 1) {
            merged.add(secondHalf[i])
        }
        return merged
    }

    private fun rdpOpen(pts: List<Vec2>, epsilon: Float): List<Vec2> {
        if (pts.size <= 2) return pts
        val a = pts.first()
        val b = pts.last()
        var maxDist = -1f
        var maxIdx = 0
        for (i in 1 until pts.size - 1) {
            val d = pointToSegmentDistance(pts[i], a, b)
            if (d > maxDist) {
                maxDist = d
                maxIdx = i
            }
        }
        return if (maxDist > epsilon) {
            val left = rdpOpen(pts.subList(0, maxIdx + 1), epsilon)
            val right = rdpOpen(pts.subList(maxIdx, pts.size), epsilon)
            ArrayList<Vec2>(left.size + right.size - 1).apply {
                addAll(left.subList(0, left.size - 1))
                addAll(right)
            }
        } else {
            listOf(a, b)
        }
    }

    private fun pointToSegmentDistance(p: Vec2, a: Vec2, b: Vec2): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = a.x + t * dx
        val projY = a.y + t * dy
        return hypot(p.x - projX, p.y - projY)
    }

    private fun polygonSignedArea(pts: List<Vec2>): Float {
        var area = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            area += a.x * b.y - b.x * a.y
        }
        return area * 0.5f
    }

    /**
     * Deterministic farthest-point-initialized k-means over foreground RGB pixels.
     */
    private fun quantizeForegroundColors(
        gridRgb: IntArray,
        gridFg: BooleanArray,
        k: Int
    ): Pair<IntArray, IntArray> {
        val fgIndices = ArrayList<Int>()
        for (i in gridFg.indices) {
            if (gridFg[i]) fgIndices.add(i)
        }
        val actualK = min(k, fgIndices.size).coerceAtLeast(1)

        // Subsample up to 4000 foreground pixels for fast deterministic seeding
        val stride = max(1, fgIndices.size / 4000)
        val sampleRgb = IntArray((fgIndices.size + stride - 1) / stride)
        var sCount = 0
        var idx = 0
        while (idx < fgIndices.size) {
            sampleRgb[sCount++] = gridRgb[fgIndices[idx]]
            idx += stride
        }

        val centR = FloatArray(actualK)
        val centG = FloatArray(actualK)
        val centB = FloatArray(actualK)

        // Seed 0: middle sample
        val first = sampleRgb[sCount / 2]
        centR[0] = ((first ushr 16) and 0xFF).toFloat()
        centG[0] = ((first ushr 8) and 0xFF).toFloat()
        centB[0] = (first and 0xFF).toFloat()

        // Remaining seeds: deterministic farthest-point selection for vivid distinct palette
        for (c in 1 until actualK) {
            var bestDist = -1f
            var bestPx = sampleRgb[0]
            for (s in 0 until sCount) {
                val px = sampleRgb[s]
                val r = ((px ushr 16) and 0xFF).toFloat()
                val g = ((px ushr 8) and 0xFF).toFloat()
                val b = (px and 0xFF).toFloat()
                var minD = Float.MAX_VALUE
                for (prev in 0 until c) {
                    val dr = r - centR[prev]
                    val dg = g - centG[prev]
                    val db = b - centB[prev]
                    val d = dr * dr + dg * dg + db * db
                    if (d < minD) minD = d
                }
                if (minD > bestDist) {
                    bestDist = minD
                    bestPx = px
                }
            }
            centR[c] = ((bestPx ushr 16) and 0xFF).toFloat()
            centG[c] = ((bestPx ushr 8) and 0xFF).toFloat()
            centB[c] = (bestPx and 0xFF).toFloat()
        }

        // 8 k-means iterations on subsample
        val sumR = FloatArray(actualK)
        val sumG = FloatArray(actualK)
        val sumB = FloatArray(actualK)
        val counts = IntArray(actualK)
        repeat(8) {
            sumR.fill(0f)
            sumG.fill(0f)
            sumB.fill(0f)
            counts.fill(0)
            for (s in 0 until sCount) {
                val px = sampleRgb[s]
                val r = ((px ushr 16) and 0xFF).toFloat()
                val g = ((px ushr 8) and 0xFF).toFloat()
                val b = (px and 0xFF).toFloat()
                val bestC = nearestCentroid(r, g, b, centR, centG, centB, actualK)
                sumR[bestC] += r
                sumG[bestC] += g
                sumB[bestC] += b
                counts[bestC]++
            }
            for (c in 0 until actualK) {
                if (counts[c] > 0) {
                    centR[c] = sumR[c] / counts[c]
                    centG[c] = sumG[c] / counts[c]
                    centB[c] = sumB[c] / counts[c]
                }
            }
        }

        val palette = IntArray(actualK) { c ->
            val r = centR[c].roundToInt().coerceIn(0, 255)
            val g = centG[c].roundToInt().coerceIn(0, 255)
            val b = centB[c].roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val assignments = IntArray(gridFg.size) { -1 }
        for (fgIdx in fgIndices) {
            val px = gridRgb[fgIdx]
            val r = ((px ushr 16) and 0xFF).toFloat()
            val g = ((px ushr 8) and 0xFF).toFloat()
            val b = (px and 0xFF).toFloat()
            assignments[fgIdx] = nearestCentroid(r, g, b, centR, centG, centB, actualK)
        }
        return palette to assignments
    }

    private fun nearestCentroid(
        r: Float,
        g: Float,
        b: Float,
        centR: FloatArray,
        centG: FloatArray,
        centB: FloatArray,
        k: Int
    ): Int {
        var bestC = 0
        var bestD = Float.MAX_VALUE
        for (c in 0 until k) {
            val dr = r - centR[c]
            val dg = g - centG[c]
            val db = b - centB[c]
            // Perceptually weighted RGB distance
            val d = 2f * dr * dr + 4f * dg * dg + 3f * db * db
            if (d < bestD) {
                bestD = d
                bestC = c
            }
        }
        return bestC
    }

    private fun majoritySmoothLabels(
        labels: IntArray,
        fg: BooleanArray,
        w: Int,
        h: Int,
        numClusters: Int
    ): IntArray {
        val out = labels.copyOf()
        val votes = IntArray(numClusters)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                if (!fg[idx]) continue
                votes.fill(0)
                for (dy in -1..1) {
                    val nRow = (y + dy) * w
                    for (dx in -1..1) {
                        val c = labels[nRow + x + dx]
                        if (c >= 0) votes[c]++
                    }
                }
                var bestC = labels[idx]
                var bestV = 0
                for (c in 0 until numClusters) {
                    if (votes[c] > bestV) {
                        bestV = votes[c]
                        bestC = c
                    }
                }
                out[idx] = bestC
            }
        }
        return out
    }

    private fun toHexRgb(argb: Int): String {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    private fun formatCoord(v: Float): String {
        val rounded = (v * 10f).roundToInt() / 10f
        return if (rounded % 1f == 0f) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }
}
