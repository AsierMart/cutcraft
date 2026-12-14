package com.cutcraft.segmentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Loads gallery/shared/camera images preserving their exact original aspect ratio
 * and EXIF rotation, downsampling only when exceeding [MAX_IMPORT_EDGE] to keep memory safe.
 */
object ImageLoader {

    const val MAX_IMPORT_EDGE = 2560
    const val PREVIEW_MAX_EDGE = 960

    fun loadFromUri(context: Context, uri: Uri, maxEdge: Int = MAX_IMPORT_EDGE): Bitmap? {
        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f

        // Probe bounds first so huge 48MP photos don't OOM during decode
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val rawLongest = max(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (rawLongest > 0 && rawLongest / (sampleSize * 2) >= maxEdge) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val rotated = if (orientation != 0f) {
            val matrix = Matrix().apply { postRotate(orientation) }
            val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (r !== decoded) decoded.recycle()
            r
        } else {
            decoded
        }

        val longest = max(rotated.width, rotated.height)
        val sized = if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest.toFloat()
            val nw = (rotated.width * scale).roundToInt().coerceAtLeast(1)
            val nh = (rotated.height * scale).roundToInt().coerceAtLeast(1)
            val s = Bitmap.createScaledBitmap(rotated, nw, nh, true)
            if (s !== rotated) rotated.recycle()
            s
        } else {
            rotated
        }

        return if (sized.config != Bitmap.Config.ARGB_8888) {
            val copy = sized.copy(Bitmap.Config.ARGB_8888, false)
            sized.recycle()
            copy
        } else {
            sized
        }
    }

    fun createPreviewCopy(fullBitmap: Bitmap, maxEdge: Int = PREVIEW_MAX_EDGE): Bitmap {
        val longest = max(fullBitmap.width, fullBitmap.height)
        if (longest <= maxEdge) return fullBitmap
        val scale = maxEdge.toFloat() / longest.toFloat()
        val nw = (fullBitmap.width * scale).roundToInt().coerceAtLeast(1)
        val nh = (fullBitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(fullBitmap, nw, nh, true)
    }
}
