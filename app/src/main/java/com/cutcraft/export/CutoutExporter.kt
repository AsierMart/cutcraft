package com.cutcraft.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import com.cutcraft.segmentation.BrushStroke
import com.cutcraft.segmentation.MaskRefineParams
import com.cutcraft.segmentation.MobileSamEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/**
 * Exports processed cutouts to Gallery/Downloads (via MediaStore) or shares them directly
 * to external design apps (Figma, Canva, Photoshop, WhatsApp, Drive, Cricut) via FileProvider.
 */
object CutoutExporter {

    const val FREE_MAX_EXPORT_EDGE = 1080
    const val PRO_MAX_EXPORT_EDGE = 2560

    fun exportToDeviceAndOptionallyShare(
        context: Context,
        sourceBitmap: Bitmap,
        rawLogits: MobileSamEngine.RawMaskLogits,
        refineParams: MaskRefineParams,
        brushStrokes: List<BrushStroke>,
        style: CutoutStyleOptions,
        format: ExportFormat,
        shareAfterSave: Boolean
    ): Result<ExportOutcome> = runCatching {
        val maxEdge = if (format == ExportFormat.PNG_STANDARD) FREE_MAX_EXPORT_EDGE else PRO_MAX_EXPORT_EDGE
        val rendered = CutoutRenderer.render(
            sourceBitmap = sourceBitmap,
            rawLogits = rawLogits,
            refineParams = refineParams,
            brushStrokes = brushStrokes,
            style = style,
            maxOutputEdge = maxEdge
        )

        try {
            val timestamp = System.currentTimeMillis()
            val fileName = when (format) {
                ExportFormat.PNG_STANDARD -> "CutCraft_${timestamp}.png"
                ExportFormat.PNG_ULTRA_HD -> "CutCraft_HD_${timestamp}.png"
                ExportFormat.WEBP_LOSSLESS -> "CutCraft_${timestamp}.webp"
                ExportFormat.SVG_EDITABLE_MASK -> "CutCraft_editable_${timestamp}.svg"
                ExportFormat.SVG_VECTOR_LAYERS -> "CutCraft_vector_${timestamp}.svg"
                ExportFormat.SVG_SILHOUETTE -> "CutCraft_silhouette_${timestamp}.svg"
            }

            val payloadBytes: ByteArray = when (format) {
                ExportFormat.PNG_STANDARD, ExportFormat.PNG_ULTRA_HD -> {
                    val bos = ByteArrayOutputStream()
                    rendered.bitmap.compress(Bitmap.CompressFormat.PNG, 100, bos)
                    bos.toByteArray()
                }
                ExportFormat.WEBP_LOSSLESS -> {
                    val bos = ByteArrayOutputStream()
                    val webpFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSLESS
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    rendered.bitmap.compress(webpFormat, 100, bos)
                    bos.toByteArray()
                }
                ExportFormat.SVG_EDITABLE_MASK -> {
                    val pngBos = ByteArrayOutputStream()
                    rendered.bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngBos)
                    val pngBase64 = Base64.encodeToString(pngBos.toByteArray(), Base64.NO_WRAP)
                    val pathData = SvgVectorTracer.traceMaskToPathData(
                        mask = rendered.alphaMask,
                        targetWidth = rendered.bitmap.width.toFloat(),
                        targetHeight = rendered.bitmap.height.toFloat()
                    )
                    val outlineHex = if (style.stickerOutlineFraction > 0f) {
                        String.format(Locale.US, "#%06X", style.stickerOutlineColor and 0x00FFFFFF)
                    } else {
                        null
                    }
                    val outlinePx = maxOf(rendered.bitmap.width, rendered.bitmap.height) * style.stickerOutlineFraction
                    val svgText = SvgVectorTracer.buildEditableClipPathSvg(
                        width = rendered.bitmap.width,
                        height = rendered.bitmap.height,
                        pngBase64 = pngBase64,
                        maskPathData = pathData,
                        outlineHexColor = outlineHex,
                        outlineStrokeWidth = outlinePx
                    )
                    svgText.toByteArray(Charsets.UTF_8)
                }
                ExportFormat.SVG_VECTOR_LAYERS -> {
                    val pixels = IntArray(rendered.bitmap.width * rendered.bitmap.height)
                    rendered.bitmap.getPixels(
                        pixels, 0, rendered.bitmap.width, 0, 0,
                        rendered.bitmap.width, rendered.bitmap.height
                    )
                    val svgText = SvgVectorTracer.buildPureVectorSvg(
                        argbPixels = pixels,
                        width = rendered.bitmap.width,
                        height = rendered.bitmap.height,
                        mask = rendered.alphaMask,
                        numColors = style.svgColorLayers.coerceIn(2, 8)
                    )
                    svgText.toByteArray(Charsets.UTF_8)
                }
                ExportFormat.SVG_SILHOUETTE -> {
                    val pixels = IntArray(rendered.bitmap.width * rendered.bitmap.height)
                    rendered.bitmap.getPixels(
                        pixels, 0, rendered.bitmap.width, 0, 0,
                        rendered.bitmap.width, rendered.bitmap.height
                    )
                    val svgText = SvgVectorTracer.buildPureVectorSvg(
                        argbPixels = pixels,
                        width = rendered.bitmap.width,
                        height = rendered.bitmap.height,
                        mask = rendered.alphaMask,
                        numColors = 1
                    )
                    svgText.toByteArray(Charsets.UTF_8)
                }
            }

            // Always persist a copy to public Gallery (PNG/WebP) or Downloads (SVG)
            val savedHint = if (format.mimeType == "image/svg+xml") {
                saveToDownloads(context, fileName, format.mimeType, payloadBytes)
            } else {
                saveToGallery(context, fileName, format.mimeType, payloadBytes)
            }

            if (shareAfterSave) {
                val cacheDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val cacheFile = File(cacheDir, fileName)
                cacheFile.writeBytes(payloadBytes)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    cacheFile
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = format.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(shareIntent, fileName).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }

            ExportOutcome(
                displayName = fileName,
                mimeType = format.mimeType,
                width = rendered.bitmap.width,
                height = rendered.bitmap.height,
                byteSize = payloadBytes.size.toLong(),
                savedLocationHint = savedHint
            )
        } finally {
            rendered.bitmap.recycle()
        }
    }

    private fun saveToGallery(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CutCraft")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create MediaStore entry for image.")
        resolver.openOutputStream(uri)?.use { it.write(bytes) }
            ?: error("Could not open MediaStore output stream.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return "Pictures/CutCraft/$fileName"
    }

    private fun saveToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CutCraft")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore Downloads entry for SVG.")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("Could not open Downloads output stream.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Downloads/CutCraft/$fileName"
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                "CutCraft"
            ).apply { mkdirs() }
            val outFile = File(dir, fileName)
            outFile.writeBytes(bytes)
            return outFile.absolutePath
        }
    }
}
