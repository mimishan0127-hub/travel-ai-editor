package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ClipLockLevel
import com.travelaieditor.nativeapp.model.CutCueTier
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicalCutCue
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v7.0 Global Dynamic Programming Beat-Cut Planner 2.0:
 * Fixes ALL 6 root causes of beat misalignment:
 * 1. Global DP ("Select best musical cut points FIRST, then fit clips") — replaces greedy left-to-right drift!
 * 2. Distinct mode-specific cue weight tables for all 4 BeatCutModes:
 *    - SMOOTH: S-tier + musical phrases only (long breathing cuts, avoids mid-lyric cuts)
 *    - DRUM_HITS: A-tier Bar-1 downbeats + B-tier real kick/snare transients
 *    - DYNAMIC_STUTTER: Highest mandatory weight on automatic S-tier stutter_return, dynamic_shift, vocal_climax & drop!
 *    - RAPID_BURST: Unlocks C-tier sub-beat clusters during high-tension bursts
 * 3. Transition Visual-Peak Compensation (non-hard-cut transitions start early by 0.5 * transDur so visual peak hits exact beat!)
 * 4. Frame Quantization (snaps cut boundaries to exact 30fps or 60fps frames)
 * 5. Action-Completion & Golden-Core Protection (never slices off coreStart..coreEnd or actionHoldEndSec)
 * 6. Personal Cut-Timing Offset (learnedCutOffsetSec) + Hard-Lock Immutability!
 */
object BeatCutPlannerV7 {

    /**
     * v24.1 Music-Driven Breathing Multiplier: reads MusicAnalyzerV7's lufsCurve & tempoDensityCurve
     * so quiet/sparse verses naturally breathe longer (1.18x) while loud/dense chorus drops tighten (0.84x).
     */
    fun computeMusicBreathingMultiplier(music: MusicItem?, tSec: Float, cognitiveTrunkId: String = "", narrativeRole: String = ""): Float {
        val baseMul = if (music == null || music.durationSec <= 1f) 1.0f else {
            val norm = (tSec / music.durationSec).coerceIn(0f, 0.999f)
            val lufs = if (music.lufsCurve.isNotEmpty()) {
                music.lufsCurve[(norm * music.lufsCurve.size).toInt().coerceIn(0, music.lufsCurve.lastIndex)]
            } else 0.5f
            val density = if (music.tempoDensityCurve.isNotEmpty()) {
                music.tempoDensityCurve[(norm * music.tempoDensityCurve.size).toInt().coerceIn(0, music.tempoDensityCurve.lastIndex)]
            } else 0.5f
            val intensity = (lufs * 0.55f + density * 0.45f).coerceIn(0f, 1f)
            (1.20f - intensity * 0.36f).coerceIn(0.82f, 1.22f)
        }
        // v25.0 Director Trunk-to-Music Pacing Alignment (Breathing vistas vs tight action/bridge cuts)
        val trunkMul = when {
            narrativeRole == "轉場橋樑" || cognitiveTrunkId == "TRUNK_10_TRANSIT_JOURNEY" -> 0.82f
            narrativeRole == "視覺揭曉" -> 1.12f
            cognitiveTrunkId in setOf("TRUNK_02_LAND_NATURE", "TRUNK_03_WATER_OCEAN", "TRUNK_07_ART_EXHIBITION", "TRUNK_06_INTERIOR_STAY") -> 1.10f
            cognitiveTrunkId in setOf("TRUNK_08_EVENTS_STAGE", "TRUNK_09_SPORTS_ADVENTURE") -> 0.90f
            else -> 1.0f
        }
        return (baseMul * trunkMul).coerceIn(0.75f, 1.32f)
    }

    /** v24.1 Action-Completion Tail Guard using strict microsecond TimecodeContract. */
    fun guardClipOutWithActionWindow(proposedOutSec: Float, peakSec: Float, minOutSec: Float, maxOutSec: Float): Float {
        val guardedUs = TimecodeContract.snapOutWithActionGuard(
            proposedOutUs = (proposedOutSec * 1_000_000f).toLong(),
            actionPeakUs = if (peakSec > 0f) (peakSec * 1_000_000f).toLong() else null,
            minOutUs = (minOutSec * 1_000_000f).toLong(),
            maxOutUs = (maxOutSec * 1_000_000f).toLong()
        )
        return guardedUs / 1_000_000f
    }

    /**
     * v13.0 Shared Transition Visual-Peak Compensation (Bug D2 Fix):
     * Both BeatCutPlannerV7 AND SelfReviewEngineV7 use this exact formula so non-hard-cut
     * transitions align their perceived midpoint to the beat with 0ms disagreement!
     */
    fun transitionPeakCompensationSec(nextClip: TimelineClip?, isNotLast: Boolean): Float {
        if (nextClip == null || !isNotLast || nextClip.transitionIn == "hard_cut") return 0f
        val isDualBlend = nextClip.transitionIn == "cross_dissolve" || nextClip.transitionIn.startsWith("blend_")
        val factor = if (isDualBlend) 0.38f else 0.25f
        return (nextClip.transitionDurSec * factor).coerceIn(0f, 0.38f)
    }

    data class PlannedResult(
        val timeline: TimelineDoc,
        val alignedCuts: Int,
        val sTierHits: Int,
        val avgCutErrorMs: Int,
        val vocalMidCuts: Int
    )

    /**
     * Extracts timeline-relative graded cut cues from either single-song MusicPlan or multi-segment Auto-Remix/Chained BGM.
     */
    fun buildTimelineCues(
        doc: TimelineDoc,
        musicList: List<MusicItem>,
        targetSec: Float
    ): List<MusicalCutCue> {
        val raw = mutableListOf<MusicalCutCue>()
        val segs = doc.musicPlan.segments
        val primary = doc.musicPlan.musicItem

        if (segs.isEmpty() && primary != null) {
            val off = doc.musicPlan.startOffsetSec
            val sourceCues = if (primary.cutCues.isNotEmpty()) {
                primary.cutCues
            } else {
                synthesizeLegacyCues(primary)
            }
            sourceCues.forEach { cue ->
                val rel = cue.timeSec - off
                if (rel in 0.45f..(targetSec + 4f)) {
                    raw.add(cue.copy(timeSec = round2(rel)))
                }
            }
            // User-tapped anchors always become top-priority S-tier cues (boosted strength 1.50f in v20.0!)
            doc.musicPlan.userAnchors.forEach { a ->
                val rel = a - off
                if (rel in 0.45f..(targetSec + 4f)) {
                    raw.add(MusicalCutCue(round2(rel), CutCueTier.S_CLIMAX, "user_anchor", 1.50f))
                }
            }
        } else if (segs.isNotEmpty()) {
            var cursor = 0f
            segs.forEach { seg ->
                val item = musicList.firstOrNull { it.id == seg.musicId } ?: primary
                if (item != null) {
                    val sourceCues = if (item.cutCues.isNotEmpty()) item.cutCues else synthesizeLegacyCues(item)
                    sourceCues.filter { it.timeSec in seg.startSec..seg.endSec }.forEach { cue ->
                        val rel = cursor + (cue.timeSec - seg.startSec)
                        if (rel in 0.45f..(targetSec + 4f)) {
                            // v21.0 Wire MusicAnalyzerV7 drumCurve & pitchTensionCurve into cue strength!
                            val durSafe = item.durationSec.coerceAtLeast(1f)
                            val frac = (cue.timeSec / durSafe).coerceIn(0f, 1f)
                            val drumBoost = if (item.drumCurve.isNotEmpty()) {
                                val di = (frac * item.drumCurve.lastIndex).roundToInt().coerceIn(0, item.drumCurve.lastIndex)
                                (item.drumCurve[di].coerceIn(0f, 1f) - 0.45f).coerceAtLeast(0f) * 0.28f
                            } else 0f
                            val pitchBoost = if (item.pitchTensionCurve.isNotEmpty()) {
                                val pi = (frac * item.pitchTensionCurve.lastIndex).roundToInt().coerceIn(0, item.pitchTensionCurve.lastIndex)
                                (item.pitchTensionCurve[pi].coerceIn(0f, 1f) - 0.55f).coerceAtLeast(0f) * 0.20f
                            } else 0f
                            val boostedStrength = (cue.strength + drumBoost + pitchBoost).coerceAtMost(1.35f)
                            raw.add(cue.copy(timeSec = round2(rel), strength = boostedStrength))
                        }
                    }
                    // v20.0 CRITICAL FIX: Project user-tapped anchors into multi-segment / Auto-Remix timelines too!
                    if (primary == null || item.id == primary.id) {
                        doc.musicPlan.userAnchors.filter { it in seg.startSec..seg.endSec }.forEach { a ->
                            val rel = cursor + (a - seg.startSec)
                            if (rel in 0.45f..(targetSec + 4f)) {
                                raw.add(MusicalCutCue(round2(rel), CutCueTier.S_CLIMAX, "user_anchor", 1.50f))
                            }
                        }
                    }
                }
                // Segment splice point itself is an S-tier transition opportunity
                if (cursor > 1.0f) {
                    raw.add(MusicalCutCue(round2(cursor), CutCueTier.S_CLIMAX, "section_splice", 0.95f))
                }
                cursor += seg.playDurationSec
            }
        }
        // v20.0 Deduplicate near-identical cues (< 40ms) keeping the highest priority / user_anchor cue
        val sorted = raw.sortedBy { it.timeSec }
        val deduped = mutableListOf<MusicalCutCue>()
        for (c in sorted) {
            val last = deduped.lastOrNull()
            if (last != null && abs(c.timeSec - last.timeSec) < 0.04f) {
                val cWins = c.kind == "user_anchor" || (last.kind != "user_anchor" && c.strength > last.strength)
                if (cWins) deduped[deduped.lastIndex] = c
            } else {
                deduped.add(c)
            }
        }
        return deduped
    }

    /**
     * v16.0 Diegetic No-Music Rhythm Generator:
     * When NO BGM is attached (pure documentary / food ASMR / ambient vlog), synthesizes natural A/S virtual cut cues
     * from native audio events (laughter, cheers, speech cadence) & clip action-completion endpoints!
     */
    fun buildDiegeticCues(clips: List<TimelineClip>, targetSec: Float): List<MusicalCutCue> {
        if (clips.isEmpty()) return emptyList()
        val out = mutableListOf<MusicalCutCue>()
        var cursor = 0f
        val avgStep = (targetSec / clips.size.coerceAtLeast(1)).coerceIn(1.6f, 5.2f)
        clips.forEachIndexed { idx, c ->
            val isTransit = ChapterStoryPlanner.isTransitBroll(c)
            val naturalSpan = when {
                isTransit -> 1.75f
                c.nativeAudioPriority || c.audioSceneTag == "laughter" || c.hasSpeech ->
                    max(2.2f, (max(c.coreEndSec, c.actionHoldEndSec) - c.coreStartSec).coerceIn(1.8f, 4.6f))
                idx == clips.lastIndex -> max(2.8f, avgStep * 1.15f)
                idx % 2 == 1 -> (avgStep * 0.84f).coerceIn(1.5f, 4.2f)
                else -> (avgStep * 1.16f).coerceIn(2.0f, 5.2f)
            }
            cursor += naturalSpan
            val tier = if (c.nativeAudioPriority || c.audioSceneTag == "laughter" || c.emotionalEnergy >= 0.70f) {
                CutCueTier.S_CLIMAX
            } else {
                CutCueTier.A_PHRASE
            }
            val kind = if (tier == CutCueTier.S_CLIMAX) "diegetic_peak" else "diegetic_phrase"
            out.add(MusicalCutCue(round2(cursor), tier, kind, if (tier == CutCueTier.S_CLIMAX) 0.92f else 0.82f))
        }
        return out
    }

    /**
     * Global Dynamic Programming Cut-Point Optimizer:
     * Given an ordered sequence of clips and the song's graded S/A/B/C cut cues (or v16.0 Diegetic cues when no BGM),
     * finds the globally optimal cut timestamp for EVERY clip boundary simultaneously!
     */
    fun planGlobalBeatCuts(
        doc: TimelineDoc,
        musicList: List<MusicItem>,
        targetSec: Float,
        learnedCutOffsetSec: Float = 0f
    ): PlannedResult {
        val clips = doc.clips
        if (clips.isEmpty()) return PlannedResult(doc, 0, 0, 0, 0)

        val cues = buildTimelineCues(doc, musicList, targetSec).ifEmpty { buildDiegeticCues(clips, targetSec) }
        if (cues.isEmpty()) return PlannedResult(doc, 0, 0, 0, 0)

        val n = clips.size
        val fps = doc.exportFps.coerceIn(24, 60).toFloat()
        val frameDur = 1f / fps
        val primary = doc.musicPlan.musicItem
        val vocal4Hz = primary?.vocalCurve ?: emptyList()
        val musicOff = doc.musicPlan.startOffsetSec

        // v14.2 Universal Multi-Instrument Mode-Specific Cue Weight Table:
        // Separates Steady Pulse (beat/snare) from Sudden Big Accent (big_hit), Stutter Return,
        // Dual-Window Vocal Belting (vocal_surge), Piano/Guitar Chord Attack (chord_attack), & Flute/String Swell (melodic_swell)!
        // v21.1 Strength-weighted cue rewards: loud<->soft dynamic shifts, drum fills ("咚咚咚"), and stutter returns dominate weak steady beats!
        fun cueReward(cue: MusicalCutCue): Float {
            val kind = cue.kind
            val strMul = 0.72f + 0.48f * cue.strength.coerceIn(0f, 1f)
            return when (doc.beatCutMode) {
                BeatCutMode.SMOOTH -> when {
                    kind == "user_anchor" -> 9.5f
                    kind == "stutter_return" -> 7.8f * strMul
                    kind == "dynamic_shift" -> 6.8f * strMul
                    kind == "vocal_surge" || kind == "vocal_climax" -> 7.0f * strMul
                    kind == "drop" || kind.startsWith("section_") -> 6.8f * strMul
                    kind == "melodic_swell" -> 6.4f * strMul
                    kind == "big_hit" -> 6.6f * strMul
                    kind == "phrase" || kind == "vocal_phrase" -> 5.4f
                    kind == "chord_attack" -> 5.0f * strMul
                    kind == "vocal_gap" -> 4.8f
                    kind == "downbeat" -> 3.6f
                    else -> -2.2f // Smooth mode avoids choppy off-beat steady pulse!
                }
                BeatCutMode.DRUM_HITS -> when {
                    kind == "user_anchor" -> 16.0f
                    kind == "stutter_return" -> 15.0f * strMul
                    kind == "big_hit" -> 14.5f * strMul // Sudden crash cymbal + big kick / "咚咚咚" drum fill!
                    kind == "dynamic_shift" -> 13.6f * strMul // Sudden loud<->soft emotional shift!
                    kind == "vocal_surge" -> 13.2f * strMul // Dual-window soaring vocal belt!
                    kind == "drop" || kind.startsWith("section_") -> 12.8f * strMul
                    kind == "vocal_climax" -> 11.8f * strMul
                    kind == "downbeat" || kind == "phrase" -> 9.0f // Clean Bar-1 downbeat / 2-bar phrase!
                    kind == "chord_attack" -> 8.2f * strMul // Piano / acoustic guitar chord attack!
                    kind == "melodic_swell" -> 7.8f * strMul // Flute / violin crescendo peak!
                    kind == "vocal_gap" || kind == "vocal_phrase" -> 5.8f
                    kind == "beat" || kind == "snare" -> 0.10f * cue.strength // Prefer unmistakable accents & Bar-1 over every-beat chopping!
                    else -> 0.03f
                }
                BeatCutMode.DYNAMIC_STUTTER -> when {
                    kind == "user_anchor" -> 16.5f
                    kind == "stutter_return" -> 15.5f * strMul
                    kind == "dynamic_shift" -> 14.6f * strMul
                    kind == "big_hit" -> 14.4f * strMul
                    kind == "vocal_surge" -> 14.2f * strMul
                    kind == "vocal_climax" -> 12.5f * strMul
                    kind == "drop" || kind.startsWith("section_") -> 12.4f * strMul
                    kind == "melodic_swell" -> 9.6f * strMul
                    kind == "chord_attack" -> 8.8f * strMul
                    kind == "vocal_gap" -> 8.2f
                    kind == "phrase" || kind == "vocal_phrase" -> 7.8f
                    kind == "downbeat" -> 6.8f
                    else -> 0.04f // NEVER settle for plain B-beats when S-tier pauses/dynamic shifts/big hits exist!
                }
                BeatCutMode.RAPID_BURST -> when {
                    kind == "user_anchor" -> 9.0f
                    kind == "stutter_return" || kind == "big_hit" -> 7.4f * strMul
                    kind == "dynamic_shift" -> 7.0f * strMul
                    kind == "subbeat" -> 6.6f
                    kind == "vocal_surge" || kind == "drop" -> 6.4f * strMul
                    kind == "downbeat" || kind == "chord_attack" -> 4.8f
                    kind == "beat" || kind == "snare" -> 3.6f * cue.strength
                    kind == "melodic_swell" || kind == "vocal_gap" -> 3.2f
                    else -> 1.8f
                }
            }
        }

        // Check if cutting at timeline time `t` slices through the middle of an active vocal phrase
        fun isMidVocalCut(t: Float): Boolean {
            if (vocal4Hz.isEmpty()) return false
            val songT = t + musicOff
            val idx = (songT * 4f).roundToInt()
            if (idx !in 1 until vocal4Hz.lastIndex) return false
            return vocal4Hz[idx] >= 0.48f && vocal4Hz[idx - 1] >= 0.45f && vocal4Hz[idx + 1] >= 0.45f
        }

        // Candidate timestamps for DP states: all filtered cues + synthetic evenly-spaced fallbacks
        val modeFiltered = cues.filter { cueReward(it) > 0f }.ifEmpty { cues }
        // Build discrete candidate end-time table per clip i (i = 0..n-1)
        val densityMul = doc.pacingDensity.multiplier.coerceIn(0.48f, 1.65f)
        val baseClipDur = (targetSec / n.toFloat()) * densityMul

        // Compute per-clip min/max playable duration respecting Hard Locks, source bounds & Supply-Aware Long-Edit Stretch!
        val totalStdSafeSec = clips.sumOf { cl ->
            val avail = if (cl.stableOutSec > cl.stableInSec + 0.6f && cl.stableOutSec <= cl.sourceDurationSec + 0.05f) {
                cl.stableOutSec - cl.stableInSec
            } else cl.sourceDurationSec
            min(5.2f, avail / cl.speed.coerceAtLeast(0.5f)).toDouble()
        }.toFloat()
        val needLongEditStretch = (n * 4.8f < targetSec) || (targetSec >= 80f && totalStdSafeSec < targetSec * 1.15f)
        val minDurs = FloatArray(n)
        val maxDurs = FloatArray(n)
        for (i in 0 until n) {
            val c = clips[i]
            val isHardLocked = c.locked || c.lockLevel == ClipLockLevel.HARD_USER || c.bypassSelfReview
            if (isHardLocked) {
                minDurs[i] = c.playDurationSec
                maxDurs[i] = c.playDurationSec
            } else {
                val isTransit = ChapterStoryPlanner.isTransitBroll(c)
                val isHeroVista = !isTransit && (c.shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE || c.aestheticScore >= 0.66f)
                val coreLen = ((max(c.coreEndSec, c.actionHoldEndSec) - c.coreStartSec).coerceAtLeast(0.7f)) / c.speed.coerceAtLeast(0.5f)
                // v14.0 Axis 6 Min Readability Floor (protects signs/menus/vistas from unreadable 1.1s flash cuts!)
                val readFloor = if (isTransit) 0.85f else c.minReadabilitySec.coerceIn(1.0f, 2.5f)
                // v8.0 Action-Completion Priority > Beat Compression: never squash below full action hold!
                val floorD = when {
                    isTransit -> max(0.85f, min(coreLen, 1.40f)) // v15.0 Transit B-Roll stays punchy!
                    i == n - 1 -> max(2.4f, min(max(coreLen, readFloor), 4.4f))
                    doc.beatCutMode == BeatCutMode.RAPID_BURST -> max(0.55f, min(coreLen, 1.35f))
                    doc.pacingDensity == PacingDensity.MUSIC_DRIVEN -> max(0.80f, min(coreLen, 1.80f))
                    doc.pacingDensity == PacingDensity.ULTRA_SLOW -> max(2.40f, min(max(coreLen, readFloor), 3.80f))
                    else -> max(0.95f, min(max(coreLen, readFloor * 0.85f), 2.85f))
                }
                // Zero-Drift Safe-Window Sync: honors clean safe window down to 0.6s and accounts for speedRamp export duration!
                val safeRawAvail = if (c.stableOutSec > c.stableInSec + 0.6f && c.stableOutSec <= c.sourceDurationSec + 0.05f) {
                    c.stableOutSec - c.stableInSec
                } else c.sourceDurationSec
                val effAvailPlaySec = if (doc.speedRampEnabled) {
                    VideoExporter.effectiveExportDurationSec(c.copy(inSec = 0f, outSec = safeRawAvail), doc, safeMode = false)
                } else {
                    safeRawAvail / c.speed.coerceAtLeast(0.5f)
                }
                val effFullPlaySec = if (doc.speedRampEnabled) {
                    VideoExporter.effectiveExportDurationSec(c.copy(inSec = 0f, outSec = c.sourceDurationSec), doc, safeMode = false)
                } else {
                    c.sourceDurationSec / c.speed.coerceAtLeast(0.5f)
                }
                val ceilD = when {
                    // Crosswalk / Transit Hard-Cap: NEVER let an unimportant crosswalk/corridor drag!
                    isTransit && i != n - 1 -> min(2.25f, effAvailPlaySec)
                    // Allow Clip 0 up to 3.85s so it can lock directly onto an early S_CLIMAX big_hit
                    i == 0 -> min(3.85f, effAvailPlaySec)
                    // Long-Edit Elastic Stretch: let clean non-transit shots breathe up to 7.2s when 2-4m clip supply is scarce!
                    needLongEditStretch && !isTransit -> min(if (isHeroVista) 7.4f else 6.6f, effFullPlaySec)
                    doc.pacingDensity == PacingDensity.ULTRA_SLOW -> min(7.5f, effFullPlaySec)
                    else -> min(5.8f, effAvailPlaySec)
                }
                minDurs[i] = min(floorD, ceilD).coerceAtLeast(0.50f)
                maxDurs[i] = max(minDurs[i], ceilD)
            }
        }

        // Candidate cut times: start at 0f, then all unique cues up to targetSec + 3.5f, plus targetSec itself
        val candCues = mutableListOf<MusicalCutCue>()
        candCues.add(MusicalCutCue(0f, CutCueTier.S_CLIMAX, "start", 1.0f))
        modeFiltered.filter { it.timeSec in 0.5f..(targetSec + 3.5f) }.forEach { candCues.add(it) }
        // Ensure targetSec is reachable even if song is quiet at the end
        if (candCues.none { abs(it.timeSec - targetSec) <= 0.6f }) {
            candCues.add(MusicalCutCue(round2(targetSec), CutCueTier.A_PHRASE, "target_end", 0.7f))
        }
        candCues.sortBy { it.timeSec }

        val m = candCues.size
        val negInf = -1e9f
        // dp[i][j] = max score placing clip 0..i such that clip i ends at candCues[j]
        val dp = Array(n) { FloatArray(m) { negInf } }
        val parent = Array(n) { IntArray(m) { -1 } }

        // Initialize clip 0 (starts at 0f -> ends at candCues[j])
        for (j in 1 until m) {
            val d = candCues[j].timeSec
            if (d < minDurs[0] - 0.05f || d > maxDurs[0] + 0.05f) continue
            val ideal0 = min(2.6f, baseClipDur).coerceIn(minDurs[0], maxDurs[0])
            val durPenalty = abs(d - ideal0) * 1.25f
            val vocalPen = if (doc.beatCutMode != BeatCutMode.RAPID_BURST && isMidVocalCut(d)) 1.8f else 0f
            dp[0][j] = cueReward(candCues[j]) - durPenalty - vocalPen
            parent[0][j] = 0
        }

        // Fill DP table for clips 1..n-1
        for (i in 1 until n) {
            val clip = clips[i]
            val isHardLockedI = clip.locked || clip.lockLevel == ClipLockLevel.HARD_USER || clip.bypassSelfReview
            val isLast = i == n - 1
            val idealSpan = if (isLast) {
                max(2.6f, baseClipDur * 1.15f).coerceIn(minDurs[i], maxDurs[i])
            } else {
                // v13.0 Dual-Layer Section-Aware Beat Grid (Verse Breathing x Chorus Compression!) + Music Tension!
                val expectedT = (i.toFloat() / n) * targetSec
                val songSec = expectedT + musicOff
                val tCurve = primary?.tensionCurve ?: emptyList()
                val songSecIdx = songSec.roundToInt()
                val musicTension = if (tCurve.isNotEmpty()) tCurve[songSecIdx.coerceIn(0, tCurve.lastIndex)] else 0.5f
                val activeSecLabel = primary?.sections?.firstOrNull { songSec in it.startSec..it.endSec }?.label?.lowercase() ?: ""
                val introEnd = primary?.introEndSec ?: 0f
                val outroStart = primary?.outroStartSec ?: 0f
                val sectionMul = when {
                    !doc.autoDynamicPacing -> 1.0f
                    outroStart > 10f && songSec >= outroStart -> 1.28f
                    introEnd > 2f && songSec <= introEnd -> 1.18f
                    activeSecLabel.contains("chorus") || activeSecLabel.contains("drop") -> 0.78f
                    activeSecLabel.contains("intro") || activeSecLabel.contains("bridge") || activeSecLabel.contains("outro") -> 1.24f
                    else -> 1.0f
                }
                val tensionMul = when {
                    !doc.autoDynamicPacing -> 1.0f
                    musicTension >= 0.70f -> 0.80f
                    musicTension <= 0.34f -> 1.24f
                    else -> 1.0f
                }
                // v15.0 3-Tier Role + Pre-Drop Tension Hold + Micro-Montage Burst + Breathing Curve!
                val isTransitI = ChapterStoryPlanner.isTransitBroll(clip)
                val inRapidBurst = (doc.beatCutMode == BeatCutMode.DRUM_HITS || doc.beatCutMode == BeatCutMode.DYNAMIC_STUTTER || doc.beatCutMode == BeatCutMode.RAPID_BURST) &&
                    (primary?.rapidBursts?.any { songSec in (it.startSec - 0.5f)..(it.startSec + 2.2f) } == true)
                val nearPreDrop = primary != null && primary.preDropBreathSec > 1f && (primary.preDropBreathSec - songSec) in 0.4f..2.2f
                // v22.0 Semantic-to-Music Human Breathing Choreography (Root-6 Narrative Role × Musical Tension!)
                val role6 = clip.root6NarrativeRole
                val roleBreathMul = when {
                    role6 == "CHAPTER_BRIDGE_INSERT" -> 0.54f // Ticket/sign bridge stays crisp 1.1s-1.6s!
                    isTransitI || role6 == "TRANSIT_CONNECTOR" -> 0.56f // Transit crosswalk/street stays brisk 1.4s-2.1s
                    inRapidBurst && (role6 == "DETAIL_INSERT" || !isTransitI) -> 0.66f // Rapid drum fill ("咚咚咚") -> crisp detail insert bursts!
                    nearPreDrop -> 0.80f // Pre-Drop Tension Hold right before Chorus/Drop explosion
                    role6 == "CLOSER_ECHO" || clip.storyRole == "OUTRO" || clip.audioCutFitness == "SOFT_FLOW" -> 1.26f
                    musicTension <= 0.38f && (role6 == "BREATHING_VISTA" || role6 == "ESTABLISHER" || clip.cameraGrammarTag == "STATIC_BREATHE") -> 1.34f // Quiet verse + vista -> deep cinematic breath!
                    musicTension <= 0.38f -> 1.26f // Quiet emotional verse -> hold & breathe like a human editor!
                    musicTension >= 0.68f -> 0.76f // High-energy chorus -> crisp rhythmic pace
                    role6 == "DETAIL_INSERT" -> 0.82f // Insert shots stay punchy & crisp
                    clip.aestheticScore >= 0.72f || clip.shotScale == ShotScale.WIDE -> 1.16f
                    else -> 0.94f
                }
                val v25MusicBreath = computeMusicBreathingMultiplier(primary, songSec, clip.cognitiveTrunkId, clip.narrativeRole)
                (baseClipDur * ((sectionMul + tensionMul + v25MusicBreath) / 3f) * roleBreathMul).coerceIn(minDurs[i], maxDurs[i])
            }

            // Hard-locked clips keep their exact fixed duration in reconstruction; allow DP to bridge to nearest cue!
            val stepTol = if (isHardLockedI) 0.95f else 0.08f
            for (j in 1 until m) {
                val endT = candCues[j].timeSec
                val endReward = cueReward(candCues[j]) + (if (candCues[j].tier == CutCueTier.S_CLIMAX) 4.0f else 0f)
                val vocalPen = if (doc.beatCutMode != BeatCutMode.RAPID_BURST && !isLast && isMidVocalCut(endT)) 1.8f else 0f
                val targetEndPen = if (isLast) abs(endT - targetSec) * 1.45f else 0f

                var bestVal = negInf
                var bestPrev = -1

                // Search previous cut index p < j
                var p = j - 1
                while (p >= 1) {
                    val prevScore = dp[i - 1][p]
                    if (prevScore > negInf * 0.5f) {
                        val d = endT - candCues[p].timeSec
                        if (d > maxDurs[i] + stepTol) break // sorted ascending, older p will only make d larger
                        if (d >= minDurs[i] - stepTol) {
                            // v21.1 Breathing-Friendly Accent Gravity: relax rigid idealSpan penalty when landing DEAD-ON a real musical shift/drum hit!
                            val isPrimeAccent = candCues[j].tier == CutCueTier.S_CLIMAX ||
                                candCues[j].kind in setOf("user_anchor", "stutter_return", "big_hit", "dynamic_shift", "drop", "vocal_surge")
                            val durErr = abs(d - idealSpan) * (if (isPrimeAccent) 0.58f else 1.05f)
                            // 4-Beat Bar-Multiple Phrasing Gravity + Anti-Monotony Breathing Contrast!
                            val bpmVal = primary?.bpm ?: 0f
                            val barGravity = if (bpmVal >= 55f) {
                                val twoBeatSec = (60f / bpmVal) * 2f
                                val mult = (d / twoBeatSec).roundToInt().coerceAtLeast(1)
                                val offBarSec = abs(d - mult * twoBeatSec)
                                when {
                                    mult % 2 == 0 && offBarSec <= 0.12f -> 0.80f // Complete 4-beat / 8-beat musical bar!
                                    offBarSec <= 0.12f -> 0.45f                  // Clean 2-beat / 6-beat half-bar
                                    offBarSec >= twoBeatSec * 0.35f -> -0.45f
                                    else -> 0f
                                }
                            } else 0f
                            // v21.1 Human-Editor Breathing Contrast: strongly reward long breathing hold -> crisp accent cut (and vice versa)!
                            val prevPrev = parent[i - 1][p]
                            val prevDur = if (prevPrev >= 0) candCues[p].timeSec - candCues[prevPrev].timeSec else idealSpan
                            val isStrongContrast = (prevDur >= 3.0f && d <= 2.3f) || (prevDur <= 2.2f && d >= 3.2f)
                            val breathBonus = when {
                                isStrongContrast -> 1.45f
                                abs(d - prevDur) >= 0.55f -> 1.05f
                                else -> -0.65f
                            } + (if (clip.hasSpeech && d < 1.85f) -1.20f else 0f) + (
                                if (i > 0 && isPrimeAccent && clips[i - 1].shotScale != clip.shotScale) 0.75f else 0f
                            )
                            // v16.0 Climax Crown-Lock: reward S/A Crown Hero shots on S-tier drops/big_hit/vocal_surge,
                            // and discourage wasting S-tier climaxes on empty Transit B-roll!
                            val isHighImpactClip = !ChapterStoryPlanner.isTransitBroll(clip) && (
                                clip.aestheticScore >= 0.72f || clip.audioCutFitness == "S_IMPACT" ||
                                    clip.emotionalEnergy >= 0.68f || clip.trajectoryType == "REVEAL_ARC" ||
                                    (clip.motionScore >= 0.55f && clip.aestheticScore >= 0.62f)
                                )
                            val cueKind = candCues[j].kind
                            val isBigAudioEvent = candCues[j].tier == CutCueTier.S_CLIMAX || cueKind == "big_hit" || cueKind == "vocal_surge" || cueKind == "stutter_return"
                            val energyLock = when {
                                isBigAudioEvent && ChapterStoryPlanner.isTransitBroll(clip) -> -1.20f
                                isBigAudioEvent && isHighImpactClip -> 1.35f
                                else -> 0f
                            }
                            val candScore = prevScore + endReward - durErr - vocalPen - targetEndPen + breathBonus + energyLock + barGravity
                            if (candScore > bestVal) {
                                bestVal = candScore
                                bestPrev = p
                            }
                        }
                    }
                    p--
                }
                if (bestPrev >= 0) {
                    dp[i][j] = bestVal
                    parent[i][j] = bestPrev
                }
            }
        }

        // Backtrack globally optimal cut timestamps
        var bestEndIdx = (1 until m).maxByOrNull { dp[n - 1][it] } ?: -1
        if (bestEndIdx < 0 || dp[n - 1][bestEndIdx] <= negInf * 0.5f) {
            // Fallback if clip count / duration constraints couldn't reach exact cue grid: preserve clips safely
            return PlannedResult(doc, 0, 0, 0, 0)
        }

        val chosenIdx = IntArray(n)
        var cur = bestEndIdx
        for (i in n - 1 downTo 0) {
            chosenIdx[i] = cur
            cur = parent[i][cur]
            if (cur < 0 && i > 0) return PlannedResult(doc, 0, 0, 0, 0)
        }

        // Apply cut boundaries with:
        // 1) Transition Visual-Peak Compensation (non-hard-cut transitions shift cut early by 0.5 * transDur!)
        // 2) Learned Personal Cut Offset (clamped ±0.12s)
        // 3) Frame Quantization (30/60fps)
        // 4) Action-Completion & Golden-Core Protection
        val personalOff = learnedCutOffsetSec.coerceIn(-0.12f, 0.12f)
        var aligned = 0
        var sHits = 0
        var errSumMs = 0
        var vocalCuts = 0
        var runningTime = 0f

        val updatedClips = clips.mapIndexed { i, c ->
            val cue = candCues[chosenIdx[i]]
            val isHardLocked = c.locked || c.lockLevel == ClipLockLevel.HARD_USER || c.bypassSelfReview
            if (isHardLocked) {
                // v20.0 Use exact effectiveExportDurationSec so hard-locked clips with speedRamp never drift subsequent cuts!
                runningTime += VideoExporter.effectiveExportDurationSec(c, doc, safeMode = false)
                return@mapIndexed c
            }

            // Transition peak compensation: if the NEXT clip enters with a dissolve/whip/slide,
            // trim this clip slightly earlier by 0.35 * transDur so visual peak hits the beat!
            val nextTrans = clips.getOrNull(i + 1)
            val transComp = transitionPeakCompensationSec(nextTrans, i < n - 1)

            // v22.0 Perceptual Visual Lead-in (-35ms = ~1 frame early on hard-cut drum/stutter hits for razor-sharp human audio-visual sync!)
            val isHardCutNow = nextTrans == null || nextTrans.transitionIn == "hard_cut"
            val perceptualLead = if (isHardCutNow && i < n - 1 && (cue.kind == "big_hit" || cue.kind == "stutter_return" || cue.kind == "drop")) 0.035f else 0f
            val rawTargetEnd = (cue.timeSec + personalOff - transComp - perceptualLead).coerceAtLeast(runningTime + minDurs[i])
            // Frame quantization to exact export FPS
            val quantizedEnd = (rawTargetEnd / frameDur).roundToInt() * frameDur
            val desiredPlayDur = (quantizedEnd - runningTime).coerceIn(minDurs[i], maxDurs[i])
            val baseRawSpan = desiredPlayDur * c.speed.coerceIn(0.5f, 2.0f)
            val effectiveClip = c
            var desiredRawSpan = baseRawSpan
            if (doc.speedRampEnabled) {
                var rawEst = baseRawSpan
                val spd = c.speed.coerceAtLeast(0.5f)
                repeat(4) {
                    val effDur = VideoExporter.effectiveExportDurationSec(c.copy(inSec = 0f, outSec = rawEst), doc, safeMode = false)
                    val diff = desiredPlayDur - effDur
                    if (abs(diff) < 0.002f) return@repeat
                    rawEst = (rawEst + diff * spd).coerceIn(0.5f, c.sourceDurationSec.coerceAtLeast(0.5f))
                }
                // Check cliff candidates near 1.80s threshold to guarantee minimum possible beat error
                val bestRaw = listOf(rawEst, 1.78f.coerceAtMost(c.sourceDurationSec), 1.82f.coerceAtMost(c.sourceDurationSec))
                    .minByOrNull { cand ->
                        abs(VideoExporter.effectiveExportDurationSec(c.copy(inSec = 0f, outSec = cand), doc, safeMode = false) - desiredPlayDur)
                    } ?: rawEst
                desiredRawSpan = bestRaw
            }

            // v16.4 Zero-Domino-Drift Safe-Window Lock:
            // Only constrain inside [stableInSec..stableOutSec] when the FULL desiredRawSpan fits with ZERO truncation!
            // Never chop 150ms off desiredRawSpan (which caused ±144ms..±204ms domino drift across the timeline)!
            val hasValidSafeWindow = c.stableOutSec > c.stableInSec + 0.5f && c.stableOutSec <= c.sourceDurationSec + 0.05f
            val fitsSafeWindow = hasValidSafeWindow && (c.stableOutSec - c.stableInSec) >= desiredRawSpan
            val safeLo = if (fitsSafeWindow) c.stableInSec.coerceIn(0f, c.sourceDurationSec) else 0f
            val safeHi = if (fitsSafeWindow) c.stableOutSec.coerceIn(min(safeLo + 0.5f, c.sourceDurationSec), c.sourceDurationSec) else c.sourceDurationSec

            // Protect both Golden Core [coreStartSec..coreEndSec] and Action Hold Completion [actionHoldEndSec]
            val protectedEnd = max(c.coreEndSec, c.actionHoldEndSec).coerceIn(safeLo, safeHi)
            val protectedStart = c.coreStartSec.coerceIn(safeLo, protectedEnd)
            val center = ((protectedStart + protectedEnd) * 0.5f).coerceIn(safeLo, safeHi)

            var newIn = (center - desiredRawSpan * 0.5f).coerceIn(safeLo, max(safeLo, safeHi - desiredRawSpan))
            var newOut = (newIn + desiredRawSpan).coerceAtMost(safeHi)
            // Shift window if action completion would be clipped
            if (newOut < protectedEnd && desiredRawSpan >= (protectedEnd - protectedStart)) {
                newOut = protectedEnd.coerceAtMost(safeHi)
                newIn = (newOut - desiredRawSpan).coerceAtLeast(safeLo)
            }
            if (newIn > protectedStart && desiredRawSpan >= (protectedEnd - protectedStart)) {
                newIn = protectedStart.coerceAtLeast(safeLo)
                newOut = (newIn + desiredRawSpan).coerceAtMost(safeHi)
            }
            // v16.0 Interior Action-Peak-to-Beat Alignment: softly aligns visual peakSec to an interior beat
            // within ±0.22s while 100% preserving [protectedStart..protectedEnd] & [safeLo..safeHi]!
            val peakInTimeline = runningTime + ((c.peakSec - newIn) / c.speed.coerceAtLeast(0.5f))
            val nearInteriorBeat = cues.firstOrNull { it.timeSec in (runningTime + 0.35f)..(runningTime + desiredPlayDur - 0.35f) && abs(it.timeSec - peakInTimeline) <= 0.22f }
            if (nearInteriorBeat != null) {
                val shiftRaw = (peakInTimeline - nearInteriorBeat.timeSec) * c.speed.coerceAtLeast(0.5f)
                val candIn = (newIn + shiftRaw).coerceIn(safeLo, max(safeLo, safeHi - desiredRawSpan))
                val candOut = (candIn + desiredRawSpan).coerceAtMost(safeHi)
                if (candIn <= protectedStart + 0.05f && candOut >= protectedEnd - 0.05f) {
                    newIn = candIn
                    newOut = candOut
                }
            }
            // v16.4 Duration-Preserving 0.10s Seam Entry Shift:
            // Shifts BOTH newIn & newOut together so (newOut - newIn == desiredRawSpan) stays 100% beat-locked!
            if (c.microSamples.isNotEmpty()) {
                val entryBad = c.microSamples.any { abs(it.tSec - newIn) <= 0.12f && (it.faceCropped || it.headCut || it.halfFaceCut) }
                if (entryBad) {
                    val firstClean = c.microSamples.firstOrNull {
                        it.tSec >= newIn && it.tSec <= newIn + 0.60f && !it.faceCropped && !it.headCut && !it.halfFaceCut
                    }
                    if (firstClean != null && firstClean.tSec + desiredRawSpan <= safeHi + 0.02f) {
                        newIn = firstClean.tSec.coerceIn(safeLo, max(safeLo, safeHi - desiredRawSpan))
                        newOut = (newIn + desiredRawSpan).coerceAtMost(safeHi)
                    }
                }
            }

            // v25.0 Duration-Preserving Action-Peak Tail Guard:
            // Uses microsecond TimecodeContract via guardClipOutWithActionWindow() so jumps/laughs/pours
            // aren't chopped mid-action, while shifting BOTH newIn & newOut together to preserve beat-lock!
            if (c.peakSec > newIn && newOut < c.peakSec + 0.25f) {
                val guardedOut = guardClipOutWithActionWindow(
                    proposedOutSec = newOut,
                    peakSec = c.peakSec,
                    minOutSec = (newIn + 0.5f).coerceAtMost(safeHi),
                    maxOutSec = safeHi
                )
                val shift = (guardedOut - newOut).coerceAtLeast(0f)
                if (shift > 0.005f && newOut + shift <= safeHi + 0.005f) {
                    newOut = (newOut + shift).coerceAtMost(safeHi)
                    newIn = (newOut - desiredRawSpan).coerceAtLeast(safeLo)
                }
            }

            // v20.0 Keep millisecond precision (round3) so 30/60fps frame quantization isn't degraded by ±10ms round2!
            val updatedClip = effectiveClip.copy(
                inSec = (newIn * 1000f).roundToInt() / 1000f,
                outSec = (newOut * 1000f).roundToInt() / 1000f
            )
            val actualPlayDur = VideoExporter.effectiveExportDurationSec(updatedClip, doc, safeMode = false)
            val actualEnd = runningTime + actualPlayDur
            val errMs = (abs(actualEnd - (cue.timeSec + personalOff - transComp)) * 1000f).roundToInt()

            if (errMs <= 90) aligned++
            if (cue.tier == CutCueTier.S_CLIMAX && errMs <= 120) sHits++
            if (isMidVocalCut(actualEnd) && i < n - 1) vocalCuts++
            errSumMs += errMs
            runningTime = actualEnd

            updatedClip.copy(
                matchedCueTier = "${cue.tier.name}:${cue.kind}",
                cutErrorMs = errMs
            )
        }

        return PlannedResult(
            timeline = doc.copy(clips = updatedClips),
            alignedCuts = aligned,
            sTierHits = sHits,
            avgCutErrorMs = if (n > 0) errSumMs / n else 0,
            vocalMidCuts = vocalCuts
        )
    }

    private fun synthesizeLegacyCues(m: MusicItem): List<MusicalCutCue> {
        val list = mutableListOf<MusicalCutCue>()
        list.add(MusicalCutCue(m.dropSec, CutCueTier.S_CLIMAX, "drop", 1.0f))
        if (m.preDropBreathSec > 0.5f) list.add(MusicalCutCue(m.preDropBreathSec, CutCueTier.S_CLIMAX, "stutter_return", 0.95f))
        m.pauseStutterPoints.forEach { list.add(MusicalCutCue(it, CutCueTier.S_CLIMAX, "stutter_return", 0.95f)) }
        m.dynamicShiftPoints.forEach { list.add(MusicalCutCue(it, CutCueTier.S_CLIMAX, "dynamic_shift", 0.92f)) }
        m.strongDownbeats.forEach { list.add(MusicalCutCue(it, CutCueTier.A_PHRASE, "downbeat", 0.85f)) }
        m.phrasePoints.forEach { list.add(MusicalCutCue(it, CutCueTier.A_PHRASE, "phrase", 0.85f)) }
        m.beats.forEach { list.add(MusicalCutCue(it, CutCueTier.B_BEAT, "beat", 0.70f)) }
        return list.sortedBy { it.timeSec }
    }

    /**
     * v23.0 Unified Clip DNA Module #10: ±1 Beat Micro-Nudge.
     * Shifts a clip's out-point cleanly to the next/previous beat boundary without breaking
     * source duration bounds or minimum 0.45s readable hold.
     */
    fun nudgeClipCutByBeat(
        doc: TimelineDoc,
        clipIndex: Int,
        deltaBeats: Int,
        musicList: List<MusicItem>
    ): TimelineDoc {
        if (clipIndex !in doc.clips.indices || deltaBeats == 0) return doc
        val music = doc.musicPlan.musicItem ?: musicList.firstOrNull() ?: return doc
        val bpm = music.bpm.coerceIn(65f, 185f)
        val beatSec = 60f / bpm
        val clip = doc.clips[clipIndex]
        val speed = clip.speed.coerceAtLeast(0.25f)
        val deltaSourceSec = deltaBeats * beatSec * speed
        val minOut = (clip.inSec + 0.45f * speed).coerceAtMost(clip.sourceDurationSec)
        val newOut = round2((clip.outSec + deltaSourceSec).coerceIn(minOut, clip.sourceDurationSec))
        if (kotlin.math.abs(newOut - clip.outSec) < 0.02f) return doc
        val updatedClips = doc.clips.toMutableList()
        updatedClips[clipIndex] = clip.copy(outSec = newOut)
        return doc.copy(clips = updatedClips)
    }

    private fun round2(v: Float): Float = (v * 100f).roundToInt() / 100f
}
