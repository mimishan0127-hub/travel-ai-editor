package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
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

    private fun inferSubject(s: SelectClip): SubjectType {
        if (s.subjectType != SubjectType.AMBIENT_BROLL) return s.subjectType
        return when {
            s.fastPanBlur || (s.emptyGround && s.centerPop < 0.28f && !s.hasPeople) -> SubjectType.NO_SUBJECT_DEFECT
            s.hasPeople || s.hasSpeech -> SubjectType.PEOPLE_INTERACTION
            (s.lightingMood == LightingMood.INDOOR_WARM || s.colorTemp >= 0.14f) && s.shotScale != ShotScale.WIDE -> SubjectType.FOOD_SHOP
            s.shotScale == ShotScale.WIDE && s.colorTemp <= 0.08f && !s.emptyGround -> SubjectType.NATURE_SCENERY
            s.centerPop >= 0.42f && !s.emptyGround -> SubjectType.ARCHITECTURE_LANDMARK
            else -> SubjectType.AMBIENT_BROLL
        }
    }

    private fun isThemeSubjectMatch(theme: com.travelaieditor.nativeapp.model.ContentTheme, subj: SubjectType): Boolean = when (theme) {
        com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG ->
            subj == SubjectType.PEOPLE_INTERACTION || subj == SubjectType.NATURE_SCENERY || subj == SubjectType.NATURE_WATER ||
                subj == SubjectType.ARCHITECTURE_LANDMARK || subj == SubjectType.TRANSPORT_RIDE || subj == SubjectType.ANIMAL_PET ||
                subj == SubjectType.ACTIVITY_EVENT || subj == SubjectType.HOTEL_STAY || subj == SubjectType.CRAFT_SOUVENIR
        com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE ->
            subj == SubjectType.FOOD_SHOP || subj == SubjectType.SHOP_CAFE || subj == SubjectType.PEOPLE_INTERACTION ||
                subj == SubjectType.CRAFT_SOUVENIR
        com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE ->
            subj == SubjectType.ARCHITECTURE_LANDMARK || subj == SubjectType.NATURE_SCENERY || subj == SubjectType.NATURE_WATER ||
                subj == SubjectType.TRANSPORT_RIDE || subj == SubjectType.ANIMAL_PET || subj == SubjectType.ACTIVITY_EVENT ||
                subj == SubjectType.HOTEL_STAY || subj == SubjectType.CRAFT_SOUVENIR
        com.travelaieditor.nativeapp.model.ContentTheme.EVENT_RECORD ->
            subj == SubjectType.PEOPLE_INTERACTION || subj == SubjectType.ACTIVITY_EVENT || subj == SubjectType.ARCHITECTURE_LANDMARK ||
                subj == SubjectType.CRAFT_SOUVENIR
        com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT ->
            subj == SubjectType.PEOPLE_INTERACTION || subj == SubjectType.NATURE_SCENERY || subj == SubjectType.NATURE_WATER ||
                subj == SubjectType.FOOD_SHOP || subj == SubjectType.SHOP_CAFE || subj == SubjectType.ANIMAL_PET ||
                subj == SubjectType.ACTIVITY_EVENT || subj == SubjectType.HOTEL_STAY
    }

    private fun chronoComparator(): Comparator<SelectClip> =
        compareBy<SelectClip> { if (it.capturedAtMs > 0L) 0 else 1 }
            .thenBy { it.capturedAtMs }
            .thenBy { it.displayName.lowercase(Locale.US) }
            .thenBy { it.inSec }

    private fun eyeTraceDistance(a: SelectClip, b: SelectClip): Float =
        hypot(a.focusX - b.focusX, a.focusY - b.focusY)

    /** v8.1 Semantic Distance: uses Cosine Distance (1 - cosSim) for 64D L2-normalized neural vectors, L1 for legacy 32D grids. */
    private fun semanticDistance(a: List<Float>, b: List<Float>): Float {
        if (a.isEmpty() || b.isEmpty()) return 1f
        val n = min(a.size, b.size)
        if (n >= 48) {
            var dot = 0f; var na = 0f; var nb = 0f
            for (i in 0 until n) {
                dot += a[i] * b[i]
                na += a[i] * a[i]
                nb += b[i] * b[i]
            }
            val denom = kotlin.math.sqrt((na * nb).coerceAtLeast(1e-6f))
            return (1f - (dot / denom).coerceIn(-1f, 1f)).coerceIn(0f, 1f)
        }
        return colorL1Distance(a, b)
    }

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
        minSpan: Float,
        stableIn: Float = 0f,
        stableOut: Float = sourceDur,
        coreStart: Float = 0f,
        coreEnd: Float = 0f
    ): Pair<Float, Float> {
        val baseHead = if (sourceDur >= 5.0f) 0.55f else 0.10f
        val baseTail = if (sourceDur >= 5.0f) (sourceDur - 0.55f) else sourceDur
        val safeHead = if (stableOut - stableIn >= minSpan) max(baseHead, stableIn) else baseHead
        val safeTail = if (stableOut - stableIn >= minSpan) min(baseTail, stableOut.coerceAtLeast(safeHead + minSpan)) else baseTail
        val maxAvail = (safeTail - safeHead).coerceAtLeast(minSpan)
        val hasCore = coreEnd > coreStart + 0.2f && coreEnd <= sourceDur
        val effectiveMin = if (hasCore) max(minSpan, (coreEnd - coreStart).coerceAtMost(maxAvail)) else minSpan
        val span = desiredSpan.coerceIn(effectiveMin, min(6.8f, maxAvail))

        val origSpan = (origOut - origIn).coerceAtLeast(0.5f)
        val relPeak = ((peakSec - origIn) / origSpan).coerceIn(0.22f, 0.78f)
        val clampedPeak = peakSec.coerceIn(safeHead + 0.25f, max(safeHead + 0.25f, safeTail - 0.25f))

        var inPt = clampedPeak - span * relPeak
        var outPt = inPt + span
        // v6.0 Strict Golden Core Protection: NEVER trim inside [coreStart, coreEnd]!
        if (hasCore) {
            if (inPt > coreStart) {
                inPt = max(safeHead, coreStart)
                outPt = min(safeTail, inPt + span)
            }
            if (outPt < coreEnd) {
                outPt = min(safeTail, coreEnd)
                inPt = max(safeHead, outPt - span)
            }
        }
        if (inPt < safeHead) {
            inPt = safeHead
            outPt = min(safeTail, inPt + span)
        }
        if (outPt > safeTail) {
            outPt = safeTail
            inPt = max(safeHead, outPt - span)
        }
        val finalOut = max(inPt + effectiveMin, outPt).coerceAtMost(sourceDur)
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
                val sameColor = prev.colorSig.isNotEmpty() && item.colorSig.isNotEmpty() &&
                    colorL1Distance(prev.colorSig, item.colorSig) <= simCutoff
                val sameSemantic = prev.semanticSig.isNotEmpty() && item.semanticSig.isNotEmpty() &&
                    semanticDistance(prev.semanticSig, item.semanticSig) <= 0.16f
                (prev.shotScale == item.shotScale || (prev.hasPeople && item.hasPeople)) && (sameColor || sameSemantic)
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
        mode: BeatCutMode,
        learnedBeatTol: Float = 0.68f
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
            val tolerance = if (mode == BeatCutMode.RAPID_BURST) max(0.62f, learnedBeatTol * 0.92f) else max(0.72f, learnedBeatTol)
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
            if (nearest != null && abs(nearest - targetEnd) <= learnedBeatTol) {
                val len = ((max(0.90f, nearest - curTime)) * 100f).roundToInt() / 100f
                return len to true
            }
        }
        val twoBeats = beatLen * 2f
        val snapped = max(twoBeats, (desiredSec / twoBeats).roundToInt() * twoBeats)
        return (((snapped * 100f).roundToInt() / 100f) to false)
    }

    private data class ChainedMusicCues(
        val beats: List<Float>,
        val transients: List<Float>,
        val downbeats: List<Float>,
        val phrases: List<Float>,
        val stutters: List<Float>,
        val dynamics: List<Float>,
        val tensionCurve: List<Float>,
        val energyCurve: List<Float>,
        val tempoDensityCurve: List<Float>
    )

    private fun buildChainedMusicCues(
        doc: TimelineDoc,
        musicList: List<com.travelaieditor.nativeapp.model.MusicItem>,
        targetSec: Float
    ): ChainedMusicCues {
        val primary = doc.musicPlan.musicItem
        val segs = doc.musicPlan.segments
        if (segs.isEmpty()) {
            val off = doc.musicPlan.startOffsetSec
            return ChainedMusicCues(
                beats = (primary?.beats ?: emptyList()).map { it - off }.filter { it >= 0.3f },
                transients = (primary?.transients ?: emptyList()).filter { it.strength >= 0.44f }.map { it.timeSec - off }.filter { it >= 0.3f },
                downbeats = (primary?.strongDownbeats ?: emptyList()).map { it - off }.filter { it >= 0.8f },
                phrases = (primary?.phrasePoints ?: emptyList()).map { it - off }.filter { it >= 1.0f },
                stutters = (primary?.pauseStutterPoints ?: emptyList()).map { it - off }.filter { it in 1.5f..(targetSec - 1.5f) },
                dynamics = (primary?.dynamicShiftPoints ?: emptyList()).map { it - off }.filter { it in 1.5f..(targetSec - 1.5f) },
                tensionCurve = (primary?.tensionCurve ?: emptyList()).drop(off.toInt().coerceAtLeast(0)),
                energyCurve = (primary?.energyCurve ?: emptyList()).drop(off.toInt().coerceAtLeast(0)),
                tempoDensityCurve = (primary?.tempoDensityCurve ?: emptyList()).drop(off.toInt().coerceAtLeast(0))
            )
        }
        val beats = mutableListOf<Float>()
        val transients = mutableListOf<Float>()
        val downbeats = mutableListOf<Float>()
        val phrases = mutableListOf<Float>()
        val stutters = mutableListOf<Float>()
        val dynamics = mutableListOf<Float>()
        val tension = mutableListOf<Float>()
        val energy = mutableListOf<Float>()
        val tempoD = mutableListOf<Float>()
        var cursor = 0f
        for (seg in segs) {
            val item = musicList.firstOrNull { it.id == seg.musicId }
                ?: primary?.takeIf { it.id == seg.musicId }
                ?: primary
            val sStart = seg.startSec
            val sEnd = seg.endSec
            val span = seg.playDurationSec
            if (item != null) {
                item.beats.filter { it in sStart..sEnd }.forEach { beats.add(cursor + (it - sStart)) }
                item.transients.filter { it.strength >= 0.44f && it.timeSec in sStart..sEnd }.forEach { transients.add(cursor + (it.timeSec - sStart)) }
                item.strongDownbeats.filter { it in sStart..sEnd }.forEach { downbeats.add(cursor + (it - sStart)) }
                item.phrasePoints.filter { it in sStart..sEnd }.forEach { phrases.add(cursor + (it - sStart)) }
                item.pauseStutterPoints.filter { it in sStart..sEnd }.forEach {
                    val t = cursor + (it - sStart)
                    if (t in 1.5f..(targetSec - 1.5f)) stutters.add(t)
                }
                item.dynamicShiftPoints.filter { it in sStart..sEnd }.forEach {
                    val t = cursor + (it - sStart)
                    if (t in 1.5f..(targetSec - 1.5f)) dynamics.add(t)
                }
                val i0 = sStart.toInt().coerceAtLeast(0)
                val i1 = sEnd.toInt().coerceAtLeast(i0 + 1)
                for (sec in i0 until i1) {
                    tension.add(item.tensionCurve.getOrElse(sec) { 0.5f })
                    energy.add(item.energyCurve.getOrElse(sec) { 0.5f })
                    tempoD.add(item.tempoDensityCurve.getOrElse(sec) { 0.5f })
                }
            }
            cursor += span
        }
        return ChainedMusicCues(beats, transients, downbeats, phrases, stutters, dynamics, tension, energy, tempoD)
    }

    fun generateTimeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>,
        musicList: List<com.travelaieditor.nativeapp.model.MusicItem> = emptyList()
    ): TimelineDoc {
        val rawUsable = selects.filter { !it.excluded || it.mustInclude }
        if (rawUsable.isEmpty()) return current

        val targetSec = current.targetDurationSec.coerceIn(10, 1200).toFloat()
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
            BeatCutMode.SMOOTH -> 1.28f
            BeatCutMode.DRUM_HITS -> 0.98f
            BeatCutMode.DYNAMIC_STUTTER -> 0.92f
            BeatCutMode.RAPID_BURST -> 0.72f
        }
        val learned1 = context?.let { AestheticMemory.getSelfLearnedWeights(it) } ?: SelfLearnedWeights()
        val combinedLenBias = (learned1.durationScaleCorrection * learned1.userTrimLengthBias).coerceIn(0.82f, 1.25f)
        // v8.1 High-BPM Half-Time Breathing Guard: on fast >=132 BPM songs (e.g. 150 BPM),
        // 4 beats is only 1.6s! Double the beat grouping for slow/balanced densities so 60s picks 18-24 hero clips!
        val highBpmFactor = when {
            bpm >= 132f && current.pacingDensity in setOf(PacingDensity.ULTRA_SLOW, PacingDensity.RELAXED, PacingDensity.BALANCED) -> 1.85f
            bpm >= 132f && current.pacingDensity == PacingDensity.DYNAMIC -> 1.35f
            else -> 1.0f
        }
        val effectiveAvgClipSec = if (music != null) {
            (beatLen * current.pacingDensity.beatsPerCut * highBpmFactor * beatDensityFactor * combinedLenBias).coerceIn(1.35f, 6.2f)
        } else {
            (current.theme.avgClipSec * current.pacingDensity.multiplier * beatDensityFactor * combinedLenBias).coerceIn(1.35f, 5.5f)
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
            // Pass B: if target duration needs more clips than unique videos (e.g. 2m-5m films!),
            // smartly unlock distinct 2nd/3rd highlight slices from longer videos (>=4.5s apart)!
            if (visualDeduped.size + added.size < estNeeded) {
                val combinedSoFar = (visualDeduped + added).toMutableList()
                val secondarySlices = dayScoped
                    .filter { cand ->
                        cand.id !in usedSelIds && !cand.fastPanBlur && inferSubject(cand) != SubjectType.NO_SUBJECT_DEFECT &&
                            combinedSoFar.filter { it.videoId == cand.videoId }.all { existing ->
                                abs(existing.inSec - cand.inSec) >= 4.5f
                            }
                    }
                    .sortedByDescending { it.highlightScore + if (isThemeSubjectMatch(current.theme, inferSubject(it))) 0.18f else 0f }
                for (cand in secondarySlices) {
                    if (visualDeduped.size + added.size >= estNeeded) break
                    if (combinedSoFar.filter { it.videoId == cand.videoId }.all { abs(it.inSec - cand.inSec) >= 4.5f }) {
                        added.add(cand)
                        combinedSoFar.add(cand)
                        usedSelIds.add(cand.id)
                    }
                }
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

        val chainedCues = buildChainedMusicCues(current, musicList, targetSec)
        val shiftedBeats = chainedCues.beats
        val shiftedTransients = chainedCues.transients
        val shiftedRapidBursts = (music?.rapidBursts ?: emptyList())
            .mapNotNull { zone ->
                val hits = zone.hits.map { it - musicOffset }.filter { it >= 1.5f && it <= targetSec - 2.0f }
                if (hits.size >= 3) hits else null
            }
        val shiftedDropSec = music?.let { it.dropSec - musicOffset }?.takeIf { it in 4.0f..(targetSec - 4.0f) }
        val energyCurve = chainedCues.energyCurve
        val tempoDensityCurve = chainedCues.tempoDensityCurve
        val tensionCurve = chainedCues.tensionCurve

        fun musicEnergyAt(tSec: Float): Float {
            if (energyCurve.isEmpty()) return 0.5f
            val idx = tSec.roundToInt().coerceIn(0, energyCurve.lastIndex)
            return energyCurve[idx]
        }

        fun musicTempoDensityAt(tSec: Float): Float {
            if (tempoDensityCurve.isEmpty()) return 0.5f
            val idx = tSec.roundToInt().coerceIn(0, tempoDensityCurve.lastIndex)
            return tempoDensityCurve[idx]
        }

        fun musicTensionAt(tSec: Float): Float {
            if (tensionCurve.isEmpty()) return musicEnergyAt(tSec)
            val idx = tSec.roundToInt().coerceIn(0, tensionCurve.lastIndex)
            return tensionCurve[idx]
        }

        // Dual-Axis Director Bias (STRONG real impact!) + Personal Subject Taste DNA!
        val peopleBias = current.peopleFocusBias.coerceIn(0f, 1f)
        fun prefScore(s: SelectClip): Float {
            var v = s.highlightScore
            val subj0 = inferSubject(s)
            v += context?.let {
                AestheticMemory.getTagBoost(it, s.colorTag) +
                    AestheticMemory.getSubjectBoost(it, subj0, current.theme)
            } ?: 0f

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

            // Protagonist / Supporting / Passerby Cross-Project Role Weighting!
            when (s.personRole) {
                com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST -> v += 0.34f
                com.travelaieditor.nativeapp.model.PersonRole.SUPPORTING -> v += 0.14f
                com.travelaieditor.nativeapp.model.PersonRole.PASSERBY -> v -= 0.18f
                com.travelaieditor.nativeapp.model.PersonRole.NONE -> {}
            }

            // Strict 10-Class Theme-to-Subject Affinity Matrix!
            val subj = inferSubject(s)
            if (subj == SubjectType.NO_SUBJECT_DEFECT) {
                v -= 0.60f
            } else {
                when (current.theme) {
                    com.travelaieditor.nativeapp.model.ContentTheme.TRAVEL_VLOG -> {
                        when (subj) {
                            SubjectType.PEOPLE_INTERACTION -> v += 0.30f
                            SubjectType.NATURE_SCENERY, SubjectType.NATURE_WATER -> v += 0.26f
                            SubjectType.ACTIVITY_EVENT -> v += 0.26f
                            SubjectType.HOTEL_STAY, SubjectType.CRAFT_SOUVENIR -> v += 0.22f
                            SubjectType.ARCHITECTURE_LANDMARK, SubjectType.TRANSPORT_RIDE -> v += 0.20f
                            SubjectType.ANIMAL_PET -> v += 0.22f
                            SubjectType.SHOP_CAFE -> v += 0.14f
                            SubjectType.OTHER_DETAIL -> v += 0.10f
                            SubjectType.AMBIENT_BROLL -> v += 0.06f
                            else -> {}
                        }
                        if (s.endsWithSettle) v += 0.08f
                    }
                    com.travelaieditor.nativeapp.model.ContentTheme.FOOD_EXPLORE -> {
                        when (subj) {
                            SubjectType.FOOD_SHOP -> v += 0.50f
                            SubjectType.SHOP_CAFE -> v += 0.38f
                            SubjectType.CRAFT_SOUVENIR -> v += 0.18f
                            SubjectType.PEOPLE_INTERACTION -> v += 0.14f
                            SubjectType.NATURE_SCENERY, SubjectType.NATURE_WATER -> v -= 0.22f
                            SubjectType.AMBIENT_BROLL -> v -= 0.18f
                            else -> {}
                        }
                        if (s.shotScale == ShotScale.CLOSE_UP) v += 0.16f
                        if (s.lightingMood == LightingMood.INDOOR_WARM) v += 0.12f
                    }
                    com.travelaieditor.nativeapp.model.ContentTheme.ATTRACTION_GUIDE -> {
                        when (subj) {
                            SubjectType.ARCHITECTURE_LANDMARK -> v += 0.46f
                            SubjectType.NATURE_SCENERY, SubjectType.NATURE_WATER -> v += 0.38f
                            SubjectType.ACTIVITY_EVENT, SubjectType.HOTEL_STAY -> v += 0.30f
                            SubjectType.TRANSPORT_RIDE, SubjectType.ANIMAL_PET, SubjectType.CRAFT_SOUVENIR -> v += 0.26f
                            SubjectType.FOOD_SHOP -> v -= 0.18f
                            SubjectType.AMBIENT_BROLL -> v -= 0.10f
                            else -> {}
                        }
                        if (s.shotScale == ShotScale.WIDE || s.colorTag == ColorTag.BLUE) v += 0.14f
                    }
                    com.travelaieditor.nativeapp.model.ContentTheme.EVENT_RECORD -> {
                        when (subj) {
                            SubjectType.ACTIVITY_EVENT -> v += 0.50f
                            SubjectType.PEOPLE_INTERACTION -> v += 0.46f
                            SubjectType.CRAFT_SOUVENIR -> v += 0.20f
                            SubjectType.ARCHITECTURE_LANDMARK -> v += 0.16f
                            SubjectType.AMBIENT_BROLL -> v -= 0.26f
                            else -> {}
                        }
                        if (s.motionScore >= 0.45f) v += 0.20f
                    }
                    com.travelaieditor.nativeapp.model.ContentTheme.FRIENDS_HANGOUT -> {
                        when (subj) {
                            SubjectType.PEOPLE_INTERACTION -> v += 0.48f
                            SubjectType.ACTIVITY_EVENT, SubjectType.HOTEL_STAY -> v += 0.32f
                            SubjectType.NATURE_SCENERY, SubjectType.NATURE_WATER, SubjectType.ANIMAL_PET -> v += 0.28f
                            SubjectType.FOOD_SHOP, SubjectType.SHOP_CAFE, SubjectType.CRAFT_SOUVENIR -> v += 0.18f
                            SubjectType.AMBIENT_BROLL -> v -= 0.22f
                            else -> {}
                        }
                    }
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

            // Photographic Aesthetic + Pose Action + Sign OCR + Environmental Audio Boosts!
            v += (s.aestheticScore - 0.60f) * 0.25f
            if (s.hasActionPose) v += 0.12f
            if (s.detectedSignText.isNotBlank()) v += 0.12f
            if (s.audioSceneTag == "laughter") v += 0.10f
            if (s.audioSceneTag == "nature") v += 0.05f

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
                    val strong = ch0.filter { !it.emptyGround && !it.visualClutter && inferSubject(it) != SubjectType.NO_SUBJECT_DEFECT }
                    // Prefer OCR establishing sign or Protagonist smile to open chapter 1!
                    (strong.ifEmpty { ch0 }).maxByOrNull {
                        prefScore(it) + it.centerPop * 0.25f +
                            (if (it.detectedSignText.isNotBlank()) 0.28f else 0f) +
                            (if (it.personRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST) 0.22f else 0f)
                    } ?: ch0.first()
                } else {
                    pickFromChapter(ch0, theme.openingRoll, false, musicEnergyAt(0f), null)
                }
                bodyChapters = chapters.drop(1)
            }
            HookStyle.VISUAL -> {
                // True Flash-Forward Climax Hook: lock onto 2nd-half PROTAGONIST + Action Pose / Laughter / Top Aesthetic!
                val lateChapters = if (chapters.size >= 3) chapters.drop(chapters.size / 2) else chapters
                val tops = lateChapters.map { pickFromChapter(it, "A", true, 0.85f, null) }
                hookClip = tops.maxByOrNull {
                    prefScore(it) +
                        (if (it.personRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST) 0.35f else 0f) +
                        (if (it.hasActionPose || it.audioSceneTag == "laughter") 0.25f else 0f) +
                        it.aestheticScore * 0.25f
                } ?: tops.first()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            HookStyle.MONTAGE_TEASER -> {
                // True 3-Shot Cross-Trip Netflix-Style Teaser: force 3 DISTINCT SubjectTypes (e.g. Scenery -> Food -> Protagonist!)
                val tops = chapters.mapIndexed { idx, ch -> idx to pickFromChapter(ch, "A", false, 0.85f, null) }
                    .sortedByDescending { prefScore(it.second) + it.second.aestheticScore * 0.2f }
                val distinctSubjPicks = mutableListOf<Pair<Int, SelectClip>>()
                val usedSubjs = mutableSetOf<SubjectType>()
                for (pair in tops) {
                    if (distinctSubjPicks.size >= 3) break
                    val st = inferSubject(pair.second)
                    if (st !in usedSubjs && st != SubjectType.NO_SUBJECT_DEFECT) {
                        distinctSubjPicks.add(pair)
                        usedSubjs.add(st)
                    }
                }
                if (distinctSubjPicks.size < min(3, tops.size)) {
                    for (pair in tops) {
                        if (distinctSubjPicks.size >= min(3, tops.size)) break
                        if (distinctSubjPicks.none { it.second.videoId == pair.second.videoId }) {
                            distinctSubjPicks.add(pair)
                        }
                    }
                }
                val picks = distinctSubjPicks.sortedBy { it.first }.map { it.second }
                hookClip = picks.first()
                if (picks.size > 1) teaserClips.addAll(picks.drop(1))
                val teaserVids = picks.map { it.videoId }.toSet()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId in teaserVids } }.ifEmpty { chapters.drop(1) }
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

        // ===== DUAL-AXIS SLIDERS 100% CONTINUOUS SELECTION ENGINE (v8.2 Full-Library Pool!) =====
        // 1. peopleFocusBias (0% Scenery <-> 100% People): draws from FULL `dayScoped` library so 0%..100% truly works!
        val targetBodyCount = (estNeeded - 1).coerceAtLeast(3)
        run {
            val fullPool = dayScoped.filter {
                it.videoId != hookClip.videoId && !it.fastPanBlur && !it.excluded &&
                    inferSubject(it) != SubjectType.NO_SUBJECT_DEFECT
            }
            val peopleCands = fullPool.filter {
                it.personRole == com.travelaieditor.nativeapp.model.PersonRole.PROTAGONIST ||
                    it.personRole == com.travelaieditor.nativeapp.model.PersonRole.SUPPORTING ||
                    (it.hasPeople && it.personRole != com.travelaieditor.nativeapp.model.PersonRole.PASSERBY)
            }.distinctBy { it.videoId }.sortedByDescending { prefScore(it) }
            // Any shot without protagonist/supporting face (pure scenery, landmark, food, craft, ambient, or distant passerby)
            val sceneryCands = fullPool.filter {
                !it.hasPeople || it.personRole == com.travelaieditor.nativeapp.model.PersonRole.PASSERBY ||
                    it.personRole == com.travelaieditor.nativeapp.model.PersonRole.NONE
            }.distinctBy { it.videoId }.sortedByDescending { prefScore(it) }

            val wantPeopleCnt = (targetBodyCount * peopleBias).roundToInt().coerceIn(0, targetBodyCount)
            val wantSceneryCnt = (targetBodyCount - wantPeopleCnt).coerceAtLeast(0)
            val pickedPeople = peopleCands.take(wantPeopleCnt)
            val usedV = (listOf(hookClip) + pickedPeople).map { it.videoId }.toMutableSet()
            val pickedScenery = sceneryCands.filter { it.videoId !in usedV }.take(wantSceneryCnt)
            usedV.addAll(pickedScenery.map { it.videoId })
            val remainder = bodyPicks.filter { it.videoId !in usedV }
            val combined = (pickedPeople + pickedScenery + remainder).distinctBy { it.videoId }.take(targetBodyCount).toMutableList()
            if (combined.size >= 3) {
                combined.sortWith(chronoComparator())
                // v8.2 Consecutive Selfie Streak Breaker (runs whenever peopleBias < 80%!)
                if (peopleBias < 0.80f) {
                    for (i in 2 until combined.size) {
                        if (combined[i].hasPeople && combined[i - 1].hasPeople && combined[i - 2].hasPeople) {
                            val swapIdx = (i + 1 until combined.size).firstOrNull { !combined[it].hasPeople }
                                ?: (0 until i - 2).lastOrNull { !combined[it].hasPeople }
                            if (swapIdx != null) {
                                val tmp = combined[i]
                                combined[i] = combined[swapIdx]
                                combined[swapIdx] = tmp
                            }
                        }
                    }
                }
                // v8.2 Day/Night Sandwich Guard: relocate ANY isolated NIGHT clip sandwiched between non-night shots (day/indoor)!
                for (i in 1 until combined.size - 1) {
                    if (combined[i].lightingMood == LightingMood.NIGHT &&
                        combined[i - 1].lightingMood != LightingMood.NIGHT &&
                        combined[i + 1].lightingMood != LightingMood.NIGHT
                    ) {
                        val nightClip = combined.removeAt(i)
                        combined.add(nightClip)
                        break
                    }
                }
                // v8.2 Cinematic Closing Shot Guard: prefer wide/landmark/twilight over cropped moving selfie at the very end!
                val lastClip = combined.last()
                if (lastClip.hasPeople && lastClip.shotScale == ShotScale.CLOSE_UP && combined.size >= 5 && peopleBias < 0.85f) {
                    val tailStart = (combined.size * 0.60f).toInt().coerceAtLeast(1)
                    val betterCloser = (tailStart until combined.size - 1)
                        .filter { !combined[it].hasPeople && (combined[it].shotScale == ShotScale.WIDE || combined[it].endsWithSettle) }
                        .maxByOrNull { combined[it].aestheticScore + combined[it].highlightScore }
                    if (betterCloser != null) {
                        val tmp = combined[combined.lastIndex]
                        combined[combined.lastIndex] = combined[betterCloser]
                        combined[betterCloser] = tmp
                    }
                }
                bodyPicks = combined
            }
        }

        // 2. highlightOrderBias (0% Strict Even Chronological <-> 35-69% Chrono Highlight Concentration <-> 70-100% Rising Climax Arc)
        val hBias = current.highlightOrderBias.coerceIn(0f, 1f)
        if (bodyPicks.size > targetBodyCount + 1) {
            if (hBias >= 0.35f) {
                val finalStop = bodyPicks.last()
                val topPicked = bodyPicks.dropLast(1)
                    .sortedByDescending { (if (it.mustInclude) 5f else 0f) + prefScore(it) }
                    .take((targetBodyCount - 1).coerceAtLeast(2))
                bodyPicks = if (hBias >= 0.70f) {
                    val rising = topPicked.sortedBy { prefScore(it) }
                    (rising + finalStop).toMutableList()
                } else {
                    (topPicked + finalStop).sortedWith(chronoComparator()).toMutableList()
                }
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
            val usedIds = (listOf(hookClip) + bodyPicks).map { it.id }.toMutableSet()
            val usedVids = (listOf(hookClip) + bodyPicks).map { it.videoId }.toMutableSet()
            val chapterCounts = bodyPicks.groupingBy { it.sceneGroupId }.eachCount().toMutableMap()
            // Continuous effect even when chapters < targetBodyCount: low hBias spreads evenly across stops; 35%+ concentrates on high-score stops!
            val maxPerStop = if (chapterIds.size >= 3 && hBias < 0.35f) max(2, (targetBodyCount * 0.32f).roundToInt())
            else if (chapterIds.size >= 3 && hBias < 0.70f) max(3, (targetBodyCount * 0.55f).roundToInt())
            else targetBodyCount
            val extras = mutableListOf<SelectClip>()
            val remainingCands = candidates.filter { it.id !in usedIds && !it.fastPanBlur }
                .sortedByDescending { (if (it.videoId !in usedVids) 1.5f else 0f) + prefScore(it) * (0.7f + hBias * 0.8f) }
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
        } else if (bodyPicks.size >= 4) {
            if (hBias >= 0.70f) {
                val finalStop = bodyPicks.last()
                val rising = bodyPicks.dropLast(1).sortedBy { prefScore(it) }
                bodyPicks = (rising + finalStop).toMutableList()
            } else if (hBias >= 0.35f) {
                // Swap lowest-scoring body stop with highest-scoring unused take in chronological order!
                val usedV = (listOf(hookClip) + bodyPicks).map { it.videoId }.toSet()
                val bestUnused = candidates.filter { it.videoId !in usedV && !it.fastPanBlur }.maxByOrNull { prefScore(it) }
                val worstIdx = (0 until bodyPicks.lastIndex).filter { !bodyPicks[it].mustInclude }.minByOrNull { prefScore(bodyPicks[it]) }
                if (bestUnused != null && worstIdx != null && prefScore(bestUnused) > prefScore(bodyPicks[worstIdx]) + 0.04f) {
                    bodyPicks[worstIdx] = bestUnused
                    bodyPicks.sortWith(chronoComparator())
                }
            }
        }

        // Stage 4: Build Timeline with Transient Snapping, Coherent "咚咚咚" Rapid-Burst 3-Cut, Filler Cap & Ratio Report!
        val generated = mutableListOf<TimelineClip>()
        var totalTime = lockedDurSec
        var fastCounter = 0
        val fastBurst = 3
        val favTrans = context?.let { AestheticMemory.getPreferredTransitions(it) }.orEmpty()
        val peakTrans = (favTrans + listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve", "blend_luma")).distinct()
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
                minSpan = minLenFloor,
                stableIn = sel.stableInSec,
                stableOut = sel.stableOutSec
            )
            val autoRamp = when {
                !current.speedRampEnabled -> "none"
                (sel.hasActionPose || sel.audioSceneTag == "laughter" || sel.colorTag == ColorTag.RED) && (finalOut - inPt) >= 2.0f -> "hero_slowmo"
                inferSubject(sel) == SubjectType.TRANSPORT_RIDE || transIn.contains("whip") || transIn.contains("zoom") -> "whip_in_out"
                else -> "none"
            }
            // Clean Semantic Environmental Mixing (NOTE: -14 LUFS lufsNormGain & 120Hz Wind DSP are applied ONCE at playback/export!)
            val baseGain = when {
                sel.audioSceneTag == "wind_noise" -> 0.45f
                sel.audioSceneTag == "laughter" -> 0.88f
                sel.hasSpeech -> 0.90f
                sel.audioSceneTag == "nature" -> 0.68f
                sel.colorTag == ColorTag.YELLOW -> 0.72f
                else -> 0.42f
            }

            // Dynamic 9:16 Auto-Reframe Keyframes (smoothly tracks subject from focusStartX -> focusEndX!)
            val autoPanStartX = if (current.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16) {
                ((0.5f - sel.focusStartX) * 0.65f).coerceIn(-0.35f, 0.35f)
            } else 0f
            val autoPanEndX = if (current.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16) {
                ((0.5f - sel.focusEndX) * 0.65f).coerceIn(-0.35f, 0.35f)
            } else 0f
            val autoSub = if (sel.detectedSignText.isNotBlank()) "📍 ${sel.detectedSignText}" else ""
            return TimelineClip(
                selectId = sel.id,
                videoId = sel.videoId,
                uri = sel.uri,
                displayName = sel.displayName,
                sourceDurationSec = sel.sourceDurationSec,
                inSec = inPt,
                outSec = finalOut,
                stableInSec = sel.stableInSec,
                stableOutSec = sel.stableOutSec,
                capturedAtMs = sel.capturedAtMs,
                speed = 1.0f,
                speedRamp = autoRamp,
                colorTag = sel.colorTag,
                rollType = sel.rollType,
                shotScale = sel.shotScale,
                lightingMood = sel.lightingMood,
                hasPeople = sel.hasPeople,
                hasSpeech = sel.hasSpeech,
                personRole = sel.personRole,
                subjectType = inferSubject(sel),
                subjectClarity = sel.subjectClarity,
                aestheticScore = sel.aestheticScore,
                detectedSignText = sel.detectedSignText,
                hasActionPose = sel.hasActionPose,
                audioSceneTag = sel.audioSceneTag,
                lufsNormGain = sel.lufsNormGain,
                cropPanX = autoPanStartX,
                cropPanEndX = autoPanEndX,
                sceneGroupId = sel.sceneGroupId,
                motionScore = sel.motionScore,
                panX = sel.panX,
                semanticSig = sel.semanticSig,
                endsWithSettle = sel.endsWithSettle,
                peakSec = sel.peakSec,
                coreStartSec = sel.coreStartSec,
                coreEndSec = sel.coreEndSec,
                colorTemp = sel.colorTemp,
                actionHoldEndSec = sel.actionHoldEndSec,
                actLabel = actLabel,
                reason = reason,
                transitionIn = transIn,
                keepOriginalAudio = true,
                originalAudioGain = (baseGain + audioBoost).coerceIn(0.05f, 1.0f),
                subtitleText = autoSub,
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
                val hookDesired = if (current.threeSecShieldEnabled) 2.3f else beatLen * 6f
                val (hookLen, snapped) = snapDurationToMusic(hookDesired, totalTime, shiftedTransients, shiftedBeats, shiftedUserAnchors, bpm, current.beatCutMode, learned1.beatSnapTolerance)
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
                        "🔥 倒敘王牌開場（${current.hookStyle.label}）"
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
                    desired = min(remaining, max(avgNeeded * 1.45f, max(learned1.endingFloorSec, beatLen * baseBeats * 1.35f)))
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

            val (snappedRaw, hitDrum) = snapDurationToMusic(desired, totalTime, shiftedTransients, shiftedBeats, shiftedUserAnchors, bpm, current.beatCutMode, learned1.beatSnapTolerance)
            if (hitDrum) drumSnapCount++
            // Never allow normal clips below 1.05s (prevents 0.5s preview stutter!)
            val snappedLen = min(max(1.05f, remaining), max(1.05f, snappedRaw))

            // Unmistakably Distinct Transition Strategy!
            val chapterChanged = sel.sceneGroupId != prevSel.sceneGroupId
            val lightChanged = sel.lightingMood != prevSel.lightingMood
            val tempJump = abs(sel.colorTemp - prevSel.colorTemp)
            val energyJump = curEnergy - prevEnergy
            val nearStutter = (music?.pauseStutterPoints ?: emptyList()).any { abs((it - musicOffset) - totalTime) <= 0.65f }
            val trans = when {
                idx == 0 && current.hookStyle == HookStyle.VISUAL -> "fade_black" // Cinema flash-forward dip back to Day 1!
                current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                TransitionStrategy.CINEMATIC_DISSOLVE == current.transitionStrategy -> calmTrans[(idx + varSeed) % calmTrans.size]
                TransitionStrategy.ENERGY_PEAKS == current.transitionStrategy -> when {
                    isFinal -> "cross_dissolve"
                    nearStutter -> "hard_cut" // Crisp impact cut on sudden musical pause/stutter!
                    energyJump >= 0.14f -> if (idx % 2 == 0) "blend_zoom_in" else "blend_whip_left" // Quiet -> Loud explosion!
                    energyJump <= -0.14f -> "blend_dream_blur" // Loud -> Quiet gentle exhale!
                    hitDrum && idx % 2 == 0 -> peakTrans[(idx + varSeed) % peakTrans.size]
                    lightChanged && (sel.lightingMood == LightingMood.NIGHT || sel.lightingMood == LightingMood.INDOOR_WARM) -> "blend_light_leak"
                    tempJump >= 0.14f -> "dip_warm"
                    chapterChanged -> calmTrans[(idx + varSeed) % calmTrans.size]
                     else -> "hard_cut"
                 }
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
     * v7.0 Manual 1-click Beat-Snap alignment: delegates directly to BeatCutPlannerV7 Global DP Engine!
     */
    fun snapTimelineToBeats(doc: TimelineDoc, toleranceSec: Float = 0.62f, learnedCutOffsetSec: Float = 0f): Pair<TimelineDoc, Int> {
        val music = doc.musicPlan.musicItem
        if (doc.clips.isEmpty() || (music == null && doc.musicPlan.segments.isEmpty())) return doc to 0
        val musicList = listOfNotNull(music)
        val res = BeatCutPlannerV7.planGlobalBeatCuts(
            doc = doc,
            musicList = musicList,
            targetSec = doc.totalPlaySec.coerceAtLeast(doc.targetDurationSec.toFloat()),
            learnedCutOffsetSec = learnedCutOffsetSec
        )
        return res.timeline to res.alignedCuts
    }

    data class ReviewStageUpdate(
        val stage: Int,         // 1..6
        val round: Int,         // 1..3
        val title: String,
        val detail: String,
        val score: Int = 0,
        val loopedBack: Boolean = false
    )

    private data class MasterScoreBreakdown(
        val total: Int,
        val diagCodes: Set<String>,
        val critiques: List<String>,
        val summary: String
    )

    private fun clipChronoKey(capturedAtMs: Long, displayName: String): Pair<Long, String> =
        (if (capturedAtMs > 0L) capturedAtMs else Long.MAX_VALUE) to displayName.lowercase(Locale.US)

    private fun isChronoOrdered(aMs: Long, aName: String, bMs: Long, bName: String): Boolean {
        if (aMs > 0L && bMs > 0L) return aMs <= bMs
        return aName.lowercase(Locale.US) <= bName.lowercase(Locale.US)
    }

    /**
     * Dual-Core 100-Point Master Cinema Rubric (Beauty & Narrative 40% + Rhythm & Craft 60%):
     * - A1 畫面顏值(16) + A2 順敘連貫(12) + A3 景別節奏(12) = 40 pts
     * - R1 流暢防卡(10) + R2 聯合卡點(18) + R3 總長精準(10) + R4 精華佔比(12) + R5 頭尾呼吸(10) = 60 pts
     */
    private fun evaluateMasterScore(
        doc: TimelineDoc,
        targetSec: Float,
        snapTargets: List<Float>,
        rawUsable: List<SelectClip>,
        selectScoreMap: Map<String, Float>,
        current: TimelineDoc,
        learned: SelfLearnedWeights = SelfLearnedWeights(),
        tensionCurve: List<Float> = emptyList()
    ): MasterScoreBreakdown {
        val clips = doc.clips
        if (clips.isEmpty()) return MasterScoreBreakdown(0, setOf("DURATION_SHORT"), listOf("尚無鏡頭"), "")

        val diagCodes = mutableSetOf<String>()
        val critiques = mutableListOf<String>()

        // A1: 畫面顏值＋主體清晰度＋題材契合度 (16 pts — calibrated to project's top 85th-percentile footage, NO artificial 9/16 ceiling!)
        val sortedPoolScores = rawUsable.map { it.highlightScore }.sorted()
        val poolP85 = if (sortedPoolScores.isNotEmpty()) {
            sortedPoolScores[(sortedPoolScores.lastIndex * 0.85f).roundToInt().coerceIn(0, sortedPoolScores.lastIndex)]
        } else 0.72f
        val avgVisual = clips.map { selectScoreMap[it.selectId] ?: 0.72f }.average().toFloat()
        val relVisual = (avgVisual / max(0.45f, poolP85)).coerceIn(0.55f, 1.08f)
        val clarityAvg = clips.map { it.subjectClarity.coerceIn(0.3f, 1f) }.average().toFloat()
        val themeMatchRate = clips.count { isThemeSubjectMatch(current.theme, it.subjectType) }.toFloat() / max(1, clips.size)
        val a1 = ((relVisual * 9.5f) + (clarityAvg * 3.5f) + (themeMatchRate * 3.5f)).roundToInt().coerceIn(8, 16)
        if (themeMatchRate < 0.65f) {
            diagCodes.add("THEME_MISMATCH")
            critiques.add("題材主體契合度(${(themeMatchRate * 100).roundToInt()}%)")
        }

        // A2: 敘事順敘連貫度 (12 pts — IRONCLAD chronological narrative integrity!)
        val enforceChrono = current.highlightOrderBias < 0.70f
        val bodyStart = when (current.hookStyle) {
            HookStyle.CHRONOLOGICAL -> 0
            HookStyle.VISUAL -> 1
            HookStyle.MONTAGE_TEASER -> min(3, clips.size)
        }
        var chronoViolations = 0
        if (enforceChrono && clips.size > bodyStart + 1) {
            for (i in (bodyStart + 1) until clips.size) {
                val prev = clips[i - 1]; val cur = clips[i]
                if (!prev.locked && !cur.locked && !isChronoOrdered(prev.capturedAtMs, prev.displayName, cur.capturedAtMs, cur.displayName)) {
                    chronoViolations++
                }
            }
        }
        val a2 = (12 - chronoViolations * 6).coerceIn(0, 12)
        if (chronoViolations > 0) {
            diagCodes.add("CHRONO_BROKEN")
            critiques.add("順序跑偏($chronoViolations 處)")
        }

        // A3: 景別視覺節奏 + 光影平滑 + 語意防跳針 + 運鏡順向 + 1%黃金核心完整性 (12 pts)
        val videoClipsOnly = clips.filter { !it.bypassSelfReview }
        val rawScaleDiversity = rawUsable.map { it.shotScale }.distinct().size
        var tripleSameScale = 0
        var lightingJumps = 0
        var semanticNearDups = 0
        var motionWhiplashes = 0
        var coreTruncated = 0
        for (i in videoClipsOnly.indices) {
            val cur = videoClipsOnly[i]
            if (!cur.locked && cur.coreEndSec > cur.coreStartSec + 0.2f &&
                (cur.inSec > cur.coreStartSec + 0.18f || cur.outSec < cur.coreEndSec - 0.18f)
            ) {
                coreTruncated++
            }
            if (i >= 1) {
                val prev = videoClipsOnly[i - 1]
                if (prev.semanticSig.isNotEmpty() && cur.semanticSig.isNotEmpty() &&
                    semanticDistance(prev.semanticSig, cur.semanticSig) <= 0.14f
                ) {
                    semanticNearDups++
                }
                if ((prev.panX < -0.35f && cur.panX > 0.35f) || (prev.panX > 0.35f && cur.panX < -0.35f)) {
                    motionWhiplashes++
                }
            }
            if (i >= 2) {
                if (videoClipsOnly[i].shotScale == videoClipsOnly[i - 1].shotScale &&
                    videoClipsOnly[i].shotScale == videoClipsOnly[i - 2].shotScale
                ) {
                    tripleSameScale++
                }
                if (videoClipsOnly[i - 2].lightingMood == LightingMood.DAYLIGHT &&
                    videoClipsOnly[i - 1].lightingMood == LightingMood.NIGHT &&
                    videoClipsOnly[i].lightingMood == LightingMood.DAYLIGHT
                ) {
                    lightingJumps++
                }
            }
        }
        val extraVisualPenalty = semanticNearDups * 2 + motionWhiplashes + coreTruncated * 2
        val a3 = if (rawScaleDiversity <= 1) (12 - lightingJumps * 2 - extraVisualPenalty).coerceIn(5, 12)
        else (12 - tripleSameScale * 3 - lightingJumps * 2 - extraVisualPenalty).coerceIn(3, 12)
        if (tripleSameScale > 0 && rawScaleDiversity >= 2) {
            diagCodes.add("TRIPLE_SAME_SCALE")
            critiques.add("局部同景別($tripleSameScale 處)")
        }
        if (lightingJumps > 0) {
            diagCodes.add("LIGHTING_JUMP")
            critiques.add("日夜光影跳躍($lightingJumps 處)")
        }
        if (semanticNearDups > 0) {
            diagCodes.add("SEMANTIC_NEAR_DUP")
            critiques.add("相鄰視覺雷同($semanticNearDups 處)")
        }
        if (motionWhiplashes > 0) {
            diagCodes.add("MOTION_WHIPLASH")
            critiques.add("運鏡反向撞牆($motionWhiplashes 處)")
        }
        if (coreTruncated > 0) {
            diagCodes.add("CORE_TRUNCATED")
            critiques.add("傷及黃金中心核($coreTruncated 鏡)")
        }

        // R1: 流暢防卡頓 (10 pts)
        val microStutterCnt = clips.count { it.playDurationSec < 0.88f }
        val r1 = (10 - microStutterCnt * 5).coerceIn(0, 10)
        if (microStutterCnt > 0) {
            diagCodes.add("MICRO_STUTTER")
            critiques.add("有 $microStutterCnt 顆過短鏡")
        }

        // R2: 聯合鼓點／自訂錨點貼合 (18 pts — sub-0.28s precision!)
        var beatCredit = 0f
        var curT = 0f
        clips.forEach { c ->
            curT += c.playDurationSec
            val nearestDist = snapTargets.minOfOrNull { abs(it - curT) } ?: 99f
            beatCredit += when {
                nearestDist <= 0.28f -> 1.0f
                nearestDist <= 0.45f -> 0.70f
                else -> 0f
            }
        }
        val r2 = if (snapTargets.isEmpty()) 17 else ((beatCredit / max(1, clips.size)) * 18f).roundToInt().coerceIn(6, 18)
        if (r2 < 17 && snapTargets.isNotEmpty()) {
            diagCodes.add("WEAK_BEAT_SYNC")
            critiques.add("節拍微調($r2/18)")
        }

        // R3: 目標總長精準度 (10 pts — within ±4.5% full marks!)
        val durErrRatio = abs(doc.totalPlaySec - targetSec) / max(1f, targetSec)
        val r3 = when {
            durErrRatio <= 0.045f -> 10
            durErrRatio <= 0.08f -> 8
            durErrRatio <= 0.14f -> 6
            else -> 3
        }
        if (doc.totalPlaySec < targetSec * 0.955f) {
            diagCodes.add("DURATION_SHORT")
            critiques.add("總長略短(${(durErrRatio * 100).roundToInt()}%)")
        } else if (doc.totalPlaySec > targetSec * 1.045f) {
            diagCodes.add("DURATION_LONG")
            critiques.add("總長略長(${(durErrRatio * 100).roundToInt()}%)")
        }

        // R4: 高光主軸、過場節制與副歌高潮音畫能量配對 (12 pts)
        val fillerSec = clips.filter { it.reason.contains("過場") }.sumOf { it.playDurationSec.toDouble() }.toFloat()
        val heroSec = clips.filter { !it.reason.contains("過場") }.sumOf { it.playDurationSec.toDouble() }.toFloat()
        val totalSecSafe = max(0.1f, doc.totalPlaySec)
        val fillerOver = (fillerSec / totalSecSafe) > (current.theme.fillerCapPct + 0.02f)
        val heroHigh = (heroSec / totalSecSafe) >= 0.55f
        // Check Chorus Climax Audio-Visual Coupling: clip at peak musical tension should be >= median score!
        var climaxWeak = false
        if (tensionCurve.size >= 8 && clips.size >= 3) {
            val peakMusicIdx = tensionCurve.indices.maxByOrNull { tensionCurve[it] } ?: 0
            if (tensionCurve[peakMusicIdx] >= 0.66f) {
                var accT = 0f
                val climaxClip = clips.firstOrNull { c ->
                    val hit = peakMusicIdx.toFloat() in accT..(accT + c.playDurationSec)
                    accT += c.playDurationSec
                    hit
                }
                val medScore = sortedPoolScores.getOrElse(sortedPoolScores.size / 2) { 0.68f }
                if (climaxClip != null && (selectScoreMap[climaxClip.selectId] ?: 0.7f) < medScore) {
                    climaxWeak = true
                    diagCodes.add("CLIMAX_WEAK_VISUAL")
                    critiques.add("副歌高潮段畫面張力可再提升")
                }
            }
        }
        val r4 = (if (!fillerOver) 5 else 3) + (if (heroHigh) 4 else 2) + (if (!climaxWeak) 3 else 1)
        if (fillerOver) {
            diagCodes.add("FILLER_OVER_CAP")
            critiques.add("過場佔比略高")
        }

        // R5: 頭尾門面與長短呼吸 (10 pts — honors learned.endingFloorSec!)
        var hypnoticRuns = 0
        var adjDeltaSum = 0f
        for (i in 1 until clips.size) {
            adjDeltaSum += abs(clips[i].playDurationSec - clips[i - 1].playDurationSec)
            if (i >= 2) {
                val len0 = clips[i - 2].playDurationSec
                val len1 = clips[i - 1].playDurationSec
                val len2 = clips[i].playDurationSec
                if (max(len0, max(len1, len2)) - min(len0, min(len1, len2)) <= 0.34f) hypnoticRuns++
            }
        }
        val avgAdjDelta = adjDeltaSum / max(1, clips.size - 1)
        val hookOk = clips.first().playDurationSec <= 2.9f
        val endFloor = (learned.endingFloorSec - 0.15f).coerceIn(2.85f, 3.9f)
        val endOk = clips.last().playDurationSec >= endFloor || clips.last().sourceDurationSec < endFloor
        val breathOk = hypnoticRuns == 0 && (avgAdjDelta >= 0.32f || clips.size < 4)
        val r5 = (if (hookOk) 3 else 1) + (if (endOk) 4 else 2) + (if (breathOk) 3 else 1)
        if (!hookOk) { diagCodes.add("LONG_OPENING_HOOK"); critiques.add("開場偏長") }
        if (!endOk) { diagCodes.add("WEAK_ENDING"); critiques.add("尾鏡餘韻略短") }
        if (!breathOk) { diagCodes.add("HYPNOTIC_RUN"); critiques.add("長短呼吸反差待加強") }

        val total = (a1 + a2 + a3 + r1 + r2 + r3 + r4 + r5).coerceIn(0, 100)
        val summary = "美感${a1 + a2 + a3}/40(顏值$a1·順敘$a2·景別$a3) · 節奏${r1 + r2 + r3 + r4 + r5}/60(卡點$r2·時長$r3·呼吸$r5)"
        return MasterScoreBreakdown(total, diagCodes, critiques, summary)
    }

    /**
     * Joint Beat + Duration + Breathing Solver (ZERO Tug-of-War!):
     * Simultaneously aligns each cut to a real drum transient / user anchor,
     * steers total duration toward targetSec, maintains short-long breathing contrast,
     * and protects opening hook & cinema ending — all in ONE unified pass around peakSec!
     */
    private fun jointBeatDurationPolish(
        doc: TimelineDoc,
        targetSec: Float,
        snapTargets: List<Float>,
        userAnchors: List<Float>,
        round: Int,
        tensionCurve: List<Float> = emptyList(),
        autoDynamicPacing: Boolean = true,
        learned: SelfLearnedWeights = SelfLearnedWeights()
    ): Pair<TimelineDoc, Int> {
        val clips = doc.clips
        if (clips.isEmpty()) return doc to 0

        val n = clips.size
        var curT = 0f
        var prevDur = 0f
        var aligned = 0
        val out = clips.mapIndexed { idx, c ->
            if (c.locked) {
                curT += c.playDurationSec
                prevDur = c.playDurationSec
                return@mapIndexed c
            }
            val isFirst = idx == 0
            val isLast = idx == n - 1
            val remainingClips = max(1, n - idx)
            val remainingBudget = (targetSec - curT).coerceAtLeast(1.1f)
            val tensionMul = if (autoDynamicPacing && tensionCurve.isNotEmpty() && !isFirst && !isLast) {
                val tVal = tensionCurve[curT.roundToInt().coerceIn(0, tensionCurve.lastIndex)]
                when {
                    tVal >= 0.68f -> 0.80f
                    tVal <= 0.35f -> 1.22f
                    else -> 1.0f
                }
            } else 1.0f
            val annealNudge = if (round >= 6 && !isFirst && !isLast) {
                val phase = ((idx + round * 3) % 5) - 2
                phase * 0.09f
            } else 0f
            val idealSpan = when {
                isFirst -> min(2.4f, remainingBudget / remainingClips)
                isLast -> max(learned.endingFloorSec, remainingBudget).coerceAtMost(5.8f)
                else -> ((remainingBudget / remainingClips) * tensionMul * doc.pacingDensity.multiplier.coerceIn(0.65f, 1.45f) + annealNudge).coerceIn(1.05f, 5.6f)
            }
            val minD = if (isLast) min(learned.endingFloorSec, c.sourceDurationSec) else if (doc.pacingDensity == PacingDensity.MUSIC_DRIVEN) 0.95f else 1.05f
            val maxD = if (isFirst) 2.75f else min(6.2f, c.sourceDurationSec / c.speed.coerceAtLeast(0.5f))
            val idealEnd = curT + idealSpan

            val searchTol = (learned.beatSnapTolerance + round * 0.025f + if (doc.beatCutMode == BeatCutMode.DYNAMIC_STUTTER) 0.25f else 0f).coerceIn(0.65f, 1.35f)
            val candidateBeats = snapTargets.filter { b ->
                val d = b - curT
                d >= minD && d <= maxD && abs(b - idealEnd) <= searchTol
            }
            val chosenBeat = candidateBeats.minByOrNull { b ->
                val d = b - curT
                val distErr = abs(b - idealEnd)
                val breathPenalty = if (prevDur > 0f && abs(d - prevDur) < 0.36f) 0.55f else 0f
                val anchorWeight = if (doc.beatCutMode == BeatCutMode.DYNAMIC_STUTTER) -1.35f else -0.80f
                val anchorBonus = if (userAnchors.any { abs(it - b) <= 0.18f }) anchorWeight else 0f
                distErr + breathPenalty + anchorBonus
            }

            val desiredPlayDur = if (chosenBeat != null) {
                aligned++
                (chosenBeat - curT).coerceIn(minD, maxD)
            } else {
                // No beat in window: nudge slightly for breathing contrast while steering toward targetSec
                var d = idealSpan.coerceIn(minD, maxD)
                if (prevDur > 0f && abs(d - prevDur) < 0.36f && !isFirst && !isLast) {
                    d = if (idx % 2 == 0) (d + 0.42f).coerceAtMost(maxD) else (d - 0.38f).coerceAtLeast(minD)
                }
                d
            }

            val (ni, no) = computePeakCenteredWindow(
                sourceDur = c.sourceDurationSec,
                origIn = c.inSec,
                origOut = c.outSec,
                peakSec = c.peakSec,
                desiredSpan = desiredPlayDur * c.speed,
                minSpan = min(minD, c.sourceDurationSec),
                stableIn = c.stableInSec,
                stableOut = c.stableOutSec,
                coreStart = c.coreStartSec,
                coreEnd = c.coreEndSec
            )
            val updated = c.copy(inSec = ni, outSec = no)
            curT += updated.playDurationSec
            prevDur = updated.playDurationSec
            updated
        }
        return doc.copy(clips = out) to aligned
    }

    /**
     * Professional NLE Rolling-Edit Cut-Point Optimizer (Rounds 5..20):
     * Slides individual cut boundaries between clip[i] and clip[i+1] onto exact drum hits/anchors
     * WITHOUT shifting any downstream clips (zero domino drift!).
     */
    private fun rollingEditCutPointPolish(
        doc: TimelineDoc,
        snapTargets: List<Float>,
        userAnchors: List<Float>
    ): Pair<TimelineDoc, Int> {
        if (doc.clips.size < 2 || snapTargets.isEmpty()) return doc to 0
        val mut = doc.clips.toMutableList()
        var cursor = 0f
        var rolled = 0
        for (i in 0 until mut.lastIndex) {
            val left = mut[i]
            val right = mut[i + 1]
            val cutTime = cursor + left.playDurationSec
            if (left.locked || right.locked) {
                cursor += left.playDurationSec
                continue
            }
            val curErr = snapTargets.minOfOrNull { abs(it - cutTime) } ?: 99f
            if (curErr > 0.08f) {
                val bestTarget = (userAnchors + snapTargets).firstOrNull { abs(it - cutTime) <= 0.48f }
                if (bestTarget != null) {
                    val delta = bestTarget - cutTime
                    val wantLeftDur = left.playDurationSec + delta
                    val wantRightDur = right.playDurationSec - delta
                    val leftMax = (left.stableOutSec - left.stableInSec).coerceAtLeast(1.1f) / left.speed.coerceAtLeast(0.5f)
                    val rightMax = (right.stableOutSec - right.stableInSec).coerceAtLeast(1.1f) / right.speed.coerceAtLeast(0.5f)
                    if (wantLeftDur in 1.05f..min(5.6f, leftMax) && wantRightDur in 1.05f..min(5.6f, rightMax)) {
                        val (li, lo) = computePeakCenteredWindow(left.sourceDurationSec, left.inSec, left.outSec, left.peakSec, wantLeftDur * left.speed, 1.05f, left.stableInSec, left.stableOutSec)
                        val (ri, ro) = computePeakCenteredWindow(right.sourceDurationSec, right.inSec, right.outSec, right.peakSec, wantRightDur * right.speed, 1.05f, right.stableInSec, right.stableOutSec)
                        val newLeft = left.copy(inSec = li, outSec = lo)
                        val newRight = right.copy(inSec = ri, outSec = ro)
                        // Only commit rolling edit if combined span drifts < 0.12s so downstream beats stay locked!
                        if (abs((newLeft.playDurationSec + newRight.playDurationSec) - (left.playDurationSec + right.playDurationSec)) <= 0.12f) {
                            mut[i] = newLeft
                            mut[i + 1] = newRight
                            rolled++
                        }
                    }
                }
            }
            cursor += mut[i].playDurationSec
        }
        return doc.copy(clips = mut) to rolled
    }

    /**
     * Strictly Chronological, Highest-Beauty-First Self-Healing Engine:
     * NEVER swaps clip order in Chronological mode and NEVER degrades visual quality!
     */
    private fun applyTargetedSelfHealing(
        doc: TimelineDoc,
        codes: Set<String>,
        rawUsable: List<SelectClip>,
        selectScoreMap: Map<String, Float>,
        targetSec: Float,
        snapTargets: List<Float>,
        userAnchors: List<Float>,
        current: TimelineDoc,
        round: Int,
        learned: SelfLearnedWeights = SelfLearnedWeights(),
        tensionCurve: List<Float> = emptyList()
    ): Pair<TimelineDoc, List<String>> {
        val mut = doc.clips.toMutableList()
        val actions = mutableListOf<String>()
        val usedVids = mut.map { it.videoId }.toMutableSet()
        val enforceChrono = current.highlightOrderBias < 0.70f
        val bodyStart = when (current.hookStyle) {
            HookStyle.CHRONOLOGICAL -> 0
            HookStyle.VISUAL -> 1
            HookStyle.MONTAGE_TEASER -> min(3, mut.size)
        }

        fun defaultTrans(): String = when (current.transitionStrategy) {
            TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
            TransitionStrategy.CINEMATIC_DISSOLVE -> "cross_dissolve"
            TransitionStrategy.ENERGY_PEAKS -> "blend_light_leak"
        }

        fun toTimelineClip(sel: SelectClip, desiredLen: Float, actLabel: String, reason: String): TimelineClip {
            val (ni, no) = computePeakCenteredWindow(sel.sourceDurationSec, sel.inSec, sel.outSec, sel.peakSec, desiredLen, 1.15f, sel.stableInSec, sel.stableOutSec)
            val isVert = current.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16
            val panStart = if (isVert) ((0.5f - sel.focusStartX) * 0.65f).coerceIn(-0.42f, 0.42f) else 0f
            val panEnd = if (isVert) ((0.5f - sel.focusEndX) * 0.65f).coerceIn(-0.42f, 0.42f) else 0f
            return TimelineClip(
                selectId = sel.id,
                videoId = sel.videoId,
                uri = sel.uri,
                displayName = sel.displayName,
                sourceDurationSec = sel.sourceDurationSec,
                inSec = ni,
                outSec = no,
                stableInSec = sel.stableInSec,
                stableOutSec = sel.stableOutSec,
                capturedAtMs = sel.capturedAtMs,
                colorTag = sel.colorTag,
                rollType = sel.rollType,
                shotScale = sel.shotScale,
                lightingMood = sel.lightingMood,
                hasPeople = sel.hasPeople,
                hasSpeech = sel.hasSpeech,
                personRole = sel.personRole,
                subjectType = inferSubject(sel),
                subjectClarity = sel.subjectClarity,
                aestheticScore = sel.aestheticScore,
                detectedSignText = sel.detectedSignText,
                hasActionPose = sel.hasActionPose,
                audioSceneTag = sel.audioSceneTag,
                lufsNormGain = sel.lufsNormGain,
                cropPanX = panStart,
                cropPanEndX = panEnd,
                sceneGroupId = sel.sceneGroupId,
                motionScore = sel.motionScore,
                panX = sel.panX,
                semanticSig = sel.semanticSig,
                endsWithSettle = sel.endsWithSettle,
                peakSec = sel.peakSec,
                coreStartSec = sel.coreStartSec,
                coreEndSec = sel.coreEndSec,
                colorTemp = sel.colorTemp,
                actionHoldEndSec = sel.actionHoldEndSec,
                actLabel = actLabel,
                reason = reason,
                transitionIn = defaultTrans(),
                thumbnail = sel.thumbnail
            )
        }

        // Strict chronological boundary check for candidate replacement at index pos
        fun fitsChronoAt(sel: SelectClip, pos: Int): Boolean {
            if (!enforceChrono || pos < bodyStart) return true
            val cur = mut[pos]
            if (sel.sceneGroupId > 0 && sel.sceneGroupId == cur.sceneGroupId) return true
            val prev = mut.getOrNull(pos - 1)
            val next = mut.getOrNull(pos + 1)
            val okPrev = prev == null || pos - 1 < bodyStart || isChronoOrdered(prev.capturedAtMs, prev.displayName, sel.capturedAtMs, sel.displayName)
            val okNext = next == null || isChronoOrdered(sel.capturedAtMs, sel.displayName, next.capturedAtMs, next.displayName)
            return okPrev && okNext
        }

        // 1. Ironclad Chronological Repair (if any non-locked body clips ever drifted out of order)
        if ("CHRONO_BROKEN" in codes && enforceChrono && mut.size > bodyStart + 1) {
            val head = mut.take(bodyStart)
            val body = mut.drop(bodyStart).sortedWith(
                compareBy<TimelineClip> { if (it.capturedAtMs > 0L) 0 else 1 }
                    .thenBy { it.capturedAtMs }
                    .thenBy { it.displayName.lowercase(Locale.US) }
            )
            mut.clear()
            mut.addAll(head)
            mut.addAll(body)
            actions.add("鎖定還原自然時間順敘")
        }

        // 2. Replace triple-same-scale ONLY with a HIGHER-OR-EQUAL BEAUTY candidate from the EXACT SAME chronological window!
        if ("TRIPLE_SAME_SCALE" in codes) {
            var swapped = 0
            for (i in 2 until mut.size) {
                if (mut[i].shotScale == mut[i - 1].shotScale && mut[i].shotScale == mut[i - 2].shotScale) {
                    val mid = mut[i - 1]
                    if (!mid.locked) {
                        val curScore = selectScoreMap[mid.selectId] ?: 0.70f
                        val alt = rawUsable
                            .filter { s ->
                                s.videoId !in usedVids && !s.fastPanBlur &&
                                    s.shotScale != mid.shotScale &&
                                    s.durationSec >= 1.25f &&
                                    s.highlightScore >= curScore - 0.06f &&
                                    fitsChronoAt(s, i - 1)
                            }
                            .maxByOrNull { it.highlightScore + if (it.endsWithSettle) 0.1f else 0f }
                        if (alt != null) {
                            usedVids.add(alt.videoId)
                            mut[i - 1] = toTimelineClip(alt, mid.playDurationSec, mid.actLabel, "🧠 順敘精修：同章節高分異景別")
                            swapped++
                        }
                    }
                }
            }
            if (swapped > 0) actions.add("同章節高分換景別($swapped 處)")
        }

        // 2B. Real THEME_MISMATCH Healer: swap off-theme non-locked clips with on-theme clips in the EXACT same chrono window!
        if ("THEME_MISMATCH" in codes) {
            var themeSwapped = 0
            for (i in bodyStart until mut.size) {
                val c = mut[i]
                if (!c.locked && !isThemeSubjectMatch(current.theme, c.subjectType)) {
                    val alt = rawUsable
                        .filter { s ->
                            s.videoId !in usedVids && !s.fastPanBlur &&
                                isThemeSubjectMatch(current.theme, inferSubject(s)) &&
                                s.durationSec >= 1.25f &&
                                fitsChronoAt(s, i)
                        }
                        .maxByOrNull { it.highlightScore + it.aestheticScore * 0.2f }
                    if (alt != null) {
                        usedVids.add(alt.videoId)
                        mut[i] = toTimelineClip(alt, c.playDurationSec, c.actLabel, "🎯 精修補題材主體")
                        themeSwapped++
                        if (themeSwapped >= 3) break
                    }
                }
            }
            if (themeSwapped > 0) actions.add("題材主體精準換鏡($themeSwapped 處)")
        }

        // 2C. Real FILLER_OVER_CAP Healer: compress ambient filler clips to 1.15s & reward hero clips!
        if ("FILLER_OVER_CAP" in codes) {
            var compressed = 0
            for (i in bodyStart until mut.size) {
                val c = mut[i]
                if (!c.locked && (c.reason.contains("過場") || c.subjectType == SubjectType.AMBIENT_BROLL) && c.playDurationSec > 1.35f) {
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, 1.15f * c.speed, 1.05f)
                    mut[i] = c.copy(inSec = ni, outSec = no)
                    compressed++
                }
            }
            if (compressed > 0) actions.add("壓縮過場空景時長($compressed 處)")
        }

        // 2D. Complete 1-to-1 Healers for ALL remaining Rubric Diagnostics!
        if ("MICRO_STUTTER" in codes) {
            for (i in mut.indices) {
                val c = mut[i]
                if (!c.locked && c.playDurationSec < 0.92f && c.sourceDurationSec >= 1.1f) {
                    val (ni, no) = computePeakCenteredWindow(c.sourceDurationSec, c.inSec, c.outSec, c.peakSec, 1.10f * c.speed, 1.05f, c.stableInSec, c.stableOutSec)
                    mut[i] = c.copy(inSec = ni, outSec = no)
                    actions.add("消除過短微卡鏡")
                }
            }
        }
        if ("LONG_OPENING_HOOK" in codes && mut.isNotEmpty() && !mut[0].locked) {
            val c0 = mut[0]
            val (ni, no) = computePeakCenteredWindow(c0.sourceDurationSec, c0.inSec, c0.outSec, c0.peakSec, 2.2f * c0.speed, 1.1f, c0.stableInSec, c0.stableOutSec)
            mut[0] = c0.copy(inSec = ni, outSec = no)
            actions.add("收緊前3秒開場節奏")
        }
        if ("WEAK_ENDING" in codes && mut.size >= 2 && !mut.last().locked) {
            val last = mut.last()
            val wantEnd = max(3.2f, learned.endingFloorSec)
            if (last.sourceDurationSec >= wantEnd) {
                val (ni, no) = computePeakCenteredWindow(last.sourceDurationSec, last.inSec, last.outSec, last.peakSec, wantEnd * last.speed, 2.9f, last.stableInSec, last.stableOutSec)
                mut[mut.lastIndex] = last.copy(inSec = ni, outSec = no)
                actions.add("延伸片尾餘韻收尾")
            } else {
                val altEnd = rawUsable.filter { s ->
                    s.videoId !in usedVids && !s.fastPanBlur && s.sourceDurationSec >= wantEnd && fitsChronoAt(s, mut.lastIndex)
                }.maxByOrNull { it.highlightScore + (if (it.endsWithSettle) 0.25f else 0f) }
                if (altEnd != null) {
                    usedVids.add(altEnd.videoId)
                    mut[mut.lastIndex] = toTimelineClip(altEnd, wantEnd, last.actLabel, "🎬 換上長餘韻定格尾鏡")
                    actions.add("換上長餘韻定格尾鏡")
                }
            }
        }
        if ("HYPNOTIC_RUN" in codes && mut.size >= 4) {
            for (i in 2 until mut.lastIndex) {
                val len0 = mut[i - 2].playDurationSec
                val len1 = mut[i - 1].playDurationSec
                val len2 = mut[i].playDurationSec
                if (!mut[i - 1].locked && max(len0, max(len1, len2)) - min(len0, min(len1, len2)) <= 0.34f) {
                    val mid = mut[i - 1]
                    val targetShort = (mid.playDurationSec * 0.74f).coerceAtLeast(1.08f)
                    val (ni, no) = computePeakCenteredWindow(mid.sourceDurationSec, mid.inSec, mid.outSec, mid.peakSec, targetShort * mid.speed, 1.05f, mid.stableInSec, mid.stableOutSec)
                    mut[i - 1] = mid.copy(inSec = ni, outSec = no)
                    actions.add("注入長短呼吸韻律")
                    break
                }
            }
        }
        if ("LIGHTING_JUMP" in codes && mut.size >= 3) {
            for (i in 2 until mut.size) {
                if (mut[i - 2].lightingMood == LightingMood.DAYLIGHT && mut[i - 1].lightingMood == LightingMood.NIGHT && mut[i].lightingMood == LightingMood.DAYLIGHT) {
                    val mid = mut[i - 1]
                    if (!mid.locked) {
                        val dayAlt = rawUsable.filter { s ->
                            s.videoId !in usedVids && !s.fastPanBlur && s.lightingMood != LightingMood.NIGHT && fitsChronoAt(s, i - 1)
                        }.maxByOrNull { it.highlightScore }
                        if (dayAlt != null) {
                            usedVids.add(dayAlt.videoId)
                            mut[i - 1] = toTimelineClip(dayAlt, mid.playDurationSec, mid.actLabel, "☀️ 平滑日夜光影過渡")
                            actions.add("平滑日夜光影跳躍")
                        }
                    }
                }
            }
        }
        if ("CLIMAX_WEAK_VISUAL" in codes && tensionCurve.size >= 8 && mut.size >= 3) {
            val peakIdx = tensionCurve.indices.maxByOrNull { tensionCurve[it] } ?: 0
            var accT = 0f
            var targetClipPos = -1
            for (i in bodyStart until mut.lastIndex) {
                if (peakIdx.toFloat() in accT..(accT + mut[i].playDurationSec)) {
                    targetClipPos = i
                    break
                }
                accT += mut[i].playDurationSec
            }
            if (targetClipPos >= 0 && !mut[targetClipPos].locked) {
                val curC = mut[targetClipPos]
                val heroAlt = rawUsable.filter { s ->
                    s.videoId !in usedVids && !s.fastPanBlur &&
                        s.highlightScore > (selectScoreMap[curC.selectId] ?: 0.7f) + 0.05f &&
                        fitsChronoAt(s, targetClipPos)
                }.maxByOrNull { it.highlightScore + (if (it.hasActionPose || it.audioSceneTag == "laughter") 0.15f else 0f) }
                if (heroAlt != null) {
                    usedVids.add(heroAlt.videoId)
                    mut[targetClipPos] = toTimelineClip(heroAlt, curC.playDurationSec, "🔥 副歌高光", "🔥 副歌最高潮配最強神畫面")
                    actions.add("副歌高潮換上最高分神畫面")
                }
            }
        }

        // 2E. v6.0 Causal Healers for CORE_TRUNCATED, SEMANTIC_NEAR_DUP, and MOTION_WHIPLASH!
        if ("CORE_TRUNCATED" in codes) {
            var restored = 0
            for (i in mut.indices) {
                val c = mut[i]
                if (!c.locked && !c.bypassSelfReview && c.coreEndSec > c.coreStartSec + 0.2f &&
                    (c.inSec > c.coreStartSec + 0.18f || c.outSec < c.coreEndSec - 0.18f)
                ) {
                    val (ni, no) = computePeakCenteredWindow(
                        c.sourceDurationSec, c.inSec, c.outSec, c.peakSec,
                        max(c.rawDurationSec, (c.coreEndSec - c.coreStartSec) + 0.35f),
                        1.05f, c.stableInSec, c.stableOutSec, c.coreStartSec, c.coreEndSec
                    )
                    mut[i] = c.copy(inSec = ni, outSec = no)
                    restored++
                }
            }
            if (restored > 0) actions.add("還原1%黃金保護核($restored 鏡)")
        }
        if ("SEMANTIC_NEAR_DUP" in codes && mut.size >= 3) {
            var dupFixed = 0
            for (i in 1 until mut.size) {
                val prev = mut[i - 1]
                val cur = mut[i]
                if (!cur.locked && !cur.bypassSelfReview && !prev.bypassSelfReview &&
                    prev.semanticSig.isNotEmpty() && cur.semanticSig.isNotEmpty() &&
                    semanticDistance(prev.semanticSig, cur.semanticSig) <= 0.14f
                ) {
                    val alt = rawUsable.filter { s ->
                        s.videoId !in usedVids && !s.fastPanBlur &&
                            (s.semanticSig.isEmpty() || semanticDistance(prev.semanticSig, s.semanticSig) > 0.18f) &&
                            fitsChronoAt(s, i)
                    }.maxByOrNull { it.highlightScore }
                    if (alt != null) {
                        usedVids.add(alt.videoId)
                        mut[i] = toTimelineClip(alt, cur.playDurationSec, cur.actLabel, "🧠 因果精修：消除相鄰雷同鏡")
                        dupFixed++
                    }
                }
            }
            if (dupFixed > 0) actions.add("消除相鄰視覺雷同($dupFixed 處)")
        }
        if ("MOTION_WHIPLASH" in codes && mut.size >= 3) {
            var panFixed = 0
            for (i in 1 until mut.size) {
                val prev = mut[i - 1]
                val cur = mut[i]
                if (!cur.locked && !cur.bypassSelfReview &&
                    ((prev.panX < -0.35f && cur.panX > 0.35f) || (prev.panX > 0.35f && cur.panX < -0.35f))
                ) {
                    val alt = rawUsable.filter { s ->
                        s.videoId !in usedVids && !s.fastPanBlur &&
                            abs(s.panX) <= 0.25f && fitsChronoAt(s, i)
                    }.maxByOrNull { it.highlightScore + (if (it.endsWithSettle) 0.12f else 0f) }
                    if (alt != null) {
                        usedVids.add(alt.videoId)
                        mut[i] = toTimelineClip(alt, cur.playDurationSec, cur.actLabel, "🧠 因果精修：平滑運鏡方向")
                        panFixed++
                    }
                }
            }
            if (panFixed > 0) actions.add("消除運鏡反向撞牆($panFixed 處)")
        }

        // 3. Duration Shortfall -> Smart Multi-Slice Unlock!
        // First uses unused video files; if ALL videos are used once (e.g. 2m-5m film with 32 videos!),
        // automatically unlocks distinct 2nd/3rd highlight slices (>=4.5s apart, never back-to-back!) at true chronological position!
        val curTotal = mut.sumOf { it.playDurationSec.toDouble() }.toFloat()
        val usedSelIds = mut.map { it.selectId }.toMutableSet()
        if ("DURATION_SHORT" in codes && curTotal < targetSec * 0.94f) {
            var shortfall = targetSec - curTotal
            val maxToAdd = max(1, (shortfall / 2.6f).roundToInt()).coerceAtMost(8)
            var addedNow = 0
            // Pass A: unused video files first; Pass B: distinct slices from longer videos (>=4.5s apart)
            val passA = rawUsable
                .filter { it.id !in usedSelIds && it.videoId !in usedVids && !it.fastPanBlur && inferSubject(it) != SubjectType.NO_SUBJECT_DEFECT && it.durationSec >= 1.2f }
                .sortedByDescending { it.highlightScore + (if (isThemeSubjectMatch(current.theme, inferSubject(it))) 0.25f else 0f) }
            val passB = rawUsable
                .filter { cand ->
                    cand.id !in usedSelIds && !cand.fastPanBlur && inferSubject(cand) != SubjectType.NO_SUBJECT_DEFECT && cand.durationSec >= 1.2f &&
                        mut.filter { it.videoId == cand.videoId }.all { existing -> abs(existing.inSec - cand.inSec) >= 4.5f }
                }
                .sortedByDescending { it.highlightScore + (if (isThemeSubjectMatch(current.theme, inferSubject(it))) 0.25f else 0f) }
            val candidatesToAdd = (passA + passB).distinctBy { it.id }

            for (extra in candidatesToAdd) {
                if (addedNow >= maxToAdd || shortfall <= 1.2f) break
                val newTc = toTimelineClip(extra, min(2.8f, shortfall).coerceAtLeast(1.35f), "✨ 順敘補鏡", "🧠 智慧解鎖備用精華補鏡")
                val insertPos = if (enforceChrono && mut.size > bodyStart) {
                    val found = (bodyStart until mut.size).firstOrNull { idx ->
                        isChronoOrdered(newTc.capturedAtMs, newTc.displayName, mut[idx].capturedAtMs, mut[idx].displayName)
                    }
                    found ?: mut.size
                } else {
                    (mut.size - 1).coerceAtLeast(bodyStart)
                }
                // Never insert back-to-back identical videoId!
                val prevSame = mut.getOrNull(insertPos - 1)?.videoId == newTc.videoId
                val nextSame = mut.getOrNull(insertPos)?.videoId == newTc.videoId
                if (!prevSame && !nextSame) {
                    mut.add(insertPos, newTc)
                    usedSelIds.add(extra.id)
                    usedVids.add(extra.videoId)
                    shortfall -= newTc.playDurationSec
                    addedNow++
                }
            }
            if (addedNow > 0) actions.add("智慧解鎖補入 $addedNow 顆備用精華鏡")
        } else if ("DURATION_LONG" in codes && curTotal > targetSec * 1.12f && mut.size > 4) {
            val dropIdx = (max(1, bodyStart) until mut.lastIndex)
                .filter { !mut[it].locked }
                .minByOrNull { selectScoreMap[mut[it].selectId] ?: 0.7f }
            if (dropIdx != null) {
                mut.removeAt(dropIdx)
                actions.add("精簡最低分冗餘鏡對齊總長")
            }
        }

        // 4. Unified Joint Beat + Duration + Breathing + Tension Polish + Rolling Edit!
        val (jointPolished, alignedCnt) = jointBeatDurationPolish(
            doc = doc.copy(clips = mut),
            targetSec = targetSec,
            snapTargets = snapTargets,
            userAnchors = userAnchors,
            round = round,
            tensionCurve = tensionCurve,
            autoDynamicPacing = current.autoDynamicPacing,
            learned = learned
        )
        val (rolledPolished, rolledCnt) = if (round >= 5) {
            rollingEditCutPointPolish(jointPolished, snapTargets, userAnchors)
        } else (jointPolished to 0)
        if (alignedCnt > 0 || rolledCnt > 0) actions.add("對齊鼓點${alignedCnt}處" + if (rolledCnt > 0) "＋雙鏡滑動切點${rolledCnt}處" else "")
        return rolledPolished to actions
    }

    /**
     * 6-Stage Autonomous Editorial Review Pipeline (v5.2):
     * - Full Chained Multi-Song Beat & Tension Timeline
     * - Complete 1-to-1 Rubric Healers + Climax Audio-Visual Coupling + Rolling-Edit Cut-Point Polish
     */
    suspend fun runSixStageDirectorPipeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>,
        musicList: List<com.travelaieditor.nativeapp.model.MusicItem> = emptyList(),
        onStage: (ReviewStageUpdate) -> Unit
    ): TimelineDoc {
        val rawUsable = selects.filter { !it.excluded || it.mustInclude }
        if (rawUsable.isEmpty()) return current

        val selectScoreMap = rawUsable.associate { it.id to it.highlightScore }
        val learned = context?.let { AestheticMemory.getSelfLearnedWeights(it) } ?: SelfLearnedWeights()
        val targetSec = current.targetDurationSec.coerceIn(10, 1200).toFloat()
        val music = current.musicPlan.musicItem
        val musicOffset = current.musicPlan.startOffsetSec
        val chainedCues = buildChainedMusicCues(current, musicList, targetSec)
        val shiftedPreDrop = music?.preDropBreathSec?.let { it - musicOffset }?.takeIf { it in 2.5f..(targetSec - 2.0f) }
        val shiftedAnchors = (current.musicPlan.userAnchors.map { it - musicOffset }.filter { it >= 0.8f } +
            chainedCues.stutters + chainedCues.dynamics + listOfNotNull(shiftedPreDrop)).distinct().sorted()
        val snapTargets = (shiftedAnchors + chainedCues.downbeats + chainedCues.phrases +
            (if (chainedCues.transients.size >= 8) chainedCues.transients else chainedCues.beats)).distinct().sorted()

        // ===== STAGE 1: 初剪排版 (Strict Chronological Backbone + Human-Learned Taste) =====
        val learnTag = if (learned.humanEditsLearned > 0) "（已融入 ${learned.humanEditsLearned} 次你的剪輯習慣）" else ""
        onStage(ReviewStageUpdate(1, 1, "1. 初剪排版", "嚴守自然順敘骨幹＋多段音樂節拍排程$learnTag..."))
        kotlinx.coroutines.delay(50)
        var working = generateTimeline(context, current, selects, musicList)

        var bestDoc = working
        var bestScore = 0
        var bestBreakdown = ""
        var finalRound = 1
        val maxRounds = 24
        val targetPassScore = 95
        val allFixedCodes = mutableSetOf<String>()
        val exhaustedCodes = mutableSetOf<String>() // Taboo set: issues verified to have hit physical footage limits!
        val auditLog = mutableListOf<String>()
        val pastDefectLedger = context?.let { AestheticMemory.getPersistentDefectLedger(it) }.orEmpty()
        if (pastDefectLedger.isNotEmpty()) {
            val topPast = pastDefectLedger.entries.sortedByDescending { it.value }.take(3).joinToString("、") { "${it.key}(${it.value}次)" }
            auditLog.add("📚 讀取歷史缺陷帳本，已主動預防：$topPast")
        }
        var lastFixSummary = ""
        var stagnantRounds = 0

        for (round in 1..maxRounds) {
            finalRound = round

            // ===== STAGE 2-5: 聯合卡點＋多段解鎖防相鄰重複＋硬切基底鎖定 =====
            if (round <= 3 || round % 3 == 0) {
                onStage(ReviewStageUpdate(2, round, "2. 因果閉環精修（第 $round/$maxRounds 輪）", if (lastFixSummary.isNotBlank()) "套用精修：$lastFixSummary" else "聯合對齊鼓點、保護核、題材主體與自然順敘..."))
                kotlinx.coroutines.delay(30)
            }
            val (jointDoc, _) = jointBeatDurationPolish(
                doc = working,
                targetSec = targetSec,
                snapTargets = snapTargets,
                userAnchors = shiftedAnchors,
                round = round,
                tensionCurve = chainedCues.tensionCurve,
                autoDynamicPacing = current.autoDynamicPacing,
                learned = learned
            )
            working = if (round >= 5) rollingEditCutPointPolish(jointDoc, snapTargets, shiftedAnchors).first else jointDoc

            // Smart Non-Adjacent Distinct-Slice Dedup (ALWAYS preserves locked & bypassSelfReview custom cards!)
            val tensionCurve = chainedCues.tensionCurve
            val favTrans = context?.let { AestheticMemory.getPreferredTransitions(it) }.orEmpty()
            val peakTrans = (favTrans + listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve")).distinct()
            val calmTrans2 = listOf("cross_dissolve", "blend_dream_blur", "blend_luma")
            var cursor2 = 0f
            val seenSelIds = mutableSetOf<String>()
            var lastVidId = ""
            val cleanClips = working.clips.filter { c ->
                if (c.locked || c.bypassSelfReview) {
                    seenSelIds.add(c.selectId)
                    lastVidId = c.videoId
                    true
                } else if (c.selectId !in seenSelIds && c.videoId != lastVidId) {
                    seenSelIds.add(c.selectId)
                    lastVidId = c.videoId
                    true
                } else false
            }.mapIndexed { i, c ->
                val curT = if (tensionCurve.isNotEmpty()) {
                    tensionCurve[cursor2.roundToInt().coerceIn(0, tensionCurve.lastIndex)]
                } else 0.5f
                cursor2 += c.playDurationSec
                val beatDur = (60f / (music?.bpm ?: 115f).coerceIn(70f, 170f)).coerceIn(0.50f, 1.0f)
                val safeTransDur = min(beatDur, c.playDurationSec * 0.42f).coerceIn(0.50f, 1.20f)
                if (c.locked || c.bypassSelfReview || i == 0) c
                else when (current.transitionStrategy) {
                    TransitionStrategy.HARD_CUT_FOCUS -> c.copy(transitionIn = "hard_cut")
                    TransitionStrategy.CINEMATIC_DISSOLVE ->
                        if (c.transitionIn == "hard_cut") c.copy(transitionIn = calmTrans2[(i + round) % calmTrans2.size], transitionDurSec = safeTransDur) else c
                    TransitionStrategy.ENERGY_PEAKS -> when {
                        i == working.clips.lastIndex -> c.copy(transitionIn = "cross_dissolve", transitionDurSec = safeTransDur)
                        curT >= 0.65f && c.transitionIn == "hard_cut" && i % 2 == 0 ->
                            c.copy(transitionIn = peakTrans[(i + round) % peakTrans.size], transitionDurSec = safeTransDur)
                        else -> c
                    }
                }
            }
            working = working.copy(clips = cleanClips)

            // ===== STAGE 6: 雙核細粒度自評 (美感題材主體 40% + 節奏技術 60%) =====
            val eval = evaluateMasterScore(working, targetSec, snapTargets, rawUsable, selectScoreMap, current, learned, chainedCues.tensionCurve)
            if (eval.total > bestScore) {
                bestScore = eval.total
                bestDoc = working
                bestBreakdown = eval.summary
                stagnantRounds = 0
            } else {
                stagnantRounds++
            }

            val recoverableCodes = eval.diagCodes.filter { it !in exhaustedCodes }.toSet()
            val allExhausted = eval.diagCodes.isNotEmpty() && recoverableCodes.isEmpty()
            val converged = (stagnantRounds >= 5 && round >= 8 && "DURATION_SHORT" !in recoverableCodes) || allExhausted
            val passed = (eval.total >= targetPassScore && recoverableCodes.isEmpty()) || eval.total >= 98 || converged || round == maxRounds

            if (passed) {
                val passTag = when {
                    bestScore >= targetPassScore -> "🏆 達成 95+ 因果閉環大師標準"
                    allExhausted -> "🎯 剩餘項已達素材物理極限，交付最優解（$bestScore 分）"
                    converged -> "✨ 已收斂至目前素材最優解（$bestScore 分）"
                    else -> "已交付 $round 輪最優成片（最高 $bestScore 分）"
                }
                if (eval.critiques.isNotEmpty() && bestScore < 98) {
                    auditLog.add("🏁 第 $round 輪終評 $bestScore 分（素材物理限制：${eval.critiques.take(2).joinToString("、")}）")
                } else {
                    auditLog.add("🏆 第 $round 輪終評 $bestScore 分：$passTag")
                }
                onStage(
                    ReviewStageUpdate(
                        stage = 6,
                        round = round,
                        title = "6.1 審片完畢（$bestScore / 100 分）",
                        detail = "$passTag！$bestBreakdown",
                        score = bestScore,
                        loopedBack = false
                    )
                )
                break
            } else {
                val preSnapshot = working
                val (healedDoc, fixActions) = applyTargetedSelfHealing(
                    doc = working,
                    codes = recoverableCodes.ifEmpty { eval.diagCodes },
                    rawUsable = rawUsable,
                    selectScoreMap = selectScoreMap,
                    targetSec = targetSec,
                    snapTargets = snapTargets,
                    userAnchors = shiftedAnchors,
                    current = current,
                    round = round,
                    learned = learned,
                    tensionCurve = chainedCues.tensionCurve
                )
                // Monotonic Re-Evaluation Guard: immediately verify whether healing actually improved or broke another dimension!
                val postEval = evaluateMasterScore(healedDoc, targetSec, snapTargets, rawUsable, selectScoreMap, current, learned, chainedCues.tensionCurve)
                if (postEval.total < eval.total - 1 && postEval.diagCodes.size >= eval.diagCodes.size) {
                    // Rollback harmful edit and mark those codes as physically exhausted so we never loop aimlessly!
                    working = preSnapshot
                    exhaustedCodes.addAll(recoverableCodes)
                    auditLog.add("↩️ 第 $round 輪(${eval.total}分)：嘗試修復後無正面收益，已回滾並確認達素材限制")
                } else {
                    working = healedDoc
                    if (fixActions.isEmpty()) {
                        exhaustedCodes.addAll(recoverableCodes)
                    }
                    allFixedCodes.addAll(recoverableCodes)
                    lastFixSummary = fixActions.joinToString("、").ifBlank { "微調進退點與節拍" }
                    if (round <= 6 || postEval.total > eval.total) {
                        auditLog.add("🔧 第 $round 輪(${eval.total}→${postEval.total}分)：${eval.critiques.take(2).joinToString("、")} → $lastFixSummary")
                    }
                }
                val reasonStr = eval.critiques.take(3).joinToString("、").ifBlank { "細部微調衝刺 95 分" }
                onStage(
                    ReviewStageUpdate(
                        stage = 6,
                        round = round,
                        title = "6.2 目前 ${eval.total} 分（最高 $bestScore）→ 因果閉環精修",
                        detail = "診斷：$reasonStr｜🔧 $lastFixSummary → 第 ${round + 1}/$maxRounds 輪",
                        score = eval.total,
                        loopedBack = true
                    )
                )
                kotlinx.coroutines.delay(35)
            }
        }

        // v7.0 Auto-Remix (Edit-to-Length) if enabled and single long song exceeds target duration
        var v7ReadyDoc = bestDoc
        val primarySong = v7ReadyDoc.musicPlan.musicItem
        if (v7ReadyDoc.autoRemixMusicEnabled && v7ReadyDoc.musicPlan.segments.isEmpty() && primarySong != null) {
            val remixSegs = MusicAnalyzerV7.buildAutoRemixSegments(primarySong, targetSec)
            if (remixSegs.isNotEmpty()) {
                v7ReadyDoc = v7ReadyDoc.copy(musicPlan = v7ReadyDoc.musicPlan.copy(segments = remixSegs))
                auditLog.add("🎛️ v7 Auto-Remix：自動無縫拼接 ${remixSegs.size} 段（前奏→副歌高潮→尾奏）")
            }
        }

        // v7.0 Closed-Loop Structural Beam-Search & Global DP Beat-Cut Pass (10 Objective Metrics!)
        val learnedOffset = if (context != null) AestheticMemory.getLearnedCutOffsetSec(context) else 0f
        val v7Outcome = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = v7ReadyDoc,
            allSelects = rawUsable,
            musicList = musicList,
            targetSec = targetSec,
            learnedCutOffsetSec = learnedOffset,
            maxRounds = 6
        )
        val mergedScore = max(bestScore, v7Outcome.score)
        val mergedRounds = finalRound + v7Outcome.rounds
        val mergedAudit = (auditLog + v7Outcome.auditLog).takeLast(14)

        if (context != null) {
            AestheticMemory.recordSelfReviewLearning(context, allFixedCodes, mergedScore)
            AestheticMemory.recordDefectLedger(context, allFixedCodes)
        }

        val diag = v7Outcome.report
        val v7Summary = "卡點誤差${diag.avgCutErrorMs}ms·S級${diag.sTierHitRatePct}%·動作完整${diag.actionIntactPct}%·色彩流${diag.colorMoodFlowPct}%"
        val finalReport = "🧠 v7 雙核閉環 $mergedScore/100分（共${mergedRounds}輪）｜$v7Summary"
        return v7Outcome.timeline.copy(
            reviewScore = mergedScore,
            reviewRounds = mergedRounds,
            ratioReport = finalReport,
            reviewAuditLog = mergedAudit,
            diagnosticReport = diag
        )
    }
}
