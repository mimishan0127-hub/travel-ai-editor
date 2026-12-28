package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicTransient
import com.travelaieditor.nativeapp.model.RapidBurstZone
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 100% On-Device Video & Music Analyzer (Pro Edition):
 * - Dual-frame motion energy detection (camera/subject movement)
 * - 18-bin HSV/RGB color signature for automatic same-landmark scene clustering
 * - Full-track PCM RMS energy curve + onset peak BPM & chorus drop detection
 */
object MediaAnalyzer {

    fun queryDisplayName(context: Context, uri: Uri, fallback: String): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else fallback
            } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    suspend fun analyzeVideo(context: Context, uri: Uri): Pair<VideoItem, List<SelectClip>> = withContext(Dispatchers.IO) {
        val name = queryDisplayName(context, uri, "clip_${System.currentTimeMillis() % 10000}.mp4")
        val mmr = MediaMetadataRetriever()
        val durSec: Float
        val width: Int
        val height: Int
        var bestThumb: Bitmap? = null
        val capturedAtMs: Long
        var gpsLat: Double? = null
        var gpsLng: Double? = null
        val scoredSlices = mutableListOf<SelectClip>()

        try {
            mmr.setDataSource(context, uri)
            durSec = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L) / 1000f
            val rawW = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            val rawH = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }

            // 1. Extract real capture timestamp (MP4 Date -> Filename YYYYMMDD_HHMMSS -> MediaStore DATE_TAKEN/MODIFIED)
            val metaDate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            capturedAtMs = parseMetadataDate(metaDate)
                ?: parseTimestampFromFilename(name)
                ?: queryMediaStoreTimestamp(context, uri)
                ?: 0L

            // 2. Extract embedded GPS Location (+35.4981+138.7685/)
            val locStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
            val gps = parseIso6709Location(locStr)
            if (gps != null) {
                gpsLat = gps.first
                gpsLng = gps.second
            }

            // Sample 1 to 5 candidate slices depending on video duration (detects multi-angle long takes!)
            val sliceCount = when {
                durSec >= 35f -> 5
                durSec >= 22f -> 4
                durSec >= 14f -> 3
                durSec >= 7.5f -> 2
                else -> 1
            }
            val videoId = java.util.UUID.randomUUID().toString()
            val audioScene = OnDeviceAudioAI.classifyVideoAudio(context, uri)
            val videoHasSpeech = audioScene.hasSpeech
            var maxScore = 0f
            val rawSlices = mutableListOf<SelectClip>()

            // Smart Head/Tail Shake Margin: avoid phone raise/lower shake on clips >= 5.0s
            val safeHead = if (durSec >= 5.0f) 0.65f else 0.15f
            val safeTail = if (durSec >= 5.0f) (durSec - 0.65f) else durSec
            val usableSpan = max(1.2f, safeTail - safeHead)

            for (i in 0 until sliceCount) {
                val centerFrac = (i + 0.5f) / sliceCount
                val centerSec = (safeHead + usableSpan * centerFrac).coerceIn(safeHead, max(safeHead, safeTail - 0.4f))
                val sliceLen = min(4.8f, max(2.2f, usableSpan / sliceCount * 0.80f))
                val inSec = max(safeHead, centerSec - sliceLen * 0.5f)
                val outSec = min(safeTail, inSec + sliceLen)

                // Sample 6 high-precision moments inside [inSec, outSec]: 15% / 30% / 45% / 50% / 75% / 90%
                // to pinpoint the TRUE Golden Peak Center (peakSec) before trimming/extending front or back!
                val probeFracs = floatArrayOf(0.15f, 0.30f, 0.45f, 0.50f, 0.75f, 0.90f)
                val probeTimes = FloatArray(probeFracs.size) { p ->
                    (inSec + (outSec - inSec) * probeFracs[p]).coerceIn(0.1f, max(0.1f, durSec - 0.12f))
                }
                val probeBmps = Array<Bitmap?>(probeFracs.size) { p ->
                    val tsUs = (probeTimes[p] * 1_000_000L).toLong()
                    // TRUE frame-accurate extraction (OPTION_CLOSEST instead of OPTION_CLOSEST_SYNC)
                    // so sub-second probes don't collapse onto the same GOP keyframe!
                    val raw = mmr.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: mmr.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    val scaled = raw?.let { scaleThumb(it, if (p == 3) 240 else 160) }
                    if (raw != null && raw != scaled) raw.recycle()
                    scaled
                }

                val fallbackM = FrameMetrics(0.68f, 0f, 0.5f, 0.5f, 0.5f, false, false, false, 0.5f, 0.5f, ShotScale.MEDIUM, LightingMood.DAYLIGHT, false, emptyList())
                val probeMetrics = Array<FrameMetrics?>(probeFracs.size) { p ->
                    probeBmps[p]?.let { evaluateFrameQuality(it) }
                }

                // Pairwise motion & horizontal pan across all 6 probes
                val pairMots = FloatArray(probeFracs.size - 1)
                val pairPans = FloatArray(probeFracs.size - 1)
                for (p in 0 until probeFracs.size - 1) {
                    val bA = probeBmps[p]
                    val bB = probeBmps[p + 1]
                    val (mVal, pVal) = if (bA != null && bB != null) computeMotionAndPan(bA, bB) else (0.36f to 0f)
                    pairMots[p] = mVal
                    pairPans[p] = pVal
                }

                val motion = pairMots.average().toFloat()
                val panX = pairPans.maxByOrNull { abs(it) } ?: 0f
                val tailMotion = (pairMots[pairMots.lastIndex] * 0.65f + pairMots[pairMots.lastIndex - 1] * 0.35f)

                fun momentAppeal(m: FrameMetrics?, localMot: Float): Float {
                    if (m == null) return -1f
                    return m.score * 0.48f +
                        m.centerPop * 0.24f +
                        (if (m.hasPeople) 0.15f else 0f) +
                        (1f - localMot.coerceIn(0f, 1f)) * 0.14f -
                        (if (m.emptyGround) 0.18f else 0f) -
                        (if (m.visualClutter) 0.15f else 0f) -
                        (if (m.isPocketOrBlown) 0.50f else 0f)
                }

                var bestProbeIdx = 3
                var bestProbeAppeal = -99f
                for (p in probeFracs.indices) {
                    val localMot = when (p) {
                        0 -> pairMots[0]
                        probeFracs.lastIndex -> pairMots[pairMots.lastIndex]
                        else -> (pairMots[p - 1] + pairMots[p]) * 0.5f
                    }
                    val app = momentAppeal(probeMetrics[p], localMot)
                    if (app > bestProbeAppeal) {
                        bestProbeAppeal = app
                        bestProbeIdx = p
                    }
                }

                var peakSec = probeTimes[bestProbeIdx]
                var metrics = probeMetrics[bestProbeIdx] ?: probeMetrics[3] ?: fallbackM
                var rawPeakBmp = probeBmps[bestProbeIdx] ?: probeBmps[3]

                // v6.0 Stage 4 Coarse-to-Fine 1% Precision Golden Center Zoom-In:
                // Refines ±12% window around coarse peak in 1%..3% micro-steps to lock the TRUE goldenCenterSec
                // and establish a Protected Core Window [coreStartSec, coreEndSec] so auto-trims NEVER cut the climax!
                val sliceSpan = (outSec - inSec).coerceAtLeast(1.0f)
                val fineStep = max(0.08f, sliceSpan * 0.02f) // ~1-2% precision step
                var bestFineAppeal = bestProbeAppeal
                val fineOffsets = floatArrayOf(-3f, -2f, -1f, 1f, 2f, 3f)
                for (k in fineOffsets) {
                    val candT = (peakSec + k * fineStep).coerceIn(inSec + 0.1f, max(inSec + 0.15f, outSec - 0.12f))
                    val rawF = mmr.getFrameAtTime((candT * 1_000_000L).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                    if (rawF != null) {
                        val scF = scaleThumb(rawF, 160)
                        if (rawF != scF) rawF.recycle()
                        val mF = evaluateFrameQuality(scF)
                        val appF = momentAppeal(mF, motion * 0.85f)
                        if (appF > bestFineAppeal + 0.015f) {
                            bestFineAppeal = appF
                            peakSec = candT
                            metrics = mF
                        }
                        scF.recycle()
                    }
                }
                val coreHalfWin = (sliceSpan * 0.18f).coerceIn(0.45f, 0.75f)
                val coreStartSec = (peakSec - coreHalfWin).coerceIn(inSec, max(inSec, outSec - 0.6f))
                val coreEndSec = (peakSec + coreHalfWin).coerceIn(min(outSec, coreStartSec + 0.6f), outSec)

                // Upscale winning peak thumbnail cleanly if needed
                val peakThumb = rawPeakBmp?.let { if (it.width < 260) scaleThumb(it, 260) else it }
                // Track dynamic subject horizontal movement (Start 15% -> End 90%) BEFORE recycling probe bitmaps!
                val focusStartX = OnDeviceVisionAI.detectQuickFocusX(probeBmps[0] ?: rawPeakBmp)
                val focusEndX = OnDeviceVisionAI.detectQuickFocusX(probeBmps[5] ?: rawPeakBmp)

                // v6.0 Multi-Frame Consensus Vision (3 distinct frames: 30% / GoldenCenter / 75%)
                // Eliminates single-frame fluke mislabels (plush toys, passing pedestrians, blinks)!
                val consensusBmps = listOfNotNull(probeBmps[1], peakThumb, probeBmps[4]).distinct()
                val vision = OnDeviceVisionAI.analyzeMultiFrameConsensus(consensusBmps, context, motion)

                for (p in probeBmps.indices) {
                    val b = probeBmps[p]
                    if (b != null && b != peakThumb) b.recycle()
                }

                val endsWithSettle = tailMotion <= 0.34f && (motion >= 0.18f || metrics.centerPop >= 0.45f)
                val realHasPeople = vision.faceCount > 0 || vision.subjectType == com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION

                // Subject-ROI Sharpness Boost: protects creamy f/1.4 background bokeh when the face/food ROI is sharp!
                val roiSharpness = if (peakThumb != null && vision.roiBox != null) {
                    computeRoiSharpness(peakThumb, vision.roiBox)
                } else metrics.score
                val effectiveVisualScore = max(metrics.score, metrics.score * 0.55f + roiSharpness * 0.45f)

                // Shake-Free Safe Boundary Detection: automatically trims head/tail phone-raise/lower whip!
                val midMot = ((pairMots.getOrElse(1) { motion } + pairMots.getOrElse(2) { motion } + pairMots.getOrElse(3) { motion }) / 3f)
                val safeStableIn = if (pairMots.first() >= 0.72f && midMot <= 0.48f && (outSec - probeTimes[1]) >= 1.5f) {
                    probeTimes[1]
                } else inSec
                val safeStableOut = if (pairMots.last() >= 0.72f && midMot <= 0.48f && (probeTimes[4] - safeStableIn) >= 1.5f) {
                    probeTimes[4]
                } else outSec

                // Relaxed Handheld/Walking Tolerance: ONLY reject genuine extreme whip-blur (never normal walking vlogs or food shots!)
                val isFastPanBlur = (motion >= 0.86f && !endsWithSettle && effectiveVisualScore < 0.34f && vision.faceCount == 0) ||
                    (motion >= 0.92f && abs(panX) >= 0.65f && !endsWithSettle)
                val isArtisticBokeh = !metrics.isPocketOrBlown && (roiSharpness >= 0.48f || (metrics.score in 0.22f..0.38f && metrics.saturation >= 0.30f && motion <= 0.42f))

                // Neural-Vision-Backed Highlight Score: rewards real faces, smiles, clear ML objects, settle payoff!
                val groundPenalty = if (metrics.emptyGround && vision.faceCount == 0 && vision.subjectConfidence < 0.60f) 0.14f else 0f
                val clutterPenalty = if (metrics.visualClutter && vision.faceCount == 0 && vision.subjectConfidence < 0.65f) 0.10f else 0f
                val fastPanPenalty = if (isFastPanBlur) 0.25f else 0f
                val highlightScore = (
                    effectiveVisualScore * 0.32f +
                        vision.aestheticScore * 0.24f +
                        vision.subjectConfidence * 0.16f +
                        (if (endsWithSettle) 0.09f else 0f) +
                        (if (vision.faceCount > 0) 0.10f else 0f) +
                        (if (vision.isSmiling) 0.07f else 0f) +
                        (if (vision.hasActionPose) 0.06f else 0f) +
                        (if (vision.detectedSignText.isNotBlank()) 0.05f else 0f) +
                        (if (audioScene.audioSceneTag == "laughter") 0.07f else if (audioScene.audioSceneTag == "nature") 0.04f else 0f) +
                        (if (isArtisticBokeh) 0.05f else 0f) -
                        groundPenalty -
                        clutterPenalty -
                        fastPanPenalty
                    ).coerceIn(0.10f, 0.99f)

                // Accurate Auto-Reject: ONLY reject true pocket-black/blown-out, extreme whip-blur, dead empty floor/wall, or truly empty unfocused frames!
                val hasClearVisionSubject = vision.faceCount > 0 || vision.subjectConfidence >= 0.56f
                val isAutoUnusable = metrics.isPocketOrBlown ||
                    isFastPanBlur ||
                    vision.isDeadUselessSurface ||
                    (!hasClearVisionSubject && metrics.score < 0.24f && !isArtisticBokeh)

                val subjectType = if (isAutoUnusable) {
                    com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT
                } else {
                    vision.subjectType
                }
                val subjectClarity = if (isAutoUnusable) {
                    0.18f
                } else {
                    (vision.subjectConfidence * 0.55f + metrics.score * 0.30f + metrics.centerPop * 0.15f).coerceIn(0.40f, 0.99f)
                }

                if (highlightScore >= maxScore) {
                    maxScore = highlightScore
                    bestThumb = peakThumb
                }

                val tag = classifyColorTag(metrics.copy(hasPeople = realHasPeople), highlightScore, motion, durSec)
                val roll = if (realHasPeople || (endsWithSettle && metrics.centerPop >= 0.45f) || tag == ColorTag.RED) "A" else "B"
                val motTag = when {
                    isFastPanBlur -> "⚠️極端甩糊"
                    isArtisticBokeh -> "✨柔焦"
                    endsWithSettle -> "定格✓"
                    motion >= 0.65f -> "動感"
                    motion <= 0.25f -> "沉穩"
                    else -> "流暢"
                }
                val warnTag = when {
                    isFastPanBlur -> " · 排除"
                    isAutoUnusable -> " · ⚠️廢片"
                    else -> ""
                }
                val hintTag = if (vision.tagHint.isNotBlank() && !isAutoUnusable) "(${vision.tagHint})" else ""
                val audioTagStr = if (audioScene.displayLabel.isNotBlank()) " · ${audioScene.displayLabel}" else ""
                val summary = "${subjectType.icon}${subjectType.label}$hintTag · ${(highlightScore * 100).toInt()}分 · $motTag$audioTagStr$warnTag"

                val trimmedInSec = max(
                    safeStableIn,
                    if (audioScene.hasSpeech && audioScene.deadLeadingSec >= 0.35f && inSec < audioScene.deadLeadingSec && (safeStableOut - audioScene.deadLeadingSec) >= 1.5f) {
                        audioScene.deadLeadingSec
                    } else safeStableIn
                )
                val initRole = when {
                    vision.isForegroundFace -> com.travelaieditor.nativeapp.model.PersonRole.SUPPORTING
                    vision.faceCount > 0 -> com.travelaieditor.nativeapp.model.PersonRole.PASSERBY
                    else -> com.travelaieditor.nativeapp.model.PersonRole.NONE
                }

                // v6.0 Layer 1 Permanent Media Fingerprint Memory Check:
                // Even if project was deleted and re-imported, recall user's exact corrected subject & personRole!
                val savedOv = AestheticMemory.getMediaLabelOverride(context, name, durSec, capturedAtMs)
                val savedSubject = savedOv?.let { ov ->
                    com.travelaieditor.nativeapp.model.SubjectType.entries.firstOrNull { it.id == ov.subjectId }
                }
                val savedRole = savedOv?.let { ov ->
                    com.travelaieditor.nativeapp.model.PersonRole.entries.firstOrNull { it.id == ov.personRoleId }
                }
                val isMemoryLocked = savedSubject != null
                val finalSubjectType = savedSubject ?: subjectType
                val finalExcluded = savedOv?.excluded ?: isAutoUnusable
                val finalInitRole = savedRole ?: initRole
                val finalHasPeople = if (isMemoryLocked) {
                    finalSubjectType == com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION ||
                        finalInitRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST ||
                        finalInitRole == com.travelaieditor.nativeapp.model.PersonRole.SUPPORTING
                } else realHasPeople
                val memBadge = if (isMemoryLocked) "📌記憶·" else ""
                val finalSummary = if (isMemoryLocked) {
                    "$memBadge${finalSubjectType.icon}${finalSubjectType.label} · ${(highlightScore * 100).toInt()}分 · $motTag"
                } else {
                    OfflineGeoLocator.lookup(gpsLat, gpsLng)?.let { "📍$it·$summary" } ?: summary
                }

                rawSlices.add(
                    SelectClip(
                        videoId = videoId,
                        uri = uri,
                        displayName = name,
                        sourceDurationSec = durSec,
                        inSec = (trimmedInSec * 10f).toInt() / 10f,
                        outSec = (safeStableOut * 10f).toInt() / 10f,
                        stableInSec = (safeStableIn * 10f).toInt() / 10f,
                        stableOutSec = (safeStableOut * 10f).toInt() / 10f,
                        capturedAtMs = capturedAtMs,
                        gpsLat = gpsLat,
                        gpsLng = gpsLng,
                        colorTag = tag,
                        rollType = roll,
                        qualityScore = metrics.score,
                        highlightScore = highlightScore,
                        motionScore = motion,
                        centerPop = metrics.centerPop,
                        emptyGround = metrics.emptyGround,
                        visualClutter = metrics.visualClutter,
                        fastPanBlur = isFastPanBlur,
                        endsWithSettle = endsWithSettle,
                        peakSec = (peakSec * 10f).toInt() / 10f,
                        coreStartSec = (coreStartSec * 10f).toInt() / 10f,
                        coreEndSec = (coreEndSec * 10f).toInt() / 10f,
                        rawLabels = vision.rawLabels,
                        subClusterTag = savedOv?.subClusterTag ?: "",
                        isMemoryLocked = isMemoryLocked,
                        panX = panX,
                        focusX = vision.focusX,
                        focusY = vision.focusY,
                        focusStartX = focusStartX,
                        focusEndX = focusEndX,
                        colorTemp = metrics.warmth,
                        shotScale = metrics.shotScale,
                        lightingMood = metrics.lightingMood,
                        hasPeople = finalHasPeople,
                        hasSpeech = videoHasSpeech,
                        personRole = finalInitRole,
                        faceAreaRatio = vision.faceAreaRatio,
                        faceSig = vision.faceSig,
                        semanticSig = vision.semanticSig,
                        subjectType = finalSubjectType,
                        subjectClarity = if (isMemoryLocked && !finalExcluded) max(subjectClarity, 0.85f) else subjectClarity,
                        aestheticScore = vision.aestheticScore,
                        detectedSignText = vision.detectedSignText,
                        hasActionPose = vision.hasActionPose,
                        audioSceneTag = audioScene.audioSceneTag,
                        lufsNormGain = audioScene.lufsNormGain,
                        colorSig = metrics.colorSig,
                        summary = finalSummary,
                        thumbnail = peakThumb,
                        excluded = finalExcluded
                    )
                )
            }

            // Inside a long take (>14s), keep slices that represent distinct camera angles (colorSig diff >= 0.24)
            // or top-scoring settle moments (cap at 3 best distinct slices per video to avoid clutter)
            if (rawSlices.size <= 2) {
                scoredSlices.addAll(rawSlices)
            } else {
                val distinct = mutableListOf(rawSlices.first())
                for (i in 1 until rawSlices.size) {
                    val cur = rawSlices[i]
                    val prev = distinct.last()
                    val diff = l1Distance(cur.colorSig, prev.colorSig)
                    if (diff >= 0.24f) {
                        distinct.add(cur)
                    } else if (cur.highlightScore > prev.highlightScore + 0.04f) {
                        distinct[distinct.lastIndex] = cur
                    }
                }
                scoredSlices.addAll(distinct.sortedByDescending { it.highlightScore }.take(3).sortedBy { it.inSec })
            }

            val video = VideoItem(
                id = scoredSlices.firstOrNull()?.videoId ?: java.util.UUID.randomUUID().toString(),
                uri = uri,
                displayName = name,
                durationSec = durSec,
                width = width,
                height = height,
                capturedAtMs = capturedAtMs,
                gpsLat = gpsLat,
                gpsLng = gpsLng,
                qualityScore = maxScore.coerceIn(0.4f, 0.99f),
                thumbnail = bestThumb
            )
            video to scoredSlices
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    /**
     * Sorts all SelectClips chronologically (Capture Timestamp -> Filename -> InSec), assigns Multi-Day
     * Travel Chapters (dayIndex = 1, 2, 3...), and groups them into real Travel Stop / Landmark Chapters
     * using Day Boundary + Time Gap (<= 12 min) + GPS Distance (<= 350m) + Color Histogram similarity!
     */
    fun clusterScenes(selects: List<SelectClip>): List<SelectClip> {
        if (selects.isEmpty()) return selects
        val sorted = selects.sortedWith(
            compareBy<SelectClip> { if (it.capturedAtMs > 0L) 0 else 1 }
                .thenBy { it.capturedAtMs }
                .thenBy { it.displayName.lowercase(Locale.US) }
                .thenBy { it.inSec }
        )

        val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val distinctDays = sorted.mapNotNull { s ->
            if (s.capturedAtMs > 946684800000L) dayFmt.format(java.util.Date(s.capturedAtMs)) else null
        }.distinct().sorted()
        val dayMap = distinctDays.withIndex().associate { (i, d) -> d to (i + 1) }

        fun dayOf(s: SelectClip): Int {
            if (s.capturedAtMs <= 946684800000L) return 1
            val key = dayFmt.format(java.util.Date(s.capturedAtMs))
            return dayMap[key] ?: 1
        }

        var currentGroupId = 1
        val result = mutableListOf<SelectClip>()
        for (i in sorted.indices) {
            val cur = sorted[i]
            val curDay = dayOf(cur)
            if (i == 0) {
                result.add(cur.copy(sceneGroupId = currentGroupId, dayIndex = curDay))
                continue
            }
            val prev = sorted[i - 1]
            val prevDay = dayOf(prev)
            val sameVideo = cur.videoId == prev.videoId
            val timeGapMs = if (cur.capturedAtMs > 0L && prev.capturedAtMs > 0L) {
                abs(cur.capturedAtMs - prev.capturedAtMs)
            } else -1L
            val gpsDistM = if (cur.gpsLat != null && cur.gpsLng != null && prev.gpsLat != null && prev.gpsLng != null) {
                haversineMeters(prev.gpsLat, prev.gpsLng, cur.gpsLat, cur.gpsLng)
            } else -1.0

            val semDist = if (cur.semanticSig.isNotEmpty() && prev.semanticSig.isNotEmpty()) {
                l1Distance(cur.semanticSig, prev.semanticSig)
            } else 1.0f

            val sameChapter = when {
                curDay != prevDay -> false // New travel day -> always start a new chapter!
                sameVideo -> true
                gpsDistM >= 0.0 && gpsDistM > 350.0 -> false // Moved to a new landmark (>350m away)
                timeGapMs >= 0L && timeGapMs > 12 * 60 * 1000L -> false // >12 min gap -> new stop/chapter
                gpsDistM in 0.0..350.0 && (timeGapMs < 0L || timeGapMs <= 20 * 60 * 1000L) -> true
                semDist <= 0.22f && (timeGapMs < 0L || timeGapMs <= 15 * 60 * 1000L) -> true // Same landmark under different lighting!
                timeGapMs in 0L..(5 * 60 * 1000L) -> true
                cur.colorSig.isNotEmpty() && prev.colorSig.isNotEmpty() -> l1Distance(cur.colorSig, prev.colorSig) <= 0.30f
                else -> false
            }

            if (!sameChapter) currentGroupId++
            result.add(cur.copy(sceneGroupId = currentGroupId, dayIndex = curDay))
        }
        return assignDynamicTwelveSubClusters(applyGlobalCrossCheckPass2(assignPersonRoles(result)))
    }

    /**
     * v6.2 Pass 2 Global + 5-Minute/150m Micro-Chapter Cross-Modal Cross-Check:
     * 1. Audio-Visual Cross-Modal Guard (crowd speech/laughter vetoes false coastal beach!).
     * 2. 5-min / 150m Micro-Chapter Majority Voting: prevents a lone clip in a temple/market stop
     *    from being mislabeled as a beach, castle, or animal when >=65% of neighbors agree otherwise!
     */
    private fun applyGlobalCrossCheckPass2(clips: List<SelectClip>): List<SelectClip> {
        if (clips.size < 3) return clips
        val usable = clips.filter { !it.excluded }
        val tripSubjectCounts = usable.groupingBy { it.subjectType }.eachCount()
        val totalUsable = usable.size.coerceAtLeast(1)

        return clips.map { c ->
            if (c.isMemoryLocked || c.excluded) return@map c

            // 5-Minute / 150m Micro-Chapter Neighbors
            val microNeighbors = clips.filter { o ->
                if (o.id == c.id || o.excluded) return@filter false
                val sameStop = o.sceneGroupId == c.sceneGroupId
                val closeTime = c.capturedAtMs > 0L && o.capturedAtMs > 0L && abs(o.capturedAtMs - c.capturedAtMs) <= 5 * 60 * 1000L
                val closeGps = if (c.gpsLat != null && c.gpsLng != null && o.gpsLat != null && o.gpsLng != null) {
                    haversineMeters(c.gpsLat, c.gpsLng, o.gpsLat, o.gpsLng) <= 150.0
                } else true
                (closeTime && closeGps) || sameStop
            }

            val domEntry = microNeighbors.groupingBy { it.subjectType }.eachCount().maxByOrNull { it.value }
            val chapterDom = domEntry?.key
            val domRatio = if (microNeighbors.isNotEmpty() && domEntry != null) domEntry.value.toFloat() / microNeighbors.size else 0f
            val tripShare = (tripSubjectCounts[c.subjectType] ?: 0).toFloat() / totalUsable

            // Audio-Visual Cross-Modal Veto: crowd speech/laughter on a modest-clarity "beach" -> market/street!
            if (c.subjectType == com.travelaieditor.nativeapp.model.SubjectType.NATURE_WATER &&
                (c.audioSceneTag == "speech" || c.audioSceneTag == "laughter") &&
                c.subjectClarity < 0.82f &&
                chapterDom != null &&
                chapterDom != com.travelaieditor.nativeapp.model.SubjectType.NATURE_WATER
            ) {
                return@map c.copy(
                    subjectType = chapterDom,
                    summary = "${chapterDom.icon}${chapterDom.label}(音畫聯防) · ${(c.highlightScore * 100).toInt()}分"
                )
            }

            // Micro-Chapter Majority Voting: isolated outlier (animal/beach/hotel) with <0.84 clarity when >=65% neighbors agree
            val outlierCandidate = c.subjectType in setOf(
                com.travelaieditor.nativeapp.model.SubjectType.ANIMAL_PET,
                com.travelaieditor.nativeapp.model.SubjectType.NATURE_WATER,
                com.travelaieditor.nativeapp.model.SubjectType.HOTEL_STAY
            )
            if (outlierCandidate &&
                microNeighbors.size >= 3 &&
                domRatio >= 0.65f &&
                tripShare <= 0.14f &&
                c.subjectClarity < 0.84f &&
                chapterDom != null &&
                chapterDom != c.subjectType
            ) {
                c.copy(
                    subjectType = chapterDom,
                    summary = "${chapterDom.icon}${chapterDom.label}(微章節聯防) · ${(c.highlightScore * 100).toInt()}分"
                )
            } else {
                c
            }
        }
    }

    /**
     * v6.0 Pass 3 Dynamic 12 Sub-Clusters (Trip-Adaptive Taxonomy):
     * After full-trip analysis & cross-verification, builds up to 12 trip-specific sub-clusters
     * (e.g. ⛩️神社古寺 / 🍜麵食湯品 / ☕咖啡館 / 🚃電車鐵道 / 🥰主角互動) while preserving parent SubjectType!
     */
    private fun assignDynamicTwelveSubClusters(clips: List<SelectClip>): List<SelectClip> {
        if (clips.isEmpty()) return clips
        val tentative = clips.map { c ->
            if (c.subClusterTag.isNotBlank()) c.subClusterTag else {
                VisionTaxonomyCatalog.inferSubClusterTag(
                    rawLabels = c.rawLabels,
                    ocrText = c.detectedSignText,
                    parentSubject = c.subjectType,
                    isNight = c.lightingMood == LightingMood.NIGHT,
                    isGoldenHour = c.lightingMood == LightingMood.GOLDEN_HOUR
                )
            }
        }
        // Keep at most 12 most significant non-defect clusters for this trip
        val top12 = tentative
            .filter { !it.startsWith("⚠️") }
            .groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
            .take(12)
            .map { it.key }
            .toSet()

        return clips.mapIndexed { idx, c ->
            val rawTag = tentative[idx]
            val finalTag = if (rawTag in top12 || rawTag.startsWith("⚠️")) {
                rawTag
            } else {
                "${c.subjectType.icon} ${c.subjectType.label}"
            }
            c.copy(subClusterTag = finalTag)
        }
    }

    /**
     * Cross-Project Protagonist / Supporting / Passerby Clustering (100% On-Device!):
     * - Appears in >= 2 distinct videos -> PROTAGONIST (⭐ 主角群)
     * - Clear foreground face in 1 video -> SUPPORTING (🤝 旅伴配角)
     * - Small distant background face in 1 video -> PASSERBY (🚶 路人過場 -> demoted from PEOPLE_INTERACTION!)
     */
    private fun assignPersonRoles(clips: List<SelectClip>): List<SelectClip> {
        val withFace = clips.filter { it.faceSig.isNotEmpty() }
        if (withFace.isEmpty()) return clips

        val clusterCenters = mutableListOf<List<Float>>()
        val clusterDays = mutableListOf<Int>()
        val clusterVideoIds = mutableListOf<MutableSet<String>>()
        val clipToCluster = mutableMapOf<String, Int>()

        for (c in withFace) {
            var bestIdx = -1
            var bestDist = 0.30f
            for (k in clusterCenters.indices) {
                // Cross-Day Clothing-Invariant Matching: if filmed on different days, compare ONLY dims 0..15 (facial geometry & inner-face skin/hair)!
                val sameDay = c.dayIndex == clusterDays[k]
                val d = if (sameDay || c.faceSig.size < 16 || clusterCenters[k].size < 16) {
                    l1Distance(c.faceSig, clusterCenters[k])
                } else {
                    l1Distance(c.faceSig.subList(0, 16), clusterCenters[k].subList(0, 16)) * 0.92f
                }
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = k
                }
            }
            if (bestIdx >= 0) {
                clusterVideoIds[bestIdx].add(c.videoId)
                clipToCluster[c.id] = bestIdx
            } else {
                clusterCenters.add(c.faceSig)
                clusterDays.add(c.dayIndex)
                clusterVideoIds.add(mutableSetOf(c.videoId))
                clipToCluster[c.id] = clusterCenters.lastIndex
            }
        }

        return clips.map { c ->
            val cid = clipToCluster[c.id] ?: return@map c
            val vidAppearances = clusterVideoIds[cid].size
            val role = when {
                vidAppearances >= 2 -> com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST
                c.faceAreaRatio >= 0.022f -> com.travelaieditor.nativeapp.model.PersonRole.SUPPORTING
                else -> com.travelaieditor.nativeapp.model.PersonRole.PASSERBY
            }
            when (role) {
                com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST -> c.copy(
                    personRole = role,
                    hasPeople = true,
                    subjectType = if (c.subjectType == com.travelaieditor.nativeapp.model.SubjectType.AMBIENT_BROLL) {
                        com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION
                    } else c.subjectType,
                    summary = if (c.summary.startsWith("⭐")) c.summary else "⭐主角·${c.summary}"
                )
                com.travelaieditor.nativeapp.model.PersonRole.PASSERBY -> c.copy(
                    personRole = role,
                    hasPeople = false,
                    subjectType = if (c.subjectType == com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION) {
                        com.travelaieditor.nativeapp.model.SubjectType.AMBIENT_BROLL
                    } else c.subjectType,
                    summary = if (c.summary.contains("路人")) c.summary else "🚶路人過場·${c.summary}"
                )
                else -> c.copy(personRole = role)
            }
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
    }

    private fun parseIso6709Location(raw: String?): Pair<Double, Double>? {
        if (raw.isNullOrBlank()) return null
        val m = Regex("([+-]\\d+\\.\\d+)([+-]\\d+\\.\\d+)").find(raw) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lng = m.groupValues[2].toDoubleOrNull() ?: return null
        if (lat == 0.0 && lng == 0.0) return null
        return lat to lng
    }

    private fun parseMetadataDate(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim()
        val formats = listOf(
            "yyyyMMdd'T'HHmmss.SSS'Z'",
            "yyyyMMdd'T'HHmmss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (fmt in formats) {
            try {
                val sdf = SimpleDateFormat(fmt, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                val dt = sdf.parse(clean)
                if (dt != null && dt.time > 946684800000L) return dt.time
            } catch (_: Exception) {}
        }
        return null
    }

    private fun parseTimestampFromFilename(name: String): Long? {
        // Matches DJI_20260201102744, dji_mimo_20250122_095410, VID_20250122_143012, PXL_20250122_081234, etc.
        val m = Regex("(20\\d{2})(\\d{2})(\\d{2})[_-]?(\\d{2})(\\d{2})(\\d{2})").find(name) ?: return null
        val stamp = "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}${m.groupValues[4]}${m.groupValues[5]}${m.groupValues[6]}"
        return try {
            val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            sdf.parse(stamp)?.time
        } catch (_: Exception) {
            null
        }
    }

    private fun queryMediaStoreTimestamp(context: Context, uri: Uri): Long? {
        return try {
            val cols = arrayOf(MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED)
            context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val taken = if (!c.isNull(0)) c.getLong(0) else 0L
                    if (taken > 946684800000L) return taken
                    val mod = if (!c.isNull(1)) c.getLong(1) * 1000L else 0L
                    if (mod > 946684800000L) return mod
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun l1Distance(a: List<Float>, b: List<Float>): Float {
        val n = min(a.size, b.size)
        if (n == 0) return 1f
        var sum = 0f
        for (i in 0 until n) sum += abs(a[i] - b[i])
        return sum * 0.5f
    }

    private data class FrameMetrics(
        val score: Float,
        val warmth: Float,
        val saturation: Float,
        val meanLuma: Float,
        val centerPop: Float,
        val emptyGround: Boolean,
        val visualClutter: Boolean,
        val isPocketOrBlown: Boolean,
        val focusX: Float,
        val focusY: Float,
        val shotScale: ShotScale,
        val lightingMood: LightingMood,
        val hasPeople: Boolean,
        val colorSig: List<Float>
    )

    private fun evaluateFrameQuality(bmp: Bitmap): FrameMetrics {
        val w = bmp.width
        val h = bmp.height
        val step = max(1, min(w, h) / 48)
        var lumaSum = 0.0
        var lumaSqSum = 0.0
        var edgeSum = 0.0
        var centerEdgeSum = 0.0
        var thirdsEdgeSum = 0.0
        var borderEdgeSum = 0.0
        var centerCnt = 0
        var thirdsCnt = 0
        var borderCnt = 0
        var botSatSum = 0.0
        var botLumaSum = 0.0
        var botCnt = 0
        var gradXSum = 0.0
        var gradYSum = 0.0
        var gradWeightSum = 0.0
        var skinCnt = 0
        var skyBlueCnt = 0
        var topCnt = 0
        var satSum = 0.0
        var warmSum = 0.0
        var count = 0
        var prevLuma = 0.5
        val hist = FloatArray(18)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                val ri = Color.red(px)
                val gi = Color.green(px)
                val bi = Color.blue(px)
                val r = ri / 255.0
                val g = gi / 255.0
                val b = bi / 255.0
                val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val sat = if (mx > 0.01) (mx - mn) / mx else 0.0

                val d = mx - mn
                val hueIdx = if (d < 0.02) 0 else {
                    val hNorm = when (mx) {
                        r -> ((g - b) / d + 6.0) % 6.0
                        g -> (b - r) / d + 2.0
                        else -> (r - g) / d + 4.0
                    }
                    hNorm.toInt().coerceIn(0, 5)
                }
                hist[hueIdx] += 1f
                hist[6 + (luma * 5.99).toInt().coerceIn(0, 5)] += 1f
                hist[12 + (sat * 5.99).toInt().coerceIn(0, 5)] += 1f

                val inCenter = x > w * 0.22f && x < w * 0.78f && y > h * 0.14f && y < h * 0.78f
                if (inCenter) {
                    val cb = 128 - 0.168736 * ri - 0.331264 * gi + 0.5 * bi
                    val cr = 128 + 0.5 * ri - 0.418688 * gi - 0.081312 * bi
                    if (cb in 77.0..127.0 && cr in 133.0..173.0 && luma in 0.22..0.85) {
                        skinCnt++
                    }
                }
                if (y < h * 0.32f) {
                    topCnt++
                    if (b >= r * 0.95 && luma > 0.48) skyBlueCnt++
                }
                if (y > h * 0.55f) {
                    botCnt++
                    botSatSum += sat
                    botLumaSum += luma
                }

                val edge = if (count > 0) abs(luma - prevLuma) else 0.0
                val nx = x.toFloat() / max(1, w)
                val ny = y.toFloat() / max(1, h)
                val nearThirds = (abs(nx - 0.33f) < 0.11f || abs(nx - 0.67f) < 0.11f) &&
                    (abs(ny - 0.33f) < 0.12f || abs(ny - 0.67f) < 0.12f)
                if (nearThirds) {
                    thirdsEdgeSum += edge
                    thirdsCnt++
                }
                if (inCenter) {
                    centerEdgeSum += edge
                    centerCnt++
                } else {
                    borderEdgeSum += edge
                    borderCnt++
                }
                if (edge > 0.03) {
                    gradXSum += (x.toDouble() / w) * edge
                    gradYSum += (y.toDouble() / h) * edge
                    gradWeightSum += edge
                }

                lumaSum += luma
                lumaSqSum += luma * luma
                satSum += sat
                warmSum += (r - b)
                edgeSum += edge
                prevLuma = luma
                count++
                x += step
            }
            y += step
        }
        if (count == 0) return FrameMetrics(0.65f, 0f, 0.4f, 0.5f, 0.5f, false, false, false, 0.5f, 0.5f, ShotScale.MEDIUM, LightingMood.DAYLIGHT, false, emptyList())
        val inv = 1f / (count * 3f)
        val normHist = hist.map { it * inv }

        val meanLuma = (lumaSum / count).toFloat()
        val contrast = sqrt(max(0.0, lumaSqSum / count - meanLuma * meanLuma))
        val edgeDensity = edgeSum / count
        val sharpness = min(1.0, edgeDensity * 4.5)
        val meanSat = (satSum / count).toFloat()
        val meanWarm = (warmSum / count).toFloat()

        val skinRatio = if (centerCnt > 0) skinCnt.toFloat() / centerCnt else 0f
        val skyRatio = if (topCnt > 0) skyBlueCnt.toFloat() / topCnt else 0f
        val centerEdgeAvg = if (centerCnt > 0) centerEdgeSum / centerCnt else 0.0
        val thirdsEdgeAvg = if (thirdsCnt > 0) thirdsEdgeSum / thirdsCnt else 0.0
        val borderEdgeAvg = if (borderCnt > 0) borderEdgeSum / borderCnt else 0.001
        val bestFocalAvg = max(centerEdgeAvg, thirdsEdgeAvg * 1.06) // Rule-of-Thirds Golden Intersection boost!
        val centerFocusRatio = bestFocalAvg / max(0.001, borderEdgeAvg)
        val centerPop = (centerFocusRatio * 0.48).toFloat().coerceIn(0.05f, 1.0f)

        val botSat = if (botCnt > 0) (botSatSum / botCnt).toFloat() else 0.3f
        val botLuma = if (botCnt > 0) (botLumaSum / botCnt).toFloat() else 0.5f
        val emptyGround = botSat < 0.15f && botLuma in 0.35f..0.82f && centerPop < 0.46f
        val visualClutter = edgeDensity > 0.14 && centerPop < 0.48f && meanSat < 0.28f
        // Night-Neon Protection: only reject true lens-cap black (low luma AND low contrast), never vibrant night neon!
        val isPocketOrBlown = (meanLuma < 0.06f && contrast < 0.05) || meanLuma > 0.95f

        val focusX = if (gradWeightSum > 0.01) (gradXSum / gradWeightSum).toFloat().coerceIn(0.1f, 0.9f) else 0.5f
        val focusY = if (gradWeightSum > 0.01) (gradYSum / gradWeightSum).toFloat().coerceIn(0.1f, 0.9f) else 0.5f

        val hasPeople = skinRatio in 0.07f..0.48f
        val shotScale = when {
            skyRatio >= 0.42f && !hasPeople -> ShotScale.WIDE
            centerFocusRatio >= 1.28 || (skinRatio >= 0.16f) -> ShotScale.CLOSE_UP
            else -> ShotScale.MEDIUM
        }
        val lightingMood = when {
            meanLuma <= 0.30f -> LightingMood.NIGHT
            meanWarm >= 0.11f && meanLuma in 0.31f..0.64f -> LightingMood.GOLDEN_HOUR
            meanWarm >= 0.06f && skyRatio < 0.15f -> LightingMood.INDOOR_WARM
            else -> LightingMood.DAYLIGHT
        }

        val expoScore = 1.0 - min(1.0, abs(meanLuma - 0.52) * 2.2)
        val peopleBonus = if (hasPeople) 0.06 else 0.0
        val rawScore = (0.32 * expoScore + 0.34 * sharpness + 0.18 * min(1.0, contrast * 3.5) + 0.10 * min(1.0, meanSat * 2.0) + peopleBonus)
        return FrameMetrics(
            score = rawScore.toFloat().coerceIn(0.15f, 0.98f),
            warmth = meanWarm,
            saturation = meanSat,
            meanLuma = meanLuma,
            centerPop = centerPop,
            emptyGround = emptyGround,
            visualClutter = visualClutter,
            isPocketOrBlown = isPocketOrBlown,
            focusX = focusX,
            focusY = focusY,
            shotScale = shotScale,
            lightingMood = lightingMood,
            hasPeople = hasPeople,
            colorSig = normHist
        )
    }

    /**
     * Computes BOTH visual motion magnitude (0..1) AND horizontal camera pan direction (-1..+1)
     * via fast 1D column-projection cross-correlation for Motion Direction Continuity!
     */
    private fun computeMotionAndPan(a: Bitmap, b: Bitmap): Pair<Float, Float> {
        val grid = 16
        var diffSum = 0.0
        val colA = DoubleArray(grid)
        val colB = DoubleArray(grid)
        var n = 0
        for (gy in 0 until grid) {
            val ya = (gy * a.height) / grid
            val yb = (gy * b.height) / grid
            for (gx in 0 until grid) {
                val xa = (gx * a.width) / grid
                val xb = (gx * b.width) / grid
                val pa = a.getPixel(xa.coerceIn(0, a.width - 1), ya.coerceIn(0, a.height - 1))
                val pb = b.getPixel(xb.coerceIn(0, b.width - 1), yb.coerceIn(0, b.height - 1))
                val la = (Color.red(pa) * 3 + Color.green(pa) * 6 + Color.blue(pa)) / 2550.0
                val lb = (Color.red(pb) * 3 + Color.green(pb) * 6 + Color.blue(pb)) / 2550.0
                diffSum += abs(la - lb)
                colA[gx] += la
                colB[gx] += lb
                n++
            }
        }
        val avgDiff = if (n > 0) diffSum / n else 0.1
        val motion = (avgDiff * 4.2).toFloat().coerceIn(0.08f, 0.98f)

        // Find horizontal shift (-3..+3 columns) minimizing column profile difference -> panX
        var bestShift = 0
        var bestErr = Double.MAX_VALUE
        for (shift in -3..3) {
            var err = 0.0
            var cnt = 0
            for (gx in 0 until grid) {
                val j = gx + shift
                if (j in 0 until grid) {
                    err += abs(colA[gx] - colB[j])
                    cnt++
                }
            }
            val normErr = if (cnt > 0) err / cnt else Double.MAX_VALUE
            if (normErr < bestErr) {
                bestErr = normErr
                bestShift = shift
            }
        }
        val panX = (bestShift / 3f).coerceIn(-1f, 1f)
        return motion to panX
    }

    private fun classifyColorTag(m: FrameMetrics, highlight: Float, motion: Float, durSec: Float): ColorTag {
        return when {
            m.hasPeople -> ColorTag.YELLOW
            highlight >= 0.72f && motion <= 0.45f -> ColorTag.RED
            m.shotScale == ShotScale.WIDE -> ColorTag.BLUE
            motion >= 0.52f || m.saturation >= 0.34f || durSec <= 5.5f -> ColorTag.GREEN
            else -> ColorTag.BLUE
        }
    }

    private fun scaleThumb(src: Bitmap, maxW: Int): Bitmap {
        if (src.width <= maxW) return src
        val ratio = maxW.toFloat() / src.width.toFloat()
        val dstH = max(1, (src.height * ratio).toInt())
        return Bitmap.createScaledBitmap(src, maxW, dstH, true)
    }

    /**
     * Subject-ROI Sharpness Evaluator: measures micro-edge clarity strictly inside the ML Kit
     * face/object bounding box so shallow-DOF portrait/food shots with blurry bokeh score high!
     */
    private fun computeRoiSharpness(bmp: Bitmap, box: android.graphics.Rect): Float {
        val x0 = box.left.coerceIn(0, bmp.width - 2)
        val x1 = box.right.coerceIn(x0 + 1, bmp.width - 1)
        val y0 = box.top.coerceIn(0, bmp.height - 2)
        val y1 = box.bottom.coerceIn(y0 + 1, bmp.height - 1)
        val step = max(1, min(x1 - x0, y1 - y0) / 24)
        var edgeSum = 0.0
        var cnt = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x + step <= x1) {
                val p1 = bmp.getPixel(x, y)
                val p2 = bmp.getPixel(x + step, y)
                val l1 = (Color.red(p1) * 3 + Color.green(p1) * 6 + Color.blue(p1)) / 2550.0
                val l2 = (Color.red(p2) * 3 + Color.green(p2) * 6 + Color.blue(p2)) / 2550.0
                edgeSum += abs(l1 - l2)
                cnt++
                x += step
            }
            y += step
        }
        if (cnt == 0) return 0.65f
        return (edgeSum / cnt * 5.2).toFloat().coerceIn(0.25f, 0.98f)
    }

    /**
     * Full-track PCM RMS Energy Curve + Autocorrelation Octave-Corrected BPM + 250ms Sub-Second Stutter/Chorus Detector.
     */
    suspend fun analyzeMusic(context: Context, uri: Uri): MusicItem = withContext(Dispatchers.IO) {
        val name = queryDisplayName(context, uri, "music.mp3")
        val mmr = MediaMetadataRetriever()
        val durSec: Float
        try {
            mmr.setDataSource(context, uri)
            durSec = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 120000L) / 1000f
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }

        var dropSec = (durSec * 0.25f).coerceIn(8f, max(8f, durSec - 15f))
        val detectedBeats = mutableListOf<Float>()
        val detectedTransients = mutableListOf<MusicTransient>()
        val detectedRapidBursts = mutableListOf<RapidBurstZone>()
        var energyCurve: List<Float> = emptyList()
        var tempoDensityCurve: List<Float> = emptyList()
        var tensionCurve: List<Float> = emptyList()
        var bpm = 116f

        try {
            val extractor = MediaExtractor()
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack >= 0 && format != null) {
                extractor.selectTrack(audioTrack)
                val mime = format.getString(MediaFormat.KEY_MIME)!!
                val codec = MediaCodec.createDecoderByType(mime)
                codec.configure(format, null, null, 0)
                codec.start()

                val maxSecSlots = min(600, max(30, durSec.toInt() + 1))
                val bucketRms = FloatArray(maxSecSlots)
                val bucketHigh = FloatArray(maxSecSlots)
                val bucketCounts = IntArray(maxSecSlots)
                // 3-Band 25ms Transient Micro-Frames: (timeSec, lowKick, midVocal, highSnareStrum)
                data class BandFrame(val t: Float, val low: Float, val mid: Float, val high: Float)
                val bandFrames = mutableListOf<BandFrame>()
                val info = MediaCodec.BufferInfo()
                var sawEos = false
                val scanLimitUs = min(600_000_000L, (durSec * 1_000_000L).toLong())
                var lpState = 0.0
                var prevSample = 0.0

                try {
                    while (!sawEos) {
                        val inIdx = codec.dequeueInputBuffer(5000)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(buf, 0)
                            val pts = extractor.sampleTime
                            if (sampleSize < 0 || pts > scanLimitUs) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 5000)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                val tSec = info.presentationTimeUs / 1_000_000f
                                val secIdx = tSec.toInt().coerceIn(0, maxSecSlots - 1)
                                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                var sumSq = 0.0
                                var lowSq = 0.0
                                var midSq = 0.0
                                var highSq = 0.0
                                val n = min(shortBuf.remaining(), 2048)
                                var k = 0
                                var cnt = 0
                                while (k < n) {
                                    val v = shortBuf.get(k) / 32768.0
                                    // 1st-order Low-Pass (~160Hz at decimated rate) for KICK "咚"
                                    lpState += 0.14 * (v - lpState)
                                    val high = v - prevSample // High-pass derivative for SNARE/STRUM "噠/刷琴"
                                    val mid = v - lpState - high * 0.5
                                    prevSample = v
                                    sumSq += v * v
                                    lowSq += lpState * lpState
                                    midSq += mid * mid
                                    highSq += high * high
                                    k += 4
                                    cnt++
                                }
                                if (cnt > 0) {
                                    val rms = sqrt(sumSq / cnt).toFloat()
                                    val lowRms = sqrt(lowSq / cnt).toFloat()
                                    val midRms = sqrt(midSq / cnt).toFloat()
                                    val highRms = sqrt(highSq / cnt).toFloat()
                                    bucketRms[secIdx] += rms
                                    bucketHigh[secIdx] += highRms
                                    bucketCounts[secIdx]++
                                    // Sub-sample ~40 frames/sec (25ms resolution) across entire track
                                    if (bandFrames.isEmpty() || tSec - bandFrames.last().t >= 0.024f) {
                                        bandFrames.add(BandFrame(tSec, lowRms, midRms, highRms))
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                } finally {
                    try { codec.stop() } catch (_: Exception) {}
                    try { codec.release() } catch (_: Exception) {}
                    try { extractor.release() } catch (_: Exception) {}
                }

                val rawEnergy = FloatArray(maxSecSlots) { i ->
                    if (bucketCounts[i] > 0) bucketRms[i] / bucketCounts[i] else 0f
                }
                val peakRms = rawEnergy.maxOrNull()?.coerceAtLeast(0.001f) ?: 1f
                energyCurve = rawEnergy.map { (it / peakRms).coerceIn(0f, 1f) }

                val limitS = min(maxSecSlots - 1, max(12, durSec.toInt() - 10))
                var bestIdx = min(15, limitS - 1)
                var bestVal = -1f
                for (i in 8 until limitS) {
                    val prevAvg = (energyCurve[i - 1] + energyCurve[i - 2] + energyCurve[i - 3]) / 3f
                    val score = energyCurve[i] * 0.65f + max(0f, energyCurve[i] - prevAvg) * 0.90f
                    if (score > bestVal) {
                        bestVal = score
                        bestIdx = i
                    }
                }
                dropSec = bestIdx.toFloat()

                // Adaptive Local Median Flux Transient Detection (ignores smooth vocal swells!)
                if (bandFrames.size >= 16) {
                    val nF = bandFrames.size
                    val kickFlux = FloatArray(nF)
                    val snareFlux = FloatArray(nF)
                    for (i in 1 until nF) {
                        val dLow = max(0f, bandFrames[i].low - bandFrames[i - 1].low)
                        val dMid = max(0f, bandFrames[i].mid - bandFrames[i - 1].mid)
                        val dHigh = max(0f, bandFrames[i].high - bandFrames[i - 1].high)
                        // Vocal rejection: if mid rises smoothly without sharp high/low attack, attenuate
                        val vocalMask = if (dMid > dHigh * 1.8f && dMid > dLow * 1.8f) 0.35f else 1.0f
                        kickFlux[i] = dLow
                        snareFlux[i] = dHigh * vocalMask
                    }

                    val maxKick = kickFlux.maxOrNull()?.coerceAtLeast(0.0005f) ?: 1f
                    val maxSnare = snareFlux.maxOrNull()?.coerceAtLeast(0.0005f) ?: 1f
                    val winHalf = 14 // ~0.7s adaptive local window
                    val minGapSec = 0.28f // crisp musical spacing (prevents 400-hit noise flood!)
                    val preCutOffsetSec = 0.035f // -35ms psychoacoustic visual pre-cut compensation!

                    for (i in 2 until nF - 2) {
                        val kVal = kickFlux[i]
                        val sVal = snareFlux[i]
                        val isKickPeak = kVal > kickFlux[i - 1] && kVal >= kickFlux[i + 1] && kVal > maxKick * 0.30f
                        val isSnarePeak = sVal > snareFlux[i - 1] && sVal >= snareFlux[i + 1] && sVal > maxSnare * 0.34f
                        if (!isKickPeak && !isSnarePeak) continue

                        val wStart = max(0, i - winHalf)
                        val wEnd = min(nF - 1, i + winHalf)
                        var kSum = 0f
                        var sSum = 0f
                        val wLen = max(1, wEnd - wStart + 1)
                        for (j in wStart..wEnd) {
                            kSum += kickFlux[j]
                            sSum += snareFlux[j]
                        }
                        val kLocalAvg = kSum / wLen
                        val sLocalAvg = sSum / wLen

                        val kRatio = if (isKickPeak && kLocalAvg > 0f) kVal / kLocalAvg else 0f
                        val sRatio = if (isSnarePeak && sLocalAvg > 0f) sVal / sLocalAvg else 0f

                        if (kRatio >= 2.95f || sRatio >= 3.20f) {
                            val tComp = max(0.05f, bandFrames[i].t - preCutOffsetSec)
                            val band = if (kRatio >= sRatio) "KICK" else "SNARE"
                            val strength = (max(kVal / maxKick, sVal / maxSnare) * 0.65f +
                                min(1f, max(kRatio, sRatio) / 5.5f) * 0.35f).coerceIn(0.35f, 1.0f)
                            if (detectedTransients.isEmpty() || tComp - detectedTransients.last().timeSec >= minGapSec) {
                                detectedTransients.add(MusicTransient((tComp * 100f).toInt() / 100f, strength, band))
                            } else if (strength > detectedTransients.last().strength) {
                                detectedTransients[detectedTransients.lastIndex] = MusicTransient((tComp * 100f).toInt() / 100f, strength, band)
                            }
                        }
                    }

                    // Detect TRUE Rapid-Burst "咚咚咚" Drum-Fill Zones (3 prominent hits >=0.65 within 0.26s..0.52s, >=10s apart!)
                    var bi = 0
                    var lastBurstSec = -20f
                    while (bi + 2 < detectedTransients.size && detectedRapidBursts.size < 6) {
                        val first = detectedTransients[bi]
                        if (first.strength >= 0.62f && first.timeSec - lastBurstSec >= 10.0f) {
                            val cluster = mutableListOf(first)
                            var bj = bi + 1
                            while (bj < detectedTransients.size && cluster.size < 4) {
                                val dt = detectedTransients[bj].timeSec - cluster.last().timeSec
                                if (dt in 0.25f..0.52f && detectedTransients[bj].strength >= 0.60f) {
                                    cluster.add(detectedTransients[bj])
                                    bj++
                                } else break
                            }
                            if (cluster.size >= 3) {
                                detectedRapidBursts.add(RapidBurstZone(first.timeSec, cluster.map { it.timeSec }))
                                lastBurstSec = cluster.last().timeSec
                                bi = bj
                                continue
                            }
                        }
                        bi++
                    }

                    // Autocorrelation Tempo Histogram (68..168 BPM) with Octave Half/Double Correction!
                    val strongHits = detectedTransients.filter { it.strength >= 0.45f && it.timeSec <= 120f }
                    if (strongHits.size >= 6) {
                        val bpmBins = FloatArray(102) // 68..169 BPM
                        for (i in strongHits.indices) {
                            for (j in i + 1 until min(strongHits.size, i + 10)) {
                                val dt = strongHits[j].timeSec - strongHits[i].timeSec
                                if (dt in 0.35f..3.6f) {
                                    // Test 1, 2, 3, 4 beat multiples
                                    for (mult in 1..4) {
                                        val candBpm = (60f * mult) / dt
                                        if (candBpm in 68f..168f) {
                                            val bIdx = (candBpm - 68f).roundToInt().coerceIn(0, 100)
                                            val w = (strongHits[i].strength * strongHits[j].strength) / mult.toFloat()
                                            bpmBins[bIdx] += w
                                            if (bIdx > 0) bpmBins[bIdx - 1] += w * 0.5f
                                            if (bIdx < 100) bpmBins[bIdx + 1] += w * 0.5f
                                        }
                                    }
                                }
                            }
                        }
                        var bestBin = 48
                        for (b in 0..100) {
                            if (bpmBins[b] > bpmBins[bestBin]) bestBin = b
                        }
                        var estBpm = 68f + bestBin
                        // Octave preference: travel editing feels most natural in 84..148 BPM
                        if (estBpm < 80f && estBpm * 2f <= 156f && bpmBins[(estBpm * 2f - 68f).toInt().coerceIn(0, 100)] >= bpmBins[bestBin] * 0.55f) {
                            estBpm *= 2f
                        } else if (estBpm > 152f && bpmBins[(estBpm * 0.5f - 68f).toInt().coerceIn(0, 100)] >= bpmBins[bestBin] * 0.60f) {
                            estBpm *= 0.5f
                        }
                        bpm = estBpm.coerceIn(72f, 166f)
                    }
                }

                // Quantify per-second Tempo Density (0=slow/calm -> 1=fast/dense hits)
                // and Emotional Tension (0=gentle/warm -> 1=passionate/energetic climax)
                val rawHigh = FloatArray(maxSecSlots) { i ->
                    if (bucketCounts[i] > 0) bucketHigh[i] / bucketCounts[i] else 0f
                }
                val peakHigh = rawHigh.maxOrNull()?.coerceAtLeast(0.0005f) ?: 1f
                val normHigh = rawHigh.map { (it / peakHigh).coerceIn(0f, 1f) }

                val tDensity = FloatArray(maxSecSlots) { sec ->
                    val hitsInWin = detectedTransients.count { tr -> tr.timeSec in (sec - 1.5f)..(sec + 1.5f) }
                    (hitsInWin / 7.5f).coerceIn(0f, 1f)
                }
                tempoDensityCurve = tDensity.toList()
                tensionCurve = List(maxSecSlots) { sec ->
                    val e = energyCurve.getOrElse(sec) { 0.5f }
                    val h = normHigh.getOrElse(sec) { 0.3f }
                    val d = tDensity[sec]
                    (e * 0.55f + h * 0.25f + d * 0.20f).coerceIn(0f, 1f)
                }

                // Populate beats with real strong transients (fallback to BPM grid if quiet ambient track)
                val realBeatTimes = detectedTransients.filter { it.strength >= 0.42f }.map { it.timeSec }
                if (realBeatTimes.size >= 10) {
                    detectedBeats.addAll(realBeatTimes)
                } else {
                    val beatStep = 60f / bpm
                    var t = dropSec % beatStep
                    while (t < durSec) {
                        detectedBeats.add((t * 100f).toInt() / 100f)
                        t += beatStep
                    }
                }
            }
        } catch (_: Exception) {
            val beatStep = 60f / bpm
            var t = 0f
            while (t < durSec) {
                detectedBeats.add((t * 100f).toInt() / 100f)
                t += beatStep
            }
        }

        // Compute Musical Breathing Structure: Intro End, Pre-Drop Inhale Silence, Outro Start & 8-Beat Phrase Points!
        var introEndSec = min(12f, durSec * 0.14f)
        var outroStartSec = max(durSec * 0.84f, durSec - 16f)
        var preDropBreathSec = -1f
        val phrasePoints = mutableListOf<Float>()
        if (energyCurve.size >= 12) {
            val peakE = energyCurve.maxOrNull()?.coerceAtLeast(0.2f) ?: 1f
            val firstHigh = energyCurve.indexOfFirst { it >= peakE * 0.58f }
            if (firstHigh in 4..20) introEndSec = firstHigh.toFloat()

            // Pre-Drop Quiet Inhale (energy dip 0.4..2.2s before chorus drop!)
            val dIdx = dropSec.toInt().coerceIn(3, energyCurve.lastIndex)
            val preStart = (dIdx - 2).coerceAtLeast(1)
            val preMinIdx = (preStart until dIdx).minByOrNull { energyCurve[it] }
            if (preMinIdx != null && energyCurve[preMinIdx] <= energyCurve[dIdx] * 0.78f) {
                preDropBreathSec = preMinIdx.toFloat()
            }

            // Outro Decay Start
            val lastHigh = energyCurve.indexOfLast { it >= peakE * 0.50f }
            if (lastHigh in (energyCurve.size * 0.70).toInt()..(energyCurve.lastIndex - 3)) {
                outroStartSec = lastHigh.toFloat()
            }
        }
        val phraseStep = (60f / bpm.coerceIn(70f, 170f)) * 8f // 8-beat (2-bar) musical phrase breathing cycle
        var pCur = phraseStep
        while (pCur < durSec - 2f) {
            val snappedP = detectedBeats.minByOrNull { abs(it - pCur) }?.takeIf { abs(it - pCur) <= 0.65f } ?: pCur
            phrasePoints.add((snappedP * 100f).toInt() / 100f)
            pCur += phraseStep
        }

        // Compute Advanced Musical Cut Cues:
        // 1. Strong Downbeats (重拍 — highest-strength bar-1 kick hits!)
        val strongDownbeats = detectedTransients
            .filter { it.strength >= 0.68f && it.band == "KICK" }
            .map { it.timeSec }

        // 2. Pause / Stutter Points (卡頓點 — sudden >=38% energy drop anywhere in song!)
        val pauseStutterPoints = mutableListOf<Float>()
        // 3. Dynamic Loud<->Soft Shifts (大小聲轉換點 — >=32% 2s-window energy jump or drop!)
        val dynamicShiftPoints = mutableListOf<Float>()
        if (energyCurve.size >= 8) {
            for (s in 2 until energyCurve.size - 2) {
                val prevAvg = (energyCurve[s - 2] + energyCurve[s - 1]) * 0.5f
                val cur = energyCurve[s]
                val nextAvg = (energyCurve[s + 1] + energyCurve[s + 2]) * 0.5f
                if (prevAvg >= 0.32f && cur <= prevAvg * 0.62f && nextAvg >= cur * 1.35f) {
                    if (pauseStutterPoints.isEmpty() || (s - pauseStutterPoints.last()) >= 4.0f) {
                        pauseStutterPoints.add(s.toFloat())
                    }
                }
                if (abs(nextAvg - prevAvg) >= 0.32f) {
                    if (dynamicShiftPoints.isEmpty() || (s - dynamicShiftPoints.last()) >= 5.0f) {
                        dynamicShiftPoints.add(s.toFloat())
                    }
                }
            }
        }

        // Compute AI-Recommended Color-Coded Song Start Points (3..5 musical entry candidates!)
        fun bestEndAfter(startS: Float): Float {
            val targetEnd = (startS + 60f).coerceAtMost(durSec)
            val snapPhrase = phrasePoints.firstOrNull { it >= startS + 25f && abs(it - targetEnd) <= 12f }
            return (snapPhrase ?: if (outroStartSec > startS + 20f) outroStartSec else targetEnd)
                .coerceIn(min(durSec, startS + 10f), durSec)
        }
        val startSuggestions = mutableListOf<com.travelaieditor.nativeapp.model.MusicStartSuggestion>()
        fun addSuggestion(startS: Float, label: String, reason: String, colorHex: Long) {
            val clamped = startS.coerceIn(0f, max(0f, durSec - 10f))
            if (startSuggestions.none { abs(it.startSec - clamped) < 5.5f }) {
                startSuggestions.add(
                    com.travelaieditor.nativeapp.model.MusicStartSuggestion(
                        startSec = (clamped * 10f).toInt() / 10f,
                        suggestedEndSec = (bestEndAfter(clamped) * 10f).toInt() / 10f,
                        label = label,
                        reason = reason,
                        colorHex = colorHex
                    )
                )
            }
        }
        // 🟢 1. Natural Intro Entry
        val firstAudible = energyCurve.indexOfFirst { it >= 0.14f }.takeIf { it in 0..8 }?.toFloat() ?: 0f
        addSuggestion(firstAudible, "自然前奏", "從前奏淡入，適合完整故事敘事", 0xFF34D399)
        // 🟡 2. Chorus / Pre-Drop Climax Entry
        val chorusStart = if (preDropBreathSec > 2f) preDropBreathSec else (dropSec - 1.5f).coerceAtLeast(0f)
        addSuggestion(chorusStart, "副歌爆發", "進高潮前呼吸點切入，前3秒最吸睛", 0xFFFBBF24)
        // 🔵 3. Verse / Dynamic Shift Entry
        val shiftStart = dynamicShiftPoints.firstOrNull { it in 6f..(durSec * 0.72f) }
            ?: introEndSec.coerceIn(4f, max(5f, durSec * 0.5f))
        addSuggestion(shiftStart, "旋律轉折", "主歌進拍或大小聲轉折點，過渡自然", 0xFF38BDF8)
        // 🟣 4. Heavy Downbeat / Rapid-Burst Entry
        val beatStart = detectedRapidBursts.firstOrNull()?.startSec
            ?: strongDownbeats.firstOrNull { it >= 10f && it <= durSec * 0.78f }
        if (beatStart != null) {
            addSuggestion(beatStart, "重拍節奏", "鼓點最紮實的段落，適合動感快剪", 0xFFA78BFA)
        }
        // 🟠 5. Warm Mid-Song Bridge Entry (great for 2nd segment chaining!)
        val midPhrase = phrasePoints.firstOrNull { it in (durSec * 0.42f)..(durSec * 0.72f) }
        if (midPhrase != null) {
            addSuggestion(midPhrase, "中段延伸", "樂句呼吸完整，適合接續或溫柔中段", 0xFFFB923C)
        }

        // Auto-classify song mood label from BPM + average tension + rapid bursts
        val avgTension = if (tensionCurve.isNotEmpty()) tensionCurve.average().toFloat() else 0.5f
        val moodLabel = when {
            bpm >= 126f || detectedRapidBursts.size >= 2 -> "🥁 動感節拍"
            avgTension >= 0.62f && (dropSec > 18f) -> "🎬 史詩漸強"
            bpm in 102f..125f -> "🎸 輕快旅拍"
            else -> "🎹 溫柔抒情"
        }

        MusicItem(
            uri = uri,
            displayName = name,
            durationSec = durSec,
            bpm = bpm,
            dropSec = dropSec,
            beats = detectedBeats,
            energyCurve = energyCurve,
            tempoDensityCurve = tempoDensityCurve,
            tensionCurve = tensionCurve,
            transients = detectedTransients,
            rapidBursts = detectedRapidBursts,
            phrasePoints = phrasePoints,
            preDropBreathSec = preDropBreathSec,
            introEndSec = introEndSec,
            outroStartSec = outroStartSec,
            strongDownbeats = strongDownbeats,
            pauseStutterPoints = pauseStutterPoints,
            dynamicShiftPoints = dynamicShiftPoints,
            startSuggestions = startSuggestions.sortedBy { it.startSec },
            moodLabel = moodLabel
        )
    }
}
