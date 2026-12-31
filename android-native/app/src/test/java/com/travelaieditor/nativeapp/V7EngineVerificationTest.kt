package com.travelaieditor.nativeapp

import android.net.Uri
import com.travelaieditor.nativeapp.engine.AnalysisCacheStore
import com.travelaieditor.nativeapp.engine.BeatCutPlannerV7
import com.travelaieditor.nativeapp.engine.ChapterStoryPlanner
import com.travelaieditor.nativeapp.engine.MediaAnalyzer
import com.travelaieditor.nativeapp.engine.MusicAnalyzerV7
import com.travelaieditor.nativeapp.engine.SelfReviewEngineV7
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ClipLockLevel
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.CutCueTier
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicPlan
import com.travelaieditor.nativeapp.model.MusicalCutCue
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import kotlin.math.abs

class V7EngineVerificationTest {

    private val dummyUri: Uri = Mockito.mock(Uri::class.java)

    private fun buildSyntheticMusicFrames(durSec: Float = 45f): List<MusicAnalyzerV7.FrameFeatures> {
        val frames = mutableListOf<MusicAnalyzerV7.FrameFeatures>()
        val n = (durSec / MusicAnalyzerV7.FRAME_HOP_SEC).toInt()
        for (i in 0 until n) {
            val t = i * MusicAnalyzerV7.FRAME_HOP_SEC
            // 120 BPM = beat every 0.50s (every 25 frames), bar-1 every 2.0s (every 100 frames)
            val isBeat = (i % 25 == 0)
            val isDownbeat = (i % 100 == 0)
            val inQuietIntro = t < 8.0f
            val inSilenceDrop = t in 14.20f..14.60f
            val inChorus = t >= 24.36f && t < 38.0f
            val isVocalClimax = t in 30.40f..30.80f

            val baseLevel = when {
                inSilenceDrop -> 0.04f
                inQuietIntro -> 0.22f
                inChorus -> 0.78f
                else -> 0.48f
            }
            val kick = when {
                inSilenceDrop -> 0.02f
                isDownbeat -> baseLevel * 1.45f
                isBeat -> baseLevel * 1.10f
                else -> baseLevel * 0.35f
            }
            val mid = when {
                inSilenceDrop -> 0.02f
                isVocalClimax -> 0.92f
                inChorus -> 0.62f
                else -> baseLevel * 0.55f
            }
            val high = if (isBeat && !isDownbeat && !inSilenceDrop) baseLevel * 0.85f else baseLevel * 0.28f
            val pitch = if (isVocalClimax) 0.92f else if (inChorus) 0.45f else 0.20f

            frames.add(
                MusicAnalyzerV7.FrameFeatures(
                    timeSec = t,
                    totalRms = (kick + mid + high) / 3f,
                    lowBand = kick,
                    midBand = mid,
                    highBand = high,
                    zcr = 0.08f,
                    pitchHint = pitch
                )
            )
        }
        return frames
    }

    @Test
    fun testMusicAnalyzerV7_HighResSubSecondStutterAndAutoRemix() {
        val frames = buildSyntheticMusicFrames(45f)
        val res = MusicAnalyzerV7.analyzeFrames(frames, 45f)

        assertTrue("BPM should be detected near 120 BPM, got ${res.bpm}", res.bpm in 114f..126f)
        assertTrue("v7 cutCues should be non-empty", res.cutCues.size >= 15)
        assertTrue("S-tier cues should exist", res.cutCues.any { it.tier == CutCueTier.S_CLIMAX })
        assertTrue("A-tier cues should exist", res.cutCues.any { it.tier == CutCueTier.A_PHRASE })
        assertTrue("Vocal & LUFS 4Hz curves should be populated", res.vocalCurve.size >= 100 && res.lufsCurve.size >= 100)
        assertTrue("Sections should be segmented", res.sections.size >= 3)

        // Verify sub-second precision: silence-drop return near 14.60s (NOT whole integer 14.0 or 15.0!)
        val hasNearStutter = res.pauseStutterPoints.any { abs(it - 14.60f) <= 0.35f }
        assertTrue("Expected sub-second stutter near 14.60s, got ${res.pauseStutterPoints}", hasNearStutter)

        // Verify Auto-Remix on a 180s song targeting 45s
        val longMusic = MusicItem(
            uri = dummyUri,
            displayName = "long_song.mp3",
            durationSec = 180f,
            bpm = res.bpm,
            dropSec = 68f,
            introEndSec = 10f,
            outroStartSec = 162f,
            strongDownbeats = (0..88).map { it * 2.0f }
        )
        val remixSegs = MusicAnalyzerV7.buildAutoRemixSegments(longMusic, 45f)
        assertTrue("Auto-Remix should create 2..3 seamless segments for 180s->45s", remixSegs.size in 2..3)
    }

    @Test
    fun testBeatCutPlannerV7_DynamicStutterHitsAutomaticCuesAndProtectsHardLock() {
        val cues = listOf(
            MusicalCutCue(2.40f, CutCueTier.A_PHRASE, "downbeat", 0.85f),
            MusicalCutCue(5.24f, CutCueTier.S_CLIMAX, "stutter_return", 0.98f),
            MusicalCutCue(8.12f, CutCueTier.S_CLIMAX, "dynamic_shift", 0.95f),
            MusicalCutCue(11.00f, CutCueTier.A_PHRASE, "downbeat", 0.85f),
            MusicalCutCue(14.62f, CutCueTier.S_CLIMAX, "drop", 1.0f),
            MusicalCutCue(17.50f, CutCueTier.B_BEAT, "beat", 0.72f),
            MusicalCutCue(20.40f, CutCueTier.A_PHRASE, "phrase", 0.88f)
        )
        val music = MusicItem(
            uri = dummyUri,
            displayName = "test.mp3",
            durationSec = 40f,
            bpm = 120f,
            dropSec = 14.62f,
            cutCues = cues
        )

        val clips = (0 until 6).map { i ->
            TimelineClip(
                selectId = "s$i",
                videoId = "v$i",
                uri = dummyUri,
                displayName = "clip_$i.mp4",
                sourceDurationSec = 10f,
                inSec = 1.0f,
                outSec = 4.2f,
                coreStartSec = 2.0f,
                coreEndSec = 3.0f,
                actionHoldEndSec = 3.2f,
                shotScale = if (i % 2 == 0) ShotScale.WIDE else ShotScale.CLOSE_UP,
                locked = (i == 2),
                lockLevel = if (i == 2) ClipLockLevel.HARD_USER else ClipLockLevel.NONE,
                transitionIn = if (i == 3) "cross_dissolve" else "hard_cut",
                transitionDurSec = 0.60f
            )
        }

        val doc = TimelineDoc(
            targetDurationSec = 20,
            beatCutMode = BeatCutMode.DYNAMIC_STUTTER,
            pacingDensity = PacingDensity.BALANCED,
            musicPlan = MusicPlan(musicItem = music),
            clips = clips
        )

        val planned = BeatCutPlannerV7.planGlobalBeatCuts(doc, listOf(music), 20f)
        assertTrue("Global DP should align clips to cues", planned.alignedCuts >= 3)
        assertTrue("DYNAMIC_STUTTER should hit automatic S-tier cues", planned.sTierHits >= 1)
        assertTrue("Average cut error should be tight (<120ms), got ${planned.avgCutErrorMs}ms", planned.avgCutErrorMs <= 120)

        // Verify Hard-Locked clip #2 was NOT modified at all!
        val lockedAfter = planned.timeline.clips[2]
        assertEquals(1.0f, lockedAfter.inSec, 0.001f)
        assertEquals(4.2f, lockedAfter.outSec, 0.001f)
    }

    @Test
    fun testSelfReviewEngineV7_MonotonicImprovementAndHardLockSafety() {
        val music = MusicItem(
            uri = dummyUri,
            displayName = "test.mp3",
            durationSec = 40f,
            bpm = 120f,
            dropSec = 10f,
            cutCues = (1..15).map { i ->
                MusicalCutCue(i * 2.0f, if (i % 4 == 0) CutCueTier.S_CLIMAX else CutCueTier.A_PHRASE, "downbeat", 0.9f)
            }
        )
        // Create a deliberately flawed timeline: clip 0 has clipped actionHoldEndSec, clip 1&2 are duplicates, clip 3 is HARD_USER locked!
        val clips = listOf(
            TimelineClip(selectId = "s0", videoId = "v0", uri = dummyUri, displayName = "c0", sourceDurationSec = 8f, inSec = 1f, outSec = 2.6f, coreStartSec = 1.2f, coreEndSec = 2.5f, actionHoldEndSec = 3.4f, shotScale = ShotScale.WIDE, aestheticScore = 0.70f, colorTemp = 0.1f),
            TimelineClip(selectId = "s1", videoId = "v1", uri = dummyUri, displayName = "c1", sourceDurationSec = 8f, inSec = 1f, outSec = 3.2f, coreStartSec = 1.5f, coreEndSec = 2.8f, actionHoldEndSec = 2.8f, shotScale = ShotScale.WIDE, aestheticScore = 0.55f, colorTemp = 0.1f),
            TimelineClip(selectId = "s2", videoId = "v1", uri = dummyUri, displayName = "c2_dup", sourceDurationSec = 8f, inSec = 2f, outSec = 4.2f, coreStartSec = 2.5f, coreEndSec = 3.8f, actionHoldEndSec = 3.8f, shotScale = ShotScale.WIDE, aestheticScore = 0.50f, colorTemp = 0.6f),
            TimelineClip(selectId = "s3", videoId = "v3", uri = dummyUri, displayName = "c3_locked", sourceDurationSec = 8f, inSec = 0.5f, outSec = 3.5f, coreStartSec = 1.0f, coreEndSec = 2.5f, actionHoldEndSec = 2.5f, shotScale = ShotScale.CLOSE_UP, locked = true, lockLevel = ClipLockLevel.HARD_USER, aestheticScore = 0.85f)
        )
        val spareSelect = SelectClip(
            id = "s_spare", videoId = "v_spare", uri = dummyUri, displayName = "spare.mp4",
            sourceDurationSec = 8f, inSec = 1f, outSec = 3.5f, colorTag = ColorTag.RED, rollType = "A",
            qualityScore = 0.90f, highlightScore = 0.92f, aestheticScore = 0.92f, shotScale = ShotScale.CLOSE_UP,
            summary = "spare"
        )
        val doc = TimelineDoc(targetDurationSec = 12, musicPlan = MusicPlan(musicItem = music), clips = clips)
        val (initScore, _) = SelfReviewEngineV7.evaluateDiagnostics(doc, listOf(music), 12f)
        val outcome = SelfReviewEngineV7.runClosedLoopReview(doc, listOf(spareSelect), listOf(music), 12f)

        assertTrue("Closed-loop review must never degrade score ($initScore -> ${outcome.score})", outcome.score >= initScore)
        assertTrue("Action completion should be recovered", outcome.report.actionIntactPct >= 75)
        assertTrue("Stop reason should be populated", outcome.report.stopReason.isNotBlank())
        // Verify HARD_USER locked clip #3 is 100% untouched
        val lockedClip = outcome.timeline.clips[3]
        assertEquals("v3", lockedClip.videoId)
        assertEquals(0.5f, lockedClip.inSec, 0.001f)
        assertEquals(3.5f, lockedClip.outSec, 0.001f)
    }

    @Test
    fun testV8_ActionHoldPriorityOverBeatCompression() {
        // Clip has a 2.6s action hold [1.0..3.6s]; even with a close beat at 1.8s, BeatCutPlanner must NOT chop the action!
        val cues = listOf(
            MusicalCutCue(1.80f, CutCueTier.B_BEAT, "beat", 0.7f),
            MusicalCutCue(3.00f, CutCueTier.A_PHRASE, "downbeat", 0.9f),
            MusicalCutCue(6.00f, CutCueTier.S_CLIMAX, "drop", 1.0f),
            MusicalCutCue(9.00f, CutCueTier.A_PHRASE, "phrase", 0.9f)
        )
        val music = MusicItem(uri = dummyUri, displayName = "t.mp3", durationSec = 20f, bpm = 120f, cutCues = cues)
        val clips = (0 until 3).map { i ->
            TimelineClip(
                selectId = "s$i", videoId = "v$i", uri = dummyUri, displayName = "c$i",
                sourceDurationSec = 8f, inSec = 1.0f, outSec = 4.0f,
                coreStartSec = 1.0f, coreEndSec = 2.8f, actionHoldEndSec = 3.5f
            )
        }
        val doc = TimelineDoc(targetDurationSec = 9, musicPlan = MusicPlan(musicItem = music), clips = clips)
        val res = BeatCutPlannerV7.planGlobalBeatCuts(doc, listOf(music), 9f)
        res.timeline.clips.forEach { c ->
            assertTrue("Clip duration ${c.playDurationSec}s must protect 2.5s action hold!", c.playDurationSec >= 2.40f)
        }
    }

    @Test
    fun testV8_BundledNeuralModelAssetsExistAndValid() {
        val modelsDir = java.io.File("src/main/assets/models")
        assertTrue("models directory must exist at ${modelsDir.absolutePath}", modelsDir.exists())
        val required = listOf(
            "yamnet.tflite" to 1_000_000L,
            "hand_landmarker.task" to 2_000_000L,
            "mobilenet_v3_large.tflite" to 5_000_000L,
            "silero_vad.onnx" to 500_000L,
            "depth_anything_v2_small.onnx" to 10_000_000L
        )
        required.forEach { (name, minBytes) ->
            val f = java.io.File(modelsDir, name)
            assertTrue("Missing bundled model: $name", f.exists())
            assertTrue("Model $name too small (${f.length()} bytes)", f.length() >= minBytes)
        }
    }

    @Test
    fun testV8_TelemetryAndAutoRemixTimelineClockSync() {
        com.travelaieditor.nativeapp.engine.AiRuntimeTelemetry.recordSuccess("yamnet", 12L, "laughter(88%)")
        val yam = com.travelaieditor.nativeapp.engine.AiRuntimeTelemetry.getAllStatuses().first { it.id == "yamnet" }
        assertEquals("ACTIVE", yam.state)
        assertTrue(yam.inferenceCount >= 1)

        val longMusic = MusicItem(
            id = "m1",
            uri = dummyUri,
            displayName = "remix.mp3",
            durationSec = 180f,
            bpm = 120f,
            dropSec = 70f,
            introEndSec = 10f,
            outroStartSec = 160f,
            strongDownbeats = (0..88).map { it * 2.0f },
            cutCues = (1..88).map { MusicalCutCue(it * 2.0f, CutCueTier.A_PHRASE, "downbeat", 0.85f) }
        )
        val segs = MusicAnalyzerV7.buildAutoRemixSegments(longMusic, 45f)
        val doc = TimelineDoc(targetDurationSec = 45, autoRemixMusicEnabled = true, musicPlan = MusicPlan(musicItem = longMusic, segments = segs))
        val timelineCues = BeatCutPlannerV7.buildTimelineCues(doc, listOf(longMusic), 45f)
        assertTrue("Auto-Remix timeline cues must be mapped into 0..49s timeline coordinates", timelineCues.isNotEmpty() && timelineCues.all { it.timeSec in 0.45f..49.5f })
        assertTrue("Auto-Remix splice points must be tagged as S_CLIMAX", timelineCues.any { it.kind == "section_splice" && it.tier == CutCueTier.S_CLIMAX })
    }

    @Test
    fun testV9_ChapterCoherenceZeroTeleportationAndBalancedBudget() {
        // 3 distinct stops: Stop 1 (8 clips), Stop 2 (4 clips), Stop 3 (4 clips)
        val selects = mutableListOf<SelectClip>()
        for (i in 0 until 8) {
            selects.add(
                SelectClip(
                    id = "c1_$i", videoId = "v1_$i", uri = dummyUri, displayName = "stop1_$i",
                    sourceDurationSec = 8f, inSec = 0f, outSec = 4f, dayIndex = 1, sceneGroupId = 1,
                    colorTag = ColorTag.YELLOW, rollType = "A", qualityScore = 0.85f, highlightScore = 0.85f,
                    shotScale = if (i == 0) ShotScale.WIDE else ShotScale.CLOSE_UP, hasPeople = (i > 0), summary = "stop1"
                )
            )
        }
        for (stop in 2..3) {
            for (i in 0 until 4) {
                selects.add(
                    SelectClip(
                        id = "c${stop}_$i", videoId = "v${stop}_$i", uri = dummyUri, displayName = "stop${stop}_$i",
                        sourceDurationSec = 8f, inSec = 0f, outSec = 4f, dayIndex = 1, sceneGroupId = stop,
                        colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.80f, highlightScore = 0.80f,
                        shotScale = if (i == 0) ShotScale.WIDE else ShotScale.MEDIUM, hasPeople = false, summary = "stop$stop"
                    )
                )
            }
        }

        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = selects,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.30f,
            targetClipCount = 9
        )
        assertEquals(9, plan.orderedClips.size)
        // Verify ALL 3 stops are represented (balanced budget!)
        val stopsPresent = plan.orderedClips.map { it.sceneGroupId }.toSet()
        assertEquals("All 3 stops must be represented fairly", setOf(1, 2, 3), stopsPresent)
        // Verify ZERO cross-chapter teleportation (chapter IDs must be monotonically non-decreasing!)
        val ids = plan.orderedClips.map { it.sceneGroupId }
        for (i in 1 until ids.size) {
            assertTrue("Chronological chapters must NEVER teleport backward: $ids", ids[i] >= ids[i - 1])
        }
    }

    @Test
    fun testV9_PeopleSlider0To100AndThemeDifferentiation() {
        val selects = (0 until 10).map { i ->
            SelectClip(
                id = "p_$i", videoId = "vp_$i", uri = dummyUri, displayName = "person_$i",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = i / 3 + 1,
                colorTag = ColorTag.YELLOW, rollType = "A", qualityScore = 0.85f, highlightScore = 0.85f,
                hasPeople = true, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST,
                subjectType = com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION, summary = "person"
            )
        } + (0 until 10).map { i ->
            SelectClip(
                id = "s_$i", videoId = "vs_$i", uri = dummyUri, displayName = "scenery_$i",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = i / 3 + 1,
                colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.82f, highlightScore = 0.82f,
                hasPeople = false, personRole = com.travelaieditor.nativeapp.model.PersonRole.NONE,
                subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, shotScale = ShotScale.WIDE, summary = "scenery"
            )
        }

        val plan0 = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            selects, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL, peopleFocusBias = 0.0f, targetClipCount = 8
        )
        val plan100 = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            selects, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL, peopleFocusBias = 1.0f, targetClipCount = 8
        )
        val peopleIn0 = plan0.orderedClips.count { it.hasPeople }
        val peopleIn100 = plan100.orderedClips.count { it.hasPeople }
        assertEquals("0% slider should pick 0 people when enough scenery exists", 0, peopleIn0)
        assertEquals("100% slider should pick 8 people when enough people clips exist", 8, peopleIn100)
    }

    @Test
    fun testV9_VisualHookPullsFoodHeroThenStrictChronological() {
        val selects = listOf(
            SelectClip(id = "a", videoId = "va", uri = dummyUri, displayName = "door", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.8f, highlightScore = 0.8f, subjectType = com.travelaieditor.nativeapp.model.SubjectType.SHOP_CAFE, summary = "door"),
            SelectClip(id = "b", videoId = "vb", uri = dummyUri, displayName = "menu", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, colorTag = ColorTag.GREEN, rollType = "B", qualityScore = 0.78f, highlightScore = 0.78f, subjectType = com.travelaieditor.nativeapp.model.SubjectType.SHOP_CAFE, summary = "menu"),
            SelectClip(id = "c", videoId = "vc", uri = dummyUri, displayName = "ramen_hero", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 3, colorTag = ColorTag.RED, rollType = "A", qualityScore = 0.95f, highlightScore = 0.95f, subjectType = com.travelaieditor.nativeapp.model.SubjectType.FOOD_SHOP, summary = "ramen"),
            SelectClip(id = "d", videoId = "vd", uri = dummyUri, displayName = "exit", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 4, colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.75f, highlightScore = 0.75f, subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, shotScale = ShotScale.WIDE, summary = "exit")
        )
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            selects, com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE,
            com.travelaieditor.nativeapp.model.HookStyle.VISUAL, peopleFocusBias = 0.25f, targetClipCount = 4
        )
        assertEquals("Food Explore VISUAL hook must pull ramen hero to Slot 0!", "ramen_hero", plan.orderedClips.first().displayName)
        assertEquals("Remaining slots must obey strict chronological order!", listOf("door", "menu", "exit"), plan.orderedClips.drop(1).map { it.displayName })
    }

    @Test
    fun testV91_KamoRiverNeverCastleAndShrineNeverTower() {
        // Kamo River: stone embankment + bridge + river triggering false "castle"
        val riverTag = com.travelaieditor.nativeapp.engine.VisionTaxonomyCatalog.inferSubClusterTag(
            rawLabels = listOf("Castle", "River", "Bridge", "Water", "Sky"),
            ocrText = "鴨川",
            parentSubject = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK,
            isNight = false,
            isGoldenHour = false,
            subjectClarity = 0.72f
        )
        assertEquals("Kamo River must be classified as 🌊 河岸水景, NEVER 🏯 城堡宮殿!", "🌊 河岸水景", riverTag)

        // Japanese Shrine / Torii gate triggering ML Kit "Tower" + "Arch" + "Tree"
        val shrineTag = com.travelaieditor.nativeapp.engine.VisionTaxonomyCatalog.inferSubClusterTag(
            rawLabels = listOf("Tower", "Arch", "Tree", "Wood", "Gate"),
            ocrText = "",
            parentSubject = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK,
            isNight = false,
            isGoldenHour = false,
            subjectClarity = 0.74f
        )
        assertEquals("Shrine/Torii with wood/tree/arch must be ⛩️ 神社古寺, NEVER 🗼 地標高塔!", "⛩️ 神社古寺", shrineTag)

        // Warm indoor coffee cup must NEVER become coastal water
        val coffeeTag = com.travelaieditor.nativeapp.engine.VisionTaxonomyCatalog.inferSubClusterTag(
            rawLabels = listOf("Coffee", "Cup", "Water", "Table"),
            ocrText = "",
            parentSubject = com.travelaieditor.nativeapp.model.SubjectType.NATURE_WATER,
            isNight = false,
            isGoldenHour = false,
            colorTemp = 0.35f,
            shotScale = ShotScale.CLOSE_UP
        )
        assertEquals("Indoor coffee cup must be ☕ 咖啡館!", "☕ 咖啡館", coffeeTag)
    }

    @Test
    fun testV91_AntiSelfieStreakShieldBreaksSixWalkingSelfies() {
        // 6 orphan walking-selfie chapters + 10 scenery/shrine clips
        val selfies = (1..6).map { i ->
            SelectClip(
                id = "selfie_$i", videoId = "vsf_$i", uri = dummyUri, displayName = "walk_$i",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = i,
                capturedAtMs = i * 10000L, colorTag = ColorTag.YELLOW, rollType = "A",
                qualityScore = 0.75f, highlightScore = 0.75f, motionScore = 0.55f,
                shotScale = ShotScale.CLOSE_UP, hasPeople = true,
                personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST,
                subjectType = com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION, summary = "walk selfie"
            )
        }
        val scenery = (7..16).map { i ->
            SelectClip(
                id = "sc_$i", videoId = "vsc_$i", uri = dummyUri, displayName = "shrine_$i",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 10 + (i - 7) / 3,
                capturedAtMs = i * 10000L, colorTag = ColorTag.GREEN, rollType = "B",
                qualityScore = 0.85f, highlightScore = 0.85f, motionScore = 0.25f,
                shotScale = if (i % 2 == 0) ShotScale.WIDE else ShotScale.MEDIUM, hasPeople = false,
                subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, summary = "shrine"
            )
        }
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = selfies + scenery,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.45f,
            targetClipCount = 10,
            highlightOrderBias = 0.20f
        )
        var maxStreak = 0; var curStreak = 0
        for (c in plan.orderedClips) {
            if (c.hasPeople && c.shotScale == ShotScale.CLOSE_UP) {
                curStreak++
                if (curStreak > maxStreak) maxStreak = curStreak
            } else curStreak = 0
        }
        assertTrue("Anti-selfie-streak shield must prevent >=3 consecutive person close-ups! Got streak=$maxStreak", maxStreak <= 2)
    }

    @Test
    fun testV91_HighlightOrderBiasSliderChangesSequenceAcrossThreeModes() {
        val selects = listOf(
            SelectClip(id = "c1", videoId = "v1", uri = dummyUri, displayName = "t1_close", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, capturedAtMs = 1000L, colorTag = ColorTag.GREEN, rollType = "A", qualityScore = 0.72f, highlightScore = 0.72f, shotScale = ShotScale.CLOSE_UP, subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, summary = "c1"),
            SelectClip(id = "c2", videoId = "v2", uri = dummyUri, displayName = "t2_wide", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, capturedAtMs = 2000L, colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.75f, highlightScore = 0.75f, shotScale = ShotScale.WIDE, subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, summary = "c2"),
            SelectClip(id = "c3", videoId = "v3", uri = dummyUri, displayName = "t3_med", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, capturedAtMs = 3000L, colorTag = ColorTag.GREEN, rollType = "B", qualityScore = 0.76f, highlightScore = 0.76f, shotScale = ShotScale.MEDIUM, subjectType = com.travelaieditor.nativeapp.model.SubjectType.NATURE_SCENERY, summary = "c3"),
            SelectClip(id = "c4", videoId = "v4", uri = dummyUri, displayName = "t4_hero_red", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 3, capturedAtMs = 4000L, colorTag = ColorTag.RED, rollType = "A", qualityScore = 0.98f, highlightScore = 0.98f, shotScale = ShotScale.WIDE, subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, summary = "c4")
        )
        val strictPlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            selects, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL, peopleFocusBias = 0.0f, targetClipCount = 4, highlightOrderBias = 0.10f
        )
        val grammarPlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            selects, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL, peopleFocusBias = 0.0f, targetClipCount = 4, highlightOrderBias = 0.50f
        )
        val heroPlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            selects, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL, peopleFocusBias = 0.0f, targetClipCount = 4, highlightOrderBias = 0.90f
        )
        assertEquals("0-35% strict chrono keeps t1_close before t2_wide!", "t1_close", strictPlan.orderedClips.first().displayName)
        assertEquals("36-69% chapter grammar puts t2_wide before t1_close inside chapter 1!", "t2_wide", grammarPlan.orderedClips.first().displayName)
        assertEquals("70-100% hero-first pulls t4_hero_red to Slot 0!", "t4_hero_red", heroPlan.orderedClips.first().displayName)
    }

    @Test
    fun testV91_TrueZeroPercentPeopleUsesSecondaryScenerySlices() {
        // Only 3 unique scenery videos (each with 2 non-overlapping slices >=4.5s apart) + 5 people videos, requesting 6 clips at 0% people!
        val sceneryMulti = (1..3).flatMap { v ->
            listOf(
                SelectClip(id = "s_${v}_a", videoId = "vs_$v", uri = dummyUri, displayName = "sc_${v}_a", sourceDurationSec = 15f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = v, colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.85f, highlightScore = 0.85f, hasPeople = false, shotScale = ShotScale.WIDE, subjectType = com.travelaieditor.nativeapp.model.SubjectType.NATURE_SCENERY, summary = "scA"),
                SelectClip(id = "s_${v}_b", videoId = "vs_$v", uri = dummyUri, displayName = "sc_${v}_b", sourceDurationSec = 15f, inSec = 7f, outSec = 10f, dayIndex = 1, sceneGroupId = v, colorTag = ColorTag.GREEN, rollType = "B", qualityScore = 0.82f, highlightScore = 0.82f, hasPeople = false, shotScale = ShotScale.MEDIUM, subjectType = com.travelaieditor.nativeapp.model.SubjectType.NATURE_SCENERY, summary = "scB")
            )
        }
        val people = (1..5).map { p ->
            SelectClip(id = "p_$p", videoId = "vp_$p", uri = dummyUri, displayName = "pe_$p", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = p, colorTag = ColorTag.YELLOW, rollType = "A", qualityScore = 0.88f, highlightScore = 0.88f, hasPeople = true, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, subjectType = com.travelaieditor.nativeapp.model.SubjectType.PEOPLE_INTERACTION, summary = "pe")
        }
        val plan0 = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            sceneryMulti + people, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL, peopleFocusBias = 0.0f, targetClipCount = 6
        )
        assertEquals("0% people must unlock secondary scenery slices to achieve true 0% people!", 0, plan0.orderedClips.count { it.hasPeople })
        assertEquals("Should still fill all 6 requested slots!", 6, plan0.orderedClips.size)
    }

    @Test
    fun testV91_SpeedRampRestraintCapsHeroSlowmo() {
        val selects = (1..12).map { i ->
            SelectClip(
                id = "r_$i", videoId = "vr_$i", uri = dummyUri, displayName = "clip_$i",
                sourceDurationSec = 8f, inSec = 0f, outSec = 4f, dayIndex = 1, sceneGroupId = i / 3 + 1,
                capturedAtMs = i * 5000L, colorTag = ColorTag.RED, rollType = "A",
                qualityScore = 0.90f, highlightScore = 0.90f, hasActionPose = true,
                subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, summary = "hero"
            )
        }
        val doc = TimelineDoc(
            targetDurationSec = 40,
            speedRampEnabled = true,
            peopleFocusBias = 0.3f
        )
        val out = kotlinx.coroutines.runBlocking {
            com.travelaieditor.nativeapp.engine.EditorBrain.runSixStageDirectorPipeline(
                context = null,
                current = doc,
                selects = selects,
                musicList = emptyList(),
                onStage = {}
            )
        }
        val rampCount = out.clips.count { it.speedRamp != "none" }
        assertTrue("Speed ramp must be restrained to <= 3 hero clips (got $rampCount / ${out.clips.size})!", rampCount in 1..3)
    }

    @Test
    fun testV92_VariationForcesPoolWideMaterialSubstitution() {
        val pool = (1..24).map { i ->
            SelectClip(
                id = "pool_$i", videoId = "vp_$i", uri = dummyUri, displayName = "clip_$i",
                sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = (i - 1) / 6 + 1,
                capturedAtMs = i * 10000L, colorTag = ColorTag.BLUE, rollType = "B",
                qualityScore = 0.80f, highlightScore = 0.80f, hasPeople = false,
                shotScale = if (i % 2 == 0) ShotScale.WIDE else ShotScale.MEDIUM,
                subjectType = com.travelaieditor.nativeapp.model.SubjectType.ARCHITECTURE_LANDMARK, summary = "pool"
            )
        }
        val basePlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = pool, theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.0f, targetClipCount = 8, variationSeed = 0
        )
        val baseIds = basePlan.orderedClips.map { it.videoId }.toSet()
        val varPlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = pool, theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.0f, targetClipCount = 8, variationSeed = 1, previousVideoIds = baseIds
        )
        val freshCount = varPlan.orderedClips.count { it.videoId !in baseIds }
        assertTrue("Variation must pull >= 50% genuinely fresh bench clips (got $freshCount / 8)!", freshCount >= 4)
    }

    @Test
    fun testV92_ShoppingArcadeVanCrosswalkAndMarketRescuedFromOtherDetail() {
        val vanStreet = com.travelaieditor.nativeapp.engine.VisionTaxonomyCatalog.inferSubClusterTag(
            rawLabels = listOf("Van", "Street", "Building", "Shop", "Pedestrian"),
            ocrText = "", parentSubject = com.travelaieditor.nativeapp.model.SubjectType.TRANSPORT_RIDE,
            isNight = false, isGoldenHour = false
        )
        assertEquals("Parked van in shopping street must be 🏮 城市街景, NOT 🚃 電車鐵道!", "🏮 城市街景", vanStreet)

        val crosswalk = com.travelaieditor.nativeapp.engine.VisionTaxonomyCatalog.inferSubClusterTag(
            rawLabels = listOf("Crosswalk", "Road", "Sky", "Car"),
            ocrText = "", parentSubject = com.travelaieditor.nativeapp.model.SubjectType.OTHER_DETAIL,
            isNight = false, isGoldenHour = false
        )
        assertEquals("Crosswalk must be 🏮 城市街景, NOT 其他特寫!", "🏮 城市街景", crosswalk)

        val market = com.travelaieditor.nativeapp.engine.VisionTaxonomyCatalog.inferSubClusterTag(
            rawLabels = listOf("Tent", "Clothing", "Crowd", "Market"),
            ocrText = "", parentSubject = com.travelaieditor.nativeapp.model.SubjectType.OTHER_DETAIL,
            isNight = false, isGoldenHour = false
        )
        assertEquals("Outdoor market stall must be 🛍️ 市集探店!", "🛍️ 市集探店", market)
    }

    @Test
    fun testV92_SelfReview20RoundsBenchSwapAndBreakdown() {
        val clips = (0 until 5).map { i ->
            TimelineClip(
                selectId = "s$i", videoId = "v$i", uri = dummyUri, displayName = "c$i",
                sourceDurationSec = 8f, inSec = 0f, outSec = 3.0f,
                colorTag = ColorTag.BLUE, rollType = "B",
                shotScale = ShotScale.CLOSE_UP, sceneGroupId = 1,
                aestheticScore = 0.65f, motionScore = 0.3f, colorTemp = 0.0f
            )
        }
        val bench = listOf(
            SelectClip(
                id = "b1", videoId = "vb1", uri = dummyUri, displayName = "wide_hero",
                sourceDurationSec = 8f, inSec = 0f, outSec = 3.0f, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.RED, rollType = "B", qualityScore = 0.92f, highlightScore = 0.92f,
                aestheticScore = 0.92f, shotScale = ShotScale.WIDE, summary = "hero wide"
            )
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 15),
            allSelects = bench,
            musicList = emptyList(),
            targetSec = 15f,
            maxRounds = 20
        )
        assertTrue("Bench swap should substitute wide_hero to break CLOSE_UP monotony!", out.timeline.clips.any { it.videoId == "vb1" })
        assertTrue("Diagnostic stopReason must include transparent pillar breakdown!", out.report.stopReason.contains("卡點") && out.report.stopReason.contains("景別"))
    }

    @Test
    fun testV10_AllBundledNeuralAssetsAndClipConceptBankExist() {
        val dir = java.io.File("src/main/assets/models")
        val required = listOf(
            "mobileclip_s0_vision.onnx" to 5_000_000L,
            "clip_concepts.bin" to 50_000L,
            "clip_concepts.tsv" to 1_000L,
            "face_landmarker.task" to 2_000_000L,
            "nima_aesthetic_fp16.tflite" to 3_000_000L,
            "yamnet.tflite" to 2_000_000L,
            "hand_landmarker.task" to 5_000_000L,
            "mobilenet_v3_large.tflite" to 5_000_000L,
            "silero_vad.onnx" to 1_000_000L,
            "depth_anything_v2_small.onnx" to 10_000_000L
        )
        for ((name, minBytes) in required) {
            val f = java.io.File(dir, name)
            assertTrue("Missing v10.0 offline model asset: $name", f.exists() && f.length() >= minBytes)
        }
    }

    @Test
    fun testV10_FifteenThemeNarrativeRecipesAndSmileMicroExpressionBonus() {
        val titles = com.travelaieditor.nativeapp.model.ContentTheme.entries.flatMap { th ->
            com.travelaieditor.nativeapp.model.HookStyle.entries.map { hs ->
                com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.narrativeRecipeTitle(th, hs)
            }
        }
        assertEquals("Must have 15 unique 5x3 theme-narrative recipes!", 15, titles.toSet().size)

        val smiling = SelectClip(
            id = "sm", videoId = "vsm", uri = dummyUri, displayName = "smile",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, colorTag = ColorTag.YELLOW, rollType = "A",
            qualityScore = 0.8f, highlightScore = 0.8f, hasPeople = true,
            personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST,
            faceExpressionLabel = "😄 開懷大笑", nimaScore10 = 6.8f, summary = "smile"
        )
        val blinking = smiling.copy(id = "bl", videoId = "vbl", faceExpressionLabel = "😑 閉眼避開", nimaScore10 = 4.5f)
        val sSmile = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.editorialScore(smiling, com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT)
        val sBlink = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.editorialScore(blinking, com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT)
        assertTrue("Genuine smile + high NIMA must decisively outscore closed-eyes clip! ($sSmile vs $sBlink)", sSmile > sBlink + 0.30f)
    }

    @Test
    fun testV10_SelfReviewResliceAndNarrativeComplianceGate() {
        val clips = listOf(
            TimelineClip(selectId = "s1", videoId = "v1", uri = dummyUri, displayName = "c1", sourceDurationSec = 14f, inSec = 0f, outSec = 3f, colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE, sceneGroupId = 1, aestheticScore = 0.55f),
            TimelineClip(selectId = "s2", videoId = "v2", uri = dummyUri, displayName = "c2", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, colorTag = ColorTag.GREEN, rollType = "B", shotScale = ShotScale.MEDIUM, sceneGroupId = 2, aestheticScore = 0.80f),
            TimelineClip(selectId = "s3", videoId = "v3", uri = dummyUri, displayName = "c3", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, colorTag = ColorTag.YELLOW, rollType = "A", shotScale = ShotScale.CLOSE_UP, sceneGroupId = 3, aestheticScore = 0.82f)
        )
        val betterSliceSameVid = SelectClip(
            id = "s1_alt", videoId = "v1", uri = dummyUri, displayName = "c1",
            sourceDurationSec = 14f, inSec = 8f, outSec = 11f, dayIndex = 1, sceneGroupId = 1,
            colorTag = ColorTag.RED, rollType = "B", qualityScore = 0.94f, highlightScore = 0.94f,
            aestheticScore = 0.94f, shotScale = ShotScale.WIDE, summary = "better slice"
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 9, hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL, highlightOrderBias = 0.20f),
            allSelects = listOf(betterSliceSameVid),
            musicList = emptyList(),
            targetSec = 9f,
            maxRounds = 20
        )
        val grps = out.timeline.clips.map { it.sceneGroupId }
        assertTrue("Strict chronological chapters must remain monotonic: $grps", grps == grps.sorted())
        assertTrue("v10.0 self-review must achieve high calibrated score (>= 85) on clean timeline (got ${out.score})!", out.score >= 85)
    }

    @Test
    fun testV102_Expanded120ClipConceptBankValid() {
        val tsv = java.io.File("src/main/assets/models/clip_concepts.tsv").readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        assertTrue("v10.2 MobileCLIP2 concept bank must have >= 120 curated global concepts (got ${tsv.size})!", tsv.size >= 120)
    }

    @Test
    fun testV102_MobileClipSemanticGradingAndProjectRelativeNima() {
        val hero = SelectClip(
            id = "h", videoId = "vh", uri = dummyUri, displayName = "torii",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, colorTag = ColorTag.BLUE, rollType = "B",
            qualityScore = 0.78f, highlightScore = 0.78f,
            clipTopSummary = "千本鳥居隧道步道(88%) · 日本朱紅鳥居與神社(81%)",
            nimaScore10 = 5.3f, summary = "torii"
        )
        val walk = hero.copy(
            id = "w", videoId = "vw",
            clipTopSummary = "邊走邊拍生活自拍(72%) · 日本商店街與拱廊(40%)",
            nimaScore10 = 3.9f
        )
        val sHero = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.editorialScore(hero, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG, nimaP75 = 5.0f)
        val sWalk = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.editorialScore(walk, com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG, nimaP75 = 5.0f)
        assertTrue("MobileCLIP2 Hero + relative NIMA Top25% must decisively outscore walking selfie! ($sHero vs $sWalk)", sHero > sWalk + 0.40f)
    }

    @Test
    fun testV102_ClosedEyesHunterReplacesBlinkingClipInSelfReview() {
        val blinkingClip = TimelineClip(
            selectId = "b0", videoId = "vb0", uri = dummyUri, displayName = "blink",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, colorTag = ColorTag.YELLOW, rollType = "A",
            shotScale = ShotScale.CLOSE_UP, sceneGroupId = 1, aestheticScore = 0.75f,
            faceExpressionLabel = "😑 閉眼避開"
        )
        val goodClips = listOf(
            blinkingClip,
            TimelineClip(selectId = "g1", videoId = "vg1", uri = dummyUri, displayName = "g1", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE, sceneGroupId = 1, aestheticScore = 0.80f),
            TimelineClip(selectId = "g2", videoId = "vg2", uri = dummyUri, displayName = "g2", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, colorTag = ColorTag.GREEN, rollType = "B", shotScale = ShotScale.MEDIUM, sceneGroupId = 2, aestheticScore = 0.80f)
        )
        val smileBench = SelectClip(
            id = "sm1", videoId = "vsm1", uri = dummyUri, displayName = "smile_bench",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1,
            colorTag = ColorTag.YELLOW, rollType = "A", qualityScore = 0.85f, highlightScore = 0.85f,
            aestheticScore = 0.85f, shotScale = ShotScale.CLOSE_UP, faceExpressionLabel = "😊 真誠微笑", summary = "smile"
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = goodClips, targetDurationSec = 9),
            allSelects = listOf(smileBench),
            musicList = emptyList(),
            targetSec = 9f,
            maxRounds = 20
        )
        assertTrue("Closed-Eyes Hunter must replace blinking clip with smiling bench clip!", out.timeline.clips.none { it.faceExpressionLabel.contains("閉眼") })
    }

    @Test
    fun testV102_LocalStoryEngineUsesMobileClipSceneName() {
        val doc = TimelineDoc(
            projectName = "我的旅遊影片",
            clips = listOf(
                TimelineClip(
                    selectId = "s1", videoId = "v1", uri = dummyUri, displayName = "c1",
                    sourceDurationSec = 6f, inSec = 0f, outSec = 3f, colorTag = ColorTag.BLUE, rollType = "B",
                    clipTopSummary = "京都鴨川河岸與跳石(85%) · 城市河流與拱橋水景(62%)"
                )
            )
        )
        val copy = com.travelaieditor.nativeapp.engine.LocalStoryEngine.generateLocalReelsCopy(doc)
        val combined = copy.toString()
        assertTrue("LocalStoryEngine should weave MobileCLIP2 scene into generated Reels copy! Got: $combined", combined.contains("京都鴨川河岸與跳石"))
    }

    @Test
    fun testV11_OrientationAwareSelectionPrefersMatchingAndFallsBack() {
        val portraitClips = (1..5).map { i ->
            SelectClip(
                id = "p$i", videoId = "vp$i", uri = dummyUri, displayName = "portrait_$i",
                sourceDurationSec = 8f, inSec = 1f, outSec = 4f, dayIndex = 1, sceneGroupId = i,
                colorTag = if (i % 2 == 0) ColorTag.YELLOW else ColorTag.BLUE,
                rollType = if (i % 2 == 0) "A" else "B",
                qualityScore = 0.78f, highlightScore = 0.78f, aestheticScore = 0.78f,
                sourceAspectRatio = 0.5625f, summary = "p$i"
            )
        }
        val landscapeClips = (1..5).map { i ->
            SelectClip(
                id = "l$i", videoId = "vl$i", uri = dummyUri, displayName = "landscape_$i",
                sourceDurationSec = 8f, inSec = 1f, outSec = 4f, dayIndex = 1, sceneGroupId = i,
                colorTag = if (i % 2 == 0) ColorTag.YELLOW else ColorTag.BLUE,
                rollType = if (i % 2 == 0) "A" else "B",
                qualityScore = 0.78f, highlightScore = 0.78f, aestheticScore = 0.78f,
                sourceAspectRatio = 1.777f, summary = "l$i"
            )
        }
        val mixed = portraitClips + landscapeClips
        val pPlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = mixed,
            targetClipCount = 4,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.entries.first(),
            peopleFocusBias = 0.35f,
            targetAspectRatio = com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16
        )
        val lPlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = mixed,
            targetClipCount = 4,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.entries.first(),
            peopleFocusBias = 0.35f,
            targetAspectRatio = com.travelaieditor.nativeapp.model.AspectRatioMode.LANDSCAPE_16_9
        )
        assertTrue("9:16 export should predominantly choose portrait clips!", pPlan.orderedClips.count { it.sourceAspectRatio <= 0.88f } >= 3)
        assertTrue("16:9 export should predominantly choose landscape clips!", lPlan.orderedClips.count { it.sourceAspectRatio >= 1.15f } >= 3)

        // Fallback test: only portrait clips exist, exporting 16:9 must still fill all 4 slots!
        val fallbackPlan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = portraitClips,
            targetClipCount = 4,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.entries.first(),
            peopleFocusBias = 0.35f,
            targetAspectRatio = com.travelaieditor.nativeapp.model.AspectRatioMode.LANDSCAPE_16_9
        )
        assertEquals("Cross-orientation fallback must still fill requested slots!", 4, fallbackPlan.orderedClips.size)
    }

    @Test
    fun testV11_AudioMixerStudioAutoArrangeAndRealMp3Encoding() {
        val songs = (1..6).map { i ->
            MusicItem(
                id = "m$i", uri = dummyUri, displayName = "Song_$i.mp3",
                durationSec = 180f, bpm = 85f + i * 10f, dropSec = 45f,
                energyCurve = List(20) { 0.35f + i * 0.1f }
            )
        }
        val medley = com.travelaieditor.nativeapp.engine.AudioMixerStudioEngine.autoArrangeMedley(songs, perTrackTargetSec = 20f)
        assertEquals(6, medley.size)
        assertTrue("Medley must tag opener and outro roles", medley.first().roleTag.contains("開場") && medley.last().roleTag.contains("收尾"))

        // Synthesize 2 short 0.5s stereo sine tracks (44100 Hz) and verify crossfade + genuine MP3 encoding!
        val sr = 44100
        val frames = sr / 2
        val t1 = FloatArray(frames * 2) { idx -> (kotlin.math.sin(2.0 * Math.PI * 440.0 * (idx / 2) / sr) * 0.45).toFloat() }
        val t2 = FloatArray(frames * 2) { idx -> (kotlin.math.sin(2.0 * Math.PI * 523.25 * (idx / 2) / sr) * 0.45).toFloat() }
        val mixed = com.travelaieditor.nativeapp.engine.AudioMixerStudioEngine.mixTracksWithCrossfade(listOf(t1, t2), xfadeFrames = (sr * 0.2f).toInt(), sampleRate = sr)
        assertTrue("Mixed PCM must be shorter than raw sum due to crossfade", mixed.size < t1.size + t2.size && mixed.size > t1.size)

        val pcm16 = com.travelaieditor.nativeapp.engine.AudioMixerStudioEngine.floatStereoToPcm16Le(mixed)
        val mp3Bytes = com.travelaieditor.nativeapp.engine.AudioMixerStudioEngine.encodePcm16ToMp3(pcm16, sampleRate = sr)
        assertTrue("Genuine MP3 output must be non-empty (>1000 bytes), got ${mp3Bytes.size}", mp3Bytes.size > 1000)
        // Verify MPEG Frame Sync header (0xFF followed by 0xE0..0xFF)
        var hasSync = false
        for (i in 0 until minOf(mp3Bytes.size - 1, 256)) {
            if ((mp3Bytes[i].toInt() and 0xFF) == 0xFF && (mp3Bytes[i + 1].toInt() and 0xE0) == 0xE0) {
                hasSync = true; break
            }
        }
        assertTrue("Encoded byte stream must contain valid MPEG MP3 frame sync header!", hasSync)
    }

    @Test
    fun testV11_SelfReviewCandidateHBreathingTrimProtectsGoldenCore() {
        // 4 identical-duration clips (2.8s each) -> Candidate H should create breathing contrast while strictly protecting coreEndSec!
        val clips = (1..4).map { i ->
            TimelineClip(
                selectId = "c$i", videoId = "vc$i", uri = dummyUri, displayName = "clip_$i",
                sourceDurationSec = 10f, inSec = 1.0f, outSec = 3.8f,
                coreStartSec = 1.5f, coreEndSec = 3.2f, actionHoldEndSec = 3.3f,
                colorTag = if (i % 2 == 0) ColorTag.YELLOW else ColorTag.BLUE,
                rollType = if (i % 2 == 0) "A" else "B",
                shotScale = if (i % 2 == 0) ShotScale.CLOSE_UP else ShotScale.WIDE,
                sceneGroupId = i, aestheticScore = 0.80f
            )
        }
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 11),
            allSelects = emptyList(),
            musicList = emptyList(),
            targetSec = 11.2f,
            maxRounds = 12
        )
        out.timeline.clips.forEach { c ->
            assertTrue("Golden Core start must remain protected (${c.inSec} <= ${c.coreStartSec})", c.inSec <= c.coreStartSec + 0.05f)
            assertTrue("Golden Core + Action Hold end must remain protected (${c.outSec} >= ${c.actionHoldEndSec})", c.outSec >= c.actionHoldEndSec - 0.05f)
        }
    }

    @Test
    fun testV11_RichTextOverlayLayerWeightsAndStyles() {
        val ov = com.travelaieditor.nativeapp.model.TextOverlayLayer(
            text = "KYOTO VLOG",
            fontWeight = 900,
            italic = true,
            letterSpacingEm = 0.18f,
            bgStyle = "gold_gradient"
        )
        assertEquals(900, ov.fontWeight)
        assertTrue(ov.italic)
        assertEquals(0.18f, ov.letterSpacingEm, 0.001f)
        assertEquals("gold_gradient", ov.bgStyle)
    }

    @Test
    fun testV12_DjiCrossDeviceGpsInheritanceAndPrecisionSpotLookup() {
        val t0 = 1737526200000L // 2025-01-22 14:10:00
        val phoneClip = SelectClip(
            id = "ph1", videoId = "vph1", uri = dummyUri, displayName = "VID_20250122_141000.mp4",
            sourceDurationSec = 8f, inSec = 0f, outSec = 3f, capturedAtMs = t0,
            gpsLat = 34.9672, gpsLng = 135.7728, geoSpotName = "伏見稻荷大社",
            colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.8f, summary = "📍伏見稻荷大社·鳥居"
        )
        val djiClip = SelectClip(
            id = "dji1", videoId = "vdji1", uri = dummyUri, displayName = "dji_mimo_20250122_141800.mp4",
            sourceDurationSec = 8f, inSec = 0f, outSec = 3f, capturedAtMs = t0 + 8 * 60 * 1000L,
            gpsLat = null, gpsLng = null, geoSpotName = "",
            colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.8f, summary = "鳥居"
        )
        val inherited = com.travelaieditor.nativeapp.engine.MediaAnalyzer.inheritCrossDeviceGps(listOf(phoneClip, djiClip))
        val djiOut = inherited.first { it.id == "dji1" }
        assertEquals("DJI clip within +-20 min must inherit phone GPS spot!", "伏見稻荷大社", djiOut.geoSpotName)
        assertTrue("DJI clip must inherit latitude", djiOut.gpsLat != null && abs(djiOut.gpsLat!! - 34.9672) < 0.001)
    }

    @Test
    fun testV12_OfflineGeoLocatorPrecisionLandmarksAndGeoPrior() {
        val fushimi = com.travelaieditor.nativeapp.engine.OfflineGeoLocator.lookup(34.9671, 135.7727)
        val kamogawa = com.travelaieditor.nativeapp.engine.OfflineGeoLocator.lookup(35.0085, 135.7707)
        assertEquals("伏見稻荷大社", fushimi)
        assertEquals("鴨川", kamogawa)
        assertEquals("SHRINE_TEMPLE", com.travelaieditor.nativeapp.engine.OfflineGeoLocator.geoPriorHint(fushimi ?: ""))
        assertEquals("WATER_RIVER", com.travelaieditor.nativeapp.engine.OfflineGeoLocator.geoPriorHint(kamogawa ?: ""))
    }

    @Test
    fun testV12_Gps350mChapterClusteringSplitsLandmarks() {
        val t0 = 1737526200000L
        val c1 = SelectClip(
            id = "g1", videoId = "vg1", uri = dummyUri, displayName = "a.mp4",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, capturedAtMs = t0,
            gpsLat = 34.9671, gpsLng = 135.7727, geoSpotName = "伏見稻荷大社",
            colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.8f, summary = "a"
        )
        val c2 = SelectClip(
            id = "g2", videoId = "vg2", uri = dummyUri, displayName = "b.mp4",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, capturedAtMs = t0 + 5 * 60 * 1000L, // only 5 min later, but >4km away!
            gpsLat = 35.0085, gpsLng = 135.7707, geoSpotName = "鴨川",
            colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.8f, summary = "b"
        )
        val clustered = com.travelaieditor.nativeapp.engine.MediaAnalyzer.clusterScenes(listOf(c1, c2))
        assertTrue("Clips >350m apart must split into separate chapters even 5 min apart!", clustered[0].sceneGroupId != clustered[1].sceneGroupId)
    }

    @Test
    fun testV12_SelfReviewDualBeamAdvancesAndProtectsCore() {
        val clips = (1..5).map { i ->
            TimelineClip(
                selectId = "db$i", videoId = "vdb$i", uri = dummyUri, displayName = "clip_$i",
                sourceDurationSec = 9f, inSec = 1.0f, outSec = 3.8f,
                coreStartSec = 1.6f, coreEndSec = 3.1f, actionHoldEndSec = 3.2f,
                colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE,
                sceneGroupId = 1, aestheticScore = 0.70f, captureFps = if (i == 3) 60f else 30f
            )
        }
        val bench = listOf(
            SelectClip(
                id = "b1", videoId = "vb1", uri = dummyUri, displayName = "bench1",
                sourceDurationSec = 9f, inSec = 1f, outSec = 4f, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.YELLOW, rollType = "A", shotScale = ShotScale.CLOSE_UP,
                qualityScore = 0.90f, highlightScore = 0.90f, aestheticScore = 0.90f, summary = "b1"
            ),
            SelectClip(
                id = "b2", videoId = "vb2", uri = dummyUri, displayName = "bench2",
                sourceDurationSec = 9f, inSec = 1f, outSec = 4f, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.GREEN, rollType = "B", shotScale = ShotScale.MEDIUM,
                qualityScore = 0.88f, highlightScore = 0.88f, aestheticScore = 0.88f, summary = "b2"
            )
        )
        val initScore = SelfReviewEngineV7.evaluateDiagnostics(TimelineDoc(clips = clips, targetDurationSec = 14), emptyList(), 14f).first
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 14),
            allSelects = bench,
            musicList = emptyList(),
            targetSec = 14f,
            maxRounds = 20
        )
        assertTrue("Dual-Beam Self-Review must strictly improve score ($initScore -> ${out.score})", out.score > initScore)
        out.timeline.clips.forEach { c ->
            assertTrue("Golden core must never be cut!", c.inSec <= c.coreStartSec + 0.05f && c.outSec >= c.actionHoldEndSec - 0.05f)
        }
    }

    @Test
    fun testV12_MetadataFieldsCarryFpsHdrAndGeoSpot() {
        val sel = SelectClip(
            id = "m1", videoId = "vm1", uri = dummyUri, displayName = "dji_mimo_60fps.mp4",
            sourceDurationSec = 8f, inSec = 0f, outSec = 3f,
            colorTag = ColorTag.RED, rollType = "A", qualityScore = 0.9f, summary = "60fps",
            captureFps = 60f, isHdr10Bit = true, isSilentTimelapse = false,
            geoSpotName = "清水寺", albumBucketName = "京都自由行", captureHourOfDay = 17
        )
        assertEquals(60f, sel.captureFps, 0.01f)
        assertTrue(sel.isHdr10Bit)
        assertEquals("清水寺", sel.geoSpotName)
        assertEquals("京都自由行", sel.albumBucketName)
        assertEquals(17, sel.captureHourOfDay)
    }

    @Test
    fun testV12_AnalysisCacheStoreSchemaVersionIs12() {
        assertTrue(com.travelaieditor.nativeapp.engine.AnalysisCacheStore.CACHE_SCHEMA_VERSION >= 12)
    }

    @Test
    fun testV13_All13OfflineEnginesRegisteredInTelemetry() {
        val statuses = com.travelaieditor.nativeapp.engine.AiRuntimeTelemetry.getAllStatuses()
        assertEquals("v13.0 must register all 13 offline AI engines!", 13, statuses.size)
        val ids = statuses.map { it.id }.toSet()
        assertTrue(ids.containsAll(listOf("mobileclip", "clip_critic", "pose", "segmenter", "face_expr", "nima", "yamnet", "hand", "embedder", "silero_vad", "depth", "mlkit", "music_v7")))
    }

    @Test
    fun testV13_VocalSurgeAndVocalGapRewardedInAllBeatCutModes() {
        val clips = (1..3).map { i ->
            TimelineClip(
                selectId = "vs$i", videoId = "vvs$i", uri = dummyUri, displayName = "c$i",
                sourceDurationSec = 8f, inSec = 0f, outSec = 3f, colorTag = ColorTag.BLUE, rollType = "B"
            )
        }
        val song = MusicItem(
            id = "m_surge", uri = dummyUri, displayName = "vocal.mp3", durationSec = 20f, bpm = 120f, dropSec = 6f,
            cutCues = listOf(
                MusicalCutCue(2.80f, CutCueTier.S_CLIMAX, "vocal_surge", 0.95f),
                MusicalCutCue(5.90f, CutCueTier.A_PHRASE, "vocal_gap", 0.85f),
                MusicalCutCue(9.00f, CutCueTier.S_CLIMAX, "drop", 1.0f)
            )
        )
        for (mode in listOf(BeatCutMode.SMOOTH, BeatCutMode.DYNAMIC_STUTTER, BeatCutMode.DRUM_HITS)) {
            val doc = TimelineDoc(clips = clips, targetDurationSec = 9, beatCutMode = mode, musicPlan = MusicPlan(musicItem = song))
            val res = BeatCutPlannerV7.planGlobalBeatCuts(doc, listOf(song), 9f)
            assertTrue("Mode $mode must align cuts onto vocal_surge & vocal_gap!", res.alignedCuts >= 2)
            assertTrue("Mode $mode cut 1 must snap to vocal_surge @ 2.80s (got ${res.timeline.clips[0].playDurationSec})", abs(res.timeline.clips[0].playDurationSec - 2.80f) <= 0.06f)
        }
    }

    @Test
    fun testV13_TransitionVisualPeakCompensationZeroDisagreementWithSelfReview() {
        val clips = listOf(
            TimelineClip(selectId = "t1", videoId = "vt1", uri = dummyUri, displayName = "t1", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, transitionIn = "hard_cut"),
            TimelineClip(selectId = "t2", videoId = "vt2", uri = dummyUri, displayName = "t2", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, transitionIn = "cross_dissolve", transitionDurSec = 0.60f),
            TimelineClip(selectId = "t3", videoId = "vt3", uri = dummyUri, displayName = "t3", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, transitionIn = "blend_whip_left", transitionDurSec = 0.60f)
        )
        val song = MusicItem(
            id = "m_tr", uri = dummyUri, displayName = "tr.mp3", durationSec = 20f, bpm = 120f, dropSec = 6f,
            cutCues = listOf(
                MusicalCutCue(3.00f, CutCueTier.S_CLIMAX, "drop", 1.0f),
                MusicalCutCue(6.00f, CutCueTier.S_CLIMAX, "vocal_surge", 1.0f),
                MusicalCutCue(9.00f, CutCueTier.A_PHRASE, "phrase", 0.9f)
            )
        )
        val doc = TimelineDoc(clips = clips, targetDurationSec = 9, musicPlan = MusicPlan(musicItem = song))
        val planned = BeatCutPlannerV7.planGlobalBeatCuts(doc, listOf(song), 9f)
        val (_, report) = SelfReviewEngineV7.evaluateDiagnostics(planned.timeline, listOf(song), 9f)
        assertTrue("SelfReviewEngineV7 must agree <=35ms with BeatCutPlannerV7 on transition visual peaks! Got ${report.avgCutErrorMs}ms", report.avgCutErrorMs <= 35)
    }

    @Test
    fun testV13_StrictChronologicalCloserNeverCausesCrossChapterTeleport() {
        val t0 = 1737526200000L
        // Chapter 1 (outdoor day), Chapter 2 (indoor dark labeled NIGHT at 13:00!), Chapter 3 (1 wide + 1 shaky selfie at tail)
        val clips = listOf(
            SelectClip(id = "c1", videoId = "v1", uri = dummyUri, displayName = "1", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, capturedAtMs = t0, dayIndex = 1, sceneGroupId = 1, colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE, qualityScore = 0.8f, summary = "1"),
            SelectClip(id = "c2", videoId = "v2", uri = dummyUri, displayName = "2", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, capturedAtMs = t0 + 60_000L, dayIndex = 1, sceneGroupId = 2, lightingMood = com.travelaieditor.nativeapp.model.LightingMood.NIGHT, captureHourOfDay = 13, colorTag = ColorTag.GREEN, rollType = "B", shotScale = ShotScale.WIDE, qualityScore = 0.82f, summary = "2"),
            SelectClip(id = "c3", videoId = "v3", uri = dummyUri, displayName = "3", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, capturedAtMs = t0 + 120_000L, dayIndex = 1, sceneGroupId = 3, colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.MEDIUM, hasPeople = true, qualityScore = 0.78f, summary = "3"),
            SelectClip(id = "c4", videoId = "v4", uri = dummyUri, displayName = "4", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, capturedAtMs = t0 + 180_000L, dayIndex = 1, sceneGroupId = 3, colorTag = ColorTag.YELLOW, rollType = "A", shotScale = ShotScale.CLOSE_UP, hasPeople = true, motionScore = 0.65f, qualityScore = 0.75f, summary = "4")
        )
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = clips,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.5f,
            targetClipCount = 4,
            highlightOrderBias = 0.25f
        )
        for (i in 1 until plan.orderedClips.size) {
            assertTrue(
                "Strict chronological mode must NEVER regress sceneGroupId (${plan.orderedClips[i - 1].sceneGroupId} -> ${plan.orderedClips[i].sceneGroupId})!",
                plan.orderedClips[i].sceneGroupId >= plan.orderedClips[i - 1].sceneGroupId
            )
        }
    }

    @Test
    fun testV13_OcrGibberishFilterRejectsMixedNoiseAndKeepsRealSigns() {
        assertEquals("", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("2rーと"))
        assertEquals("", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("ギネきは等決京で"))
        assertEquals("通天閣本通", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("通天閣本通"))
        assertEquals("伏見稲荷大社", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("伏見稲荷大社"))
        assertEquals("OSAKA SHINSEKAI", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("OSAKA SHINSEKAI"))
    }

    @Test
    fun testV13_ListenToMusicNarrativePlacesHeroAtRealChorusTime() {
        val clips = (1..8).map { i ->
            SelectClip(
                id = "m$i", videoId = "vm$i", uri = dummyUri, displayName = "c$i",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = i,
                colorTag = if (i == 8) ColorTag.RED else ColorTag.BLUE,
                rollType = "B",
                qualityScore = if (i == 8) 0.99f else if (i == 7) 0.96f else 0.65f,
                highlightScore = if (i == 8) 0.99f else if (i == 7) 0.96f else 0.65f,
                aestheticScore = if (i == 8) 0.99f else if (i == 7) 0.96f else 0.65f,
                summary = "c$i"
            )
        }
        // Song whose chorus drops EARLY at 10s inside a 40s target video (chorusCenterFrac = 0.25 -> index 2!)
        val earlyChorusSong = MusicItem(
            id = "early_c", uri = dummyUri, displayName = "early.mp3", durationSec = 120f, bpm = 125f, dropSec = 10f,
            sections = listOf(
                com.travelaieditor.nativeapp.model.MusicSection("intro", 0f, 10f, 0.3f, 0.1f),
                com.travelaieditor.nativeapp.model.MusicSection("chorus", 10f, 26f, 0.9f, 0.8f)
            )
        )
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = clips,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.0f,
            targetClipCount = 8,
            highlightOrderBias = 0.85f, // High-impact music-driven highlight mode
            musicItem = earlyChorusSong,
            musicStartOffsetSec = 0f,
            targetDurationSec = 40f
        )
        // #1 hero ("m8") goes to Hook index 0, #2 climax hero ("m7") must land at index 2 (10s/40s = 25% * 8 = 2)!
        assertEquals("Climax hero must land on early chorus slot index 2!", "m7", plan.orderedClips[2].id)
    }

    @Test
    fun testV13_SelfReviewFaultPairScalpelFixesHeadYawWhiplash() {
        val clips = listOf(
            TimelineClip(selectId = "y1", videoId = "vy1", uri = dummyUri, displayName = "y1", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, shotScale = ShotScale.WIDE, sceneGroupId = 1, aestheticScore = 0.8f, headYawDeg = 35f),
            TimelineClip(selectId = "y2", videoId = "vy2", uri = dummyUri, displayName = "y2", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, shotScale = ShotScale.CLOSE_UP, sceneGroupId = 1, aestheticScore = 0.65f, headYawDeg = -38f),
            TimelineClip(selectId = "y3", videoId = "vy3", uri = dummyUri, displayName = "y3", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, shotScale = ShotScale.WIDE, sceneGroupId = 1, aestheticScore = 0.82f, headYawDeg = 10f)
        )
        val bench = listOf(
            SelectClip(
                id = "smooth_yaw", videoId = "vsmooth", uri = dummyUri, displayName = "smooth",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.YELLOW, rollType = "A", shotScale = ShotScale.MEDIUM,
                qualityScore = 0.88f, highlightScore = 0.88f, aestheticScore = 0.88f,
                headYawDeg = 18f, summary = "smooth"
            )
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 9),
            allSelects = bench,
            musicList = emptyList(),
            targetSec = 9f,
            maxRounds = 10
        )
        assertEquals("Scalpel must replace offending opposite-yaw clip #2 with smooth-yaw bench clip!", "smooth_yaw", out.timeline.clips[1].selectId)
    }

    @Test
    fun testV13_Bundled192ConceptClipBankAndNewModelAssetsExist() {
        val modelsDir = java.io.File("src/main/assets/models")
        val poseFile = java.io.File(modelsDir, "pose_landmarker_lite.task")
        val segFile = java.io.File(modelsDir, "selfie_segmenter.tflite")
        val binFile = java.io.File(modelsDir, "clip_concepts.bin")
        assertTrue("pose_landmarker_lite.task must exist (>5MB)", poseFile.exists() && poseFile.length() > 5_000_000L)
        assertTrue("selfie_segmenter.tflite must exist (>200KB)", segFile.exists() && segFile.length() > 200_000L)
        assertTrue("clip_concepts.bin must exist", binFile.exists())
        val bb = java.nio.ByteBuffer.wrap(binFile.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val nConcepts = bb.int
        val dim = bb.int
        assertEquals("MobileCLIP2 v13 bank must contain 192 scene+critic concepts!", 192, nConcepts)
        assertEquals(512, dim)
    }

    // ==================== v14.0 6-Stage × 10-Axis Full-Spectrum Verification Suite ====================

    @Test
    fun testV14_OcrRejectsMixedHangulNoiseAndDetectsPrivacyAndRegion() {
        // Bug 3 Fix: mixed Latin+Digit+Hangul "B8월을" MUST be rejected!
        assertEquals("", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("B8월을"))
        assertEquals("명동거리", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("명동거리"))
        // 720p OCR Script-to-Region Consensus
        assertEquals("JP", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.detectRegionFromOcr("ラーメン一蘭"))
        assertEquals("JP", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.detectRegionFromOcr("伏見稲荷大社"))
        assertEquals("KR", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.detectRegionFromOcr("명동거리"))
        // 3,000-Scenario Privacy Guard
        assertTrue(com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.isPrivacySensitiveOcr("P<TWNCHEN<<YUMING<<<<<<<<<"))
        assertTrue(com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.isPrivacySensitiveOcr("4532-1234-5678-9012"))
        assertFalse(com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.isPrivacySensitiveOcr("京都祇園抹茶"))
    }

    @Test
    fun testV14_ZeroGpsRegionMutualExclusionSuppressesSeoulInJapanTrip() {
        val jpAdj = com.travelaieditor.nativeapp.engine.OnDeviceNeuralSuite.regionPriorAdjustment("日本京都傳統商店街", "JP")
        val krAdj = com.travelaieditor.nativeapp.engine.OnDeviceNeuralSuite.regionPriorAdjustment("首爾明洞弘大潮流街區", "JP")
        assertTrue("Japan concept must be boosted when locked to JP", jpAdj > 0f)
        assertTrue("Seoul concept must be suppressed when locked to JP", krAdj <= -0.04f)
    }

    @Test
    fun testV14_Stage2PerDayAndTripRegionConsensusSupportsMultiCountryTrips() {
        val day1Ms = 1769904000000L // 2026-02-01
        val day4Ms = day1Ms + 3L * 24L * 3600L * 1000L
        val profiles = listOf(
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoFullScanProfile(
                uri = dummyUri, displayName = "d1_1.mp4", fingerprint = "f1", durationSec = 10f, width = 1920, height = 1080,
                capturedAtMs = day1Ms, gpsLat = null, gpsLng = null, geoSpotName = "", albumBucketName = "DJI",
                captureHourOfDay = 10, captureFps = 60f, isHdr10Bit = false, isSilentTimelapse = false,
                hdOcrSignText = "ラーメン一蘭", hdOcrRegion = "JP", frames = emptyList(), candidateWindows = emptyList()
            ),
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoFullScanProfile(
                uri = dummyUri, displayName = "d1_2.mp4", fingerprint = "f2", durationSec = 10f, width = 1920, height = 1080,
                capturedAtMs = day1Ms + 60_000L, gpsLat = null, gpsLng = null, geoSpotName = "", albumBucketName = "DJI",
                captureHourOfDay = 11, captureFps = 60f, isHdr10Bit = false, isSilentTimelapse = false,
                hdOcrSignText = "伏見稲荷大社", hdOcrRegion = "JP", frames = emptyList(), candidateWindows = emptyList()
            ),
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoFullScanProfile(
                uri = dummyUri, displayName = "d4_1.mp4", fingerprint = "f3", durationSec = 10f, width = 1920, height = 1080,
                capturedAtMs = day4Ms, gpsLat = null, gpsLng = null, geoSpotName = "", albumBucketName = "DJI",
                captureHourOfDay = 14, captureFps = 60f, isHdr10Bit = false, isSilentTimelapse = false,
                hdOcrSignText = "명동거리", hdOcrRegion = "KR", frames = emptyList(), candidateWindows = emptyList()
            ),
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoFullScanProfile(
                uri = dummyUri, displayName = "d4_2.mp4", fingerprint = "f4", durationSec = 10f, width = 1920, height = 1080,
                capturedAtMs = day4Ms + 60_000L, gpsLat = null, gpsLng = null, geoSpotName = "", albumBucketName = "DJI",
                captureHourOfDay = 15, captureFps = 60f, isHdr10Bit = false, isSilentTimelapse = false,
                hdOcrSignText = "홍대입구", hdOcrRegion = "KR", frames = emptyList(), candidateWindows = emptyList()
            )
        )
        val world = com.travelaieditor.nativeapp.engine.MediaAnalyzer.stage2BuildWorldConsensus(profiles)
        assertEquals("Trip-wide majority region should be JP", "JP", world.tripRegionCode)
        val fmt = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
        assertEquals("Day 1 must resolve to JP", "JP", world.regionForDay(fmt.format(java.util.Date(day1Ms))).first)
        assertEquals("Day 4 with >=2 Hangul signs must independently resolve to KR!", "KR", world.regionForDay(fmt.format(java.util.Date(day4Ms))).first)
    }

    @Test
    fun testV14_Stage5MissedFishDetectorRescuesUncapturedSecondaryPeak() {
        val sigA = List(18) { if (it < 6) 0.16f else 0f }
        val sigB = List(18) { if (it >= 12) 0.16f else 0f }
        val frames = listOf(
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoScanFrame(2.0f, 0.80f, 0.2f, 0.5f, false, sigA),
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoScanFrame(8.0f, 0.76f, 0.2f, 0.5f, false, sigB)
        )
        val prof = com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoFullScanProfile(
            uri = dummyUri, displayName = "long.mp4", fingerprint = "flong", durationSec = 15f, width = 1920, height = 1080,
            capturedAtMs = 0L, gpsLat = null, gpsLng = null, geoSpotName = "", albumBucketName = "",
            captureHourOfDay = 12, captureFps = 60f, isHdr10Bit = false, isSilentTimelapse = false,
            hdOcrSignText = "", hdOcrRegion = "", frames = frames, candidateWindows = listOf(0.6f to 3.8f)
        )
        val existing = listOf(
            SelectClip(
                id = "s1", videoId = "v1", uri = dummyUri, displayName = "long.mp4", sourceDurationSec = 15f,
                inSec = 0.6f, outSec = 3.8f, peakSec = 2.0f, colorTag = ColorTag.BLUE, rollType = "B",
                qualityScore = 0.8f, colorSig = sigA, summary = "s1"
            )
        )
        val missed = com.travelaieditor.nativeapp.engine.MediaAnalyzer.findMissedFishWindows(prof, existing)
        assertTrue("Stage 5 must rescue uncaptured secondary peak at 8.0s!", missed.isNotEmpty())
        assertTrue("Rescued window must cover 8.0s!", 8.0f in missed.first().first..missed.first().second)
    }

    @Test
    fun testV14_Axis8SiblingClusterAndStepProgressionImmunity() {
        val twinSig = List(64) { if (it == 0) 1f else 0f }
        val stepA = SelectClip(
            id = "cook1", videoId = "vc1", uri = dummyUri, displayName = "c1", sourceDurationSec = 6f,
            inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, colorTag = ColorTag.GREEN, rollType = "B",
            qualityScore = 0.8f, subjectType = SubjectType.FOOD_SHOP, hasActionPose = true,
            semanticSig = twinSig, summary = "cook1"
        )
        val stepB = stepA.copy(id = "cook2", videoId = "vc2", displayName = "c2", summary = "cook2")
        val clustered = com.travelaieditor.nativeapp.engine.MediaAnalyzer.assignSiblingAndUniqueness(listOf(stepA, stepB))
        assertTrue("Cooking/food action steps must be tagged isStepProgression=true!", clustered.all { it.isStepProgression })
        // Verify SelfReviewEngineV7 grants step-progression immunity from DUP!
        val tcA = TimelineClip(selectId = "cook1", videoId = "vc1", uri = dummyUri, displayName = "c1", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, siblingGroupId = clustered[0].siblingGroupId, semanticSig = twinSig, isStepProgression = true)
        val tcB = TimelineClip(selectId = "cook2", videoId = "vc2", uri = dummyUri, displayName = "c2", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, siblingGroupId = clustered[1].siblingGroupId, semanticSig = twinSig, isStepProgression = true)
        assertFalse("Step-progression food/craft clips must be immune to adjacent DUP penalty!", SelfReviewEngineV7.isAdjacentDup(tcA, tcB))
    }

    @Test
    fun testV14_Bug5ScalpelFixesCrossVideoSemanticTwinDuplicate() {
        val kamoSig = List(64) { if (it == 3) 1f else 0f }
        val templeSig = List(64) { if (it == 9) 1f else 0f }
        val shrineSig = List(64) { if (it == 15) 1f else 0f }
        val clips = listOf(
            TimelineClip(selectId = "a1", videoId = "va1", uri = dummyUri, displayName = "kamo1", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.WIDE, aestheticScore = 0.82f, semanticSig = kamoSig, siblingGroupId = 7),
            TimelineClip(selectId = "a2", videoId = "va2", uri = dummyUri, displayName = "kamo2", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.WIDE, aestheticScore = 0.72f, semanticSig = kamoSig, siblingGroupId = 7),
            TimelineClip(selectId = "a3", videoId = "va3", uri = dummyUri, displayName = "end", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.MEDIUM, aestheticScore = 0.80f, semanticSig = templeSig, siblingGroupId = 8)
        )
        val bench = listOf(
            SelectClip(
                id = "fresh_shrine", videoId = "vfresh", uri = dummyUri, displayName = "shrine",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2,
                colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.MEDIUM,
                qualityScore = 0.85f, highlightScore = 0.85f, aestheticScore = 0.85f,
                semanticSig = shrineSig, siblingGroupId = 9, summary = "shrine"
            )
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 9),
            allSelects = bench,
            musicList = emptyList(),
            targetSec = 9f,
            maxRounds = 10
        )
        assertEquals("Bug 5 Fix: Scalpel must resolve cross-video semantic twin DUP (#23-#24 Kamo River)!", 0, out.report.adjSemanticDupCount)
    }

    @Test
    fun testV14_Bug6ActLabelsAlwaysMonotonicAfterSelfReview() {
        val clips = (1..6).map { i ->
            TimelineClip(
                selectId = "s$i", videoId = "v$i", uri = dummyUri, displayName = "c$i",
                sourceDurationSec = 6f, inSec = 0f, outSec = 2.5f, dayIndex = 1, sceneGroupId = i,
                shotScale = if (i % 2 == 0) ShotScale.WIDE else ShotScale.MEDIUM,
                actLabel = if (i == 4) "第4幕 呼吸沉澱" else if (i == 5) "第3幕 副歌高潮" else "第1幕 啟程"
            )
        }
        val fixed = SelfReviewEngineV7.recomputeMonotonicActLabels(TimelineDoc(clips = clips, targetDurationSec = 15))
        fun actNum(lbl: String): Int = when {
            lbl.contains("第1幕") -> 1
            lbl.contains("第2幕") -> 2
            lbl.contains("第3幕") -> 3
            lbl.contains("第4幕") -> 4
            else -> 0
        }
        for (i in 1 until fixed.clips.size) {
            assertTrue(
                "Bug 6 Fix: Act labels must NEVER regress (${fixed.clips[i - 1].actLabel} -> ${fixed.clips[i].actLabel})!",
                actNum(fixed.clips[i].actLabel) >= actNum(fixed.clips[i - 1].actLabel)
            )
        }
    }

    @Test
    fun testV14_Bug4PeopleQuotaEnforcedOnLongTwoMinuteEdit() {
        // Simulate 20 scenery slices (10 unique videos x 2 slices) + 25 walking selfie videos, target 30% people across 24 clips!
        val t0 = 1769904000000L
        val pool = mutableListOf<SelectClip>()
        for (i in 1..10) {
            pool.add(
                SelectClip(
                    id = "sc_${i}_a", videoId = "vsc_$i", uri = dummyUri, displayName = "sc_$i",
                    sourceDurationSec = 15f, inSec = 0.5f, outSec = 3.5f, peakSec = 2f,
                    capturedAtMs = t0 + i * 60_000L, dayIndex = 1, sceneGroupId = (i + 1) / 2,
                    colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE,
                    qualityScore = 0.82f, highlightScore = 0.82f, aestheticScore = 0.82f,
                    hasPeople = false, subjectType = SubjectType.ARCHITECTURE_LANDMARK, summary = "sc_a"
                )
            )
            pool.add(
                SelectClip(
                    id = "sc_${i}_b", videoId = "vsc_$i", uri = dummyUri, displayName = "sc_$i",
                    sourceDurationSec = 15f, inSec = 8.0f, outSec = 11.0f, peakSec = 9.5f,
                    capturedAtMs = t0 + i * 60_000L + 5000L, dayIndex = 1, sceneGroupId = (i + 1) / 2,
                    colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.MEDIUM,
                    qualityScore = 0.80f, highlightScore = 0.80f, aestheticScore = 0.80f,
                    hasPeople = false, subjectType = SubjectType.NATURE_SCENERY, summary = "sc_b"
                )
            )
        }
        for (i in 1..25) {
            pool.add(
                SelectClip(
                    id = "selfie_$i", videoId = "vself_$i", uri = dummyUri, displayName = "selfie_$i",
                    sourceDurationSec = 8f, inSec = 0.5f, outSec = 3.5f, peakSec = 2f,
                    capturedAtMs = t0 + i * 25_000L, dayIndex = 1, sceneGroupId = ((i % 5) + 1),
                    colorTag = ColorTag.YELLOW, rollType = "A", shotScale = ShotScale.CLOSE_UP,
                    qualityScore = 0.78f, highlightScore = 0.78f, aestheticScore = 0.78f,
                    hasPeople = true, faceAreaRatio = 0.12f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST,
                    personBehaviorTag = "MASK_WALK", subjectType = SubjectType.PEOPLE_INTERACTION,
                    siblingGroupId = 99, summary = "selfie"
                )
            )
        }
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = pool,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.30f,
            targetClipCount = 24,
            highlightOrderBias = 0.20f
        )
        val actualPeoplePct = plan.orderedClips.count { it.isTruePersonShot() } * 100f / plan.orderedClips.size
        assertTrue("Bug 4 Fix: Target 30% people must stay <= 42% (not 63%!), got ${actualPeoplePct.toInt()}%", actualPeoplePct <= 42f)
    }

    @Test
    fun testV143_CacheSchemaVersionBumpedTo18ForSegmentedBeatLockRefresh() {
        assertTrue("v14.3+ must have CACHE_SCHEMA_VERSION >= 18!", AnalysisCacheStore.CACHE_SCHEMA_VERSION >= 18)
    }

    @Test
    fun testV141_MultilingualKyotoTouristBannerPicksJapaneseOverKoreanLine() {
        // Real Fushimi Inari banner from Photo 4: JP + EN + ZH + KR on the SAME sign!
        val jpRaw = "千本鳥居は右側通行です\nPlease go right way"
        val zhRaw = "千本鳥居請向右邊通行"
        val krRaw = "센본 도리이는 우측 통행입니다"
        val (pickedText, pickedReg) = com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.pickBestMultilingualSignLine(jpRaw, zhRaw, krRaw)
        assertEquals("Multilingual Kyoto tourist sign MUST pick JP, NEVER KR!", "JP", pickedReg)
        assertTrue(pickedText.contains("千本鳥居"))
    }

    @Test
    fun testV141_SingleStrayKoreanOcrCannotHijackDayRegion() {
        val day3Ms = 1769904000000L
        val profiles = listOf(
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoFullScanProfile(
                uri = dummyUri, displayName = "stray.mp4", fingerprint = "fs1", durationSec = 10f, width = 1920, height = 1080,
                capturedAtMs = day3Ms, gpsLat = null, gpsLng = null, geoSpotName = "", albumBucketName = "Download",
                captureHourOfDay = 14, captureFps = 60f, isHdr10Bit = false, isSilentTimelapse = false,
                hdOcrSignText = "우측통행", hdOcrRegion = "KR", frames = emptyList(), candidateWindows = emptyList()
            )
        )
        val world = com.travelaieditor.nativeapp.engine.MediaAnalyzer.stage2BuildWorldConsensus(profiles)
        assertEquals("1 stray OCR sign must NOT lock whole trip to KR!", "AUTO", world.tripRegionCode)
    }

    @Test
    fun testV141_VisualLandmarkVetoCorrectsStrayKrLockToJapan() {
        val clips = (1..4).map { i ->
            SelectClip(
                id = "t$i", videoId = "vt$i", uri = dummyUri, displayName = "torii$i",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 3, sceneGroupId = 9,
                colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.8f,
                subClusterTag = "⛩️ 神社古寺", clipTopSummary = "千本鳥居隧道步道(65%)",
                regionCode = "KR", regionSource = "720p OCR共識", summary = "torii"
            )
        }
        val vetoed = com.travelaieditor.nativeapp.engine.MediaAnalyzer.applyVisualLandmarkRegionVeto(clips)
        assertTrue("Visual Landmark Veto must flip stray KR lock to JP when >=3 Torii shrines exist!", vetoed.all { it.regionCode == "JP" })
    }

    @Test
    fun testV141_Stage5NeverProducesDuplicateExcludedTwinCards() {
        val sig = List(18) { 0.05f }
        val frames = listOf(
            com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoScanFrame(5.0f, 0.72f, 0.2f, 0.5f, false, sig)
        )
        val prof = com.travelaieditor.nativeapp.engine.MediaAnalyzer.VideoFullScanProfile(
            uri = dummyUri, displayName = "heian.mp4", fingerprint = "fh1", durationSec = 8f, width = 1920, height = 1080,
            capturedAtMs = 0L, gpsLat = null, gpsLng = null, geoSpotName = "", albumBucketName = "",
            captureHourOfDay = 14, captureFps = 60f, isHdr10Bit = false, isSilentTimelapse = false,
            hdOcrSignText = "", hdOcrRegion = "", frames = frames, candidateWindows = listOf(3.3f to 6.9f)
        )
        val alreadyExcluded = listOf(
            SelectClip(
                id = "ex1", videoId = "vh1", uri = dummyUri, displayName = "heian.mp4", sourceDurationSec = 8f,
                inSec = 3.3f, outSec = 6.9f, peakSec = 5.0f, colorTag = ColorTag.GREEN, rollType = "B",
                qualityScore = 0.45f, excluded = true, summary = "⚠️無效淘汰"
            )
        )
        val missed = com.travelaieditor.nativeapp.engine.MediaAnalyzer.findMissedFishWindows(prof, alreadyExcluded)
        assertTrue("Bug A Fix: Stage 5 must NEVER duplicate an overlapping excluded window (3.3s-6.9s)!", missed.isEmpty())
    }

    @Test
    fun testV142_RockTrackSeparatesSteadyPulseFromBigHitAndMagnitudeSortedVocalBelt() {
        // Synthesize 45s 150 BPM rock track (20ms hop -> 2250 frames):
        // Steady small drum pulse every 0.4s (20 frames), BIG crash+kick accents at 12.0s & 32.0s,
        // gentle early verse vocal at 4..10s, and MASSIVE chorus vocal belting at 32..38s!
        val n = 2250
        val frames = List(n) { i ->
            val t = i * MusicAnalyzerV7.FRAME_HOP_SEC
            val onBeat = (i % 20 == 0)
            val isBigHit = (i == 600 || i == 1600) // 12.0s & 32.0s
            val low = when {
                isBigHit -> 0.96f
                onBeat -> 0.34f
                else -> 0.12f
            }
            val high = when {
                isBigHit -> 0.94f
                (i % 10 == 0) -> 0.28f
                else -> 0.10f
            }
            val mid = when {
                t in 32.0f..38.0f -> 0.92f // Huge chorus belting!
                t in 4.0f..10.0f -> 0.42f  // Modest verse vocal
                else -> 0.16f
            }
            val pitch = if (t in 32.2f..37.5f) 0.88f else if (t in 4.0f..10.0f) 0.40f else 0.15f
            MusicAnalyzerV7.FrameFeatures(
                timeSec = t,
                totalRms = (low + mid + high) / 3f,
                lowBand = low,
                midBand = mid,
                highBand = high,
                zcr = 0.08f,
                pitchHint = pitch
            )
        }
        val res = MusicAnalyzerV7.analyzeFrames(frames, 45f)
        assertTrue("150 BPM rock track must NOT be halved to 75 BPM (got ${res.bpm})!", res.bpm >= 140f)
        assertTrue("Must detect big_hit multi-band accents!", res.cutCues.any { it.kind == "big_hit" })
        val lateSTier = res.cutCues.any { it.tier == CutCueTier.S_CLIMAX && it.timeSec in 31.2f..34.0f }
        assertTrue("Late-song massive chorus climax at 32s must be promoted to S_CLIMAX!", lateSTier)
    }

    @Test
    fun testV142_SoloPianoAndFluteWithoutDrumsDetectChordAttackAndMelodicSwell() {
        // Synthesize 30s drum-free piano + flute track (near-zero lowBand kicks, strong midBand chords + soaring flute swells)
        val n = 1500
        val frames = List(n) { i ->
            val t = i * MusicAnalyzerV7.FRAME_HOP_SEC
            val chordStrike = (i == 200 || i == 450 || i == 700 || i == 950 || i == 1200) // every 5s
            val fluteSwell = t in 18.0f..21.0f
            val mid = when {
                chordStrike -> 0.88f
                fluteSwell -> 0.30f + ((t - 18.0f) / 3.0f) * 0.55f
                else -> 0.18f
            }
            val pitch = if (fluteSwell) 0.35f + ((t - 18.0f) / 3.0f) * 0.55f else 0.25f
            MusicAnalyzerV7.FrameFeatures(
                timeSec = t,
                totalRms = mid,
                lowBand = 0.03f,
                midBand = mid,
                highBand = if (fluteSwell) 0.24f else 0.08f,
                zcr = 0.07f,
                pitchHint = pitch
            )
        }
        val res = MusicAnalyzerV7.analyzeFrames(frames, 30f, suppressFalseInstrumentVocal = true)
        assertTrue("Solo piano/guitar must detect chord_attack cues even with ZERO drums!", res.cutCues.any { it.kind == "chord_attack" })
        assertTrue(
            "Solo flute/strings must detect melodic_swell or S_CLIMAX swell cue during 18s-21.5s crescendo!",
            res.cutCues.any { it.kind == "melodic_swell" || (it.tier == CutCueTier.S_CLIMAX && it.timeSec in 17.5f..21.5f) }
        )
    }

    @Test
    fun testV142_ShortSongDoesNotTriggerFalseDurationPenaltyOnFourMinEdit() {
        // 224s song segment on a 240s (4-min) target: timeline matching 224s must NOT be penalized!
        val beatsGrid = (0..580).map { it * 0.4f }
        val song = MusicItem(
            uri = dummyUri, displayName = "224s_song.mp3", durationSec = 233f, bpm = 150f, dropSec = 47f,
            beats = beatsGrid, strongDownbeats = beatsGrid.filterIndexed { idx, _ -> idx % 4 == 0 }
        )
        val clips = (0 until 56).map { i ->
            TimelineClip(
                selectId = "s$i", videoId = "v$i", uri = dummyUri, displayName = "c$i",
                sourceDurationSec = 10f, inSec = 0f, outSec = if (i % 2 == 0) 3.6f else 4.4f,
                dayIndex = 1, sceneGroupId = (i / 10) + 1,
                shotScale = if (i % 2 == 0) ShotScale.WIDE else ShotScale.CLOSE_UP,
                aestheticScore = 0.82f, coreStartSec = 0.5f, coreEndSec = 2.5f, actionHoldEndSec = 2.5f
            )
        }
        val doc = TimelineDoc(
            clips = clips,
            targetDurationSec = 240,
            musicPlan = com.travelaieditor.nativeapp.model.MusicPlan(musicItem = song, startOffsetSec = 9.2f)
        )
        val (scoreAt240, _) = SelfReviewEngineV7.evaluateDiagnostics(doc, listOf(song), targetSec = 240f)
        val (scoreAt224, _) = SelfReviewEngineV7.evaluateDiagnostics(doc, listOf(song), targetSec = 223.8f)
        assertEquals("224s edit on 240s target must score identically to 224s target (zero false durPen)!", scoreAt224, scoreAt240)
        assertTrue("224s edit with aligned beats must score >= 88 (got $scoreAt240)!", scoreAt240 >= 88)
    }

    @Test
    fun testV142_IntraChapterInterleaverFixesAdjacentDuplicatesAndWideWall() {
        // Zero unused bench clips! Two same-video slices sit back-to-back in chapter 1, followed by distinct shots in same chapter.
        val clips = listOf(
            TimelineClip(selectId = "a1", videoId = "vSame", uri = dummyUri, displayName = "same1", sourceDurationSec = 10f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, coreStartSec = 0.5f, coreEndSec = 2.2f, actionHoldEndSec = 2.2f),
            TimelineClip(selectId = "a2", videoId = "vSame", uri = dummyUri, displayName = "same2", sourceDurationSec = 10f, inSec = 5f, outSec = 8f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, coreStartSec = 5.5f, coreEndSec = 7.2f, actionHoldEndSec = 7.2f),
            TimelineClip(selectId = "b1", videoId = "vOther1", uri = dummyUri, displayName = "other1", sourceDurationSec = 10f, inSec = 0f, outSec = 3.5f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.CLOSE_UP, coreStartSec = 0.5f, coreEndSec = 2.2f, actionHoldEndSec = 2.2f),
            TimelineClip(selectId = "b2", videoId = "vOther2", uri = dummyUri, displayName = "other2", sourceDurationSec = 10f, inSec = 0f, outSec = 2.5f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.MEDIUM, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f)
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 12),
            allSelects = emptyList(),
            musicList = emptyList(),
            targetSec = 12f,
            maxRounds = 8
        )
        assertEquals("Intra-chapter interleaver must separate adjacent same-video slices even with ZERO bench clips!", 0, out.report.adjSemanticDupCount)
    }

    @Test
    fun testV143_LoudWallSecondHalfStillDetectsBigHitAccents() {
        // 30s loud-wall track (normLufs >= 0.70 throughout 2nd half) with crash cymbal + kick bursts at 18.0s & 24.0s
        val n = 1500
        val frames = List(n) { i ->
            val t = i * MusicAnalyzerV7.FRAME_HOP_SEC
            val isLoudHalf = t >= 12.0f
            val isCrashHit = (i == 900 || i == 1200) // 18.0s & 24.0s
            val low = when {
                isCrashHit -> 0.96f
                isLoudHalf -> 0.56f
                else -> 0.20f
            }
            val high = when {
                isCrashHit -> 0.95f
                isLoudHalf -> 0.52f
                else -> 0.16f
            }
            val mid = if (isLoudHalf) 0.68f else 0.25f
            MusicAnalyzerV7.FrameFeatures(t, (low + mid + high) / 3f, low, mid, high, 0.09f, 0.5f)
        }
        val res = MusicAnalyzerV7.analyzeFrames(frames, 30f)
        val hasLateHit = res.cutCues.any { it.kind == "big_hit" && it.timeSec >= 16.0f }
        assertTrue("Loud-wall second half must STILL detect big_hit crash/kick accents (at 18s/24s)!", hasLateHit)
    }

    @Test
    fun testV143_ChapterBufferGuardPreventsFourSameVideoJumpCuts() {
        // Simulate 1 long night-river video with 4 slices in its own solo chapter + other daytime clips
        val t0 = 1769904000000L
        val pool = mutableListOf<SelectClip>()
        for (i in 1..4) {
            pool.add(
                SelectClip(
                    id = "river_$i", videoId = "v_night_river", uri = dummyUri, displayName = "river.mp4",
                    sourceDurationSec = 28f, inSec = (i - 1) * 6f, outSec = (i - 1) * 6f + 4f, peakSec = (i - 1) * 6f + 2f,
                    capturedAtMs = t0 + i * 5000L, dayIndex = 1, sceneGroupId = 2,
                    colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE,
                    qualityScore = 0.85f, highlightScore = 0.85f, aestheticScore = 0.85f,
                    subjectType = SubjectType.NATURE_WATER, summary = "river_$i"
                )
            )
        }
        for (i in 1..10) {
            pool.add(
                SelectClip(
                    id = "day_$i", videoId = "v_day_$i", uri = dummyUri, displayName = "day_$i.mp4",
                    sourceDurationSec = 10f, inSec = 0f, outSec = 4f, peakSec = 2f,
                    capturedAtMs = t0 - 3600_000L + i * 30_000L, dayIndex = 1, sceneGroupId = 1,
                    colorTag = ColorTag.BLUE, rollType = "B", shotScale = if (i % 2 == 0) ShotScale.WIDE else ShotScale.MEDIUM,
                    qualityScore = 0.80f, highlightScore = 0.80f, aestheticScore = 0.80f,
                    subjectType = SubjectType.ARCHITECTURE_LANDMARK, summary = "day_$i"
                )
            )
        }
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = pool,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.20f,
            targetClipCount = 14,
            highlightOrderBias = 0.20f
        )
        val riverSlicesUsed = plan.orderedClips.count { it.videoId == "v_night_river" }
        assertEquals("Solo-chapter night river video must NEVER be sliced into 4 back-to-back jump cuts!", 1, riverSlicesUsed)
    }

    @Test
    fun testV144_BatchDedupSweepAndTieBreakerEscapeZeroDupPlateau() {
        // Simulate a timeline stuck on dupScore==0 (4 adjacent duplicate pairs including the final clip pair!)
        val clips = listOf(
            TimelineClip(selectId = "s1", videoId = "vA", uri = dummyUri, displayName = "a1", sourceDurationSec = 10f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, siblingGroupId = 10, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f),
            TimelineClip(selectId = "s2", videoId = "vA", uri = dummyUri, displayName = "a2", sourceDurationSec = 10f, inSec = 4f, outSec = 7f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.MEDIUM, siblingGroupId = 10, coreStartSec = 4.5f, coreEndSec = 6.0f, actionHoldEndSec = 6.0f),
            TimelineClip(selectId = "s3", videoId = "vB", uri = dummyUri, displayName = "b1", sourceDurationSec = 10f, inSec = 0f, outSec = 3.6f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.CLOSE_UP, siblingGroupId = 20, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f),
            TimelineClip(selectId = "s4", videoId = "vB", uri = dummyUri, displayName = "b2", sourceDurationSec = 10f, inSec = 4f, outSec = 7.6f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, siblingGroupId = 20, coreStartSec = 4.5f, coreEndSec = 6.0f, actionHoldEndSec = 6.0f),
            TimelineClip(selectId = "s5", videoId = "vC", uri = dummyUri, displayName = "c1", sourceDurationSec = 10f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.MEDIUM, siblingGroupId = 30, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f),
            TimelineClip(selectId = "s6", videoId = "vC", uri = dummyUri, displayName = "c2", sourceDurationSec = 10f, inSec = 4f, outSec = 7f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.CLOSE_UP, siblingGroupId = 30, coreStartSec = 4.5f, coreEndSec = 6.0f, actionHoldEndSec = 6.0f)
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 20),
            allSelects = emptyList(),
            musicList = emptyList(),
            targetSec = 20f,
            maxRounds = 10
        )
        assertEquals("v14.4 Batch Dedup Sweep must break ALL 3 adjacent dup pairs (including last pair!) in 1 run!", 0, out.report.adjSemanticDupCount)
        assertTrue("Score must jump well above 85 once dupScore==0 plateau is broken (got ${out.score})!", out.score >= 85)
    }

    @Test
    fun testV15_CrosswalkTransitHardCappedUnder23Seconds() {
        val beatsGrid = (0..120).map { it * 0.4f }
        val song = MusicItem(
            uri = dummyUri, displayName = "150bpm.mp3", durationSec = 48f, bpm = 150f, dropSec = 16f,
            beats = beatsGrid, strongDownbeats = beatsGrid.filterIndexed { i, _ -> i % 4 == 0 }
        )
        val clips = listOf(
            TimelineClip(selectId = "h1", videoId = "vh1", uri = dummyUri, displayName = "torii.mp4", sourceDurationSec = 12f, inSec = 0f, outSec = 4.0f, shotScale = ShotScale.WIDE, aestheticScore = 0.85f, coreStartSec = 0.5f, coreEndSec = 2.5f, actionHoldEndSec = 2.5f),
            TimelineClip(selectId = "t1", videoId = "vt1", uri = dummyUri, displayName = "crosswalk.mp4", sourceDurationSec = 12f, inSec = 0f, outSec = 5.6f, shotScale = ShotScale.WIDE, clipTopSummary = "斑馬線十字路口車流過場(70%)", storyRole = "CHAPTER_BRIDGE", coreStartSec = 0.5f, coreEndSec = 1.4f, actionHoldEndSec = 1.4f),
            TimelineClip(selectId = "h2", videoId = "vh2", uri = dummyUri, displayName = "shrine.mp4", sourceDurationSec = 12f, inSec = 0f, outSec = 4.0f, shotScale = ShotScale.MEDIUM, aestheticScore = 0.88f, coreStartSec = 0.5f, coreEndSec = 2.5f, actionHoldEndSec = 2.5f)
        )
        val doc = TimelineDoc(
            clips = clips,
            targetDurationSec = 14,
            musicPlan = com.travelaieditor.nativeapp.model.MusicPlan(musicItem = song, startOffsetSec = 0f)
        )
        val planned = BeatCutPlannerV7.planGlobalBeatCuts(doc, listOf(song), 14f)
        val transitDur = planned.timeline.clips[1].playDurationSec
        assertTrue("v15.0 Crosswalk/Transit B-roll must NEVER drag to 5.6s (must be <= 2.35s, got $transitDur)!", transitDur <= 2.35f)
    }

    @Test
    fun testV15_EstablishingBeforePersonRuleAndBackgroundWhiplashDetection() {
        val t0 = 1769904000000L
        val pool = listOf(
            SelectClip(
                id = "p1", videoId = "vp1", uri = dummyUri, displayName = "person1.mp4", sourceDurationSec = 8f,
                inSec = 0f, outSec = 3f, capturedAtMs = t0, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.YELLOW, rollType = "A", shotScale = ShotScale.CLOSE_UP,
                hasPeople = true, faceAreaRatio = 0.14f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST,
                qualityScore = 0.82f, highlightScore = 0.82f, aestheticScore = 0.80f, summary = "p1"
            ),
            SelectClip(
                id = "e1", videoId = "ve1", uri = dummyUri, displayName = "shrine_wide.mp4", sourceDurationSec = 8f,
                inSec = 0f, outSec = 3f, capturedAtMs = t0 + 10_000L, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE,
                hasPeople = false, subjectType = SubjectType.ARCHITECTURE_LANDMARK,
                qualityScore = 0.84f, highlightScore = 0.84f, aestheticScore = 0.85f, summary = "e1"
            ),
            SelectClip(
                id = "p2", videoId = "vp2", uri = dummyUri, displayName = "person2.mp4", sourceDurationSec = 8f,
                inSec = 0f, outSec = 3f, capturedAtMs = t0 + 20_000L, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.YELLOW, rollType = "A", shotScale = ShotScale.CLOSE_UP,
                hasPeople = true, faceAreaRatio = 0.12f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST,
                qualityScore = 0.78f, highlightScore = 0.78f, aestheticScore = 0.78f, summary = "p2"
            )
        )
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = pool,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.50f,
            targetClipCount = 3,
            highlightOrderBias = 0.20f
        )
        assertFalse("v15.0 Establishing-Before-Person Rule: Chapter must open with Wide Establishing shot, not closeup selfie!", plan.orderedClips.first().isTruePersonShot())
        assertTrue(
            "v15.0 Background Whiplash Detector must flag Person(Group 1) -> Person(Group 2)!",
            com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.isPersonBackgroundWhiplash(
                true, true, 1, 2, com.travelaieditor.nativeapp.model.LightingMood.DAYLIGHT, com.travelaieditor.nativeapp.model.LightingMood.INDOOR_WARM, emptyList(), emptyList()
            )
        )
    }

    @Test
    fun testV151_FiveTierPyramidGradingAndAnimalCrosswalkExemption() {
        val crownHero = SelectClip(
            id = "t1", videoId = "v1", uri = dummyUri, displayName = "torii.mp4", sourceDurationSec = 8f,
            inSec = 0f, outSec = 3f, colorTag = ColorTag.RED, rollType = "B",
            qualityScore = 0.85f, highlightScore = 0.88f, aestheticScore = 0.86f, nimaScore10 = 6.2f, summary = "t1"
        )
        val emptyRoad = SelectClip(
            id = "t4", videoId = "v2", uri = dummyUri, displayName = "road.mp4", sourceDurationSec = 8f,
            inSec = 0f, outSec = 3f, colorTag = ColorTag.GREEN, rollType = "B",
            qualityScore = 0.65f, highlightScore = 0.62f, aestheticScore = 0.58f, clipTopSummary = "斑馬線十字路口空馬路(70%)", summary = "t4"
        )
        val deerCrossing = emptyRoad.copy(id = "deer", isAnimalHero = true, clipTopSummary = "奈良小鹿斑馬線過馬路(80%)")
        val nightTraffic = emptyRoad.copy(id = "tl", captureGrammar = "TIMELAPSE", lightingMood = com.travelaieditor.nativeapp.model.LightingMood.NIGHT, aestheticScore = 0.78f)
        val reserve = SelectClip(
            id = "t5", videoId = "v5", uri = dummyUri, displayName = "res.mp4", sourceDurationSec = 8f,
            inSec = 0f, outSec = 3f, colorTag = ColorTag.GREEN, rollType = "B",
            qualityScore = 0.50f, highlightScore = 0.44f, aestheticScore = 0.46f, summary = "t5"
        )
        assertEquals("Crown Hero must be Tier 1!", 1, com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.editorialTierOf(crownHero, 5.5f))
        assertEquals("Empty crosswalk must be Tier 4 Transit!", 4, com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.editorialTierOf(emptyRoad, 5.5f))
        assertEquals("Low-score usable clip must be Tier 5 Reserve Vault!", 5, com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.editorialTierOf(reserve, 5.5f))
        assertTrue("Empty road must be classified as Transit B-roll!", com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.isTransitBroll(emptyRoad))
        assertFalse("Animal crossing street MUST be exempt from empty-road Transit cap!", com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.isTransitBroll(deerCrossing))
        assertFalse("Timelapse night traffic MUST be exempt from empty-road Transit cap!", com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.isTransitBroll(nightTraffic))
    }

    @Test
    fun testV151_CandidateOWhiplashBreakerRepairsPersonBackgroundJump() {
        val clips = listOf(
            TimelineClip(selectId = "s0", videoId = "v0", uri = dummyUri, displayName = "est0", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, hasPeople = false, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f),
            TimelineClip(selectId = "s1", videoId = "v1", uri = dummyUri, displayName = "p_indoor", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.CLOSE_UP, hasPeople = true, faceAreaRatio = 0.14f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, lightingMood = com.travelaieditor.nativeapp.model.LightingMood.INDOOR_WARM, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f),
            TimelineClip(selectId = "s2", videoId = "v2", uri = dummyUri, displayName = "p_outdoor", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.CLOSE_UP, hasPeople = true, faceAreaRatio = 0.14f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, lightingMood = com.travelaieditor.nativeapp.model.LightingMood.DAYLIGHT, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f),
            TimelineClip(selectId = "s3", videoId = "v3", uri = dummyUri, displayName = "est2", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.WIDE, hasPeople = false, lightingMood = com.travelaieditor.nativeapp.model.LightingMood.DAYLIGHT, coreStartSec = 0.5f, coreEndSec = 2.0f, actionHoldEndSec = 2.0f)
        )
        val out = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = TimelineDoc(clips = clips, targetDurationSec = 12, peopleFocusBias = 0.50f),
            allSelects = emptyList(),
            musicList = emptyList(),
            targetSec = 12f,
            maxRounds = 8
        )
        // Candidate O should swap s2 (outdoor person in group 2) with s3 (outdoor establishing wide in group 2), eliminating the whiplash!
        val stillHasWhiplash = (1 until out.timeline.clips.size).any { i ->
            val a = out.timeline.clips[i - 1]; val b = out.timeline.clips[i]
            com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.isPersonBackgroundWhiplash(
                a.isTruePersonShot(), b.isTruePersonShot(), a.sceneGroupId, b.sceneGroupId, a.lightingMood, b.lightingMood, a.semanticSig, b.semanticSig
            )
        }
        assertFalse("v15.1 Candidate O must repair Person(Indoor G1)->Person(Outdoor G2) whiplash by promoting G2 establishing shot!", stillHasWhiplash)
    }

    @Test
    fun testV16_DynamicPercentilePyramidAdaptsToRainyLowScoreTrip() {
        // Simulate an overcast/rainy trip where ALL clips have modest scores (0.40..0.62) — old hardcoded 0.68 threshold would leave S/A empty!
        val rainyPool = (1..10).map { i ->
            SelectClip(
                id = "rain_$i", videoId = "vr_$i", uri = dummyUri, displayName = "rain_$i.mp4",
                sourceDurationSec = 8f, inSec = 0f, outSec = 3f, colorTag = ColorTag.BLUE, rollType = "B",
                qualityScore = 0.55f, highlightScore = 0.40f + i * 0.022f, aestheticScore = 0.52f,
                nimaScore10 = 3.8f + i * 0.12f, summary = "rain_$i"
            )
        }
        val th = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.computeProjectTierThresholds(rainyPool)
        val grades = rainyPool.map { com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.gradeClip(it, th) }
        assertTrue("v16.0 Dynamic Percentile Pyramid must still crown Top-15% S_CROWN shots even on rainy overcast trips!", grades.any { it == com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.S_CROWN })
        assertTrue("v16.0 Dynamic Percentile Pyramid must classify Core A_CORE shots!", grades.any { it == com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.EditorialGrade.A_CORE })
    }

    @Test
    fun testV16_DynamicSliceBudgetHandlesFiveGoProLongVideosForTwoMinEdit() {
        // Only 5 long 40s GoPro skiing videos, each with 4 distinct highlight slices = 20 total slices, target 16 clips!
        val t0 = 1769904000000L
        val pool = mutableListOf<SelectClip>()
        for (v in 1..5) {
            for (s in 0..3) {
                pool.add(
                    SelectClip(
                        id = "gp_${v}_$s", videoId = "gopro_$v", uri = dummyUri, displayName = "gopro_$v.mp4",
                        sourceDurationSec = 40f, inSec = s * 9f, outSec = s * 9f + 4f, peakSec = s * 9f + 2f,
                        capturedAtMs = t0 + v * 60_000L + s * 9_000L, dayIndex = 1, sceneGroupId = 1,
                        colorTag = ColorTag.BLUE, rollType = "B", shotScale = if (s % 2 == 0) ShotScale.WIDE else ShotScale.MEDIUM,
                        qualityScore = 0.80f, highlightScore = 0.78f, aestheticScore = 0.78f,
                        subjectType = SubjectType.NATURE_SCENERY, summary = "gp_${v}_$s"
                    )
                )
            }
        }
        val plan = com.travelaieditor.nativeapp.engine.ChapterStoryPlanner.planNarrative(
            clusteredSelects = pool,
            theme = com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG,
            hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL,
            peopleFocusBias = 0.15f,
            targetClipCount = 16,
            highlightOrderBias = 0.25f
        )
        assertTrue("v16.0 Dynamic Slice Budget must yield >= 14 slices from 5 long 40s GoPro videos (got ${plan.orderedClips.size})!", plan.orderedClips.size >= 14)
    }

    @Test
    fun testV16_ScenarioAdaptiveRubricExemptsHighPeopleMvFromWhiplash() {
        val clips = listOf(
            TimelineClip(selectId = "p1", videoId = "v1", uri = dummyUri, displayName = "p1", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.CLOSE_UP, hasPeople = true, faceAreaRatio = 0.15f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, lightingMood = com.travelaieditor.nativeapp.model.LightingMood.INDOOR_WARM, coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f),
            TimelineClip(selectId = "p2", videoId = "v2", uri = dummyUri, displayName = "p2", sourceDurationSec = 8f, inSec = 0f, outSec = 3.6f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.MEDIUM, hasPeople = true, faceAreaRatio = 0.15f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, lightingMood = com.travelaieditor.nativeapp.model.LightingMood.DAYLIGHT, coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f),
            TimelineClip(selectId = "p3", videoId = "v3", uri = dummyUri, displayName = "p3", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 3, shotScale = ShotScale.CLOSE_UP, hasPeople = true, faceAreaRatio = 0.15f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, lightingMood = com.travelaieditor.nativeapp.model.LightingMood.NIGHT, coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f)
        )
        val vlogDoc = TimelineDoc(clips = clips, targetDurationSec = 10, peopleFocusBias = 0.40f, hookStyle = com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL)
        val mvDoc = TimelineDoc(clips = clips, targetDurationSec = 10, peopleFocusBias = 0.80f, hookStyle = com.travelaieditor.nativeapp.model.HookStyle.MONTAGE_TEASER)
        val (vlogScore, _) = SelfReviewEngineV7.evaluateDiagnostics(vlogDoc, emptyList(), 10f)
        val (mvScore, _) = SelfReviewEngineV7.evaluateDiagnostics(mvDoc, emptyList(), 10f)
        assertTrue("v16.0 High-People MV/Montage must NOT be penalized for Match-Cut cross-background people cuts (mv=$mvScore > vlog=$vlogScore)!", mvScore > vlogScore)
    }

    @Test
    fun testV16_DiegeticNoMusicRhythmPlansCutsFromNativeAudioAndActions() {
        val clips = listOf(
            TimelineClip(selectId = "d1", videoId = "vd1", uri = dummyUri, displayName = "laugh.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 3f, audioSceneTag = "laughter", nativeAudioPriority = true, coreStartSec = 0.5f, coreEndSec = 2.6f, actionHoldEndSec = 2.6f),
            TimelineClip(selectId = "d2", videoId = "vd2", uri = dummyUri, displayName = "road.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 4f, clipTopSummary = "空斑馬線過場(70%)", storyRole = "CHAPTER_BRIDGE", coreStartSec = 0.5f, coreEndSec = 1.4f, actionHoldEndSec = 1.4f),
            TimelineClip(selectId = "d3", videoId = "vd3", uri = dummyUri, displayName = "vista.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 4f, aestheticScore = 0.85f, coreStartSec = 0.5f, coreEndSec = 2.8f, actionHoldEndSec = 2.8f)
        )
        val doc = TimelineDoc(clips = clips, targetDurationSec = 9) // ZERO BGM!
        val planned = BeatCutPlannerV7.planGlobalBeatCuts(doc, emptyList(), 9f)
        assertTrue("v16.0 Diegetic No-Music Rhythm must align cuts even with ZERO BGM (aligned=${planned.alignedCuts})!", planned.alignedCuts >= 2)
        assertTrue("Transit B-roll in no-music mode must still be capped <= 2.3s!", planned.timeline.clips[1].playDurationSec <= 2.3f)
    }

    @Test
    fun testV16_DirectorPrescriptionsDiagnoseAndExecuteClimaxUpgrade() {
        val clips = listOf(
            TimelineClip(selectId = "c0", videoId = "vc0", uri = dummyUri, displayName = "open.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, aestheticScore = 0.82f, actLabel = "第1幕 開場建立", coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f),
            TimelineClip(selectId = "c1", videoId = "vc1", uri = dummyUri, displayName = "weak_chorus.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3.6f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.MEDIUM, aestheticScore = 0.52f, actLabel = "第3幕 副歌高潮", matchedCueTier = "S_CLIMAX:drop", coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f),
            TimelineClip(selectId = "c2", videoId = "vc2", uri = dummyUri, displayName = "outro.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3.2f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, aestheticScore = 0.84f, actLabel = "第4幕 餘韻收尾", coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f)
        )
        val bench = listOf(
            SelectClip(
                id = "crown_hero", videoId = "vcrown", uri = dummyUri, displayName = "crown_torii.mp4",
                sourceDurationSec = 8f, inSec = 0f, outSec = 3.6f, dayIndex = 1, sceneGroupId = 1,
                colorTag = ColorTag.RED, rollType = "B", shotScale = ShotScale.MEDIUM,
                qualityScore = 0.90f, highlightScore = 0.92f, aestheticScore = 0.92f, summary = "crown"
            )
        )
        val doc = TimelineDoc(clips = clips, targetDurationSec = 10)
        val (_, rep) = SelfReviewEngineV7.evaluateDiagnostics(doc, emptyList(), 10f)
        val rx = SelfReviewEngineV7.diagnosePrescriptions(doc, rep)
        assertTrue("Director Gatekeeper must prescribe RX_CLIMAX_UPGRADE for 0.52 aesthetic clip on S_CLIMAX!", SelfReviewEngineV7.DirectorRx.RX_CLIMAX_UPGRADE in rx)
        val out = SelfReviewEngineV7.runClosedLoopReview(doc, bench, emptyList(), 10f, maxRounds = 8)
        assertTrue("Co-Loop must execute RX_CLIMAX_UPGRADE and swap in crown_hero!", out.timeline.clips.any { it.videoId == "vcrown" })
    }

    @Test
    fun testV161_CandidateQOutroPolishReplacesMaskedSelfieCloserWithScenicCloser() {
        val clips = listOf(
            TimelineClip(selectId = "o0", videoId = "vo0", uri = dummyUri, displayName = "open.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, aestheticScore = 0.84f, coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f),
            TimelineClip(selectId = "o1", videoId = "vo1", uri = dummyUri, displayName = "mid.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3.6f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.MEDIUM, aestheticScore = 0.82f, coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f),
            TimelineClip(selectId = "o2", videoId = "vo2", uri = dummyUri, displayName = "mask_closer.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.CLOSE_UP, hasPeople = true, faceAreaRatio = 0.14f, personRole = com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, personBehaviorTag = "MASK_WALK", aestheticScore = 0.72f, coreStartSec = 0.5f, coreEndSec = 2f, actionHoldEndSec = 2f)
        )
        val bench = listOf(
            SelectClip(
                id = "scenic_outro", videoId = "voutro", uri = dummyUri, displayName = "kamogawa_outro.mp4",
                sourceDurationSec = 8f, inSec = 0f, outSec = 3.2f, dayIndex = 1, sceneGroupId = 2,
                colorTag = ColorTag.BLUE, rollType = "B", shotScale = ShotScale.WIDE,
                hasPeople = false, qualityScore = 0.86f, highlightScore = 0.88f, aestheticScore = 0.88f, summary = "outro"
            )
        )
        val doc = TimelineDoc(clips = clips, targetDurationSec = 10, peopleFocusBias = 0.40f)
        val (_, rep) = SelfReviewEngineV7.evaluateDiagnostics(doc, emptyList(), 10f)
        assertTrue("Director must prescribe RX_OUTRO_POLISH for MASK_WALK closer!", SelfReviewEngineV7.DirectorRx.RX_OUTRO_POLISH in SelfReviewEngineV7.diagnosePrescriptions(doc, rep))
        val out = SelfReviewEngineV7.runClosedLoopReview(doc, bench, emptyList(), 10f, maxRounds = 8)
        assertEquals("v16.1 Candidate Q must replace MASK_WALK closer with scenic_outro!", "voutro", out.timeline.clips.last().videoId)
    }

    @Test
    fun testV163_StratifiedFineSubjectPoolsAndSiblingSCapProtectKamogawaNight() {
        val selects = listOf(
            // 4 high-saturation Torii Landmark clips (2 from same video -> Sibling S-Cap must allow ONLY 1 S_CROWN!)
            SelectClip(id = "t1", videoId = "vt1", uri = dummyUri, displayName = "torii1.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 4f, dayIndex = 1, colorTag = ColorTag.BLUE, rollType = "B", subjectType = SubjectType.ARCHITECTURE_LANDMARK, qualityScore = 0.90f, highlightScore = 0.92f, aestheticScore = 0.90f, summary = "t1"),
            SelectClip(id = "t2", videoId = "vt1", uri = dummyUri, displayName = "torii1_b.mp4", sourceDurationSec = 10f, inSec = 5f, outSec = 9f, dayIndex = 1, colorTag = ColorTag.BLUE, rollType = "B", subjectType = SubjectType.ARCHITECTURE_LANDMARK, qualityScore = 0.89f, highlightScore = 0.91f, aestheticScore = 0.89f, summary = "t2"),
            SelectClip(id = "t3", videoId = "vt2", uri = dummyUri, displayName = "torii2.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 4f, dayIndex = 1, colorTag = ColorTag.BLUE, rollType = "B", subjectType = SubjectType.ARCHITECTURE_LANDMARK, qualityScore = 0.82f, highlightScore = 0.82f, aestheticScore = 0.80f, summary = "t3"),
            SelectClip(id = "t4", videoId = "vt3", uri = dummyUri, displayName = "torii3.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 4f, dayIndex = 1, colorTag = ColorTag.BLUE, rollType = "B", subjectType = SubjectType.ARCHITECTURE_LANDMARK, qualityScore = 0.72f, highlightScore = 0.72f, aestheticScore = 0.72f, summary = "t4"),
            // 2 Kamogawa River Night clips (lower raw score than sunlit Torii, in NATURE_WATER pool on Day 3!)
            SelectClip(id = "k1", videoId = "vk1", uri = dummyUri, displayName = "kamo_night.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 4f, dayIndex = 3, colorTag = ColorTag.BLUE, rollType = "B", subjectType = SubjectType.NATURE_WATER, lightingMood = LightingMood.NIGHT, qualityScore = 0.70f, highlightScore = 0.70f, aestheticScore = 0.74f, summary = "k1"),
            SelectClip(id = "k2", videoId = "vk2", uri = dummyUri, displayName = "kamo_dusk.mp4", sourceDurationSec = 10f, inSec = 0f, outSec = 4f, dayIndex = 3, colorTag = ColorTag.BLUE, rollType = "B", subjectType = SubjectType.NATURE_WATER, lightingMood = LightingMood.NIGHT, qualityScore = 0.62f, highlightScore = 0.62f, aestheticScore = 0.64f, summary = "k2"),
            // 1 poor small-pool Food clip -> Quality Floor must prevent inflating poor footage to S_CROWN!
            SelectClip(id = "f_bad", videoId = "vf1", uri = dummyUri, displayName = "blur_food.mp4", sourceDurationSec = 6f, inSec = 0f, outSec = 3f, dayIndex = 2, colorTag = ColorTag.GREEN, rollType = "B", subjectType = SubjectType.FOOD_SHOP, qualityScore = 0.42f, highlightScore = 0.42f, aestheticScore = 0.40f, summary = "fb")
        )
        val grades = ChapterStoryPlanner.computeStratifiedGrades(selects)
        assertEquals("Kamogawa Night in its own NATURE_WATER pool must earn S_CROWN!", ChapterStoryPlanner.EditorialGrade.S_CROWN, grades["k1"])
        assertEquals("Top Torii clip earns S_CROWN!", ChapterStoryPlanner.EditorialGrade.S_CROWN, grades["t1"])
        assertTrue("Sibling S-Cap must demote duplicate slice from same video vt1 below S_CROWN!", grades["t2"] != ChapterStoryPlanner.EditorialGrade.S_CROWN)
        assertTrue("Quality floor must prevent poor 0.42 single-clip pool from inflating to S_CROWN!", grades["f_bad"] != ChapterStoryPlanner.EditorialGrade.S_CROWN)
    }

    @Test
    fun testV163_PersonFramingFourHardRedlinesBlockCroppedAndBigHeadAndPhoneFromSTier() {
        val edgeCropped = SelectClip(
            id = "p_crop", videoId = "vp1", uri = dummyUri, displayName = "edge.mp4", sourceDurationSec = 6f, inSec = 0f, outSec = 4f,
            colorTag = ColorTag.YELLOW, rollType = "A", subjectType = SubjectType.PEOPLE_INTERACTION, hasPeople = true,
            faceAreaRatio = 0.08f, focusX = 0.12f, faceCroppedRatio = 0.60f, qualityScore = 0.88f, highlightScore = 0.90f, aestheticScore = 0.88f, summary = "edge"
        )
        val bigHeadNoSmile = SelectClip(
            id = "p_big", videoId = "vp2", uri = dummyUri, displayName = "bighead.mp4", sourceDurationSec = 6f, inSec = 0f, outSec = 4f,
            colorTag = ColorTag.YELLOW, rollType = "A", subjectType = SubjectType.PEOPLE_INTERACTION, hasPeople = true,
            faceAreaRatio = 0.15f, focusX = 0.50f, faceExpressionLabel = "自然神態", qualityScore = 0.88f, highlightScore = 0.90f, aestheticScore = 0.88f, summary = "big"
        )
        val phoneLaughter = SelectClip(
            id = "p_phone", videoId = "vp3", uri = dummyUri, displayName = "phone.mp4", sourceDurationSec = 6f, inSec = 0f, outSec = 4f,
            colorTag = ColorTag.YELLOW, rollType = "A", subjectType = SubjectType.PEOPLE_INTERACTION, hasPeople = true,
            faceAreaRatio = 0.06f, focusX = 0.50f, audioSceneTag = "laughter", clipTopSummary = "低頭看手機或調整設備(62%)",
            qualityScore = 0.86f, highlightScore = 0.88f, aestheticScore = 0.85f, summary = "phone"
        )
        val cleanSmile = SelectClip(
            id = "p_hero", videoId = "vp4", uri = dummyUri, displayName = "tower_smile.mp4", sourceDurationSec = 6f, inSec = 0f, outSec = 4f,
            colorTag = ColorTag.YELLOW, rollType = "A", subjectType = SubjectType.PEOPLE_INTERACTION, hasPeople = true,
            faceAreaRatio = 0.06f, focusX = 0.52f, faceExpressionLabel = "微笑", clipTopSummary = "主角開心微笑看鏡頭(68%)",
            qualityScore = 0.86f, highlightScore = 0.88f, aestheticScore = 0.88f, summary = "hero"
        )
        val grades = ChapterStoryPlanner.computeStratifiedGrades(listOf(edgeCropped, bigHeadNoSmile, phoneLaughter, cleanSmile))
        assertEquals("Severe edge-cropped face (>=0.40) must be hard-rejected as X_REJECT!", ChapterStoryPlanner.EditorialGrade.X_REJECT, grades["p_crop"])
        assertTrue("Big-head unsmiling selfie must be capped at B_SUPPORT or lower!", (grades["p_big"]?.tierRank ?: 1) >= ChapterStoryPlanner.EditorialGrade.B_SUPPORT.tierRank)
        assertTrue("Phone-gazing with laughter must NEVER get S_CROWN!", grades["p_phone"] != ChapterStoryPlanner.EditorialGrade.S_CROWN)
        assertEquals("Clean centered smiling hero earns S_CROWN!", ChapterStoryPlanner.EditorialGrade.S_CROWN, grades["p_hero"])
    }

    @Test
    fun testV163_Stage4AutoTrimsTwoSecHeadCutIntroAndKeepsCleanThreeSecWindow() {
        // Simulates user's exact 5-second clip: 0.0s..1.9s cropped head, 2.0s..5.0s clean centered framing!
        val samples = (0..50).map { idx ->
            val t = idx * 0.10f
            val isBadIntro = t < 2.0f
            com.travelaieditor.nativeapp.model.ClipMicroSample(
                tSec = t,
                appeal = if (isBadIntro) 0.40f else if (t in 3.2f..3.6f) 0.94f else 0.80f,
                focusX = if (isBadIntro) 0.12f else 0.52f,
                faceCropped = isBadIntro,
                headCut = isBadIntro,
                eyesOpenProb = 0.95f
            )
        }
        val cal = MediaAnalyzer.calibrateFramingAndTrim(samples, inSec = 0f, outSec = 5f, fallbackPeakSec = 1.2f)
        assertTrue("Stage 4 must trim off the 2.0s cropped-head intro (cleanIn=${cal.cleanInSec})!", cal.cleanInSec >= 1.9f)
        assertTrue("Stage 4 must keep the clean 3.0s tail (cleanOut=${cal.cleanOutSec})!", cal.cleanOutSec >= 4.8f)
        assertTrue("Stage 4 must move peakSec into the clean zone (peak=${cal.calibratedPeakSec})!", cal.calibratedPeakSec >= 2.0f)
        assertEquals("Kept clean window must have 0% faceCroppedRatio!", 0f, cal.faceCroppedRatio, 0.01f)
        assertEquals("Clean median focusX must center on 0.52 (ignoring 0.12 bad intro)!", 0.52f, cal.cleanMedianFocusX, 0.02f)
    }

    @Test
    fun testV163_BeatCutPlannerStrictlyRespectsStableInSecSafeWindow() {
        val clips = listOf(
            TimelineClip(
                selectId = "s0", videoId = "vs0", uri = dummyUri, displayName = "trimmed.mp4",
                sourceDurationSec = 6f, inSec = 2.0f, outSec = 5.0f,
                stableInSec = 2.0f, stableOutSec = 5.0f,
                peakSec = 3.5f, coreStartSec = 2.8f, coreEndSec = 4.2f, actionHoldEndSec = 4.2f
            ),
            TimelineClip(
                selectId = "s1", videoId = "vs1", uri = dummyUri, displayName = "next.mp4",
                sourceDurationSec = 6f, inSec = 0f, outSec = 3.0f,
                stableInSec = 0f, stableOutSec = 6f,
                peakSec = 1.5f, coreStartSec = 0.8f, coreEndSec = 2.2f, actionHoldEndSec = 2.2f
            )
        )
        val doc = TimelineDoc(clips = clips, targetDurationSec = 6)
        val planned = BeatCutPlannerV7.planGlobalBeatCuts(doc, emptyList(), 6f)
        assertTrue("BeatCutPlannerV7 must NEVER pull inSec back below stableInSec=2.0s (got ${planned.timeline.clips[0].inSec})!", planned.timeline.clips[0].inSec >= 1.95f)
    }

    @Test
    fun testV163_SelfReview050sAuditAndCandidateRMicroTrimFixesCroppedHeadClip() {
        val badSamples = (0..50).map { idx ->
            val t = idx * 0.10f
            val bad = t < 2.0f
            com.travelaieditor.nativeapp.model.ClipMicroSample(
                tSec = t, appeal = if (bad) 0.4f else 0.88f, focusX = if (bad) 0.12f else 0.50f,
                faceCropped = bad, headCut = bad, eyesOpenProb = 0.95f
            )
        }
        val clips = listOf(
            TimelineClip(selectId = "m0", videoId = "vm0", uri = dummyUri, displayName = "open.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 2.4f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.WIDE, aestheticScore = 0.85f, coreStartSec = 0.5f, coreEndSec = 1.8f, actionHoldEndSec = 1.8f),
            TimelineClip(selectId = "m1", videoId = "vm1", uri = dummyUri, displayName = "cropped_intro.mp4", sourceDurationSec = 6f, inSec = 0f, outSec = 5f, stableInSec = 0f, stableOutSec = 5f, dayIndex = 1, sceneGroupId = 1, shotScale = ShotScale.MEDIUM, aestheticScore = 0.82f, peakSec = 3.5f, coreStartSec = 2.6f, coreEndSec = 4.2f, actionHoldEndSec = 4.2f, microSamples = badSamples),
            TimelineClip(selectId = "m2", videoId = "vm2", uri = dummyUri, displayName = "close.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3.6f, dayIndex = 1, sceneGroupId = 2, shotScale = ShotScale.WIDE, aestheticScore = 0.86f, coreStartSec = 0.5f, coreEndSec = 2.2f, actionHoldEndSec = 2.2f)
        )
        val doc = TimelineDoc(clips = clips, targetDurationSec = 9)
        val (_, rep) = SelfReviewEngineV7.evaluateDiagnostics(doc, emptyList(), 9f)
        assertTrue("0.50s Audit must diagnose RX_MICRO_TRIM_DEFECT!", SelfReviewEngineV7.DirectorRx.RX_MICRO_TRIM_DEFECT in SelfReviewEngineV7.diagnosePrescriptions(doc, rep))
        val out = SelfReviewEngineV7.runClosedLoopReview(doc, emptyList(), emptyList(), 9f, maxRounds = 8)
        assertTrue("Candidate R must trim cropped intro to >= 1.9s (got ${out.timeline.clips[1].inSec})!", out.timeline.clips[1].inSec >= 1.9f)
    }

    @Test
    fun testV186_CacheSchemaVersionIs23AndAccuracyShieldsWork() {
        assertTrue("v19.1 must bump CACHE_SCHEMA_VERSION >= 191!", AnalysisCacheStore.CACHE_SCHEMA_VERSION >= 191)

        // 1. Black-Jacket Self-Portrait Shield
        assertTrue(
            "Foreground selfie must block false '路人黑外套背影擋死主體' critic!",
            com.travelaieditor.nativeapp.engine.OnDeviceNeuralSuite.isPasserbyBackCriticBlocked("路人黑外套背影擋死主體", hasFace = true)
        )
        assertFalse(
            "Pure scenery without foreground face must STILL detect real passerby blocking the shot!",
            com.travelaieditor.nativeapp.engine.OnDeviceNeuralSuite.isPasserbyBackCriticBlocked("路人黑外套背影擋死主體", hasFace = false)
        )

        // 2. Observation-Deck-vs-Train-Window Veto
        assertTrue(
            "Indoor Tsutenkaku deck selfie with zero ML Kit train labels must veto false TRANSPORT_RIDE!",
            MediaAnalyzer.isFalseTrainWindowOnSelfieOrDeck(
                clipSubjectName = SubjectType.TRANSPORT_RIDE.name,
                clipDescZh = "電車車廂內景與車窗陽光",
                rawLabelsLower = setOf("outerwear", "jacket", "smile", "building", "window"),
                isForegroundPerson = true,
                motion = 0.22f
            )
        )
        assertFalse(
            "Real train ride with ML Kit 'train' label must NOT be vetoed!",
            MediaAnalyzer.isFalseTrainWindowOnSelfieOrDeck(
                clipSubjectName = SubjectType.TRANSPORT_RIDE.name,
                clipDescZh = "電車車廂內景與車窗陽光",
                rawLabelsLower = setOf("train", "railway", "window"),
                isForegroundPerson = true,
                motion = 0.55f
            )
        )

        // 3. Heatmap-Verified Elastic Clean Window Extension (respects Stage 4 trimmed head/tail!)
        val cleanFrames = (0..40).map { i ->
            MediaAnalyzer.VideoScanFrame(timeSec = i * 0.25f, appeal = 0.78f, motion = 0.22f, meanLuma = 0.55f, isPocketOrBlown = false, colorSig = emptyList())
        }
        val (extIn, extOut) = MediaAnalyzer.computeHeatmapExtendedSafeWindow(
            frames = cleanFrames,
            cleanInSec = 3.0f,
            cleanOutSec = 5.3f,
            durSec = 10.0f,
            trimmedHeadBad = false,
            trimmedTailBad = true // Tail had cropped head trimmed -> MUST NOT extend tail!
        )
        assertTrue("Clean head before 3.0s should extend back to <= 1.8s (got $extIn)!", extIn <= 1.8f)
        assertEquals("Trimmed bad tail MUST NEVER be extended!", 5.3f, extOut, 0.01f)
    }

    @Test
    fun testV180_DirectorFeasibilityEngineFourColorLightsAndOneTapFix() {
        // 10 clean scenery videos (3.5s each = 35s) + 4 clean people videos (3.5s each = 14s) => ~49s Hero supply
        val selects = mutableListOf<SelectClip>()
        for (i in 1..10) {
            selects.add(
                SelectClip(
                    id = "sc_$i", videoId = "vsc_$i", uri = dummyUri, displayName = "sc_$i.mp4",
                    sourceDurationSec = 6f, inSec = 0f, outSec = 3.5f, stableInSec = 0f, stableOutSec = 3.5f,
                    peakSec = 1.7f, colorTag = ColorTag.BLUE, rollType = "B",
                    qualityScore = 0.85f, highlightScore = 0.85f, aestheticScore = 0.85f,
                    hasPeople = false, subjectType = SubjectType.ARCHITECTURE_LANDMARK, summary = "sc_$i"
                )
            )
        }
        for (i in 1..4) {
            selects.add(
                SelectClip(
                    id = "pp_$i", videoId = "vpp_$i", uri = dummyUri, displayName = "pp_$i.mp4",
                    sourceDurationSec = 6f, inSec = 0f, outSec = 3.5f, stableInSec = 0f, stableOutSec = 3.5f,
                    peakSec = 1.7f, colorTag = ColorTag.YELLOW, rollType = "A",
                    qualityScore = 0.88f, highlightScore = 0.88f, aestheticScore = 0.86f,
                    hasPeople = true, faceAreaRatio = 0.08f, subjectType = SubjectType.PEOPLE_INTERACTION, summary = "pp_$i"
                )
            )
        }
        // 15s at 30% people -> GREEN (plenty of both scenery & people!)
        val f15 = com.travelaieditor.nativeapp.engine.DirectorFeasibilityEngine.evaluateDuration(selects, 15, peopleFocusBias = 0.3f, highlightOrderBias = 0.5f)
        assertEquals("15s with 49s supply must be GREEN!", com.travelaieditor.nativeapp.engine.DirectorFeasibilityEngine.SupplyLight.GREEN, f15.light)

        // 240s at 30% people -> RED (severe shortage) with 1-tap fix enabled!
        val f240 = com.travelaieditor.nativeapp.engine.DirectorFeasibilityEngine.evaluateDuration(selects, 240, peopleFocusBias = 0.3f, highlightOrderBias = 0.5f)
        assertEquals("240s with only 49s supply must be RED!", com.travelaieditor.nativeapp.engine.DirectorFeasibilityEngine.SupplyLight.RED, f240.light)
        assertTrue("RED duration must offer 1-tap fix!", f240.canOneTapFix)
        assertTrue("RED 1-tap fix must suggest a shorter safe duration (< 240s)!", f240.suggestedDurSec < 240)

        // 3 Golden Plans must always return 3 valid cards
        val plans = com.travelaieditor.nativeapp.engine.DirectorFeasibilityEngine.recommendThreeGoldenPlans(selects, null)
        assertEquals(3, plans.size)
    }

    @Test
    fun testV180_TemporalMedianFilterIgnoresIsolatedSingleFrameFlickerButTrimsRealHeadCut() {
        // Case 1: Clean 4.0s clip with ONLY ONE isolated 0.10s flicker frame at t=0.5s -> must NOT trim!
        val flickerSamples = (0..40).map { idx ->
            val t = idx * 0.10f
            com.travelaieditor.nativeapp.model.ClipMicroSample(
                tSec = t, appeal = 0.85f, motion = 0.2f, luma = 0.5f, focusX = 0.5f,
                faceCropped = (idx == 5), headCut = false
            )
        }
        val calFlicker = MediaAnalyzer.calibrateFramingAndTrim(flickerSamples, 0f, 4.0f, 2.0f)
        assertEquals("Isolated 1-frame flicker must be denoised to 0% faceCroppedRatio!", 0f, calFlicker.faceCroppedRatio, 0.001f)
        assertEquals("Isolated 1-frame flicker must NOT trim clip start!", 0f, calFlicker.cleanInSec, 0.05f)

        // Case 2: Real 1.5s head-cut intro (frames 0..14) followed by clean 2.5s (frames 15..40) -> MUST trim!
        val realCutSamples = (0..40).map { idx ->
            val t = idx * 0.10f
            com.travelaieditor.nativeapp.model.ClipMicroSample(
                tSec = t, appeal = 0.85f, motion = 0.2f, luma = 0.5f, focusX = 0.5f,
                faceCropped = false, headCut = (idx < 15)
            )
        }
        val calReal = MediaAnalyzer.calibrateFramingAndTrim(realCutSamples, 0f, 4.0f, 0.8f)
        assertTrue("Real 1.5s head-cut intro must be trimmed to >= 1.4s (got ${calReal.cleanInSec})!", calReal.cleanInSec >= 1.4f)
        assertTrue("Peak must move into clean zone >= 1.5s (got ${calReal.calibratedPeakSec})!", calReal.calibratedPeakSec >= 1.5f)
    }

    @Test
    fun testV180_VipProtagonistFaceClusteringCertifiesRecurringHeroAndClearsPasserbyPenalty() {
        val heroSig = List(20) { i -> 0.5f + (i % 4) * 0.1f }
        val passerbySig = List(20) { i -> if (i % 2 == 0) 0.05f else 0.95f }
        val c1 = SelectClip(
            id = "h1", videoId = "v1", uri = dummyUri, displayName = "v1.mp4",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, peakSec = 1.5f,
            colorTag = ColorTag.YELLOW, rollType = "A", qualityScore = 0.85f, summary = "h1",
            dayIndex = 1, faceAreaRatio = 0.06f, faceSig = heroSig, hasPeople = true
        )
        val c2 = SelectClip(
            id = "h2", videoId = "v2", uri = dummyUri, displayName = "v2.mp4",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, peakSec = 1.5f,
            colorTag = ColorTag.YELLOW, rollType = "A", qualityScore = 0.85f, summary = "h2",
            dayIndex = 2, faceAreaRatio = 0.05f, faceSig = heroSig, hasPeople = true
        )
        val passer = SelectClip(
            id = "p1", videoId = "v3", uri = dummyUri, displayName = "v3.mp4",
            sourceDurationSec = 6f, inSec = 0f, outSec = 3f, peakSec = 1.5f,
            colorTag = ColorTag.BLUE, rollType = "B", qualityScore = 0.80f, summary = "p1",
            dayIndex = 1, faceAreaRatio = 0.012f, faceSig = passerbySig, hasPeople = true,
            faceCroppedRatio = 0.65f, headCutRatio = 0.55f,
            subjectType = SubjectType.PEOPLE_INTERACTION
        )
        val res = MediaAnalyzer.applyVipProtagonistFaceClustering(listOf(c1, c2, passer))
        assertEquals("Recurring hero in v1 must be PROTAGONIST!", com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, res[0].personRole)
        assertEquals("Recurring hero in v2 across days must be PROTAGONIST!", com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST, res[1].personRole)
        assertEquals("Isolated tiny face in v3 must be PASSERBY!", com.travelaieditor.nativeapp.model.PersonRole.PASSERBY, res[2].personRole)
        assertFalse("PASSERBY must not pollute hasPeople!", res[2].hasPeople)
        assertEquals("PASSERBY must clear false cropped-face penalty!", 0f, res[2].faceCroppedRatio, 0.001f)
    }

    @Test
    fun testV164_SafeWindowBeatCutHasZeroDominoDriftAndPrefersSAndACuesOverBBeats() {
        val cues = listOf(
            MusicalCutCue(1.60f, CutCueTier.B_BEAT, "beat", 0.5f),
            MusicalCutCue(2.40f, CutCueTier.S_CLIMAX, "stutter_return", 0.98f),
            MusicalCutCue(3.80f, CutCueTier.B_BEAT, "beat", 0.5f),
            MusicalCutCue(5.20f, CutCueTier.S_CLIMAX, "big_hit", 0.96f),
            MusicalCutCue(6.80f, CutCueTier.B_BEAT, "beat", 0.5f),
            MusicalCutCue(8.00f, CutCueTier.A_PHRASE, "downbeat", 0.90f)
        )
        val song = MusicItem(uri = dummyUri, displayName = "rock.mp3", durationSec = 30f, bpm = 150f, cutCues = cues)
        // Clip 0 has stable window 2.0..4.30 (2.30s) -> DP must NEVER pick 2.40s and truncate by 100ms!
        val clips = listOf(
            TimelineClip(selectId = "z0", videoId = "vz0", uri = dummyUri, displayName = "c0.mp4", sourceDurationSec = 8f, inSec = 2.0f, outSec = 4.6f, stableInSec = 2.0f, stableOutSec = 4.6f, peakSec = 3.2f, coreStartSec = 2.5f, coreEndSec = 3.6f, actionHoldEndSec = 3.6f),
            TimelineClip(selectId = "z1", videoId = "vz1", uri = dummyUri, displayName = "c1.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3.5f, stableInSec = 0f, stableOutSec = 4.0f, peakSec = 1.8f, coreStartSec = 1.2f, coreEndSec = 2.2f, actionHoldEndSec = 2.2f),
            TimelineClip(selectId = "z2", videoId = "vz2", uri = dummyUri, displayName = "c2.mp4", sourceDurationSec = 8f, inSec = 0f, outSec = 3.5f, stableInSec = 0f, stableOutSec = 4.0f, peakSec = 1.8f, coreStartSec = 1.2f, coreEndSec = 2.2f, actionHoldEndSec = 2.2f)
        )
        val doc = TimelineDoc(clips = clips, targetDurationSec = 8, beatCutMode = BeatCutMode.DYNAMIC_STUTTER, musicPlan = MusicPlan(musicItem = song))
        val planned = BeatCutPlannerV7.planGlobalBeatCuts(doc, listOf(song), 8f)
        assertTrue("v16.4 average cut error must stay <= 35ms with ZERO ±144ms domino drift (got ${planned.avgCutErrorMs}ms)!", planned.avgCutErrorMs <= 35)
        assertTrue("v16.4 DYNAMIC_STUTTER must hit S-tier stutter/big_hit cues (hits=${planned.sTierHits})!", planned.sTierHits >= 1)
    }

    @Test
    fun testV191_FiveRootGlobalTaxonomyAndOcrShieldsAndPostTrimRedline() {
        // 1. Complex Couple Playful Interaction on Crosswalk in Sunbreak + Drizzle + Passing Dog/Car -> NEVER transit!
        val coupleRes = com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.classify5D(
            com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.Signals(
                rawLabels = listOf("person", "people", "smile", "street", "crosswalk", "dog", "car"),
                clipTopSummary = "主角開心微笑看鏡頭(64%) · 情侶互動打鬧(58%)",
                clipCriticNote = "",
                ocrText = "",
                faceAreaRatio = 0.08f,
                foregroundFaceCount = 2,
                hasBodyPose = true,
                isBackViewPose = false,
                isSilhouetteHuman = false,
                hasHandAction = true,
                objectAreaRatio = 0.28f,
                isSmiling = true,
                isLaughingAudio = true,
                isAwkwardExpr = false,
                motionScore = 0.35f,
                panX = 0.05f,
                endsWithSettle = false,
                isRevealArc = false,
                meanLuma = 0.44f,
                lumaSpan = 0.14f,
                saturation = 0.24f,
                warmth = 0.03f,
                centerPop = 0.48f,
                blownHighlightPct = 0.02f,
                roiSharpness = 0.65f,
                captureHourOfDay = 14,
                captureFps = 60f,
                isSilentTimelapse = false,
                shotScale = ShotScale.MEDIUM,
                lightingMood = LightingMood.DAYLIGHT,
                headCutRatioPostTrim = 0f,
                faceCroppedRatioPostTrim = 0f,
                halfFaceCutRatioPostTrim = 0f,
                hasGenuineVocal = false,
                audioSceneTag = "laughter"
            )
        )
        assertEquals("PROTAGONIST_COUPLE", coupleRes.root1Entity)
        assertEquals("PLAYFUL_INTERACTION", coupleRes.root2Activity)
        assertTrue("Foreground couple playful interaction must be transit-exempt!", coupleRes.isTransitExempt)
        assertEquals(SubjectType.PEOPLE_INTERACTION, coupleRes.canonicalSubject)
        assertFalse("Clean post-trim couple shot must NOT be hard rejected!", coupleRes.isHardRejected)

        // 2. Zero-Face River / Scenery -> NON_HUMAN_PURE hard lock (cannot become PEOPLE_INTERACTION)
        val riverRes = com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.classify5D(
            com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.Signals(
                rawLabels = listOf("river", "water", "sky", "bridge"),
                clipTopSummary = "河岸風景(62%)",
                clipCriticNote = "⚠️雜亂路人背景",
                ocrText = "",
                faceAreaRatio = 0f,
                foregroundFaceCount = 0,
                hasBodyPose = false,
                isBackViewPose = false,
                isSilhouetteHuman = false,
                hasHandAction = false,
                objectAreaRatio = 0.10f,
                isSmiling = false,
                isLaughingAudio = false,
                isAwkwardExpr = false,
                motionScore = 0.18f,
                panX = 0.12f,
                endsWithSettle = true,
                isRevealArc = false,
                meanLuma = 0.62f,
                lumaSpan = 0.08f,
                saturation = 0.36f,
                warmth = 0.02f,
                centerPop = 0.55f,
                blownHighlightPct = 0.04f,
                roiSharpness = 0.70f,
                captureHourOfDay = 15,
                captureFps = 60f,
                isSilentTimelapse = false,
                shotScale = ShotScale.WIDE,
                lightingMood = LightingMood.DAYLIGHT,
                headCutRatioPostTrim = 0f,
                faceCroppedRatioPostTrim = 0f,
                halfFaceCutRatioPostTrim = 0f,
                hasGenuineVocal = false,
                audioSceneTag = "ambient"
            )
        )
        assertEquals("NON_HUMAN_PURE", riverRes.root1Entity)
        assertTrue("Negative critic note must apply score penalty!", riverRes.criticScorePenalty > 0f)

        // 3. Fake Statue Face Exception -> NEVER treated as human protagonist!
        val statueRes = com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.classify5D(
            com.travelaieditor.nativeapp.engine.RootTaxonomyEngine.Signals(
                rawLabels = listOf("statue", "sculpture", "temple", "building"),
                clipTopSummary = "神社雕像古蹟(70%)",
                clipCriticNote = "",
                ocrText = "",
                faceAreaRatio = 0.09f,
                foregroundFaceCount = 1,
                hasBodyPose = false,
                isBackViewPose = false,
                isSilhouetteHuman = false,
                hasHandAction = false,
                objectAreaRatio = 0.45f,
                isSmiling = false,
                isLaughingAudio = false,
                isAwkwardExpr = false,
                motionScore = 0.12f,
                panX = 0f,
                endsWithSettle = true,
                isRevealArc = false,
                meanLuma = 0.55f,
                lumaSpan = 0.05f,
                saturation = 0.30f,
                warmth = 0.04f,
                centerPop = 0.65f,
                blownHighlightPct = 0f,
                roiSharpness = 0.72f,
                captureHourOfDay = 11,
                captureFps = 60f,
                isSilentTimelapse = false,
                shotScale = ShotScale.MEDIUM,
                lightingMood = LightingMood.DAYLIGHT,
                headCutRatioPostTrim = 0f,
                faceCroppedRatioPostTrim = 0f,
                halfFaceCutRatioPostTrim = 0f,
                hasGenuineVocal = false,
                audioSceneTag = "ambient"
            )
        )
        assertEquals("Fake statue face must be routed to NON_HUMAN_PURE!", "NON_HUMAN_PURE", statueRes.root1Entity)

        // 4. OCR Sanitizer rejects v19.0 live leaks ("bbece", "Fnity", "NOLLIAHO", "おが") while keeping real signs!
        assertEquals("", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("bbece"))
        assertEquals("", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("Fnity"))
        assertEquals("", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("NOLLIAHO"))
        assertEquals("", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("おが"))
        assertEquals("通天閣", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("通天閣"))
        assertEquals("STARBUCKS", com.travelaieditor.nativeapp.engine.OnDeviceVisionAI.sanitizeOcrSignText("STARBUCKS"))
    }
}
