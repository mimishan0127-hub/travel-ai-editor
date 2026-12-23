package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.HookStyle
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
 * 100% Full Parity Port of Travel AI Editor's PC Pro-Editor Brain (All 10 Core Algorithms):
 * 1. Unusable Filter (empty ground, visual clutter, pocket black/blown-out)
 * 2. 45-second Same-Scene Burst Deduplication (keeps single best take per burst)
 * 3. Time + GPS Location Chapter Clustering + Even Chronological Sampling (covers whole day!)
 * 4. Theme-Specific A/B-Roll Body Patterns (TRAVEL_VLOG, FOOD_EXPLORE, FRIENDS_HANGOUT, etc.)
 * 5. Motion Direction Continuity (panX alignment) + Eye-Trace Focus Continuity (focusX/focusY)
 * 6. Audio-Visual Momentum Coupling (Music Energy Curve x Clip Motion Energy)
 * 7. Importance-Weighted Duration Allocation (compress fillers ~1.8s, expand Hero/Final up to 6.5s)
 * 8. Action-to-Settle Payoff Anchoring (anchorToEnd preserves full action completion)
 * 9. Automatic Musical Beat-Grid Snapping right inside AI Director scheduling
 * 10. Cold/Warm Color Temperature Flow Bridging (dip_warm) + Energy-Peak Dual-Blend Transitions
 */
object EditorBrain {

    private fun chronoComparator(): Comparator<SelectClip> =
        compareBy<SelectClip> { if (it.capturedAtMs > 0L) 0 else 1 }
            .thenBy { it.capturedAtMs }
            .thenBy { it.displayName.lowercase(Locale.US) }
            .thenBy { it.inSec }

    private fun eyeTraceDistance(a: SelectClip, b: SelectClip): Float =
        hypot(a.focusX - b.focusX, a.focusY - b.focusY)

    /**
     * PC-Parity 45-Second Burst Deduplication:
     * If multiple takes were filmed within 45s of each other, keep only the best take (unless mustInclude).
     */
    private fun dedupSceneBursts(ordered: List<SelectClip>, burstWindowMs: Long = 45_000L): List<SelectClip> {
        if (ordered.size <= 1) return ordered
        val deduped = mutableListOf<SelectClip>()
        var group = mutableListOf(ordered.first())
        var lastTs = ordered.first().capturedAtMs

        fun flushGroup(grp: List<SelectClip>) {
            val musts = grp.filter { it.mustInclude }
            if (musts.isNotEmpty()) {
                deduped.addAll(musts)
            } else {
                val best = grp.maxByOrNull { it.highlightScore + if (it.endsWithSettle) 0.1f else 0f } ?: grp.first()
                deduped.add(best)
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
        return deduped
    }

    private fun snapDurationToBeats(desiredSec: Float, curTime: Float, beatGrid: List<Float>, bpm: Float): Float {
        val beatLen = 60f / bpm.coerceIn(70f, 170f)
        if (beatGrid.isNotEmpty()) {
            val targetEnd = curTime + desiredSec
            val valid = beatGrid.filter { it > curTime + 0.85f }
            val nearest = valid.minByOrNull { abs(it - targetEnd) }
            if (nearest != null && abs(nearest - targetEnd) <= 0.72f) {
                return ((max(0.95f, nearest - curTime)) * 100f).roundToInt() / 100f
            }
        }
        val twoBeats = beatLen * 2f
        val snapped = max(twoBeats, (desiredSec / twoBeats).roundToInt() * twoBeats)
        return (snapped * 100f).roundToInt() / 100f
    }

    fun generateTimeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>
    ): TimelineDoc {
        val rawUsable = selects.filter { !it.excluded || it.mustInclude }
        if (rawUsable.isEmpty()) return current

        // Stage 1: Chronological Time + GPS + Multi-Day Chapter Clustering + Daily Filter + 45s Burst Deduplication
        val allClustered = MediaAnalyzer.clusterScenes(rawUsable)
        val dayScoped = if (current.dayFilter > 0) {
            allClustered.filter { it.dayIndex == current.dayFilter }.ifEmpty { allClustered }
        } else allClustered
        val deduped = dedupSceneBursts(dayScoped)

        val targetSec = current.targetDurationSec.coerceIn(10, 300).toFloat()
        val flexBudget = targetSec * 1.06f // +6% flexible budget so ending payoff is NEVER cut short!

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
        val energyCurve = music?.energyCurve ?: emptyList()

        fun musicEnergyAt(tSec: Float): Float {
            if (energyCurve.isEmpty()) return 0.5f
            val idx = (musicOffset + tSec).roundToInt().coerceIn(0, energyCurve.lastIndex)
            return energyCurve[idx]
        }

        fun prefScore(s: SelectClip): Float {
            val base = s.highlightScore
            val boost = context?.let { AestheticMemory.getTagBoost(it, s.colorTag) } ?: 0f
            return (base + boost).coerceIn(0f, 1f)
        }

        // Group candidates by chronological Time+GPS chapter
        val chapterIds = candidates.map { it.sceneGroupId }.distinct()
        val chapters: List<List<SelectClip>> = chapterIds.map { gid ->
            candidates.filter { it.sceneGroupId == gid }
        }

        fun pickFromChapter(
            group: List<SelectClip>,
            desiredRoll: String,
            preferSettle: Boolean,
            targetEnergy: Float,
            prevSel: SelectClip?
        ): SelectClip {
            return group.maxByOrNull { g ->
                var v = prefScore(g)
                if (g.mustInclude) v += 2.5f
                if (g.rollType == desiredRoll) v += 0.35f
                if (preferSettle && g.endsWithSettle) v += 0.45f
                // Audio-Visual Momentum Coupling
                v += 0.25f * (1f - abs(targetEnergy - g.motionScore))
                if (prevSel != null) {
                    // Motion Direction Continuity (panX)
                    if (abs(prevSel.panX) > 0.15f && abs(g.panX) > 0.15f) {
                        v += if (prevSel.panX * g.panX > 0f) 0.18f else -0.18f
                    }
                    // Eye-Trace Focus Continuity
                    v -= eyeTraceDistance(prevSel, g) * 0.22f
                    // Shot Scale Variety
                    if (g.shotScale == prevSel.shotScale) v -= 0.16f
                }
                v
            } ?: group.first()
        }

        // Stage 2: Pick Opening Hook (or 3-cut Montage Teaser) according to HookStyle + Theme openingRoll
        val theme = current.theme
        val teaserClips = mutableListOf<SelectClip>()
        val hookClip: SelectClip
        val bodyChapters: List<List<SelectClip>>
        when (current.hookStyle) {
            HookStyle.CHRONOLOGICAL -> {
                hookClip = pickFromChapter(chapters.first(), theme.openingRoll, false, musicEnergyAt(0f), null)
                bodyChapters = chapters.drop(1)
            }
            HookStyle.ESTABLISHING_WIDE -> {
                val early = chapters.take(3).flatten()
                val wides = early.filter { it.shotScale == ShotScale.WIDE || it.rollType == "B" }
                hookClip = (wides.ifEmpty { early }).maxByOrNull { prefScore(it) } ?: early.first()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            HookStyle.VISUAL -> {
                val tops = chapters.map { pickFromChapter(it, "A", true, 0.8f, null) }
                hookClip = tops.maxByOrNull { prefScore(it) + if (it.colorTag == ColorTag.RED) 0.35f else 0f } ?: tops.first()
                bodyChapters = chapters.filter { grp -> grp.none { it.videoId == hookClip.videoId } }
            }
            HookStyle.MONTAGE_TEASER -> {
                val tops = chapters.map { pickFromChapter(it, "A", false, 0.85f, null) }
                    .sortedByDescending { prefScore(it) }
                val picks = tops.take(min(3, tops.size))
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

        // Stage 3: Pick 1 best clip per chapter following Theme bodyPattern + Motion/Eye-Trace Continuity
        var bodyPicks = mutableListOf<SelectClip>()
        var lastPicked = hookClip
        val bodyPattern = theme.bodyPattern
        bodyChapters.forEachIndexed { cIdx, grp ->
            val isLast = cIdx == bodyChapters.lastIndex
            val wantRoll = bodyPattern[cIdx % bodyPattern.size]
            val estT = targetSec * ((cIdx + 1f) / max(1, bodyChapters.size + 1))
            val chosen = pickFromChapter(grp, wantRoll, isLast, musicEnergyAt(estT), lastPicked)
            bodyPicks.add(chosen)
            lastPicked = chosen
        }

        // If we have MORE chapters than slots needed, EVENLY SAMPLE across the ENTIRE day while ALWAYS keeping the final stop & mustInclude!
        val estNeeded = max(4, (targetSec / max(2.2f, beatLen * 5.2f)).roundToInt())
        if (bodyPicks.size > estNeeded + 2) {
            val step = bodyPicks.size.toFloat() / estNeeded
            val sampledIdx = mutableSetOf<Int>()
            for (k in 0 until estNeeded) {
                sampledIdx.add(min(bodyPicks.lastIndex, (k * step).roundToInt()))
            }
            sampledIdx.add(bodyPicks.lastIndex) // Always keep final chronological destination!
            bodyPicks.forEachIndexed { idx, s -> if (s.mustInclude) sampledIdx.add(idx) }
            bodyPicks = sampledIdx.sorted().map { bodyPicks[it] }.toMutableList()
        } else if (bodyPicks.size < estNeeded - 2 && candidates.size > bodyPicks.size + 1) {
            // If few chapters, supplement with additional non-duplicate shots sorted chronologically
            val usedIds = (listOf(hookClip) + bodyPicks).map { it.id }.toMutableSet()
            val extras = candidates.filter { it.id !in usedIds }
                .sortedByDescending { prefScore(it) }
                .take(estNeeded - bodyPicks.size)
            bodyPicks.addAll(extras)
            bodyPicks.sortWith(chronoComparator())
        }

        // Stage 4: Build Timeline with Importance-Weighted Pacing, Beat-Snapping, Action-Completion Anchoring, & Color-Temp Bridging!
        val generated = mutableListOf<TimelineClip>()
        var totalTime = lockedDurSec
        var fastCounter = 0
        val fastBurst = current.emotion.fastBurst
        val peakTrans = listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve", "blend_luma")
        val calmTrans = listOf("cross_dissolve", "blend_dream_blur", "blend_luma")

        fun buildClip(
            sel: SelectClip,
            desiredLen: Float,
            actLabel: String,
            anchorToEnd: Boolean,
            transIn: String,
            reason: String,
            audioBoost: Float = 0f
        ): TimelineClip {
            val avail = sel.durationSec
            val inPt: Float
            val outPt: Float
            // Action-Completion Expansion: allow Hero/Final/Settle shots to expand into source tail up to 7.2s!
            if (anchorToEnd && desiredLen > avail && sel.sourceDurationSec > sel.inSec + 1.5f) {
                outPt = min(sel.sourceDurationSec - 0.15f, max(sel.outSec, sel.inSec + desiredLen))
                inPt = max(0.15f, outPt - min(desiredLen, 7.2f))
            } else if (anchorToEnd && sel.endsWithSettle) {
                val len = min(avail, max(1.1f, desiredLen))
                outPt = sel.outSec
                inPt = max(sel.inSec, outPt - len)
            } else {
                val len = min(avail, max(0.75f, desiredLen))
                inPt = sel.inSec
                outPt = min(sel.sourceDurationSec, inPt + len)
            }
            val autoRamp = when {
                !current.speedRampEnabled -> "none"
                sel.colorTag == ColorTag.RED && (outPt - inPt) >= 2.2f -> "hero_slowmo"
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
                inSec = (inPt * 10f).roundToInt() / 10f,
                outSec = (outPt * 10f).roundToInt() / 10f,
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
                actLabel = actLabel,
                reason = reason,
                transitionIn = transIn,
                keepOriginalAudio = true,
                originalAudioGain = (baseGain + audioBoost).coerceIn(0.15f, 1.0f),
                thumbnail = sel.thumbnail
            )
        }

        // Slot 0: Opening / Hook (skipped if user locked Slot 0!)
        if (!lockedByPos.containsKey(0)) {
            if (current.hookStyle == HookStyle.MONTAGE_TEASER) {
                val allTeasers = listOf(hookClip) + teaserClips
                allTeasers.forEachIndexed { tIdx, tSel ->
                    val tClip = buildClip(
                        sel = tSel,
                        desiredLen = 0.85f,
                        actLabel = "第1幕 快閃預告",
                        anchorToEnd = false,
                        transIn = if (tIdx == 0) "hard_cut" else "blend_whip_left",
                        reason = "快閃精華預告 #${tIdx + 1}"
                    )
                    generated.add(tClip)
                    totalTime += tClip.playDurationSec
                }
            } else {
                val hookDesired = if (current.hookStyle == HookStyle.ASMR) max(3.6f, beatLen * 7f) else beatLen * 6f
                val hookLen = snapDurationToBeats(hookDesired, totalTime, shiftedBeats, bpm)
                val hookTc = buildClip(
                    sel = hookClip,
                    desiredLen = hookLen,
                    actLabel = "第1幕 開場",
                    anchorToEnd = hookClip.endsWithSettle,
                    transIn = "hard_cut",
                    reason = if (current.hookStyle == HookStyle.CHRONOLOGICAL) "自然順敘開場（${theme.label}）" else "黃金開場 Hook（${current.hookStyle.label}）",
                    audioBoost = if (current.hookStyle == HookStyle.ASMR) 0.55f else 0f
                )
                generated.add(hookTc)
                totalTime += hookTc.playDurationSec
            }
        }

        var prevSel = hookClip
        var prevEnergy = musicEnergyAt(0f)

        bodyPicks.forEachIndexed { idx, sel ->
            val remaining = flexBudget - totalTime
            if (remaining < 1.0f && !sel.mustInclude) return@forEachIndexed

            val clipsLeft = max(1, bodyPicks.size - idx)
            val isFinal = idx == bodyPicks.lastIndex
            val progress = (totalTime / max(1f, targetSec)).coerceIn(0f, 1f)
            val isIntro = progress < 0.20f
            val isOutro = progress > 0.82f || clipsLeft <= 2
            val actLabel = when {
                isFinal -> "第5幕 收尾"
                isOutro -> "第4幕 呼吸"
                progress >= 0.45f -> "第3幕 高潮"
                isIntro -> "第1幕 開場"
                else -> "第2幕 探索"
            }

            val hScore = prefScore(sel)
            val isHero = hScore >= 0.72f || sel.mustInclude || sel.hasPeople || sel.endsWithSettle
            val isFiller = !isHero && !isFinal && !isIntro && hScore < 0.62f
            val needBreath = isIntro || isOutro || (sel.rollType == "B" && fastCounter >= fastBurst)

            val curEnergy = musicEnergyAt(totalTime)
            val energyPace = if (current.pacingDensity == PacingDensity.MUSIC_DRIVEN) {
                when { curEnergy < 0.35f -> 1.35f; curEnergy > 0.72f -> 0.72f; else -> 1.0f }
            } else {
                when { curEnergy < 0.35f -> 1.12f; curEnergy > 0.75f -> 0.88f; else -> 1.0f }
            }
            val paceMult = current.pacingDensity.multiplier * energyPace
            val avgNeeded = remaining / clipsLeft.toFloat()

            val desired: Float
            val reason: String
            when {
                isFinal -> {
                    desired = min(remaining, max(avgNeeded, 5.8f))
                    fastCounter = 0
                    reason = "結尾成果定格保護（完整保留動作與餘韻）"
                }
                isFiller -> {
                    desired = min(remaining, max(1.4f, beatLen * 3.5f * paceMult))
                    fastCounter++
                    reason = "精簡過場節奏鏡（壓縮時長把時間留給精華）"
                }
                isHero -> {
                    desired = min(remaining, max(avgNeeded * 1.15f, beatLen * 7.5f * paceMult))
                    fastCounter = 0
                    reason = "高光／完整動作鏡（精彩 ${(hScore * 100).toInt()}分）"
                }
                needBreath -> {
                    desired = min(remaining, max(avgNeeded, beatLen * 6.0f * paceMult))
                    fastCounter = 0
                    reason = "呼吸空景留白（快慢節奏對比）"
                }
                else -> {
                    desired = min(remaining, max(beatLen * 4.0f * paceMult, avgNeeded * 0.92f))
                    fastCounter++
                    reason = "順敘主軸推進（Day ${sel.dayIndex} · 章節 #${sel.sceneGroupId} · 自動踩拍）"
                }
            }

            val snappedLen = min(max(1.0f, remaining), snapDurationToBeats(desired, totalTime, shiftedBeats, bpm))

            // Transition selection: Final dissolve + Energy Peak + Cold/Warm Color Temp Flow + Chapter bridge
            val chapterChanged = sel.sceneGroupId != prevSel.sceneGroupId
            val tempJump = abs(sel.colorTemp - prevSel.colorTemp)
            val energyJump = curEnergy - prevEnergy
            val trans = when {
                isFinal -> "cross_dissolve"
                current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.CINEMATIC_DISSOLVE ->
                    if (needBreath || chapterChanged || idx % 2 == 0) calmTrans[idx % calmTrans.size] else "hard_cut"
                energyJump >= 0.18f -> peakTrans[idx % peakTrans.size]
                tempJump >= 0.14f -> "dip_warm"
                chapterChanged -> calmTrans[idx % calmTrans.size]
                else -> "hard_cut"
            }

            val tc = buildClip(
                sel = sel,
                desiredLen = snappedLen,
                actLabel = actLabel,
                anchorToEnd = isFinal || isHero || sel.endsWithSettle,
                transIn = trans,
                reason = reason
            )
            generated.add(tc)
            totalTime += tc.playDurationSec
            prevSel = sel
            prevEnergy = curEnergy
        }

        // Re-insert locked clips at their EXACT original timeline positions (PC locked_by_pos parity!)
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
        // Append any locked clips whose original index exceeded totalSlots
        lockedByPos.entries.sortedBy { it.key }.forEach { (pos, c) ->
            if (pos >= totalSlots) picked.add(c)
        }
        val finalTotalTime = picked.sumOf { it.playDurationSec.toDouble() }.toFloat()

        val uniqueChapters = picked.map { it.sceneGroupId }.filter { it > 0 }.distinct().size
        val uniqueDays = dayScoped.map { it.dayIndex }.distinct().size
        val dayStr = if (current.dayFilter > 0) "只剪 Day ${current.dayFilter} · " else if (uniqueDays > 1) "${uniqueDays} 天行程 · " else ""
        val note = "完整電腦版 10 大演算法大腦：${theme.label}｜$dayStr${uniqueChapters} 景點章節全程均勻順敘 + 45秒連拍去重 + 空地雜景過濾 + 運鏡/Eye-Trace連貫 + 動作定格保護 + 自動踩拍（${picked.size} 鏡 / ${"%.1f".format(finalTotalTime)}s）"
        return current.copy(
            lutId = current.lutId.ifBlank { current.emotion.defaultLutId },
            clips = picked,
            directorNote = note
        )
    }

    /**
     * Manual 1-click Beat-Snap alignment for user-tweaked timelines.
     */
    fun snapTimelineToBeats(doc: TimelineDoc): Pair<TimelineDoc, Int> {
        val music = doc.musicPlan.musicItem ?: return doc to 0
        if (doc.clips.isEmpty() || music.beats.isEmpty()) return doc to 0

        val offset = doc.musicPlan.startOffsetSec
        val shiftedBeats = music.beats.map { it - offset }.filter { it >= 0.3f }
        if (shiftedBeats.isEmpty()) return doc to 0

        var cursor = 0f
        var snapped = 0
        val updatedClips = doc.clips.map { clip ->
            val spd = clip.speed.coerceAtLeast(0.5f)
            val idealEnd = cursor + clip.playDurationSec
            val nearest = shiftedBeats.minByOrNull { abs(it - idealEnd) } ?: idealEnd
            var newClip = clip
            if (abs(nearest - idealEnd) <= 0.55f) {
                val newPlayDur = nearest - cursor
                if (newPlayDur >= 1.0f) {
                    val newOut = min(clip.sourceDurationSec - 0.05f, clip.inSec + newPlayDur * spd)
                    val roundedOut = (newOut * 100f).toInt() / 100f
                    if (roundedOut >= clip.inSec + 0.8f && abs(roundedOut - clip.outSec) >= 0.05f) {
                        newClip = clip.copy(outSec = roundedOut)
                        snapped++
                    }
                }
            }
            cursor += newClip.playDurationSec
            newClip
        }
        return doc.copy(clips = updatedClips) to snapped
    }
}
