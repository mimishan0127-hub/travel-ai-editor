package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.ClipKind
import com.travelaieditor.nativeapp.model.ClipLockLevel
import com.travelaieditor.nativeapp.model.CutCueTier
import com.travelaieditor.nativeapp.model.DiagnosticReport
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.SubjectType
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v7.0 Closed-Loop Self-Review & Self-Evolving Engine (Zero User Friction):
 * 1. Computes 10 Objective Diagnostic Metrics (DiagnosticReport):
 *    - Avg Cut Error (ms), S/A Tier Hit Rate, Visual-Music Energy Correlation,
 *      Action-Completion Integrity, Vocal Mid-Cuts, Adjacent Semantic Duplicates,
 *      Shot Scale Variety, Eye/Pan Continuity, Color-Mood Flow, Breathing Rhythm Contrast.
 * 2. Strict Hard-Lock vs Soft-Lock protection: user-edited clips (locked || HARD_USER) are NEVER touched!
 * 3. Multi-Scale Beam Search (4 Structural Mutation Candidates per round):
 *    - Candidate A: Global DP Beat-Cut Re-Plan (BeatCutPlannerV7)
 *    - Candidate B: Weakest / Duplicate Clip Swap Mutation
 *    - Candidate C: Same-Chapter Scale + Color-Mood + Eye-Trace Reorder Mutation
 *    - Candidate D: Action-Completion Recovery + Pre-Drop Breathing Polish
 * 4. Monotonic Guard + Taboo Set + Honest Convergence Stop Diagnosis.
 */
object SelfReviewEngineV7 {

    /**
     * v24.1 Golden Beat Cue Shield: lets 20-round Self-Review hear MusicAnalyzerV7's
     * hits ("咚咚咚"), dynamicShiftPoints (sudden loud/soft), pauseStutterPoints, and strongDownbeats!
     */
    fun isProtectedGoldenBeatCue(tSec: Float, music: MusicItem?, tolSec: Float = 0.14f): Boolean {
        if (music == null) return false
        return music.phrasePoints.any { kotlin.math.abs(it - tSec) <= tolSec } ||
            music.dynamicShiftPoints.any { kotlin.math.abs(it - tSec) <= tolSec } ||
            music.pauseStutterPoints.any { kotlin.math.abs(it - tSec) <= tolSec } ||
            music.strongDownbeats.any { kotlin.math.abs(it - tSec) <= tolSec }
    }

    /** v16.7 Gatekeeper Director Concrete Prescriptions (雙腦協作 10 大具名處方簽) */
    enum class DirectorRx(val labelZh: String) {
        RX_TRANSIT_BLOAT("過場超時瘦身"),
        RX_BG_WHIPLASH("跨背景插空景"),
        RX_CLIMAX_UPGRADE("副歌升級皇冠鏡"),
        RX_DEDUP_BATCH("批量去重打散"),
        RX_ELASTIC_BREATH("核外呼吸伸縮"),
        RX_OUTRO_POLISH("結尾餘韻精修"),
        RX_MICRO_TRIM_DEFECT("0.1s瑕疵幀切除"),
        RX_PEOPLE_RATIO_DRIFT("人物佔比校正"),
        RX_BLINK_EXPRESSION("閉眼表情汰換"),
        RX_SEAM_POLISH("0.1s接縫精修"),
        RX_ABA_PINGPONG("消除A-B-A乒乓重複")
    }

    /** v17.0 Counts distance-2 A-B-A / A-B-A-B ping-pong echoes (e.g. #18 Omikuji -> #19 Torii -> #20 Omikuji)! */
    fun countAbaPingPong(clips: List<TimelineClip>): Int {
        if (clips.size < 3) return 0
        var echoes = 0
        for (i in 2 until clips.size) {
            val prev2 = clips[i - 2]
            val cur = clips[i]
            if (prev2.clipKind != ClipKind.VIDEO || cur.clipKind != ClipKind.VIDEO) continue
            if (prev2.isStepProgression && cur.isStepProgression) continue
            val sameSrc = prev2.videoId == cur.videoId || (prev2.siblingGroupId > 0 && prev2.siblingGroupId == cur.siblingGroupId)
            if (sameSrc) echoes++
        }
        return echoes
    }

    /** v16.3 0.50s Full-Film Gatekeeper Audit Scorecard (100% timeline scan via 0.10s Forensic Notebook!) */
    data class FullFilm050sAudit(
        val cleanFramePct: Int = 100,
        val seamSmoothPct: Int = 100,
        val timeWeightedPeoplePct: Int = 50,
        val defectClipIndices: List<Int> = emptyList()
    )

    fun auditFullFilmAt050s(doc: TimelineDoc): FullFilm050sAudit {
        val clips = doc.clips.filter { it.clipKind == ClipKind.VIDEO }
        if (clips.isEmpty()) return FullFilm050sAudit()
        var totalTicks = 0
        var cleanTicks = 0
        var peopleTicks = 0
        val defectIndices = mutableListOf<Int>()

        doc.clips.forEachIndexed { idx, c ->
            if (c.clipKind != ClipKind.VIDEO) return@forEachIndexed
            val dur = c.playDurationSec.coerceAtLeast(0.5f)
            val isPerson = c.isTruePersonShot()
            var badInThisClip = 0
            var clipTicks = 0
            var tPlay = 0.25f
            while (tPlay < dur) {
                totalTicks++
                clipTicks++
                if (isPerson) peopleTicks++
                val srcT = (c.inSec + tPlay * c.speed.coerceAtLeast(0.5f)).coerceIn(c.inSec, c.outSec)
                val nearest = if (c.microSamples.isNotEmpty()) {
                    c.microSamples.minByOrNull { abs(it.tSec - srcT) }
                } else null
                val tickBad = if (nearest != null) {
                    nearest.faceCropped || nearest.headCut
                } else {
                    c.faceCroppedRatio >= 0.45f || c.headCutRatio >= 0.45f
                }
                if (!tickBad) cleanTicks++ else badInThisClip++
                tPlay += 0.50f
            }
            val badRatio = badInThisClip.toFloat() / clipTicks.coerceAtLeast(1)
            if ((badInThisClip >= 2 || badRatio >= 0.30f) && !isHardLocked(c)) defectIndices.add(idx)
        }

        // 0.10s Cut-Seam Luminance & FocusX Continuity Check across adjacent video clips
        var seamPairs = 0
        var smoothSeams = 0
        for (i in 1 until doc.clips.size) {
            val prev = doc.clips[i - 1]
            val cur = doc.clips[i]
            if (prev.clipKind != ClipKind.VIDEO || cur.clipKind != ClipKind.VIDEO) continue
            seamPairs++
            val pOut = prev.microSamples.minByOrNull { abs(it.tSec - prev.outSec) }
            val cIn = cur.microSamples.minByOrNull { abs(it.tSec - cur.inSec) }
            val lumaOk = if (pOut != null && cIn != null) abs(pOut.luma - cIn.luma) <= 0.38f else true
            val focusOk = if (pOut != null && cIn != null) abs(pOut.focusX - cIn.focusX) <= 0.42f else true
            val entryClean = cIn == null || (!cIn.faceCropped && !cIn.headCut)
            if (lumaOk && focusOk && entryClean) smoothSeams++
        }

        return FullFilm050sAudit(
            cleanFramePct = (cleanTicks * 100 / totalTicks.coerceAtLeast(1)).coerceIn(0, 100),
            seamSmoothPct = if (seamPairs > 0) (smoothSeams * 100 / seamPairs).coerceIn(0, 100) else 100,
            timeWeightedPeoplePct = (peopleTicks * 100 / totalTicks.coerceAtLeast(1)).coerceIn(0, 100),
            defectClipIndices = defectIndices
        )
    }

    /** v16.7 Diagnoses concrete prescriptions for the Editor Brain to execute this round! */
    fun diagnosePrescriptions(doc: TimelineDoc, report: DiagnosticReport): List<DirectorRx> {
        val rx = mutableListOf<DirectorRx>()
        val clips = doc.clips
        val isMvOrHighPeople = doc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.MONTAGE_TEASER || doc.peopleFocusBias >= 0.70f
        val audit050 = auditFullFilmAt050s(doc)
        if (audit050.defectClipIndices.isNotEmpty()) {
            rx.add(DirectorRx.RX_MICRO_TRIM_DEFECT)
        }
        val targetPeoplePct = (doc.peopleFocusBias * 100f).roundToInt().coerceIn(0, 100)
        if (abs(audit050.timeWeightedPeoplePct - targetPeoplePct) >= 12) {
            rx.add(DirectorRx.RX_PEOPLE_RATIO_DRIFT)
        }
        if (clips.any { !isHardLocked(it) && (it.faceExpressionLabel.contains("閉眼") || it.isAwkwardExpr) }) {
            rx.add(DirectorRx.RX_BLINK_EXPRESSION)
        }
        if (audit050.seamSmoothPct < 95) {
            rx.add(DirectorRx.RX_SEAM_POLISH)
        }
        if (clips.dropLast(1).any { ChapterStoryPlanner.isTransitBroll(it) && it.playDurationSec > 2.35f }) {
            rx.add(DirectorRx.RX_TRANSIT_BLOAT)
        }
        if (report.adjSemanticDupCount > 0) {
            rx.add(DirectorRx.RX_DEDUP_BATCH)
        }
        if (countAbaPingPong(clips) > 0) {
            rx.add(DirectorRx.RX_ABA_PINGPONG)
        }
        if (!isMvOrHighPeople) {
            val hasWhiplash = (1 until clips.size).any { i ->
                val a = clips[i - 1]; val b = clips[i]
                ChapterStoryPlanner.isPersonBackgroundWhiplash(
                    a.isTruePersonShot(), b.isTruePersonShot(), a.sceneGroupId, b.sceneGroupId,
                    a.lightingMood, b.lightingMood, a.semanticSig, b.semanticSig
                )
            }
            if (hasWhiplash) rx.add(DirectorRx.RX_BG_WHIPLASH)
        }
        val hasWeakClimax = clips.any {
            !isHardLocked(it) && (it.actLabel.contains("高潮") || it.matchedCueTier.startsWith("S_CLIMAX")) && it.aestheticScore < 0.68f
        }
        if (hasWeakClimax) rx.add(DirectorRx.RX_CLIMAX_UPGRADE)
        if (report.breathingContrastPct < 60) rx.add(DirectorRx.RX_ELASTIC_BREATH)
        val last = clips.lastOrNull()
        if (last != null && !isMvOrHighPeople && (last.personBehaviorTag == "MASK_WALK" || last.isAwkwardExpr)) {
            rx.add(DirectorRx.RX_OUTRO_POLISH)
        }
        return rx
    }

    data class ReviewOutcome(
        val timeline: TimelineDoc,
        val score: Int,
        val rounds: Int,
        val report: DiagnosticReport,
        val auditLog: List<String>
    )

    fun evaluateDiagnostics(
        doc: TimelineDoc,
        musicList: List<MusicItem>,
        targetSec: Float,
        learnedCutOffsetSec: Float = 0f
    ): Pair<Int, DiagnosticReport> {
        val clips = doc.clips
        if (clips.isEmpty()) return 0 to DiagnosticReport(stopReason = "無可用鏡頭")

        val cues = BeatCutPlannerV7.buildTimelineCues(doc, musicList, targetSec)
        val primary = doc.musicPlan.musicItem
        val vocal4Hz = primary?.vocalCurve ?: emptyList()
        val tensionCurve = primary?.tensionCurve ?: emptyList()
        val musicOff = doc.musicPlan.startOffsetSec

        var tCur = 0f
        var errSumMs = 0
        var sHit = 0
        var sTotal = 0
        var actionIntact = 0
        var vocalMidCuts = 0
        var adjDup = 0
        var scaleChanges = 0
        var eyeSmooth = 0
        var colorSmooth = 0
        var breathContrasts = 0

        val clipEnergies = mutableListOf<Float>()
        val musicEnergies = mutableListOf<Float>()

        for (i in clips.indices) {
            val c = clips[i]
            val effPlayDur = VideoExporter.effectiveExportDurationSec(c, doc, safeMode = false)
            val endT = tCur + effPlayDur
            // v14.0 10-Axis Composite Emotional + Motion Energy Correlation (no longer raw motionScore alone!)
            val compEnergy = (c.emotionalEnergy * 0.60f + c.motionScore * 0.40f).coerceIn(0f, 1f)
            clipEnergies.add(compEnergy)
            if (tensionCurve.isNotEmpty()) {
                val mIdx = (tCur + c.playDurationSec * 0.5f + musicOff).roundToInt().coerceIn(0, tensionCurve.lastIndex)
                musicEnergies.add(tensionCurve[mIdx])
            }

            // 1 & 2. Beat Cut Error + S/A Hit Rate (v13.0 Bug D2 Fix: includes shared transitionPeakCompensationSec!)
            var cutErrMs: Int
            var onStrongBeat = false
            val transComp = BeatCutPlannerV7.transitionPeakCompensationSec(clips.getOrNull(i + 1), i < clips.lastIndex)
            val visualCutPeakT = endT + transComp
            if (cues.isNotEmpty()) {
                val nearest = cues.minByOrNull { abs(it.timeSec + learnedCutOffsetSec - visualCutPeakT) }
                cutErrMs = if (nearest != null) (abs(nearest.timeSec + learnedCutOffsetSec - visualCutPeakT) * 1000f).roundToInt() else 400
                errSumMs += min(cutErrMs, 600)
                if (nearest != null && (nearest.tier == CutCueTier.S_CLIMAX || nearest.tier == CutCueTier.A_PHRASE)) {
                    sTotal++
                    if (cutErrMs <= 120) sHit++
                    if (cutErrMs <= 80) onStrongBeat = true
                }
            }

            // 4. Action-Completion & Golden Core Integrity
            val coreOk = c.clipKind != ClipKind.VIDEO || (c.inSec <= c.coreStartSec + 0.15f && c.outSec >= max(c.coreEndSec, c.actionHoldEndSec) - 0.18f)
            if (coreOk) actionIntact++

            // Mid-Vocal Cut Check (calibrated for rock/pop guitar walls: requires sustained >=0.80 vocal energy & off strong beat!)
            if (i < clips.lastIndex && vocal4Hz.isNotEmpty() && !onStrongBeat) {
                val vIdx = ((endT + musicOff) * 4f).roundToInt()
                if (vIdx in 1 until vocal4Hz.lastIndex && vocal4Hz[vIdx] >= 0.80f && vocal4Hz[vIdx - 1] >= 0.76f && vocal4Hz[vIdx + 1] >= 0.76f) {
                    vocalMidCuts++
                }
            }

            if (i > 0) {
                val prev = clips[i - 1]
                // 6. Adjacent Semantic / Sibling Duplicate (v14.0 Step-Progression immune!)
                if (isAdjacentDup(prev, c)) {
                    adjDup++
                }
                // 7. Shot Scale Variety
                if (prev.shotScale != c.shotScale) scaleChanges++
                // 8. Eye-Trace, 3D Head-Yaw Gaze & Pan Direction Continuity (v13.0 12-Dim Rubric!)
                val panClash = (prev.panX * c.panX < -0.18f)
                val eyeJump = abs(prev.cropPanEndX - c.cropPanX) > 0.35f
                val yawClash = (abs(prev.headYawDeg) >= 24f && abs(c.headYawDeg) >= 24f && (prev.headYawDeg * c.headYawDeg) < 0f)
                if (!panClash && !eyeJump && !yawClash) eyeSmooth++
                // 9. Color-Mood & Day-Night Luma Flow (avoid jarring day<->night hard-cut flash or cold<->warm jumps!)
                val tempDiff = abs(prev.colorTemp - c.colorTemp)
                val dayNightHardFlash = c.transitionIn == "hard_cut" && (
                    (prev.lightingMood == com.travelaieditor.nativeapp.model.LightingMood.DAYLIGHT && c.lightingMood == com.travelaieditor.nativeapp.model.LightingMood.NIGHT) ||
                        (prev.lightingMood == com.travelaieditor.nativeapp.model.LightingMood.NIGHT && c.lightingMood == com.travelaieditor.nativeapp.model.LightingMood.DAYLIGHT)
                    )
                if (!dayNightHardFlash && (prev.sceneGroupId != c.sceneGroupId || tempDiff <= 0.38f)) colorSmooth++
                // 10. Breathing Rhythm Contrast
                if (abs(prev.playDurationSec - c.playDurationSec) >= 0.48f) breathContrasts++
            }
            tCur = endT
        }

        val n = clips.size
        val pairs = max(1, n - 1)
        val avgErrMs = if (cues.isNotEmpty()) errSumMs / n else 0
        val sHitPct = if (sTotal > 0) (sHit * 100 / sTotal) else if (cues.isEmpty()) 88 else 70
        // v10.0 Act-Level Energy Calibration: blend linear Pearson with act-level climax/outro alignment so 1-2 early clips never nuke energy score!
        val rawPearson = computePearsonPct(clipEnergies, musicEnergies)
        val outroCalm = clips.lastOrNull()?.let { it.playDurationSec >= 2.2f || it.endsWithSettle } == true
        val introStrong = clips.firstOrNull()?.let { it.aestheticScore >= 0.62f || it.shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE } == true
        // v13.0 Pillar 12: Chorus Hero Aesthetic Coupling (rewards placing high-NIMA / high-aesthetic shots on Chorus Act 3!)
        val chorusClips = clips.filter { it.actLabel.contains("高潮") || it.matchedCueTier.startsWith("S_CLIMAX") }
        val chorusHeroStrong = chorusClips.isEmpty() || chorusClips.map { it.aestheticScore }.average() >= 0.68
        // v20.0 Honest energy correlation: cap actBonus lift so negative-correlated timelines can never fake 80% convergence!
        val actBonus = (if (outroCalm) 8 else 0) + (if (introStrong) 6 else 0) + (if (chorusHeroStrong) 6 else 0)
        val energyCorrPct = max(rawPearson, (rawPearson * 0.72f + 16f + actBonus).roundToInt()).coerceIn(0, 100)
        val actionPct = (actionIntact * 100 / n).coerceIn(0, 100)
        val scalePct = (scaleChanges * 100 / pairs).coerceIn(0, 100)
        val eyePct = (eyeSmooth * 100 / pairs).coerceIn(0, 100)
        val colorPct = (colorSmooth * 100 / pairs).coerceIn(0, 100)
        val breathPct = (breathContrasts * 100 / pairs).coerceIn(0, 100)

        // Composite 0..100 score across all 10 objective pillars
        val beatScore = when {
            cues.isEmpty() -> 20f
            avgErrMs <= 45 -> 24f
            avgErrMs <= 90 -> 20f
            avgErrMs <= 160 -> 15f
            avgErrMs <= 260 -> 10f
            else -> 5f
        }
        val sTierScore = (sHitPct / 100f) * 10f
        val energyScore = (energyCorrPct / 100f) * 8f
        val actionScore = (actionPct / 100f) * 14f
        val vocalScore = max(0f, 6f - vocalMidCuts * 2.2f)
        val dupPenPerPair = if (n >= 30) 2.5f else 4.0f
        val dupScore = max(0f, 10f - adjDup * dupPenPerPair)
        val scaleScore = (min(100, (scalePct * 1.25f).roundToInt()) / 100f) * 8f
        val eyeScore = (eyePct / 100f) * 6f
        val colorScore = (colorPct / 100f) * 6f
        val breathScore = (min(100, (breathPct * 1.35f).roundToInt()) / 100f) * 8f
        // v16.7 Length-Scaled Fair Penalty Caps (prevents 4-min 54-clip films from getting uncapped -18pt blink/transit collapse!)
        val closedEyesCount = clips.count { it.faceExpressionLabel.contains("閉眼") || it.isAwkwardExpr }
        val blinkPen = min(9.0f, closedEyesCount * 3.5f)
        // v16.0 4-Scenario Dynamic Strict Rubric Matrix:
        // - MONTAGE_TEASER or High-People MV (>= 70%): exempt from Background Whiplash (allows Match-Cut!), prioritizes S-tier & Energy!
        // - FOOD_EXPLORE / EVENT_RECORD: prioritizes Action-Completion & Native Audio!
        // - Chronological TRAVEL_VLOG / ATTRACTION_GUIDE: enforces strict Spatial Continuity + Transit Cap + Dedup!
        val isMvOrHighPeople = doc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.MONTAGE_TEASER || doc.peopleFocusBias >= 0.70f
        val transitBloatCount = clips.dropLast(1).count { ChapterStoryPlanner.isTransitBroll(it) && it.playDurationSec > 2.45f }
        val transitPen = min(7.0f, transitBloatCount * 3.0f)
        var bgWhiplashCount = 0
        if (!isMvOrHighPeople) {
            for (i in 1 until clips.size) {
                val prev = clips[i - 1]
                val cur = clips[i]
                if (ChapterStoryPlanner.isPersonBackgroundWhiplash(
                        prev.isTruePersonShot(), cur.isTruePersonShot(),
                        prev.sceneGroupId, cur.sceneGroupId,
                        prev.lightingMood, cur.lightingMood,
                        prev.semanticSig, cur.semanticSig
                    )
                ) {
                    bgWhiplashCount++
                }
            }
        }
        val whiplashPen = if (isMvOrHighPeople) 0f else min(8.0f, bgWhiplashCount * 2.5f)
        // v15.0 Fair Supply-Aware & Short-Song Duration Target Guard:
        val availMusicSec = when {
            doc.musicPlan.segments.isNotEmpty() -> doc.musicPlan.segments.sumOf { it.playDurationSec.toDouble() }.toFloat()
            primary != null -> (primary.durationSec - doc.musicPlan.startOffsetSec).coerceAtLeast(10f)
            else -> null
        }
        val maxPhysicalSec = clips.sumOf { c ->
            val safeSpan = if (c.stableOutSec > c.stableInSec + 1.4f && c.stableOutSec <= c.sourceDurationSec + 0.05f) {
                c.stableOutSec - c.stableInSec
            } else c.sourceDurationSec
            min(7.4f, safeSpan / c.speed.coerceAtLeast(0.5f)).toDouble()
        }.toFloat()
        val baseEffTarget = if (availMusicSec != null && availMusicSec < targetSec - 2.0f) availMusicSec else targetSec
        val effTargetSec = min(baseEffTarget, maxPhysicalSec.coerceAtLeast(10f))
        val durTol = max(2.8f, effTargetSec * 0.05f)
        val durPen = min(12.0f, (abs(doc.totalPlaySec - effTargetSec) - durTol).coerceAtLeast(0f) * 0.8f)

        val climaxWeakCount = clips.count { (it.actLabel.contains("高潮") || it.matchedCueTier.startsWith("S_CLIMAX")) && it.aestheticScore < 0.65f }
        val climaxPen = min(4.0f, climaxWeakCount * 2.0f)
        val lastClip = clips.lastOrNull()
        val outroPen = if (!isMvOrHighPeople && lastClip != null && (lastClip.personBehaviorTag == "MASK_WALK" || lastClip.isAwkwardExpr)) 3.5f else 0f
        val audit050 = auditFullFilmAt050s(doc)
        val framingDefectPen = min(12.0f, audit050.defectClipIndices.size * 4.5f)
        // v19.1 Real Time-Weighted People-Ratio (up to 8.0f) + 5D Intent Mismatch Penalty!
        val targetPeoplePct = (doc.peopleFocusBias * 100f).roundToInt().coerceIn(0, 100)
        val peopleDrift = abs(audit050.timeWeightedPeoplePct - targetPeoplePct)
        val peopleDriftPen = if (peopleDrift >= 12 && (audit050.timeWeightedPeoplePct > 0 || targetPeoplePct >= 65)) {
            min(8.0f, (peopleDrift - 10) * 0.28f)
        } else 0f
        val intentMismatchCount = clips.withIndex().count { (idx, c) ->
            val isHeroSlot = idx == 0 || c.actLabel.contains("高潮") || c.matchedCueTier.startsWith("S_CLIMAX")
            isHeroSlot && c.root5Intent in setOf("INTENT_TRANSIT_BRIDGE", "EXPR_NEGATIVE_PHONE_BLINK")
        }
        val intentMismatchPen = min(7.0f, intentMismatchCount * 3.5f)
        val seamPen = if (audit050.seamSmoothPct < 92) min(3.0f, (92 - audit050.seamSmoothPct) * 0.25f) else 0f
        val abaEchoCount = countAbaPingPong(clips)
        val abaEchoPen = min(8.0f, abaEchoCount * 3.5f)
        // v22.0 Human Feel Index: penalize monotone equal-length pacing (no breathing variance) or abrupt short outro!
        val playDurs = clips.map { it.playDurationSec }
        val hasBreathingHold = playDurs.any { it >= 3.0f }
        val hasCrispAccent = playDurs.any { it <= 2.0f }
        val monotonePacingPen = if (clips.size >= 8 && (!hasBreathingHold || !hasCrispAccent)) 2.5f else 0f
        val abruptOutroPen = if (clips.size >= 4 && clips.last().playDurationSec < clips[clips.lastIndex - 1].playDurationSec - 0.5f && clips.last().playDurationSec < 2.2f) 2.0f else 0f

        val totalScore = (beatScore + sTierScore + energyScore + actionScore + vocalScore +
            dupScore + scaleScore + eyeScore + colorScore + breathScore - durPen - blinkPen - transitPen - whiplashPen - climaxPen - outroPen - framingDefectPen - peopleDriftPen - intentMismatchPen - seamPen - abaEchoPen - monotonePacingPen - abruptOutroPen)
            .roundToInt().coerceIn(0, 100)

        val abaTag = if (abaEchoCount > 0) " · 乒乓${abaEchoCount}" else ""
        val breakdownStr = "卡點${beatScore.roundToInt()}/24 · S級${sTierScore.roundToInt()}/10 · 動作${actionScore.roundToInt()}/14 · 去重${dupScore.roundToInt()}/10 · 景別${scaleScore.roundToInt()}/8 · 呼吸${breathScore.roundToInt()}/8 · 色彩${colorScore.roundToInt()}/6 · 0.5s淨構圖${audit050.cleanFramePct}% · 0.1s接縫${audit050.seamSmoothPct}% · 實秒人物${audit050.timeWeightedPeoplePct}%$abaTag"
        val report = DiagnosticReport(
            avgCutErrorMs = avgErrMs,
            sTierHitRatePct = sHitPct,
            energyCorrPct = energyCorrPct,
            actionIntactPct = actionPct,
            vocalMidCuts = vocalMidCuts,
            adjSemanticDupCount = adjDup,
            scaleVarietyPct = scalePct,
            eyeMotionSmoothPct = eyePct,
            colorMoodFlowPct = colorPct,
            breathingContrastPct = breathPct,
            stopReason = breakdownStr
        )
        return totalScore to report
    }

    /**
     * Multi-Scale Structural Beam Search Closed-Loop Review (Zero User Friction):
     * Each round generates up to 4 distinct structural mutation candidates, evaluates all 10 metrics,
     * and advances monotonically until converged or score >= 96!
     */
    fun runClosedLoopReview(
        initialDoc: TimelineDoc,
        allSelects: List<SelectClip>,
        musicList: List<MusicItem>,
        targetSec: Float,
        learnedCutOffsetSec: Float = 0f,
        maxRounds: Int = 20
    ): ReviewOutcome {
        var bestDoc = initialDoc
        var (bestScore, bestReport) = evaluateDiagnostics(bestDoc, musicList, targetSec, learnedCutOffsetSec)
        // v12.0 Dual-Beam Frontier (Beam Width = 2): keeps a structurally diverse secondary branch so
        // 2-step mutations can escape 88-91 plateaus and push to 95+!
        var diverseDoc: TimelineDoc? = null
        val audit = mutableListOf<String>()
        val taboo = mutableSetOf<String>()
        var staleRounds = 0
        var actualRounds = 0

        for (round in 1..maxRounds) {
            actualRounds = round
            val curAudit050 = auditFullFilmAt050s(bestDoc)
            val curTargetPct = (bestDoc.peopleFocusBias * 100f).roundToInt().coerceIn(0, 100)
            val curDrift = abs(curAudit050.timeWeightedPeoplePct - curTargetPct)
            // v20.0 Strict dual-convergence: require 0% people drift fix AND zero adjacent dup / A-B-A ping-pong before early exit!
            val peopleConverged = curDrift <= 10 || (curAudit050.timeWeightedPeoplePct == 0 && curTargetPct < 20)
            val zeroHardDefects = bestReport.adjSemanticDupCount == 0 && curAudit050.defectClipIndices.isEmpty()
            if (bestScore >= 95 && peopleConverged && zeroHardDefects) {
                audit.add("🏆 達成雙收斂旗艦目標 $bestScore/100（人物漂移 ${curDrift}%｜${bestReport.stopReason}）")
                bestReport = bestReport.copy(stopReason = "已達雙收斂旗艦高分目標 ($bestScore/100)｜${bestReport.stopReason}")
                break
            }

            // v16.0 Gatekeeper Director Prescription Diagnosis: pinpoint exact surgical fixes for this round!
            val prescriptions = diagnosePrescriptions(bestDoc, bestReport)
            val bottleneck = when {
                DirectorRx.RX_TRANSIT_BLOAT in prescriptions -> "TRANSIT"
                DirectorRx.RX_DEDUP_BATCH in prescriptions -> "DUP"
                DirectorRx.RX_BG_WHIPLASH in prescriptions -> "WHIPLASH"
                DirectorRx.RX_CLIMAX_UPGRADE in prescriptions -> "CLIMAX"
                bestReport.breathingContrastPct < 55 -> "BREATH"
                bestReport.scaleVarietyPct < 65 -> "SCALE"
                bestReport.actionIntactPct < 90 -> "ACTION"
                else -> "BEAT"
            }

            val candidates = mutableListOf<Triple<String, String, TimelineDoc>>()
            val bases = listOfNotNull(bestDoc, diverseDoc)

            for ((bIdx, baseDoc) in bases.withIndex()) {
                val bPrefix = if (bIdx == 0) "" else "b2_"
                // Candidate A: Global DP Beat-Cut Alignment
                val dpRes = BeatCutPlannerV7.planGlobalBeatCuts(baseDoc, musicList, targetSec, learnedCutOffsetSec)
                if (dpRes.alignedCuts > 0) {
                    candidates.add(Triple("${bPrefix}dp_r$round", "全域DP對拍(誤差${dpRes.avgCutErrorMs}ms·S級${dpRes.sTierHits}點)", dpRes.timeline))
                }

                // Candidate B: Action-Completion Recovery Mutation
                val actionFixed = mutateRecoverActionCompletion(baseDoc)
                if (actionFixed != null) {
                    candidates.add(Triple("${bPrefix}act_r$round", "修復動作完成點與黃金核心保護", actionFixed))
                }

                // Candidate C: Same-Chapter Scale + Color-Mood + Eye-Trace Swap Mutation
                val reordered = mutateColorScaleReorder(baseDoc, taboo)
                if (reordered != null) {
                    candidates.add(Triple("$bPrefix${reordered.first}", "優化同章節景別與色彩氛圍流", reordered.second))
                }

                // Candidate D: Replace Adjacent Duplicate or Weakest Soft Clip with Better Unused Select
                val swapped = mutateSwapWeakOrDuplicate(baseDoc, allSelects, taboo)
                if (swapped != null) {
                    candidates.add(Triple("$bPrefix${swapped.first}", "汰換重複／低分軟鏡以提升畫面豐富度", swapped.second))
                }

                // Candidate E: Break >=3 Consecutive Person Close-Up / Selfie Streaks
                val streakBroken = mutateBreakSelfieStreak(baseDoc, allSelects, taboo)
                if (streakBroken != null) {
                    candidates.add(Triple("$bPrefix${streakBroken.first}", "打散連續人物特寫並穿插空景呼吸", streakBroken.second))
                }

                // Candidate F: Pool-Wide Weak/Same-Scale Replacement from Unused Bench Pool
                val benchSwap = mutatePoolWideScaleAndQualitySwap(baseDoc, allSelects, taboo)
                if (benchSwap != null) {
                    candidates.add(Triple("$bPrefix${benchSwap.first}", "全池板凳換片(提升景別變化與畫面顏值)", benchSwap.second))
                }

                // Candidate G: Golden-Core Re-Slice Mutation
                val resliced = mutateResliceGoldenCore(baseDoc, allSelects, taboo)
                if (resliced != null) {
                    candidates.add(Triple("$bPrefix${resliced.first}", "同長片黃金核重切片(換取更高美感區間)", resliced.second))
                }

                // Candidate H: Breathing Trim Outside Golden Core (prioritized when bottleneck == BREATH!)
                val trimmed = mutateTrimBreathingOutsideCore(baseDoc, taboo)
                if (trimmed != null) {
                    candidates.add(Triple("$bPrefix${trimmed.first}", "短板[$bottleneck]核外頭尾呼吸微調", trimmed.second))
                }

                // Candidate I: Dual-Bench Plateau Escape
                if ((staleRounds >= 1 || bottleneck == "SCALE" || bottleneck == "DUP") && bestScore < 95) {
                    val dualEsc = mutateDualBenchEscape(baseDoc, allSelects, taboo)
                    if (dualEsc != null) {
                        candidates.add(Triple("$bPrefix${dualEsc.first}", "短板[$bottleneck]雙鏡聯合換血突破", dualEsc.second))
                    }
                }

                // Candidate K (v13.0): Fault-Clip Scalpel Surgeon (pinpoints exact offending pair causing scale/yaw/chorus fault!)
                val scalpel = mutateFaultPairScalpel(baseDoc, allSelects, taboo)
                if (scalpel != null) {
                    candidates.add(Triple("$bPrefix${scalpel.first}", "病灶定位手術刀修復(${scalpel.second})", scalpel.third))
                }

                // Candidate L (v14.2): Intra-Chapter Dedup & Anti-Wide-Streak Interleaver (fixes 4-min 60-clip dedup even when bench is empty!)
                val interleaved = mutateIntraChapterInterleave(baseDoc, taboo)
                if (interleaved != null) {
                    candidates.add(Triple("$bPrefix${interleaved.first}", "同章節去重與景別交錯排程", interleaved.second))
                }

                // Candidate M (v14.4 + v17.1 5-Zone Spectrum Safe): Multi-Pair Batch Dedup Sweep!
                if (bestReport.adjSemanticDupCount > 0) {
                    val strictChronoMode = baseDoc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL && baseDoc.highlightOrderBias <= 0.45f
                    val swept = mutateBatchDedupSweep(baseDoc, allSelects, taboo, strictChronoMode)
                    if (swept != null) {
                        candidates.add(Triple("$bPrefix${swept.first}", "全時間軸批量去重與連拍打散", swept.second))
                    }
                }

                // Candidate N (v15.0): Transit Bloat Trimmer & Hero Elastic Flex (RX_TRANSIT_BLOAT)
                val transitTrimmed = mutateTrimTransitAndFlexHero(baseDoc, taboo)
                if (transitTrimmed != null) {
                    candidates.add(Triple("$bPrefix${transitTrimmed.first}", "處方[過場瘦身]壓縮空過場並延展正片大景", transitTrimmed.second))
                }

                // Candidate O (v15.1): Person Background Whiplash Breaker (RX_BG_WHIPLASH)
                if (DirectorRx.RX_BG_WHIPLASH in prescriptions) {
                    val whiplashFixed = mutateBreakPersonBackgroundWhiplash(baseDoc, allSelects, taboo)
                    if (whiplashFixed != null) {
                        candidates.add(Triple("$bPrefix${whiplashFixed.first}", "處方[跨背景修復]穿插同站定場空景", whiplashFixed.second))
                    }
                }

                // Candidate P (v16.0): Climax Crown Upgrade (RX_CLIMAX_UPGRADE — places S/A Crown Hero on Act-3 S-tier climax!)
                if (DirectorRx.RX_CLIMAX_UPGRADE in prescriptions) {
                    val climaxUp = mutateClimaxCrownUpgrade(baseDoc, allSelects, taboo)
                    if (climaxUp != null) {
                        candidates.add(Triple("$bPrefix${climaxUp.first}", "處方[副歌升級]高潮點換上皇冠主鏡", climaxUp.second))
                    }
                }

                // Candidate Q (v16.1): Outro Cinematic Polish (RX_OUTRO_POLISH — replaces masked walking selfie closer with scenic closer!)
                if (DirectorRx.RX_OUTRO_POLISH in prescriptions) {
                    val outroFixed = mutatePolishOutro(baseDoc, allSelects, taboo)
                    if (outroFixed != null) {
                        candidates.add(Triple("$bPrefix${outroFixed.first}", "處方[結尾精修]換上餘韻遠景收尾", outroFixed.second))
                    }
                }

                // Candidate R (v16.3): 0.10s Micro-Trim Framing Defect Surgeon (RX_MICRO_TRIM_DEFECT!)
                if (DirectorRx.RX_MICRO_TRIM_DEFECT in prescriptions) {
                    val microTrimmed = mutateMicroTrimFramingDefect(baseDoc, allSelects, taboo)
                    if (microTrimmed != null) {
                        candidates.add(Triple("$bPrefix${microTrimmed.first}", "處方[0.1s削頭精修]${microTrimmed.second}", microTrimmed.third))
                    }
                }

                // Candidate S (v16.7): Real Time-Weighted People-Ratio Corrector (RX_PEOPLE_RATIO_DRIFT!)
                if (DirectorRx.RX_PEOPLE_RATIO_DRIFT in prescriptions) {
                    val peopleFixed = mutateCorrectPeopleRatio(baseDoc, allSelects, taboo)
                    if (peopleFixed != null) {
                        candidates.add(Triple("$bPrefix${peopleFixed.first}", "處方[人物佔比校正]${peopleFixed.second}", peopleFixed.third))
                    }
                }

                // Candidate T (v16.7): 0.10s Cut-Seam Continuity Polisher (RX_SEAM_POLISH!)
                if (DirectorRx.RX_SEAM_POLISH in prescriptions) {
                    val seamPolished = mutatePolishCutSeam(baseDoc, taboo)
                    if (seamPolished != null) {
                        candidates.add(Triple("$bPrefix${seamPolished.first}", "處方[0.1s接縫精修]${seamPolished.second}", seamPolished.third))
                    }
                }

                // Candidate U (v17.0): A-B-A / A-B-A-B Ping-Pong Echo Breaker (RX_ABA_PINGPONG!)
                if (DirectorRx.RX_ABA_PINGPONG in prescriptions) {
                    val abaFixed = mutateBreakABAPingPong(baseDoc, allSelects, taboo)
                    if (abaFixed != null) {
                        candidates.add(Triple("$bPrefix${abaFixed.first}", "處方[消除A-B-A乒乓]${abaFixed.second}", abaFixed.third))
                    }
                }

                // Candidate V (v22.1): Breathing Contrast Injector (breaks monotone equal-length pacing!)
                val breathFixed = mutateInjectBreathingContrast(baseDoc, taboo)
                if (breathFixed != null) {
                    candidates.add(Triple("$bPrefix${breathFixed.first}", "處方[呼吸節奏對比]${breathFixed.second}", breathFixed.third))
                }

                // Candidate W (v22.1): Outro Hold Extender (prevents abrupt cut on final clip!)
                val outroHold = mutateExtendOutroHold(baseDoc, taboo)
                if (outroHold != null) {
                    candidates.add(Triple("$bPrefix${outroHold.first}", "處方[結尾留白延長]${outroHold.second}", outroHold.third))
                }

                // Candidate X (v22.1): Narrative Role / Intent Mismatch Surgeon (swaps misplaced transit/hook clips!)
                val intentFixed = mutateFixIntentMismatch(baseDoc, allSelects, taboo)
                if (intentFixed != null) {
                    candidates.add(Triple("$bPrefix${intentFixed.first}", "處方[敘事角色校正]${intentFixed.second}", intentFixed.third))
                }
            }

            var improved = false
            var winnerKey = ""
            var winnerNote = ""
            var winnerDoc = bestDoc
            var winnerScore = bestScore
            var winnerReport = bestReport
            var lateralKey = ""
            var lateralNote = ""
            var lateralDoc: TimelineDoc? = null

            val strictChronoZone = bestDoc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL && bestDoc.highlightOrderBias <= 0.45f
            val sameDayFlexZone = bestDoc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL && bestDoc.highlightOrderBias in 0.46f..0.65f

            for ((key, note, rawCandDoc) in candidates) {
                if (key in taboo) continue
                // v17.1 5-Zone Narrative Compliance Gate:
                // Zone 1-2 (<=0.45): ZERO cross-chapter teleport (Δch == 0);
                // Zone 3 (0.46..0.65): Same-day adjacent-stop flex (dayIndex monotonic, allows Δch <= 1 to break dup/aba deadlocks)!
                if (strictChronoZone && hasCrossChapterTeleport(rawCandDoc, maxSameDayDrift = 0)) {
                    taboo.add(key)
                    continue
                }
                if (sameDayFlexZone && hasCrossChapterTeleport(rawCandDoc, maxSameDayDrift = 1)) {
                    taboo.add(key)
                    continue
                }
                // v16.1 Compound Mutation: re-align beats via DP (supports BOTH music & Diegetic No-Music Rhythm!),
                // while preserving Candidate H (trim_) breathing trims!
                // v20.0 Strict Beat-Sync Preservation: re-align ALL structural & trim mutations onto exact beats/userAnchors!
                val rawKey = key.removePrefix("b2_")
                val hasActiveMusic = rawCandDoc.musicPlan.musicItem != null || rawCandDoc.musicPlan.segments.isNotEmpty()
                val candDoc = if (!rawKey.startsWith("dp_")) {
                    val reDp = BeatCutPlannerV7.planGlobalBeatCuts(rawCandDoc, musicList, targetSec, learnedCutOffsetSec)
                    if (reDp.alignedCuts > 0) {
                        reDp.timeline
                    } else if (hasActiveMusic && rawKey.startsWith("trim_")) {
                        // Never accept an unaligned manual breathing trim when music is active
                        continue
                    } else rawCandDoc
                } else rawCandDoc

                val (cScore, cReport) = evaluateDiagnostics(candDoc, musicList, targetSec, learnedCutOffsetSec)
                // v16.1 Multi-Dim Continuous Gradient Tie-Breaker: accepts dup/whiplash/climax/outro prescription wins even on integer ties!
                val cTie = -cReport.adjSemanticDupCount * 100 + cReport.scaleVarietyPct * 2 + cReport.breathingContrastPct
                val wTie = -winnerReport.adjSemanticDupCount * 100 + winnerReport.scaleVarietyPct * 2 + winnerReport.breathingContrastPct
                val isRxTieWin = rawKey.startsWith("whiplash_") || rawKey.startsWith("climax_") || rawKey.startsWith("outro_") || rawKey.startsWith("microtrim_") || rawKey.startsWith("people_") || rawKey.startsWith("seam_") || rawKey.startsWith("aba_")
                val strictlyBetter = (cScore > winnerScore) ||
                    (cScore == winnerScore && (cReport.adjSemanticDupCount < winnerReport.adjSemanticDupCount || isRxTieWin) && cTie >= wTie)
                if (strictlyBetter) {
                    winnerScore = cScore
                    winnerReport = cReport
                    winnerDoc = candDoc
                    winnerKey = key
                    winnerNote = note
                    improved = true
                } else if (cScore >= bestScore - 1 && lateralDoc == null && !rawKey.startsWith("dp_") && !rawKey.startsWith("act_")) {
                    // v12.0 Dual-Beam Diverse Branch candidate (allows <=1pt exploration on Beam #2 without risking Beam #1!)
                    lateralKey = key
                    lateralNote = note
                    lateralDoc = candDoc
                } else if (!rawKey.startsWith("dp_") && !rawKey.startsWith("act_")) {
                    taboo.add(key)
                    taboo.add(rawKey)
                }
            }

            if (improved) {
                bestDoc = winnerDoc
                bestScore = winnerScore
                bestReport = winnerReport
                staleRounds = 0
                val wkRaw = winnerKey.removePrefix("b2_")
                if (wkRaw.startsWith("reord_") || wkRaw.startsWith("swap_") || wkRaw.startsWith("bench_") || wkRaw.startsWith("streak_") || wkRaw.startsWith("reslice_") || wkRaw.startsWith("trim_") || wkRaw.startsWith("dual_") || wkRaw.startsWith("scalpel_") || wkRaw.startsWith("interleave_") || wkRaw.startsWith("batchdup_") || wkRaw.startsWith("transitflex_") || wkRaw.startsWith("whiplash_") || wkRaw.startsWith("climax_") || wkRaw.startsWith("outro_") || wkRaw.startsWith("microtrim_") || wkRaw.startsWith("people_") || wkRaw.startsWith("seam_") || wkRaw.startsWith("aba_")) {
                    taboo.add(winnerKey)
                    taboo.add(wkRaw)
                }
                if (lateralDoc != null) diverseDoc = lateralDoc
                audit.add("第${round}輪：$winnerNote → $bestScore 分")
            } else if (lateralDoc != null && staleRounds < 7 && bestScore < 95) {
                // v17.0 Extended Dual-Beam Explorer: gives 3–4 min long edits 7 rounds of diverse exploration to break plateaus!
                diverseDoc = lateralDoc
                taboo.add(lateralKey)
                taboo.add(lateralKey.removePrefix("b2_"))
                staleRounds++
                audit.add("第${round}輪：雙軌探索（$lateralNote，主線維持 $bestScore 分）")
            } else {
                staleRounds++
                if (staleRounds >= 8) {
                    audit.add("📊 終評明細：${bestReport.stopReason}")
                    bestReport = bestReport.copy(stopReason = "完成 $round 輪進化達極限 ($bestScore/100)｜${bestReport.stopReason}")
                    break
                }
            }
        }

        if (bestReport.stopReason.isBlank()) {
            bestReport = bestReport.copy(stopReason = "完成 $actualRounds 輪結構自評 ($bestScore/100)")
        }

        // v17.0 Unified Transition-Peak-Compensated Final Cue Stamping (100% consistent with evaluateDiagnostics!)
        val finalCues = BeatCutPlannerV7.buildTimelineCues(bestDoc, musicList, targetSec)
        val stampedClips = if (finalCues.isNotEmpty()) {
            var tStamp = 0f
            bestDoc.clips.mapIndexed { idx, cl ->
                val endT = tStamp + cl.playDurationSec
                val transComp = BeatCutPlannerV7.transitionPeakCompensationSec(bestDoc.clips.getOrNull(idx + 1), idx < bestDoc.clips.lastIndex)
                val visualPeakT = endT + transComp
                val nearest = finalCues.minByOrNull { abs(it.timeSec + learnedCutOffsetSec - visualPeakT) }
                tStamp = endT
                if (nearest != null) {
                    val err = (abs(nearest.timeSec + learnedCutOffsetSec - visualPeakT) * 1000f).roundToInt()
                    cl.copy(matchedCueTier = "${nearest.tier.name}:${nearest.kind}", cutErrorMs = err)
                } else cl
            }
        } else bestDoc.clips

        val finalDoc = recomputeMonotonicActLabels(
            bestDoc.copy(
                clips = stampedClips,
                reviewScore = bestScore,
                reviewRounds = actualRounds,
                reviewAuditLog = audit,
                diagnosticReport = bestReport
            )
        )
        return ReviewOutcome(finalDoc, bestScore, actualRounds, bestReport, audit)
    }

    /**
     * v14.0 Bug 6 Fix: Recomputes monotonic Act Labels (第1幕 → 第2幕 → 第3幕 → 第4幕) after self-review
     * swaps/reorders so a clip like #19 (第4幕) can NEVER appear before #20 (第3幕)!
     * Preserves custom solid/gradient cards (bypassSelfReview) and visual hook at index 0.
     */
    fun recomputeMonotonicActLabels(doc: TimelineDoc): TimelineDoc {
        val clips = doc.clips
        if (clips.size < 3) return doc
        val n = clips.size
        val chorusStartIdx = (n * 0.56f).roundToInt().coerceIn(1, max(1, n - 2))
        val chorusEndIdx = (n * 0.82f).roundToInt().coerceIn(chorusStartIdx + 1, max(chorusStartIdx + 1, n - 1))
        val updated = clips.mapIndexed { idx, c ->
            if (c.bypassSelfReview || c.clipKind != ClipKind.VIDEO) return@mapIndexed c
            val newAct = when {
                idx == 0 && doc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.VISUAL -> "🔥 倒敘破題 Hook"
                idx == 0 -> "第1幕 開場建立"
                idx == n - 1 -> "第4幕 餘韻收尾"
                idx in chorusStartIdx..chorusEndIdx -> "第3幕 副歌高潮"
                idx < chorusStartIdx -> if (idx < (n * 0.22f).roundToInt().coerceAtLeast(1)) "第1幕 啟程" else "第2幕 探索體驗"
                else -> "第4幕 呼吸沉澱"
            }
            c.copy(actLabel = newAct)
        }
        return doc.copy(clips = updated)
    }

    /** v19.1 Unified Adjacent Duplicate Check (Video ID + Sibling Cluster + 5D Root Signature + Semantic Dist < 0.18f, Step-Progression Immune!) */
    // v23.1 Director Soul Brain: Cinematic Coverage Exemption (景別遞進豁免)!
    // Different video files at the same station with a Shot-Scale shift (Wide -> Medium/Close-up) OR Subject shift
    // (Scenery <-> Protagonist/Detail) are classic 3-act coverage, NOT duplicate clips!
    fun isAdjacentDup(prev: TimelineClip, cur: TimelineClip): Boolean {
        if (prev.clipKind != ClipKind.VIDEO || cur.clipKind != ClipKind.VIDEO) return false
        if (prev.isStepProgression && cur.isStepProgression) return false
        if (prev.videoId == cur.videoId) return true
        if (prev.siblingGroupId > 0 && prev.siblingGroupId == cur.siblingGroupId) return true
        val isCinematicCoverage = prev.shotScale != cur.shotScale || prev.subjectType != cur.subjectType || prev.isTruePersonShot() != cur.isTruePersonShot()
        if (!isCinematicCoverage && prev.root1Entity.isNotBlank() && prev.root5DSignature() == cur.root5DSignature()) return true
        if (!isCinematicCoverage && prev.semanticSig.isNotEmpty() && cur.semanticSig.isNotEmpty() && l1Dist(prev.semanticSig, cur.semanticSig) < 0.16f) return true
        return false
    }

    /**
     * v23.1 Human-Readable Director's Commentary: explains WHY the Director Soul Brain cut this timeline.
     */
    fun buildHumanDirectorNote(doc: TimelineDoc, diag: DiagnosticReport): String {
        val clips = doc.clips.filter { it.clipKind == ClipKind.VIDEO }
        if (clips.isEmpty()) return ""
        val firstClip = clips.firstOrNull() ?: return ""
        val openName = firstClip.clipTopSummary.substringBefore("·").trim().ifBlank { firstClip.displayName.take(12) }
        val heroCount = clips.count { it.emotionalEnergy >= 0.72f || it.matchedCueTier.startsWith("S_CLIMAX") }
        val avgSec = "%.1f".format(doc.totalPlaySec / clips.size.coerceAtLeast(1))
        val soulMode = when (doc.variationSeed % 3) {
            1 -> "🔥 節奏高燃靈魂"
            2 -> "🌙 電影餘韻靈魂"
            else -> "🎬 經典敘事靈魂"
        }
        return "$soulMode｜以「$openName」開場定場，全片 ${clips.size} 鏡均長 ${avgSec}s，高潮重拍鎖定 $heroCount 顆核心畫面，平均對拍誤差 ${diag.avgCutErrorMs}ms。"
    }

    private fun isHardLocked(c: TimelineClip): Boolean =
        c.locked || c.lockLevel == ClipLockLevel.HARD_USER || c.bypassSelfReview || c.clipKind != ClipKind.VIDEO

    private fun mutateRecoverActionCompletion(doc: TimelineDoc): TimelineDoc? {
        var changed = false
        val out = doc.clips.map { c ->
            if (isHardLocked(c)) return@map c
            val needEnd = max(c.coreEndSec, c.actionHoldEndSec).coerceAtMost(c.sourceDurationSec)
            val needStart = c.coreStartSec.coerceIn(0f, needEnd)
            if (c.outSec < needEnd - 0.15f || c.inSec > needStart + 0.15f) {
                changed = true
                c.copy(
                    inSec = min(c.inSec, needStart).coerceAtLeast(0f),
                    outSec = max(c.outSec, needEnd).coerceAtMost(c.sourceDurationSec)
                )
            } else c
        }
        return if (changed) doc.copy(clips = out) else null
    }

    private fun mutateColorScaleReorder(doc: TimelineDoc, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4) return null
        for (i in 1 until clips.size - 2) {
            val a = clips[i]
            val b = clips[i + 1]
            if (isHardLocked(a) || isHardLocked(b)) continue
            if (a.sceneGroupId != b.sceneGroupId) continue
            val prev = clips[i - 1]
            val key = "reord_${a.clipId}_${b.clipId}"
            if (key in taboo) continue
            val sameScaleClash = prev.shotScale == a.shotScale && prev.shotScale != b.shotScale
            val colorJumpClash = abs(prev.colorTemp - a.colorTemp) > 0.35f && abs(prev.colorTemp - b.colorTemp) < abs(prev.colorTemp - a.colorTemp) - 0.12f
            if (sameScaleClash || colorJumpClash) {
                val mut = clips.toMutableList()
                mut[i] = b
                mut[i + 1] = a
                return key to doc.copy(clips = mut)
            }
        }
        return null
    }

    /**
     * v14.2 Intra-Chapter Dedup & Anti-Wide-Streak Interleaver:
     * Works even on 4-minute 60-clip edits when the unused bench pool is exhausted!
     * Strictly swaps within the SAME (dayIndex, sceneGroupId) so chronological order is 100% preserved.
     */
    private fun mutateIntraChapterInterleave(doc: TimelineDoc, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4) return null
        for (i in 1 until clips.size - 1) {
            val prev = clips[i - 1]
            val cur = clips[i]
            if (isHardLocked(cur)) continue
            val isDup = isAdjacentDup(prev, cur)
            val isWideWall = i >= 2 && cur.shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE &&
                prev.shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE &&
                clips[i - 2].shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE
            if (!isDup && !isWideWall) continue
            for (j in i + 1 until clips.size) {
                val cand = clips[j]
                if (isHardLocked(cand)) continue
                if (cand.dayIndex != cur.dayIndex || cand.sceneGroupId != cur.sceneGroupId) continue
                val key = "interleave_${cur.clipId}_${cand.clipId}"
                if (key in taboo) continue
                val fixesDup = !isDup || (!isAdjacentDup(prev, cand) && (j + 1 >= clips.size || !isAdjacentDup(cur, clips[j + 1])))
                val fixesWide = !isWideWall || cand.shotScale != com.travelaieditor.nativeapp.model.ShotScale.WIDE
                if (fixesDup && fixesWide) {
                    val mut = clips.toMutableList()
                    mut[i] = cand
                    mut[j] = cur
                    return key to doc.copy(clips = mut)
                }
            }
        }
        return null
    }

    /**
     * v14.4 Candidate M: Multi-Pair Batch Dedup Sweep!
     * Resolves ALL solvable adjacent duplicate pairs in ONE atomic pass (breaking flat dupScore==0 plateaus on 4-min edits!)
     * using Tier-1 same-chapter swaps, Tier-2 unused bench replacement (same people/scenery parity!),
     * and Tier-3 adjacent same-day chapter rescue (when non-strict or same-day consecutive stops).
     */
    private fun mutateBatchDedupSweep(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>,
        enforceStrictChrono: Boolean = false
    ): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4) return null
        val mut = clips.toMutableList()
        val usedVideoIds = mut.map { it.videoId }.toMutableSet()
        val usedSelectIds = mut.map { it.selectId }.toMutableSet()
        val unused = allSelects
            .filter {
                !it.excluded && it.videoId !in usedVideoIds &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                    !it.faceExpressionLabel.contains("閉眼") && !it.isAwkwardExpr
            }
            .sortedByDescending { it.highlightScore * 0.55f + it.aestheticScore * 0.45f }
            .toMutableList()
        // v16.6 Secondary Clean-Slice Pool for long 4-min edits (unused selectId from a video used far away >= 4 slots!)
        val unusedSecondary = allSelects
            .filter {
                !it.excluded && it.id !in usedSelectIds &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                    !it.faceExpressionLabel.contains("閉眼") && !it.isAwkwardExpr
            }
            .sortedByDescending { it.highlightScore * 0.55f + it.aestheticScore * 0.45f }
            .toMutableList()

        var fixes = 0
        for (i in 1 until mut.size) {
            val prev = mut[i - 1]
            val cur = mut[i]
            if (isHardLocked(cur) || !isAdjacentDup(prev, cur)) continue

            // Tier 1: Swap strictly within the SAME (dayIndex, sceneGroupId) chapter
            val swapIdx = (0 until mut.size).firstOrNull { j ->
                if (j == i || j == i - 1) return@firstOrNull false
                val cand = mut[j]
                if (isHardLocked(cand)) return@firstOrNull false
                if (cand.dayIndex != cur.dayIndex || cand.sceneGroupId != cur.sceneGroupId) return@firstOrNull false
                val okAtI = !isAdjacentDup(prev, cand) && (i + 1 >= mut.size || !isAdjacentDup(cand, mut[i + 1]))
                val okAtJ = (j == 0 || !isAdjacentDup(mut[j - 1], cur)) && (j + 1 >= mut.size || !isAdjacentDup(cur, mut[j + 1]))
                okAtI && okAtJ
            }
            if (swapIdx != null) {
                mut[i] = mut[swapIdx]
                mut[swapIdx] = cur
                fixes++
                continue
            }

            // Tier 2: Replace with unused bench clip matching same chapter range & people/scenery parity
            val wantP = cur.isTruePersonShot()
            val next = mut.getOrNull(i + 1)
            val loDay = min(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)
            val hiDay = max(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)
            val loGrp = min(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
            val hiGrp = max(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
            val repIdx = unused.indexOfFirst { cand ->
                cand.isTruePersonShot() == wantP &&
                    cand.dayIndex in loDay..hiDay &&
                    cand.sceneGroupId in loGrp..hiGrp &&
                    !isAdjacentDup(prev, replaceClipWithSelect(cur, cand)) &&
                    (next == null || !isAdjacentDup(replaceClipWithSelect(cur, cand), next))
            }.takeIf { it >= 0 } ?: unused.indexOfFirst { cand ->
                cand.dayIndex in loDay..hiDay &&
                    cand.sceneGroupId in loGrp..hiGrp &&
                    !isAdjacentDup(prev, replaceClipWithSelect(cur, cand)) &&
                    (next == null || !isAdjacentDup(replaceClipWithSelect(cur, cand), next))
            }
            if (repIdx >= 0) {
                val rep = unused.removeAt(repIdx)
                usedVideoIds.add(rep.videoId)
                mut[i] = replaceClipWithSelect(cur, rep)
                fixes++
                continue
            }

            // Tier 2B (v16.6 Long-Edit Strict-Chrono Twin Breaker):
            // When all unique videos are used (e.g. 4-min 54-clip edit), replace a back-to-back twin with an unused
            // clean secondary slice in the SAME chapter range whose videoId isn't within ±3 slots!
            val secIdx = unusedSecondary.indexOfFirst { cand ->
                val nearVids = (max(0, i - 3)..min(mut.lastIndex, i + 3)).map { mut[it].videoId }.toSet()
                cand.videoId !in nearVids &&
                    cand.isTruePersonShot() == wantP &&
                    cand.dayIndex in loDay..hiDay &&
                    cand.sceneGroupId in loGrp..hiGrp &&
                    !isAdjacentDup(prev, replaceClipWithSelect(cur, cand)) &&
                    (next == null || !isAdjacentDup(replaceClipWithSelect(cur, cand), next))
            }
            if (secIdx >= 0) {
                val rep = unusedSecondary.removeAt(secIdx)
                usedSelectIds.add(rep.id)
                mut[i] = replaceClipWithSelect(cur, rep)
                fixes++
                continue
            }

            // Tier 3 (v15.0 + v16.7 Strict-Chrono Guard): Adjacent Same-Day Chapter Rescue ONLY when NOT in strict-chrono mode!
            // (In strict-chrono mode, swapping across sceneGroupId would trigger hasCrossChapterTeleport and discard ALL Tier 1/2/2B fixes!)
            if (!enforceStrictChrono) {
                val adjSwapIdx = (0 until mut.size).firstOrNull { j ->
                    if (j == i || j == i - 1) return@firstOrNull false
                    val cand = mut[j]
                    if (isHardLocked(cand)) return@firstOrNull false
                    if (cand.dayIndex != cur.dayIndex || abs(cand.sceneGroupId - cur.sceneGroupId) > 1) return@firstOrNull false
                    val okAtI = !isAdjacentDup(prev, cand) && (i + 1 >= mut.size || !isAdjacentDup(cand, mut[i + 1]))
                    val okAtJ = (j == 0 || !isAdjacentDup(mut[j - 1], cur)) && (j + 1 >= mut.size || !isAdjacentDup(cur, mut[j + 1]))
                    okAtI && okAtJ
                }
                if (adjSwapIdx != null) {
                    mut[i] = mut[adjSwapIdx]
                    mut[adjSwapIdx] = cur
                    fixes++
                }
            }
        }
        if (fixes == 0) return null
        val key = "batchdup_${fixes}_${mut.hashCode()}"
        if (key in taboo) return null
        return key to doc.copy(clips = mut)
    }

    /**
     * v15.0 Candidate N: Transit Bloat Trimmer & Hero Elastic Flex!
     * Trims any bloated Tier-2 Transit B-roll (e.g. 5.7s crosswalk) down to ~1.8s and donates the saved time
     * to an adjacent Tier-1 Hero vista (strictly respecting sourceDurationSec & Golden Core)!
     */
    private fun mutateTrimTransitAndFlexHero(doc: TimelineDoc, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 2) return null
        val mut = clips.toMutableList()
        var changed = false
        for (i in 0 until mut.lastIndex) {
            val c = mut[i]
            if (isHardLocked(c)) continue
            if (ChapterStoryPlanner.isTransitBroll(c) && c.playDurationSec > 2.35f) {
                val cSpd = c.speed.coerceIn(0.5f, 2.0f)
                val targetSpan = (1.85f * cSpd).coerceAtMost(c.sourceDurationSec)
                val newOut = (c.inSec + targetSpan).coerceAtMost(c.sourceDurationSec)
                val savedPlaySec = ((c.outSec - newOut).coerceAtLeast(0f)) / cSpd
                if (newOut > c.inSec + 0.6f && savedPlaySec >= 0.35f) {
                    mut[i] = c.copy(outSec = newOut)
                    val neighborIdx = listOf(i + 1, i - 1).firstOrNull { idx ->
                        idx in mut.indices && !isHardLocked(mut[idx]) && !ChapterStoryPlanner.isTransitBroll(mut[idx]) &&
                            (mut[idx].outSec + 0.4f <= mut[idx].sourceDurationSec)
                    }
                    if (neighborIdx != null) {
                        val nb = mut[neighborIdx]
                        val nbSpd = nb.speed.coerceIn(0.5f, 2.0f)
                        val donatedRaw = min(savedPlaySec * nbSpd, (nb.sourceDurationSec - nb.outSec).coerceAtLeast(0f))
                        mut[neighborIdx] = nb.copy(outSec = (nb.outSec + donatedRaw).coerceAtMost(nb.sourceDurationSec))
                    }
                    changed = true
                }
            }
        }
        if (!changed) return null
        val key = "transitflex_${mut.hashCode()}"
        if (key in taboo) return null
        return key to doc.copy(clips = mut)
    }

    /**
     * v15.1 Candidate O: Person Background Whiplash Breaker!
     * Detects adjacent Person(Bg A) -> Person(Bg B) across different scenes/lighting and repairs it by:
     * 1) Swapping the 2nd person clip with a same-chapter or adjacent-same-day scenery shot, OR
     * 2) Replacing the weaker person clip with a chronological-safe unused establishing scenery shot!
     */
    private fun mutateBreakPersonBackgroundWhiplash(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4 || doc.peopleFocusBias >= 0.85f) return null
        val usedVideoIds = clips.map { it.videoId }.toSet()
        val unusedScenery = allSelects
            .filter { !it.excluded && it.narrativeRole != "物理隔離" && it.subjectType != SubjectType.NO_SUBJECT_DEFECT && !it.isTruePersonShot() && it.videoId !in usedVideoIds && !it.isAwkwardExpr && !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) }
            .sortedByDescending { it.highlightScore * 0.6f + it.aestheticScore * 0.4f }

        for (i in 1 until clips.size) {
            val prev = clips[i - 1]
            val cur = clips[i]
            if (isHardLocked(cur)) continue
            val isWhiplash = ChapterStoryPlanner.isPersonBackgroundWhiplash(
                prev.isTruePersonShot(), cur.isTruePersonShot(),
                prev.sceneGroupId, cur.sceneGroupId,
                prev.lightingMood, cur.lightingMood,
                prev.semanticSig, cur.semanticSig
            )
            if (!isWhiplash) continue

            // Strategy 1: Swap cur with a non-person establishing shot inside the SAME (dayIndex, sceneGroupId)
            val swapIdx = (i + 1 until clips.size).firstOrNull { j ->
                val cand = clips[j]
                !isHardLocked(cand) &&
                    !cand.isTruePersonShot() &&
                    cand.dayIndex == cur.dayIndex &&
                    cand.sceneGroupId == cur.sceneGroupId &&
                    "whiplash_swap_${cur.clipId}_${cand.clipId}" !in taboo
            }
            if (swapIdx != null) {
                val cand = clips[swapIdx]
                val key = "whiplash_swap_${cur.clipId}_${cand.clipId}"
                val mut = clips.toMutableList()
                mut[i] = cand
                mut[swapIdx] = cur
                return key to doc.copy(clips = mut)
            }

            // Strategy 2: Replace cur with an unused establishing scenery clip from the SAME chapter range
            val next = clips.getOrNull(i + 1)
            val loDay = min(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)
            val hiDay = max(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)
            val loGrp = min(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
            val hiGrp = max(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
            val rep = unusedScenery.firstOrNull { cand ->
                "whiplash_rep_${cur.clipId}_${cand.id}" !in taboo &&
                    cand.dayIndex in loDay..hiDay &&
                    cand.sceneGroupId in loGrp..hiGrp
            }
            if (rep != null) {
                val key = "whiplash_rep_${cur.clipId}_${rep.id}"
                val mut = clips.toMutableList()
                mut[i] = replaceClipWithSelect(cur, rep)
                return key to doc.copy(clips = mut)
            }
        }
        return null
    }

    /**
     * v16.0 Candidate P (RX_CLIMAX_UPGRADE):
     * Pinpoints a weak clip (< 0.68 aesthetic) sitting on an Act-3 Chorus or S_CLIMAX beat,
     * and upgrades it with the strongest S/A Crown Hero from the same chapter or chronological-safe unused bench
     * while strictly respecting people/scenery parity!
     */
    private fun mutateClimaxCrownUpgrade(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 3) return null
        val targetIdx = clips.indices.firstOrNull { idx ->
            val c = clips[idx]
            !isHardLocked(c) &&
                (c.actLabel.contains("高潮") || c.matchedCueTier.startsWith("S_CLIMAX")) &&
                c.aestheticScore < 0.68f
        } ?: return null
        val old = clips[targetIdx]
        val usedVids = clips.map { it.videoId }.toSet()
        val prev = clips.getOrNull(targetIdx - 1)
        val next = clips.getOrNull(targetIdx + 1)
        val loDay = min(prev?.dayIndex ?: old.dayIndex, next?.dayIndex ?: old.dayIndex)
        val hiDay = max(prev?.dayIndex ?: old.dayIndex, next?.dayIndex ?: old.dayIndex)
        val loGrp = min(prev?.sceneGroupId ?: old.sceneGroupId, next?.sceneGroupId ?: old.sceneGroupId)
        val hiGrp = max(prev?.sceneGroupId ?: old.sceneGroupId, next?.sceneGroupId ?: old.sceneGroupId)

        val benchHero = allSelects
            .filter {
                !it.excluded && it.videoId !in usedVids && !it.isAwkwardExpr &&
                    !it.faceExpressionLabel.contains("閉眼") && !ChapterStoryPlanner.isTransitBroll(it) &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                    it.aestheticScore >= max(0.70f, old.aestheticScore + 0.06f) &&
                    it.dayIndex in loDay..hiDay && it.sceneGroupId in loGrp..hiGrp &&
                    "climax_${old.clipId}_${it.id}" !in taboo
            }
            .sortedWith(compareByDescending<SelectClip> { it.isTruePersonShot() == old.isTruePersonShot() }.thenByDescending { it.aestheticScore })
            .firstOrNull()
        if (benchHero != null) {
            val key = "climax_${old.clipId}_${benchHero.id}"
            val mut = clips.toMutableList()
            mut[targetIdx] = replaceClipWithSelect(old, benchHero)
            return key to doc.copy(clips = mut)
        }
        return null
    }

    /**
     * v16.1 Candidate Q (RX_OUTRO_POLISH):
     * Replaces a masked walking selfie / awkward closer with a scenic/wide/back-view closer from the same final chapter
     * (via unused bench or same-chapter tail swap) while strictly preserving chronological order!
     */
    private fun mutatePolishOutro(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 3) return null
        val lastIdx = clips.lastIndex
        val last = clips[lastIdx]
        if (isHardLocked(last)) return null
        val usedVids = clips.map { it.videoId }.toSet()

        // 1. Try unused scenic closer in the SAME final chapter
        val benchCloser = allSelects
            .filter {
                !it.excluded && it.narrativeRole != "物理隔離" && it.subjectType != SubjectType.NO_SUBJECT_DEFECT && it.videoId !in usedVids && !it.isTruePersonShot() &&
                    !it.isAwkwardExpr && !ChapterStoryPlanner.isTransitBroll(it) &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                    it.dayIndex == last.dayIndex && it.sceneGroupId == last.sceneGroupId &&
                    "outro_rep_${last.clipId}_${it.id}" !in taboo
            }
            .sortedByDescending { it.aestheticScore + (if (it.shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE) 0.15f else 0f) }
            .firstOrNull()
        if (benchCloser != null) {
            val key = "outro_rep_${last.clipId}_${benchCloser.id}"
            val mut = clips.toMutableList()
            mut[lastIdx] = replaceClipWithSelect(last, benchCloser)
            return key to doc.copy(clips = mut)
        }

        // 2. Swap with a scenic shot inside the SAME final chapter
        val swapIdx = (max(1, lastIdx - 4) until lastIdx).lastOrNull { j ->
            val cand = clips[j]
            !isHardLocked(cand) && !cand.isTruePersonShot() &&
                cand.dayIndex == last.dayIndex && cand.sceneGroupId == last.sceneGroupId &&
                "outro_swap_${last.clipId}_${cand.clipId}" !in taboo
        }
        if (swapIdx != null) {
            val cand = clips[swapIdx]
            val key = "outro_swap_${last.clipId}_${cand.clipId}"
            val mut = clips.toMutableList()
            mut[lastIdx] = cand
            mut[swapIdx] = last
            return key to doc.copy(clips = mut)
        }
        return null
    }

    /**
     * v16.3 Candidate R (RX_MICRO_TRIM_DEFECT):
     * Pinpoints the first clip flagged by the 0.50s Full-Film Audit as having cropped-face / head-cut / closed-eyes
     * frames inside (inSec..outSec), and either:
     *  1) Surgically trims the defective leading/trailing frames at 0.10s precision using microSamples, OR
     *  2) Replaces an unsalvageable full-clip cropped shot with a clean same-chapter bench clip!
     */
    private fun mutateMicroTrimFramingDefect(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Triple<String, String, TimelineDoc>? {
        val audit = auditFullFilmAt050s(doc)
        val targetIdx = audit.defectClipIndices.firstOrNull { it in doc.clips.indices && !isHardLocked(doc.clips[it]) }
            ?: return null
        val c = doc.clips[targetIdx]

        // Strategy 1: 0.10s surgical trim inside microSamples if >= 1.1s clean run exists!
        if (c.microSamples.isNotEmpty()) {
            val active = c.microSamples.filter { it.tSec in (c.inSec - 0.05f)..(c.outSec + 0.05f) }.sortedBy { it.tSec }
            val cal = MediaAnalyzer.calibrateFramingAndTrim(active, c.inSec, c.outSec, c.peakSec)
            val key = "microtrim_cut_${c.clipId}_${(cal.cleanInSec * 10).toInt()}_${(cal.cleanOutSec * 10).toInt()}"
            if (key !in taboo && (cal.trimmedHeadBadSec >= 0.20f || cal.trimmedTailBadSec >= 0.20f) && (cal.cleanOutSec - cal.cleanInSec) >= 1.1f) {
                val mut = doc.clips.toMutableList()
                mut[targetIdx] = c.copy(
                    inSec = cal.cleanInSec,
                    outSec = cal.cleanOutSec,
                    stableInSec = max(c.stableInSec, cal.cleanInSec),
                    stableOutSec = min(c.stableOutSec, cal.cleanOutSec),
                    peakSec = cal.calibratedPeakSec,
                    coreStartSec = max(c.coreStartSec, cal.cleanInSec),
                    coreEndSec = min(c.coreEndSec, cal.cleanOutSec),
                    faceCroppedRatio = cal.faceCroppedRatio,
                    headCutRatio = cal.headCutRatio
                )
                return Triple(key, "修正 #${targetIdx + 1} 切頭/貼邊 → ${"%.1f".format(cal.cleanInSec)}s–${"%.1f".format(cal.cleanOutSec)}s", doc.copy(clips = mut))
            }
        }

        // Strategy 2: Full clip is cropped -> swap with clean same-chapter bench clip (respecting people parity!)
        val usedVids = doc.clips.map { it.videoId }.toSet()
        val rep = allSelects
            .filter {
                !it.excluded && it.videoId !in usedVids &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                    !it.isAwkwardExpr && !it.faceExpressionLabel.contains("閉眼") &&
                    it.dayIndex == c.dayIndex && it.sceneGroupId == c.sceneGroupId &&
                    "microtrim_rep_${c.clipId}_${it.id}" !in taboo
            }
            .sortedWith(compareByDescending<SelectClip> { it.isTruePersonShot() == c.isTruePersonShot() }.thenByDescending { it.aestheticScore })
            .firstOrNull()
        if (rep != null) {
            val key = "microtrim_rep_${c.clipId}_${rep.id}"
            val mut = doc.clips.toMutableList()
            mut[targetIdx] = replaceClipWithSelect(c, rep)
            return Triple(key, "替換 #${targetIdx + 1} 切頭全段 → 乾淨同站鏡", doc.copy(clips = mut))
        }
        return null
    }

    /**
     * v16.7 Candidate S (RX_PEOPLE_RATIO_DRIFT):
     * Actively steers real time-weighted people percentage toward user's peopleFocusBias slider
     * by swapping the weakest soft clip of the over-represented class with a clean unused bench clip
     * of the under-represented class inside the same chronological chapter range!
     */
    private fun mutateCorrectPeopleRatio(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Triple<String, String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4 || allSelects.isEmpty()) return null
        val audit = auditFullFilmAt050s(doc)
        val targetPct = (doc.peopleFocusBias * 100f).roundToInt().coerceIn(0, 100)
        val diff = audit.timeWeightedPeoplePct - targetPct
        if (abs(diff) < 12) return null
        val needMorePeople = diff < 0
        val usedVids = clips.map { it.videoId }.toSet()
        val bench = allSelects
            .filter {
                !it.excluded && it.videoId !in usedVids &&
                    it.isTruePersonShot() == needMorePeople &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                    !it.isAwkwardExpr && !it.faceExpressionLabel.contains("閉眼") &&
                    !ChapterStoryPlanner.isTransitBroll(it)
            }
            .sortedByDescending { it.highlightScore * 0.55f + it.aestheticScore * 0.45f }
        if (bench.isEmpty()) return null

        val strictChrono = doc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL && doc.highlightOrderBias < 0.70f
        val candidatesIdx = (1 until clips.lastIndex)
            .filter { !isHardLocked(clips[it]) && clips[it].isTruePersonShot() != needMorePeople }
            .sortedBy { clips[it].aestheticScore }

        for (idx in candidatesIdx) {
            val old = clips[idx]
            val prev = clips[idx - 1]
            val next = clips[idx + 1]
            val loDay = min(prev.dayIndex, next.dayIndex)
            val hiDay = max(prev.dayIndex, next.dayIndex)
            val loGrp = min(prev.sceneGroupId, next.sceneGroupId)
            val hiGrp = max(prev.sceneGroupId, next.sceneGroupId)
            val rep = bench.firstOrNull { cand ->
                val key = "people_${old.clipId}_${cand.id}"
                val chronoOk = !strictChrono || (cand.dayIndex in loDay..hiDay && cand.sceneGroupId in loGrp..hiGrp)
                val repClip = replaceClipWithSelect(old, cand)
                key !in taboo && chronoOk && !isAdjacentDup(prev, repClip) && !isAdjacentDup(repClip, next)
            }
            if (rep != null) {
                val key = "people_${old.clipId}_${rep.id}"
                val mut = clips.toMutableList()
                mut[idx] = replaceClipWithSelect(old, rep)
                val dir = if (needMorePeople) "補人" else "補景"
                return Triple(key, "$dir(${audit.timeWeightedPeoplePct}%→目標$targetPct%)", doc.copy(clips = mut))
            }
        }
        return null
    }

    /**
     * v16.7 Candidate T (RX_SEAM_POLISH):
     * Pinpoints the first adjacent cut seam flagged by 0.10s continuity check (luma jump > 0.38, focusX jump > 0.42, or bad entry frame)
     * and nudges cur.inSec forward by 0.10s–0.40s (preserving duration if headroom exists) to land on a smoother 0.10s microSample!
     */
    private fun mutatePolishCutSeam(doc: TimelineDoc, taboo: Set<String>): Triple<String, String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 2) return null
        for (i in 1 until clips.size) {
            val prev = clips[i - 1]
            val cur = clips[i]
            if (prev.clipKind != ClipKind.VIDEO || cur.clipKind != ClipKind.VIDEO || isHardLocked(cur)) continue
            if (cur.microSamples.size < 4) continue
            val pOut = prev.microSamples.minByOrNull { abs(it.tSec - prev.outSec) } ?: continue
            val cIn = cur.microSamples.minByOrNull { abs(it.tSec - cur.inSec) } ?: continue
            val seamBad = abs(pOut.luma - cIn.luma) > 0.38f || abs(pOut.focusX - cIn.focusX) > 0.42f || cIn.faceCropped || cIn.headCut
            if (!seamBad) continue

            val span = cur.outSec - cur.inSec
            val maxShift = min(0.50f, (cur.stableOutSec - cur.outSec).coerceAtLeast(0f))
            if (maxShift < 0.10f) continue
            val better = cur.microSamples
                .filter { it.tSec in (cur.inSec + 0.08f)..(cur.inSec + maxShift + 0.02f) && !it.faceCropped && !it.headCut }
                .minByOrNull { abs(pOut.luma - it.luma) + abs(pOut.focusX - it.focusX) }
                ?: continue
            val shift = (better.tSec - cur.inSec).coerceIn(0.10f, maxShift)
            val newIn = ((cur.inSec + shift) * 10f).roundToInt() / 10f
            val newOut = (newIn + span).coerceAtMost(cur.sourceDurationSec)
            val key = "seam_${cur.clipId}_${(newIn * 10).toInt()}"
            if (key in taboo) continue
            val mut = clips.toMutableList()
            mut[i] = cur.copy(
                inSec = newIn,
                outSec = newOut,
                coreStartSec = max(cur.coreStartSec, newIn),
                coreEndSec = min(cur.coreEndSec, newOut)
            )
            return Triple(key, "微調 #${i + 1} 接縫 +${"%.1f".format(shift)}s", doc.copy(clips = mut))
        }
        return null
    }

    /**
     * v17.0 Candidate U (RX_ABA_PINGPONG):
     * Breaks A-B-A / A-B-A-B ping-pong echoes (e.g. #18 Omikuji -> #19 Torii -> #20 Omikuji -> #21 Torii)
     * by replacing the 2nd echo with a clean unused bench clip in the same chapter range OR swapping it far away!
     */
    private fun mutateBreakABAPingPong(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Triple<String, String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4) return null
        val usedVids = clips.map { it.videoId }.toSet()
        for (i in 2 until clips.size) {
            val prev2 = clips[i - 2]
            val cur = clips[i]
            if (isHardLocked(cur) || cur.clipKind != ClipKind.VIDEO || prev2.clipKind != ClipKind.VIDEO) continue
            if (prev2.isStepProgression && cur.isStepProgression) continue
            val isEcho = prev2.videoId == cur.videoId || (prev2.siblingGroupId > 0 && prev2.siblingGroupId == cur.siblingGroupId)
            if (!isEcho) continue

            val prev = clips[i - 1]
            val next = clips.getOrNull(i + 1)
            val loDay = min(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)
            val hiDay = max(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)
            val loGrp = min(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
            val hiGrp = max(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
            val nearVids = (max(0, i - 3)..min(clips.lastIndex, i + 3)).map { clips[it].videoId }.toSet()

            val usedSelectIds = clips.map { it.selectId }.toSet()
            // Strategy 1: Replace with clean unused bench clip (or unused secondary slice >=4 slots away on 3-4m edits!)
            val rep = allSelects
                .filter {
                    !it.excluded && it.videoId !in usedVids && it.videoId !in nearVids &&
                        !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                        !it.isAwkwardExpr && !it.faceExpressionLabel.contains("閉眼") &&
                        it.dayIndex in loDay..hiDay && it.sceneGroupId in loGrp..hiGrp &&
                        "aba_rep_${cur.clipId}_${it.id}" !in taboo
                }
                .sortedWith(compareByDescending<SelectClip> { it.isTruePersonShot() == cur.isTruePersonShot() }.thenByDescending { it.aestheticScore })
                .firstOrNull()
                ?: allSelects
                    .filter {
                        !it.excluded && it.id !in usedSelectIds && it.videoId !in nearVids &&
                            !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) &&
                            !it.isAwkwardExpr && !it.faceExpressionLabel.contains("閉眼") &&
                            it.dayIndex in loDay..hiDay && it.sceneGroupId in loGrp..hiGrp &&
                            "aba_rep_${cur.clipId}_${it.id}" !in taboo
                    }
                    .sortedWith(compareByDescending<SelectClip> { it.isTruePersonShot() == cur.isTruePersonShot() }.thenByDescending { it.aestheticScore })
                    .firstOrNull()
            if (rep != null) {
                val key = "aba_rep_${cur.clipId}_${rep.id}"
                val mut = clips.toMutableList()
                mut[i] = replaceClipWithSelect(cur, rep)
                return Triple(key, "替換 #${i + 1} 乒乓重複鏡", doc.copy(clips = mut))
            }

            // Strategy 2: Swap with a same-chapter (or same-day adjacent stop in Zone 3+!) clip at distance >= 3
            val allowAdjStop = doc.highlightOrderBias > 0.45f || doc.hookStyle != com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL
            val swapIdx = clips.indices.firstOrNull { j ->
                if (abs(j - i) < 3 || isHardLocked(clips[j])) return@firstOrNull false
                val cand = clips[j]
                val chOk = if (allowAdjStop) {
                    cand.dayIndex == cur.dayIndex && abs(cand.sceneGroupId - cur.sceneGroupId) <= 1
                } else {
                    cand.dayIndex == cur.dayIndex && cand.sceneGroupId == cur.sceneGroupId
                }
                if (!chOk) return@firstOrNull false
                val key = "aba_swap_${cur.clipId}_${cand.clipId}"
                if (key in taboo) return@firstOrNull false
                val testMut = clips.toMutableList()
                testMut[i] = cand
                testMut[j] = cur
                countAbaPingPong(testMut) < countAbaPingPong(clips) &&
                    !isAdjacentDup(prev, cand) &&
                    (next == null || !isAdjacentDup(cand, next))
            }
            if (swapIdx != null) {
                val cand = clips[swapIdx]
                val key = "aba_swap_${cur.clipId}_${cand.clipId}"
                val mut = clips.toMutableList()
                mut[i] = cand
                mut[swapIdx] = cur
                return Triple(key, "拉開 #${i + 1} 乒乓間距", doc.copy(clips = mut))
            }
        }
        return null
    }

    /** v22.1 Candidate V: Injects human-editor breathing contrast when 4+ consecutive clips have nearly identical duration! */
    private fun mutateInjectBreathingContrast(
        doc: TimelineDoc,
        taboo: Set<String>
    ): Triple<String, String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 6) return null
        for (i in 1 until clips.size - 3) {
            val window = clips.subList(i, i + 4)
            if (window.any { isHardLocked(it) }) continue
            val durs = window.map { it.playDurationSec }
            if ((durs.maxOrNull() ?: 0f) - (durs.minOrNull() ?: 0f) < 0.72f) {
                val holdLocal = window.indices.maxByOrNull { k ->
                    val c = window[k]
                    val headroom = (c.stableOutSec - c.outSec).coerceAtLeast(0f)
                    val roleBonus = if (c.root6NarrativeRole == "BREATHING_VISTA" || c.root6NarrativeRole == "ESTABLISHER") 0.8f else 0f
                    headroom + roleBonus + c.aestheticScore * 0.4f
                } ?: continue
                val trimLocal = (0..3).firstOrNull { k ->
                    k != holdLocal && window[k].playDurationSec >= 1.95f &&
                        (window[k].outSec - 0.35f * window[k].speed) >= max(window[k].coreEndSec, window[k].inSec + 1.15f)
                } ?: continue
                val holdIdx = i + holdLocal
                val trimIdx = i + trimLocal
                val holdClip = clips[holdIdx]
                val trimClip = clips[trimIdx]
                val extendBy = min(0.55f * holdClip.speed, (holdClip.stableOutSec - holdClip.outSec).coerceAtLeast(0f))
                if (extendBy < 0.25f) continue
                val key = "breath_${holdClip.clipId}_${trimClip.clipId}"
                if (key in taboo) continue
                val mut = clips.toMutableList()
                mut[holdIdx] = holdClip.copy(outSec = holdClip.outSec + extendBy)
                mut[trimIdx] = trimClip.copy(outSec = (trimClip.outSec - 0.35f * trimClip.speed).coerceAtLeast(trimClip.coreEndSec))
                return Triple(key, "拉長#${holdIdx + 1}留白並收緊#${trimIdx + 1}", doc.copy(clips = mut))
            }
        }
        return null
    }

    /** v22.1 Candidate W: Extends final clip outro hold cleanly when it ends too abruptly and has clean headroom! */
    private fun mutateExtendOutroHold(
        doc: TimelineDoc,
        taboo: Set<String>
    ): Triple<String, String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 3) return null
        val last = clips.lastOrNull() ?: return null
        if (isHardLocked(last)) return null
        val needMore = last.playDurationSec < 2.65f || last.outSec < last.actionHoldEndSec - 0.15f
        val headroom = (last.stableOutSec - last.outSec).coerceAtLeast(0f)
        if (!needMore || headroom < 0.30f) return null
        val targetOut = min(last.stableOutSec, max(last.actionHoldEndSec, last.inSec + 3.2f * last.speed))
        if (targetOut <= last.outSec + 0.20f) return null
        val key = "outro_hold_${last.clipId}_${(targetOut * 10).toInt()}"
        if (key in taboo) return null
        val mut = clips.toMutableList()
        val addedPlay = (targetOut - last.outSec) / last.speed.coerceAtLeast(0.5f)
        mut[mut.lastIndex] = last.copy(outSec = targetOut)
        // v23.0 Duration-Balance Guard: trim an earlier over-long non-locked clip slightly so total duration stays tight on 60s!
        if (addedPlay > 0.25f) {
            val donorIdx = (1 until mut.lastIndex).maxByOrNull { idx ->
                val c = mut[idx]
                if (isHardLocked(c)) -1f else c.playDurationSec - (c.coreEndSec - c.inSec) / c.speed.coerceAtLeast(0.5f)
            } ?: -1
            if (donorIdx >= 0) {
                val donor = mut[donorIdx]
                val trimRaw = min(addedPlay * donor.speed, (donor.outSec - max(donor.coreEndSec, donor.inSec + 1.25f)).coerceAtLeast(0f))
                if (trimRaw >= 0.20f) mut[donorIdx] = donor.copy(outSec = donor.outSec - trimRaw)
            }
        }
        return Triple(key, "尾段延展至${String.format(java.util.Locale.US, "%.1f", (targetOut - last.inSec) / last.speed.coerceAtLeast(0.5f))}s餘韻", doc.copy(clips = mut))
    }

    /** v22.1 Candidate X: Swaps misplaced TRANSIT_CONNECTOR at Opening/Outro with a same-chapter narrative hero! */
    private fun mutateFixIntentMismatch(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Triple<String, String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4 || allSelects.isEmpty()) return null
        val usedVideoIds = clips.map { it.videoId }.toSet()
        val targetIdx = listOf(0, clips.lastIndex).firstOrNull { idx ->
            val c = clips[idx]
            !isHardLocked(c) && (c.root6NarrativeRole == "TRANSIT_CONNECTOR" || c.root5Intent == "INTENT_TRANSIT_BRIDGE")
        } ?: return null
        val old = clips[targetIdx]
        val strictChrono = doc.hookStyle == com.travelaieditor.nativeapp.model.HookStyle.CHRONOLOGICAL && doc.highlightOrderBias < 0.70f
        val neighborCapMs = if (targetIdx == 0) clips.getOrNull(1)?.capturedAtMs ?: Long.MAX_VALUE else clips.getOrNull(clips.lastIndex - 1)?.capturedAtMs ?: 0L
        val rep = allSelects.filter { cand ->
            val chronoOk = !strictChrono || cand.capturedAtMs <= 0L || neighborCapMs <= 0L ||
                (if (targetIdx == 0) cand.capturedAtMs <= neighborCapMs else cand.capturedAtMs >= neighborCapMs)
            !cand.excluded && cand.videoId !in usedVideoIds &&
                cand.sceneGroupId == old.sceneGroupId &&
                chronoOk &&
                cand.root6NarrativeRole != "TRANSIT_CONNECTOR" &&
                cand.root5Intent != "INTENT_TRANSIT_BRIDGE" &&
                !cand.isAwkwardExpr && !ChapterStoryPlanner.isSevereFaceOrHeadCrop(cand)
        }.maxByOrNull { cand ->
            val slotBonus = if (targetIdx == 0 && cand.root6NarrativeRole in setOf("HOOK_MAGNET", "ESTABLISHER")) 0.35f
            else if (targetIdx == clips.lastIndex && cand.root6NarrativeRole in setOf("CLOSER_ECHO", "BREATHING_VISTA")) 0.35f
            else 0f
            cand.highlightScore * 0.55f + cand.aestheticScore * 0.45f + slotBonus
        } ?: return null
        val key = "intent_${old.clipId}_${rep.id}"
        if (key in taboo) return null
        val mut = clips.toMutableList()
        mut[targetIdx] = replaceClipWithSelect(old, rep)
        val slotName = if (targetIdx == 0) "開場" else "結尾"
        return Triple(key, "${slotName}過場鏡換為敘事主鏡", doc.copy(clips = mut))
    }

    /** v14.0 + v16.7 + v22.1 Unified 10-Axis + 6D Swap Helper: copies 100% of SelectClip DNA onto TimelineClip! */
    private fun replaceClipWithSelect(old: TimelineClip, rep: SelectClip): TimelineClip = old.copy(
        selectId = rep.id, videoId = rep.videoId, uri = rep.uri, displayName = rep.displayName,
        sourceDurationSec = rep.sourceDurationSec, inSec = rep.inSec, outSec = rep.outSec,
        stableInSec = rep.stableInSec, stableOutSec = rep.stableOutSec, colorTag = rep.colorTag,
        rollType = rep.rollType, shotScale = rep.shotScale, lightingMood = rep.lightingMood,
        hasPeople = rep.hasPeople, hasSpeech = rep.hasSpeech, personRole = rep.personRole,
        subjectType = rep.subjectType, aestheticScore = rep.aestheticScore,
        motionScore = rep.motionScore, colorTemp = rep.colorTemp, semanticSig = rep.semanticSig,
        peakSec = rep.peakSec, coreStartSec = rep.coreStartSec, coreEndSec = rep.coreEndSec,
        actionStartSec = rep.actionStartSec, actionHoldEndSec = rep.actionHoldEndSec,
        sceneGroupId = rep.sceneGroupId, dayIndex = rep.dayIndex,
        capturedAtMs = rep.capturedAtMs, panX = rep.panX, endsWithSettle = rep.endsWithSettle,
        audioSceneTag = rep.audioSceneTag, lufsNormGain = rep.lufsNormGain,
        detectedSignText = rep.detectedSignText, hasActionPose = rep.hasActionPose,
        clipTopSummary = rep.clipTopSummary, faceExpressionLabel = rep.faceExpressionLabel,
        nimaScore10 = rep.nimaScore10, headYawDeg = rep.headYawDeg,
        subjectTopY = rep.subjectTopY, isBacklitDarkSubject = rep.isBacklitDarkSubject,
        faceAreaRatio = rep.faceAreaRatio, personBehaviorTag = rep.personBehaviorTag,
        isGroupHero = rep.isGroupHero, isAnimalHero = rep.isAnimalHero,
        emotionalEnergy = rep.emotionalEnergy, storyRole = rep.storyRole,
        trajectoryType = rep.trajectoryType, minReadabilitySec = rep.minReadabilitySec,
        isAwkwardExpr = rep.isAwkwardExpr, audioCutFitness = rep.audioCutFitness,
        nativeAudioPriority = rep.nativeAudioPriority, windClippedNoise = rep.windClippedNoise,
        siblingGroupId = rep.siblingGroupId, tripUniqueness = rep.tripUniqueness,
        isStepProgression = rep.isStepProgression, envProfile = rep.envProfile,
        captureGrammar = rep.captureGrammar,
        faceCroppedRatio = rep.faceCroppedRatio,
        headCutRatio = rep.headCutRatio,
        forensicNotebook = rep.forensicNotebook,
        microSamples = rep.microSamples,
        root1Entity = rep.root1Entity,
        root2Activity = rep.root2Activity,
        root3Place = rep.root3Place,
        root4Climate = rep.root4Climate,
        root5Intent = rep.root5Intent,
        secondarySubjectType = rep.secondarySubjectType,
        root6NarrativeRole = rep.root6NarrativeRole,
        cognitiveTrunkId = rep.cognitiveTrunkId,
        narrativeRole = rep.narrativeRole,
        cameraGrammarTag = rep.cameraGrammarTag,
        cropPanX = if (old.cropPanX != 0f || old.cropPanEndX != 0f) ((0.5f - rep.focusStartX) * 0.65f).coerceIn(-0.35f, 0.35f) else 0f,
        cropPanEndX = if (old.cropPanX != 0f || old.cropPanEndX != 0f) ((0.5f - rep.focusEndX) * 0.65f).coerceIn(-0.35f, 0.35f) else 0f,
        exposure = if (rep.isBacklitDarkSubject && rep.envProfile != "SILHOUETTE_ART") 0.08f else 0f,
        thumbnail = rep.thumbnail
    )

    private fun mutateSwapWeakOrDuplicate(doc: TimelineDoc, allSelects: List<SelectClip>, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 3 || allSelects.isEmpty()) return null
        val usedVideoIds = clips.map { it.videoId }.toSet()
        val unused = allSelects.filter { !it.excluded && it.videoId !in usedVideoIds && !it.faceExpressionLabel.contains("閉眼") && !it.isAwkwardExpr && !ChapterStoryPlanner.isSevereFaceOrHeadCrop(it) }
            .sortedByDescending { it.highlightScore + it.aestheticScore * 0.4f }
        if (unused.isEmpty()) return null

        // Find worst soft clip (Closed-Eyes/Awkward FIRST, then unified isAdjacentDup, else lowest aestheticScore)
        var targetIdx = clips.indices.firstOrNull { !isHardLocked(clips[it]) && (clips[it].faceExpressionLabel.contains("閉眼") || clips[it].isAwkwardExpr) } ?: -1
        if (targetIdx < 0) {
            for (i in 1 until clips.size) {
                if (isHardLocked(clips[i])) continue
                if (isAdjacentDup(clips[i - 1], clips[i])) {
                    targetIdx = i
                    break
                }
            }
        }
        if (targetIdx < 0) {
            targetIdx = clips.indices.filter { !isHardLocked(clips[it]) }
                .minByOrNull { clips[it].aestheticScore } ?: return null
        }
        val old = clips[targetIdx]
        val wantParity = old.isTruePersonShot()
        val strictChrono = doc.highlightOrderBias < 0.70f && doc.hookStyle != com.travelaieditor.nativeapp.model.HookStyle.MONTAGE_TEASER
        // v16.0 Strict Quota Parity Lock: prefer replacing people->people and scenery->scenery so user's slider NEVER drifts!
        val replacement = unused.firstOrNull { cand ->
            val key = "swap_${old.clipId}_${cand.id}"
            key !in taboo && cand.isTruePersonShot() == wantParity && cand.dayIndex == old.dayIndex && cand.sceneGroupId == old.sceneGroupId && cand.aestheticScore >= old.aestheticScore + 0.03f
        } ?: unused.firstOrNull { cand ->
            val key = "swap_${old.clipId}_${cand.id}"
            key !in taboo && cand.dayIndex == old.dayIndex && cand.sceneGroupId == old.sceneGroupId && cand.aestheticScore >= old.aestheticScore + 0.03f
        } ?: if (!strictChrono) {
            unused.firstOrNull { cand ->
                val key = "swap_${old.clipId}_${cand.id}"
                key !in taboo && cand.isTruePersonShot() == wantParity && cand.aestheticScore >= old.aestheticScore + 0.08f
            }
        } else null
        if (replacement == null) return null

        val key = "swap_${old.clipId}_${replacement.id}"
        val mut = clips.toMutableList()
        mut[targetIdx] = replaceClipWithSelect(old, replacement)
        return key to doc.copy(clips = mut)
    }

    /**
     * v14.0 Candidate E: Detects >=3 consecutive person CLOSE_UP clips using unified isTruePersonShot()
     * and swaps the weakest middle one with an unused non-person establishing clip while preserving 10-Axis DNA!
     */
    private fun mutateBreakSelfieStreak(doc: TimelineDoc, allSelects: List<SelectClip>, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4 || doc.peopleFocusBias >= 0.85f) return null
        val usedVideoIds = clips.map { it.videoId }.toSet()
        val unusedScenery = allSelects
            .filter { !it.excluded && !it.isTruePersonShot() && it.videoId !in usedVideoIds }
            .sortedByDescending { it.highlightScore + it.aestheticScore * 0.4f }
        if (unusedScenery.isEmpty()) return null

        val strictChrono = doc.highlightOrderBias < 0.70f && doc.hookStyle != com.travelaieditor.nativeapp.model.HookStyle.MONTAGE_TEASER
        var streak = 0
        for (i in clips.indices) {
            val c = clips[i]
            val isSelfieClose = c.isTruePersonShot() && c.shotScale == com.travelaieditor.nativeapp.model.ShotScale.CLOSE_UP
            if (isSelfieClose) {
                streak++
                if (streak >= 3 && !isHardLocked(c)) {
                    val rep = unusedScenery.firstOrNull { cand ->
                        "streak_${c.clipId}_${cand.id}" !in taboo && cand.dayIndex == c.dayIndex && abs(cand.sceneGroupId - c.sceneGroupId) <= 1
                    } ?: if (!strictChrono) {
                        unusedScenery.firstOrNull { cand -> "streak_${c.clipId}_${cand.id}" !in taboo }
                    } else null
                    if (rep == null) return null
                    val key = "streak_${c.clipId}_${rep.id}"
                    val mut = clips.toMutableList()
                    mut[i] = replaceClipWithSelect(c, rep)
                    return key to doc.copy(clips = mut)
                }
            } else {
                streak = 0
            }
        }
        return null
    }

    /**
     * v9.2 Candidate F: Pool-Wide Bench Substitution targeting same-scale clashes or lowest-quality soft clips,
     * pulling a fresh unused clip from the bench while respecting monotonic chapter order!
     */
    private fun mutatePoolWideScaleAndQualitySwap(doc: TimelineDoc, allSelects: List<SelectClip>, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 4 || allSelects.isEmpty()) return null
        val usedVideoIds = clips.map { it.videoId }.toSet()
        val unused = allSelects.filter { !it.excluded && it.videoId !in usedVideoIds }
            .sortedByDescending { it.highlightScore * 0.6f + it.aestheticScore * 0.4f }
        if (unused.isEmpty()) return null

        // Target the soft clip with a same-scale clash on BOTH sides or lowest aesthetic score
        var targetIdx = -1
        for (i in 1 until clips.lastIndex) {
            if (isHardLocked(clips[i])) continue
            if (clips[i].shotScale == clips[i - 1].shotScale && clips[i].shotScale == clips[i + 1].shotScale) {
                targetIdx = i
                break
            }
        }
        if (targetIdx < 0) {
            targetIdx = (1 until clips.lastIndex).filter { !isHardLocked(clips[it]) }
                .firstOrNull { clips[it].shotScale == clips[it - 1].shotScale } ?: return null
        }
        val old = clips[targetIdx]
        val prevGrp = clips[targetIdx - 1].sceneGroupId
        val nextGrp = clips[targetIdx + 1].sceneGroupId
        val prevDay = clips[targetIdx - 1].dayIndex
        val nextDay = clips[targetIdx + 1].dayIndex
        val strictChrono = doc.highlightOrderBias < 0.70f && doc.hookStyle != com.travelaieditor.nativeapp.model.HookStyle.MONTAGE_TEASER
        val wantParity = old.isTruePersonShot()
        val rep = unused.firstOrNull { cand ->
            val key = "bench_${old.clipId}_${cand.id}"
            val chronoOk = cand.dayIndex in min(prevDay, nextDay)..max(prevDay, nextDay) &&
                cand.sceneGroupId in min(prevGrp, nextGrp)..max(prevGrp, nextGrp)
            key !in taboo && cand.isTruePersonShot() == wantParity && !ChapterStoryPlanner.isSevereFaceOrHeadCrop(cand) && cand.shotScale != old.shotScale && chronoOk
        } ?: if (!strictChrono) {
            unused.firstOrNull { cand ->
                val key = "bench_${old.clipId}_${cand.id}"
                key !in taboo && cand.isTruePersonShot() == wantParity && !ChapterStoryPlanner.isSevereFaceOrHeadCrop(cand) && cand.shotScale != old.shotScale && cand.aestheticScore >= old.aestheticScore
            }
        } else null
        if (rep == null) return null

        val key = "bench_${old.clipId}_${rep.id}"
        val mut = clips.toMutableList()
        mut[targetIdx] = replaceClipWithSelect(old, rep)
        return key to doc.copy(clips = mut)
    }

    /** v14.0 Bug 6 Fix: Strict Narrative Compliance Gate checking BOTH dayIndex AND sceneGroupId! */
    private fun hasCrossChapterTeleport(doc: TimelineDoc, maxSameDayDrift: Int = 0): Boolean {
        val softVideos = doc.clips.filter { it.clipKind == ClipKind.VIDEO && !it.bypassSelfReview && !isHardLocked(it) && it.sceneGroupId > 0 }
        for (i in 1 until softVideos.size) {
            val prev = softVideos[i - 1]
            val cur = softVideos[i]
            if (cur.dayIndex < prev.dayIndex) return true
            if (cur.dayIndex == prev.dayIndex && cur.sceneGroupId < prev.sceneGroupId - maxSameDayDrift) return true
        }
        return false
    }

    /** v10.0 Candidate G: Re-slices a soft clip to a higher-aesthetic non-overlapping slice from the SAME video file! */
    private fun mutateResliceGoldenCore(doc: TimelineDoc, allSelects: List<SelectClip>, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.isEmpty() || allSelects.isEmpty()) return null
        val byVideo = allSelects.filter { !it.excluded }.groupBy { it.videoId }
        for (i in clips.indices) {
            val c = clips[i]
            if (isHardLocked(c)) continue
            val alt = byVideo[c.videoId]?.firstOrNull { cand ->
                cand.id != c.selectId &&
                    "reslice_${c.clipId}_${cand.id}" !in taboo &&
                    abs(cand.inSec - c.inSec) >= 2.5f &&
                    cand.aestheticScore > c.aestheticScore + 0.04f
            } ?: continue
            val key = "reslice_${c.clipId}_${alt.id}"
            val mut = clips.toMutableList()
            mut[i] = c.copy(
                selectId = alt.id,
                inSec = alt.inSec,
                outSec = alt.outSec,
                peakSec = alt.peakSec,
                coreStartSec = alt.coreStartSec,
                coreEndSec = alt.coreEndSec,
                actionHoldEndSec = alt.actionHoldEndSec,
                aestheticScore = alt.aestheticScore,
                shotScale = alt.shotScale,
                thumbnail = alt.thumbnail
            )
            return key to doc.copy(clips = mut)
        }
        return null
    }

    /**
     * v11.0 Candidate H: Breathing Trim Outside Golden Core.
     * Finds two adjacent soft clips with nearly identical duration (<0.42s apart) and gently extends one / trims the other
     * STRICTLY outside their [coreStartSec..max(coreEndSec, actionHoldEndSec)] envelope!
     */
    private fun mutateTrimBreathingOutsideCore(doc: TimelineDoc, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 3) return null
        for (i in 0 until clips.lastIndex) {
            val a = clips[i]
            val b = clips[i + 1]
            if (isHardLocked(a) || isHardLocked(b)) continue
            if (abs(a.playDurationSec - b.playDurationSec) >= 0.48f) continue
            val key = "trim_${a.clipId}_${b.clipId}"
            if (key in taboo) continue

            // Extend the higher-aesthetic clip by +0.35s (within source) and trim the other by -0.35s (outside golden core!)
            val aCoreHi = max(a.coreEndSec, a.actionHoldEndSec)
            val bCoreHi = max(b.coreEndSec, b.actionHoldEndSec)
            val canExtendA = a.outSec + 0.35f <= a.sourceDurationSec
            val canTrimB = (b.outSec - 0.35f) >= bCoreHi && (b.outSec - 0.35f - b.inSec) >= 1.15f
            if (canExtendA && canTrimB) {
                val mut = clips.toMutableList()
                mut[i] = a.copy(outSec = (a.outSec + 0.35f).coerceAtMost(a.sourceDurationSec))
                mut[i + 1] = b.copy(outSec = (b.outSec - 0.35f).coerceAtLeast(b.inSec + 1.1f))
                return key to doc.copy(clips = mut)
            }
            val canExtendB = b.outSec + 0.35f <= b.sourceDurationSec
            val canTrimA = (a.outSec - 0.35f) >= aCoreHi && (a.outSec - 0.35f - a.inSec) >= 1.15f
            if (canExtendB && canTrimA) {
                val mut = clips.toMutableList()
                mut[i] = a.copy(outSec = (a.outSec - 0.35f).coerceAtLeast(a.inSec + 1.1f))
                mut[i + 1] = b.copy(outSec = (b.outSec + 0.35f).coerceAtMost(b.sourceDurationSec))
                return key to doc.copy(clips = mut)
            }
        }
        return null
    }

    /**
     * v11.0 Candidate I: Dual-Bench Plateau Escape.
     * When single-clip mutations plateau below 95, swaps 2 weakest soft clips simultaneously from the unused bench
     * while preserving monotonic chapter order and avoiding blinking faces!
     */
    private fun mutateDualBenchEscape(doc: TimelineDoc, allSelects: List<SelectClip>, taboo: Set<String>): Pair<String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 5 || allSelects.isEmpty()) return null
        val usedVideoIds = clips.map { it.videoId }.toMutableSet()
        val unused = allSelects.filter { !it.excluded && it.videoId !in usedVideoIds && !it.faceExpressionLabel.contains("閉眼") }
            .sortedByDescending { it.highlightScore * 0.6f + it.aestheticScore * 0.4f }
            .toMutableList()
        if (unused.size < 2) return null

        val weakestTwo = (1 until clips.lastIndex)
            .filter { !isHardLocked(clips[it]) }
            .sortedBy { clips[it].aestheticScore }
            .take(2)
        if (weakestTwo.size < 2) return null

        val mut = clips.toMutableList()
        val keys = mutableListOf<String>()
        var replaced = 0
        for (idx in weakestTwo) {
            val old = mut[idx]
            val prevGrp = mut[idx - 1].sceneGroupId
            val nextGrp = mut[idx + 1].sceneGroupId
            val oldParity = old.isTruePersonShot()
            val repIdx = unused.indexOfFirst { cand ->
                cand.videoId !in usedVideoIds &&
                    cand.isTruePersonShot() == oldParity &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(cand) &&
                    cand.sceneGroupId in min(prevGrp, nextGrp)..max(prevGrp, nextGrp) &&
                    cand.shotScale != mut[idx - 1].shotScale
            }.takeIf { it >= 0 } ?: unused.indexOfFirst { cand ->
                cand.videoId !in usedVideoIds &&
                    cand.isTruePersonShot() == oldParity &&
                    !ChapterStoryPlanner.isSevereFaceOrHeadCrop(cand) &&
                    cand.sceneGroupId in min(prevGrp, nextGrp)..max(prevGrp, nextGrp)
            }
            if (repIdx >= 0) {
                val rep = unused.removeAt(repIdx)
                usedVideoIds.add(rep.videoId)
                mut[idx] = replaceClipWithSelect(old, rep)
                keys.add("${old.clipId}_${rep.id}")
                replaced++
            }
        }
        if (replaced < 2) return null
        val key = "dual_${keys.joinToString("_")}"
        if (key in taboo) return null
        return key to doc.copy(clips = mut)
    }

    /**
     * v14.0 Candidate K: Fault-Clip Scalpel Surgeon (Bug 5 & Bug 6 Fix!):
     * Pinpoints the FIRST concrete pair fault:
     * 1: Blinking / Awkward face,
     * 2: Adjacent duplicate (BOTH same videoId AND cross-video semantic/sibling twins like Kamo River #23-#24!),
     * 3: Head-Yaw whiplash,
     * 4: Weak aesthetic clip inside Act-3 Chorus Climax,
     * 5: Triple same-scale clash.
     * Replaces from the chronological-safe unused bench OR locally separates twin pairs inside the same chapter!
     */
    private fun mutateFaultPairScalpel(
        doc: TimelineDoc,
        allSelects: List<SelectClip>,
        taboo: Set<String>
    ): Triple<String, String, TimelineDoc>? {
        val clips = doc.clips
        if (clips.size < 3) return null
        val usedVideoIds = clips.map { it.videoId }.toSet()
        val unused = allSelects.filter { !it.excluded && it.videoId !in usedVideoIds && !it.faceExpressionLabel.contains("閉眼") && !it.isAwkwardExpr }
            .sortedByDescending { it.highlightScore * 0.55f + it.aestheticScore * 0.45f }

        var faultIdx = -1
        var faultReason = ""
        for (i in 1 until clips.size) {
            val prev = clips[i - 1]
            val cur = clips[i]
            if (isHardLocked(cur)) continue
            if (cur.faceExpressionLabel.contains("閉眼") || cur.isAwkwardExpr) {
                faultIdx = i; faultReason = "眨眼/表情微調#${i + 1}"; break
            }
            if (isAdjacentDup(prev, cur)) {
                faultIdx = i; faultReason = "相鄰重複/同胞去重#${i + 1}"; break
            }
            if (abs(prev.headYawDeg) >= 24f && abs(cur.headYawDeg) >= 24f && prev.headYawDeg * cur.headYawDeg < 0f) {
                faultIdx = i; faultReason = "視線反向跳接#${i + 1}"; break
            }
            if ((cur.actLabel.contains("高潮") || cur.matchedCueTier.startsWith("S_CLIMAX")) && cur.aestheticScore < 0.66f) {
                faultIdx = i; faultReason = "副歌弱畫面升級#${i + 1}"; break
            }
            if (i < clips.lastIndex && prev.shotScale == cur.shotScale && cur.shotScale == clips[i + 1].shotScale) {
                faultIdx = i; faultReason = "三連同景別破冰#${i + 1}"; break
            }
        }
        if (faultIdx < 0) return null

        val old = clips[faultIdx]
        val prev = clips[faultIdx - 1]
        val next = clips.getOrNull(faultIdx + 1)
        val loGrp = min(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
        val hiGrp = max(prev.sceneGroupId, next?.sceneGroupId ?: prev.sceneGroupId)
        val loDay = min(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)
        val hiDay = max(prev.dayIndex, next?.dayIndex ?: prev.dayIndex)

        fun candDistinctFromNeighbors(cand: SelectClip): Boolean {
            if (cand.siblingGroupId > 0 && (cand.siblingGroupId == prev.siblingGroupId || (next != null && cand.siblingGroupId == next.siblingGroupId))) return false
            if (cand.semanticSig.isNotEmpty() && prev.semanticSig.isNotEmpty() && l1Dist(cand.semanticSig, prev.semanticSig) < 0.19f) return false
            if (next != null && cand.semanticSig.isNotEmpty() && next.semanticSig.isNotEmpty() && l1Dist(cand.semanticSig, next.semanticSig) < 0.19f) return false
            return true
        }

        val oldParity = old.isTruePersonShot()
        val rep = unused.firstOrNull { cand ->
            val key = "scalpel_${old.clipId}_${cand.id}"
            key !in taboo &&
                cand.isTruePersonShot() == oldParity &&
                !ChapterStoryPlanner.isSevereFaceOrHeadCrop(cand) &&
                cand.dayIndex in loDay..hiDay &&
                cand.sceneGroupId in loGrp..hiGrp &&
                candDistinctFromNeighbors(cand) &&
                cand.shotScale != prev.shotScale &&
                cand.aestheticScore >= old.aestheticScore - 0.04f
        } ?: unused.firstOrNull { cand ->
            val key = "scalpel_${old.clipId}_${cand.id}"
            key !in taboo &&
                cand.isTruePersonShot() == oldParity &&
                !ChapterStoryPlanner.isSevereFaceOrHeadCrop(cand) &&
                cand.dayIndex in loDay..hiDay &&
                cand.sceneGroupId in loGrp..hiGrp &&
                candDistinctFromNeighbors(cand)
        }

        if (rep != null) {
            val key = "scalpel_${old.clipId}_${rep.id}"
            val mut = clips.toMutableList()
            mut[faultIdx] = replaceClipWithSelect(old, rep)
            return Triple(key, faultReason, doc.copy(clips = mut))
        }

        // Fallback when bench has no same-chapter replacement: locally separate adjacent dup/clash within same chapter!
        val swapCandidateIdx = (max(1, faultIdx - 3)..min(clips.lastIndex - 1, faultIdx + 3)).firstOrNull { j ->
            if (j == faultIdx || isHardLocked(clips[j])) return@firstOrNull false
            val cand = clips[j]
            val sameCh = cand.dayIndex == old.dayIndex && cand.sceneGroupId == old.sceneGroupId
            val key = "scalpel_swap_${old.clipId}_${cand.clipId}"
            sameCh && key !in taboo && !isAdjacentDup(prev, cand) && (next == null || !isAdjacentDup(cand, next))
        }
        if (swapCandidateIdx != null) {
            val cand = clips[swapCandidateIdx]
            val key = "scalpel_swap_${old.clipId}_${cand.clipId}"
            val mut = clips.toMutableList()
            mut[faultIdx] = cand
            mut[swapCandidateIdx] = old
            return Triple(key, "$faultReason(同章節錯開)", doc.copy(clips = mut))
        }
        return null
    }

    private fun l1Dist(a: List<Float>, b: List<Float>): Float {
        if (a.isEmpty() || b.isEmpty()) return 1f
        val n = min(a.size, b.size)
        if (n >= 48) {
            var dot = 0f; var na = 0f; var nb = 0f
            for (i in 0 until n) {
                dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]
            }
            val den = sqrt((na * nb).coerceAtLeast(1e-6f))
            return (1f - (dot / den).coerceIn(-1f, 1f)).coerceIn(0f, 1f)
        }
        var s = 0f
        for (i in 0 until n) s += abs(a[i] - b[i])
        return s / n
    }

    private fun computePearsonPct(xs: List<Float>, ys: List<Float>): Int {
        val n = min(xs.size, ys.size)
        if (n < 3) return 75
        val mx = xs.take(n).average().toFloat()
        val my = ys.take(n).average().toFloat()
        var num = 0f; var dx = 0f; var dy = 0f
        for (i in 0 until n) {
            val a = xs[i] - mx
            val b = ys[i] - my
            num += a * b; dx += a * a; dy += b * b
        }
        val den = sqrt((dx * dy).coerceAtLeast(1e-6f))
        val r = (num / den).coerceIn(-1f, 1f)
        return (((r + 1f) * 0.5f) * 100f).roundToInt().coerceIn(0, 100)
    }
}
