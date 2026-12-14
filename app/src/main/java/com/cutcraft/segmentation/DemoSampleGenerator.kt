package com.cutcraft.segmentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/**
 * Generates a crisp, colorful 1024x768 studio sample photo (a retro camera on a warm desk)
 * on the fly with zero APK bloat so first-time users can immediately experience MobileSAM
 * background removal, edge refinement, sticker borders, and multi-layer SVG vectorization.
 */
object DemoSampleGenerator {

    fun createStudioCameraSample(): Bitmap {
        val w = 1024
        val h = 768
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // 1. Background wall gradient (soft sunlit studio wall)
        val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h * 0.72f,
                Color.rgb(226, 232, 240),
                Color.rgb(203, 213, 225),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h * 0.72f, wallPaint)

        // Subtle sunlit window light beams in background
        val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 255, 255, 255)
        }
        val beam = Path().apply {
            moveTo(90f, 0f)
            lineTo(310f, 0f)
            lineTo(440f, h * 0.72f)
            lineTo(180f, h * 0.72f)
            close()
        }
        canvas.drawPath(beam, lightPaint)

        // Soft decorative background plant leaves in top-left corner (demonstrates background removal)
        val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(148, 179, 165)
        }
        canvas.drawOval(RectF(-40f, 40f, 210f, 180f), leafPaint)
        canvas.drawOval(RectF(60f, -30f, 230f, 140f), leafPaint)

        // 2. Warm wooden desk surface in lower 30%
        val deskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, h * 0.70f, 0f, h.toFloat(),
                Color.rgb(217, 177, 134),
                Color.rgb(180, 132, 86),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, h * 0.70f, w.toFloat(), h.toFloat(), deskPaint)

        // Soft table contact shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(75, 45, 30, 15)
        }
        canvas.drawOval(RectF(230f, 575f, 795f, 645f), shadowPaint)

        // 3. Foreground subject: Stylish Retro Camera centered cleanly for instant SAM detection
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Top shutter button (amber gold)
        paint.color = Color.rgb(245, 158, 11)
        canvas.drawRoundRect(RectF(640f, 195f, 725f, 240f), 14f, 14f, paint)

        // Top viewfinder prism housing
        paint.color = Color.rgb(30, 41, 59)
        val prism = Path().apply {
            moveTo(395f, 235f)
            lineTo(445f, 160f)
            lineTo(595f, 160f)
            lineTo(645f, 235f)
            close()
        }
        canvas.drawPath(prism, paint)

        // Small flash window inside prism
        paint.color = Color.rgb(226, 232, 240)
        canvas.drawRoundRect(RectF(478f, 180f, 562f, 216f), 10f, 10f, paint)

        // Camera main body (rich dark slate)
        paint.color = Color.rgb(15, 23, 42)
        canvas.drawRoundRect(RectF(240f, 225f, 784f, 600f), 46f, 46f, paint)

        // Vibrant teal leather grip band across middle
        paint.color = Color.rgb(13, 148, 136)
        canvas.drawRoundRect(RectF(240f, 305f, 784f, 520f), 12f, 12f, paint)

        // Top brushed silver metallic plate
        paint.color = Color.rgb(241, 245, 249)
        canvas.drawRoundRect(RectF(248f, 232f, 776f, 302f), 36f, 36f, paint)

        // Red vintage recording indicator dot
        paint.color = Color.rgb(239, 68, 68)
        canvas.drawCircle(720f, 268f, 14f, paint)

        // Left mode dial accent
        paint.color = Color.rgb(51, 65, 85)
        canvas.drawRoundRect(RectF(295f, 196f, 375f, 232f), 10f, 10f, paint)

        // Concentric camera lens assembly (bold crisp rings)
        val lensCx = 512f
        val lensCy = 418f

        paint.color = Color.rgb(248, 250, 252)
        canvas.drawCircle(lensCx, lensCy, 146f, paint)

        paint.color = Color.rgb(30, 41, 59)
        canvas.drawCircle(lensCx, lensCy, 132f, paint)

        paint.color = Color.rgb(245, 158, 11) // Gold aperture accent ring
        canvas.drawCircle(lensCx, lensCy, 104f, paint)

        paint.color = Color.rgb(15, 23, 42)
        canvas.drawCircle(lensCx, lensCy, 94f, paint)

        // Deep cyan glass reflection inside lens
        paint.shader = LinearGradient(
            lensCx - 70f, lensCy - 70f, lensCx + 70f, lensCy + 70f,
            Color.rgb(56, 189, 248),
            Color.rgb(15, 23, 42),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(lensCx, lensCy, 74f, paint)
        paint.shader = null

        // Crisp specular lens highlights
        paint.color = Color.argb(215, 255, 255, 255)
        canvas.drawCircle(lensCx - 28f, lensCy - 28f, 20f, paint)
        paint.color = Color.argb(140, 255, 255, 255)
        canvas.drawCircle(lensCx + 24f, lensCy + 26f, 9f, paint)

        return bmp
    }
}
