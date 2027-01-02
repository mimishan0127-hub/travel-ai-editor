package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.MusicItem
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
        val rIn = ((inPt * 10f).roundToInt() / 10f).coerceIn(0f, max(0f, sourceDur - 0.1f))
        val rOut = ((finalOut * 10f).roundToInt() / 10f).coerceIn(min(rIn + 0.1f, sourceDur), sourceDur)
        return rIn to rOut
    }

    /**
     * v7.0 Manual 1-click Beat-Snap alignment: delegates directly to BeatCutPlannerV7 Global DP Engine!
     */
    fun snapTimelineToBeats(doc: TimelineDoc, learnedCutOffsetSec: Float = 0f, allMusic: List<MusicItem> = emptyList()): Pair<TimelineDoc, Int> {
        val music = doc.musicPlan.musicItem
        if (doc.clips.isEmpty() || (music == null && doc.musicPlan.segments.isEmpty())) return doc to 0
        val musicList = if (allMusic.isNotEmpty()) allMusic else listOfNotNull(music)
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
        val rawUsable = selects.filter { it.mustInclude || (!it.excluded && it.narrativeRole != "物理隔離" && it.subjectType != com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT) }
        if (rawUsable.isEmpty()) return current

        val targetSec = current.targetDurationSec.coerceIn(10, 1200).toFloat()
        val learnedOffset = if (context != null) AestheticMemory.getLearnedCutOffsetSec(context) else 0f
        val learnedWeights = context?.let { AestheticMemory.getSelfLearnedWeights(it) }
        val learnedPaceMul = if (learnedWeights != null) {
            (learnedWeights.userTrimLengthBias * learnedWeights.durationScaleCorrection).coerceIn(0.86f, 1.16f)
        } else 1.0f
        val music = current.musicPlan.musicItem
        val bpm = (music?.bpm ?: 115f).coerceIn(70f, 200f)
        val beatLen = 60f / bpm

        // ===== STAGE 1: 章節分站與 5 大題材配方規劃 =====
        onStage(ReviewStageUpdate(1, 1, "1. 章節故事與題材配方規劃", "嚴守「${current.theme.label}」配方＋分站章節大→中→特語法..."))
        val personalizedUsable = if (context != null) {
            rawUsable.map { s ->
                val subjB = AestheticMemory.getSubjectBoost(context, s.subjectType, current.theme)
                val tagB = AestheticMemory.getTagBoost(context, s.colorTag)
                val delta = (subjB * 0.14f + tagB * 0.10f).coerceIn(-0.08f, 0.12f)
                if (kotlin.math.abs(delta) > 0.002f) s.copy(aestheticScore = (s.aestheticScore + delta).coerceIn(0.05f, 1.0f)) else s
            }
        } else rawUsable
        val clustered = MediaAnalyzer.clusterScenes(personalizedUsable)

        // Smooth continuous high-BPM scaling (hits ~1.85x at 150 BPM and scales smoothly up to 2.15x at 176-196 BPM!)
        val highBpmFactor = if (bpm > 124f && current.pacingDensity != PacingDensity.MUSIC_DRIVEN) {
            val scale = if (current.pacingDensity == PacingDensity.DYNAMIC) 0.55f else 0.92f
            (1.0f + ((bpm - 124f) / 30f) * scale).coerceIn(1.0f, 2.15f)
        } else 1.0f
        val beatDensityFactor = when (current.beatCutMode) {
            BeatCutMode.SMOOTH -> 1.25f
            BeatCutMode.DRUM_HITS -> 0.98f
            BeatCutMode.DYNAMIC_STUTTER -> 0.95f
            BeatCutMode.RAPID_BURST -> 0.72f
        }
        val estAvgSec = if (music != null) {
            (beatLen * current.pacingDensity.beatsPerCut * highBpmFactor * beatDensityFactor * learnedPaceMul).coerceIn(1.45f, 5.5f)
        } else {
            (current.theme.avgClipSec * current.pacingDensity.multiplier * beatDensityFactor * learnedPaceMul).coerceIn(1.50f, 5.2f)
        }
        val lockedClips = current.clips.filter { it.locked || it.lockLevel == com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER || it.bypassSelfReview }
        val lockedDur = lockedClips.sumOf { it.playDurationSec.toDouble() }.toFloat()
        val remainingDur = (targetSec - lockedDur).coerceAtLeast(6f)
        val targetNewClips = (remainingDur / estAvgSec).roundToInt().coerceIn(3, 76)

        val lockedVideoIds = lockedClips.map { it.videoId }.toSet()
        val prevSoftVideoIds = if (current.variationSeed > 0) {
            current.clips.filter { !it.locked && it.lockLevel != com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER }.map { it.videoId }.toSet()
        } else emptySet()
        val plan = ChapterStoryPlanner.planNarrative(
            // v20.0 Never duplicate a clip that is BOTH locked and mustInclude
            clusteredSelects = clustered.filter { it.videoId !in lockedVideoIds },
            theme = current.theme,
            hookStyle = current.hookStyle,
            peopleFocusBias = current.peopleFocusBias,
            targetClipCount = targetNewClips,
            threeSecShieldEnabled = current.threeSecShieldEnabled,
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
            val prevSel = plan.orderedClips.getOrNull(idx - 1)
            val isChapterOrTimeJump = prevSel != null && (
                prevSel.sceneGroupId != sel.sceneGroupId ||
                    prevSel.dayIndex != sel.dayIndex ||
                    prevSel.lightingMood != sel.lightingMood
                )
            // Restrained Cinema Transition Grammar: crisp hard_cut inside same stop; dissolve/blend across stop/day/lighting jumps!
            val transIn = when {
                idx == 0 -> "hard_cut"
                sel.foregroundWipeSec >= 0f -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.HARD_CUT_FOCUS -> "hard_cut"
                current.transitionStrategy == TransitionStrategy.CINEMATIC_DISSOLVE -> calmTrans[idx % calmTrans.size]
                idx == plan.orderedClips.lastIndex -> "cross_dissolve"
                sel.isWhipPan && current.transitionStrategy != TransitionStrategy.HARD_CUT_FOCUS -> if (sel.panX < 0f) "whip_left" else "whip_right"
                isChapterOrTimeJump -> if (prevSel?.lightingMood != sel.lightingMood) "cross_dissolve" else peakTrans[idx % peakTrans.size]
                else -> "hard_cut"
            }
            val autoRamp = when {
                !current.speedRampEnabled || autoRampUsed >= maxAutoRamps -> "none"
                // v15.0 Restrained Hero Slow-Mo: NEVER put slow-mo on ordinary walking selfies or transit crosswalks!
                // Only high-FPS (>=48fps) Tier-1 Hero clips (aesthetic >= 0.68, not MASK_WALK, not Transit)!
                sel.captureFps < 48f && hasHighFpsSupply -> "none"
                ChapterStoryPlanner.isTransitBroll(sel) || sel.personBehaviorTag == "MASK_WALK" -> "none"
                sel.isWhipPan && idx > 0 && idx < plan.orderedClips.lastIndex && (no - ni) >= 1.4f -> {
                    autoRampUsed++
                    "whip_in_out"
                }
                sel.aestheticScore < 0.68f -> "none"
                idx > 1 && idx < plan.orderedClips.lastIndex &&
                    (sel.hasActionPose || sel.audioSceneTag == "laughter" || sel.trajectoryType == "REVEAL_ARC") &&
                    (no - ni) >= 2.4f -> {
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
                actionStartSec = sel.actionStartSec,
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
                faceCroppedRatio = sel.faceCroppedRatio,
                headCutRatio = sel.headCutRatio,
                forensicNotebook = sel.forensicNotebook,
                microSamples = sel.microSamples,
                root1Entity = sel.root1Entity,
                root2Activity = sel.root2Activity,
                root3Place = sel.root3Place,
                root4Climate = sel.root4Climate,
                root5Intent = sel.root5Intent,
                secondarySubjectType = sel.secondarySubjectType,
                root6NarrativeRole = sel.root6NarrativeRole,
                cognitiveTrunkId = sel.cognitiveTrunkId,
                narrativeRole = sel.narrativeRole,
                cameraGrammarTag = sel.cameraGrammarTag,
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

        // ===== STAGE 3: v16.0 全域 DP 對拍（支援有配樂＋無配樂原音虛擬節拍 Diegetic Rhythm！）=====
        val baseDp = BeatCutPlannerV7.planGlobalBeatCuts(workingDoc, musicList, targetSec, learnedOffset)
        if (baseDp.alignedCuts > 0) {
            workingDoc = baseDp.timeline
            if (workingDoc.speedRampEnabled && (workingDoc.musicPlan.musicItem != null || workingDoc.musicPlan.segments.isNotEmpty())) {
                val cues = BeatCutPlannerV7.buildTimelineCues(workingDoc, musicList, targetSec)
                var curT = 0f
                var usedR = workingDoc.clips.count { it.speedRamp != "none" }
                val coupled = workingDoc.clips.mapIndexed { i, cl ->
                    val endT = curT + cl.playDurationSec
                    curT = endT
                    if (usedR < maxAutoRamps && cl.speedRamp == "none" && i > 1 && i < workingDoc.clips.lastIndex &&
                        cl.playDurationSec >= 2.2f && cl.aestheticScore >= 0.68f && cl.personBehaviorTag != "MASK_WALK" &&
                        !ChapterStoryPlanner.isTransitBroll(cl) && (!hasHighFpsSupply || cl.captureFps >= 48f)
                    ) {
                        val hitVocalOrDrop = cues.any { (it.kind == "vocal_surge" || it.kind == "drop" || it.kind == "big_hit") && abs(it.timeSec - endT) <= 0.14f }
                        if (hitVocalOrDrop) {
                            usedR++
                            cl.copy(speedRamp = "hero_slowmo")
                        } else cl
                    } else cl
                }
                workingDoc = workingDoc.copy(clips = coupled)
            }
        }

        // ===== STAGE 3B: v16.0 剪輯師大腦「出片前 4 維自檢閘門 (Editor Pre-Flight Check)」=====
        // Before handing off to the Gatekeeper Director, the Editor Brain inspects its own rough cut
        // for obvious defects (bloated transit > 2.3s, weak Act-3 climax clip) and self-corrects FIRST!
        workingDoc = runEditorPreFlightCheck(workingDoc, musicList, targetSec, learnedOffset)

        // ===== STAGE 4-6: 雙腦逐幀看片閉環（0.2s預檢 × 0.1s換片精切 × 0.5s全片審片）衝刺 95+ 分 =====
        onStage(ReviewStageUpdate(4, 1, "4. v23.1 導演靈魂大腦 0.5s 全片核對", "目標 95+ 分｜景別遞進豁免、語境反誤殺、0.1s 瑕疵切除與曲式呼吸..."))
        val v9Outcome = SelfReviewEngineV7.runClosedLoopReview(
            initialDoc = workingDoc,
            allSelects = clustered,
            musicList = musicList,
            targetSec = targetSec,
            learnedCutOffsetSec = learnedOffset,
            maxRounds = 20
        )

        val diag = v9Outcome.report
        // v25.0 Close Cross-Project Self-Review Learning Loop:
        // Persist fixed defect codes & 90+ score milestones into AestheticMemory so the Director improves every trip!
        val fixedCodes = v9Outcome.auditLog
            .flatMap { line -> Regex("\b[A-Z]{2,}(?:_[A-Z0-9]+)+\b").findAll(line).map { it.value }.toList() }
            .toSet()
        context?.let { ctx ->
            AestheticMemory.recordSelfReviewLearning(ctx, fixedCodes, v9Outcome.score)
            AestheticMemory.recordDefectLedger(ctx, fixedCodes)
        }
        onStage(
            ReviewStageUpdate(
                stage = 6,
                round = v9Outcome.rounds,
                title = "6. v23.1 導演靈魂大腦蓋章完畢（${v9Outcome.score} / 100 分）",
                detail = "${plan.directorSummary}｜卡點誤差 ${diag.avgCutErrorMs}ms · 動作完整 ${diag.actionIntactPct}%",
                score = v9Outcome.score,
                loopedBack = false
            )
        )

        val v9Summary = "誤差${diag.avgCutErrorMs}ms · S級${diag.sTierHitRatePct}% · 動作${diag.actionIntactPct}% · 色彩${diag.colorMoodFlowPct}%"
        val humanSoulNote = SelfReviewEngineV7.buildHumanDirectorNote(v9Outcome.timeline, diag)
        val finalReport = "🧠 v23.1 導演靈魂 ${v9Outcome.score}/100分（${v9Outcome.rounds}/20輪）｜$v9Summary"
        return v9Outcome.timeline.copy(
            reviewScore = v9Outcome.score,
            reviewRounds = v9Outcome.rounds,
            directorNote = if (humanSoulNote.isNotBlank()) "$humanSoulNote | ${plan.directorSummary}" else plan.directorSummary,
            ratioReport = finalReport,
            reviewAuditLog = v9Outcome.auditLog.takeLast(16),
            diagnosticReport = diag
        )
    }

    /**
     * v16.3 Editor Brain 0.20s Full-Film Pre-Flight Playback Audit + 0.10s Seam Trimmer:
     * Before submitting to the Gatekeeper Director, the Editor Brain watches its own cut at 0.20s steps:
     * 1) Inspects every clip's 0.10s Forensic Micro-Samples inside (inSec..outSec) and auto-trims
     *    any leading/trailing cropped-head or edge-cropped face frames at 0.10s precision!
     * 2) Compresses any bloated empty Transit clip (> 2.35s) down to ~1.8s.
     * 3) Re-runs Global DP beat alignment with 0.10s seam precision if any self-correction was made!
     */
    private fun runEditorPreFlightCheck(
        doc: TimelineDoc,
        musicList: List<com.travelaieditor.nativeapp.model.MusicItem>,
        targetSec: Float,
        learnedOffset: Float
    ): TimelineDoc {
        if (doc.clips.size < 2) return doc
        val mut = doc.clips.toMutableList()
        var fixed = false
        for (i in mut.indices) {
            val c = mut[i]
            if (c.locked || c.lockLevel == com.travelaieditor.nativeapp.model.ClipLockLevel.HARD_USER || c.bypassSelfReview) continue
            // 0.20s Playback Audit -> 0.10s surgical head/tail trim of any cropped-face/head frames!
            if (c.microSamples.isNotEmpty()) {
                val active = c.microSamples.filter { it.tSec in (c.inSec - 0.05f)..(c.outSec + 0.05f) }.sortedBy { it.tSec }
                if (active.size >= 4) {
                    // v20.0 Check ALL 0.1s micro-samples (not step(2)) and guard against inverted intervals!
                    val hasBadAt010s = active.any { it.faceCropped || it.headCut }
                    if (hasBadAt010s) {
                        val cal = MediaAnalyzer.calibrateFramingAndTrim(active, c.inSec, c.outSec, c.peakSec)
                        if ((cal.trimmedHeadBadSec >= 0.20f || cal.trimmedTailBadSec >= 0.20f) && (cal.cleanOutSec - cal.cleanInSec) >= 1.1f) {
                            val newStIn = max(c.stableInSec, cal.cleanInSec).coerceAtMost(cal.cleanOutSec - 0.2f)
                            val newStOut = min(c.stableOutSec, cal.cleanOutSec).coerceAtLeast(newStIn + 0.2f)
                            val newCoreIn = max(c.coreStartSec, cal.cleanInSec).coerceAtMost(cal.cleanOutSec - 0.2f)
                            val newCoreOut = min(c.coreEndSec, cal.cleanOutSec).coerceAtLeast(newCoreIn + 0.2f)
                            mut[i] = c.copy(
                                inSec = cal.cleanInSec,
                                outSec = cal.cleanOutSec,
                                stableInSec = newStIn,
                                stableOutSec = newStOut,
                                peakSec = cal.calibratedPeakSec,
                                coreStartSec = newCoreIn,
                                coreEndSec = newCoreOut,
                                faceCroppedRatio = cal.faceCroppedRatio,
                                headCutRatio = cal.headCutRatio
                            )
                            fixed = true
                            continue
                        }
                    }
                }
            }
            if (i < mut.lastIndex && ChapterStoryPlanner.isTransitBroll(c) && c.playDurationSec > 2.35f) {
                val targetSpan = (1.80f * c.speed.coerceAtLeast(0.5f)).coerceAtMost(c.sourceDurationSec)
                mut[i] = c.copy(outSec = (c.inSec + targetSpan).coerceAtMost(c.sourceDurationSec))
                fixed = true
            }
        }
        if (!fixed) return doc
        val updated = doc.copy(clips = mut)
        val reDp = BeatCutPlannerV7.planGlobalBeatCuts(updated, musicList, targetSec, learnedOffset)
        return if (reDp.alignedCuts > 0) reDp.timeline else updated
    }

    /**
     * v23.0 Unified Clip DNA Module #6: Best Cover / Thumbnail Candidate Selector.
     * Ranks usable selects using NIMA aesthetics, emotional energy, sharp framing,
     * and non-cropped human/landmark presence (zero extra decoding required).
     */
    fun pickTopCoverCandidates(selects: List<SelectClip>, maxCount: Int = 3): List<SelectClip> {
        val pool = selects.filter { !it.excluded && it.durationSec >= 0.8f && it.faceCroppedRatio < 0.45f && it.headCutRatio < 0.45f }
        if (pool.isEmpty()) return selects.filter { !it.excluded }.take(maxCount)
        return pool.sortedByDescending { s ->
            val nima = (s.nimaScore10.coerceIn(0f, 10f) / 10f) * 0.34f
            val energy = s.emotionalEnergy.coerceIn(0f, 1f) * 0.24f
            val sharp = s.subjectClarity.coerceIn(0f, 1f) * 0.16f
            val humanBonus = if (s.faceAreaRatio in 0.03f..0.38f || s.root1Entity == "PROTAGONIST_SOLO" || s.root1Entity == "PROTAGONIST_COUPLE") 0.14f else 0.06f
            val mustBonus = if (s.mustInclude) 0.12f else 0f
            nima + energy + sharp + humanBonus + mustBonus
        }.take(maxCount)
    }
}
