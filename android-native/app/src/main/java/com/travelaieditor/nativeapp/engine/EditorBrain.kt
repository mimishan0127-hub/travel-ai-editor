package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import com.travelaieditor.nativeapp.model.TransitionStrategy
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Full 4-Stage Pro-Editor Brain (Strict Chronological Time + GPS Location Chapters Edition):
 * - Stage 1: Time + GPS Location Chapter Clustering (never jumps back and forth between landmarks!)
 * - Stage 2: Proportional Chapter Coverage + Shot-Scale Progression (Wide -> Medium -> Close-Up)
 * - Stage 3: Dual-Curve Alignment (Real Music Energy Curve x Visual Motion Energy) + Beat-Snap
 * - Stage 4: Local Aesthetic Memory taste bias + Ending Lingering Protection
 */
object EditorBrain {

    private fun chronoComparator(): Comparator<SelectClip> =
        compareBy<SelectClip> { if (it.capturedAtMs > 0L) 0 else 1 }
            .thenBy { it.capturedAtMs }
            .thenBy { it.displayName.lowercase(Locale.US) }
            .thenBy { it.inSec }

    fun generateTimeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>
    ): TimelineDoc {
        val rawUsable = selects.filter { !it.excluded }
        if (rawUsable.isEmpty()) return current

        // Always re-cluster in strict chronological Time + GPS order before scheduling!
        val clusteredUsable = MediaAnalyzer.clusterScenes(rawUsable)

        val targetSec = current.targetDurationSec.coerceIn(10, 300).toFloat()
        val baseClipSec = current.theme.avgClipSec * current.pacingDensity.multiplier

        val lockedClips = current.clips.filter { it.locked }
        val lockedSelectIds = lockedClips.map { it.selectId }.toSet()
        val lockedDurSec = lockedClips.sumOf { it.playDurationSec.toDouble() }.toFloat()

        val remainingBudgetSec = (targetSec - lockedDurSec).coerceAtLeast(0f)
        val estimatedSlotCount = max(1, (remainingBudgetSec / max(1.4f, baseClipSec)).toInt())

        val candidates = clusteredUsable.filter { it.id !in lockedSelectIds }
        val chosenSelects = mutableListOf<SelectClip>()

        // 1. Always include user's ★ Must-Include clips first
        val mustList = candidates.filter { it.mustInclude }
        chosenSelects.addAll(mustList)
        val mustIds = mustList.map { it.id }.toSet()

        // 2. Group remaining candidates by chronological Time+GPS Chapter (sceneGroupId)
        val chapterOrder = candidates.map { it.sceneGroupId }.distinct()
        val byChapter = candidates.filter { it.id !in mustIds }.groupBy { it.sceneGroupId }

        // Pick best shots round-robin across chronological chapters so EVERY landmark is fairly represented
        // without over-stuffing one spot or scrambling time order!
        val chapterQueues = chapterOrder.associateWith { gid ->
            (byChapter[gid] ?: emptyList()).sortedByDescending { cand ->
                var score = cand.qualityScore * 1.3f
                if (cand.hasPeople && current.theme == ContentTheme.FRIENDS_HANGOUT) score += 0.45f
                if (context != null) score += AestheticMemory.getTagBoost(context, cand.colorTag)
                score
            }.toMutableList()
        }

        val usedVideos = chosenSelects.map { it.videoId }.toMutableSet()
        var round = 0
        while (chosenSelects.size < estimatedSlotCount) {
            var addedThisRound = false
            for (gid in chapterOrder) {
                if (chosenSelects.size >= estimatedSlotCount) break
                val q = chapterQueues[gid] ?: continue
                if (q.isEmpty()) continue
                // Prefer a clip from a video we haven't used yet, and vary ShotScale within the chapter
                val lastInChapter = chosenSelects.lastOrNull { it.sceneGroupId == gid }
                val pickIdx = q.indexOfFirst { it.videoId !in usedVideos && it.shotScale != lastInChapter?.shotScale }
                    .takeIf { it >= 0 }
                    ?: q.indexOfFirst { it.videoId !in usedVideos }.takeIf { it >= 0 }
                    ?: 0
                val pickedSel = q.removeAt(pickIdx)
                chosenSelects.add(pickedSel)
                usedVideos.add(pickedSel.videoId)
                addedThisRound = true
            }
            if (!addedThisRound) break
            round++
        }

        // 3. STRICT CHRONOLOGICAL ORDERING (Time Stamp -> Filename -> InSec)!
        val orderedSelects = chosenSelects.sortedWith(chronoComparator()).toMutableList()

        // Honor HookStyle ONLY for the opening hook clip (while keeping the rest strictly chronological!)
        when (current.hookStyle) {
            HookStyle.CHRONOLOGICAL -> {
                // 100% pure chronological order from start to finish!
            }
            HookStyle.VISUAL -> {
                // Flashback Hero Hook: move the #1 highest-scoring RED/Hero shot to Clip #1, rest stay chronological
                val heroIdx = orderedSelects.indices.maxByOrNull { i ->
                    val c = orderedSelects[i]
                    c.qualityScore + if (c.colorTag == ColorTag.RED) 0.4f else 0f
                } ?: 0
                if (heroIdx > 0) {
                    val hero = orderedSelects.removeAt(heroIdx)
                    orderedSelects.add(0, hero)
                }
            }
            HookStyle.ESTABLISHING_WIDE -> {
                // Start with the earliest Wide Establishing shot if available in the first 30% of the trip
                val earlyLimit = max(1, orderedSelects.size / 3)
                val wideIdx = (0 until earlyLimit).firstOrNull { orderedSelects[it].shotScale == ShotScale.WIDE }
                if (wideIdx != null && wideIdx > 0) {
                    val wide = orderedSelects.removeAt(wideIdx)
                    orderedSelects.add(0, wide)
                }
            }
            else -> {
                // All other styles still preserve chronological travel progression
            }
        }

        // 4. Build TimelineClips with 5-Act labels, Music Energy Curve duration shaping, & Dual-Blend Transitions
        val music = current.musicPlan.musicItem
        val musicOffset = current.musicPlan.startOffsetSec
        val energyCurve = music?.energyCurve ?: emptyList()

        val peakTrans = listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve", "blend_luma")
        val calmTrans = listOf("cross_dissolve", "blend_dream_blur", "blend_luma")

        val picked = mutableListOf<TimelineClip>()
        picked.addAll(lockedClips)
        var accumSec = lockedDurSec
        var prevEnergy = 0.4f
        var prevChapterId = picked.lastOrNull()?.sceneGroupId ?: -1

        orderedSelects.forEachIndexed { idx, sel ->
            if (accumSec >= targetSec + 1.5f && !sel.mustInclude) return@forEachIndexed
            val progress = (accumSec / targetSec).coerceIn(0f, 1f)
            val actIdx = when {
                progress < 0.18f -> 1
                progress < 0.45f -> 2
                progress < 0.76f -> 3
                progress < 0.90f -> 4
                else -> 5
            }
            val actLabel = when (actIdx) {
                1 -> "第1幕 開場"
                2 -> "第2幕 探索"
                3 -> "第3幕 高潮"
                4 -> "第4幕 呼吸"
                else -> "第5幕 收尾"
            }

            val musicTimeIdx = (musicOffset + accumSec).toInt()
            val musicEnergy = if (energyCurve.isNotEmpty()) {
                energyCurve[musicTimeIdx.coerceIn(0, energyCurve.lastIndex)]
            } else {
                when (actIdx) {
                    1 -> 0.42f; 2 -> 0.55f; 3 -> 0.85f; 4 -> 0.35f; else -> 0.28f
                }
            }

            val energyMod = when {
                idx == orderedSelects.lastIndex -> 1.28f // Ending lingering protection
                actIdx == 1 && current.hookStyle == HookStyle.MONTAGE_TEASER -> 0.70f
                musicEnergy >= 0.72f -> 0.82f
                musicEnergy <= 0.35f -> 1.18f
                else -> 1.0f
            }
            val desiredLen = min(sel.durationSec, max(1.3f, baseClipSec * energyMod))
            val outPt = min(sel.sourceDurationSec, sel.inSec + desiredLen)

            // Transition selection: smoothly bridge chapter changes (landmark -> next landmark) & energy jumps!
            val chapterChanged = prevChapterId > 0 && sel.sceneGroupId != prevChapterId
            val energyJump = musicEnergy - prevEnergy
            val trans = when {
                picked.isEmpty() -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.CINEMATIC_DISSOLVE ->
                    if (chapterChanged || idx % 2 == 0) calmTrans[idx % calmTrans.size] else "hard_cut"
                chapterChanged -> calmTrans[idx % calmTrans.size] // Natural dissolve when moving to a new landmark
                energyJump >= 0.18f -> peakTrans[idx % peakTrans.size]
                else -> "hard_cut"
            }

            val autoRamp = when {
                !current.speedRampEnabled -> "none"
                actIdx == 3 && sel.colorTag == ColorTag.RED && (outPt - sel.inSec) >= 2.2f -> "hero_slowmo"
                trans.contains("whip") || trans.contains("zoom") -> "whip_in_out"
                else -> "none"
            }

            val clip = TimelineClip(
                selectId = sel.id,
                videoId = sel.videoId,
                uri = sel.uri,
                displayName = sel.displayName,
                sourceDurationSec = sel.sourceDurationSec,
                inSec = sel.inSec,
                outSec = (outPt * 10f).toInt() / 10f,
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
                actLabel = actLabel,
                transitionIn = trans,
                keepOriginalAudio = true,
                originalAudioGain = if (sel.hasSpeech) 0.95f else if (sel.colorTag == ColorTag.YELLOW) 0.75f else 0.38f,
                thumbnail = sel.thumbnail
            )
            picked.add(clip)
            accumSec += clip.playDurationSec
            prevEnergy = musicEnergy
            prevChapterId = sel.sceneGroupId
        }

        val uniqueChapters = picked.map { it.sceneGroupId }.filter { it > 0 }.distinct().size
        val orderLabel = if (current.hookStyle == HookStyle.VISUAL) "倒敘神畫面開場 + 全程順敘" else "全程真實拍攝時間＆地點順敘"
        val note = "真人剪輯大腦（$orderLabel）：${uniqueChapters} 個時間/地點景點章節不跳針 + 景別交錯 + 音樂能量對齊（${picked.size} 鏡 / ${"%.1f".format(accumSec)}s）"
        return current.copy(
            lutId = current.lutId.ifBlank { current.emotion.defaultLutId },
            clips = picked,
            directorNote = note
        )
    }

    /**
     * Snap clip cut points to nearest musical beats shifted by musicPlan.startOffsetSec.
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
