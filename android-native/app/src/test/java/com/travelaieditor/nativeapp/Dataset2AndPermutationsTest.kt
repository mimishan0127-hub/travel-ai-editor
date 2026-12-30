package com.travelaieditor.nativeapp

import android.net.Uri
import com.travelaieditor.nativeapp.engine.AudioMixerStudioEngine
import com.travelaieditor.nativeapp.engine.ChapterStoryPlanner
import com.travelaieditor.nativeapp.engine.EditorBrain
import com.travelaieditor.nativeapp.engine.MusicAnalyzerV7
import com.travelaieditor.nativeapp.engine.SelfReviewEngineV7
import com.travelaieditor.nativeapp.engine.VideoExporter
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ClipMicroSample
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.CutCueTier
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicPlan
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.PersonRole
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import java.io.File
import kotlin.math.abs

/**
 * v16.8 Dataset 2 (測試剪輯1 — 26x 4K60fps DJI Mimo Katsuo-ji clips + real アノマリー(Anomaly) MP3)
 * Full-Permutation Stress Benchmark + v16.7/v16.8 Math Regression Tests!
 */
class Dataset2AndPermutationsTest {

    private val dataset2Dir = File(
        "C:/Users/admin/.gemini/antigravity/brain/1e1d9bfc-1508-4023-b054-dc5c66b6a7ad/scratch/dataset2_extracted"
    )

    private val dummyUri: Uri by lazy { Mockito.mock(Uri::class.java) }

    @Test
    fun testV168_AudioSoftKneeLimiterAndEffectiveExportDurationMath() {
        // 1. Continuous soft-knee limiter check: no 0.194 discontinuity around 0.90..0.95!
        val n = 44100 // 1 sec stereo
        val ramp = FloatArray(n * 2)
        for (f in 0 until n) {
            val v = if (f in 20000..24000) 0.85f + ((f - 20000) / 4000f) * 0.25f else 0.5f
            ramp[f * 2] = v
            ramp[f * 2 + 1] = v
        }
        val mixed = AudioMixerStudioEngine.mixTracksWithCrossfade(listOf(ramp), xfadeFrames = 4410, sampleRate = 44100)
        var maxStep = 0f
        for (f in 20001..23999) {
            val d = abs(mixed[f * 2] - mixed[(f - 1) * 2])
            if (d > maxStep) maxStep = d
        }
        assertTrue("Continuous soft-knee limiter must have zero step click (maxStep=$maxStep)", maxStep < 0.005f)
        assertTrue("Single-track mix must apply intro fade-in (start=${mixed[0]})", abs(mixed[0]) < 0.01f)
        assertTrue("Single-track mix must apply outro fade-out (end=${mixed[mixed.size - 2]})", abs(mixed[mixed.size - 2]) < 0.01f)

        // 2. VideoExporter.effectiveExportDurationSec check for hero_slowmo, speed>2x, and safeMode
        val cSlow = TimelineClip(
            selectId = "s1", videoId = "v1", uri = dummyUri, displayName = "c1",
            sourceDurationSec = 10f, inSec = 0f, outSec = 3.0f, speed = 1.0f, speedRamp = "hero_slowmo"
        )
        val doc = TimelineDoc(speedRampEnabled = true)
        val slowDur = VideoExporter.effectiveExportDurationSec(cSlow, doc, safeMode = false)
        val safeDur = VideoExporter.effectiveExportDurationSec(cSlow, doc, safeMode = true)
        assertTrue("hero_slowmo on 3.0s clip should be ~3.92s (got $slowDur)", slowDur in 3.80f..4.05f)
        assertTrue("safeMode must return rawDurationSec 3.0s (got $safeDur)", abs(safeDur - 3.0f) < 0.01f)
    }

    @Test
    fun runDataset2FullPermutationBenchmark() = runBlocking {
        val songFile = File(dataset2Dir, "anomaly_song_frames.json")
        val vidFile = File(dataset2Dir, "dataset2_videos.json")
        if (!songFile.exists() || !vidFile.exists()) {
            println("Dataset2 extracted files not present; skipping local Dataset 2 benchmark.")
            return@runBlocking
        }

        // 1. Run REAL Kotlin MusicAnalyzerV7.analyzeFrames on 【Official Music Video】アノマリー(Anomaly) feat.沖石.mp3!
        val songObj = JSONObject(songFile.readText(Charsets.UTF_8))
        val songName = songObj.getString("name")
        val songDur = songObj.getDouble("durationSec").toFloat()
        val fArr = songObj.getJSONArray("frames")
        val frames = ArrayList<MusicAnalyzerV7.FrameFeatures>(fArr.length())
        for (i in 0 until fArr.length()) {
            val fo = fArr.getJSONObject(i)
            frames.add(
                MusicAnalyzerV7.FrameFeatures(
                    timeSec = fo.getDouble("t").toFloat(),
                    totalRms = fo.getDouble("rms").toFloat(),
                    lowBand = fo.getDouble("low").toFloat(),
                    midBand = fo.getDouble("mid").toFloat(),
                    highBand = fo.getDouble("high").toFloat(),
                    zcr = fo.getDouble("zcr").toFloat(),
                    pitchHint = 0.5f
                )
            )
        }
        val core = MusicAnalyzerV7.analyzeFrames(frames, songDur)
        val musicItem = MusicItem(
            id = "anomaly_mp3",
            uri = dummyUri,
            displayName = songName,
            durationSec = songDur,
            bpm = core.bpm,
            dropSec = core.dropSec,
            beats = core.beats,
            energyCurve = core.energyCurve,
            tempoDensityCurve = core.tempoDensityCurve,
            tensionCurve = core.tensionCurve,
            vocalCurve = core.vocalCurve,
            drumCurve = core.drumCurve,
            pitchTensionCurve = core.pitchTensionCurve,
            lufsCurve = core.lufsCurve,
            transients = core.transients,
            rapidBursts = core.rapidBursts,
            phrasePoints = core.phrasePoints,
            preDropBreathSec = core.preDropBreathSec,
            introEndSec = core.introEndSec,
            outroStartSec = core.outroStartSec,
            strongDownbeats = core.strongDownbeats,
            pauseStutterPoints = core.pauseStutterPoints,
            dynamicShiftPoints = core.dynamicShiftPoints,
            cutCues = core.cutCues,
            sections = core.sections,
            startSuggestions = core.startSuggestions,
            moodLabel = core.moodLabel
        )
        val sCueCnt = core.cutCues.count { it.tier == CutCueTier.S_CLIMAX }
        val aCueCnt = core.cutCues.count { it.tier == CutCueTier.A_PHRASE }
        val bCueCnt = core.cutCues.count { it.tier == CutCueTier.B_BEAT }
        println("=== DATASET 2 REAL MUSIC ANALYSIS: $songName ===")
        println("BPM=${"%.1f".format(core.bpm)} | dur=${"%.1f".format(songDur)}s | drop=${"%.1f".format(core.dropSec)}s | introEnd=${"%.1f".format(core.introEndSec)}s | outroStart=${"%.1f".format(core.outroStartSec)}s | mood=${core.moodLabel}")
        println("CUES: S=$sCueCnt A=$aCueCnt B=$bCueCnt | sections=${core.sections.size} | stutters=${core.pauseStutterPoints.size}")
        assertTrue("Detected BPM should be valid 65..185 (got ${core.bpm})", core.bpm in 65f..185f)
        assertTrue("Real song must detect S/A cut cues (S=$sCueCnt A=$aCueCnt)", sCueCnt + aCueCnt >= 15)

        // Verify Auto-Remix outro never overlaps chorus!
        val remix60 = MusicAnalyzerV7.buildAutoRemixSegments(musicItem, 60f)
        if (remix60.size >= 3) {
            assertTrue(
                "Auto-Remix outro (${remix60[2].startSec}s) must start strictly after chorus end (${remix60[1].endSec}s)",
                remix60[2].startSec >= remix60[1].endSec + 0.9f
            )
        }

        // 2. Build realistic SelectClips from all 26 real 4K 60fps DJI Mimo Katsuo-ji videos (including multi-slice long takes!)
        val vArr = JSONArray(vidFile.readText(Charsets.UTF_8))
        val selects = mutableListOf<SelectClip>()
        val baseTs = 1737507880000L // 2025-01-22 09:04:40
        for (i in 0 until vArr.length()) {
            val vo = vArr.getJSONObject(i)
            val idx = vo.getInt("index")
            val name = vo.getString("name")
            val dur = vo.getDouble("durationSec").toFloat()
            val luma = vo.getDouble("avgLuma").toFloat()
            val warm = vo.getDouble("avgWarmth").toFloat()
            val mot = vo.getDouble("avgMotion").toFloat()

            // Model real Katsuo-ji content distribution observed from thumbnails:
            // V01: masked couple at bus terminal; V08/V22/etc.: couple hero & postcard stamping; others: temple, fountain, daruma, shrine signs
            val isPerson = idx in setOf(1, 4, 8, 11, 14, 18, 20, 22, 24, 26)
            val isMaskWalk = idx == 1 || idx == 4
            val isStampAction = idx == 22 || idx == 14
            val isSign = idx == 15 || idx == 7 || idx == 19
            val isCroppedEdgeCase = idx == 4 // simulated leading cropped head edge case
            val slicesForVid = when {
                dur >= 30f -> 3
                dur >= 16f -> 2
                else -> 1
            }
            val spanPerSlice = (dur - 1.4f) / slicesForVid
            for (s in 0 until slicesForVid) {
                val inS = (0.7f + s * spanPerSlice).coerceIn(0.5f, dur - 2.0f)
                val outS = (inS + minOf(6.2f, spanPerSlice - 0.3f)).coerceAtMost(dur - 0.5f)
                val pk = (inS + outS) * 0.5f
                val micro = mutableListOf<ClipMicroSample>()
                var t = inS
                while (t <= outS + 0.01f) {
                    val badHead = isCroppedEdgeCase && t < inS + 0.6f
                    micro.add(
                        ClipMicroSample(
                            tSec = (t * 10f).toInt() / 10f,
                            luma = luma,
                            focusX = if (isPerson) 0.48f else 0.50f,
                            faceCropped = badHead,
                            headCut = badHead,
                            faceAreaRatio = if (isPerson) 0.14f else 0f
                        )
                    )
                    t += 0.10f
                }
                val aesthetic = (0.68f + (if (!isMaskWalk) 0.08f else -0.06f) + (if (s == 0) 0.05f else 0f) + ((idx % 4) * 0.02f)).coerceIn(0.55f, 0.92f)
                val semSig = List(64) { dim ->
                    val angle = (idx * 17 + s * 7 + dim * 13) * 0.19
                    kotlin.math.sin(angle).toFloat()
                }
                selects.add(
                    SelectClip(
                        id = "d2_v${idx}_s$s",
                        videoId = "d2_vid_$idx",
                        uri = dummyUri,
                        displayName = name,
                        sourceDurationSec = dur,
                        inSec = inS,
                        outSec = outS,
                        stableInSec = inS,
                        stableOutSec = outS,
                        capturedAtMs = baseTs + idx * 320_000L,
                        colorTag = if (aesthetic >= 0.78f) ColorTag.RED else if (isPerson) ColorTag.BLUE else ColorTag.GREEN,
                        rollType = if (isPerson) "A" else "B",
                        qualityScore = aesthetic,
                        highlightScore = aesthetic,
                        motionScore = mot.coerceIn(0.15f, 0.85f),
                        peakSec = pk,
                        coreStartSec = (pk - 0.7f).coerceAtLeast(inS),
                        coreEndSec = (pk + 0.7f).coerceAtMost(outS),
                        actionHoldEndSec = if (isStampAction) (pk + 1.1f).coerceAtMost(outS) else (pk + 0.7f).coerceAtMost(outS),
                        colorTemp = warm,
                        shotScale = when {
                            isStampAction -> ShotScale.CLOSE_UP
                            isPerson -> ShotScale.MEDIUM
                            idx % 3 == 0 -> ShotScale.WIDE
                            else -> ShotScale.MEDIUM
                        },
                        lightingMood = LightingMood.DAYLIGHT,
                        hasPeople = isPerson,
                        hasSpeech = isPerson && idx % 2 == 0,
                        personRole = if (isPerson) PersonRole.PROTAGONIST else PersonRole.NONE,
                        faceAreaRatio = if (isPerson) 0.14f else 0f,
                        semanticSig = semSig,
                        subjectType = when {
                            isStampAction -> SubjectType.FOOD_SHOP
                            isPerson -> SubjectType.PEOPLE_INTERACTION
                            isSign -> SubjectType.ARCHITECTURE_LANDMARK
                            else -> SubjectType.NATURE_SCENERY
                        },
                        summary = "勝尾寺實拍 #$idx",
                        aestheticScore = aesthetic,
                        nimaScore10 = aesthetic * 9.5f,
                        detectedSignText = if (isSign) "一願不動尊" else "",
                        hasActionPose = isStampAction,
                        captureFps = 59.94f,
                        sceneGroupId = (idx - 1) / 5,
                        dayIndex = 0,
                        personBehaviorTag = if (isMaskWalk) "MASK_WALK" else if (isPerson) "SMILE_POSE" else "NONE",
                        isGroupHero = idx == 8 || idx == 20,
                        emotionalEnergy = if (idx == 8 || isStampAction) 0.82f else 0.58f,
                        storyRole = when {
                            idx == 1 -> "CHAPTER_BRIDGE"
                            idx == 8 || isStampAction -> "CLIMAX"
                            idx == 25 -> "OUTRO"
                            else -> "EXPERIENCE"
                        },
                        faceCroppedRatio = if (isCroppedEdgeCase) 0.12f else 0f,
                        headCutRatio = if (isCroppedEdgeCase) 0.12f else 0f,
                        microSamples = micro
                    )
                )
            }
        }
        val gradeMap = ChapterStoryPlanner.computeStratifiedGrades(selects)
        println("=== DATASET 2 GRADED POOL: ${selects.size} slices (${gradeMap.values.count { it.name.startsWith("S") }} S-Grade) from 26x 4K60fps DJI videos ===")

        data class PermCase(
            val label: String,
            val targetSec: Int,
            val peopleBias: Float,
            val theme: ContentTheme,
            val hook: HookStyle,
            val beatMode: BeatCutMode,
            val pacing: PacingDensity,
            val aspect: AspectRatioMode,
            val orderBias: Float,
            val useMusic: Boolean,
            val autoRemix: Boolean
        )
        val matrix = listOf(
            PermCase("D2_15s_0p_Attraction_9x16_Smooth", 15, 0.0f, ContentTheme.ATTRACTION_GUIDE, HookStyle.VISUAL, BeatCutMode.SMOOTH, PacingDensity.RELAXED, AspectRatioMode.PORTRAIT_9_16, 0.50f, true, false),
            PermCase("D2_30s_25p_Travel_Chrono_Stutter", 30, 0.25f, ContentTheme.TRAVEL_VLOG, HookStyle.CHRONOLOGICAL, BeatCutMode.DYNAMIC_STUTTER, PacingDensity.BALANCED, AspectRatioMode.LANDSCAPE_16_9, 0.20f, true, false),
            PermCase("D2_30s_50p_Food_Visual_Drum", 30, 0.50f, ContentTheme.FOOD_EXPLORE, HookStyle.VISUAL, BeatCutMode.DRUM_HITS, PacingDensity.DYNAMIC, AspectRatioMode.PORTRAIT_9_16, 0.55f, true, false),
            PermCase("D2_30s_50p_NoMusic_Diegetic", 30, 0.50f, ContentTheme.TRAVEL_VLOG, HookStyle.CHRONOLOGICAL, BeatCutMode.SMOOTH, PacingDensity.BALANCED, AspectRatioMode.LANDSCAPE_16_9, 0.30f, false, false),
            PermCase("D2_45s_75p_Friends_MV_Rapid", 45, 0.75f, ContentTheme.FRIENDS_HANGOUT, HookStyle.MONTAGE_TEASER, BeatCutMode.RAPID_BURST, PacingDensity.MUSIC_DRIVEN, AspectRatioMode.PORTRAIT_9_16, 0.90f, true, false),
            PermCase("D2_60s_40p_Travel_AutoRemix_Stutter", 60, 0.40f, ContentTheme.TRAVEL_VLOG, HookStyle.CHRONOLOGICAL, BeatCutMode.DYNAMIC_STUTTER, PacingDensity.BALANCED, AspectRatioMode.LANDSCAPE_16_9, 0.35f, true, true),
            PermCase("D2_60s_65p_Event_Visual_Drum", 60, 0.65f, ContentTheme.EVENT_RECORD, HookStyle.VISUAL, BeatCutMode.DRUM_HITS, PacingDensity.DYNAMIC, AspectRatioMode.PORTRAIT_9_16, 0.50f, true, false),
            PermCase("D2_90s_35p_Attraction_UltraSlow", 90, 0.35f, ContentTheme.ATTRACTION_GUIDE, HookStyle.CHRONOLOGICAL, BeatCutMode.SMOOTH, PacingDensity.ULTRA_SLOW, AspectRatioMode.LANDSCAPE_16_9, 0.25f, true, false),
            PermCase("D2_180s_45p_FullSong_Stutter", 180, 0.45f, ContentTheme.TRAVEL_VLOG, HookStyle.CHRONOLOGICAL, BeatCutMode.DYNAMIC_STUTTER, PacingDensity.BALANCED, AspectRatioMode.LANDSCAPE_16_9, 0.30f, true, false)
        )

        println("=== DATASET 2 (測試剪輯1) 9-PERMUTATION REAL MATRIX ===")
        for (sc in matrix) {
            val doc0 = TimelineDoc(
                projectName = sc.label,
                theme = sc.theme,
                hookStyle = sc.hook,
                aspectRatio = sc.aspect,
                targetDurationSec = sc.targetSec,
                peopleFocusBias = sc.peopleBias,
                highlightOrderBias = sc.orderBias,
                beatCutMode = sc.beatMode,
                pacingDensity = sc.pacing,
                autoRemixMusicEnabled = sc.autoRemix,
                musicPlan = MusicPlan(
                    musicItem = if (sc.useMusic) musicItem else null,
                    startOffsetSec = 0f
                )
            )
            val out = EditorBrain.runSixStageDirectorPipeline(
                context = null,
                current = doc0,
                selects = selects,
                musicList = if (sc.useMusic) listOf(musicItem) else emptyList(),
                onStage = {}
            )
            val rep = out.diagnosticReport
            val audit050 = SelfReviewEngineV7.auditFullFilmAt050s(out)
            val sCnt = out.clips.count { it.matchedCueTier.startsWith("S_") }
            val aCnt = out.clips.count { it.matchedCueTier.startsWith("A_") }
            val bCnt = out.clips.count { it.matchedCueTier.startsWith("B_") }
            val maxErr = out.clips.maxOfOrNull { it.cutErrorMs } ?: 0
            val avgErr = rep?.avgCutErrorMs ?: 0
            val dupCnt = rep?.adjSemanticDupCount ?: 0
            println(
                "[${sc.label}] SCORE=${out.reviewScore}/100 (r=${out.reviewRounds}) | clips=${out.clips.size} | " +
                    "play=${"%.1f".format(out.totalPlaySec)}s | S=$sCnt A=$aCnt B=$bCnt | " +
                    "err=${avgErr}ms(max $maxErr) | dup=$dupCnt | " +
                    "clean=${audit050.cleanFramePct}% seam=${audit050.seamSmoothPct}% " +
                    "ppl=${audit050.timeWeightedPeoplePct}%(tgt ${(sc.peopleBias * 100).toInt()}%) def=${audit050.defectClipIndices}"
            )
            assertTrue("${sc.label} must produce clips", out.clips.isNotEmpty())
            assertTrue("${sc.label} must have clean framing >= 95% (got ${audit050.cleanFramePct}%)", audit050.cleanFramePct >= 95)
            if (sc.useMusic) {
                assertTrue("${sc.label} avgCutErrorMs must be <= 45ms (got ${avgErr}ms)", avgErr <= 45)
            }
        }
    }
}
