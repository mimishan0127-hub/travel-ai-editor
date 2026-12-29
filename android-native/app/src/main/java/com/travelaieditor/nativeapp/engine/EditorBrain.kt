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


    /**
     * v7.0 Manual 1-click Beat-Snap alignment: delegates directly to BeatCutPlannerV7 Global DP Engine!
     */
    fun snapTimelineToBeats(doc: TimelineDoc, learnedCutOffsetSec: Float = 0f): Pair<TimelineDoc, Int> {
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
        val round: Int,         // 1..20
        val title: String,
        val detail: String,
        val score: Int = 0,
        val loopedBack: Boolean = false
    )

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

        val targetSec = current.targetDurationSec.coerceIn(10, 1200).toFloat()
        val learnedOffset = if (context != null) AestheticMemory.getLearnedCutOffsetSec(context) else 0f
        val music = current.musicPlan.musicItem
        val bpm = (music?.bpm ?: 115f).coerceIn(70f, 170f)
        val beatLen = 60f / bpm

        // ===== STAGE 1: 章節分站與 5 大題材配方規劃 (v9.0 Unified Engine — Legacy v6 Dual-Loop Removed!) =====
        onStage(ReviewStageUpdate(1, 1, "1. 章節故事與題材配方規劃", "嚴守「${current.theme.label}」配方＋分站章節大→中→特語法..."))
        val clustered = MediaAnalyzer.clusterScenes(rawUsable)

        val highBpmFactor = when {
            bpm >= 132f && current.pacingDensity in setOf(PacingDensity.ULTRA_SLOW, PacingDensity.RELAXED, PacingDensity.BALANCED) -> 1.85f
            bpm >= 132f && current.pacingDensity == PacingDensity.DYNAMIC -> 1.35f
            else -> 1.0f
        }
        val beatDensityFactor = when (current.beatCutMode) {
            BeatCutMode.SMOOTH -> 1.25f
            BeatCutMode.DRUM_HITS -> 0.98f
            BeatCutMode.DYNAMIC_STUTTER -> 0.95f
            BeatCutMode.RAPID_BURST -> 0.72f
        }
        val estAvgSec = if (music != null) {
            (beatLen * current.pacingDensity.beatsPerCut * highBpmFactor * beatDensityFactor).coerceIn(1.45f, 5.5f)
        } else {
            (current.theme.avgClipSec * current.pacingDensity.multiplier * beatDensityFactor).coerceIn(1.50f, 5.2f)
        }
        val lockedClips = current.clips.filter { it.locked || it.lockLevel == com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER || it.bypassSelfReview }
        val lockedDur = lockedClips.sumOf { it.playDurationSec.toDouble() }.toFloat()
        val remainingDur = (targetSec - lockedDur).coerceAtLeast(6f)
        val targetNewClips = (remainingDur / estAvgSec).roundToInt().coerceIn(3, 60)

        val lockedVideoIds = lockedClips.map { it.videoId }.toSet()
        val prevSoftVideoIds = if (current.variationSeed > 0) {
            current.clips.filter { !it.locked && it.lockLevel != com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER }.map { it.videoId }.toSet()
        } else emptySet()
        val plan = ChapterStoryPlanner.planNarrative(
            clusteredSelects = clustered.filter { it.videoId !in lockedVideoIds || it.mustInclude },
            theme = current.theme,
            hookStyle = current.hookStyle,
            peopleFocusBias = current.peopleFocusBias,
            targetClipCount = targetNewClips,
            variationSeed = current.variationSeed,
            highlightOrderBias = current.highlightOrderBias,
            previousVideoIds = prevSoftVideoIds,
            targetAspectRatio = current.aspectRatio,
            musicItem = music,
            musicStartOffsetSec = current.musicPlan.startOffsetSec,
            targetDurationSec = targetSec
        )

        // ===== STAGE 2: 建置時間軸＋Auto-Remix＋轉場策略 =====
        onStage(ReviewStageUpdate(2, 1, "2. 音樂四幕映射與時間軸組裝", plan.directorSummary))
        val recipe = ChapterStoryPlanner.recipeFor(current.theme)
        val favTrans = context?.let { AestheticMemory.getPreferredTransitions(it) }.orEmpty()
        val peakTrans = (favTrans + listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve")).distinct()
        val calmTrans = listOf("cross_dissolve", "blend_dream_blur", "blend_luma")

        // v12.0 FPS-Aware Speed-Ramp Restraint:
        // Strongly prefer 60/120fps high-frame-rate clips for buttery-smooth hero_slowmo (avoid stutter on 30fps)!
        val hasHighFpsSupply = plan.orderedClips.any { it.captureFps >= 48f }
        val maxAutoRamps = max(2, (targetSec / 22f).roundToInt()).coerceAtMost(4)
        var autoRampUsed = 0

        val builtClips = plan.orderedClips.mapIndexed { idx, sel ->
            val actLbl = plan.actLabels.getOrElse(idx) { "第2幕 探索" }
            val desiredSpan = when {
                idx == 0 -> min(2.6f, estAvgSec)
                idx == plan.orderedClips.lastIndex -> max(3.2f, estAvgSec * 1.25f)
                else -> estAvgSec
            }.coerceIn(1.2f, sel.sourceDurationSec.coerceAtLeast(1.2f))

            val (ni, no) = computePeakCenteredWindow(
                sourceDur = sel.sourceDurationSec,
                origIn = sel.inSec,
                origOut = sel.outSec,
                peakSec = sel.peakSec,
                desiredSpan = desiredSpan,
                minSpan = 1.0f,
                stableIn = sel.stableInSec,
                stableOut = sel.stableOutSec,
                coreStart = sel.coreStartSec,
                coreEnd = max(sel.coreEndSec, sel.actionHoldEndSec)
            )
            val transIn = when {
                idx == 0 -> "hard_cut"
                sel.foregroundWipeSec >= 0f -> "hard_cut" // v10.2 Depth V2 Natural Foreground Wipe Seamless Cut!
                current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.CINEMATIC_DISSOLVE -> calmTrans[idx % calmTrans.size]
                idx == plan.orderedClips.lastIndex -> "cross_dissolve"
                idx % 3 == 0 -> peakTrans[idx % peakTrans.size]
                else -> "hard_cut"
            }
            val autoRamp = when {
                !current.speedRampEnabled || autoRampUsed >= maxAutoRamps -> "none"
                hasHighFpsSupply && sel.captureFps < 48f -> "none" // v12.0 Keep 30fps smooth when 60/120fps clips exist!
                idx > 0 && idx < plan.orderedClips.lastIndex &&
                    (sel.hasActionPose || sel.audioSceneTag == "laughter" || sel.captureFps >= 55f) &&
                    (no - ni) >= 2.2f -> {
                    autoRampUsed++
                    "hero_slowmo"
                }
                else -> "none"
            }
            val baseAudioGain = when {
                sel.windClippedNoise || sel.audioSceneTag == "wind_noise" -> 0.0f // v14.0 Axis 7 Wind/Clipping Guard!
                sel.nativeAudioPriority -> 0.95f                                  // v14.0 Axis 7 Native Audio Hero (cheer/countdown/speech)!
                sel.audioSceneTag == "laughter" || sel.exclamationSec >= 0f -> if (recipe.keepAudioPriority) 0.95f else 0.78f
                sel.hasSpeech -> if (recipe.keepAudioPriority) 0.92f else 0.75f
                sel.audioSceneTag == "nature" -> 0.65f
                else -> if (recipe.keepAudioPriority) 0.60f else 0.38f
            }
            val keepOrigAudio = !sel.windClippedNoise && baseAudioGain > 0.05f
            val autoPanStartX = if (current.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16) {
                ((0.5f - sel.focusStartX) * 0.65f).coerceIn(-0.35f, 0.35f)
            } else 0f
            val autoPanEndX = if (current.aspectRatio == com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16) {
                ((0.5f - sel.focusEndX) * 0.65f).coerceIn(-0.35f, 0.35f)
            } else 0f

            TimelineClip(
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
                speed = 1.0f,
                speedRamp = autoRamp,
                colorTag = sel.colorTag,
                rollType = sel.rollType,
                shotScale = sel.shotScale,
                lightingMood = sel.lightingMood,
                hasPeople = sel.hasPeople,
                hasSpeech = sel.hasSpeech,
                personRole = sel.personRole,
                subjectType = sel.subjectType,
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
                actLabel = actLbl,
                reason = plan.directorSummary,
                transitionIn = transIn,
                keepOriginalAudio = keepOrigAudio,
                originalAudioGain = baseAudioGain,
                subtitleText = if (sel.detectedSignText.isNotBlank()) "📍 ${sel.detectedSignText}" else "",
                clipTopSummary = sel.clipTopSummary,
                faceExpressionLabel = sel.faceExpressionLabel,
                nimaScore10 = sel.nimaScore10,
                foregroundWipeSec = sel.foregroundWipeSec,
                isBokeh = sel.isBokeh,
                captureFps = sel.captureFps,
                isHdr10Bit = sel.isHdr10Bit,
                geoSpotName = sel.geoSpotName,
                headYawDeg = sel.headYawDeg,
                subjectTopY = sel.subjectTopY,
                isBacklitDarkSubject = sel.isBacklitDarkSubject,
                exposure = if (sel.isBacklitDarkSubject && sel.envProfile != "SILHOUETTE_ART") 0.08f else 0f,
                // v14.0 10-Axis Full-Chain Wiring onto TimelineClip!
                faceAreaRatio = sel.faceAreaRatio,
                personBehaviorTag = sel.personBehaviorTag,
                isGroupHero = sel.isGroupHero,
                isAnimalHero = sel.isAnimalHero,
                emotionalEnergy = sel.emotionalEnergy,
                storyRole = sel.storyRole,
                trajectoryType = sel.trajectoryType,
                minReadabilitySec = sel.minReadabilitySec,
                isAwkwardExpr = sel.isAwkwardExpr,
                audioCutFitness = sel.audioCutFitness,
                nativeAudioPriority = sel.nativeAudioPriority,
                windClippedNoise = sel.windClippedNoise,
                siblingGroupId = sel.siblingGroupId,
                tripUniqueness = sel.tripUniqueness,
                isStepProgression = sel.isStepProgression,
                envProfile = sel.envProfile,
                captureGrammar = sel.captureGrammar,
                dayIndex = sel.dayIndex,
                thumbnail = sel.thumbnail
            )
        }.toMutableList()

        // Re-insert user Hard-Locked / custom solid-gradient cards at their original relative positions
        val lockedIndexed = current.clips.mapIndexedNotNull { idx, c ->
            if (c.locked || c.lockLevel == com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER || c.bypassSelfReview) idx to c else null
        }
        lockedIndexed.forEach { (origIdx, lc) ->
            val pos = origIdx.coerceIn(0, builtClips.size)
            builtClips.add(pos, lc)
        }

        var workingDoc = current.copy(clips = builtClips, directorNote = plan.directorSummary)
        val primarySong = workingDoc.musicPlan.musicItem
        if (workingDoc.autoRemixMusicEnabled && workingDoc.musicPlan.segments.isEmpty() && primarySong != null) {
            val remixSegs = MusicAnalyzerV7.buildAutoRemixSegments(primarySong, targetSec)
            if (remixSegs.isNotEmpty()) {
                workingDoc = workingDoc.copy(musicPlan = workingDoc.musicPlan.copy(segments = remixSegs))
            }
        }

        // ===== STAGE 3: v10.2 強制全域 DP 對拍起跑線（徹底消滅 2.8s 等長鏡／95ms 誤差！）=====
        if (workingDoc.musicPlan.musicItem != null || workingDoc.musicPlan.segments.isNotEmpty()) {
            val baseDp = BeatCutPlannerV7.planGlobalBeatCuts(workingDoc, musicList, targetSec, learnedOffset)
            if (baseDp.alignedCuts > 0) {
                workingDoc = baseDp.timeline
                // v10.2 Couple S-tier Vocal Surge / Drop cuts directly with restrained hero_slowmo (<= maxAutoRamps)!
                if (workingDoc.speedRampEnabled) {
                    val cues = BeatCutPlannerV7.buildTimelineCues(workingDoc, musicList, targetSec)
                    var curT = 0f
                    var usedR = workingDoc.clips.count { it.speedRamp != "none" }
                    val coupled = workingDoc.clips.mapIndexed { i, cl ->
                        val endT = curT + cl.playDurationSec
                        curT = endT
                        if (usedR < maxAutoRamps && cl.speedRamp == "none" && i > 0 && i < workingDoc.clips.lastIndex && cl.playDurationSec >= 2.0f) {
                            val hitVocalOrDrop = cues.any { (it.kind == "vocal_surge" || it.kind == "drop") && abs(it.timeSec - endT) <= 0.14f }
                            if (hitVocalOrDrop) {
                                usedR++
                                cl.copy(speedRamp = "hero_slowmo")
                            } else cl
                        } else cl
                    }
                    workingDoc = workingDoc.copy(clips = coupled)
                }
            }
        }

        // ===== STAGE 4-6: v14.0 10軸全息DNA × 13引擎全艦隊 × 20輪病灶手術刀衝刺 95+ 分閉環自評 =====
        onStage(ReviewStageUpdate(4, 1, "4. v14.0 10軸全息DNA 病灶手術刀自評", "目標 95+ 分｜同胞去重、嚴格順敘、情緒對位與呼吸曲線..."))
        val v9Outcome = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = workingDoc,
            allSelects = clustered,
            musicList = musicList,
            targetSec = targetSec,
            learnedCutOffsetSec = learnedOffset,
            maxRounds = 20
        )

        val diag = v9Outcome.report
        onStage(
            ReviewStageUpdate(
                stage = 6,
                round = v9Outcome.rounds,
                title = "6. v14.0 導演審片完畢（${v9Outcome.score} / 100 分）",
                detail = "${plan.directorSummary}｜卡點誤差 ${diag.avgCutErrorMs}ms · 動作完整 ${diag.actionIntactPct}%",
                score = v9Outcome.score,
                loopedBack = false
            )
        )

        val v9Summary = "卡點誤差${diag.avgCutErrorMs}ms·S級${diag.sTierHitRatePct}%·動作完整${diag.actionIntactPct}%·色彩流${diag.colorMoodFlowPct}%"
        val finalReport = "🧠 v14.0 10軸×13引擎閉環 ${v9Outcome.score}/100分（${v9Outcome.rounds}/20輪）｜$v9Summary"
        return v9Outcome.timeline.copy(
            reviewScore = v9Outcome.score,
            reviewRounds = v9Outcome.rounds,
            directorNote = plan.directorSummary,
            ratioReport = finalReport,
            reviewAuditLog = v9Outcome.auditLog.takeLast(16),
            diagnosticReport = diag
        )
    }
}
