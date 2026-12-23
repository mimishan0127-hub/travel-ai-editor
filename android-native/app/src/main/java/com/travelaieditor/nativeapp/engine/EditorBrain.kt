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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Full 4-Stage Pro-Editor Brain (Kotlin Port of Travel AI Editor's PC Engine + Upgraded):
 * - Stage 1: Scene-Group Deduplication & Diversity (never cuts same landmark back-to-back)
 * - Stage 2: 5-Act Cinematic Narrative Arc (Establishing -> Details -> Peak -> Breathing -> Lingering Finale)
 * - Stage 3: Dual-Curve Alignment (Real Music Energy Curve x Visual Motion Energy) + Beat-Snap
 * - Stage 4: Local Aesthetic Memory taste bias + Ending Freeze Protection
 */
object EditorBrain {

    fun generateTimeline(
        context: Context?,
        current: TimelineDoc,
        selects: List<SelectClip>
    ): TimelineDoc {
        val usable = selects.filter { !it.excluded }
        if (usable.isEmpty()) return current

        val targetSec = current.targetDurationSec.coerceIn(10, 300).toFloat()
        val baseClipSec = current.theme.avgClipSec * current.pacingDensity.multiplier

        val lockedClips = current.clips.filter { it.locked }
        val usedSelectIds = lockedClips.map { it.selectId }.toMutableSet()
        val remaining = usable.filter { it.id !in usedSelectIds }.toMutableList()

        val picked = mutableListOf<TimelineClip>()
        picked.addAll(lockedClips)
        var accumSec = picked.sumOf { it.playDurationSec.toDouble() }.toFloat()

        val music = current.musicPlan.musicItem
        val musicOffset = current.musicPlan.startOffsetSec
        val energyCurve = music?.energyCurve ?: emptyList()

        var lastSceneGroup = picked.lastOrNull()?.sceneGroupId ?: -1
        var lastShotScale: ShotScale? = picked.lastOrNull()?.shotScale
        var maxLightOrder = picked.lastOrNull()?.lightingMood?.order ?: 1
        var consecutiveFastShots = 0
        val sceneUseCounts = mutableMapOf<Int, Int>()
        picked.forEach { sceneUseCounts[it.sceneGroupId] = (sceneUseCounts[it.sceneGroupId] ?: 0) + 1 }

        val peakTrans = listOf("blend_whip_left", "blend_zoom_in", "blend_light_leak", "cross_dissolve", "blend_luma")
        val calmTrans = listOf("cross_dissolve", "blend_dream_blur", "blend_luma")
        var stepIdx = 0
        var prevEnergy = 0.4f

        while (accumSec < targetSec - 0.7f && remaining.isNotEmpty()) {
            val progress = (accumSec / targetSec).coerceIn(0f, 1f)
            val actIdx = when {
                progress < 0.18f -> 1 // Act 1: Hook / Establishing
                progress < 0.45f -> 2 // Act 2: Journey & Details
                progress < 0.76f -> 3 // Act 3: Climax / Highlight
                progress < 0.90f -> 4 // Act 4: Breathing Space
                else -> 5             // Act 5: Lingering Finale
            }
            val actLabel = when (actIdx) {
                1 -> "第1幕 開場"
                2 -> "第2幕 探索"
                3 -> "第3幕 高潮"
                4 -> "第4幕 呼吸"
                else -> "第5幕 收尾"
            }

            // Sample real music energy at this timeline moment
            val musicTimeIdx = (musicOffset + accumSec).toInt()
            val musicEnergy = if (energyCurve.isNotEmpty()) {
                energyCurve[musicTimeIdx.coerceIn(0, energyCurve.lastIndex)]
            } else {
                when (actIdx) {
                    1 -> 0.42f
                    2 -> 0.55f
                    3 -> 0.85f
                    4 -> 0.35f
                    else -> 0.28f
                }
            }

            // Score every candidate clip using 4-stage director criteria
            var bestIdx = 0
            var bestScore = Float.NEGATIVE_INFINITY
            val wantRoll = if (actIdx == 3) "A" else if (stepIdx % 2 == 0) "B" else "A"

            for (i in remaining.indices) {
                val cand = remaining[i]
                var s = cand.qualityScore * 1.2f

                // Must-include massive priority
                if (cand.mustInclude) s += 3.0f

                // Stage 1: Scene-group deduplication (penalize immediate repeat or overused landmark)
                if (cand.sceneGroupId > 0 && cand.sceneGroupId == lastSceneGroup) s -= 1.35f
                val usedCnt = sceneUseCounts[cand.sceneGroupId] ?: 0
                s -= usedCnt * 0.32f

                // Real Filmmaking Grammar A: Shot Scale Progression (avoid Wide->Wide or CloseUp->CloseUp)
                if (lastShotScale != null) {
                    if (cand.shotScale == lastShotScale) s -= 0.45f
                    else if (lastShotScale == ShotScale.WIDE && cand.shotScale == ShotScale.MEDIUM) s += 0.32f
                    else if (lastShotScale == ShotScale.MEDIUM && cand.shotScale == ShotScale.CLOSE_UP) s += 0.35f
                } else if (actIdx == 1 && cand.shotScale == ShotScale.WIDE) {
                    s += 0.45f // Open with Wide establishing shot
                }

                // Real Filmmaking Grammar B: Natural Time-of-Day Lighting Flow (Day -> Sunset -> Night)
                val targetLightOrder = 1f + progress * 3f
                val lightDist = abs(cand.lightingMood.order - targetLightOrder)
                s += (1.5f - lightDist).coerceAtLeast(-0.5f) * 0.25f
                if (cand.lightingMood.order < maxLightOrder - 1) s -= 0.35f // Avoid jarring Night -> Noon jump

                // Real Filmmaking Grammar C: 3:1 Breathing Cadence (after 3 dynamic shots, reward a calm breather)
                if (consecutiveFastShots >= 3) {
                    s += (1f - cand.motionScore) * 0.70f
                }

                // Real Filmmaking Grammar D: Human Presence Emotional Anchor
                if (cand.hasPeople && (actIdx == 2 || actIdx == 3)) {
                    s += if (current.theme == ContentTheme.FRIENDS_HANGOUT) 0.55f else 0.28f
                }

                // Stage 2: 5-Act Narrative Arc + HookStyle
                when (actIdx) {
                    1 -> when (current.hookStyle) {
                        HookStyle.CHRONOLOGICAL -> s += (1f - i.toFloat() / max(1, remaining.size)) * 0.9f
                        HookStyle.ESTABLISHING_WIDE -> if (cand.colorTag == ColorTag.BLUE) s += 0.95f
                        HookStyle.VISUAL -> if (cand.colorTag == ColorTag.RED) s += 1.0f
                        HookStyle.MONTAGE_TEASER -> s += cand.motionScore * 0.7f + cand.qualityScore * 0.5f
                        HookStyle.STORY -> if (cand.colorTag == ColorTag.YELLOW) s += 0.85f
                        HookStyle.ASMR -> s += (1f - cand.motionScore) * 0.7f
                    }
                    2 -> {
                        if (cand.colorTag == ColorTag.GREEN || cand.colorTag == ColorTag.BLUE) s += 0.45f
                        if (cand.rollType == wantRoll) s += 0.30f
                    }
                    3 -> {
                        if (cand.colorTag == ColorTag.RED || cand.colorTag == ColorTag.YELLOW) s += 0.75f
                        if (cand.rollType == "A") s += 0.35f
                    }
                    4 -> {
                        if (cand.colorTag == ColorTag.BLUE) s += 0.60f
                        s += (1f - cand.motionScore) * 0.45f // Calm breathing space
                    }
                    5 -> {
                        // Ending lingering protection: calm, high quality
                        s += (1f - cand.motionScore) * 0.65f + cand.qualityScore * 0.5f
                    }
                }

                // Stage 3: Dual-Curve Alignment (Music Energy x Visual Motion Energy)
                val curveMatch = 1f - abs(cand.motionScore - musicEnergy)
                s += curveMatch * 0.65f

                // Stage 4: Local Aesthetic Memory taste bias
                if (context != null) {
                    s += AestheticMemory.getTagBoost(context, cand.colorTag)
                }

                if (s > bestScore) {
                    bestScore = s
                    bestIdx = i
                }
            }

            val sel = remaining.removeAt(bestIdx)
            lastSceneGroup = sel.sceneGroupId
            lastShotScale = sel.shotScale
            if (sel.lightingMood.order > maxLightOrder) maxLightOrder = sel.lightingMood.order
            consecutiveFastShots = if (sel.motionScore >= 0.55f) consecutiveFastShots + 1 else 0
            sceneUseCounts[sel.sceneGroupId] = (sceneUseCounts[sel.sceneGroupId] ?: 0) + 1

            // Dynamic clip duration modulated by Music Energy & Act (faster on chorus, longer on finale)
            val energyMod = when {
                actIdx == 5 -> 1.30f // Ending linger protection
                actIdx == 1 && current.hookStyle == HookStyle.MONTAGE_TEASER -> 0.68f
                musicEnergy >= 0.72f -> 0.78f
                musicEnergy <= 0.35f -> 1.20f
                else -> 1.0f
            }
            val desiredLen = min(sel.durationSec, max(1.2f, baseClipSec * energyMod))
            val outPt = min(sel.sourceDurationSec, sel.inSec + desiredLen)

            // Energy-peak transition selection
            val energyJump = musicEnergy - prevEnergy
            val trans = when {
                picked.isEmpty() -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.CINEMATIC_DISSOLVE ->
                    if (stepIdx % 2 == 0) calmTrans[(stepIdx / 2) % calmTrans.size] else "hard_cut"
                energyJump >= 0.18f || (actIdx == 3 && stepIdx % 3 == 0) ->
                    peakTrans[stepIdx % peakTrans.size]
                actIdx == 4 || actIdx == 5 -> "cross_dissolve"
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
            stepIdx++
        }

        val uniqueGroups = picked.map { it.sceneGroupId }.filter { it > 0 }.distinct().size
        val note = "真人剪輯團隊大腦：${current.theme.label} × ${current.emotion.label}｜${uniqueGroups} 景點分群去重 + 景別跳切(大→中→特) + 日落夜景順流 + 3:1呼吸節奏 + 雙曲線對齊（${picked.size} 鏡 / ${"%.1f".format(accumSec)}s）"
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
