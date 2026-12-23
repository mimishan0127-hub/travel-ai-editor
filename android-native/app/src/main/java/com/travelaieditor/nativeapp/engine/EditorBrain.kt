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
     * Snaps a clip's desired duration to:
     * 1) User-placed custom Beat Anchors (highest priority!),
     * 2) Real 3-band musical transients (DRUM_HITS / RAPID_BURST),
     * 3) Music downbeat grid (SMOOTH).
     * Returns (snappedDuration, hitRealTransientOrAnchor).
     */
    private fun snapDurationToMusic(
        desiredSec: Float,
        curTime: Float,
        transientTimes: List<Float>,
        beatGrid: List<Float>,
        userAnchors: List<Float>,
        bpm: Float,
        mode: BeatCutMode
    ): Pair<Float, Boolean> {
        val beatLen = 60f / bpm.coerceIn(70f, 170f)
        val targetEnd = curTime + desiredSec

        // Priority 1: User-marked custom beat anchors (mandatory high-priority cut points!)
        if (userAnchors.isNotEmpty()) {
            val nextAnchor = userAnchors.firstOrNull { it > curTime + 0.85f }
            if (nextAnchor != null && (nextAnchor <= targetEnd + 0.75f || abs(nextAnchor - targetEnd) <= 1.15f)) {
                val len = ((max(0.85f, nextAnchor - curTime)) * 100f).roundToInt() / 100f
                return len to true
            }
        }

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

        val music = current.musicPlan.musicItem
        val musicOffset = current.musicPlan.startOffsetSec
        val bpm = music?.bpm ?: 115f
        val beatLen = 60f / bpm.coerceIn(70f, 170f)
        val shiftedUserAnchors = current.musicPlan.userAnchors
            .map { it - musicOffset }
            .filter { it >= 0.85f && it <= targetSec - 0.85f }
            .distinct()
            .sorted()

        // Stage 1: Multi-Day + Time + GPS Clustering -> 45s Burst Dedup -> Music-First Clip Count -> Global Visual Dedup
        val dayScoped = MediaAnalyzer.clusterScenes(rawUsable)

        val (burstDeduped, _) = dedupSceneBursts(dayScoped)
        // Music-First Clip Count Estimation: read actual music BPM & PacingDensity (8/6/4/3/2 beats per cut) + user anchors FIRST!
        val beatDensityFactor = when (current.beatCutMode) {
            BeatCutMode.SMOOTH -> 1.22f
            BeatCutMode.DRUM_HITS -> 0.98f
            BeatCutMode.RAPID_BURST -> 0.78f
        }
        val learned1 = context?.let { AestheticMemory.getSelfLearnedWeights(it) } ?: SelfLearnedWeights()
        val effectiveAvgClipSec = if (music != null) {
            (beatLen * current.pacingDensity.beatsPerCut * beatDensityFactor * learned1.durationScaleCorrection).coerceIn(1.15f, 6.2f)
        } else {
            (current.theme.avgClipSec * current.pacingDensity.multiplier * beatDensityFactor * learned1.durationScaleCorrection).coerceIn(1.35f, 5.5f)
        }
        val baseNeeded = max(4, (targetSec / effectiveAvgClipSec).roundToInt())
        val estNeeded = max(baseNeeded, shiftedUserAnchors.size + 2)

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

        // Dual-Axis Director Bias (STRONG real impact!) + gentle 20% Theme/Emotion/Pro-Editor accent!
        val peopleBias = current.peopleFocusBias.coerceIn(0f, 1f)
        fun prefScore(s: SelectClip): Float {
            var v = s.highlightScore
            v += context?.let { AestheticMemory.getTagBoost(it, s.colorTag) } ?: 0f

            // STRONG People vs Scenery Balance (-1 = 0% pure scenery, +1 = 100% pure people)
            val pDelta = (peopleBias - 0.5f) * 2f
            if (s.hasPeople || s.colorTag == ColorTag.YELLOW || s.hasSpeech) {
                v += pDelta * 0.78f
            } else {
                v -= pDelta * 0.35f
            }
            if (s.shotScale == ShotScale.WIDE || s.colorTag == ColorTag.BLUE) {
                v -= pDelta * 0.42f
            }

            // Gentle 20% Theme affinity accent (preserves v3.5 natural feel!)
            when (current.theme) {
                com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE -> {
                    if (s.shotScale == ShotScale.CLOSE_UP) v += 0.12f
                    if (s.lightingMood == LightingMood.INDOOR_WARM) v += 0.08f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE -> {
                    if (s.shotScale == ShotScale.WIDE || s.colorTag == ColorTag.BLUE) v += 0.12f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.EVENT_RECORD -> {
                    if (s.motionScore >= 0.48f) v += 0.10f
                    if (s.hasPeople) v += 0.08f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT -> {
                    if (s.hasPeople || s.colorTag == ColorTag.YELLOW) v += 0.14f
                }
                com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG -> {
                    if (s.endsWithSettle) v += 0.06f
                }
            }

            // PacingDensity & BeatCutMode motion affinity
            when (current.pacingDensity) {
                PacingDensity.ULTRA_SLOW, PacingDensity.RELAXED -> {
                    v += (0.5f - s.motionScore) * 0.28f
                    if (s.sourceDurationSec >= 5.0f) v += 0.10f
                }
                PacingDensity.DYNAMIC, PacingDensity.MUSIC_DRIVEN -> {
                    v += (s.motionScore - 0.35f) * 0.32f
                }
                PacingDensity.BALANCED -> {}
            }
            if (current.beatCutMode == BeatCutMode.RAPID_BURST && s.motionScore >= 0.45f) v += 0.14f
            if (current.beatCutMode == BeatCutMode.SMOOTH && s.motionScore <= 0.38f) v += 0.14f

            return v.coerceIn(0f, 2.5f)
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
                    // Shot Scale Rhythm (reinforced by persistent self-learning scalePenaltyBoost!)
                    v += when {
                        g.shotScale == prevSel.shotScale -> -(0.22f + learned1.scalePenaltyBoost)
                        (prevSel.shotScale == ShotScale.WIDE && g.shotScale == ShotScale.CLOSE_UP) ||
                            (prevSel.shotScale == ShotScale.CLOSE_UP && g.shotScale == ShotScale.WIDE) -> 0.20f + learned1.scalePenaltyBoost * 0.5f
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

        // Stage 2: Respect user's exact HookStyle (v3.5 core 80%, gentle 20% Outro anchor from final stop only!)
        val theme = current.theme
        val teaserClips = mutableListOf<SelectClip>()
        val hookClip: SelectClip
        val bodyChapters: List<List<SelectClip>>
        when (current.hookStyle) {
            HookStyle.CHRONOLOGICAL -> {
                val ch0 = chapters.first()
                hookClip = if (current.threeSecShieldEnabled) {
                    val strong = ch0.filter { !it.emptyGround && !it.visualClutter }
                    (strong.ifEmpty { ch0 }).maxByOrNull { prefScore(it) + it.centerPop * 0.25f } ?: ch0.first()
                } else {
                    pickFromChapter(ch0, theme.openingRoll, false, musicEnergyAt(0f), null)
                }
                bodyChapters = chapters.drop(1)
            }
            HookStyle.ESTABLISHING_WIDE -> {
                val early = chapters.take(3).flatten()
                val wides = early.filter { it.shotScale == ShotScale.WIDE || it.rollType == "B" }
                hookClip = (wides.ifEmpty { early }).maxByOrNull { prefScore(it) } ?: early.first()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            HookStyle.VISUAL -> {
                // True Flash-Forward Climax Hook: pull the #1 highlight from the SECOND HALF of the trip to open, then return to chronological start!
                val lateChapters = if (chapters.size >= 3) chapters.drop(chapters.size / 2) else chapters
                val tops = lateChapters.map { pickFromChapter(it, "A", true, 0.85f, null) }
                hookClip = tops.maxByOrNull { prefScore(it) + if (it.colorTag == ColorTag.RED) 0.40f else 0f } ?: tops.first()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            HookStyle.MONTAGE_TEASER -> {
                // True 3-Shot Cross-Trip Teaser: pick 3 peak clips from distinct chapters (early/mid/late) for a punchy 3-cut opening!
                val tops = chapters.mapIndexed { idx, ch -> idx to pickFromChapter(ch, "A", false, 0.85f, null) }
                    .sortedByDescending { prefScore(it.second) }
                val picks = tops.take(min(3, tops.size)).sortedBy { it.first }.map { it.second }
                hookClip = picks.first()
                if (picks.size > 1) teaserClips.addAll(picks.drop(1))
                val teaserVids = picks.map { it.videoId }.toSet()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId in teaserVids } }.ifEmpty { chapters.drop(1) }
            }
            HookStyle.STORY -> {
                val peopleOrDetail = candidates.filter { it.hasPeople || it.colorTag == ColorTag.YELLOW || it.shotScale == ShotScale.CLOSE_UP }
                hookClip = (peopleOrDetail.ifEmpty { candidates }).maxByOrNull { prefScore(it) } ?: candidates.first()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            HookStyle.ASMR -> {
                val calmAmbient = candidates.filter { it.motionScore <= 0.38f }
                hookClip = (calmAmbient.ifEmpty { candidates }).maxByOrNull {
                    prefScore(it) + (if (it.hasSpeech) 0.25f else 0f) + (0.4f - it.motionScore)
                } ?: candidates.first()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
        }

        // Stage 3: Pick 1 best clip per chapter (v3.5 chronological core + 20% subtle static breathing comma)
        var bodyPicks = mutableListOf<SelectClip>()
        var lastPicked = hookClip
        var consecutiveDynamic = if (hookClip.motionScore >= 0.46f) 1 else 0
        val bodyPattern = theme.bodyPattern

        bodyChapters.forEachIndexed { cIdx, grp ->
            val isLast = cIdx == bodyChapters.lastIndex
            val wantRoll = bodyPattern[cIdx % bodyPattern.size]
            val estT = targetSec * ((cIdx + 1f) / max(1, bodyChapters.size + 1))
            val needComma = consecutiveDynamic >= 3
            val chosen = if (isLast) {
                grp.maxByOrNull { g ->
                    prefScore(g) +
                        (if (g.endsWithSettle) 0.28f else 0f) +
                        (if (g.lightingMood == LightingMood.GOLDEN_HOUR || g.lightingMood == LightingMood.NIGHT) 0.14f else 0f)
                } ?: grp.first()
            } else {
                pickFromChapter(grp, wantRoll, false, musicEnergyAt(estT), lastPicked, true, needComma)
            }
            bodyPicks.add(chosen)
            consecutiveDynamic = if (chosen.motionScore >= 0.46f) consecutiveDynamic + 1 else 0
            lastPicked = chosen
        }

        // ===== DUAL-AXIS SLIDERS REAL SELECTION ENGINE =====
        // 1. peopleFocusBias (0% Scenery <-> 100% People) actively filters/boosts clips across ALL candidates!
        val targetBodyCount = (estNeeded - 1).coerceAtLeast(3)
        val strongPeopleMode = peopleBias >= 0.72f
        val strongSceneryMode = peopleBias <= 0.28f
        if (strongPeopleMode || strongSceneryMode) {
            val biasPool = candidates.filter { it.videoId != hookClip.videoId && !it.fastPanBlur }
            val preferred = if (strongPeopleMode) {
                biasPool.filter { it.hasPeople || it.colorTag == ColorTag.YELLOW || it.hasSpeech }
            } else {
                biasPool.filter { !it.hasPeople && (it.shotScale == ShotScale.WIDE || it.colorTag == ColorTag.BLUE) }
            }.distinctBy { it.videoId }.sortedByDescending { prefScore(it) }

            if (preferred.isNotEmpty()) {
                val wantBiasCount = (targetBodyCount * if (peopleBias >= 0.90f || peopleBias <= 0.10f) 0.85f else 0.65f).roundToInt()
                val chosenBias = preferred.take(wantBiasCount).toMutableList()
                val chosenVids = (listOf(hookClip) + chosenBias).map { it.videoId }.toMutableSet()
                val fillerFromBody = bodyPicks.filter { it.videoId !in chosenVids }
                val combined = (chosenBias + fillerFromBody).distinctBy { it.videoId }.take(targetBodyCount).toMutableList()
                combined.sortWith(chronoComparator())
                bodyPicks = combined
            }
        }

        // 2. highlightOrderBias (0% Strict Chronological <-> 100% Pure Highlight Arc) continuous effect!
        val hBias = current.highlightOrderBias.coerceIn(0f, 1f)
        if (bodyPicks.size > targetBodyCount + 1) {
            if (hBias >= 0.35f) {
                // Highlight-weighted selection: pick highest-scoring clips (preserving final stop & mustInclude)
                val finalStop = bodyPicks.last()
                val topPicked = bodyPicks.dropLast(1)
                    .sortedByDescending { (if (it.mustInclude) 5f else 0f) + prefScore(it) }
                    .take((targetBodyCount - 1).coerceAtLeast(2))
                bodyPicks = if (hBias >= 0.70f) {
                    // 70%-100%: Peak Highlight Cinema Arc (rising excitement -> climax -> closing payoff, breaking strict time!)
                    val rising = topPicked.sortedBy { prefScore(it) }
                    (rising + finalStop).toMutableList()
                } else {
                    // 35%-69%: Best highlights kept in natural chronological order!
                    (topPicked + finalStop).sortedWith(chronoComparator()).toMutableList()
                }
            } else {
                // 0%-34%: Strict even chronological day sampling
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
            if (hBias >= 0.70f && bodyPicks.size >= 4) {
                val finalStop = bodyPicks.last()
                val rising = bodyPicks.dropLast(1).sortedBy { prefScore(it) }
                bodyPicks = (rising + finalStop).toMutableList()
            } else {
                bodyPicks.sortWith(chronoComparator())
            }
        } else if (hBias >= 0.70f && bodyPicks.size >= 4) {
            val finalStop = bodyPicks.last()
            val rising = bodyPicks.dropLast(1).sortedBy { prefScore(it) }
            bodyPicks = (rising + finalStop).toMutableList()
        }

        // Stage 4: Build Timeline with Transient Snapping, Coherent "咚咚咚" Rapid-Burst 3-Cut, Filler Cap & Ratio Report!
        val generated = mutableListOf<TimelineClip>()
        var totalTime = lockedDurSec
        var fastCounter = 0
        val fastBurst = 3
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
                        transIn = when {
                            tIdx == 0 -> "hard_cut"
                            current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                            isFoodHook -> "hard_cut"
                            else -> "blend_whip_left"
                        },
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
                val (hookLen, snapped) = snapDurationToMusic(hookDesired, totalTime, shiftedTransients, shiftedBeats, shiftedUserAnchors, bpm, current.beatCutMode)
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
            // Gentle 20% "資訊量決定停留時間" accent (preserves v3.5 rhythm!)
            val infoDensityMult = when {
                sel.shotScale == ShotScale.CLOSE_UP && !sel.hasPeople && !isFinal -> 0.88f
                sel.shotScale == ShotScale.WIDE -> 1.10f
                else -> 1.0f
            }
            val avgNeeded = remaining / clipsLeft.toFloat()

            val baseBeats = current.pacingDensity.beatsPerCut.toFloat()
            val desired: Float
            val reason: String
            when {
                isFinal -> {
                    desired = min(remaining, max(avgNeeded * 1.45f, max(3.6f, beatLen * baseBeats * 1.35f)))
                    fastCounter = 0
                    reason = "🎬 電影結尾餘韻公式（完整定格＋加長留白收尾）"
                }
                isFiller -> {
                    // Boldly compress filler to nearest closer beat to donate time to Hero shots!
                    desired = min(remaining, max(1.10f, beatLen * max(2f, baseBeats * 0.55f) * energyPace).coerceAtMost(2.1f))
                    fastCounter++
                    reason = "壓縮過場吸近拍（省下秒數補給高光鏡）"
                }
                isHero -> {
                    val tensionTag = if (curTension >= 0.72f) "激昂高潮" else if (curTension <= 0.35f) "溫柔抒情" else "主軸高光"
                    val dynamicHeroBeats = when {
                        curTempo >= 0.65f -> baseBeats * 0.88f
                        curTension >= 0.72f -> baseBeats * 1.12f
                        curTension <= 0.35f -> baseBeats * 1.28f
                        else -> if (idx % 2 == 0) baseBeats * 1.10f else baseBeats * 0.85f
                    }
                    desired = min(remaining, max(1.30f, beatLen * dynamicHeroBeats * energyPace * infoDensityMult).coerceAtMost(6.0f))
                    fastCounter = 0
                    reason = "$tensionTag 核心鏡（精彩 ${(hScore * 100).toInt()}分 · ${current.pacingDensity.label}）"
                }
                needBreath -> {
                    desired = min(remaining, max(avgNeeded, beatLen * (baseBeats * 1.25f) * energyPace))
                    fastCounter = 0
                    reason = "呼吸空景留白（快慢節奏＋景別交替）"
                }
                else -> {
                    desired = min(remaining, max(beatLen * baseBeats * energyPace * infoDensityMult, avgNeeded * 0.88f))
                    fastCounter++
                    reason = "順敘主軸推進（Day ${sel.dayIndex} · 章節 #${sel.sceneGroupId}）"
                }
            }

            val (snappedRaw, hitDrum) = snapDurationToMusic(desired, totalTime, shiftedTransients, shiftedBeats, shiftedUserAnchors, bpm, current.beatCutMode)
            if (hitDrum) drumSnapCount++
            // Never allow normal clips below 1.05s (prevents 0.5s preview stutter!)
            val snappedLen = min(max(1.05f, remaining), max(1.05f, snappedRaw))

            // Unmistakably Distinct Transition Strategy!
            val chapterChanged = sel.sceneGroupId != prevSel.sceneGroupId
            val lightChanged = sel.lightingMood != prevSel.lightingMood
            val tempJump = abs(sel.colorTemp - prevSel.colorTemp)
            val energyJump = curEnergy - prevEnergy
            val trans = when (current.transitionStrategy) {
                TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                TransitionStrategy.CINEMATIC_DISSOLVE -> calmTrans[(idx + varSeed) % calmTrans.size]
                TransitionStrategy.ENERGY_PEAKS -> when {
                    isFinal -> "cross_dissolve"
                    energyJump >= 0.12f || (hitDrum && idx % 2 == 0) -> peakTrans[(idx + varSeed) % peakTrans.size]
                    lightChanged && (sel.lightingMood == LightingMood.NIGHT || sel.lightingMood == LightingMood.INDOOR_WARM) -> "blend_light_leak"
                    tempJump >= 0.14f -> "dip_warm"
                    chapterChanged -> calmTrans[(idx + varSeed) % calmTrans.size]
                    else -> "hard_cut"
                }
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
        val dayStr = if (uniqueDays > 1) "${uniqueDays} 天行程 · " else ""
        val anchorStr = if (shiftedUserAnchors.isNotEmpty()) " · 📍錨點 ${shiftedUserAnchors.size}處" else ""
        val burstText = if (rapidBurstCount > 0) "（含 $rapidBurstCount 組⚡咚咚咚連擊三切）" else ""
        val ratioReport = "📊 高光精華 $heroPct% · 呼吸空景 $breathPct% · 過場 $fillerPct%｜攔截 $totalIntercepted 顆重複/低價值鏡｜🥁 卡點 $drumSnapCount 處$anchorStr$burstText"
        val note = "旅剪大腦 4.0：${theme.label}｜${current.pacingDensity.label}｜${current.transitionStrategy.label}｜$dayStr${uniqueChapters} 景點（${picked.size} 鏡 / ${"%.1f".format(finalTotalTime)}s）"

        return current.copy(
            clips = picked,
            directorNote = note,
            ratioReport = ratioReport
        )
    }

    /**
     * Manual 1-click Beat-Snap alignment (now prefers User Anchors + real 3-band drum transients!).
     */
    fun snapTimelineToBeats(doc: TimelineDoc, toleranceSec: Float = 0.62f): Pair<TimelineDoc, Int> {
        val music = doc.musicPlan.musicItem ?: return doc to 0
        if (doc.clips.isEmpty()) return doc to 0

        val offset = doc.musicPlan.startOffsetSec
        val shiftedAnchors = doc.musicPlan.userAnchors.map { it - offset }.filter { it >= 0.8f }
        val rawTargets = if (music.transients.size >= 8) {
            music.transients.filter { it.strength >= 0.44f }.map { it.timeSec }
        } else {
            music.beats
        }
        val shiftedBeats = rawTargets.map { it - offset }.filter { it >= 0.3f }
        if (shiftedBeats.isEmpty() && shiftedAnchors.isEmpty()) return doc to 0

        var cursor = 0f
        var snapped = 0
        val updatedClips = doc.clips.map { clip ->
            val spd = clip.speed.coerceAtLeast(0.5f)
            val idealEnd = cursor + clip.playDurationSec
            val nearestAnchor = shiftedAnchors.minByOrNull { abs(it - idealEnd) }
            val nearestBeat = shiftedBeats.minByOrNull { abs(it - idealEnd) }
            val targetSnap = if (nearestAnchor != null && abs(nearestAnchor - idealEnd) <= max(0.95f, toleranceSec + 0.25f)) {
                nearestAnchor
            } else if (nearestBeat != null && abs(nearestBeat - idealEnd) <= toleranceSec) {
                nearestBeat
            } else null
            var newClip = clip
            if (targetSnap != null) {
                val newPlayDur = targetSnap - cursor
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
     * Targeted Self-Healing Engine: directly fixes the exact diagnosed defects from Stage 6
     * (instead of blind random retries!) so each round measurably climbs toward >= 90/100!
     */
    private fun applyTargetedSelfHealing(
        doc: TimelineDoc,
        codes: Set<String>,
        rawUsable: List<SelectClip>,
        targetSec: Float,
        current: TimelineDoc,
        learned: SelfLearnedWeights
    ): Pair<TimelineDoc, List<String>> {
        val mut = doc.clips.toMutableList()
        val actions = mutableListOf<String>()
        val usedVids = mut.map { it.videoId }.toMutableSet()

        fun defaultTrans(): String = when (current.transitionStrategy) {
            TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
            TransitionStrategy.CINEMATIC_DISSOLVE -> "cross_dissolve"
            TransitionStrategy.ENERGY_PEAKS -> "blend_light_leak"
        }

        fun toTimelineClip(sel: SelectClip, desiredLen: Float, actLabel: String, reason: String): TimelineClip {
            val (ni, no) = computePeakCenteredWindow(sel.sourceDurationSec, sel.inSec, sel.outSec, sel.peakSec, desiredLen, 1.15f)
            return TimelineClip(
                selectId = sel.id,
                videoId = sel.videoId,
                uri = sel.uri,
                displayName = sel.displayName,
                sourceDurationSec = sel.sourceDurationSec,
                inSec = ni,
                outSec = no,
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
                actLabel = actLabel,
                reason = reason,
                transitionIn = defaultTrans(),
                thumbnail = sel.thumbnail
            )
        }

        // Fix 1: Eliminate < 0.85s micro-stutters
        if ("MICRO_STUTTER" in codes) {
            var fixed = 0
            for (i in mut.indices) {
                val c = mut[i]
                if (!c.locked && c.playDurationSec < 0.88f) {
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, 1.15f * c.speed, 1.05f)
                    if (no - ni >= 0.90f) {
                        mut[i] = c.copy(inSec = ni, outSec = no)
                        fixed++
                    }
                }
            }
            if (fixed > 0) actions.add("拉長 $fixed 顆過短鏡防卡頓")
        }

        // Fix 2: Break 3 consecutive identical ShotScales (眼睛累)
        if ("TRIPLE_SAME_SCALE" in codes) {
            var swapped = 0
            for (i in 2 until mut.size) {
                if (mut[i].shotScale == mut[i - 1].shotScale && mut[i].shotScale == mut[i - 2].shotScale) {
                    val badScale = mut[i - 1].shotScale
                    val mid = mut[i - 1]
                    if (!mid.locked) {
                        val alt = rawUsable.firstOrNull { s ->
                            s.videoId !in usedVids && !s.fastPanBlur && s.shotScale != badScale && s.durationSec >= 1.3f
                        }
                        if (alt != null) {
                            usedVids.add(alt.videoId)
                            mut[i - 1] = toTimelineClip(alt, mid.playDurationSec, mid.actLabel, "🧠 自我修復：替換異景別破除視覺疲勞")
                            swapped++
                        } else if (i + 1 < mut.size && mut[i + 1].shotScale != badScale && !mut[i].locked && !mut[i + 1].locked) {
                            val tmp = mut[i]
                            mut[i] = mut[i + 1]
                            mut[i + 1] = tmp
                            swapped++
                        }
                    }
                }
            }
            if (swapped > 0) actions.add("替換 $swapped 處景別破除眼睛累")
        }

        // Fix 3: Break hypnotic equal-duration runs (想快轉)
        if ("HYPNOTIC_RUN" in codes) {
            var varied = 0
            for (i in 2 until mut.size) {
                val c0 = mut[i - 2]; val c1 = mut[i - 1]; val c2 = mut[i]
                val d0 = c0.playDurationSec; val d1 = c1.playDurationSec; val d2 = c2.playDurationSec
                if (!c0.locked && !c2.locked && (max(d0, max(d1, d2)) - min(d0, min(d1, d2))) <= 0.42f) {
                    val (ni0, no0) = computePeakCenteredWindow(c0.sourceDurationSec, c0.inSec, c0.outSec, c0.peakSec, max(1.15f, d0 - 0.55f) * c0.speed, 1.05f)
                    val (ni2, no2) = computePeakCenteredWindow(c2.sourceDurationSec, c2.inSec, c2.outSec, c2.peakSec, min(5.8f, d2 + 0.75f) * c2.speed, d2)
                    mut[i - 2] = c0.copy(inSec = ni0, outSec = no0)
                    mut[i] = c2.copy(inSec = ni2, outSec = no2)
                    varied++
                }
            }
            if (varied > 0) actions.add("拉開 $varied 組長短對比防催眠")
        }

        // Fix 4: Trim bloated non-people Close-Ups > 3.2s
        if ("BLOATED_CLOSEUP" in codes) {
            var trimmed = 0
            for (i in 0 until max(0, mut.size - 1)) {
                val c = mut[i]
                if (!c.locked && c.shotScale == ShotScale.CLOSE_UP && !c.hasPeople && c.playDurationSec > 3.2f) {
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, 2.2f * c.speed, 1.3f)
                    mut[i] = c.copy(inSec = ni, outSec = no)
                    trimmed++
                }
            }
            if (trimmed > 0) actions.add("精修 $trimmed 顆冗長特寫")
        }

        // Fix 5: Strengthen Weak Ending (< 2.8s)
        if ("WEAK_ENDING" in codes && mut.isNotEmpty()) {
            val lastIdx = mut.lastIndex
            val last = mut[lastIdx]
            if (!last.locked) {
                val wantEnd = max(3.5f, learned.endingFloorSec)
                val (ni, no) = computePeakCenteredWindow(last.sourceDurationSec, last.inSec, last.outSec, last.peakSec, wantEnd * last.speed, 2.6f)
                if ((no - ni) / last.speed >= 2.6f) {
                    mut[lastIdx] = last.copy(inSec = ni, outSec = no, reason = "🧠 自我修復：拉長尾鏡增強餘韻")
                    actions.add("拉長尾鏡至 ${"%.1f".format((no - ni) / last.speed)}s")
                } else {
                    val strongEnd = rawUsable.firstOrNull { s ->
                        s.videoId !in usedVids && !s.fastPanBlur && s.sourceDurationSec >= 4.0f
                    }
                    if (strongEnd != null) {
                        usedVids.add(strongEnd.videoId)
                        mut[lastIdx] = toTimelineClip(strongEnd, wantEnd, "第5幕 餘韻收尾", "🧠 自我修復：換上高質感長尾鏡")
                        actions.add("替換高餘韻收尾鏡")
                    }
                }
            }
        }

        // Fix 6: Theme-Specific Soul Gate Repair
        if ("THEME_MISMATCH" in codes && mut.size >= 2) {
            when (current.theme) {
                com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE -> {
                    val foodCand = rawUsable.firstOrNull { s ->
                        s.videoId !in usedVids && !s.fastPanBlur && (s.shotScale == ShotScale.CLOSE_UP || s.lightingMood == LightingMood.INDOOR_WARM)
                    }
                    if (foodCand != null) {
                        usedVids.add(foodCand.videoId)
                        mut.add(0, toTimelineClip(foodCand, 1.6f, "🍜 食慾破題", "🧠 自我修復：前3秒補上食慾特寫"))
                        actions.add("補齊美食前3秒特寫破題")
                    }
                }
                com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG -> {
                    val peopleCand = rawUsable.firstOrNull { s -> s.videoId !in usedVids && !s.fastPanBlur && (s.hasPeople || s.hasSpeech) }
                    if (peopleCand != null) {
                        usedVids.add(peopleCand.videoId)
                        mut.add((mut.size / 2).coerceIn(1, mut.lastIndex), toTimelineClip(peopleCand, 2.4f, "🥰 人物補鏡", "🧠 自我修復：插入人物打破無人空景"))
                        actions.add("插入人物鏡提升 Vlog 代入感")
                    }
                }
                else -> {
                    val altScaleCand = rawUsable.firstOrNull { s ->
                        s.videoId !in usedVids && !s.fastPanBlur && s.shotScale != mut.first().shotScale
                    }
                    if (altScaleCand != null) {
                        usedVids.add(altScaleCand.videoId)
                        mut.add(1.coerceAtMost(mut.lastIndex), toTimelineClip(altScaleCand, 2.2f, "✨ 視角補強", "🧠 自我修復：補足多景別視角"))
                        actions.add("補足題材所需景別對比")
                    }
                }
            }
        }

        // Fix 7: Filler Over Cap -> compress filler & boost Hero
        if ("FILLER_OVER_CAP" in codes) {
            var comp = 0
            for (i in 0 until max(0, mut.size - 1)) {
                val c = mut[i]
                if (!c.locked && c.reason.contains("過場") && c.playDurationSec > 1.25f) {
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, 1.15f * c.speed, 1.05f)
                    mut[i] = c.copy(inSec = ni, outSec = no)
                    comp++
                }
            }
            if (comp > 0) actions.add("壓縮 $comp 顆過場降佔比")
        }

        // Fix 8: Duration Precision Tuning (close gap to within ±6% of targetSec!)
        var curTotal = mut.sumOf { it.playDurationSec.toDouble() }.toFloat()
        if ("DURATION_SHORT" in codes || curTotal < targetSec * 0.92f) {
            var gap = targetSec - curTotal
            // 8A: First extend Hero/non-filler clips around peakSec
            for (i in mut.indices) {
                if (gap <= 0.8f) break
                val c = mut[i]
                if (!c.locked && !c.reason.contains("過場")) {
                    val add = min(gap, 1.2f)
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, (c.playDurationSec + add) * c.speed, c.rawDurationSec)
                    val gained = ((no - ni) - c.rawDurationSec) / c.speed.coerceAtLeast(0.5f)
                    if (gained >= 0.2f) {
                        mut[i] = c.copy(inSec = ni, outSec = no)
                        gap -= gained
                    }
                }
            }
            // 8B: If still short, insert distinct high-score unused clips
            if (gap > 1.5f) {
                val extras = rawUsable.filter { it.videoId !in usedVids && !it.fastPanBlur && it.durationSec >= 1.2f }
                    .sortedByDescending { it.highlightScore }
                    .distinctBy { it.videoId }
                for (sel in extras) {
                    if (gap <= 1.0f) break
                    val len = min(gap, 2.8f).coerceAtLeast(1.3f)
                    usedVids.add(sel.videoId)
                    mut.add((mut.size - 1).coerceAtLeast(1), toTimelineClip(sel, len, "✨ 自我補鏡", "🧠 自我修復：補齊成片目標時長"))
                    gap -= len
                }
            }
            actions.add("精準補齊成片時長")
        } else if ("DURATION_LONG" in codes || curTotal > targetSec * 1.08f) {
            var over = curTotal - targetSec
            for (i in mut.indices.reversed()) {
                if (over <= 0.8f) break
                if (i == 0 || i == mut.lastIndex) continue
                val c = mut[i]
                if (!c.locked && c.playDurationSec > 1.55f) {
                    val cut = min(over, c.playDurationSec - 1.25f)
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, (c.playDurationSec - cut) * c.speed, 1.15f)
                    val shaved = (c.rawDurationSec - (no - ni)) / c.speed.coerceAtLeast(0.5f)
                    if (shaved >= 0.15f) {
                        mut[i] = c.copy(inSec = ni, outSec = no)
                        over -= shaved
                    }
                }
            }
            if (over > 2.0f && mut.size > 4) {
                val dropIdx = (1 until mut.lastIndex).firstOrNull { !mut[it].locked && mut[it].reason.contains("過場") }
                    ?: (1 until mut.lastIndex).firstOrNull { !mut[it].locked }
                if (dropIdx != null) mut.removeAt(dropIdx)
            }
            actions.add("精修壓縮總長對齊目標")
        }

        var repaired = doc.copy(clips = mut)
        // Fix 9: Re-snap beats aggressively if beat sync was weak
        if ("WEAK_BEAT_SYNC" in codes) {
            val (snapped, cnt) = snapTimelineToBeats(repaired, toleranceSec = max(0.86f, learned.beatSnapTolerance))
            repaired = snapped
            if (cnt > 0) actions.add("深度重吸 $cnt 處鼓點節拍")
        }
        return repaired to actions
    }

    /**
     * 6-Stage Autonomous Editorial Review Pipeline with 90-Point Target,
     * Targeted Diagnostic Self-Healing (up to 6 rounds), and Persistent Self-Learning!
     */
    suspend fun runSixStageDirectorPipeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>,
        onStage: (ReviewStageUpdate) -> Unit
    ): TimelineDoc {
        val rawUsable = selects.filter { !it.excluded || it.mustInclude }
        if (rawUsable.isEmpty()) return current

        val learned = context?.let { AestheticMemory.getSelfLearnedWeights(it) } ?: SelfLearnedWeights()
        val targetSec = current.targetDurationSec.coerceIn(10, 300).toFloat()
        val music = current.musicPlan.musicItem
        val musicOffset = current.musicPlan.startOffsetSec
        val shiftedTransients = (music?.transients ?: emptyList())
            .filter { it.strength >= 0.44f }
            .map { it.timeSec - musicOffset }
            .filter { it >= 0.3f }
        val shiftedBeats = (music?.beats ?: emptyList()).map { it - musicOffset }.filter { it >= 0.3f }
        val shiftedAnchors = current.musicPlan.userAnchors.map { it - musicOffset }.filter { it >= 0.8f }
        val snapTargets = (shiftedAnchors + (if (shiftedTransients.size >= 8) shiftedTransients else shiftedBeats)).distinct().sorted()

        // ===== STAGE 1: 初剪排版 =====
        val learnTag = if (learned.totalSelfFixes > 0) "（已載入 ${learned.totalSelfFixes} 次歷史自我進化經驗）" else ""
        onStage(ReviewStageUpdate(1, 1, "1. 初剪排版", "多日/GPS章節分群、音樂優先排程$learnTag..."))
        kotlinx.coroutines.delay(120)
        var working = generateTimeline(context, current, selects)

        var bestDoc = working
        var bestScore = 0
        var finalRound = 1
        val maxRounds = 6
        val targetPassScore = 90
        val allFixedCodes = mutableSetOf<String>()
        var lastFixSummary = ""

        for (round in 1..maxRounds) {
            finalRound = round

            // ===== STAGE 2: 節奏轉場聽感搭配 =====
            onStage(ReviewStageUpdate(2, round, "2. 節奏轉場聽感搭配", if (lastFixSummary.isNotBlank()) "套用自我修復：$lastFixSummary" else "量化音樂快慢與情緒張力，全面對齊鼓點與轉場..."))
            kotlinx.coroutines.delay(110)
            if (snapTargets.isNotEmpty()) {
                val tol = (learned.beatSnapTolerance + (round - 1) * 0.05f).coerceAtMost(0.88f)
                val (snappedDoc, _) = snapTimelineToBeats(working, toleranceSec = tol)
                working = snappedDoc
            }
            // Match transitions strictly to user's TransitionStrategy!
            val tensionCurve = music?.tensionCurve ?: emptyList()
            val peakTrans = listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve")
            val calmTrans2 = listOf("cross_dissolve", "blend_dream_blur", "blend_luma")
            var cursor2 = 0f
            val stage2Clips = working.clips.mapIndexed { i, c ->
                val curT = if (tensionCurve.isNotEmpty()) {
                    tensionCurve[(musicOffset + cursor2).roundToInt().coerceIn(0, tensionCurve.lastIndex)]
                } else 0.5f
                cursor2 += c.playDurationSec
                if (c.locked || i == 0) c
                else when (current.transitionStrategy) {
                    TransitionStrategy.HARD_CUT_FOCUS -> c.copy(transitionIn = "hard_cut")
                    TransitionStrategy.CINEMATIC_DISSOLVE ->
                        if (c.transitionIn == "hard_cut") c.copy(transitionIn = calmTrans2[(i + round) % calmTrans2.size]) else c
                    TransitionStrategy.ENERGY_PEAKS -> when {
                        i == working.clips.lastIndex -> c.copy(transitionIn = "cross_dissolve")
                        curT >= 0.65f && c.transitionIn == "hard_cut" && i % 2 == 0 ->
                            c.copy(transitionIn = peakTrans[(i + round) % peakTrans.size])
                        else -> c
                    }
                }
            }
            working = working.copy(clips = stage2Clips)

            // ===== STAGE 3: 微調片段 =====
            onStage(ReviewStageUpdate(3, round, "3. 微調片段", "消除卡頓碎鏡、壓縮過場吸近拍並補給高光長度..."))
            kotlinx.coroutines.delay(100)
            var reclaimedSec = 0f
            val stage3Pass1 = working.clips.mapIndexed { i, c ->
                if (c.locked) return@mapIndexed c
                var inPt = c.inSec
                var outPt = c.outSec
                val dur = c.playDurationSec
                if (dur < 0.85f && c.sourceDurationSec > inPt + 0.95f) {
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, inPt, outPt, c.peakSec, 1.05f * c.speed, 0.95f)
                    inPt = ni
                    outPt = no
                } else if (c.reason.contains("過場") && dur > 1.50f && i != working.clips.lastIndex) {
                    val targetSpan = 1.30f * c.speed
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

            // ===== STAGE 4: 全面審視補充片段 =====
            onStage(ReviewStageUpdate(4, round, "4. 全面審視補充片段", "檢查總長缺口與高光景點，補充不同角度精彩畫面..."))
            kotlinx.coroutines.delay(100)
            val curTotal = working.totalPlaySec
            if (curTotal < targetSec * 0.92f) {
                val usedSelIds = working.clips.map { it.selectId }.toSet()
                val usedVidIds = working.clips.map { it.videoId }.toMutableSet()
                val shortfall = targetSec - curTotal
                val neededExtra = max(1, (shortfall / 2.6f).roundToInt()).coerceAtMost(4)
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
                                transitionIn = when (current.transitionStrategy) {
                                    TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                                    TransitionStrategy.CINEMATIC_DISSOLVE -> "cross_dissolve"
                                    TransitionStrategy.ENERGY_PEAKS -> "blend_light_leak"
                                },
                                thumbnail = sel.thumbnail
                            )
                        )
                    }
                    working = working.copy(clips = mut)
                }
            }

            // ===== STAGE 5: 精修片段 =====
            onStage(ReviewStageUpdate(5, round, "5. 精修片段", "零重複過濾、老手刮肉破催眠、膠水特寫橋接與光影精修..."))
            kotlinx.coroutines.delay(95)
            val seenVids5 = mutableSetOf<String>()
            val dedupedStage5 = working.clips.filter { c ->
                if (c.locked) {
                    seenVids5.add(c.videoId)
                    true
                } else {
                    seenVids5.add(c.videoId)
                }
            }.toMutableList()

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

            for (i in 2 until dedupedStage5.lastIndex) {
                val c0 = dedupedStage5[i - 2]
                val c1 = dedupedStage5[i - 1]
                val c2 = dedupedStage5[i]
                if (!c0.locked && !c1.locked && !c2.locked) {
                    val d0 = c0.playDurationSec
                    val d1 = c1.playDurationSec
                    val d2 = c2.playDurationSec
                    val spread = max(d0, max(d1, d2)) - min(d0, min(d1, d2))
                    if (spread <= 0.45f && d0 >= 1.85f) {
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

            // ===== STAGE 6: 90 分嚴格審片＋診斷碼產生 =====
            val clips = working.clips
            val microStutterCnt = clips.count { it.playDurationSec < 0.85f }
            val antiStutterPts = (20 - microStutterCnt * 8).coerceIn(0, 20)

            var alignedCuts = 0
            var curT6 = 0f
            clips.forEach { c ->
                curT6 += c.playDurationSec
                if (snapTargets.any { abs(it - curT6) <= 0.40f }) alignedCuts++
            }
            val beatPts = if (snapTargets.isEmpty()) 24 else ((alignedCuts.toFloat() / max(1, clips.size)) * 25f).roundToInt().coerceIn(8, 25)

            val durErrRatio = abs(working.totalPlaySec - targetSec) / max(1f, targetSec)
            val durPts = when {
                durErrRatio <= 0.08f -> 20
                durErrRatio <= 0.14f -> 16
                durErrRatio <= 0.22f -> 11
                else -> 6
            }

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
            val bloatedCloseUps = clips.dropLast(1).count { it.shotScale == ShotScale.CLOSE_UP && !it.hasPeople && it.playDurationSec > 3.2f }
            val weakEnding = clips.lastOrNull()?.let { it.playDurationSec < 2.5f } ?: true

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
            val fillerOver = fillerRatio > current.theme.fillerCapPct + 0.03f
            val ratioPts = (if (!fillerOver) 20 else 12) - (if (weakEnding) 4 else 0)
            val varietyPts = (15 - tripleSameScale * 3 - hypnoticRuns * 2 - bloatedCloseUps * 2 - themePenalty).coerceIn(2, 15)

            val totalScore = (antiStutterPts + beatPts + durPts + ratioPts + varietyPts).coerceIn(0, 100)
            if (totalScore >= bestScore) {
                bestScore = totalScore
                bestDoc = working
            }

            // Emit exact Diagnostic Codes for Targeted Self-Healing!
            val diagCodes = mutableSetOf<String>()
            val critiques = mutableListOf<String>()
            if (microStutterCnt > 0) { diagCodes.add("MICRO_STUTTER"); critiques.add("有 $microStutterCnt 顆過短鏡") }
            if (working.totalPlaySec < targetSec * 0.92f) { diagCodes.add("DURATION_SHORT"); critiques.add("總長偏短 ${(durErrRatio * 100).roundToInt()}%") }
            if (working.totalPlaySec > targetSec * 1.08f) { diagCodes.add("DURATION_LONG"); critiques.add("總長偏長 ${(durErrRatio * 100).roundToInt()}%") }
            if (beatPts < 22 && snapTargets.isNotEmpty()) { diagCodes.add("WEAK_BEAT_SYNC"); critiques.add("節拍貼合度($beatPts/25)") }
            if (tripleSameScale > 0) { diagCodes.add("TRIPLE_SAME_SCALE"); critiques.add("眼睛累($tripleSameScale 處同景別)") }
            if (hypnoticRuns > 0) { diagCodes.add("HYPNOTIC_RUN"); critiques.add("等距催眠($hypnoticRuns 處)") }
            if (bloatedCloseUps > 0) { diagCodes.add("BLOATED_CLOSEUP"); critiques.add("特寫偏拖($bloatedCloseUps 顆)") }
            if (weakEnding) { diagCodes.add("WEAK_ENDING"); critiques.add("尾鏡偏短") }
            if (fillerOver) { diagCodes.add("FILLER_OVER_CAP"); critiques.add("過場佔比過高") }
            if (themeCritique != null) { diagCodes.add("THEME_MISMATCH"); critiques.add(themeCritique) }

            val passed = totalScore >= targetPassScore || round == maxRounds
            if (passed) {
                val passTag = if (totalScore >= targetPassScore) "🏆 達成 90+ 頂級標準" else "已交付 6 輪最佳成片"
                onStage(
                    ReviewStageUpdate(
                        stage = 6,
                        round = round,
                        title = "6.1 審片過關（$totalScore / 100 分）",
                        detail = "$passTag！第 $round 輪通過" + if (allFixedCodes.isNotEmpty()) "（累計自我修復 ${allFixedCodes.size} 項瑕疵並寫入記憶）" else "",
                        score = totalScore,
                        loopedBack = false
                    )
                )
                break
            } else {
                // TARGETED SELF-HEALING: directly repair every diagnosed issue before looping back to Stage 2!
                val (healedDoc, fixActions) = applyTargetedSelfHealing(working, diagCodes, rawUsable, targetSec, current, learned)
                working = healedDoc
                allFixedCodes.addAll(diagCodes)
                lastFixSummary = fixActions.joinToString("、").ifBlank { "微調節奏與景別對比" }

                val reasonStr = critiques.joinToString("、").ifBlank { "距離 90 分尚可再精進" }
                onStage(
                    ReviewStageUpdate(
                        stage = 6,
                        round = round,
                        title = "6.2 未達 90 分（$totalScore 分）→ 自我修復重審",
                        detail = "診斷：$reasonStr｜🔧 已修復：$lastFixSummary → 進第 ${round + 1}/$maxRounds 輪",
                        score = totalScore,
                        loopedBack = true
                    )
                )
                kotlinx.coroutines.delay(220)
            }
        }

        // Persist Self-Learning Lessons into AestheticMemory so future generations get smarter on Round 1!
        if (context != null) {
            AestheticMemory.recordSelfReviewLearning(context, allFixedCodes, bestScore)
        }

        val learnSuffix = if (allFixedCodes.isNotEmpty()) " · 自我修復${allFixedCodes.size}項" else ""
        val finalReport = if (bestDoc.ratioReport.isNotBlank()) {
            "🧠 90分自我進化審片 $bestScore/100分（第${finalRound}輪$learnSuffix）｜${bestDoc.ratioReport}"
        } else {
            "🧠 90分自我進化審片 $bestScore/100分（第${finalRound}輪$learnSuffix）"
        }
        return bestDoc.copy(
            reviewScore = bestScore,
            reviewRounds = finalRound,
            ratioReport = finalReport
        )
    }
}
