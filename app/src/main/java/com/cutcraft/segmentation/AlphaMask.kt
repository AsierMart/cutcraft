package com.cutcraft.segmentation

data class MaskBounds(
    val left: Int,
    val top: Int,
    val right: Int,   // inclusive
    val bottom: Int   // inclusive
) {
    val width: Int get() = (right - left + 1).coerceAtLeast(1)
    val height: Int get() = (bottom - top + 1).coerceAtLeast(1)
}

/**
 * Soft 8-bit alpha mask (0 = fully transparent background, 255 = fully opaque foreground).
 */
class AlphaMask(
    val width: Int,
    val height: Int,
    val alpha: ByteArray
) {
    init {
        require(width > 0 && height > 0) { "AlphaMask dimensions must be positive." }
        require(alpha.size == width * height) { "AlphaMask buffer size mismatch." }
    }

    fun alphaAt(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return alpha[cy * width + cx].toInt() and 0xFF
    }

    fun isForeground(x: Int, y: Int, threshold: Int = 128): Boolean = alphaAt(x, y) >= threshold

    fun coverageRatio(threshold: Int = 128): Float {
        var count = 0
        for (b in alpha) {
            if ((b.toInt() and 0xFF) >= threshold) count++
        }
        return count.toFloat() / alpha.size.toFloat()
    }

    fun computeTightBounds(threshold: Int = 12): MaskBounds? {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if ((alpha[row + x].toInt() and 0xFF) >= threshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return null
        return MaskBounds(minX, minY, maxX, maxY)
    }

    fun inverted(): AlphaMask {
        val out = ByteArray(alpha.size) { i ->
            (255 - (alpha[i].toInt() and 0xFF)).toByte()
        }
        return AlphaMask(width, height, out)
    }
}
