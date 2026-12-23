package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.travelaieditor.nativeapp.model.StudioCatalogs
import com.travelaieditor.nativeapp.model.TextOverlayLayer
import kotlin.math.max

/**
 * Renders multi-layer Reels Text Overlays onto a crisp transparent ARGB_8888 Bitmap
 * using the bundled portable .ttf fonts (JasonHandwriting1, jf-openhuninn, Montserrat, etc.)
 * for Media3 BitmapOverlay hardware compositing.
 */
object TextOverlayRenderer {
    private val typefaceCache = mutableMapOf<String, Typeface>()

    fun resolveTypeface(context: Context, fontId: String, bold: Boolean): Typeface {
        val key = "$fontId|$bold"
        typefaceCache[key]?.let { return it }

        val preset = StudioCatalogs.FONTS.firstOrNull { it.id == fontId }
        val base = try {
            if (preset?.assetFile != null) {
                Typeface.createFromAsset(context.assets, preset.assetFile)
            } else if (preset?.isSerif == true) {
                Typeface.SERIF
            } else {
                Typeface.SANS_SERIF
            }
        } catch (_: Exception) {
            Typeface.SANS_SERIF
        }
        val finalTf = if (bold) Typeface.create(base, Typeface.BOLD) else base
        typefaceCache[key] = finalTf
        return finalTf
    }

    fun renderOverlaysBitmap(
        context: Context,
        overlays: List<TextOverlayLayer>,
        width: Int,
        height: Int
    ): Bitmap? {
        val active = overlays.filter { it.enabled && it.text.isNotBlank() }
        if (active.isEmpty()) return null

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val isVert = height >= width

        val roleBaseRatio = mapOf(
            "title" to if (isVert) 0.042f else 0.064f,
            "subtitle" to if (isVert) 0.024f else 0.038f,
            "tag" to if (isVert) 0.019f else 0.030f,
            "body" to if (isVert) 0.023f else 0.035f
        )

        for (ov in active) {
            val baseRatio = roleBaseRatio[ov.role] ?: 0.028f
            val textPx = max(18f, height * baseRatio * (ov.fontSizePct / 100f))
            val tf = resolveTypeface(context, ov.fontId, ov.bold || ov.role == "title")

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = tf
                textSize = textPx
                color = ov.colorHex.toInt()
                textAlign = Paint.Align.CENTER
                if (ov.bgStyle == "shadow") {
                    setShadowLayer(textPx * 0.16f, 0f, textPx * 0.06f, Color.argb(215, 0, 0, 0))
                }
            }

            val lines = ov.text.replace("\r\n", "\n").split("\n")
            val lineHeight = textPx * 1.28f
            val totalH = lineHeight * lines.size
            val cx = width * (ov.posXPct.coerceIn(5f, 95f) / 100f)
            val cy = height * (ov.posYPct.coerceIn(5f, 95f) / 100f)

            // Measure widest line for pill background
            var maxLineW = 0f
            for (ln in lines) {
                maxLineW = max(maxLineW, textPaint.measureText(ln))
            }

            if (ov.bgStyle == "pill_dark" || ov.bgStyle == "pill_light") {
                val padX = textPx * 0.55f
                val padY = textPx * 0.30f
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (ov.bgStyle == "pill_dark") Color.argb(155, 0, 0, 0) else Color.argb(215, 255, 255, 255)
                }
                val rect = RectF(
                    cx - maxLineW / 2f - padX,
                    cy - totalH / 2f - padY,
                    cx + maxLineW / 2f + padX,
                    cy + totalH / 2f + padY
                )
                canvas.drawRoundRect(rect, textPx * 0.32f, textPx * 0.32f, bgPaint)
            }

            val startY = cy - totalH / 2f + textPx * 0.92f
            lines.forEachIndexed { idx, line ->
                val y = startY + idx * lineHeight
                if (ov.bgStyle == "outline") {
                    val strokePaint = Paint(textPaint).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = max(3f, textPx * 0.09f)
                        color = Color.BLACK
                    }
                    canvas.drawText(line, cx, y, strokePaint)
                }
                canvas.drawText(line, cx, y, textPaint)
            }
        }
        return bmp
    }
}
