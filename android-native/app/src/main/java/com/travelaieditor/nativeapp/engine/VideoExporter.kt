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
import androidx.media3.effect.FrameDropEffect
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
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import com.travelaieditor.nativeapp.model.VideoCodecMode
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

    @Volatile
    private var activeTransformer: Transformer? = null

    @Volatile
    private var cancelRequested: Boolean = false

    fun cancelActiveExport() {
        cancelRequested = true
        try {
            activeTransformer?.cancel()
        } catch (_: Exception) {}
        activeTransformer = null
    }

    fun estimateBitrateMbps(is4K: Boolean, quality: Int, fps: Int): Int {
        val q = ((quality.coerceIn(30, 100) - 30) / 70f)
        val base = if (is4K) (16f + q * 74f) else (6f + q * 38f)
        val fpsMul = if (fps >= 60) 1.15f else 1.0f
        val cap = if (is4K) 100 else 50
        return (base * fpsMul).toInt().coerceIn(6, cap)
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
        if (!safeMode) cancelRequested = false

        // Pre-export free storage space check (prevents mid-export disk-full crashes on 10m 4K films!)
        val estMbpsPre = estimateBitrateMbps(is4K, doc.exportBitrateQuality, doc.exportFps)
        val estBytes = ((estMbpsPre.toDouble() / 8.0) * doc.totalPlaySec.coerceAtLeast(2f) * 1_048_576.0).toLong()
        try {
            val stat = android.os.StatFs(context.cacheDir.absolutePath)
            val availBytes = stat.availableBytes
            if (availBytes < estBytes * 1.45) {
                val needMb = ((estBytes * 1.5) / 1_048_576L).toInt().coerceAtLeast(50)
                val haveMb = (availBytes / 1_048_576L).toInt()
                onError("手機可用儲存空間不足（約需 ${needMb}MB，剩餘 ${haveMb}MB），請清理空間或調低位元率")
                return
            }
        } catch (_: Exception) {}

        val outW = if (is4K) doc.aspectRatio.width4k else doc.aspectRatio.width1080
        val outH = if (is4K) doc.aspectRatio.height4k else doc.aspectRatio.height1080
        val lutPreset = StudioCatalogs.lutById(doc.lutId)

        val videoEffects = mutableListOf<Effect>()
        // 0. Enforce 30fps Cinema Frame Rate when requested (prevents 60fps source bloat when 30fps selected)
        if (!safeMode && doc.exportFps == 30) {
            videoEffects.add(FrameDropEffect.createDefaultFrameDropEffect(30f))
        }
        // 1. Center-fill crop to exact 9:16 or 16:9 target resolution
        videoEffects.add(
            Presentation.createForWidthAndHeight(
                outW,
                outH,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
        )
        // 2. Burn-in Reels multi-layer text overlays + optional opening title (v13.0 Face/Pose-Aware Safe Title Zone!)
        val firstClipHighHead = doc.clips.firstOrNull()?.let { it.isTruePersonShot() && it.subjectTopY in 0.01f..0.27f } == true
        val safeOpeningTitleY = if (firstClipHighHead) 78f else 14f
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
                        posYPct = safeOpeningTitleY,
                        bold = true
                    )
                )
            }
        }
        val hasTimedOrAnimatedOverlay = effectiveOverlays.any {
            it.enabled && it.text.isNotBlank() && (it.durationSec > 0.05f || it.startSec > 0.05f || it.transitionStyle != "none")
        }
        val overlayBmp = if (!hasTimedOrAnimatedOverlay) {
            TextOverlayRenderer.renderOverlaysBitmap(context, effectiveOverlays, outW, outH)
        } else null
        val globalOverlayEffect = overlayBmp?.let {
            OverlayEffect(ImmutableList.of<TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(it)))
        }

        val hasMusic = doc.musicPlan.segments.isNotEmpty() || doc.musicPlan.musicItem != null
        val targetAspect = outW.toFloat() / outH.toFloat()
        // v16.7 Single Source of Truth for Effective Export Duration (syncs SpeedRamp, speed>2x, and safeMode across video/BGM/ducking/overlays!)
        val effClipDursSec = FloatArray(doc.clips.size) { i ->
            effectiveExportDurationSec(doc.clips[i], doc, safeMode)
        }
        val clipStartOffsetsSec = FloatArray(doc.clips.size).also { arr ->
            var acc = 0f
            effClipDursSec.forEachIndexed { i, d ->
                arr[i] = acc
                acc += d
            }
        }
        val totalFilmSec = effClipDursSec.sum().coerceAtLeast(1f)
        // SINGLE shared reusable work canvas across ALL clips (prevents 800MB+ OOM on 4K 25-clip exports!)
        var sharedAnimWorkBmp: android.graphics.Bitmap? = null
        val ownedBitmaps = mutableListOf<android.graphics.Bitmap>()
        val tempCardFiles = mutableListOf<File>()
        fun releaseOwnedExportAssets() {
            overlayBmp?.let { if (!it.isRecycled) runCatching { it.recycle() } }
            sharedAnimWorkBmp?.let { if (!it.isRecycled) runCatching { it.recycle() } }
            sharedAnimWorkBmp = null
            ownedBitmaps.forEach { b -> if (!b.isRecycled) runCatching { b.recycle() } }
            ownedBitmaps.clear()
            tempCardFiles.forEach { f -> runCatching { f.delete() } }
            tempCardFiles.clear()
        }
        fun obtainSharedAnimBmp(): android.graphics.Bitmap {
            val cur = sharedAnimWorkBmp
            if (cur != null && !cur.isRecycled) return cur
            val created = android.graphics.Bitmap.createBitmap(outW, outH, android.graphics.Bitmap.Config.ARGB_8888)
            sharedAnimWorkBmp = created
            return created
        }

        val videoItems = doc.clips.mapIndexed { idx, clip ->
            val isStaticCard = clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.SOLID_COLOR ||
                clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.GRADIENT
            val isCustomImage = clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.CUSTOM_MEDIA &&
                (context.contentResolver.getType(clip.uri)?.startsWith("image/") == true)

            val mediaItem = if (isStaticCard) {
                val cardFile = renderSolidOrGradientCardPng(context, clip, doc, outW, outH, cleanNoText)
                tempCardFiles.add(cardFile)
                MediaItem.Builder().setUri(Uri.fromFile(cardFile)).build()
            } else if (isCustomImage) {
                MediaItem.Builder().setUri(clip.uri).build()
            } else {
                val startMs = (clip.inSec * 1000f).toLong().coerceAtLeast(0L)
                val endMs = (clip.outSec * 1000f).toLong().coerceAtLeast(startMs + 400L)
                MediaItem.Builder()
                    .setUri(clip.uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(startMs)
                            .setEndPositionMs(endMs)
                            .build()
                    )
                    .build()
            }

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

            // Per-clip Exposure / Contrast / Warmth + Auto Cross-Clip Color Match + Global 20-LUT GPU Shader
            val autoExpNudge = if (doc.autoColorMatchEnabled) {
                when (clip.lightingMood) {
                    com.travelaieditor.nativeapp.model.LightingMood.NIGHT -> 0.05f
                    com.travelaieditor.nativeapp.model.LightingMood.INDOOR_WARM -> 0.03f
                    else -> 0f
                }
            } else 0f
            val autoWarmNudge = if (doc.autoColorMatchEnabled) {
                when (clip.lightingMood) {
                    com.travelaieditor.nativeapp.model.LightingMood.INDOOR_WARM -> -0.06f
                    com.travelaieditor.nativeapp.model.LightingMood.NIGHT -> -0.03f
                    else -> 0f
                }
            } else 0f
            val backlitFill = if (clip.isBacklitDarkSubject) 0.05f else 0f
            val effExposure = (clip.exposure + autoExpNudge + backlitFill).coerceIn(-0.45f, 0.45f)
            val effWarmth = (clip.warmth + autoWarmNudge).coerceIn(-0.45f, 0.45f)
            val effLutIntensity = if (clip.isHdr10Bit) (doc.lutIntensity * 0.85f) else doc.lutIntensity

            if (!isStaticCard && (effLutIntensity > 0.02f ||
                kotlin.math.abs(effExposure) > 0.01f ||
                kotlin.math.abs(clip.contrast) > 0.01f ||
                kotlin.math.abs(effWarmth) > 0.01f)
            ) {
                perClipVideoEffects.add(
                    LutGlEffect(
                        lutIndex = lutPreset.shaderIdx,
                        intensity = effLutIntensity,
                        exposure = effExposure,
                        contrast = clip.contrast,
                        warmth = effWarmth
                    )
                )
            }

            // Real Ken Burns slow push-in + TRUE Dual-Frame GPU Transition Shader + Cinema Bookends!
            val rawTransIn = if (idx == 0) doc.introTransition else clip.transitionIn
            val rawTransOut = if (idx == doc.clips.lastIndex) doc.outroTransition else "hard_cut"
            val transIn = if (idx == 0 && doc.cinemaBookendsEnabled && rawTransIn == "hard_cut") "fade_black" else rawTransIn
            val transOut = if (idx == doc.clips.lastIndex && doc.cinemaBookendsEnabled && rawTransOut == "hard_cut") "fade_black" else rawTransOut
            val prevTailBmp = if (idx > 0 && CinematicMotionTransitionGlEffect.isDualBlendTransition(transIn)) {
                extractTailFrameForBlend(context, doc.clips[idx - 1], targetAspect)
            } else null

            if (doc.kenBurnsEnabled || clip.cropZoom > 1.01f || kotlin.math.abs(clip.cropPanX) > 0.01f || kotlin.math.abs(clip.cropPanEndX) > 0.01f || transIn != "hard_cut" || transOut != "hard_cut") {
                val inDur = if (idx == 0) doc.introTransitionDurSec else clip.transitionDurSec
                val outDur = if (idx == doc.clips.lastIndex) doc.outroTransitionDurSec else 0.60f
                // v11.0 Full-Screen Anti-Black-Bar Guard: ensure baseZoom always covers panX/panY so 9:16<->16:9 NEVER exposes edge black bars!
                val safePanX = clip.cropPanX.coerceIn(-0.18f, 0.18f)
                val safePanEndX = clip.cropPanEndX.coerceIn(-0.18f, 0.18f)
                val safePanY = clip.cropPanY.coerceIn(-0.18f, 0.18f)
                val maxPan = maxOf(kotlin.math.abs(safePanX), kotlin.math.abs(safePanEndX), kotlin.math.abs(safePanY))
                val safeBaseZoom = maxOf(clip.cropZoom, 1f + maxPan * 2.08f)
                perClipVideoEffects.add(
                    CinematicMotionTransitionGlEffect(
                        clipDurationSec = effClipDursSec[idx],
                        transitionInId = transIn,
                        transitionOutId = transOut,
                        kenBurnsEnabled = doc.kenBurnsEnabled,
                        prevTailBitmap = prevTailBmp?.also { ownedBitmaps.add(it) },
                        baseZoom = safeBaseZoom,
                        panX = safePanX,
                        panEndX = safePanEndX,
                        panY = safePanY,
                        transitionInDurSec = inDur,
                        transitionOutDurSec = outDur
                    )
                )
            }

            if (globalOverlayEffect != null) {
                perClipVideoEffects.add(globalOverlayEffect)
            } else if (hasTimedOrAnimatedOverlay) {
                val clipStartSec = clipStartOffsetsSec[idx]
                val clipEndSec = clipStartSec + effClipDursSec[idx]
                val relevantOverlays = effectiveOverlays.filter { ov ->
                    ov.enabled && ov.text.isNotBlank() && run {
                        val s = ov.startSec.coerceAtLeast(0f)
                        val e = if (ov.durationSec > 0.05f) s + ov.durationSec else totalFilmSec + 1f
                        e >= clipStartSec && s <= clipEndSec
                    }
                }
                if (relevantOverlays.isNotEmpty()) {
                    val animOverlay = object : BitmapOverlay() {
                        private var lastBucket = Int.MIN_VALUE
                        override fun getBitmap(presentationTimeUs: Long): android.graphics.Bitmap {
                            val workBmp = obtainSharedAnimBmp()
                            val globalSec = clipStartSec + (presentationTimeUs / 1_000_000f)
                            // v12.0 Frame-Hash Static-Hold Skip (B6 Fix):
                            // Only quantize at 24fps during active entrance/exit animation windows (~0.6s);
                            // during static hold, cache a single static key so 4K Canvas isn't redrawn 24x/sec!
                            val inAnimWindow = relevantOverlays.any { ov ->
                                if (ov.transitionStyle == "none") false
                                else {
                                    val s = ov.startSec
                                    val e = if (ov.durationSec > 0.05f) s + ov.durationSec else totalFilmSec
                                    (globalSec in (s - 0.05f)..(s + 0.65f)) || (globalSec in (e - 0.65f)..(e + 0.05f))
                                }
                            }
                            val bucket = if (inAnimWindow) {
                                (globalSec * 24f).toInt() + idx * 100_000
                            } else {
                                // v16.7 Clean Bitmask Static Hold Key (eliminates 99_999 bit collision that froze overlays 0..4!)
                                var visBits = 0
                                relevantOverlays.forEachIndexed { oi, ov ->
                                    val s = ov.startSec
                                    val e = if (ov.durationSec > 0.05f) s + ov.durationSec else totalFilmSec
                                    if (globalSec in s..e) visBits = visBits or (1 shl (oi % 16))
                                }
                                -(((idx shl 16) or visBits) + 1)
                            }
                            if (bucket != lastBucket) {
                                lastBucket = bucket
                                TextOverlayRenderer.renderAnimatedOverlaysInto(
                                    context = context,
                                    overlays = relevantOverlays,
                                    globalTimeSec = globalSec,
                                    totalVideoSec = totalFilmSec,
                                    targetBmp = workBmp
                                )
                            }
                            return workBmp
                        }
                    }
                    perClipVideoEffects.add(OverlayEffect(ImmutableList.of<TextureOverlay>(animOverlay)))
                }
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
                    ownedBitmaps.add(subBmp)
                    perClipVideoEffects.add(OverlayEffect(ImmutableList.of<TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(subBmp))))
                }
            }

            val keepAudio = !isStaticCard && !isCustomImage && !doc.muteAllOriginalAudio && clip.keepOriginalAudio
            if (keepAudio) {
                val isTrueVocal = clip.nativeAudioPriority || clip.audioSceneTag == "laughter"
                val voiceBoost = if (isTrueVocal) 1.28f else 1.0f
                val duckFactor = if (hasMusic && doc.musicPlan.duckingEnabled && !isTrueVocal) 0.52f else 1.0f
                val isWindy = doc.windNoiseFilterEnabled && clip.audioSceneTag == "wind_noise"
                val windAtten = if (isWindy) 0.28f else 1.0f
                // Peak Headroom Guard: never boost ultra-quiet 0.08 lufs up to 0.60 (+17.5dB) or slam loud peaks into clipping!
                val lufsGain = clip.lufsNormGain.coerceIn(0.25f, 1.30f)
                val audioFadeIn = if (doc.jCutEnabled) 0.35f else 0.10f
                val audioFadeOut = if (doc.jCutEnabled) 0.42f else 0.10f
                perClipAudio.add(
                    EnvelopeAudioProcessor(
                        gain = (clip.originalAudioGain * duckFactor * voiceBoost * lufsGain * windAtten).coerceIn(0.05f, 1.25f),
                        fadeInSec = audioFadeIn,
                        fadeOutSec = audioFadeOut,
                        totalDurationSec = effClipDursSec[idx],
                        highPassWindFilter = isWindy
                    )
                )
            }

            val builder = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(if (keepAudio) perClipAudio else emptyList(), perClipVideoEffects))
                .setRemoveAudio(!keepAudio)
            if (isStaticCard || isCustomImage) {
                builder
                    .setDurationUs((clip.playDurationSec * 1_000_000L).toLong().coerceAtLeast(500_000L))
                    .setFrameRate(doc.exportFps.coerceIn(24, 60))
            }
            builder.build()
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence(videoItems))

        // Optional Background Music Track (Supports Multi-Segment Chaining for 10m+ films OR single track!)
        val totalVideoMs = (totalFilmSec * 1000f).toLong().coerceAtLeast(2000L)
        // v7.0 Build smooth sidechain ducking windows for speech / laughter clips when original audio is active
        val timelineDuckWindows = mutableListOf<Pair<Float, Float>>()
        if (!doc.muteAllOriginalAudio && doc.musicPlan.duckingEnabled) {
            var tCur = 0f
            doc.clips.forEachIndexed { i, cl ->
                val dur = effClipDursSec[i]
                if (cl.keepOriginalAudio && (cl.nativeAudioPriority || cl.audioSceneTag == "laughter")) {
                    timelineDuckWindows.add(tCur to (tCur + dur))
                }
                tCur += dur
            }
        }

        if (doc.musicPlan.segments.isNotEmpty()) {
            val chainedItems = mutableListOf<EditedMediaItem>()
            var remainingMs = totalVideoMs
            var timelineCursorSec = 0f
            doc.musicPlan.segments.forEachIndexed { sIdx, seg ->
                if (remainingMs <= 400L) return@forEachIndexed
                val segStartMs = (seg.startSec * 1000f).toLong().coerceAtLeast(0L)
                val segWantEndMs = (seg.endSec * 1000f).toLong().coerceAtMost((seg.sourceDurationSec * 1000f).toLong())
                val segEndMs = minOf(segWantEndMs, segStartMs + remainingMs)
                if (segEndMs > segStartMs + 400L) {
                    val spanSec = (segEndMs - segStartMs) / 1000f
                    val isFirst = sIdx == 0
                    val isLast = sIdx == doc.musicPlan.segments.lastIndex || (segEndMs - segStartMs) >= remainingMs - 200L
                    val segDuck = timelineDuckWindows.mapNotNull { (s, e) ->
                        val rs = (s - timelineCursorSec).coerceIn(0f, spanSec)
                        val re = (e - timelineCursorSec).coerceIn(0f, spanSec)
                        if (re - rs >= 0.25f) rs to re else null
                    }
                    val mItem = MediaItem.Builder()
                        .setUri(seg.uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(segStartMs)
                                .setEndPositionMs(segEndMs)
                                .build()
                        )
                        .build()
                    val env = EnvelopeAudioProcessor(
                        gain = seg.gain.coerceIn(0.05f, 1.25f),
                        fadeInSec = if (isFirst) doc.musicPlan.fadeInSec else seg.crossfadeSec.coerceAtMost(spanSec * 0.35f),
                        fadeOutSec = if (isLast) doc.musicPlan.fadeOutSec else seg.crossfadeSec.coerceAtMost(spanSec * 0.35f),
                        totalDurationSec = spanSec,
                        duckWindows = segDuck
                    )
                    chainedItems.add(
                        EditedMediaItem.Builder(mItem)
                            .setEffects(Effects(listOf(env), emptyList()))
                            .setRemoveVideo(true)
                            .build()
                    )
                    remainingMs -= (segEndMs - segStartMs)
                    timelineCursorSec += spanSec
                }
            }
            if (chainedItems.isNotEmpty()) {
                sequences.add(EditedMediaItemSequence(chainedItems))
            }
        } else {
            val music = doc.musicPlan.musicItem
            if (music != null) {
                val mStartMs = (doc.musicPlan.startOffsetSec * 1000f).toLong().coerceAtLeast(0L)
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
                        totalDurationSec = musicSpanSec,
                        duckWindows = timelineDuckWindows
                    )
                    val editedMusic = EditedMediaItem.Builder(musicMediaItem)
                        .setEffects(Effects(listOf(musicEnv), emptyList()))
                        .setRemoveVideo(true)
                        .build()
                    sequences.add(EditedMediaItemSequence(listOf(editedMusic)))
                }
            }
        }

        val composition = Composition.Builder(sequences)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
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

        val videoMime = if (!safeMode && doc.videoCodec == VideoCodecMode.H265) {
            MimeTypes.VIDEO_H265
        } else {
            MimeTypes.VIDEO_H264
        }
        val transformer = Transformer.Builder(context)
            .setEncoderFactory(encoderFactory)
            .setVideoMimeType(videoMime)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    activeTransformer = null
                    releaseOwnedExportAssets()
                    if (cancelRequested) {
                        ExportForegroundService.stop(context)
                        tempFile.delete()
                        return
                    }
                    // v20.0: Copy 4K MP4 to MediaStore off Main Thread to eliminate ANR on OPPO Find X8
                    onProgress(0.99f, "正在寫入系統相簿 Movies/TravelAIStudio...")
                    Thread {
                        try {
                            val suffix = if (cleanNoText) "${doc.projectName}_無字純淨版" else doc.projectName
                            val saved = saveToGallery(context, tempFile, suffix, is4K)
                            tempFile.delete()
                            ExportForegroundService.stop(context)
                            mainHandler.post {
                                if (saved != null) {
                                    onProgress(1f, "匯出完成！已存入相簿 Movies/TravelAIStudio")
                                    onSuccess(saved.first, saved.second)
                                } else {
                                    onError("寫入系統相簿失敗，請確認儲存權限")
                                }
                            }
                        } catch (e: Exception) {
                            tempFile.delete()
                            ExportForegroundService.stop(context)
                            mainHandler.post {
                                onError("儲存成片失敗：${e.message}")
                            }
                        }
                    }.start()
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    finished = true
                    activeTransformer = null
                    releaseOwnedExportAssets()
                    ExportForegroundService.stop(context)
                    tempFile.delete()
                    if (cancelRequested) {
                        onError("已取消匯出")
                        return
                    }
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

        activeTransformer = transformer
        val resTag = if (is4K) "4K" else "1080p"
        onProgress(0.02f, "啟動手機硬體加速算圖（$resTag）...")
        ExportForegroundService.start(context, "啟動手機硬體加速算圖（$resTag）...")
        transformer.start(composition, tempFile.absolutePath)

        // Poll Media3 Transformer progress smoothly every 250ms
        var lastNotifPct = -5
        val poller = object : Runnable {
            override fun run() {
                if (finished || cancelRequested) return
                val state = transformer.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val pInt = progressHolder.progress
                    val pct = (pInt / 100f).coerceIn(0.03f, 0.98f)
                    onProgress(pct, "手機硬體加速算圖中... $pInt%")
                    if (pInt - lastNotifPct >= 5) {
                        lastNotifPct = pInt
                        ExportForegroundService.notifyProgress(context, pInt, "背景安全算圖中（$resTag）...")
                    }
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
        return try {
            val outStream = resolver.openOutputStream(uri) ?: run {
                resolver.delete(uri, null, null)
                return null
            }
            outStream.use { out ->
                FileInputStream(mp4File).use { input ->
                    input.copyTo(out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri to fileName
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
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
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, prevClip.uri)
            val tailUs = ((prevClip.outSec - 0.08f).coerceAtLeast(prevClip.inSec) * 1_000_000L).toLong()
            // v20.0: Prefer OPTION_CLOSEST so dual-blend transition never flashes a distant I-frame
            val raw = mmr.getFrameAtTime(tailUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                ?: mmr.getFrameAtTime(tailUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (raw == null) return null
            val outW = if (targetAspect < 1f) 540 else 960
            val outH = (outW / targetAspect).toInt().coerceAtLeast(320)
            val cropped = centerCropBitmap(raw, outW, outH)
            if (cropped != raw) raw.recycle()
            cropped
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * v16.7 Exact Piecewise Effective Export Duration:
     * Integrates the active SpeedRamp / clamped constant speed / safeMode fallback so video, BGM,
     * ducking windows, animated overlays, and audio fade envelopes stay 100% locked with 0ms drift!
     */
    fun effectiveExportDurationSec(clip: TimelineClip, doc: TimelineDoc, safeMode: Boolean): Float {
        val raw = clip.rawDurationSec.coerceAtLeast(0.4f)
        if (safeMode) return raw
        val isStatic = clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.SOLID_COLOR ||
            clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.GRADIENT ||
            (clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.CUSTOM_MEDIA &&
                (clip.displayName.endsWith(".jpg", true) || clip.displayName.endsWith(".jpeg", true) ||
                    clip.displayName.endsWith(".png", true) || clip.displayName.endsWith(".webp", true)))
        if (isStatic) return clip.playDurationSec.coerceAtLeast(0.5f)
        val effectiveRamp = if (clip.speedRamp != "none") clip.speedRamp
            else if (doc.speedRampEnabled && (clip.transitionIn.contains("whip") || clip.transitionIn.contains("zoom"))) "whip_in_out"
            else "none"
        if (effectiveRamp != "none" && raw >= 1.8f) {
            val totalSec = raw.coerceAtLeast(1.5f)
            val edgeSec = (if (effectiveRamp == "hero_slowmo") 0.40f else 0.35f).coerceAtMost(totalSec / 3f)
            val t2 = (totalSec - edgeSec).coerceAtLeast(edgeSec + 0.30f)
            val edgeSpd = if (effectiveRamp == "hero_slowmo") 1.5f else 2.0f
            val midSpd = if (effectiveRamp == "hero_slowmo") 0.65f else clip.speed.coerceIn(0.5f, 1.5f)
            return (edgeSec / edgeSpd + (t2 - edgeSec) / midSpd + (totalSec - t2) / edgeSpd).coerceAtLeast(0.4f)
        }
        val clampedSpd = if (kotlin.math.abs(clip.speed - 1.0f) > 0.02f) clip.speed.coerceIn(0.5f, 2.0f) else 1.0f
        return (raw / clampedSpd).coerceAtLeast(0.4f)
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

    /**
     * v6.0 High-Resolution Solid / Gradient Intro/Interlude/Outro Card Generator:
     * Renders exact target resolution (1080p/4K) with smooth LinearGradient + subtle anti-banding dithering
     * and optional centered title/subtitle text overlays!
     */
    fun renderSolidOrGradientCardPng(
        context: Context,
        clip: TimelineClip,
        doc: TimelineDoc,
        outW: Int,
        outH: Int,
        cleanNoText: Boolean
    ): File {
        val bmp = android.graphics.Bitmap.createBitmap(outW, outH, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.DITHER_FLAG)
        val startCol = (clip.bgColorStartHex and 0xFFFFFFFFL).toInt()
        val endCol = (clip.bgColorEndHex and 0xFFFFFFFFL).toInt()

        if (clip.clipKind == com.travelaieditor.nativeapp.model.ClipKind.GRADIENT && startCol != endCol) {
            paint.shader = android.graphics.LinearGradient(
                0f, 0f, outW * 0.35f, outH.toFloat(),
                startCol, endCol, android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), paint)
        } else {
            canvas.drawColor(startCol)
        }

        // Render optional centered title & subtitle directly onto the card
        if (!cleanNoText && (clip.cardTitle.isNotBlank() || clip.cardSubtitle.isNotBlank())) {
            val isLightBg = android.graphics.Color.luminance(startCol) > 0.55f
            val txtHex = if (isLightBg) 0xFF1A1D24L else 0xFFFFFFFFL
            val subHex = if (isLightBg) 0xFF475569L else 0xFFE2E8F0L
            val cardLayers = mutableListOf<TextOverlayLayer>()
            if (clip.cardTitle.isNotBlank()) {
                cardLayers.add(
                    TextOverlayLayer(
                        role = "title",
                        text = clip.cardTitle,
                        fontId = doc.mainFontId,
                        fontSizePct = 120f * doc.subtitleScale,
                        colorHex = txtHex,
                        bgStyle = if (isLightBg) "none" else "shadow",
                        posXPct = 50f,
                        posYPct = if (clip.cardSubtitle.isNotBlank()) 46f else 50f,
                        bold = true
                    )
                )
            }
            if (clip.cardSubtitle.isNotBlank()) {
                cardLayers.add(
                    TextOverlayLayer(
                        role = "subtitle",
                        text = clip.cardSubtitle,
                        fontId = doc.mainFontId,
                        fontSizePct = 86f * doc.subtitleScale,
                        colorHex = subHex,
                        bgStyle = if (isLightBg) "none" else "shadow",
                        posXPct = 50f,
                        posYPct = 56f,
                        bold = false
                    )
                )
            }
            val txtBmp = TextOverlayRenderer.renderOverlaysBitmap(context, cardLayers, outW, outH)
            if (txtBmp != null) {
                canvas.drawBitmap(txtBmp, 0f, 0f, null)
                txtBmp.recycle()
            }
        }

        val outFile = File(context.cacheDir, "card_${clip.clipId}_${outW}x${outH}.png")
        outFile.outputStream().use { fos ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 95, fos)
        }
        bmp.recycle()
        return outFile
    }
}
