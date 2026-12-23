package com.travelaieditor.nativeapp.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextureOverlay
import com.google.common.collect.ImmutableList
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.travelaieditor.nativeapp.model.StudioCatalogs
import com.travelaieditor.nativeapp.model.SubtitleMode
import com.travelaieditor.nativeapp.model.TextOverlayLayer
import com.travelaieditor.nativeapp.model.TimelineDoc
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hardware-Accelerated Standalone Export Engine powered by AndroidX Media3 Transformer.
 * Runs 100% on-device using standard Android MediaCodec (works on OPPO Find X8 & any flagship Android phone)
 * and saves the finished MP4 directly into Android Gallery (Movies/TravelAIStudio/).
 */
@UnstableApi
object VideoExporter {

    fun estimateBitrateMbps(is4K: Boolean, quality: Int, fps: Int): Int {
        val q = ((quality.coerceIn(30, 100) - 30) / 70f)
        val base = if (is4K) (16f + q * 28f) else (6f + q * 14f)
        val fpsMul = if (fps >= 60) 1.20f else 1.0f
        val cap = if (is4K) 48 else 24
        return (base * fpsMul).toInt().coerceIn(5, cap)
    }

    fun exportToGallery(
        context: Context,
        doc: TimelineDoc,
        is4K: Boolean,
        cleanNoText: Boolean = false,
        safeMode: Boolean = false,
        onProgress: (Float, String) -> Unit,
        onSuccess: (Uri, String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (doc.clips.isEmpty()) {
            onError("時間軸尚無鏡頭，請先點「啟動 AI 剪輯大腦」或加入鏡頭")
            return
        }

        val outW = if (is4K) doc.aspectRatio.width4k else doc.aspectRatio.width1080
        val outH = if (is4K) doc.aspectRatio.height4k else doc.aspectRatio.height1080
        val lutPreset = StudioCatalogs.lutById(doc.lutId)

        val videoEffects = mutableListOf<Effect>()
        // 1. Center-fill crop to exact 9:16 or 16:9 target resolution
        videoEffects.add(
            Presentation.createForWidthAndHeight(
                outW,
                outH,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
        )
        // 2. Burn-in Reels multi-layer text overlays + optional opening title (skipped if cleanNoText)
        val effectiveOverlays = if (cleanNoText) emptyList() else buildList {
            addAll(doc.overlays)
            if (doc.subtitleMode != SubtitleMode.OFF && doc.openingTitle.isNotBlank()) {
                add(
                    TextOverlayLayer(
                        role = "title",
                        text = doc.openingTitle,
                        fontId = doc.mainFontId,
                        fontSizePct = 105f * doc.subtitleScale,
                        colorHex = 0xFFFFFFFF,
                        bgStyle = "shadow",
                        posXPct = 50f,
                        posYPct = 14f,
                        bold = true
                    )
                )
            }
        }
        val overlayBmp = TextOverlayRenderer.renderOverlaysBitmap(context, effectiveOverlays, outW, outH)
        val globalOverlayEffect = overlayBmp?.let {
            OverlayEffect(ImmutableList.of<TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(it)))
        }

        val hasMusic = doc.musicPlan.musicItem != null
        val targetAspect = outW.toFloat() / outH.toFloat()

        val videoItems = doc.clips.mapIndexed { idx, clip ->
            val startMs = (clip.inSec * 1000f).toLong().coerceAtLeast(0L)
            val endMs = (clip.outSec * 1000f).toLong().coerceAtLeast(startMs + 400L)
            val mediaItem = MediaItem.Builder()
                .setUri(clip.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(endMs)
                        .build()
                )
                .build()

            val perClipVideoEffects = mutableListOf<Effect>()
            val perClipAudio = mutableListOf<AudioProcessor>()

            // Synchronized Video + Audio Speed / Speed Ramp (prevents MediaMuxer timestamp divergence!)
            val effectiveRamp = if (safeMode) "none"
                else if (clip.speedRamp != "none") clip.speedRamp
                else if (doc.speedRampEnabled && (clip.transitionIn.contains("whip") || clip.transitionIn.contains("zoom"))) "whip_in_out"
                else "none"

            if (!safeMode && effectiveRamp != "none" && clip.rawDurationSec >= 1.8f) {
                val pair = Effects.createExperimentalSpeedChangingEffect(
                    buildSpeedRampProvider(effectiveRamp, clip.rawDurationSec, clip.speed)
                )
                perClipAudio.add(pair.first)
                perClipVideoEffects.add(pair.second)
            } else if (!safeMode && kotlin.math.abs(clip.speed - 1.0f) > 0.02f) {
                val constProvider = object : SpeedProvider {
                    override fun getSpeed(timeUs: Long): Float = clip.speed.coerceIn(0.5f, 2.0f)
                    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                }
                val pair = Effects.createExperimentalSpeedChangingEffect(constProvider)
                perClipAudio.add(pair.first)
                perClipVideoEffects.add(pair.second)
            }
            perClipVideoEffects.addAll(videoEffects)

            // Per-clip Exposure / Contrast / Warmth + Global 20-LUT GPU Shader
            if (doc.lutIntensity > 0.02f ||
                kotlin.math.abs(clip.exposure) > 0.01f ||
                kotlin.math.abs(clip.contrast) > 0.01f ||
                kotlin.math.abs(clip.warmth) > 0.01f
            ) {
                perClipVideoEffects.add(
                    LutGlEffect(
                        lutIndex = lutPreset.shaderIdx,
                        intensity = doc.lutIntensity,
                        exposure = clip.exposure,
                        contrast = clip.contrast,
                        warmth = clip.warmth
                    )
                )
            }

            // Real Ken Burns slow push-in + TRUE Dual-Frame GPU Transition Shader!
            val transIn = if (idx == 0) doc.introTransition else clip.transitionIn
            val transOut = if (idx == doc.clips.lastIndex) doc.outroTransition else "hard_cut"
            val prevTailBmp = if (idx > 0 && CinematicMotionTransitionGlEffect.isDualBlendTransition(transIn)) {
                extractTailFrameForBlend(context, doc.clips[idx - 1], targetAspect)
            } else null

            if (doc.kenBurnsEnabled || clip.cropZoom > 1.01f || transIn != "hard_cut" || transOut != "hard_cut") {
                perClipVideoEffects.add(
                    CinematicMotionTransitionGlEffect(
                        clipDurationSec = clip.playDurationSec,
                        transitionInId = transIn,
                        transitionOutId = transOut,
                        kenBurnsEnabled = doc.kenBurnsEnabled,
                        prevTailBitmap = prevTailBmp,
                        baseZoom = clip.cropZoom,
                        panX = clip.cropPanX,
                        panY = clip.cropPanY
                    )
                )
            }

            if (globalOverlayEffect != null) {
                perClipVideoEffects.add(globalOverlayEffect)
            }

            if (!cleanNoText && doc.subtitleMode == SubtitleMode.FULL && clip.subtitleText.isNotBlank()) {
                val subLayer = TextOverlayLayer(
                    role = "body",
                    text = clip.subtitleText,
                    fontId = doc.mainFontId,
                    fontSizePct = 95f * doc.subtitleScale,
                    colorHex = 0xFFFFFFFF,
                    bgStyle = "pill_dark",
                    posXPct = 50f,
                    posYPct = doc.subtitlePosYPct,
                    bold = false
                )
                val subBmp = TextOverlayRenderer.renderOverlaysBitmap(context, listOf(subLayer), outW, outH)
                if (subBmp != null) {
                    perClipVideoEffects.add(OverlayEffect(ImmutableList.of<TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(subBmp))))
                }
            }

            val keepAudio = !doc.muteAllOriginalAudio && clip.keepOriginalAudio
            if (keepAudio) {
                val voiceBoost = if (clip.hasSpeech) 1.35f else 1.0f
                val duckFactor = if (hasMusic && doc.musicPlan.duckingEnabled && !clip.hasSpeech) 0.55f else 1.0f
                val audioFadeIn = if (doc.jCutEnabled) 0.35f else 0.10f
                val audioFadeOut = if (doc.jCutEnabled) 0.42f else 0.10f
                perClipAudio.add(
                    EnvelopeAudioProcessor(
                        gain = (clip.originalAudioGain * duckFactor * voiceBoost).coerceIn(0.05f, 1.35f),
                        fadeInSec = audioFadeIn,
                        fadeOutSec = audioFadeOut,
                        totalDurationSec = clip.playDurationSec
                    )
                )
            }

            EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(if (keepAudio) perClipAudio else emptyList(), perClipVideoEffects))
                .setRemoveAudio(!keepAudio)
                .build()
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence(videoItems))

        // Optional Background Music Track with REAL Volume Gain + Fade-In + Fade-Out Envelope!
        val music = doc.musicPlan.musicItem
        if (music != null) {
            val mStartMs = (doc.musicPlan.startOffsetSec * 1000f).toLong().coerceAtLeast(0L)
            val totalVideoMs = (doc.totalPlaySec * 1000f).toLong().coerceAtLeast(2000L)
            val mEndMs = minOf((music.durationSec * 1000f).toLong(), mStartMs + totalVideoMs)
            if (mEndMs > mStartMs + 500L) {
                val musicSpanSec = (mEndMs - mStartMs) / 1000f
                val musicMediaItem = MediaItem.Builder()
                    .setUri(music.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(mStartMs)
                            .setEndPositionMs(mEndMs)
                            .build()
                    )
                    .build()
                val musicEnv = EnvelopeAudioProcessor(
                    gain = doc.musicPlan.musicGain,
                    fadeInSec = doc.musicPlan.fadeInSec,
                    fadeOutSec = doc.musicPlan.fadeOutSec,
                    totalDurationSec = musicSpanSec
                )
                val editedMusic = EditedMediaItem.Builder(musicMediaItem)
                    .setEffects(Effects(listOf(musicEnv), emptyList()))
                    .setRemoveVideo(true)
                    .build()
                sequences.add(EditedMediaItemSequence(listOf(editedMusic)))
            }
        }

        val composition = Composition.Builder(sequences)
            .setTransmuxAudio(false)
            .setTransmuxVideo(false)
            .build()
        val tempFile = File(context.cacheDir, "travel_ai_export_${System.currentTimeMillis()}.mp4")
        if (tempFile.exists()) tempFile.delete()

        val mainHandler = Handler(Looper.getMainLooper())
        val progressHolder = ProgressHolder()
        var finished = false

        val targetMbps = if (safeMode) (if (is4K) 24 else 12) else estimateBitrateMbps(is4K, doc.exportBitrateQuality, doc.exportFps)
        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(targetMbps * 1_000_000)
                    .build()
            )
            .setEnableFallback(true)
            .build()

        val transformer = Transformer.Builder(context)
            .setEncoderFactory(encoderFactory)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    try {
                        val suffix = if (cleanNoText) "${doc.projectName}_無字純淨版" else doc.projectName
                        val saved = saveToGallery(context, tempFile, suffix, is4K)
                        tempFile.delete()
                        if (saved != null) {
                            onProgress(1f, "匯出完成！已存入相簿 Movies/TravelAIStudio")
                            onSuccess(saved.first, saved.second)
                        } else {
                            onError("寫入系統相簿失敗，請確認儲存權限")
                        }
                    } catch (e: Exception) {
                        onError("儲存成片失敗：${e.message}")
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    finished = true
                    tempFile.delete()
                    // Automatic 1-shot Safe Compatibility Retry if Muxer/Encoder fails!
                    if (!safeMode) {
                        onProgress(0.05f, "正在切換高相容硬體模式自動重試...")
                        mainHandler.post {
                            exportToGallery(
                                context = context,
                                doc = doc,
                                is4K = is4K,
                                cleanNoText = cleanNoText,
                                safeMode = true,
                                onProgress = onProgress,
                                onSuccess = onSuccess,
                                onError = onError
                            )
                        }
                        return
                    }
                    val detail = listOfNotNull(exportException.message, exportException.cause?.message)
                        .distinct()
                        .joinToString(" / ")
                    onError("硬體算圖失敗：$detail")
                }
            })
            .build()

        onProgress(0.02f, "啟動手機硬體加速算圖（${if (is4K) "4K" else "1080p"}）...")
        transformer.start(composition, tempFile.absolutePath)

        // Poll Media3 Transformer progress smoothly every 250ms
        val poller = object : Runnable {
            override fun run() {
                if (finished) return
                val state = transformer.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val pct = (progressHolder.progress / 100f).coerceIn(0.03f, 0.98f)
                    onProgress(pct, "手機硬體加速算圖中... ${progressHolder.progress}%")
                }
                mainHandler.postDelayed(this, 250L)
            }
        }
        mainHandler.postDelayed(poller, 250L)
    }

    private fun saveToGallery(
        context: Context,
        mp4File: File,
        projectName: String,
        is4K: Boolean
    ): Pair<Uri, String>? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeName = projectName.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff_-]"), "_").take(24)
        val fileName = "${safeName}_${if (is4K) "4K" else "1080p"}_$stamp.mp4"

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/TravelAIStudio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            FileInputStream(mp4File).use { input ->
                input.copyTo(out)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri to fileName
    }

    /**
     * Auto Cover Frame Picker: saves crisp 9:16 Reels Cover & 3:4 IG Grid Cover
     * from the highest-scoring hero clip directly to Android Gallery (Pictures/TravelAIStudio/).
     */
    fun generateBestCoversToGallery(
        context: Context,
        doc: TimelineDoc,
        selects: List<com.travelaieditor.nativeapp.model.SelectClip>
    ): String {
        val hero = selects.filter { !it.excluded }.maxByOrNull {
            (if (it.mustInclude) 2f else 0f) + it.qualityScore
        } ?: throw IllegalStateException("尚無可用素材以產生封面")

        val mmr = android.media.MediaMetadataRetriever()
        val rawFrame = try {
            mmr.setDataSource(context, hero.uri)
            val sampleUs = (((hero.inSec + hero.outSec) * 0.5f) * 1_000_000f).toLong()
            mmr.getFrameAtTime(sampleUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        } ?: hero.thumbnail ?: throw IllegalStateException("無法擷取封面影格")

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val specs = listOf("9x16" to Pair(1080, 1920), "3x4" to Pair(1080, 1440))
        for ((tag, dims) in specs) {
            val (tw, th) = dims
            val cropped = centerCropBitmap(rawFrame, tw, th)
            val fname = "TravelCover_${tag}_$stamp.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fname)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/TravelAIStudio")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
            }
            if (cropped != rawFrame) cropped.recycle()
        }
        return hero.displayName
    }

    private fun centerCropBitmap(src: android.graphics.Bitmap, dstW: Int, dstH: Int): android.graphics.Bitmap {
        val srcRatio = src.width.toFloat() / src.height.toFloat()
        val dstRatio = dstW.toFloat() / dstH.toFloat()
        val cropW: Int
        val cropH: Int
        if (srcRatio > dstRatio) {
            cropH = src.height
            cropW = (src.height * dstRatio).toInt().coerceAtMost(src.width)
        } else {
            cropW = src.width
            cropH = (src.width / dstRatio).toInt().coerceAtMost(src.height)
        }
        val x = ((src.width - cropW) / 2).coerceAtLeast(0)
        val y = ((src.height - cropH) / 2).coerceAtLeast(0)
        val sub = android.graphics.Bitmap.createBitmap(src, x, y, cropW, cropH)
        val scaled = android.graphics.Bitmap.createScaledBitmap(sub, dstW, dstH, true)
        if (sub != src && sub != scaled) sub.recycle()
        return scaled
    }

    private fun extractTailFrameForBlend(
        context: Context,
        prevClip: com.travelaieditor.nativeapp.model.TimelineClip,
        targetAspect: Float
    ): android.graphics.Bitmap? {
        return try {
            val mmr = android.media.MediaMetadataRetriever()
            mmr.setDataSource(context, prevClip.uri)
            val tailUs = ((prevClip.outSec - 0.08f).coerceAtLeast(prevClip.inSec) * 1_000_000L).toLong()
            val raw = mmr.getFrameAtTime(tailUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            mmr.release()
            if (raw == null) return null
            val outW = if (targetAspect < 1f) 540 else 960
            val outH = (outW / targetAspect).toInt().coerceAtLeast(320)
            val cropped = centerCropBitmap(raw, outW, outH)
            if (cropped != raw) raw.recycle()
            cropped
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Real Media3 SpeedProvider for hardware-accelerated Speed Ramping:
     * - whip_in_out: 2.0x fast entry (0.35s) -> baseSpeed middle -> 2.0x fast exit (0.35s)
     * - hero_slowmo: 1.5x entry (0.40s) -> 0.65x cinematic hero slow-mo -> 1.5x exit (0.40s)
     */
    private fun buildSpeedRampProvider(mode: String, rawDurSec: Float, baseSpeed: Float): SpeedProvider {
        val totalUs = (rawDurSec * 1_000_000f).toLong().coerceAtLeast(1_500_000L)
        val edgeUs = if (mode == "hero_slowmo") 400_000L else 350_000L
        val t1 = edgeUs.coerceAtMost(totalUs / 3)
        val t2 = (totalUs - t1).coerceAtLeast(t1 + 300_000L)

        val edgeSpd = if (mode == "hero_slowmo") 1.5f else 2.0f
        val midSpd = if (mode == "hero_slowmo") 0.65f else baseSpeed.coerceIn(0.5f, 1.5f)

        return object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float = when {
                timeUs < t1 -> edgeSpd
                timeUs < t2 -> midSpd
                else -> edgeSpd
            }

            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = when {
                timeUs < t1 -> t1
                timeUs < t2 -> t2
                else -> C.TIME_UNSET
            }
        }
    }
}
