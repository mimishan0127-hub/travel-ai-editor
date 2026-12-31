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
    private val typefaceCache = java.util.concurrent.ConcurrentHashMap<String, Typeface>()

    fun resolveTypeface(context: Context, fontId: String, bold: Boolean, weight: Int = if (bold) 700 else 400, italic: Boolean = false): Typeface {
        val safeW = weight.coerceIn(200, 900)
        val key = "$fontId|$safeW|$italic"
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
        val finalTf = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            Typeface.create(base, safeW, italic)
        } else {
            val style = when {
                safeW >= 600 && italic -> Typeface.BOLD_ITALIC
                safeW >= 600 -> Typeface.BOLD
                italic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            Typeface.create(base, style)
        }
        typefaceCache[key] = finalTf
        return finalTf
    }

    private fun configureRichTextPaint(paint: Paint, ov: TextOverlayLayer, textPx: Float, alpha: Float, cx: Float, cy: Float) {
        val alphaInt = (alpha * 255f).toInt().coerceIn(0, 255)
        paint.textSize = textPx
        paint.color = ov.colorHex.toInt()
        paint.alpha = alphaInt
        paint.textAlign = Paint.Align.CENTER
        paint.letterSpacing = ov.letterSpacingEm.coerceIn(0f, 0.35f)
        // v11.0 True Thin / Medium / Bold / ExtraBold visual weight synthesis for single-weight .ttf fonts!
        when {
            ov.fontWeight >= 850 -> {
                paint.isFakeBoldText = true
                paint.style = Paint.Style.FILL_AND_STROKE
                paint.strokeWidth = max(1.6f, textPx * 0.045f)
            }
            ov.fontWeight >= 650 -> {
                paint.isFakeBoldText = true
                paint.style = Paint.Style.FILL_AND_STROKE
                paint.strokeWidth = max(0.9f, textPx * 0.022f)
            }
            ov.fontWeight >= 500 -> {
                paint.isFakeBoldText = false
                paint.style = Paint.Style.FILL_AND_STROKE
                paint.strokeWidth = max(0.5f, textPx * 0.010f)
            }
            else -> {
                paint.isFakeBoldText = false
                paint.style = Paint.Style.FILL
                paint.strokeWidth = 0f
            }
        }
        when (ov.bgStyle) {
            "shadow" -> paint.setShadowLayer(textPx * 0.16f, 0f, textPx * 0.06f, Color.argb((215 * alpha).toInt(), 0, 0, 0))
            "neon_glow" -> {
                val baseC = ov.colorHex.toInt()
                val glowA = (Color.alpha(baseC) * alpha).toInt().coerceIn(0, 255)
                paint.setShadowLayer(textPx * 0.28f, 0f, 0f, Color.argb(glowA, Color.red(baseC), Color.green(baseC), Color.blue(baseC)))
            }
            "gold_gradient" -> {
                paint.shader = android.graphics.LinearGradient(
                    cx - textPx * 3f, cy - textPx, cx + textPx * 3f, cy + textPx,
                    intArrayOf(0xFFFFF3C4.toInt(), 0xFFF5B942.toInt(), 0xFFD97706.toInt()),
                    null,
                    android.graphics.Shader.TileMode.CLAMP
                )
                paint.setShadowLayer(textPx * 0.14f, 0f, textPx * 0.05f, Color.argb((190 * alpha).toInt(), 0, 0, 0))
            }
        }
    }

    fun renderOverlaysBitmap(
        context: Context,
        overlays: List<TextOverlayLayer>,
        width: Int,
        height: Int
    ): Bitmap? {
        if (width <= 0 || height <= 0) return null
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
            val tf = resolveTypeface(context, ov.fontId, ov.bold || ov.role == "title", ov.fontWeight, ov.italic)
            val cx = width * (ov.posXPct.coerceIn(5f, 95f) / 100f)
            val cy = height * (ov.posYPct.coerceIn(5f, 95f) / 100f)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = tf
            }
            configureRichTextPaint(textPaint, ov, textPx, 1f, cx, cy)

            val lines = ov.text.replace("\r\n", "\n").split("\n")
            val lineHeight = textPx * 1.28f
            val totalH = lineHeight * lines.size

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

    /**
     * Renders timed + animated text overlays for a specific global timestamp (in seconds)
     * into a reusable Bitmap (zero GC churn during hardware export!).
     * Supports: fade | slide_up | slide_left | zoom_in | typewriter | none.
     */
    fun renderAnimatedOverlaysInto(
        context: Context,
        overlays: List<TextOverlayLayer>,
        globalTimeSec: Float,
        totalVideoSec: Float,
        targetBmp: Bitmap
    ): Boolean {
        if (!targetBmp.isMutable || targetBmp.isRecycled || targetBmp.width <= 0 || targetBmp.height <= 0) return false
        val width = targetBmp.width
        val height = targetBmp.height
        val canvas = Canvas(targetBmp)
        canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        val isVert = height >= width
        val roleBaseRatio = mapOf(
            "title" to if (isVert) 0.042f else 0.064f,
            "subtitle" to if (isVert) 0.024f else 0.038f,
            "tag" to if (isVert) 0.019f else 0.030f,
            "body" to if (isVert) 0.023f else 0.035f
        )

        var drewAny = false
        for (ov in overlays) {
            if (!ov.enabled || ov.text.isBlank()) continue
            val startS = ov.startSec.coerceAtLeast(0f)
            val endS = if (ov.durationSec > 0.05f) startS + ov.durationSec else totalVideoSec + 1f
            if (globalTimeSec < startS || globalTimeSec > endS) continue

            val transDur = kotlin.math.min(0.55f, ((endS - startS) * 0.30f).coerceAtLeast(0.15f))
            val inP = if (ov.transitionStyle == "none") 1f else ((globalTimeSec - startS) / transDur).coerceIn(0f, 1f)
            val outP = if (ov.transitionStyle == "none" || ov.durationSec <= 0.05f) 1f else ((endS - globalTimeSec) / transDur).coerceIn(0f, 1f)
            val easeIn = 1f - (1f - inP) * (1f - inP) * (1f - inP)
            val easeOut = 1f - (1f - outP) * (1f - outP)

            var alpha = (easeIn * easeOut).coerceIn(0f, 1f)
            var dx = 0f
            var dy = 0f
            var scale = 1f
            var displayText = ov.text

            when (ov.transitionStyle) {
                "none" -> { alpha = 1f }
                "fade" -> { /* pure alpha */ }
                "slide_up" -> { dy = (1f - easeIn) * (height * 0.045f) - (1f - easeOut) * (height * 0.025f) }
                "slide_left" -> { dx = (1f - easeIn) * (width * 0.07f) - (1f - easeOut) * (width * 0.04f) }
                "zoom_in" -> { scale = 0.78f + 0.22f * easeIn }
                "typewriter" -> {
                    // v20.0 Unicode CodePoint slicing so travel emojis (✈️ 🇯🇵 🍜) never break into 
                    val totalCp = ov.text.codePointCount(0, ov.text.length)
                    val typeDur = kotlin.math.min(1.2f, (endS - startS) * 0.45f).coerceAtLeast(0.3f)
                    val tp = ((globalTimeSec - startS) / typeDur).coerceIn(0f, 1f)
                    val visCp = max(1, (totalCp * tp).toInt().coerceAtMost(totalCp))
                    val endIdx = ov.text.offsetByCodePoints(0, visCp)
                    displayText = ov.text.substring(0, endIdx)
                    alpha = easeOut
                }
            }
            if (alpha <= 0.02f || displayText.isBlank()) continue
            drewAny = true

            val baseRatio = roleBaseRatio[ov.role] ?: 0.028f
            val textPx = max(18f, height * baseRatio * (ov.fontSizePct / 100f))
            val tf = resolveTypeface(context, ov.fontId, ov.bold || ov.role == "title", ov.fontWeight, ov.italic)
            val alphaInt = (alpha * 255f).toInt().coerceIn(0, 255)
            val cx = width * (ov.posXPct.coerceIn(5f, 95f) / 100f) + dx
            val cy = height * (ov.posYPct.coerceIn(5f, 95f) / 100f) + dy
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = tf
            }
            configureRichTextPaint(textPaint, ov, textPx, alpha, cx, cy)

            val lines = displayText.replace("\r\n", "\n").split("\n")
            val lineHeight = textPx * 1.28f
            val totalH = lineHeight * lines.size

            var maxLineW = 0f
            for (ln in lines) maxLineW = max(maxLineW, textPaint.measureText(ln))

            canvas.save()
            if (kotlin.math.abs(scale - 1f) > 0.005f) {
                canvas.scale(scale, scale, cx, cy)
            }
            if (ov.bgStyle == "pill_dark" || ov.bgStyle == "pill_light") {
                val padX = textPx * 0.55f
                val padY = textPx * 0.30f
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (ov.bgStyle == "pill_dark") {
                        Color.argb((155 * alpha).toInt(), 0, 0, 0)
                    } else {
                        Color.argb((215 * alpha).toInt(), 255, 255, 255)
                    }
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
                        color = Color.argb(alphaInt, 0, 0, 0)
                    }
                    canvas.drawText(line, cx, y, strokePaint)
                }
                canvas.drawText(line, cx, y, textPaint)
            }
            canvas.restore()
        }
        return drewAny
    }
}
