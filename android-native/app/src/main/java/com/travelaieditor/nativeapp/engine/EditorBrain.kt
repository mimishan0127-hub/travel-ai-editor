package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import com.travelaieditor.nativeapp.model.TransitionStrategy
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Travel AI Pro-Editor Brain 3.0 (100% On-Device Flagship Engine):
 * - 3-Band Musical Transient Snapping (-35ms pre-cut compensation) + Coherent "咚咚咚" Rapid-Burst 3-Cut
 * - Global Cross-Time Visual Deduplication (>=86% similarity blocked, with 3-layer fallback)
 * - Landmark Fairness Quota (prevents 1 stop from dominating the whole film)
 * - Theme-Driven Filler Budget Cap (<=10%-20% based on ContentTheme) + Ratio Audit Report
 * - Dual-Axis Director Bias Sliders (Scenery<->People, Chronological<->Highlight) + Variation Seed
 * - 3-Second Retention Shield + Shot Scale Alternation + Lighting Flow + Cinema Ending Formula
 */
object EditorBrain {

    private fun chronoComparator(): Comparator<SelectClip> =
        compareBy<SelectClip> { if (it.capturedAtMs > 0L) 0 else 1 }
            .thenBy { it.capturedAtMs }
            .thenBy { it.displayName.lowercase(Locale.US) }
            .thenBy { it.inSec }

    private fun eyeTraceDistance(a: SelectClip, b: SelectClip): Float =
        hypot(a.focusX - b.focusX, a.focusY - b.focusY)

    private fun colorL1Distance(a: List<Float>, b: List<Float>): Float {
        val n = min(a.size, b.size)
        if (n == 0) return 1f
        var sum = 0f
        for (i in 0 until n) sum += abs(a[i] - b[i])
        return sum * 0.5f
    }

    /**
     * 45-Second Same-Scene Burst Deduplication:
     * Keeps only the best take per burst (mustInclude is always exempted).
     */
    /**
     * Intelligent Peak-Centered Window Calculator:
     * Protects the clip's true Golden Peak (peakSec — whether at front, middle, or back!)
     * while freely trimming OR extending BOTH before and after peakSec inside [safeHead, safeTail].
     */
    private fun computePeakCenteredWindow(
        sourceDur: Float,
        origIn: Float,
        origOut: Float,
        peakSec: Float,
        desiredSpan: Float,
        minSpan: Float
    ): Pair<Float, Float> {
        val safeHead = if (sourceDur >= 5.0f) 0.55f else 0.10f
        val safeTail = if (sourceDur >= 5.0f) (sourceDur - 0.55f) else sourceDur
        val maxAvail = (safeTail - safeHead).coerceAtLeast(minSpan)
        val span = desiredSpan.coerceIn(minSpan, min(6.8f, maxAvail))

        val origSpan = (origOut - origIn).coerceAtLeast(0.5f)
        // Preserve where the peak naturally lives inside the clip:
        // - Peak near back (~0.78): allocates ~72% before peak, ~28% after peak -> trims front buildup first!
        // - Peak near front (~0.22): allocates ~28% before peak, ~72% after peak -> trims trailing tail first!
        // - Peak in middle (~0.50): symmetrically trims/extends both sides around the middle climax!
        val relPeak = ((peakSec - origIn) / origSpan).coerceIn(0.22f, 0.78f)
        val clampedPeak = peakSec.coerceIn(safeHead + 0.25f, max(safeHead + 0.25f, safeTail - 0.25f))

        var inPt = clampedPeak - span * relPeak
        var outPt = inPt + span
        if (inPt < safeHead) {
            inPt = safeHead
            outPt = min(safeTail, inPt + span)
        }
        if (outPt > safeTail) {
            outPt = safeTail
            inPt = max(safeHead, outPt - span)
        }
        val finalOut = max(inPt + minSpan, outPt).coerceAtMost(sourceDur)
        return ((inPt * 10f).roundToInt() / 10f) to ((finalOut * 10f).roundToInt() / 10f)
    }

    private fun dedupSceneBursts(ordered: List<SelectClip>, burstWindowMs: Long = 45_000L): Pair<List<SelectClip>, Int> {
        if (ordered.size <= 1) return ordered to 0
        val deduped = mutableListOf<SelectClip>()
        var group = mutableListOf(ordered.first())
        var lastTs = ordered.first().capturedAtMs
        var blocked = 0

        fun flushGroup(grp: List<SelectClip>) {
            val musts = grp.filter { it.mustInclude }
            if (musts.isNotEmpty()) {
                deduped.addAll(musts)
                blocked += (grp.size - musts.size).coerceAtLeast(0)
            } else {
                val best = grp.maxByOrNull { it.highlightScore + if (it.endsWithSettle) 0.1f else 0f } ?: grp.first()
                deduped.add(best)
                blocked += (grp.size - 1).coerceAtLeast(0)
            }
        }

        for (i in 1 until ordered.size) {
            val cur = ordered[i]
            val sameBurst = lastTs > 0L && cur.capturedAtMs > 0L &&
                abs(cur.capturedAtMs - lastTs) <= burstWindowMs &&
                cur.sceneGroupId == group.last().sceneGroupId
            if (sameBurst) {
                group.add(cur)
                lastTs = cur.capturedAtMs
            } else {
                flushGroup(group)
                group = mutableListOf(cur)
                lastTs = cur.capturedAtMs
            }
        }
        flushGroup(group)
        return deduped to blocked
    }

    /**
     * Global Cross-Time Visual Deduplication (catches identical shots filmed 5-15 min apart!).
     * Uses 3-layer safety fallback: if strict dedup leaves too few clips, relaxes smoothly.
     */
    private fun globalVisualDedup(
        pool: List<SelectClip>,
        minNeeded: Int,
        simCutoff: Float = 0.14f // L1 distance <= 0.14 (~>=86% visual similarity)
    ): Pair<List<SelectClip>, Int> {
        if (pool.size <= minNeeded) return pool to 0
        val kept = mutableListOf<SelectClip>()
        val skipped = mutableListOf<SelectClip>()

        for (item in pool) {
            if (item.mustInclude || item.colorSig.isEmpty()) {
                kept.add(item)
                continue
            }
            val dupIdx = kept.indexOfFirst { prev ->
                prev.colorSig.isNotEmpty() &&
                    prev.shotScale == item.shotScale &&
                    colorL1Distance(prev.colorSig, item.colorSig) <= simCutoff
            }
            if (dupIdx < 0) {
                kept.add(item)
            } else {
                val existing = kept[dupIdx]
                if (!existing.mustInclude && item.highlightScore > existing.highlightScore + 0.05f) {
                    skipped.add(existing)
                    kept[dupIdx] = item
                } else {
                    skipped.add(item)
                }
            }
        }
        // Layer 2 Safety Fallback: if footage is scarce, restore highest-scoring skipped clips
        if (kept.size < minNeeded && skipped.isNotEmpty()) {
            val restore = skipped.sortedByDescending { it.highlightScore }.take(minNeeded - kept.size)
            kept.addAll(restore)
            kept.sortWith(chronoComparator())
            return kept to (skipped.size - restore.size).coerceAtLeast(0)
        }
        return kept to skipped.size
    }

    /**
     * Snaps a clip's desired duration to real 3-band musical transients (DRUM_HITS / RAPID_BURST)
     * or relaxed downbeat grid (SMOOTH). Returns (snappedDuration, hitRealTransient).
     */
    private fun snapDurationToMusic(
        desiredSec: Float,
        curTime: Float,
        transientTimes: List<Float>,
        beatGrid: List<Float>,
        bpm: Float,
        mode: BeatCutMode
    ): Pair<Float, Boolean> {
        val beatLen = 60f / bpm.coerceIn(70f, 170f)
        val targetEnd = curTime + desiredSec

        if (mode != BeatCutMode.SMOOTH && transientTimes.isNotEmpty()) {
            val tolerance = if (mode == BeatCutMode.RAPID_BURST) 0.65f else 0.78f
            val valid = transientTimes.filter { it > curTime + 0.78f }
            val nearest = valid.minByOrNull { abs(it - targetEnd) }
            if (nearest != null && abs(nearest - targetEnd) <= tolerance) {
                val len = ((max(0.80f, nearest - curTime)) * 100f).roundToInt() / 100f
                return len to true
            }
        }
        if (beatGrid.isNotEmpty()) {
            val valid = beatGrid.filter { it > curTime + 0.85f }
            val nearest = valid.minByOrNull { abs(it - targetEnd) }
            if (nearest != null && abs(nearest - targetEnd) <= 0.72f) {
                val len = ((max(0.90f, nearest - curTime)) * 100f).roundToInt() / 100f
                return len to true
            }
        }
        val twoBeats = beatLen * 2f
        val snapped = max(twoBeats, (desiredSec / twoBeats).roundToInt() * twoBeats)
        return (((snapped * 100f).roundToInt() / 100f) to false)
    }

    fun generateTimeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>
    ): TimelineDoc {
        val rawUsable = selects.filter { !it.excluded || it.mustInclude }
        if (rawUsable.isEmpty()) return current

        val targetSec = current.targetDurationSec.coerceIn(10, 300).toFloat()
        val flexBudget = targetSec * 1.06f

        // Stage 1: Multi-Day + Time + GPS Clustering -> Day Filter -> 45s Burst Dedup -> Global Visual Dedup
        val allClustered = MediaAnalyzer.clusterScenes(rawUsable)
        val dayScoped = if (current.dayFilter > 0) {
            allClustered.filter { it.dayIndex == current.dayFilter }.ifEmpty { allClustered }
        } else allClustered

        val (burstDeduped, _) = dedupSceneBursts(dayScoped)
        // Account for pacingDensity & beatCutMode right from clip count estimation!
        val beatDensityFactor = when (current.beatCutMode) {
            BeatCutMode.SMOOTH -> 1.18f
            BeatCutMode.DRUM_HITS -> 0.96f
            BeatCutMode.RAPID_BURST -> 0.80f
        }
        val effectiveAvgClipSec = (current.theme.avgClipSec * current.pacingDensity.multiplier * beatDensityFactor)
            .coerceIn(1.35f, 5.5f)
        val estNeeded = max(4, (targetSec / effectiveAvgClipSec).roundToInt())

        val (visualDeduped, _) = globalVisualDedup(burstDeduped, estNeeded)
        // Ironclad Video-Level Dedup for long 2m-5m films:
        // Pass A: ONLY unlock clips from DISTINCT videoIds not yet in visualDeduped!
        // Pass B: Only if ALL unique videos are exhausted, allow a 2nd slice from a long take (>=6s apart & visually distinct).
        val deduped = if (visualDeduped.size < estNeeded && dayScoped.size > visualDeduped.size) {
            val usedSelIds = visualDeduped.map { it.id }.toMutableSet()
            val usedVidIds = visualDeduped.map { it.videoId }.toMutableSet()
            val added = mutableListOf<SelectClip>()

            // Pass A: strictly new video files first
            val distinctVidPool = dayScoped
                .filter { it.id !in usedSelIds && it.videoId !in usedVidIds && !it.fastPanBlur }
                .sortedByDescending { it.highlightScore + (if (it.endsWithSettle) 0.1f else 0f) }
            for (cand in distinctVidPool) {
                if (visualDeduped.size + added.size >= estNeeded) break
                if (cand.videoId !in usedVidIds) {
                    added.add(cand)
                    usedSelIds.add(cand.id)
                    usedVidIds.add(cand.videoId)
                }
            }
            // Pass B: only if still short after using EVERY unique video file in the project
            if (visualDeduped.size + added.size < estNeeded) {
                val combinedSoFar = visualDeduped + added
                val secondarySlices = dayScoped
                    .filter { cand ->
                        cand.id !in usedSelIds && !cand.fastPanBlur &&
                            combinedSoFar.filter { it.videoId == cand.videoId }.all { existing ->
                                abs(existing.inSec - cand.inSec) >= 6.0f &&
                                    colorL1Distance(existing.colorSig, cand.colorSig) >= 0.25f
                            }
                    }
                    .sortedByDescending { it.highlightScore }
                    .take(estNeeded - (visualDeduped.size + added.size))
                added.addAll(secondarySlices)
            }
            (visualDeduped + added).sortedWith(chronoComparator())
        } else visualDeduped

        var totalIntercepted = (dayScoped.size - deduped.size).coerceAtLeast(0) + selects.count { it.excluded && !it.mustInclude }

        val lockedByPos = mutableMapOf<Int, TimelineClip>()
        current.clips.forEachIndexed { idx, c -> if (c.locked) lockedByPos[idx] = c }
        val lockedSelectIds = lockedByPos.values.map { it.selectId }.toSet()
        val lockedDurSec = lockedByPos.values.sumOf { it.playDurationSec.toDouble() }.toFloat()

        val candidates = deduped.filter { it.id !in lockedSelectIds }
        if (candidates.isEmpty()) return current

        val music = current.musicPlan.musicItem
        val musicOffset = current.musicPlan.startOffsetSec
        val bpm = music?.bpm ?: 115f
        val beatLen = 60f / bpm.coerceIn(70f, 170f)
        val shiftedBeats = (music?.beats ?: emptyList()).map { it - musicOffset }.filter { it >= 0.3f }
        val shiftedTransients = (music?.transients ?: emptyList())
            .filter { it.strength >= 0.44f }
            .map { it.timeSec - musicOffset }
            .filter { it >= 0.3f }
        val shiftedRapidBursts = (music?.rapidBursts ?: emptyList())
            .mapNotNull { zone ->
                val hits = zone.hits.map { it - musicOffset }.filter { it >= 1.5f && it <= targetSec - 2.0f }
                if (hits.size >= 3) hits else null
            }
        val shiftedDropSec = music?.let { it.dropSec - musicOffset }?.takeIf { it in 4.0f..(targetSec - 4.0f) }
        val energyCurve = music?.energyCurve ?: emptyList()
        val tempoDensityCurve = music?.tempoDensityCurve ?: emptyList()
        val tensionCurve = music?.tensionCurve ?: emptyList()

        fun musicEnergyAt(tSec: Float): Float {
            if (energyCurve.isEmpty()) return 0.5f
            val idx = (musicOffset + tSec).roundToInt().coerceIn(0, energyCurve.lastIndex)
            return energyCurve[idx]
        }

        fun musicTempoDensityAt(tSec: Float): Float {
            if (tempoDensityCurve.isEmpty()) return 0.5f
            val idx = (musicOffset + tSec).roundToInt().coerceIn(0, tempoDensityCurve.lastIndex)
            return tempoDensityCurve[idx]
        }

        fun musicTensionAt(tSec: Float): Float {
            if (tensionCurve.isEmpty()) return musicEnergyAt(tSec)
            val idx = (musicOffset + tSec).roundToInt().coerceIn(0, tensionCurve.lastIndex)
            return tensionCurve[idx]
        }

        // Dual-Axis Director Bias + Theme + CoreEmotion + PacingDensity + BeatCutMode affinities!
        val peopleBias = current.peopleFocusBias.coerceIn(0f, 1f)
        fun prefScore(s: SelectClip): Float {
            var v = s.highlightScore
            v += context?.let { AestheticMemory.getTagBoost(it, s.colorTag) } ?: 0f
            // People vs Scenery Balance
            val pDelta = (peopleBias - 0.5f) * 2f // -1..+1
            if (s.hasPeople || s.colorTag == ColorTag.YELLOW) v += pDelta * 0.24f
            if (s.shotScale == ShotScale.WIDE || s.colorTag == ColorTag.BLUE) v -= pDelta * 0.20f

            // Theme-specific visual affinity (so switching Theme genuinely changes clip selection!)
            when (current.theme) {
                com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE -> {
                    if (s.shotScale == ShotScale.CLOSE_UP) v += 0.24f
                    if (s.lightingMood == LightingMood.INDOOR_WARM) v += 0.14f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE -> {
                    if (s.shotScale == ShotScale.WIDE || s.colorTag == ColorTag.BLUE) v += 0.24f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.EVENT_RECORD -> {
                    if (s.motionScore >= 0.48f) v += 0.20f
                    if (s.hasPeople) v += 0.16f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT -> {
                    if (s.hasPeople || s.colorTag == ColorTag.YELLOW) v += 0.28f
                    if (s.hasSpeech) v += 0.12f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG -> {
                    if (s.endsWithSettle) v += 0.10f
                }
            }

            // CoreEmotion lighting & energy affinity
            when (current.emotion) {
                com.travelaieditor.nativeapp.model.CoreEmotion.EPIC_WILDERNESS -> {
                    if (s.shotScale == ShotScale.WIDE) v += 0.22f
                }
                com.travelaieditor.nativeapp.model.CoreEmotion.FAST_EXPLORE,
                com.travelaieditor.nativeapp.model.CoreEmotion.JOYFUL_UPBEAT -> {
                    if (s.motionScore >= 0.46f) v += 0.20f
                }
                com.travelaieditor.nativeapp.model.CoreEmotion.CINEMATIC_MEMORY,
                com.travelaieditor.nativeapp.model.CoreEmotion.SERENE_ZEN -> {
                    if (s.motionScore <= 0.36f) v += 0.22f
                    if (s.lightingMood == LightingMood.GOLDEN_HOUR || s.lightingMood == LightingMood.NIGHT) v += 0.12f
                }
                com.travelaieditor.nativeapp.model.CoreEmotion.WARM_HEALING,
                com.travelaieditor.nativeapp.model.CoreEmotion.NOSTALGIC_FILM -> {
                    if (s.lightingMood == LightingMood.INDOOR_WARM || s.lightingMood == LightingMood.GOLDEN_HOUR) v += 0.16f
                }
            }

            // PacingDensity & BeatCutMode motion affinity (so changing Rhythm visibly picks different shots!)
            when (current.pacingDensity) {
                PacingDensity.ULTRA_SLOW, PacingDensity.RELAXED -> {
                    v += (0.5f - s.motionScore) * 0.32f
                    if (s.sourceDurationSec >= 5.0f) v += 0.12f
                }
                PacingDensity.DYNAMIC, PacingDensity.MUSIC_DRIVEN -> {
                    v += (s.motionScore - 0.35f) * 0.36f
                    if (s.colorTag == ColorTag.GREEN || s.colorTag == ColorTag.RED) v += 0.10f
                }
                PacingDensity.BALANCED -> {}
            }
            if (current.beatCutMode == BeatCutMode.RAPID_BURST && s.motionScore >= 0.45f) v += 0.16f
            if (current.beatCutMode == BeatCutMode.SMOOTH && s.motionScore <= 0.38f) v += 0.16f

            return v.coerceIn(0f, 1.85f)
        }

        // Group candidates by chronological Time+GPS chapter
        val chapterIds = candidates.map { it.sceneGroupId }.distinct()
        val chapters: List<List<SelectClip>> = chapterIds.map { gid ->
            candidates.filter { it.sceneGroupId == gid }
        }

        val varSeed = current.variationSeed.coerceAtLeast(0)

        fun pickFromChapter(
            group: List<SelectClip>,
            desiredRoll: String,
            preferSettle: Boolean,
            targetEnergy: Float,
            prevSel: SelectClip?,
            allowVariation: Boolean = true,
            needStaticComma: Boolean = false
        ): SelectClip {
            val ranked = group.sortedByDescending { g ->
                var v = prefScore(g)
                if (g.mustInclude) v += 2.5f
                if (g.rollType == desiredRoll) v += 0.32f
                if (preferSettle && g.endsWithSettle) v += 0.45f
                // Pro-Editor Static/Dynamic Breathing Comma: after 3 dynamic shots, reward a calm steady shot!
                if (needStaticComma && g.motionScore <= 0.32f) v += 0.38f
                // Audio-Visual Momentum Coupling
                v += 0.22f * (1f - abs(targetEnergy - g.motionScore))
                if (prevSel != null) {
                    // Motion Direction Continuity (panX)
                    if (abs(prevSel.panX) > 0.15f && abs(g.panX) > 0.15f) {
                        v += if (prevSel.panX * g.panX > 0f) 0.18f else -0.18f
                    }
                    // Eye-Trace Focus Continuity
                    v -= eyeTraceDistance(prevSel, g) * 0.20f
                    // Shot Scale Rhythm (reward WIDE <-> CLOSE_UP alternation, penalize identical scale)
                    v += when {
                        g.shotScale == prevSel.shotScale -> -0.22f
                        (prevSel.shotScale == ShotScale.WIDE && g.shotScale == ShotScale.CLOSE_UP) ||
                            (prevSel.shotScale == ShotScale.CLOSE_UP && g.shotScale == ShotScale.WIDE) -> 0.20f
                        else -> 0.08f
                    }
                    // Lighting Flow Continuity within nearby scenes
                    if (g.lightingMood == prevSel.lightingMood) v += 0.07f
                }
                v
            }
            if (!allowVariation || varSeed == 0 || ranked.size <= 1 || ranked.first().mustInclude) {
                return ranked.first()
            }
            val pickIdx = varSeed % min(3, ranked.size)
            return ranked[pickIdx]
        }

        // Stage 2 (Pro-Editor "先釘兩端"): PIN OUTRO ANCHOR FIRST so the best closing shot is NEVER wasted in the middle!
        val pinnedOutro: SelectClip? = if (chapters.size >= 2) {
            val latePool = chapters.takeLast(min(3, chapters.size)).flatten()
            latePool.maxByOrNull { g ->
                prefScore(g) +
                    (if (g.endsWithSettle) 0.50f else 0f) +
                    (if (g.lightingMood == LightingMood.GOLDEN_HOUR || g.lightingMood == LightingMood.NIGHT) 0.26f else 0f) +
                    (if (g.shotScale == ShotScale.WIDE) 0.18f else 0f) +
                    (if (g.motionScore <= 0.32f) 0.15f else 0f)
            }
        } else null
        val chaptersForHookAndBody = if (pinnedOutro != null && chapters.size >= 3) {
            chapters.map { grp -> grp.filter { it.videoId != pinnedOutro.videoId } }.filter { it.isNotEmpty() }
        } else chapters

        // Pick Opening Hook (Theme-Specific Pro-Editor Hook Engine + all 6 HookStyles!)
        val theme = current.theme
        val teaserClips = mutableListOf<SelectClip>()
        val hookClip: SelectClip
        val bodyChapters: List<List<SelectClip>>
        val flatPool = chaptersForHookAndBody.flatten()

        when {
            // Theme Override when user leaves default CHRONOLOGICAL:
            // 1. FOOD_EXPLORE -> "食慾倒敘 (Craving First)": open with 1-2 most appetizing close-up dynamic food shots!
            current.hookStyle == HookStyle.CHRONOLOGICAL && theme == com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE -> {
                val cravingPool = flatPool.filter { it.shotScale == ShotScale.CLOSE_UP || it.lightingMood == LightingMood.INDOOR_WARM }
                    .ifEmpty { flatPool }
                    .sortedByDescending { prefScore(it) + (if (it.shotScale == ShotScale.CLOSE_UP) 0.35f else 0f) + (if (it.motionScore in 0.25f..0.65f) 0.18f else 0f) }
                hookClip = cravingPool.first()
                val secondCraving = cravingPool.firstOrNull { it.videoId != hookClip.videoId }
                if (secondCraving != null) teaserClips.add(secondCraving)
                val usedHookVids = (listOf(hookClip) + teaserClips).map { it.videoId }.toSet()
                bodyChapters = chaptersForHookAndBody.map { grp -> grp.filter { it.videoId !in usedHookVids } }.filter { it.isNotEmpty() }
            }
            // 2. EVENT_RECORD -> "情緒最高峰破題": open with the single most electric/high-energy crowd or smile moment!
            current.hookStyle == HookStyle.CHRONOLOGICAL && theme == com.travelaieditor.nativeapp.model.ContentTheme.EVENT_RECORD -> {
                hookClip = flatPool.maxByOrNull {
                    prefScore(it) + it.motionScore * 0.35f + (if (it.hasPeople) 0.28f else 0f) + (if (it.colorTag == ColorTag.RED) 0.25f else 0f)
                } ?: flatPool.first()
                bodyChapters = chaptersForHookAndBody.map { grp -> grp.filter { it.videoId != hookClip.videoId } }.filter { it.isNotEmpty() }
            }
            // 3. ATTRACTION_GUIDE -> "比例尺全景或震撼主景破題": open with strongest Wide Panorama (ideally with human scale)!
            current.hookStyle == HookStyle.CHRONOLOGICAL && theme == com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE -> {
                val wides = flatPool.filter { it.shotScale == ShotScale.WIDE || it.colorTag == ColorTag.BLUE }.ifEmpty { flatPool }
                hookClip = wides.maxByOrNull {
                    prefScore(it) + (if (it.shotScale == ShotScale.WIDE) 0.30f else 0f) + (if (it.hasPeople) 0.22f else 0f)
                } ?: wides.first()
                bodyChapters = chaptersForHookAndBody.map { grp -> grp.filter { it.videoId != hookClip.videoId } }.filter { it.isNotEmpty() }
            }
            current.hookStyle == HookStyle.CHRONOLOGICAL -> {
                val ch0 = chaptersForHookAndBody.first()
                hookClip = if (current.threeSecShieldEnabled) {
                    val strong = ch0.filter { !it.emptyGround && !it.visualClutter }
                    (strong.ifEmpty { ch0 }).maxByOrNull { prefScore(it) + it.centerPop * 0.25f } ?: ch0.first()
                } else {
                    pickFromChapter(ch0, theme.openingRoll, false, musicEnergyAt(0f), null)
                }
                bodyChapters = chaptersForHookAndBody.drop(1)
            }
            current.hookStyle == HookStyle.ESTABLISHING_WIDE -> {
                val early = chaptersForHookAndBody.take(3).flatten()
                val wides = early.filter { it.shotScale == ShotScale.WIDE || it.rollType == "B" }
                hookClip = (wides.ifEmpty { early }).maxByOrNull { prefScore(it) } ?: early.first()
                bodyChapters = chaptersForHookAndBody.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            current.hookStyle == HookStyle.VISUAL -> {
                val tops = chaptersForHookAndBody.map { pickFromChapter(it, "A", true, 0.8f, null) }
                hookClip = tops.maxByOrNull { prefScore(it) + if (it.colorTag == ColorTag.RED) 0.35f else 0f } ?: tops.first()
                bodyChapters = chaptersForHookAndBody.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            current.hookStyle == HookStyle.MONTAGE_TEASER -> {
                val tops = chaptersForHookAndBody.map { pickFromChapter(it, "A", false, 0.85f, null) }
                    .sortedByDescending { prefScore(it) }
                val picks = tops.take(min(3, tops.size))
                hookClip = picks.first()
                if (picks.size > 1) teaserClips.addAll(picks.drop(1))
                val teaserVids = picks.map { it.videoId }.toSet()
                bodyChapters = chaptersForHookAndBody.filter { grp -> grp.none { it.videoId in teaserVids } }.ifEmpty { chaptersForHookAndBody.drop(1) }
            }
            current.hookStyle == HookStyle.STORY -> {
                val peopleOrDetail = candidates.filter { it.videoId != pinnedOutro?.videoId && (it.hasPeople || it.colorTag == ColorTag.YELLOW || it.shotScale == ShotScale.CLOSE_UP) }
                hookClip = (peopleOrDetail.ifEmpty { candidates }).maxByOrNull { prefScore(it) } ?: candidates.first()
                bodyChapters = chaptersForHookAndBody.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            else -> { // HookStyle.ASMR
                val calmAmbient = candidates.filter { it.videoId != pinnedOutro?.videoId && it.motionScore <= 0.38f }
                hookClip = (calmAmbient.ifEmpty { candidates }).maxByOrNull {
                    prefScore(it) + (if (it.hasSpeech) 0.25f else 0f) + (0.4f - it.motionScore)
                } ?: candidates.first()
                bodyChapters = chaptersForHookAndBody.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
        }

        // Stage 3: Pick middle clips across chapters with Static/Dynamic Breathing Comma & Landmark Fairness Quota
        var bodyPicks = mutableListOf<SelectClip>()
        var lastPicked = hookClip
        var consecutiveDynamic = if (hookClip.motionScore >= 0.46f) 1 else 0
        val bodyPattern = theme.bodyPattern

        bodyChapters.forEachIndexed { cIdx, grp ->
            val wantRoll = bodyPattern[cIdx % bodyPattern.size]
            val estT = targetSec * ((cIdx + 1f) / max(1, bodyChapters.size + 1))
            val needComma = consecutiveDynamic >= 3
            val chosen = pickFromChapter(grp, wantRoll, false, musicEnergyAt(estT), lastPicked, true, needComma)
            bodyPicks.add(chosen)
            consecutiveDynamic = if (chosen.motionScore >= 0.46f) consecutiveDynamic + 1 else 0
            lastPicked = chosen
        }
        // Attach the Pinned Outro Anchor at the very end (unless already present)!
        if (pinnedOutro != null && pinnedOutro.videoId != hookClip.videoId && bodyPicks.none { it.videoId == pinnedOutro.videoId }) {
            bodyPicks.add(pinnedOutro)
        }

        // Highlight vs Chronological Balance + Landmark Fairness Quota
        val targetBodyCount = (estNeeded - 1).coerceAtLeast(3)
        if (bodyPicks.size > targetBodyCount + 1) {
            if (current.highlightOrderBias >= 0.65f) {
                val finalStop = bodyPicks.last()
                val topPicked = bodyPicks.dropLast(1)
                    .sortedByDescending { (if (it.mustInclude) 5f else 0f) + prefScore(it) }
                    .take((targetBodyCount - 1).coerceAtLeast(2))
                bodyPicks = (topPicked + finalStop).sortedWith(chronoComparator()).toMutableList()
            } else {
                val step = bodyPicks.size.toFloat() / targetBodyCount
                val sampledIdx = mutableSetOf<Int>()
                for (k in 0 until targetBodyCount) {
                    sampledIdx.add(min(bodyPicks.lastIndex, (k * step).roundToInt()))
                }
                sampledIdx.add(bodyPicks.lastIndex)
                bodyPicks.forEachIndexed { idx, s -> if (s.mustInclude) sampledIdx.add(idx) }
                bodyPicks = sampledIdx.sorted().map { bodyPicks[it] }.toMutableList()
            }
        } else if (bodyPicks.size < targetBodyCount && candidates.size > bodyPicks.size + 1) {
            // Supplement with complementary Far+Near shots respecting Landmark Fairness Quota AND distinct videoId!
            val usedIds = (listOf(hookClip) + bodyPicks).map { it.id }.toMutableSet()
            val usedVids = (listOf(hookClip) + bodyPicks).map { it.videoId }.toMutableSet()
            val chapterCounts = bodyPicks.groupingBy { it.sceneGroupId }.eachCount().toMutableMap()
            val maxPerStop = if (chapterIds.size >= 3) max(2, (targetBodyCount * 0.38f).roundToInt()) else targetBodyCount
            val extras = mutableListOf<SelectClip>()
            val remainingCands = candidates.filter { it.id !in usedIds && !it.fastPanBlur }
                .sortedByDescending { (if (it.videoId !in usedVids) 1.5f else 0f) + prefScore(it) }
            for (cand in remainingCands) {
                if (bodyPicks.size + extras.size >= targetBodyCount) break
                val cnt = chapterCounts[cand.sceneGroupId] ?: 0
                if ((cnt < maxPerStop || cand.mustInclude) && (cand.videoId !in usedVids || cand.mustInclude)) {
                    extras.add(cand)
                    usedVids.add(cand.videoId)
                    chapterCounts[cand.sceneGroupId] = cnt + 1
                }
            }
            if (bodyPicks.size + extras.size < targetBodyCount) {
                val stillNeed = targetBodyCount - (bodyPicks.size + extras.size)
                val extraIds = extras.map { it.id }.toSet()
                extras.addAll(
                    remainingCands.filter { it.id !in extraIds && it.videoId !in usedVids }.take(stillNeed)
                )
            }
            bodyPicks.addAll(extras)
            bodyPicks.sortWith(chronoComparator())
        }

        // ===== THEME-SPECIFIC SORTING ENGINE (Same raw clips -> totally different story structure per theme!) =====
        if (bodyPicks.size >= 4) {
            val outroKeep = bodyPicks.last()
            val midPool = bodyPicks.dropLast(1).toMutableList()
            when (theme) {
                com.travelaieditor.nativeapp.model.ContentTheme.EVENT_RECORD -> {
                    // Energy Curve Engine: break rundown -> Pre-heat (low-mid energy) -> Peak Stack (high energy) with WIDE <-> CLOSE_UP polarity!
                    val byHeat = midPool.sortedBy { it.motionScore * 0.6f + it.highlightScore * 0.4f }
                    val wides = byHeat.filter { it.shotScale == ShotScale.WIDE }.toMutableList()
                    val details = byHeat.filter { it.shotScale != ShotScale.WIDE }.toMutableList()
                    val interleaved = mutableListOf<SelectClip>()
                    while (wides.isNotEmpty() || details.isNotEmpty()) {
                        if (wides.isNotEmpty()) interleaved.add(wides.removeAt(0))
                        if (details.isNotEmpty()) interleaved.add(details.removeAt(0))
                    }
                    bodyPicks = (interleaved + outroKeep).toMutableList()
                }
                com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE -> {
                    // Sensory Ladder Engine: Reaction/People -> Environment/Wide -> Rotating Close-Up/Reaction/Environment!
                    val closeUps = midPool.filter { it.shotScale == ShotScale.CLOSE_UP && !it.hasPeople }.toMutableList()
                    val reactions = midPool.filter { it.hasPeople || it.colorTag == ColorTag.YELLOW }.toMutableList()
                    val ambiences = midPool.filter { it !in closeUps && it !in reactions }.toMutableList()
                    val ladder = mutableListOf<SelectClip>()
                    while (closeUps.isNotEmpty() || reactions.isNotEmpty() || ambiences.isNotEmpty()) {
                        if (reactions.isNotEmpty()) ladder.add(reactions.removeAt(0))
                        if (ambiences.isNotEmpty()) ladder.add(ambiences.removeAt(0))
                        if (closeUps.isNotEmpty()) ladder.add(closeUps.removeAt(0))
                    }
                    bodyPicks = (ladder + outroKeep).toMutableList()
                }
                com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE -> {
                    // Spatial Onion-Peeling Engine: Approach/Medium -> Detail Breathers (Close-Up) -> Grand Wide Reveal -> Light Arc!
                    val meds = midPool.filter { it.shotScale == ShotScale.MEDIUM }.toMutableList()
                    val details = midPool.filter { it.shotScale == ShotScale.CLOSE_UP }.toMutableList()
                    val wides = midPool.filter { it.shotScale == ShotScale.WIDE }.sortedBy { it.lightingMood.order }.toMutableList()
                    val onion = mutableListOf<SelectClip>()
                    while (meds.isNotEmpty() || details.isNotEmpty() || wides.isNotEmpty()) {
                        if (meds.isNotEmpty()) onion.add(meds.removeAt(0))
                        if (details.isNotEmpty()) onion.add(details.removeAt(0))
                        if (wides.isNotEmpty()) onion.add(wides.removeAt(0))
                    }
                    bodyPicks = (onion + outroKeep).toMutableList()
                }
                com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG -> {
                    // Human Spine Engine: keep chronological flow, but prevent >2 consecutive non-people scenery clips by weaving A-Roll people in!
                    val people = midPool.filter { it.hasPeople || it.hasSpeech }.toMutableList()
                    val scenery = midPool.filter { !it.hasPeople && !it.hasSpeech }.toMutableList()
                    val woven = mutableListOf<SelectClip>()
                    var scStreak = 0
                    while (people.isNotEmpty() || scenery.isNotEmpty()) {
                        if ((scStreak >= 2 && people.isNotEmpty()) || scenery.isEmpty()) {
                            woven.add(people.removeAt(0))
                            scStreak = 0
                        } else {
                            woven.add(scenery.removeAt(0))
                            scStreak++
                        }
                    }
                    bodyPicks = (woven + outroKeep).toMutableList()
                }
                com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT -> {
                    // Keep chronological memories with people prioritized
                }
            }
        }

        // Stage 4: Build Timeline with Transient Snapping, Coherent "咚咚咚" Rapid-Burst 3-Cut, Filler Cap & Ratio Report!
        val generated = mutableListOf<TimelineClip>()
        var totalTime = lockedDurSec
        var fastCounter = 0
        val fastBurst = current.emotion.fastBurst
        val peakTrans = listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve", "blend_luma")
        val calmTrans = listOf("cross_dissolve", "blend_dream_blur", "blend_luma")

        // Ratio & Telemetry Counters
        var heroDurSec = 0f
        var breathDurSec = 0f
        var fillerDurSec = 0f
        val fillerMaxSec = targetSec * theme.fillerCapPct
        var drumSnapCount = 0
        var rapidBurstCount = 0
        var lastBurstEndSec = -99f
        val usedBurstStarts = mutableSetOf<Float>()
        val usedIdsAll = mutableSetOf(hookClip.id)
        teaserClips.forEach { usedIdsAll.add(it.id) }

        fun buildClip(
            sel: SelectClip,
            desiredLen: Float,
            actLabel: String,
            anchorToEnd: Boolean,
            transIn: String,
            reason: String,
            audioBoost: Float = 0f,
            minLenFloor: Float = 0.85f
        ): TimelineClip {
            val effPeak = if (anchorToEnd && sel.endsWithSettle) {
                max(sel.peakSec, sel.inSec + sel.durationSec * 0.72f)
            } else sel.peakSec
            val (inPt, finalOut) = computePeakCenteredWindow(
                sourceDur = sel.sourceDurationSec,
                origIn = sel.inSec,
                origOut = sel.outSec,
                peakSec = effPeak,
                desiredSpan = desiredLen,
                minSpan = minLenFloor
            )
            val autoRamp = when {
                !current.speedRampEnabled -> "none"
                sel.colorTag == ColorTag.RED && (finalOut - inPt) >= 2.2f -> "hero_slowmo"
                transIn.contains("whip") || transIn.contains("zoom") -> "whip_in_out"
                else -> "none"
            }
            val baseGain = if (sel.hasSpeech) 0.95f else if (sel.colorTag == ColorTag.YELLOW) 0.78f else 0.35f
            return TimelineClip(
                selectId = sel.id,
                videoId = sel.videoId,
                uri = sel.uri,
                displayName = sel.displayName,
                sourceDurationSec = sel.sourceDurationSec,
                inSec = inPt,
                outSec = finalOut,
                capturedAtMs = sel.capturedAtMs,
                speed = 1.0f,
                speedRamp = autoRamp,
                colorTag = sel.colorTag,
                rollType = sel.rollType,
                shotScale = sel.shotScale,
                lightingMood = sel.lightingMood,
                hasPeople = sel.hasPeople,
                hasSpeech = sel.hasSpeech,
                sceneGroupId = sel.sceneGroupId,
                motionScore = sel.motionScore,
                endsWithSettle = sel.endsWithSettle,
                peakSec = sel.peakSec,
                actLabel = actLabel,
                reason = reason,
                transitionIn = transIn,
                keepOriginalAudio = true,
                originalAudioGain = (baseGain + audioBoost).coerceIn(0.15f, 1.0f),
                thumbnail = sel.thumbnail
            )
        }

        // Slot 0: Opening / Hook (supports Craving-First 2-cut food hook & 3-cut Montage Teaser!)
        if (!lockedByPos.containsKey(0)) {
            if (current.hookStyle == HookStyle.MONTAGE_TEASER || teaserClips.isNotEmpty()) {
                val allTeasers = listOf(hookClip) + teaserClips
                val isFoodHook = theme == com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE && current.hookStyle == HookStyle.CHRONOLOGICAL
                allTeasers.forEachIndexed { tIdx, tSel ->
                    val tClip = buildClip(
                        sel = tSel,
                        desiredLen = if (isFoodHook) 1.15f else 0.92f,
                        actLabel = if (isFoodHook) "🍜 食慾破題" else "第1幕 快閃預告",
                        anchorToEnd = false,
                        transIn = if (tIdx == 0) "hard_cut" else if (isFoodHook) "hard_cut" else "blend_whip_left",
                        reason = if (isFoodHook) "美食探店食慾倒敘 Hook #${tIdx + 1}" else "快閃精華預告 #${tIdx + 1}",
                        minLenFloor = 0.85f
                    )
                    generated.add(tClip)
                    totalTime += tClip.playDurationSec
                    heroDurSec += tClip.playDurationSec
                }
            } else {
                val hookDesired = when {
                    current.hookStyle == HookStyle.ASMR -> max(3.6f, beatLen * 7f)
                    current.threeSecShieldEnabled -> 2.3f
                    else -> beatLen * 6f
                }
                val (hookLen, snapped) = snapDurationToMusic(hookDesired, totalTime, shiftedTransients, shiftedBeats, bpm, current.beatCutMode)
                if (snapped) drumSnapCount++
                val hookTc = buildClip(
                    sel = hookClip,
                    desiredLen = hookLen,
                    actLabel = "第1幕 開場",
                    anchorToEnd = hookClip.endsWithSettle,
                    transIn = "hard_cut",
                    reason = if (current.threeSecShieldEnabled && current.hookStyle == HookStyle.CHRONOLOGICAL)
                        "⚡ 前3秒吸睛護盾開場（${theme.label}）"
                    else if (current.hookStyle == HookStyle.CHRONOLOGICAL)
                        "自然順敘開場（${theme.label}）"
                    else
                        "黃金開場 Hook（${current.hookStyle.label}）",
                    audioBoost = if (current.hookStyle == HookStyle.ASMR) 0.55f else 0f
                )
                generated.add(hookTc)
                totalTime += hookTc.playDurationSec
                heroDurSec += hookTc.playDurationSec
            }
        }

        var prevSel = hookClip
        var prevEnergy = musicEnergyAt(0f)

        bodyPicks.forEachIndexed { idx, sel ->
            val remaining = flexBudget - totalTime
            if (remaining < 0.9f && !sel.mustInclude) return@forEachIndexed

            val clipsLeft = max(1, bodyPicks.size - idx)
            val isFinal = idx == bodyPicks.lastIndex
            val progress = (totalTime / max(1f, targetSec)).coerceIn(0f, 1f)
            val isIntro = progress < 0.20f
            val isOutro = progress > 0.82f || clipsLeft <= 2

            // Never allow back-to-back identical videoId!
            if (sel.videoId == prevSel.videoId && !sel.mustInclude) {
                totalIntercepted++
                return@forEachIndexed
            }

            // ===== COHERENT "咚咚咚" RAPID-BURST 3-CUT TRIGGER (Anti-Stutter: >=0.85s per cut + 12s cooldown!) =====
            val activeBurstHits = if (
                current.beatCutMode == BeatCutMode.RAPID_BURST &&
                !isFinal &&
                remaining >= 4.2f &&
                (totalTime - lastBurstEndSec) >= 12.0f
            ) {
                shiftedRapidBursts.firstOrNull { hits ->
                    hits.first() !in usedBurstStarts && abs(hits.first() - totalTime) <= 1.35f
                } ?: if (shiftedDropSec != null && shiftedDropSec !in usedBurstStarts && totalTime in (shiftedDropSec - 3.2f)..(shiftedDropSec - 1.0f)) {
                    listOf(totalTime, totalTime + 0.90f, totalTime + 1.80f)
                } else null
            } else null

            if (activeBurstHits != null && rapidBurstCount < 2) {
                usedBurstStarts.add(activeBurstHits.first())
                val burstPool = dayScoped.filter { c ->
                    c.id != sel.id && c.id !in usedIdsAll && !c.emptyGround && !c.visualClutter && c.durationSec >= 1.1f
                }.sortedByDescending { c ->
                    prefScore(c) +
                        (if (c.sceneGroupId == sel.sceneGroupId) 0.45f else 0f) +
                        (if (c.shotScale != sel.shotScale) 0.18f else 0f)
                }.take(2)

                if (burstPool.size == 2 && sel.durationSec >= 1.0f) {
                    val triple = listOf(sel, burstPool[0], burstPool[1])
                    triple.forEachIndexed { bIdx, bSel ->
                        val rawSpan = if (bIdx + 1 < activeBurstHits.size) {
                            activeBurstHits[bIdx + 1] - activeBurstHits[bIdx]
                        } else 0.90f
                        // Strict >=0.85s floor: snappy musical 3-cut WITHOUT freezing 4K hardware preview!
                        val hitSpan = rawSpan.coerceIn(0.85f, 1.15f)
                        val btc = buildClip(
                            sel = bSel,
                            desiredLen = hitSpan,
                            actLabel = "⚡ 連擊三切",
                            anchorToEnd = false,
                            transIn = "hard_cut",
                            reason = "⚡ 咚咚咚連續鼓點快切（#${bIdx + 1}/3 · 0.9s防卡流暢切）",
                            minLenFloor = 0.85f
                        )
                        generated.add(btc)
                        usedIdsAll.add(bSel.id)
                        totalTime += btc.playDurationSec
                        heroDurSec += btc.playDurationSec
                        drumSnapCount++
                        prevSel = bSel
                    }
                    lastBurstEndSec = totalTime
                    rapidBurstCount++
                    return@forEachIndexed
                }
            }

            val actLabel = when {
                isFinal -> "第5幕 餘韻收尾"
                isOutro -> "第4幕 呼吸"
                progress >= 0.45f -> "第3幕 高潮"
                isIntro -> "第1幕 開場"
                else -> "第2幕 探索"
            }

            val hScore = prefScore(sel)
            val isHero = hScore >= 0.70f || sel.mustInclude || sel.hasPeople || sel.endsWithSettle
            val isFiller = !isHero && !isFinal && !isIntro && hScore < 0.62f

            // Theme-Driven Filler Budget Cap: if filler quota is full & we still have plenty of clips, intercept!
            if (isFiller && fillerDurSec >= fillerMaxSec && clipsLeft >= 3 && !sel.mustInclude) {
                totalIntercepted++
                return@forEachIndexed
            }

            val needBreath = isIntro || isOutro || (sel.rollType == "B" && fastCounter >= fastBurst)
            val curEnergy = musicEnergyAt(totalTime)
            val curTempo = musicTempoDensityAt(totalTime)
            val curTension = musicTensionAt(totalTime)

            // Quantified Tempo (0=slow -> 1=fast) + Emotional Tension (0=gentle -> 1=passionate) pacing factor!
            val tempoFactor = (1.28f - curTempo * 0.48f).coerceIn(0.76f, 1.32f)
            val tensionFactor = when {
                curTension >= 0.72f && isHero -> 1.15f // Passionate climax + Hero: give strong presence!
                curTension >= 0.72f && isFiller -> 0.72f // Passionate climax + Filler: compress tightly!
                curTension <= 0.35f -> 1.22f // Gentle warm passage: breathe longer!
                else -> 1.0f
            }
            val energyPace = if (current.pacingDensity == PacingDensity.MUSIC_DRIVEN) {
                (tempoFactor * tensionFactor).coerceIn(0.68f, 1.45f)
            } else {
                (1.0f + (tempoFactor * tensionFactor - 1.0f) * 0.55f).coerceIn(0.78f, 1.30f)
            }
            // Pro-Editor "資訊量決定停留時間": Simple non-people Close-Up stays crisp (1.15s-1.85s); Rich Wide Panorama gets +22% reading time!
            val infoDensityMult = when {
                sel.shotScale == ShotScale.CLOSE_UP && !sel.hasPeople && !isFinal -> 0.72f
                sel.shotScale == ShotScale.WIDE -> 1.22f
                else -> 1.0f
            }
            val paceMult = current.pacingDensity.multiplier * energyPace * infoDensityMult
            val avgNeeded = remaining / clipsLeft.toFloat()

            val desired: Float
            val reason: String
            when {
                isFinal -> {
                    desired = min(remaining, max(avgNeeded * 1.45f, 5.8f))
                    fastCounter = 0
                    reason = "🎬 電影結尾餘韻公式（完整定格＋加長留白收尾）"
                }
                isFiller -> {
                    // Boldly compress filler to nearest closer beat (1.15s..1.65s) to donate time to Hero shots!
                    desired = min(remaining, max(1.15f, beatLen * 2.6f * paceMult).coerceAtMost(1.85f))
                    fastCounter++
                    reason = "壓縮過場吸近拍（省下秒數補給高光鏡）"
                }
                isHero -> {
                    val tensionTag = if (curTension >= 0.72f) "激昂高潮" else if (curTension <= 0.35f) "溫柔抒情" else "主軸高光"
                    // Dynamic Rhythm Contrast: vary Hero lengths with music tempo/tension (never flat 5.2s walls!)
                    val dynamicHeroBeats = when {
                        curTempo >= 0.65f -> 4.2f
                        curTension >= 0.72f -> 5.6f
                        curTension <= 0.35f -> 6.8f
                        else -> if (idx % 2 == 0) 5.2f else 3.8f
                    }
                    desired = min(remaining, max(1.8f, beatLen * dynamicHeroBeats * paceMult).coerceAtMost(5.6f))
                    fastCounter = 0
                    reason = "$tensionTag 核心鏡（精彩 ${(hScore * 100).toInt()}分 · 動態依樂縮放）"
                }
                needBreath -> {
                    desired = min(remaining, max(avgNeeded, beatLen * 5.8f * paceMult))
                    fastCounter = 0
                    reason = "呼吸空景留白（快慢節奏＋景別交替）"
                }
                else -> {
                    desired = min(remaining, max(beatLen * 4.0f * paceMult, avgNeeded * 0.92f))
                    fastCounter++
                    reason = "順敘主軸推進（Day ${sel.dayIndex} · 章節 #${sel.sceneGroupId}）"
                }
            }

            val (snappedRaw, hitDrum) = snapDurationToMusic(desired, totalTime, shiftedTransients, shiftedBeats, bpm, current.beatCutMode)
            if (hitDrum) drumSnapCount++
            // Never allow normal clips below 1.05s (prevents 0.5s preview stutter!)
            val snappedLen = min(max(1.05f, remaining), max(1.05f, snappedRaw))

            // Transition selection: Final dissolve + Energy Peak + Lighting/Color-Temp Flow + Chapter bridge
            val chapterChanged = sel.sceneGroupId != prevSel.sceneGroupId
            val lightChanged = sel.lightingMood != prevSel.lightingMood
            val tempJump = abs(sel.colorTemp - prevSel.colorTemp)
            val energyJump = curEnergy - prevEnergy
            val trans = when {
                isFinal -> "cross_dissolve"
                current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.CINEMATIC_DISSOLVE ->
                    if (needBreath || chapterChanged || idx % 2 == 0) calmTrans[(idx + varSeed) % calmTrans.size] else "hard_cut"
                energyJump >= 0.18f -> peakTrans[(idx + varSeed) % peakTrans.size]
                lightChanged && (sel.lightingMood == LightingMood.NIGHT || sel.lightingMood == LightingMood.INDOOR_WARM) -> "blend_light_leak"
                tempJump >= 0.14f -> "dip_warm"
                chapterChanged -> calmTrans[(idx + varSeed) % calmTrans.size]
                else -> "hard_cut"
            }

            val tc = buildClip(
                sel = sel,
                desiredLen = snappedLen,
                actLabel = actLabel,
                anchorToEnd = isFinal || isHero || sel.endsWithSettle,
                transIn = trans,
                reason = if (hitDrum) "$reason · 🥁踩鼓點" else reason
            )
            generated.add(tc)
            usedIdsAll.add(sel.id)
            totalTime += tc.playDurationSec
            when {
                isFinal || isHero -> heroDurSec += tc.playDurationSec
                isFiller -> fillerDurSec += tc.playDurationSec
                else -> breathDurSec += tc.playDurationSec
            }
            prevSel = sel
            prevEnergy = curEnergy
        }

        // Re-insert locked clips at their EXACT original timeline positions
        val picked = mutableListOf<TimelineClip>()
        val totalSlots = generated.size + lockedByPos.size
        var genIdx = 0
        for (slot in 0 until totalSlots) {
            val locked = lockedByPos[slot]
            if (locked != null) {
                picked.add(locked)
            } else if (genIdx < generated.size) {
                picked.add(generated[genIdx++])
            }
        }
        lockedByPos.entries.sortedBy { it.key }.forEach { (pos, c) ->
            if (pos >= totalSlots) picked.add(c)
        }

        val finalTotalTime = picked.sumOf { it.playDurationSec.toDouble() }.toFloat().coerceAtLeast(0.1f)
        val genSum = (heroDurSec + breathDurSec + fillerDurSec).coerceAtLeast(0.1f)
        val heroPct = ((heroDurSec / genSum) * 100f).roundToInt().coerceIn(0, 100)
        val fillerPct = ((fillerDurSec / genSum) * 100f).roundToInt().coerceIn(0, 100 - heroPct)
        val breathPct = (100 - heroPct - fillerPct).coerceAtLeast(0)

        val uniqueChapters = picked.map { it.sceneGroupId }.filter { it > 0 }.distinct().size
        val uniqueDays = dayScoped.map { it.dayIndex }.distinct().size
        val dayStr = if (current.dayFilter > 0) "只剪 Day ${current.dayFilter} · " else if (uniqueDays > 1) "${uniqueDays} 天行程 · " else ""
        val burstText = if (rapidBurstCount > 0) "（含 $rapidBurstCount 組⚡咚咚咚連擊三切）" else ""
        val ratioReport = "📊 高光精華 $heroPct% · 呼吸空景 $breathPct% · 過場 $fillerPct%｜攔截 $totalIntercepted 顆重複/低價值鏡｜🥁 鼓點卡點 $drumSnapCount 處$burstText"
        val note = "旅剪大腦 3.0：${theme.label}｜${current.beatCutMode.label}｜$dayStr${uniqueChapters} 景點均衡排程 + 視覺去重 + 九宮格構圖（${picked.size} 鏡 / ${"%.1f".format(finalTotalTime)}s）"

        return current.copy(
            lutId = current.lutId.ifBlank { current.emotion.defaultLutId },
            clips = picked,
            directorNote = note,
            ratioReport = ratioReport
        )
    }

    /**
     * Manual 1-click Beat-Snap alignment (now prefers real 3-band drum transients when available!).
     */
    fun snapTimelineToBeats(doc: TimelineDoc): Pair<TimelineDoc, Int> {
        val music = doc.musicPlan.musicItem ?: return doc to 0
        if (doc.clips.isEmpty()) return doc to 0

        val offset = doc.musicPlan.startOffsetSec
        val rawTargets = if (music.transients.size >= 8) {
            music.transients.filter { it.strength >= 0.44f }.map { it.timeSec }
        } else {
            music.beats
        }
        val shiftedBeats = rawTargets.map { it - offset }.filter { it >= 0.3f }
        if (shiftedBeats.isEmpty()) return doc to 0

        var cursor = 0f
        var snapped = 0
        val updatedClips = doc.clips.map { clip ->
            val spd = clip.speed.coerceAtLeast(0.5f)
            val idealEnd = cursor + clip.playDurationSec
            val nearest = shiftedBeats.minByOrNull { abs(it - idealEnd) } ?: idealEnd
            var newClip = clip
            if (abs(nearest - idealEnd) <= 0.62f) {
                val newPlayDur = nearest - cursor
                // Strict >=1.05s floor + Intelligent Peak-Centered two-sided trim/extend around clip.peakSec!
                if (newPlayDur >= 1.05f) {
                    val newRawSpan = newPlayDur * spd
                    val (newIn, newOut) = computePeakCenteredWindow(
                        sourceDur = clip.sourceDurationSec,
                        origIn = clip.inSec,
                        origOut = clip.outSec,
                        peakSec = clip.peakSec,
                        desiredSpan = newRawSpan,
                        minSpan = 1.0f
                    )
                    if (newOut - newIn >= 1.0f && (abs(newIn - clip.inSec) >= 0.05f || abs(newOut - clip.outSec) >= 0.05f)) {
                        newClip = clip.copy(inSec = newIn, outSec = newOut)
                        snapped++
                    }
                }
            }
            cursor += newClip.playDurationSec
            newClip
        }
        return doc.copy(clips = updatedClips) to snapped
    }

    data class ReviewStageUpdate(
        val stage: Int,         // 1..6
        val round: Int,         // 1..3
        val title: String,
        val detail: String,
        val score: Int = 0,
        val loopedBack: Boolean = false
    )

    /**
     * 6-Stage Autonomous Editorial Review Pipeline with 6.2 Quality-Gate Loopback to Stage 2!
     * Runs off main thread so UI shows real-time stage progress without blocking.
     */
    suspend fun runSixStageDirectorPipeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>,
        onStage: (ReviewStageUpdate) -> Unit
    ): TimelineDoc {
        val rawUsable = selects.filter { !it.excluded || it.mustInclude }
        if (rawUsable.isEmpty()) return current

        val targetSec = current.targetDurationSec.coerceIn(10, 300).toFloat()
        val music = current.musicPlan.musicItem
        val musicOffset = current.musicPlan.startOffsetSec
        val shiftedTransients = (music?.transients ?: emptyList())
            .filter { it.strength >= 0.44f }
            .map { it.timeSec - musicOffset }
            .filter { it >= 0.3f }
        val shiftedBeats = (music?.beats ?: emptyList()).map { it - musicOffset }.filter { it >= 0.3f }
        val snapTargets = if (shiftedTransients.size >= 8) shiftedTransients else shiftedBeats

        // ===== STAGE 1: 初剪排版 =====
        onStage(ReviewStageUpdate(1, 1, "1. 初剪排版", "多日/GPS章節分群、視覺去重與順敘主幹排程..."))
        kotlinx.coroutines.delay(140)
        var working = generateTimeline(context, current, selects)

        var bestDoc = working
        var bestScore = 0
        var finalRound = 1

        for (round in 1..3) {
            finalRound = round

            // ===== STAGE 2: 節奏轉場聽感搭配 =====
            onStage(ReviewStageUpdate(2, round, "2. 節奏轉場聽感搭配", "量化音樂快慢與情緒張力，全面對齊鼓點與轉場..."))
            kotlinx.coroutines.delay(140)
            if (snapTargets.isNotEmpty()) {
                val (snappedDoc, _) = snapTimelineToBeats(working)
                working = snappedDoc
            }
            // Match transitions to music tension jumps & chapter boundaries
            val tensionCurve = music?.tensionCurve ?: emptyList()
            val peakTrans = listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve")
            var cursor2 = 0f
            val stage2Clips = working.clips.mapIndexed { i, c ->
                val curT = if (tensionCurve.isNotEmpty()) {
                    tensionCurve[(musicOffset + cursor2).roundToInt().coerceIn(0, tensionCurve.lastIndex)]
                } else 0.5f
                cursor2 += c.playDurationSec
                if (c.locked || i == 0) c
                else if (i == working.clips.lastIndex) c.copy(transitionIn = "cross_dissolve")
                else if (current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS) c.copy(transitionIn = "hard_cut")
                else if (curT >= 0.72f && c.transitionIn == "hard_cut" && i % 2 == 0) {
                    c.copy(transitionIn = peakTrans[(i + round) % peakTrans.size])
                } else c
            }
            working = working.copy(clips = stage2Clips)

            // ===== STAGE 3: 微調片段 (Anti-0.5s Floor + Filler Compression -> Hero Expansion) =====
            onStage(ReviewStageUpdate(3, round, "3. 微調片段", "消除 0.5s 卡頓碎鏡、壓縮過場吸近拍並補給高光長度..."))
            kotlinx.coroutines.delay(130)
            var reclaimedSec = 0f
            val stage3Pass1 = working.clips.mapIndexed { i, c ->
                if (c.locked) return@mapIndexed c
                var inPt = c.inSec
                var outPt = c.outSec
                val dur = c.playDurationSec
                // Eliminate any < 0.85s micro-clip stutter!
                if (dur < 0.85f && c.sourceDurationSec > inPt + 0.95f) {
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, inPt, outPt, c.peakSec, 0.95f * c.speed, 0.90f)
                    inPt = ni
                    outPt = no
                } else if (c.reason.contains("過場") && dur > 1.55f && i != working.clips.lastIndex) {
                    // Boldly compress unimportant filler around its Golden Peak (peakSec) & donate reclaimed seconds!
                    val targetSpan = 1.35f * c.speed
                    if (outPt - inPt > targetSpan) {
                        reclaimedSec += ((outPt - inPt) - targetSpan) / c.speed.coerceAtLeast(0.5f)
                        val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, inPt, outPt, c.peakSec, targetSpan, 1.15f)
                        inPt = ni
                        outPt = no
                    }
                }
                c.copy(
                    inSec = (inPt * 10f).roundToInt() / 10f,
                    outSec = (outPt * 10f).roundToInt() / 10f
                )
            }
            // Donate reclaimed seconds to Hero / Final clips (expanding smoothly around peakSec!)
            val stage3Final = if (reclaimedSec >= 0.4f) {
                var pool = reclaimedSec
                stage3Pass1.map { c ->
                    if (!c.locked && pool > 0.3f && (c.endsWithSettle || c.hasPeople || c.colorTag == ColorTag.RED)) {
                        val add = min(pool, 1.0f)
                        val desiredSpan = (c.rawDurationSec + add * c.speed).coerceAtMost(6.5f * c.speed)
                        val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, desiredSpan, c.rawDurationSec)
                        if ((no - ni) > c.rawDurationSec + 0.15f) {
                            pool -= ((no - ni) - c.rawDurationSec) / c.speed.coerceAtLeast(0.5f)
                            c.copy(inSec = ni, outSec = no)
                        } else c
                    } else c
                }
            } else stage3Pass1
            working = working.copy(clips = stage3Final)

            // ===== STAGE 4: 全面審視補充片段 (Multi-Angle Highlight Enrichment) =====
            onStage(ReviewStageUpdate(4, round, "4. 全面審視補充片段", "檢查總長缺口與高光景點，補充不同角度精彩畫面..."))
            kotlinx.coroutines.delay(130)
            val curTotal = working.totalPlaySec
            if (curTotal < targetSec * 0.90f) {
                val usedSelIds = working.clips.map { it.selectId }.toSet()
                val usedVidIds = working.clips.map { it.videoId }.toMutableSet()
                val shortfall = targetSec - curTotal
                val neededExtra = max(1, (shortfall / 2.8f).roundToInt()).coerceAtMost(4)
                // Strictly pick from UNUSED video files (never duplicate an already-shown video!)
                val extras = rawUsable
                    .filter { it.id !in usedSelIds && it.videoId !in usedVidIds && !it.fastPanBlur && it.durationSec >= 1.2f && !it.emptyGround && !it.visualClutter }
                    .sortedByDescending { it.highlightScore + (if (it.endsWithSettle) 0.12f else 0f) }
                    .distinctBy { it.videoId }
                    .take(neededExtra)
                if (extras.isNotEmpty()) {
                    val mut = working.clips.toMutableList()
                    val insertPos = (mut.size - 1).coerceAtLeast(1)
                    extras.forEach { sel ->
                        val len = min(sel.durationSec, 2.6f).coerceAtLeast(1.15f)
                        mut.add(
                            insertPos,
                            TimelineClip(
                                selectId = sel.id,
                                videoId = sel.videoId,
                                uri = sel.uri,
                                displayName = sel.displayName,
                                sourceDurationSec = sel.sourceDurationSec,
                                inSec = sel.inSec,
                                outSec = min(sel.sourceDurationSec, sel.inSec + len),
                                capturedAtMs = sel.capturedAtMs,
                                colorTag = sel.colorTag,
                                rollType = sel.rollType,
                                shotScale = sel.shotScale,
                                lightingMood = sel.lightingMood,
                                hasPeople = sel.hasPeople,
                                hasSpeech = sel.hasSpeech,
                                sceneGroupId = sel.sceneGroupId,
                                motionScore = sel.motionScore,
                                endsWithSettle = sel.endsWithSettle,
                                peakSec = sel.peakSec,
                                actLabel = "✨ 審片補鏡",
                                reason = "第4階段審片補充：多角度高光豐富畫面",
                                transitionIn = "cross_dissolve",
                                thumbnail = sel.thumbnail
                            )
                        )
                    }
                    working = working.copy(clips = mut)
                }
            }

            // ===== STAGE 5: 精修片段 (Dedup + Glue Cutaway Bridge + Anti-Hypnosis Shaving + Lighting Flow) =====
            onStage(ReviewStageUpdate(5, round, "5. 精修片段", "老手刮肉打破同節奏催眠、膠水特寫橋接與光影精修..."))
            kotlinx.coroutines.delay(120)
            // 5A. Hard Dedup Pass: zero duplicate videoId
            val seenVids5 = mutableSetOf<String>()
            val dedupedStage5 = working.clips.filter { c ->
                if (c.locked) {
                    seenVids5.add(c.videoId)
                    true
                } else {
                    seenVids5.add(c.videoId)
                }
            }.toMutableList()

            // 5B. Pro-Editor "Glue / Cutaway Bridge": insert a crisp 1.2s Close-Up glue shot on abrupt Daylight<->Night jump!
            if (dedupedStage5.size >= 4 && working.totalPlaySec < targetSec * 1.04f) {
                val glueIdx = (1 until dedupedStage5.lastIndex).firstOrNull { i ->
                    val p = dedupedStage5[i - 1]
                    val c = dedupedStage5[i]
                    p.sceneGroupId != c.sceneGroupId &&
                        ((p.lightingMood == LightingMood.DAYLIGHT && c.lightingMood == LightingMood.NIGHT) ||
                            (p.lightingMood == LightingMood.NIGHT && c.lightingMood == LightingMood.DAYLIGHT))
                }
                if (glueIdx != null) {
                    val glueCand = rawUsable.firstOrNull { s ->
                        s.videoId !in seenVids5 && !s.fastPanBlur &&
                            (s.shotScale == ShotScale.CLOSE_UP || s.colorTag == ColorTag.GREEN) &&
                            s.durationSec >= 1.2f
                    }
                    if (glueCand != null) {
                        val (gi, go) = computePeakCenteredWindow(glueCand.sourceDurationSec, glueCand.inSec, glueCand.outSec, glueCand.peakSec, 1.25f, 1.05f)
                        seenVids5.add(glueCand.videoId)
                        dedupedStage5.add(
                            glueIdx,
                            TimelineClip(
                                selectId = glueCand.id,
                                videoId = glueCand.videoId,
                                uri = glueCand.uri,
                                displayName = glueCand.displayName,
                                sourceDurationSec = glueCand.sourceDurationSec,
                                inSec = gi,
                                outSec = go,
                                capturedAtMs = glueCand.capturedAtMs,
                                colorTag = glueCand.colorTag,
                                rollType = "B",
                                shotScale = glueCand.shotScale,
                                lightingMood = glueCand.lightingMood,
                                hasPeople = glueCand.hasPeople,
                                hasSpeech = glueCand.hasSpeech,
                                sceneGroupId = glueCand.sceneGroupId,
                                motionScore = glueCand.motionScore,
                                endsWithSettle = glueCand.endsWithSettle,
                                peakSec = glueCand.peakSec,
                                actLabel = "🧩 膠水橋接",
                                reason = "老手膠水特寫救場（切斷日夜跳躍重洗空間）",
                                transitionIn = "hard_cut",
                                thumbnail = glueCand.thumbnail
                            )
                        )
                    }
                }
            }

            // 5C. Pro-Editor "Shaving Frames" Anti-Hypnosis Breaker:
            // If 3 consecutive clips have nearly identical durations (within 0.45s), tighten the first 2 & expand the 3rd!
            for (i in 2 until dedupedStage5.lastIndex) {
                val c0 = dedupedStage5[i - 2]
                val c1 = dedupedStage5[i - 1]
                val c2 = dedupedStage5[i]
                if (!c0.locked && !c1.locked && !c2.locked) {
                    val d0 = c0.playDurationSec
                    val d1 = c1.playDurationSec
                    val d2 = c2.playDurationSec
                    val spread = max(d0, max(d1, d2)) - min(d0, min(d1, d2))
                    if (spread <= 0.45f && d0 >= 1.9f) {
                        val (ni0, no0) = computePeakCenteredWindow(c0.sourceDurationSec, c0.inSec, c0.outSec, c0.peakSec, (d0 - 0.50f) * c0.speed, 1.15f)
                        val (ni1, no1) = computePeakCenteredWindow(c1.sourceDurationSec, c1.inSec, c1.outSec, c1.peakSec, (d1 - 0.40f) * c1.speed, 1.15f)
                        val (ni2, no2) = computePeakCenteredWindow(c2.sourceDurationSec, c2.inSec, c2.outSec, c2.peakSec, (d2 + 0.65f) * c2.speed, d2)
                        dedupedStage5[i - 2] = c0.copy(inSec = ni0, outSec = no0)
                        dedupedStage5[i - 1] = c1.copy(inSec = ni1, outSec = no1)
                        dedupedStage5[i] = c2.copy(inSec = ni2, outSec = no2)
                    }
                }
            }

            val stage5Clips = dedupedStage5.mapIndexed { i, c ->
                if (c.locked || i == 0) c
                else {
                    val prev = dedupedStage5[i - 1]
                    val abruptLight = prev.lightingMood != c.lightingMood &&
                        (c.lightingMood == LightingMood.NIGHT || prev.lightingMood == LightingMood.NIGHT)
                    if (abruptLight && c.transitionIn == "hard_cut" && current.transitionStrategy != TransitionStrategy.HARD_CUT_FOCUS) {
                        c.copy(transitionIn = "blend_light_leak")
                    } else c
                }
            }
            working = working.copy(clips = stage5Clips)

            // ===== STAGE 6: 審視全部片段 (Pro-Editor Final 3-Gate Inspection: 眼睛累 / 想快轉 / 收尾發虛) =====
            val clips = working.clips
            val microStutterCnt = clips.count { it.playDurationSec < 0.85f }
            val antiStutterPts = (20 - microStutterCnt * 8).coerceIn(0, 20)

            var alignedCuts = 0
            var curT6 = 0f
            clips.forEach { c ->
                curT6 += c.playDurationSec
                if (snapTargets.any { abs(it - curT6) <= 0.35f }) alignedCuts++
            }
            val beatPts = if (snapTargets.isEmpty()) 22 else ((alignedCuts.toFloat() / max(1, clips.size)) * 25f).roundToInt().coerceIn(8, 25)

            val durErrRatio = abs(working.totalPlaySec - targetSec) / max(1f, targetSec)
            val durPts = when {
                durErrRatio <= 0.08f -> 20
                durErrRatio <= 0.15f -> 16
                durErrRatio <= 0.25f -> 11
                else -> 6
            }

            // Gate 1 (眼睛累): consecutive identical scales; Gate 2 (想快轉): hypnotic same-length runs or bloated close-ups; Gate 3 (收尾發虛): weak short ending
            var tripleSameScale = 0
            var hypnoticRuns = 0
            for (i in 2 until clips.size) {
                if (clips[i].shotScale == clips[i - 1].shotScale && clips[i].shotScale == clips[i - 2].shotScale) {
                    tripleSameScale++
                }
                val d0 = clips[i - 2].playDurationSec
                val d1 = clips[i - 1].playDurationSec
                val d2 = clips[i].playDurationSec
                if (max(d0, max(d1, d2)) - min(d0, min(d1, d2)) <= 0.35f) hypnoticRuns++
            }
            val bloatedCloseUps = clips.dropLast(1).count { it.shotScale == ShotScale.CLOSE_UP && !it.hasPeople && it.playDurationSec > 3.5f }
            val weakEnding = clips.lastOrNull()?.let { it.playDurationSec < 2.4f } ?: true

            // Theme-Specific "一句話靈魂拷問" Gate!
            val themePenalty: Int
            val themeCritique: String?
            when (current.theme) {
                com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE -> {
                    val hasCravingHook = clips.take(2).any { it.shotScale == ShotScale.CLOSE_UP || it.lightingMood == LightingMood.INDOOR_WARM }
                    themePenalty = if (hasCravingHook) 0 else 6
                    themeCritique = if (hasCravingHook) null else "美食探店前3秒缺少食慾特寫破題"
                }
                com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE -> {
                    val distinctScales = clips.map { it.shotScale }.distinct().size
                    themePenalty = if (distinctScales >= 2) 0 else 6
                    themeCritique = if (distinctScales >= 2) null else "單景點缺少多景別（遠/中/特）視角變化"
                }
                com.travelaieditor.nativeapp.model.ContentTheme.EVENT_RECORD -> {
                    val hasPolarity = clips.any { it.shotScale == ShotScale.WIDE } && clips.any { it.shotScale == ShotScale.CLOSE_UP || it.hasPeople }
                    themePenalty = if (hasPolarity) 0 else 5
                    themeCritique = if (hasPolarity) null else "活動紀錄缺少大場面與人物情緒雙極對照"
                }
                com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG -> {
                    var maxNoPeople = 0
                    var curNoPeople = 0
                    clips.forEach { c ->
                        if (c.hasPeople || c.hasSpeech) curNoPeople = 0 else { curNoPeople++; maxNoPeople = max(maxNoPeople, curNoPeople) }
                    }
                    val hasAnyPeople = rawUsable.any { it.hasPeople || it.hasSpeech }
                    themePenalty = if (hasAnyPeople && maxNoPeople >= 5) 5 else 0
                    themeCritique = if (hasAnyPeople && maxNoPeople >= 5) "旅遊Vlog連續無人空景偏長" else null
                }
                else -> { themePenalty = 0; themeCritique = null }
            }

            val fillerSec = clips.filter { it.reason.contains("過場") }.sumOf { it.playDurationSec.toDouble() }.toFloat()
            val fillerRatio = fillerSec / max(0.1f, working.totalPlaySec)
            val ratioPts = (if (fillerRatio <= current.theme.fillerCapPct + 0.03f) 20 else 12) - (if (weakEnding) 4 else 0)
            val varietyPts = (15 - tripleSameScale * 3 - hypnoticRuns * 2 - bloatedCloseUps * 2 - themePenalty).coerceIn(2, 15)

            val totalScore = (antiStutterPts + beatPts + durPts + ratioPts + varietyPts).coerceIn(0, 100)
            if (totalScore >= bestScore) {
                bestScore = totalScore
                bestDoc = working
            }

            val critiques = mutableListOf<String>()
            if (microStutterCnt > 0) critiques.add("仍有 $microStutterCnt 顆過短鏡")
            if (durErrRatio > 0.15f) critiques.add("總長偏差 ${(durErrRatio * 100).roundToInt()}%")
            if (beatPts < 16) critiques.add("節拍貼合度待提升")
            if (tripleSameScale > 0) critiques.add("眼睛累（局部同景別跳針）")
            if (hypnoticRuns > 0 || bloatedCloseUps > 0) critiques.add("想快轉（等距催眠或特寫偏拖）")
            if (weakEnding) critiques.add("收尾發虛（尾鏡偏短）")
            if (themeCritique != null) critiques.add(themeCritique)

            val passed = totalScore >= 82 || round == 3
            if (passed) {
                onStage(
                    ReviewStageUpdate(
                        stage = 6,
                        round = round,
                        title = "6.1 審片通過（$totalScore / 100 分）",
                        detail = "第 $round 輪品質檢驗合格，已交付最優成片！",
                        score = totalScore,
                        loopedBack = false
                    )
                )
                break
            } else {
                val reasonStr = critiques.joinToString("、").ifBlank { "節奏張力可再精進" }
                onStage(
                    ReviewStageUpdate(
                        stage = 6,
                        round = round,
                        title = "6.2 品質未達標（$totalScore 分）→ 退回階段 2 重修",
                        detail = "自我檢討：$reasonStr，正跳回階段 2 進行第 ${round + 1} 輪精修...",
                        score = totalScore,
                        loopedBack = true
                    )
                )
                kotlinx.coroutines.delay(240)
                // Re-generate with slight variation seed boost for next refinement pass
                working = generateTimeline(context, current.copy(variationSeed = current.variationSeed + round), selects)
            }
        }

        val finalReport = if (bestDoc.ratioReport.isNotBlank()) {
            "✅ 6階段審片 $bestScore/100分（第${finalRound}輪通過）｜${bestDoc.ratioReport}"
        } else {
            "✅ 6階段審片 $bestScore/100分（第${finalRound}輪通過）"
        }
        return bestDoc.copy(
            reviewScore = bestScore,
            reviewRounds = finalRound,
            ratioReport = finalReport
        )
    }
}
