package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.PersonRole
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v9.0 Chapter-Coherent Narrative & 5-Theme Director Planner:
 * Replaces scattered legacy ad-hoc sorting with strict professional film-editing grammar:
 * 1. Five genuinely distinct Theme Recipes (TRAVEL_VLOG, FOOD_EXPLORE, ATTRACTION_GUIDE, EVENT_RECORD, FRIENDS_HANGOUT)
 *    with tailored subject weights, default people quotas, and original audio policies.
 * 2. Three orthogonal, strictly enforced Narrative Skeletons:
 *    - CHRONOLOGICAL: Strict Day -> Stop/Chapter order (ZERO cross-chapter teleportation!),
 *      balanced per-chapter budget, and intra-chapter Establishing -> Action/Medium -> Detail/Close-Up grammar!
 *    - VISUAL (Flash-Forward Hook + Chronological): Pulls the single strongest theme-appropriate Hero Hook
 *      to Slot 0, then strictly obeys Chronological Chapter-by-Chapter flow from Slot 1 onward!
 *    - MONTAGE_TEASER (Pure MV Mood Flow): Breaks chronology cleanly into Lighting/Color-Mood progression
 *      (Daylight -> Indoor Warm -> Golden Hour -> Night) + rising energy arc!
 * 3. High-Value vs Low-Value People Grading: rewards smiles, dual interaction, hand actions, laughter;
 *    penalizes unsmiling shaky edge-cropped walking selfies!
 */
object ChapterStoryPlanner {

    /**
     * v24.0 Core #3 + #11 + #15: Batch-Level Time-Block Station Consensus, Take Clustering & White-Box Trace.
     * - Circadian 04:00 AM day alignment so midnight fireworks/aurora stay in the same evening.
     * - 45-second Take clustering assigns shared siblingGroupId while keeping backups ready for Swap Alternative.
     * - Station majority-vote propagates verified space context to low-confidence clips in the same time block.
     */
    fun applyV24BatchConsensusAndTakeClusters(selects: List<SelectClip>): List<SelectClip> {
        if (selects.isEmpty()) return selects
        val sorted = selects.sortedBy { it.capturedAtMs }

        // 1. Circadian day mapping (04:00 AM boundary) when capture timestamps are valid
        val validDayKeys = sorted
            .filter { it.capturedAtMs > 1_400_000_000_000L }
            .map { MediaNormalizer.circadianDayKey(it.capturedAtMs) }
            .distinct()
            .sorted()
        val dayKeyToIndex = validDayKeys.withIndex().associate { it.value to (it.index + 1) }

        // 2. Assign 45-second Take clusters (siblingGroupId) within same sceneGroupId & subject
        val clusterById = HashMap<String, Int>(sorted.size)
        var nextClusterId = 100
        var prev: SelectClip? = null
        var curCluster = nextClusterId
        for (c in sorted) {
            val sameTake = prev != null &&
                c.sceneGroupId == prev.sceneGroupId &&
                c.subjectType == prev.subjectType &&
                c.capturedAtMs > 0L && prev.capturedAtMs > 0L &&
                abs(c.capturedAtMs - prev.capturedAtMs) <= 45_000L
            if (!sameTake) {
                curCluster = ++nextClusterId
            }
            clusterById[c.id] = curCluster
            prev = c
        }

        // 3. Station majority-vote for honest space context (excluding abstained generic labels)
        val stationSpaceVote = sorted.groupBy { it.sceneGroupId }.mapValues { (_, group) ->
            group.map { it.root3Place }
                .filter { it.isNotBlank() && it != RootTaxonomyEngine.Root3Const.GENERAL_INDOOR_SPACE && it != RootTaxonomyEngine.Root3Const.URBAN_GENERAL_STREET }
                .groupingBy { it }.eachCount()
                .maxByOrNull { it.value }
                ?.takeIf { it.value >= 2 }
                ?.key
        }

        // 4. Record white-box trace for each clip & return enriched list
        val byId = selects.associateBy { it.id }
        return selects.map { c ->
            val mappedDay = if (c.capturedAtMs > 1_400_000_000_000L) {
                dayKeyToIndex[MediaNormalizer.circadianDayKey(c.capturedAtMs)] ?: c.dayIndex
            } else c.dayIndex
            val votedPlace = if (!c.isMemoryLocked &&
                (c.root3Place == RootTaxonomyEngine.Root3Const.GENERAL_INDOOR_SPACE || c.root3Place.isBlank())
            ) {
                stationSpaceVote[c.sceneGroupId] ?: c.root3Place
            } else c.root3Place
            val clusterId = clusterById[c.id] ?: c.siblingGroupId
            val safety = SafetyCringeGate.evaluate(c)
            val trace = buildString {
                append("Day $mappedDay 第 ${c.sceneGroupId + 1} 站 · ${c.subjectType.label}")
                append(" · 美學 ${"%.1f".format(c.nimaScore10)}/10 · 情感 ${(c.emotionalEnergy * 100).toInt()}%")
                if (safety.privacyAlert.isNotBlank()) append(" · ⚠️ ${safety.privacyAlert}")
                else if (safety.cringeWarning.isNotBlank()) append(" · 🛡️ ${safety.cringeWarning}")
            }
            DecisionTelemetryEngine.recordClipDecision(c.id, trace)
            c.copy(
                dayIndex = mappedDay,
                root3Place = votedPlace,
                siblingGroupId = clusterId,
                privacyCaution = c.privacyCaution || safety.privacyAlert.isNotBlank()
            )
        }.let { enriched ->
            // v25.0 Layer 4 + 12 + 21: Trip-Wide Visual-Graph Episode Self-Correction & Recurring Protagonist Lock
            CognitiveReasoningEngine.runTripWideCognitivePass(enriched)
        }
    }

    data class ThemeRecipe(
        val defaultPeopleBias: Float,
        val defaultHookStyle: HookStyle,
        val keepAudioPriority: Boolean,
        val subjectWeights: Map<SubjectType, Float>
    )

    data class NarrativePlan(
        val orderedClips: List<SelectClip>,
        val actLabels: List<String>,
        val chapterCount: Int,
        val directorSummary: String
    )

    /** v10.0 15-Recipe Matrix (5 Themes x 3 Narrative Skeletons) human-readable formula name! */
    fun narrativeRecipeTitle(theme: ContentTheme, hookStyle: HookStyle): String = when (theme) {
        ContentTheme.TRAVEL_VLOG -> when (hookStyle) {
            HookStyle.CHRONOLOGICAL -> "📖 分站流水帳順敘"
            HookStyle.VISUAL -> "🔥 神畫面破題＋順敘"
            HookStyle.MONTAGE_TEASER -> "⚡ 光影時間推移詩"
        }
        ContentTheme.FOOD_EXPLORE -> when (hookStyle) {
            HookStyle.CHRONOLOGICAL -> "📖 入店體驗順敘"
            HookStyle.VISUAL -> "🔥 垂涎破題(Craving-First)"
            HookStyle.MONTAGE_TEASER -> "⚡ ASMR質感慢節奏"
        }
        ContentTheme.ATTRACTION_GUIDE -> when (hookStyle) {
            HookStyle.CHRONOLOGICAL -> "📖 空間動線導覽"
            HookStyle.VISUAL -> "🔥 地標震撼開場"
            HookStyle.MONTAGE_TEASER -> "⚡ 建築光影畫冊"
        }
        ContentTheme.EVENT_RECORD -> when (hookStyle) {
            HookStyle.CHRONOLOGICAL -> "📖 全流程紀實"
            HookStyle.VISUAL -> "🔥 高潮倒敘預告"
            HookStyle.MONTAGE_TEASER -> "⚡ 高能快剪Aftermovie"
        }
        ContentTheme.FRIENDS_HANGOUT -> when (hookStyle) {
            HookStyle.CHRONOLOGICAL -> "📖 旅程陪伴日記"
            HookStyle.VISUAL -> "🔥 爆笑瞬間開場"
            HookStyle.MONTAGE_TEASER -> "⚡ 青春MV混剪"
        }
    }

    fun recipeFor(theme: ContentTheme): ThemeRecipe = when (theme) {
        ContentTheme.TRAVEL_VLOG -> ThemeRecipe(
            defaultPeopleBias = 0.30f,
            defaultHookStyle = HookStyle.CHRONOLOGICAL,
            keepAudioPriority = false,
            subjectWeights = mapOf(
                SubjectType.ARCHITECTURE_LANDMARK to 0.24f,
                SubjectType.NATURE_SCENERY to 0.24f,
                SubjectType.NATURE_WATER to 0.24f,
                SubjectType.PEOPLE_INTERACTION to 0.14f,
                SubjectType.FOOD_SHOP to 0.14f,
                SubjectType.TRANSPORT_RIDE to 0.12f,
                SubjectType.CRAFT_SOUVENIR to 0.10f,
                SubjectType.AMBIENT_BROLL to 0.08f
            )
        )
        ContentTheme.FOOD_EXPLORE -> ThemeRecipe(
            defaultPeopleBias = 0.25f,
            defaultHookStyle = HookStyle.VISUAL, // Craving-First: top food shot in first 2-3s, then chronological!
            keepAudioPriority = true,
            subjectWeights = mapOf(
                SubjectType.FOOD_SHOP to 0.42f,
                SubjectType.SHOP_CAFE to 0.24f,
                SubjectType.CRAFT_SOUVENIR to 0.14f,
                SubjectType.PEOPLE_INTERACTION to 0.12f,
                SubjectType.ARCHITECTURE_LANDMARK to 0.04f,
                SubjectType.AMBIENT_BROLL to 0.02f
            )
        )
        ContentTheme.ATTRACTION_GUIDE -> ThemeRecipe(
            defaultPeopleBias = 0.15f,
            defaultHookStyle = HookStyle.CHRONOLOGICAL,
            keepAudioPriority = false,
            subjectWeights = mapOf(
                SubjectType.ARCHITECTURE_LANDMARK to 0.40f,
                SubjectType.NATURE_SCENERY to 0.34f,
                SubjectType.NATURE_WATER to 0.32f,
                SubjectType.CRAFT_SOUVENIR to 0.18f,
                SubjectType.AMBIENT_BROLL to 0.12f,
                SubjectType.PEOPLE_INTERACTION to -0.10f
            )
        )
        ContentTheme.EVENT_RECORD -> ThemeRecipe(
            defaultPeopleBias = 0.45f,
            defaultHookStyle = HookStyle.VISUAL,
            keepAudioPriority = true,
            subjectWeights = mapOf(
                SubjectType.ACTIVITY_EVENT to 0.40f,
                SubjectType.PEOPLE_INTERACTION to 0.26f,
                SubjectType.CRAFT_SOUVENIR to 0.16f,
                SubjectType.ARCHITECTURE_LANDMARK to 0.12f,
                SubjectType.FOOD_SHOP to 0.12f
            )
        )
        ContentTheme.FRIENDS_HANGOUT -> ThemeRecipe(
            defaultPeopleBias = 0.65f,
            defaultHookStyle = HookStyle.CHRONOLOGICAL,
            keepAudioPriority = true,
            subjectWeights = mapOf(
                SubjectType.PEOPLE_INTERACTION to 0.42f,
                SubjectType.FOOD_SHOP to 0.20f,
                SubjectType.ACTIVITY_EVENT to 0.20f,
                SubjectType.SHOP_CAFE to 0.16f,
                SubjectType.ARCHITECTURE_LANDMARK to 0.06f
            )
        )
    }

    /** v16.0 6-Grade Human-Director Scale (S極好 / A很好 / B好 / C尚可 / T過場用 / X不可用) */
    enum class EditorialGrade(val tierRank: Int, val labelZh: String) {
        S_CROWN(1, "S極好"),
        A_CORE(2, "A很好"),
        B_SUPPORT(3, "B好"),
        C_RESERVE(4, "C尚可"),
        T_TRANSIT(5, "T過場"),
        X_REJECT(6, "X不可用")
    }

    /** v16.0 Project-Relative Percentile Thresholds: adapts automatically to sunny, rainy, night, snow, or indoor shoots! */
    data class ProjectTierThresholds(
        val p85: Float = 0.78f,
        val p55: Float = 0.66f,
        val p25: Float = 0.54f,
        val p10: Float = 0.44f,
        val nimaP75: Float = 5.0f,
        val nimaP50: Float = 4.4f
    )

    fun computeProjectTierThresholds(usable: List<SelectClip>): ProjectTierThresholds {
        if (usable.isEmpty()) return ProjectTierThresholds()
        val hs = usable.map { it.highlightScore }.sorted()
        fun pct(sorted: List<Float>, frac: Float): Float =
            sorted[((sorted.size - 1) * frac).roundToInt().coerceIn(0, sorted.lastIndex)]
        val nimas = usable.mapNotNull { it.nimaScore10.takeIf { v -> v > 0f } }.sorted()
        return ProjectTierThresholds(
            p85 = pct(hs, 0.85f),
            p55 = pct(hs, 0.55f),
            p25 = pct(hs, 0.25f),
            p10 = pct(hs, 0.10f),
            nimaP75 = if (nimas.isNotEmpty()) pct(nimas, 0.75f) else 5.0f,
            nimaP50 = if (nimas.isNotEmpty()) pct(nimas, 0.50f) else 4.4f
        )
    }

    /**
     * v16.0 Physics-Based Information-Density Transit Gate (Zero Keyword-Only Bias!):
     * Exempts ANY shot that has real editorial signal:
     *  - Protagonist people, group interaction, animal hero, hand action pose, or readable sign text
     *  - High aesthetics (>= project nimaP50 & aesthetic >= 0.68), TIMELAPSE, emotionalEnergy >= 0.62, or Golden/Night glow!
     * Only genuinely low-information empty roads, waiting crosswalks, corridors, or stairs are capped at <= 2.25s!
     */
    fun isTransitBroll(
        storyRole: String,
        subjectType: SubjectType,
        clipTopSummary: String,
        subClusterTag: String,
        isPersonShot: Boolean,
        isAnimalHero: Boolean = false,
        isGroupHero: Boolean = false,
        captureGrammar: String = "STANDARD",
        lightingMood: LightingMood = LightingMood.DAYLIGHT,
        emotionalEnergy: Float = 0.5f,
        aestheticScore: Float = 0.6f,
        hasActionPose: Boolean = false,
        detectedSignText: String = "",
        nimaScore10: Float = 0f,
        nimaP50: Float = 4.4f
    ): Boolean {
        if (isPersonShot || isAnimalHero || isGroupHero || hasActionPose) return false
        if (captureGrammar == "TIMELAPSE" || emotionalEnergy >= 0.62f) return false
        if ((lightingMood == LightingMood.GOLDEN_HOUR || lightingMood == LightingMood.NIGHT) && aestheticScore >= 0.66f) return false
        val txt = "$clipTopSummary $subClusterTag"
        // v16.4 Explicit daytime empty-road/crosswalk guard BEFORE generic NIMA exemption (fixes 3.1s crosswalk!)
        val hardRoadKeywords = listOf("斑馬線", "十字路口", "空柏油路", "柏油路")
        if (hardRoadKeywords.any { txt.contains(it) }) return true
        if (detectedSignText.isNotBlank() && aestheticScore >= 0.60f) return false
        if (nimaScore10 > 0f && nimaScore10 >= nimaP50 && aestheticScore >= 0.72f) return false
        if (storyRole == "CHAPTER_BRIDGE") return true
        if (subjectType == SubjectType.TRANSPORT_RIDE && aestheticScore < 0.72f) return true
        val transitKeywords = listOf(
            "馬路", "車流", "人行道", "街頭移動", "走廊", "走道",
            "樓梯", "手扶梯", "電梯", "過場", "轉場", "月台", "車站過道", "行車"
        )
        return transitKeywords.any { txt.contains(it) }
    }

    fun isTransitBroll(c: SelectClip, nimaP50: Float = 4.4f): Boolean {
        // v19.1 5-Root Transit Exemption: foreground couple/protagonist playful interaction is NEVER transit!
        if (c.root2Activity == "PLAYFUL_INTERACTION" && c.root1Entity.startsWith("PROTAGONIST_")) return false
        if (c.root5Intent == "INTENT_TRANSIT_BRIDGE") return true
        return isTransitBroll(
            c.storyRole, c.subjectType, c.clipTopSummary, c.subClusterTag, c.isTruePersonShot(),
            c.isAnimalHero, c.isGroupHero, c.captureGrammar, c.lightingMood, c.emotionalEnergy,
            c.aestheticScore, c.hasActionPose, c.detectedSignText, c.nimaScore10, nimaP50
        )
    }

    fun isTransitBroll(c: com.travelaieditor.nativeapp.model.TimelineClip, nimaP50: Float = 4.4f): Boolean {
        if (c.root2Activity == "PLAYFUL_INTERACTION" && c.root1Entity.startsWith("PROTAGONIST_")) return false
        if (c.root5Intent == "INTENT_TRANSIT_BRIDGE") return true
        return isTransitBroll(
            c.storyRole, c.subjectType, c.clipTopSummary, "", c.isTruePersonShot(),
            c.isAnimalHero, c.isGroupHero, c.captureGrammar, c.lightingMood, c.emotionalEnergy,
            c.aestheticScore, c.hasActionPose, c.detectedSignText, c.nimaScore10, nimaP50
        )
    }

    /**
     * v16.3 Person Framing 4 Hard Redlines (Single Source of Truth across Stratified Pyramid & Single-Clip Grading!):
     * - Edge-Cropped Face: faceCroppedRatio >= 45% OR foreground face center outside [0.22..0.78]
     * - Head-Cut Framing: headCutRatio >= 45% OR foreground face top < 0.04
     * - Oversized Big-Head: faceAreaRatio >= 0.11 (capped at A with genuine smile, B without smile!)
     * - Negative Behavior: phone-gazing, masked walk, awkward/closed-eyes, harsh side-yaw >= 32 deg without smile
     */
    // v23.1 Anti-False-Kill Context-Aware Framing: protects Rule-of-Thirds vlog framing (no focusX edge penalty!)
    fun isSevereFaceOrHeadCrop(c: SelectClip): Boolean {
        if (!c.isTruePersonShot()) return false
        val edgeCropped = c.faceCroppedRatio >= 0.50f
        val headCut = c.headCutRatio >= 0.50f || (c.faceAreaRatio >= 0.05f && c.subjectTopY < 0.025f)
        return edgeCropped || headCut
    }

    // v23.1 Relaxed Big-Head threshold (0.22f) so natural DJI Pocket 3 handheld vlogging is never falsely capped!
    fun isOversizedBigHead(c: SelectClip): Boolean =
        c.isTruePersonShot() && c.faceAreaRatio >= 0.22f

    fun hasGenuinePersonSmile(c: SelectClip): Boolean =
        c.faceExpressionLabel.contains("微笑") || c.faceExpressionLabel.contains("大笑") ||
            c.personBehaviorTag == "SMILE_BONDING" ||
            c.clipTopSummary.substringBefore("·").contains("微笑看鏡頭") ||
            c.clipTopSummary.substringBefore("·").contains("甜蜜合照")

    // v23.1 Anti-False-Kill: Winter masks (MASK_WALK) & natural walking vlogs are NEVER defects!
    fun hasNegativePersonBehavior(c: SelectClip): Boolean {
        if (!c.isTruePersonShot()) return false
        val topConcept = c.clipTopSummary.substringBefore("·")
        val lookingAtPhone = topConcept.contains("低頭看手機")
        val harshSideYaw = abs(c.headYawDeg) >= 52f && !hasGenuinePersonSmile(c) && c.foregroundFaceCount <= 1
        return c.isAwkwardExpr ||
            c.faceExpressionLabel.contains("閉眼") || lookingAtPhone || harshSideYaw
    }

    /**
     * v23.1 Director Soul Brain — Visual Cognitive Load Budget (Eye-Scan Completion Time):
     * Estimates how long the human eye needs to absorb dense signage, wide landmarks, or duo expressions.
     */
    fun computeCognitiveReadSec(c: SelectClip): Float {
        var sec = 1.65f
        if (c.detectedSignText.length >= 4) sec += 0.75f
        if (c.shotScale == ShotScale.WIDE) sec += 0.65f
        if (c.foregroundFaceCount >= 2 || c.root1Entity == "PROTAGONIST_COUPLE") sec += 0.45f
        if (c.emotionalEnergy >= 0.75f && c.hasActionPose) sec += 0.55f
        return sec.coerceIn(1.35f, 4.20f)
    }

    /**
     * v23.1 Director Soul Brain — Unbroken Magic Moment Lock (Anti-Overediting Restraint):
     * Protects continuous high-energy action hero takes (e.g. running across Kamogawa stepping stones) from premature chopping.
     */
    fun isUnbrokenMagicMoment(c: SelectClip): Boolean =
        c.durationSec >= 3.2f && !isSevereFaceOrHeadCrop(c) && !hasNegativePersonBehavior(c) &&
            c.emotionalEnergy >= 0.72f && (c.hasActionPose || c.trajectoryType == "REVEAL_ARC" || c.root2Activity == "PLAYFUL_INTERACTION")

    /**
     * v16.3 Single-Clip 6-Grade Classifier (S/A/B/C/T/X) with 4 Hard Person Framing Redlines
     * and ZERO blind laughter/passerby S-tier backdoors!
     */
    fun gradeClip(c: SelectClip, th: ProjectTierThresholds = ProjectTierThresholds()): EditorialGrade {
        if (c.excluded || c.subjectType == SubjectType.NO_SUBJECT_DEFECT || c.root5Intent == "GATE_REJECT_REDLINE") return EditorialGrade.X_REJECT
        if (c.mustInclude) return EditorialGrade.S_CROWN
        val isTransit = isTransitBroll(c, th.nimaP50)
        if (isTransit) return EditorialGrade.T_TRANSIT

        // Hard Person Framing Redlines: cropped face/head NEVER enters S or A!
        if (isSevereFaceOrHeadCrop(c)) {
            return if (c.faceCroppedRatio >= 0.78f || c.headCutRatio >= 0.78f) EditorialGrade.X_REJECT else EditorialGrade.C_RESERVE
        }
        val negBehavior = hasNegativePersonBehavior(c)
        val bigHead = isOversizedBigHead(c)
        val smile = hasGenuinePersonSmile(c)
        val trueGroupHero = c.isGroupHero && (c.foregroundFaceCount == 0 || c.foregroundFaceCount >= 3)

        val rawGrade = when {
            !negBehavior && !bigHead && (
                c.highlightScore >= th.p85 ||
                    (c.nimaScore10 > 0f && c.nimaScore10 >= th.nimaP75 && c.highlightScore >= th.p55) ||
                    trueGroupHero || c.isAnimalHero
                ) -> EditorialGrade.S_CROWN
            !negBehavior && c.highlightScore >= th.p55 -> EditorialGrade.A_CORE
            c.highlightScore >= th.p25 -> EditorialGrade.B_SUPPORT
            else -> EditorialGrade.C_RESERVE
        }
        // Oversized Big-Head Cap: max A with genuine smile, max B without smile!
        return when {
            bigHead && !smile && rawGrade.tierRank < EditorialGrade.B_SUPPORT.tierRank -> EditorialGrade.B_SUPPORT
            bigHead && smile && rawGrade == EditorialGrade.S_CROWN -> EditorialGrade.A_CORE
            negBehavior && rawGrade == EditorialGrade.S_CROWN -> EditorialGrade.B_SUPPORT
            else -> rawGrade
        }
    }

    /**
     * v16.3 2D Stratified 6-Grade Pyramid (10 Fine-Grained Subject Pools × Per-Day Light Calibration + Sibling S-Cap!):
     * - Grades each fine SubjectType independently so People NEVER eat Scenery & sunlit Torii NEVER buries Kamogawa Night!
     * - Blends 70% fine-pool percentile + 30% per-day percentile so rainy/night days remain fairly represented.
     * - Enforces Quality Floor on small pools (<=3 clips) to prevent inflating poor footage to S-tier.
     * - Enforces Sibling S-Cap: at most 1 clip per videoId / siblingGroupId can hold S_CROWN inside each fine pool!
     * - Enforces all 4 Hard Person Framing Redlines + strict top-18% S scarcity cap per pool!
     */
    fun computeStratifiedGrades(allSelects: List<SelectClip>): Map<String, EditorialGrade> {
        if (allSelects.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, EditorialGrade>()
        val usable = allSelects.filter { !it.excluded && it.subjectType != SubjectType.NO_SUBJECT_DEFECT }
        val globalTh = computeProjectTierThresholds(usable)

        // First classify hard rejects, mustInclude, transit, and severe cropped-face/head redlines
        val gradeable = mutableListOf<SelectClip>()
        for (c in allSelects) {
            when {
                c.excluded || c.subjectType == SubjectType.NO_SUBJECT_DEFECT || c.root5Intent == "GATE_REJECT_REDLINE" -> result[c.id] = EditorialGrade.X_REJECT
                c.mustInclude -> result[c.id] = EditorialGrade.S_CROWN
                isTransitBroll(c, globalTh.nimaP50) -> result[c.id] = EditorialGrade.T_TRANSIT
                isSevereFaceOrHeadCrop(c) -> {
                    val halfCutRatio = if (c.microSamples.isNotEmpty()) c.microSamples.count { it.halfFaceCut }.toFloat() / c.microSamples.size else 0f
                    result[c.id] = if (c.faceCroppedRatio >= 0.40f || c.headCutRatio >= 0.45f || halfCutRatio >= 0.25f) {
                        EditorialGrade.X_REJECT
                    } else {
                        EditorialGrade.C_RESERVE
                    }
                }
                else -> gradeable.add(c)
            }
        }
        if (gradeable.isEmpty()) return result

        fun clipCompositeQuality(c: SelectClip): Float {
            var q = c.highlightScore * 0.55f + c.aestheticScore * 0.30f + c.subjectClarity * 0.15f
            if (c.nimaScore10 > 0f) q += ((c.nimaScore10 - 4.5f) * 0.04f).coerceIn(-0.08f, 0.12f)
            if (c.isTruePersonShot() && hasGenuinePersonSmile(c)) q += 0.10f
            if (c.isAnimalHero) q += 0.08f
            if (hasNegativePersonBehavior(c)) q -= 0.16f
            if (isOversizedBigHead(c) && !hasGenuinePersonSmile(c)) q -= 0.12f
            return q
        }

        // Per-Day relative percentile map (0.0..1.0 within each dayIndex)
        val dayPctMap = mutableMapOf<String, Float>()
        gradeable.groupBy { it.dayIndex }.values.forEach { dayList ->
            val sorted = dayList.sortedBy { clipCompositeQuality(it) }
            val denom = (sorted.size - 1).coerceAtLeast(1).toFloat()
            sorted.forEachIndexed { idx, clip ->
                dayPctMap[clip.id] = if (sorted.size == 1) 0.70f else idx / denom
            }
        }

        // 10+ Fine-Grained Subject Pools (People strictly separated; large People pool sub-split into Smile Hero vs General!)
        val rawPeopleCount = gradeable.count { it.isTruePersonShot() }
        fun finePoolKey(c: SelectClip): String = when {
            c.isTruePersonShot() && rawPeopleCount >= 14 ->
                if (hasGenuinePersonSmile(c) || c.isGroupHero || c.emotionalEnergy >= 0.65f) "PEOPLE_SMILE_HERO" else "PEOPLE_GENERAL"
            c.isTruePersonShot() -> SubjectType.PEOPLE_INTERACTION.name
            else -> c.subjectType.name
        }

        gradeable.groupBy { finePoolKey(it) }.values.forEach { pool ->
            val sortedAsc = pool.sortedBy { clipCompositeQuality(it) }
            val denom = (sortedAsc.size - 1).coerceAtLeast(1).toFloat()
            val poolPctMap = sortedAsc.withIndex().associate { (idx, clip) ->
                clip.id to (if (sortedAsc.size == 1) 0.75f else idx / denom)
            }
            val rankedDesc = pool.sortedByDescending { c ->
                val pPct = poolPctMap[c.id] ?: 0.5f
                val dPct = dayPctMap[c.id] ?: 0.5f
                pPct * 0.70f + dPct * 0.30f + clipCompositeQuality(c) * 0.05f
            }

            // Strict S-tier scarcity cap: top 20% of each fine pool; single-item pools require true P75+ quality gate
            val maxSInPool = when {
                pool.size == 1 -> 1
                pool.size <= 5 -> 1
                else -> max(1, (pool.size * 0.20f).roundToInt())
            }
            var sCount = 0
            val sUsedVideos = mutableSetOf<String>()
            val sUsedSiblings = mutableSetOf<Int>()
            val smallPool = pool.size <= 3

            rankedDesc.forEachIndexed { rankIdx, c ->
                val fracFromTop = if (pool.size == 1) 0f else rankIdx.toFloat() / pool.size.toFloat()
                val negBehavior = hasNegativePersonBehavior(c)
                val bigHead = isOversizedBigHead(c)
                val smile = hasGenuinePersonSmile(c)
                val qualityFloorS = when {
                    pool.size == 1 -> c.highlightScore >= 0.72f && c.aestheticScore >= 0.68f
                    smallPool -> c.highlightScore >= 0.58f && c.aestheticScore >= 0.58f
                    else -> true
                }
                val qualityFloorA = !smallPool || (c.highlightScore >= 0.46f && c.aestheticScore >= 0.46f)
                val siblingAlreadyS = c.videoId in sUsedVideos || (c.siblingGroupId > 0 && c.siblingGroupId in sUsedSiblings)

                var g = when {
                    sCount < maxSInPool && !negBehavior && !bigHead && qualityFloorS && !siblingAlreadyS &&
                        (fracFromTop < 0.22f || (pool.size == 1 && qualityFloorS)) -> {
                        sCount++
                        sUsedVideos.add(c.videoId)
                        if (c.siblingGroupId > 0) sUsedSiblings.add(c.siblingGroupId)
                        EditorialGrade.S_CROWN
                    }
                    !negBehavior && qualityFloorA && fracFromTop < 0.52f -> EditorialGrade.A_CORE
                    fracFromTop < 0.80f -> EditorialGrade.B_SUPPORT
                    else -> EditorialGrade.C_RESERVE
                }

                // Final Redline Caps (Big-Head & Negative Behavior)
                if (bigHead && !smile && g.tierRank < EditorialGrade.B_SUPPORT.tierRank) {
                    g = EditorialGrade.B_SUPPORT
                } else if (bigHead && smile && g == EditorialGrade.S_CROWN) {
                    g = EditorialGrade.A_CORE
                }
                if (negBehavior && g == EditorialGrade.S_CROWN) {
                    g = EditorialGrade.B_SUPPORT
                }
                result[c.id] = g
            }
        }

        // Per-Day S-tier floor: ensure every shooting day with >=4 clean clips has at least 1 crown hero shot
        gradeable.groupBy { it.dayIndex }.values.forEach { dayClips ->
            if (dayClips.size >= 4 && dayClips.none { result[it.id] == EditorialGrade.S_CROWN }) {
                val bestDayHero = dayClips
                    .filter { !hasNegativePersonBehavior(it) && (!isOversizedBigHead(it) || hasGenuinePersonSmile(it)) && it.highlightScore >= 0.60f }
                    .maxByOrNull { clipCompositeQuality(it) }
                if (bestDayHero != null) {
                    result[bestDayHero.id] = EditorialGrade.S_CROWN
                }
            }
        }
        return result
    }

    /** Backward-compatible 1..5 tier rank wrapper backed by v16.0 Project-Relative 6-Grade Pyramid! */
    fun editorialTierOf(c: SelectClip, nimaP75: Float = 5.0f): Int {
        val g = gradeClip(c, ProjectTierThresholds(p85 = 0.80f, p55 = 0.68f, p25 = 0.56f, p10 = 0.48f, nimaP75 = nimaP75))
        return when (g) {
            EditorialGrade.S_CROWN -> 1
            EditorialGrade.A_CORE -> 2
            EditorialGrade.B_SUPPORT -> 3
            EditorialGrade.T_TRANSIT -> 4
            EditorialGrade.C_RESERVE -> if (c.highlightScore >= 0.48f) 4 else 5
            EditorialGrade.X_REJECT -> 5
        }
    }

    /**
     * v15.0 Spatial Background Continuity Check:
     * Detects jarring "Person(Bg A) -> Person(Bg B)" jumps across different scenes/lighting without an establishing shot!
     */
    fun isPersonBackgroundWhiplash(
        prevIsPerson: Boolean,
        curIsPerson: Boolean,
        prevGroupId: Int,
        curGroupId: Int,
        prevMood: LightingMood,
        curMood: LightingMood,
        prevSig: List<Float>,
        curSig: List<Float>
    ): Boolean {
        if (!prevIsPerson || !curIsPerson) return false
        if (prevGroupId > 0 && curGroupId > 0 && prevGroupId != curGroupId) return true
        if (prevMood != curMood && (prevMood == LightingMood.INDOOR_WARM || curMood == LightingMood.INDOOR_WARM || prevMood == LightingMood.NIGHT || curMood == LightingMood.NIGHT)) {
            return true
        }
        if (prevSig.isNotEmpty() && curSig.isNotEmpty()) {
            val m = min(prevSig.size, curSig.size)
            var d = 0f
            for (k in 0 until m) d += abs(prevSig[k] - curSig[k])
            if (m > 0 && d / m > 0.36f) return true
        }
        return false
    }

    /**
     * Evaluates a clip's true editorial value for the selected theme.
     * Explicitly separates High-Value People shots (smiles, actions, laughter, centered)
     * from Low-Value Walking Selfies (shaky, edge-cropped, unsmiling).
     */
    fun editorialScore(clip: SelectClip, theme: ContentTheme, nimaP75: Float = 5.0f): Float {
        val recipe = recipeFor(theme)
        // v9.2 Sharper Director Taste Contrast (separates true 85+ Hero shots from 60-pt filler!)
        var s = clip.highlightScore * 0.52f + clip.aestheticScore * 0.34f + clip.qualityScore * 0.14f
        s += (recipe.subjectWeights[clip.subjectType] ?: 0f) * 1.25f

        if (clip.mustInclude) s += 2.0f
        if (clip.colorTag == ColorTag.RED) s += 0.22f
        if (clip.endsWithSettle) s += 0.12f
        if (clip.isBokeh) s += 0.08f // v10.2 Protect dreamy night bokeh orbs!
        if (clip.exclamationSec >= 0f || clip.audioSceneTag == "laughter") {
            s += if (theme == ContentTheme.FRIENDS_HANGOUT || theme == ContentTheme.EVENT_RECORD) 0.26f else 0.14f
        }
        if (clip.hasActionPose) {
            s += if (theme == ContentTheme.FOOD_EXPLORE || theme == ContentTheme.EVENT_RECORD) 0.24f else 0.14f
        }
        if (clip.detectedSignText.isNotBlank() && (theme == ContentTheme.ATTRACTION_GUIDE || theme == ContentTheme.FOOD_EXPLORE)) {
            s += 0.10f
        }
        if (clip.shallowDepthScore >= 0.68f) s += 0.06f
        if (abs(clip.horizonTiltDeg) >= 13f) s -= 0.14f
        if (clip.fastPanBlur) s -= 0.25f
        if (clip.emptyGround) s -= 0.22f

        // v10.2 MobileCLIP2-S0 Semantic Quality & Narrative Role Grading!
        val clipTxt = clip.clipTopSummary
        if (clipTxt.isNotBlank()) {
            val topConcept = clipTxt.substringBefore("·")
            val isHeroClipSemantic = listOf(
                "微笑看鏡頭", "甜蜜合照", "乾杯大笑", "回眸一笑", "千本鳥居", "朱紅鳥居",
                "拉麵", "夾起", "鴨川", "夕陽", "夜景", "煙火", "富士山", "櫻花", "楓紅",
                "達摩", "蓋旅遊紀念章", "滿足微笑", "大合照"
            ).any { topConcept.contains(it) }
            val isLowClipSemantic = listOf(
                "邊走邊拍生活自拍", "低頭看手機", "空柏油路", "雜亂路人背影", "晃動模糊", "全黑遮擋"
            ).any { topConcept.contains(it) }
            if (isHeroClipSemantic) s += 0.15f
            if (isLowClipSemantic) s -= 0.18f
        }

        // High-Value vs Low-Value People Grading (v14.0 Unified isTruePersonShot!)
        val isProtagonist = clip.isTruePersonShot() && clip.personRole != PersonRole.PASSERBY
        if (isProtagonist) {
            val centered = clip.focusX in 0.25f..0.75f
            val genuineSmile = clip.faceExpressionLabel.contains("微笑") || clip.faceExpressionLabel.contains("大笑")
            val eyesClosed = clip.faceExpressionLabel.contains("閉眼")
            val highValuePerson = genuineSmile || clip.audioSceneTag == "laughter" || clip.hasActionPose || (centered && clip.motionScore <= 0.45f)
            val lowValueWalkingSelfie = !highValuePerson && (clip.clipTopSummary.substringBefore("·").contains("邊走邊拍") || (clip.shotScale == ShotScale.CLOSE_UP && clip.motionScore > 0.48f))
            if (genuineSmile) s += 0.16f
            if (eyesClosed) s -= 0.24f
            if (highValuePerson) s += 0.08f
            if (lowValueWalkingSelfie) s -= 0.24f
        }
        // v14.0 10-Axis Full-Spectrum Editorial Scoring!
        // Axis 1: Secondary Subject (multi-subject synergy across all 5 Themes!) + Group/Animal Hero + Mask-Walk/Awkward/Privacy Guard
        clip.secondarySubject?.let { secSub ->
            s += (recipe.subjectWeights[secSub] ?: 0f) * 0.55f
        }
        if (clip.isGroupHero) s += 0.18f
        if (clip.isAnimalHero) s += 0.16f
        if (clip.personBehaviorTag == "MASK_WALK") s -= 0.22f
        if (clip.isAwkwardExpr) s -= 0.24f
        if (clip.privacyCaution) s -= 0.30f
        // Axis 3: Emotional Energy & Mood
        s += (clip.emotionalEnergy - 0.50f) * 0.22f
        // Axis 8: Trip Uniqueness (rewards rare hero moments, gently throttles 12x duplicate jacket selfies!)
        s += (clip.tripUniqueness - 0.60f) * 0.22f
        // v10.2 Project-Relative NIMA Percentile Bonus (Top 25% most cinematic frames in THIS project!)
        if (clip.nimaScore10 > 0f && clip.nimaScore10 >= nimaP75) s += 0.14f
        // v13.0 MobileCLIP2 Cinematography Critic Net Score + Pose Back-View Storyteller Bonus!
        s += (clip.clipAestheticDelta * 0.85f).coerceIn(-0.18f, 0.18f)
        if (clip.hasBackViewPose && (theme == ContentTheme.TRAVEL_VLOG || theme == ContentTheme.ATTRACTION_GUIDE)) {
            s += 0.10f
        }
        return s
    }

    /**
     * Strictly plans the narrative sequence according to Theme Recipe + HookStyle Skeleton + People Quota.
     */
    fun planNarrative(
        clusteredSelects: List<SelectClip>,
        theme: ContentTheme,
        hookStyle: HookStyle,
        peopleFocusBias: Float,
        targetClipCount: Int,
        variationSeed: Int = 0,
        highlightOrderBias: Float = 0.25f,
        previousVideoIds: Set<String> = emptySet(),
        targetAspectRatio: com.travelaieditor.nativeapp.model.AspectRatioMode = com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16,
        musicItem: com.travelaieditor.nativeapp.model.MusicItem? = null,
        musicStartOffsetSec: Float = 0f,
        targetDurationSec: Float = 30f,
        threeSecShieldEnabled: Boolean = true
    ): NarrativePlan {
        val usable = clusteredSelects.filter { !it.excluded && it.subjectType != SubjectType.NO_SUBJECT_DEFECT }
        if (usable.isEmpty()) return NarrativePlan(emptyList(), emptyList(), 0, "無可用素材")

        // v20.0 Guard usable.size < 3 so 1-2 clip projects never crash with IllegalArgumentException!
        val minTotal = min(3, usable.size)
        val wantTotal = targetClipCount.coerceIn(minTotal, usable.size)
        val peopleBias = peopleFocusBias.coerceIn(0f, 1f)
        val orderBias = highlightOrderBias.coerceIn(0f, 1f)
        // v17.1 Time-Weighted Quota Planner:
        // Scenery wide shots average ~3.9s while person close-ups/actions average ~2.8s;
        // convert desired time percentage into clip-count quota so real time-weighted ratio matches slider!
        val pureSceneryLock = peopleBias <= 0.04f
        val purePeopleLock = peopleBias >= 0.96f
        val timeAdjustedPeopleFrac = when {
            pureSceneryLock -> 0f
            purePeopleLock -> 1f
            else -> {
                val pW = peopleBias / 2.8f
                val sW = (1f - peopleBias) / 3.9f
                (pW / (pW + sW).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
            }
        }
        val wantPeople = (wantTotal * timeAdjustedPeopleFrac).roundToInt().coerceIn(0, wantTotal)

        // v14.0 Unified Single Source of Truth for People Quota (shared identically with UI & SelfReviewEngineV7!)
        fun isPersonShot(c: SelectClip): Boolean = c.isTruePersonShot()

        // Clamp desired people/scenery quotas to actual available supply so 100%-scenery or 100%-people pools
        // still give EVERY travel stop fair balanced budget in Pass 1B!
        val availPeopleSupply = usable.count { isPersonShot(it) }
        val availScenerySupply = usable.size - availPeopleSupply
        val effWantPeople = if (pureSceneryLock) 0 else wantPeople.coerceAtMost(availPeopleSupply)
        val effWantScenery = if (purePeopleLock) 0 else (wantTotal - effWantPeople).coerceAtMost(availScenerySupply)

        fun isWalkingSelfie(c: SelectClip): Boolean =
            isPersonShot(c) && (
                c.personBehaviorTag == "MASK_WALK" ||
                    c.clipTopSummary.substringBefore("·").contains("邊走邊拍") ||
                    c.clipTopSummary.substringBefore("·").contains("低頭看手機") ||
                    (c.shotScale == ShotScale.CLOSE_UP && c.audioSceneTag != "laughter" && !c.hasActionPose && c.motionScore > 0.36f)
                )

        // v16.0 Project-Relative Percentile Thresholds (adapts automatically to sunny, rainy, dim night, or snow!)
        val projTh = computeProjectTierThresholds(usable)
        val nimaP75 = projTh.nimaP75

        // v11.0 Orientation-Aware Smart Selection:
        // Prefer 9:16/3:4 clips when exporting 9:16, and 16:9/4:3 clips when exporting 16:9;
        // gracefully opens cross-orientation clips whenever matching-orientation supply is scarce!
        fun isOrientationMatch(c: SelectClip): Boolean = when (targetAspectRatio) {
            com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16 -> c.sourceAspectRatio <= 0.88f
            com.travelaieditor.nativeapp.model.AspectRatioMode.LANDSCAPE_16_9 -> c.sourceAspectRatio >= 1.15f
        }
        val matchingOrientCount = usable.count { isOrientationMatch(it) }
        val orientBonus = if (matchingOrientCount >= (wantTotal * 0.50f).roundToInt().coerceAtLeast(2)) 0.36f else 0.14f

        // v16.3 2D Stratified 6-Grade Pyramid (10 Fine-Grained Subject Pools × Per-Day Calibration + Sibling S-Cap!)
        val stratifiedGrades = computeStratifiedGrades(usable)
        fun seededScore(c: SelectClip): Float {
            var base = editorialScore(c, theme, nimaP75)
            // v21.0 Wire MediaAnalyzer visualClutter (Boolean) into editorial ranking (clean low-clutter frames win!)
            if (c.visualClutter) base -= 0.08f
            if (threeSecShieldEnabled && c.highlightScore >= 0.72f && !c.visualClutter) base += 0.05f
            // v22.1 Wave 2 Full Module Utilization: wire centerPop, isSilentTimelapse, secondarySubjectType, and musicItem.moodLabel × clip.moodTone!
            if (c.centerPop >= 0.58f) base += 0.05f
            if (c.isSilentTimelapse) base += 0.06f
            if (c.secondarySubjectType != null) base += 0.03f
            val songMood = musicItem?.moodLabel ?: ""
            if (songMood.isNotBlank() && c.moodTone.isNotBlank()) {
                val mellowSong = songMood.contains("抒情") || songMood.contains("溫柔") || songMood.contains("治癒")
                val upbeatSong = songMood.contains("動感") || songMood.contains("輕快") || songMood.contains("節拍")
                val mellowClip = c.moodTone == "CALM_HEALING" || c.moodTone == "EPIC_SCENIC"
                val upbeatClip = c.moodTone == "HIGH_CLIMAX" || c.moodTone == "WARM_JOY"
                if ((mellowSong && mellowClip) || (upbeatSong && upbeatClip)) base += 0.06f
            }
            val grade = stratifiedGrades[c.id] ?: gradeClip(c, projTh)
            val isP = isPersonShot(c)
            val isPrimaryIntent = (peopleBias <= 0.42f && !isP) || (peopleBias >= 0.58f && isP)
            base += when (grade) {
                EditorialGrade.S_CROWN -> if (isPrimaryIntent) 0.30f else 0.24f
                EditorialGrade.A_CORE -> if (isPrimaryIntent) 0.18f else 0.10f
                EditorialGrade.B_SUPPORT -> if (isPrimaryIntent) 0.06f else 0.0f
                EditorialGrade.T_TRANSIT -> -0.10f
                EditorialGrade.C_RESERVE -> -0.16f // Reserve Vault steps in cleanly when S-B are exhausted!
                EditorialGrade.X_REJECT -> -1.0f
            }
            if (!isPrimaryIntent && c.personBehaviorTag == "MASK_WALK") {
                base -= 0.18f // Never waste scarce secondary people quota on masked walking selfies when S/A smiles exist!
            }
            // v16.5 Strict Cropped-Face / Head-Cut Quarantine: NEVER pick cropped-face clips in short/medium edits when clean clips exist!
            if (!c.mustInclude && isSevereFaceOrHeadCrop(c)) {
                base -= 0.48f
            }
            if (isOrientationMatch(c)) base += orientBonus
            if (variationSeed > 0) {
                if (!c.mustInclude && c.videoId in previousVideoIds) {
                    base -= 0.32f
                }
                val h = ((c.id.hashCode() * 31 + variationSeed * 17) and 0x7FFF) / 32768f
                base += (h - 0.5f) * 0.22f
            }
            return base
        }

        // Deduplicate near-identical shots inside each chapter first (using 64D cosine similarity!)
        val chaptersChrono = usable
            .groupBy { it.dayIndex to it.sceneGroupId }
            .entries
            .sortedWith(compareBy<Map.Entry<Pair<Int, Int>, List<SelectClip>>> { it.key.first }.thenBy { it.key.second })
            .map { (_, list) -> dedupWithinChapter(list.sortedByDescending { seededScore(it) }) }
            .filter { it.isNotEmpty() }

        val numChapters = chaptersChrono.size.coerceAtLeast(1)

        // Step 1: Balanced Per-Chapter Quota Allocation (every visited stop gets fair representation!)
        val basePerChapter = (wantTotal / numChapters).coerceIn(1, 4)
        val chosenByChapter = MutableList(numChapters) { mutableListOf<SelectClip>() }
        val usedVideoIds = mutableSetOf<String>()
        val siblingCounts = mutableMapOf<Int, Int>()
        var pickedPeopleCnt = 0
        var pickedSceneryCnt = 0

        fun tryAddClip(chIdx: Int, clip: SelectClip, enforceQuota: Boolean, enforceSiblingCap: Boolean = true): Boolean {
            if (clip.videoId in usedVideoIds && !clip.mustInclude) return false
            val person = isPersonShot(clip)
            if (enforceQuota && !clip.mustInclude) {
                if (person && pickedPeopleCnt >= effWantPeople) return false
                if (!person && pickedSceneryCnt >= effWantScenery) return false
            }
            // v14.0 Axis 8 Sibling Family Cap: prevent >2 near-identical siblings (e.g. 12 black-jacket selfies or 2 Kamo Rivers)
            // unless step-progression (cooking/unboxing/craft) or user mustInclude!
            if (enforceSiblingCap && !clip.mustInclude && !clip.isStepProgression && clip.siblingGroupId > 0) {
                val maxSib = if (person && peopleBias <= 0.50f) 1 else 2
                if ((siblingCounts[clip.siblingGroupId] ?: 0) >= maxSib) return false
            }
            // Prevent >2 identical-scale walking selfies in the same chapter
            if (person && chosenByChapter[chIdx].count { isPersonShot(it) } >= max(2, basePerChapter) && peopleBias < 0.75f) {
                return false
            }
            chosenByChapter[chIdx].add(clip)
            usedVideoIds.add(clip.videoId)
            if (clip.siblingGroupId > 0) siblingCounts[clip.siblingGroupId] = (siblingCounts[clip.siblingGroupId] ?: 0) + 1
            if (person) pickedPeopleCnt++ else pickedSceneryCnt++
            return true
        }

        // Pass 1A: Always include user-marked mustInclude clips in their true chapter!
        chaptersChrono.forEachIndexed { chIdx, list ->
            list.filter { it.mustInclude }.forEach { tryAddClip(chIdx, it, enforceQuota = false) }
        }

        // Pass 1B: Guarantee every meaningful chapter gets an Establishing WIDE/Medium + Experience/Detail up to basePerChapter!
        // v9.1: Do NOT give guaranteed quota to tiny 1-clip orphan chapters consisting solely of low-value walking selfies!
        chaptersChrono.forEachIndexed { chIdx, list ->
            if (chosenByChapter[chIdx].size >= basePerChapter) return@forEachIndexed
            val isOrphanWalkingSelfieChapter = list.size <= 2 && list.all { isWalkingSelfie(it) } && peopleBias < 0.70f
            if (isOrphanWalkingSelfieChapter) return@forEachIndexed
            // First try to pick an Establishing shot (WIDE or non-people) for this stop
            val est = list.firstOrNull { !isPersonShot(it) && it.shotScale == ShotScale.WIDE && it.videoId !in usedVideoIds }
                ?: list.firstOrNull { !isPersonShot(it) && it.videoId !in usedVideoIds }
            if (est != null && chosenByChapter[chIdx].size < basePerChapter && peopleBias < 0.85f) {
                tryAddClip(chIdx, est, enforceQuota = true)
            }
            for (cand in list) {
                if (chosenByChapter[chIdx].size >= basePerChapter) break
                // v16.6 Universal Cropped-Face Quarantine: never force-pick cropped-face clips in Pass 1B when clean clips exist!
                if (!cand.mustInclude && isSevereFaceOrHeadCrop(cand)) continue
                tryAddClip(chIdx, cand, enforceQuota = true)
            }
        }

        // Pass 1C: Fill remaining slots up to wantTotal prioritizing highest editorialScore while honoring people/scenery quota!
        val allRemaining = chaptersChrono.flatMapIndexed { chIdx, list -> list.map { chIdx to it } }
            .sortedByDescending { (_, c) -> seededScore(c) }
        for ((chIdx, cand) in allRemaining) {
            if (pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
            if (!cand.mustInclude && isSevereFaceOrHeadCrop(cand)) continue
            tryAddClip(chIdx, cand, enforceQuota = true)
        }
        // v16.6 Clean People Quota Top-Up: prevents people ratio from starving (e.g. 12% vs 25%) when Pass 1B favored scenery!
        if (pickedPeopleCnt < effWantPeople && pickedPeopleCnt + pickedSceneryCnt < wantTotal) {
            for ((chIdx, cand) in allRemaining) {
                if (pickedPeopleCnt >= effWantPeople || pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
                if (!isPersonShot(cand) || (!cand.mustInclude && isSevereFaceOrHeadCrop(cand))) continue
                tryAddClip(chIdx, cand, enforceQuota = true, enforceSiblingCap = false)
            }
        }
        // Pass 1D-1 (v14.0 Bug 4 Fix — True People/Scenery Quota Protection for Long 2-Min Edits!):
        // Before EVER relaxing quota and dumping excess walking selfies into a 30%-people edit,
        // first unlock non-overlapping 2nd highlight slices (>=3.2s apart) from the UNDER-FILLED pool!
        if (pickedPeopleCnt + pickedSceneryCnt < wantTotal) {
            val needScenery = pickedSceneryCnt < effWantScenery
            val needPeople = pickedPeopleCnt < effWantPeople
            val chosenSoFar = chosenByChapter.flatten().toMutableList()
            val secondaryCands = usable
                .filter { c ->
                    val p = isPersonShot(c)
                    val cleanOk = c.mustInclude || (!isSevereFaceOrHeadCrop(c) && !c.isAwkwardExpr && !c.faceExpressionLabel.contains("閉眼"))
                    cleanOk && ((!p && needScenery) || (p && needPeople)) && chosenSoFar.none { it.id == c.id }
                }
                .sortedByDescending { seededScore(it) }
            val uniqueVideoCount = usable.map { it.videoId }.distinct().size.coerceAtLeast(1)
            val ratioBudget = kotlin.math.ceil(wantTotal.toFloat() / uniqueVideoCount.toFloat()).toInt().coerceIn(2, 6)
            val minSliceGapSec = if (targetDurationSec >= 110f) 2.5f else 3.2f
            for (cand in secondaryCands) {
                if (pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
                val p = isPersonShot(cand)
                if (p && pickedPeopleCnt >= effWantPeople) continue
                if (!p && pickedSceneryCnt >= effWantScenery) continue
                // v17.1 Clean Multi-Window Re-Mining for 2-4 min edits (mines clean non-overlapping slices BEFORE touching cropped fallbacks!)
                val sameVidClips = chosenSoFar.filter { it.videoId == cand.videoId }
                val longTakeExtra = when {
                    cand.sourceDurationSec >= 24f -> 2
                    cand.sourceDurationSec >= 12f && targetDurationSec >= 110f -> 1
                    else -> 0
                }
                val maxSlicesForVid = max(ratioBudget + longTakeExtra, if (targetDurationSec >= 110f && cand.sourceDurationSec >= 10f) 4 else 2)
                if (sameVidClips.size >= maxSlicesForVid) continue
                val farEnough = sameVidClips.all { abs(it.inSec - cand.inSec) >= minSliceGapSec }
                val chIdx = chaptersChrono.indexOfFirst { ch -> ch.any { it.dayIndex == cand.dayIndex && it.sceneGroupId == cand.sceneGroupId } }
                    .coerceIn(0, numChapters - 1)
                val otherVidsInChapter = chosenByChapter[chIdx].map { it.videoId }.distinct().count { it != cand.videoId }
                val allowUnbuffered = (peopleBias <= 0.25f && !p) || otherVidsInChapter >= 1 || uniqueVideoCount <= (wantTotal / 2)
                if (farEnough && (sameVidClips.isEmpty() || allowUnbuffered)) {
                    val chList = chosenByChapter[chIdx]
                    // v16.6 Avoid placing 2nd slice of the same video back-to-back inside the chapter!
                    if (chList.isNotEmpty() && chList.last().videoId == cand.videoId && chList.first().videoId != cand.videoId) {
                        chList.add(0, cand)
                    } else {
                        chList.add(cand)
                    }
                    chosenSoFar.add(cand)
                    if (p) pickedPeopleCnt++ else pickedSceneryCnt++
                }
            }
        }
        // Pass 1D-2: Relax sibling cap first (still honoring people quota & Pure Scenery/People Lock!), then clean safety fill
        if (pickedPeopleCnt + pickedSceneryCnt < wantTotal) {
            for ((chIdx, cand) in allRemaining) {
                if (pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
                if (!cand.mustInclude && isSevereFaceOrHeadCrop(cand)) continue
                tryAddClip(chIdx, cand, enforceQuota = true, enforceSiblingCap = false)
            }
        }
        if (pickedPeopleCnt + pickedSceneryCnt < wantTotal && !pureSceneryLock && !purePeopleLock) {
            val hardPeopleCeiling = (wantPeople + max(2, (wantTotal * 0.12f).roundToInt())).coerceAtMost(wantTotal)
            for ((chIdx, cand) in allRemaining) {
                if (pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
                if (!cand.mustInclude && isSevereFaceOrHeadCrop(cand)) continue
                if (isPersonShot(cand) && pickedPeopleCnt >= hardPeopleCeiling && peopleBias < 0.70f) continue
                tryAddClip(chIdx, cand, enforceQuota = false, enforceSiblingCap = false)
            }
        }

        // v13.0 Listen-to-Music Narrative Planning (Bug D5 Fix):
        val safeTargetDur = targetDurationSec.coerceAtLeast(10f)
        val chorusRelSec = musicItem?.let { m ->
            val secChorus = m.sections.firstOrNull {
                val l = it.label.lowercase()
                (l.contains("chorus") || l.contains("drop")) && (it.endSec > musicStartOffsetSec + 2f)
            }?.let { max(0f, it.startSec - musicStartOffsetSec) }
            val dropRel = (m.dropSec - musicStartOffsetSec).takeIf { it in 2f..(safeTargetDur - 2f) }
            secChorus?.takeIf { it in 2f..(safeTargetDur - 2f) } ?: dropRel
        }
        val chorusCenterFrac = chorusRelSec?.let { (it / safeTargetDur).coerceIn(0.22f, 0.86f) } ?: 0.68f

        // Step 2 (v17.1 Continuous 5-Zone Narrative Spectrum — eliminates Ord40=Ord60 & Ord80=Ord100 dead zones!):
        // Zone 1 (<=0.25): Strict Chrono (Δch=0, capturedAtMs inside chapter)
        // Zone 2 (0.26..0.45): Chapter Cinema Grammar (Δch=0, Wide->Med->Close inside chapter)
        // Zone 3 (0.46..0.65): Same-Day Adjacent-Stop Flex (dayIndex monotonic, allows Δch<=1 dedup cushioning!)
        // Zone 4 (0.66..0.85): 4-Act Highlight Arc (Day-lighting flow + Hero Hook + Act-3 Chorus Climax!)
        // Zone 5 (>0.85): Pure Aesthetic & Musical-Energy Match-Cut Montage!
        val strictChronoGuard = (hookStyle == HookStyle.CHRONOLOGICAL) && orderBias <= 0.45f
        val sameDayFlexZone = (hookStyle == HookStyle.CHRONOLOGICAL) && orderBias in 0.46f..0.65f
        val finalOrdered: MutableList<SelectClip> = when {
            hookStyle == HookStyle.MONTAGE_TEASER || orderBias > 0.65f -> {
                val flat = chosenByChapter.flatten()
                val arranged = if (orderBias <= 0.85f && hookStyle != HookStyle.MONTAGE_TEASER) {
                    // Zone 4: 4-Act Highlight Arc (Hero Hook + Chorus Climax + Lighting Flow!)
                    val byScore = flat.sortedByDescending { seededScore(it) }.toMutableList()
                    val arc = MutableList<SelectClip?>(byScore.size) { null }
                    if (byScore.isNotEmpty()) arc[0] = byScore.removeAt(0)
                    val climaxIdx = ((arc.size * chorusCenterFrac).roundToInt()).coerceIn(1, max(1, arc.lastIndex))
                    if (byScore.isNotEmpty() && climaxIdx < arc.size && arc[climaxIdx] == null) {
                        arc[climaxIdx] = byScore.removeAt(0)
                    }
                    if (byScore.isNotEmpty() && climaxIdx + 1 < arc.lastIndex && arc[climaxIdx + 1] == null) {
                        arc[climaxIdx + 1] = byScore.removeAt(0)
                    }
                    val rest = byScore.sortedWith(compareBy<SelectClip> { it.lightingMood.order }.thenBy { it.colorTemp })
                    var rIdx = 0
                    for (i in arc.indices) {
                        if (arc[i] == null && rIdx < rest.size) arc[i] = rest[rIdx++]
                    }
                    arc.filterNotNull().toMutableList()
                } else {
                    // Zone 5 (>0.85) or MONTAGE_TEASER: Pure Aesthetic & Energy Match-Cut Montage!
                    flat.sortedWith(
                        compareByDescending<SelectClip> { seededScore(it) * 0.55f + it.emotionalEnergy * 0.45f }
                            .thenBy { it.colorTemp }
                    ).toMutableList()
                }
                enforceCinematicCloser(arranged, theme, peopleBias, sameChapterOnly = false)
                arranged
            }
            else -> {
                val chapterBlocks = chosenByChapter.map { chClips ->
                    val baseCh = if (orderBias <= 0.25f) {
                        chClips.sortedWith(compareBy<SelectClip> { if (it.capturedAtMs > 0L) it.capturedAtMs else Long.MAX_VALUE }.thenBy { it.displayName })
                    } else {
                        orderWithinChapterGrammar(chClips, theme, ::seededScore)
                    }.toMutableList()
                    // v16.0 Scenario-Adaptive Spatial Anchor Rule:
                    // TRAVEL/ATTRACTION opens chapter with Wide Landmark; FOOD_EXPLORE allows Food/Sign anchor; FRIENDS/EVENT allows Group anchor!
                    if (baseCh.size >= 2 && isPersonShot(baseCh[0]) && !baseCh[0].mustInclude && peopleBias < 0.85f) {
                        val estIdx = when (theme) {
                            ContentTheme.FOOD_EXPLORE -> (1 until baseCh.size).firstOrNull { j ->
                                !isPersonShot(baseCh[j]) && (baseCh[j].subjectType == SubjectType.FOOD_SHOP || baseCh[j].detectedSignText.isNotBlank() || baseCh[j].shotScale == ShotScale.WIDE)
                            }
                            ContentTheme.FRIENDS_HANGOUT, ContentTheme.EVENT_RECORD -> (1 until baseCh.size).firstOrNull { j ->
                                baseCh[j].isGroupHero || (!isPersonShot(baseCh[j]) && baseCh[j].shotScale == ShotScale.WIDE)
                            }
                            else -> (1 until baseCh.size).firstOrNull { j ->
                                !isPersonShot(baseCh[j]) && !isTransitBroll(baseCh[j], projTh.nimaP50) && baseCh[j].shotScale == ShotScale.WIDE
                            }
                        } ?: (1 until baseCh.size).firstOrNull { j -> !isPersonShot(baseCh[j]) }
                        if (estIdx != null) {
                            val est = baseCh.removeAt(estIdx)
                            baseCh.add(0, est)
                        }
                    }
                    // v22.0 Intra-Chapter Ticket/Sign Bridge Front-Placement (Strict Chrono Safe: stays inside same chapter!)
                    if (baseCh.size >= 2 && baseCh[0].root6NarrativeRole != "CHAPTER_BRIDGE_INSERT" && !baseCh[0].mustInclude) {
                        val bridgeIdx = (1 until baseCh.size).firstOrNull { baseCh[it].root6NarrativeRole == "CHAPTER_BRIDGE_INSERT" }
                        if (bridgeIdx != null) {
                            val bridgeClip = baseCh.removeAt(bridgeIdx)
                            baseCh.add(0, bridgeClip)
                        }
                    }
                    // v16.4 + v22.0 Intra-Chapter Anti-Adjacent-Same-Video & Anti-Jump-Cut Interleaver:
                    // Separates back-to-back slices from same video/sibling OR identical-scale walking selfies using a same-chapter DETAIL_INSERT!
                    for (k in 1 until baseCh.size) {
                        val prevK = baseCh[k - 1]
                        val curK = baseCh[k]
                        val sameTwin = curK.videoId == prevK.videoId || (curK.siblingGroupId > 0 && curK.siblingGroupId == prevK.siblingGroupId)
                        val sameScaleSelfieJump = isPersonShot(prevK) && isPersonShot(curK) && prevK.shotScale == curK.shotScale && curK.shotScale == ShotScale.CLOSE_UP
                        if (sameTwin || sameScaleSelfieJump) {
                            val sepIdx = (k + 1 until baseCh.size).firstOrNull { m ->
                                val cand = baseCh[m]
                                val diffSource = cand.videoId != prevK.videoId &&
                                    (prevK.siblingGroupId <= 0 || cand.siblingGroupId != prevK.siblingGroupId)
                                diffSource && (if (sameScaleSelfieJump) (!isPersonShot(cand) || cand.root6NarrativeRole == "DETAIL_INSERT") else true)
                            }
                            if (sepIdx != null) {
                                val sep = baseCh.removeAt(sepIdx)
                                baseCh.add(k, sep)
                            }
                        }
                    }
                    baseCh.toList()
                }.filter { it.isNotEmpty() }.toMutableList()

                val stitched = if (strictChronoGuard) {
                    // v21.1 Strict-Chrono Polish (95% user workflow): 100% Day 1 -> Day 2 -> Day 3 order, ZERO cross-chapter teleportation!
                    // 1) Inside Chapter 0 only, ensure the opening shot isn't a weak transit/filler if a cleaner hero shot exists in Chapter 0.
                    if (chapterBlocks.isNotEmpty() && chapterBlocks[0].size >= 2) {
                        val ch0 = chapterBlocks[0].toMutableList()
                        val firstWeak = isTransitBroll(ch0[0], projTh.nimaP50) || seededScore(ch0[0]) < 0.54f
                        if (firstWeak && !ch0[0].mustInclude) {
                            val bestCh0Idx = (1 until ch0.size)
                                .filter { !isTransitBroll(ch0[it], projTh.nimaP50) }
                                .maxByOrNull { seededScore(ch0[it]) + if (ch0[it].shotScale == ShotScale.WIDE) 0.12f else 0f }
                            if (bestCh0Idx != null && seededScore(ch0[bestCh0Idx]) >= seededScore(ch0[0]) + 0.10f) {
                                val hero0 = ch0.removeAt(bestCh0Idx)
                                ch0.add(0, hero0)
                                chapterBlocks[0] = ch0
                            }
                        }
                    }
                    val flatChrono = chapterBlocks.flatten().toMutableList()
                    // 2) Intra-Chapter Chorus/Drop Climax Lock: align the song's biggest Drop/Chorus slot with the strongest clip INSIDE that same chapter (±2 slots)!
                    if (flatChrono.size >= 5 && chorusRelSec != null) {
                        val climaxIdx = ((flatChrono.size * chorusCenterFrac).roundToInt()).coerceIn(1, flatChrono.lastIndex - 1)
                        val anchorCh = flatChrono[climaxIdx].sceneGroupId
                        val curScore = seededScore(flatChrono[climaxIdx])
                        val lo = max(1, climaxIdx - 2)
                        val hi = min(flatChrono.lastIndex - 1, climaxIdx + 2)
                        val bestLocal = (lo..hi)
                            .filter { idx ->
                                idx != climaxIdx &&
                                    flatChrono[idx].sceneGroupId == anchorCh &&
                                    !isTransitBroll(flatChrono[idx], projTh.nimaP50) &&
                                    !flatChrono[climaxIdx].mustInclude
                            }
                            .maxByOrNull { seededScore(flatChrono[it]) + flatChrono[it].emotionalEnergy * 0.25f }
                        if (bestLocal != null && seededScore(flatChrono[bestLocal]) >= curScore + 0.08f) {
                            val tmp = flatChrono[climaxIdx]
                            flatChrono[climaxIdx] = flatChrono[bestLocal]
                            flatChrono[bestLocal] = tmp
                        }
                    }
                    flatChrono
                } else {
                    val nightBlocks = mutableListOf<List<SelectClip>>()
                    val nonNightBlocks = mutableListOf<List<SelectClip>>()
                    chapterBlocks.forEach { blk ->
                        val trueOutdoorNight = blk.count { it.lightingMood == LightingMood.NIGHT && it.captureHourOfDay !in 8..16 } > blk.size / 2
                        if (trueOutdoorNight) nightBlocks.add(blk) else nonNightBlocks.add(blk)
                    }
                    (nonNightBlocks + nightBlocks).flatten().toMutableList()
                }

                if (hookStyle == HookStyle.VISUAL && stitched.size >= 4) {
                    val hookIdx = stitched.indices.maxByOrNull { idx ->
                        val c = stitched[idx]
                        seededScore(c) + when (theme) {
                            ContentTheme.FOOD_EXPLORE -> if (c.subjectType == SubjectType.FOOD_SHOP) 0.45f else 0f
                            ContentTheme.ATTRACTION_GUIDE -> if (c.shotScale == ShotScale.WIDE) 0.35f else 0f
                            ContentTheme.FRIENDS_HANGOUT -> if (c.audioSceneTag == "laughter" || isPersonShot(c)) 0.35f else 0f
                            else -> if (c.colorTag == ColorTag.RED || c.shotScale == ShotScale.WIDE) 0.25f else 0f
                        }
                    } ?: 0
                    if (hookIdx > 0) {
                        val hero = stitched.removeAt(hookIdx)
                        stitched.add(0, hero)
                    }
                }
                enforceCinematicCloser(stitched, theme, peopleBias, sameChapterOnly = strictChronoGuard)
                stitched
            }
        }

        // Step 2B (v9.1 Hard Anti-Selfie-Streak Shield):
        // Never allow >= 3 consecutive person CLOSE_UP / walking selfies when peopleBias < 0.85!
        if (peopleBias < 0.85f && finalOrdered.size >= 4) {
            val chosenIds = finalOrdered.map { it.id }.toMutableSet()
            val usedVideoIds = finalOrdered.map { f -> f.videoId }.toSet()
            val unusedScenery = usable
                .filter { !isPersonShot(it) && it.id !in chosenIds && it.videoId !in usedVideoIds }
                .sortedByDescending { seededScore(it) }
                .toMutableList()

            var streak = 0
            var i = 0
            while (i < finalOrdered.size) {
                val c = finalOrdered[i]
                val isSelfieClose = isPersonShot(c) && c.shotScale == ShotScale.CLOSE_UP
                if (isSelfieClose) {
                    streak++
                    if (streak >= 3 && !c.mustInclude) {
                        val sameChapterOnly = (hookStyle == HookStyle.CHRONOLOGICAL || hookStyle == HookStyle.VISUAL) && orderBias < 0.70f
                        // 1. Try local swap (+1..+6) inside SAME chapter or adjacent same-day chapter (breaks #6-#11 6-selfie wall!)
                        val localSwapIdx = (i + 1..min(finalOrdered.lastIndex, i + 6)).firstOrNull { j ->
                            val cand = finalOrdered[j]
                            val chapterOk = !sameChapterOnly || cand.sceneGroupId == c.sceneGroupId ||
                                (cand.dayIndex == c.dayIndex && abs(cand.sceneGroupId - c.sceneGroupId) <= 1)
                            chapterOk && !isPersonShot(cand)
                        } ?: (max(1, i - 6) until i).lastOrNull { j ->
                            val cand = finalOrdered[j]
                            val chapterOk = !sameChapterOnly || cand.sceneGroupId == c.sceneGroupId ||
                                (cand.dayIndex == c.dayIndex && abs(cand.sceneGroupId - c.sceneGroupId) <= 1)
                            chapterOk && !isPersonShot(cand) && (j == 0 || !isPersonShot(finalOrdered[j - 1]))
                        }
                        if (localSwapIdx != null) {
                            val tmp = finalOrdered[i]
                            finalOrdered[i] = finalOrdered[localSwapIdx]
                            finalOrdered[localSwapIdx] = tmp
                            streak = 0
                            i++
                            continue
                        }
                        // 2. Replace with unused scenery from same chapter or monotonic chapter range
                        val prevGrp = if (i > 0) finalOrdered[i - 1].sceneGroupId else Int.MIN_VALUE
                        val nextGrp = if (i < finalOrdered.lastIndex) finalOrdered[i + 1].sceneGroupId else Int.MAX_VALUE
                        val inPlaceIdx = unusedScenery.indexOfFirst { it.sceneGroupId == c.sceneGroupId }
                            .takeIf { it >= 0 }
                            ?: unusedScenery.indexOfFirst { !sameChapterOnly || (it.sceneGroupId in prevGrp..nextGrp) }
                        if (inPlaceIdx >= 0) {
                            val rep = unusedScenery.removeAt(inPlaceIdx)
                            finalOrdered[i] = rep
                            chosenIds.add(rep.id)
                            streak = 0
                            i++
                            continue
                        }
                        // 3. Real Human Editor Move: prune excess 3rd+ consecutive walking selfie and insert an unused
                        //    scenery clip at its OWN true chronological chapter position (breaks streak + ZERO teleportation!)
                        if (unusedScenery.isNotEmpty()) {
                            finalOrdered.removeAt(i)
                            val rep = unusedScenery.removeAt(0)
                            chosenIds.add(rep.id)
                            val insertPos = if (sameChapterOnly) {
                                finalOrdered.indexOfLast { it.dayIndex < rep.dayIndex || (it.dayIndex == rep.dayIndex && it.sceneGroupId <= rep.sceneGroupId) } + 1
                            } else finalOrdered.size
                            finalOrdered.add(insertPos.coerceIn(0, finalOrdered.size), rep)
                            // Re-evaluate from same index i (do not increment)
                            streak--
                            continue
                        }
                    }
                } else {
                    streak = 0
                }
                i++
            }
        }

        // Step 2C (v14.2 Intra-Chapter Dedup & Anti-Monotone-Wide Interleaver):
        // Strictly inside the SAME (dayIndex, sceneGroupId) chapter (ZERO teleportation!):
        // 1) Separates adjacent same-video / same-sibling / near-identical semantic pairs (fixes 4-min Dedup 0/10!)
        // 2) Breaks >=3 consecutive identical WIDE scenery streaks (fixes #36-#41 6-wide monotone wall!)
        if (finalOrdered.size >= 4) {
            fun isNearDup(a: SelectClip, b: SelectClip): Boolean {
                if (a.isStepProgression && b.isStepProgression) return false
                if (a.videoId == b.videoId) return true
                if (a.siblingGroupId > 0 && a.siblingGroupId == b.siblingGroupId) return true
                if (a.semanticSig.isNotEmpty() && b.semanticSig.isNotEmpty()) {
                    val m = min(a.semanticSig.size, b.semanticSig.size)
                    if (m >= 48) {
                        // v16.7 Cosine Distance for 64/128-dim MobileNetV3 embeddings (matches SelfReviewEngineV7.l1Dist!)
                        var dot = 0f; var na = 0f; var nb = 0f
                        for (k in 0 until m) {
                            dot += a.semanticSig[k] * b.semanticSig[k]
                            na += a.semanticSig[k] * a.semanticSig[k]
                            nb += b.semanticSig[k] * b.semanticSig[k]
                        }
                        val den = kotlin.math.sqrt((na * nb).coerceAtLeast(1e-6f))
                        if ((1f - (dot / den).coerceIn(-1f, 1f)) < 0.18f) return true
                    } else if (m > 0) {
                        var d = 0f
                        for (k in 0 until m) d += abs(a.semanticSig[k] - b.semanticSig[k])
                        if (d / m < 0.18f) return true
                    }
                }
                return false
            }
            fun isSameSourceOrSibling(a: SelectClip, b: SelectClip): Boolean {
                if (a.isStepProgression && b.isStepProgression) return false
                if (a.videoId == b.videoId) return true
                if (a.siblingGroupId > 0 && a.siblingGroupId == b.siblingGroupId) return true
                return false
            }
            for (pass in 0..3) {
                var movedAny = false
                for (idx in 1 until finalOrdered.size - 1) {
                    val prev = finalOrdered[idx - 1]
                    val prev2 = if (idx >= 2) finalOrdered[idx - 2] else null
                    val cur = finalOrdered[idx]
                    val dupClash = isNearDup(prev, cur)
                    // v17.0 Anti-A-B-A Ping-Pong Detection (distance == 2 echo, e.g. Omikuji -> Torii -> Omikuji!)
                    val abaEcho = prev2 != null && isSameSourceOrSibling(prev2, cur)
                    val wideStreak = idx >= 2 && cur.shotScale == ShotScale.WIDE &&
                        prev.shotScale == ShotScale.WIDE && finalOrdered[idx - 2].shotScale == ShotScale.WIDE
                    if ((dupClash || abaEcho || wideStreak) && !cur.mustInclude) {
                        val swapIdx = (idx + 1 until finalOrdered.size).firstOrNull { j ->
                            val cand = finalOrdered[j]
                            val sameCh = if (sameDayFlexZone) {
                                cand.dayIndex == cur.dayIndex && abs(cand.sceneGroupId - cur.sceneGroupId) <= 1
                            } else {
                                cand.dayIndex == cur.dayIndex && cand.sceneGroupId == cur.sceneGroupId
                            }
                            val fixesDup = !dupClash || (!isNearDup(prev, cand) && (j + 1 >= finalOrdered.size || !isNearDup(cur, finalOrdered[j + 1])))
                            val noAbaAtIdx = (prev2 == null || !isSameSourceOrSibling(prev2, cand)) &&
                                (idx + 2 >= finalOrdered.size || j == idx + 2 || !isSameSourceOrSibling(cand, finalOrdered[idx + 2]))
                            val noAbaAtJ = (j < 2 || !isSameSourceOrSibling(finalOrdered[j - 2], cur)) &&
                                (j + 2 >= finalOrdered.size || !isSameSourceOrSibling(cur, finalOrdered[j + 2]))
                            val fixesWide = !wideStreak || cand.shotScale != ShotScale.WIDE
                            sameCh && !cand.mustInclude && fixesDup && noAbaAtIdx && noAbaAtJ && fixesWide
                        }
                        if (swapIdx != null) {
                            val tmp = finalOrdered[idx]
                            finalOrdered[idx] = finalOrdered[swapIdx]
                            finalOrdered[swapIdx] = tmp
                            movedAny = true
                        }
                    }
                }
                if (!movedAny) break
            }
            // v14.4 Final Adjacent Same-Video Jump-Cut Guard WITH Same-Parity Bench Refill!
            // Instead of shrinking clip count from 54 -> 44 (which caused -6.4pt durPen & drifted 25% people to 54%),
            // whenever an adjacent same-video duplicate is removed, immediately refill from unused bench of the SAME people/scenery type!
            if (peopleBias > 0.05f) {
                val usedIdsNow = finalOrdered.map { it.id }.toMutableSet()
                val usedVidsNow = finalOrdered.map { it.videoId }.toMutableSet()
                val benchPool = usable
                    .filter { it.id !in usedIdsNow && it.videoId !in usedVidsNow }
                    .sortedByDescending { seededScore(it) }
                    .toMutableList()
                var k = 1
                while (k < finalOrdered.size && finalOrdered.size > 3) {
                    val prev = finalOrdered[k - 1]
                    val cur = finalOrdered[k]
                    if (prev.videoId == cur.videoId && !cur.mustInclude && !(prev.isStepProgression && cur.isStepProgression)) {
                        val wantP = isPersonShot(cur)
                        val prevDay = prev.dayIndex
                        val prevGrp = prev.sceneGroupId
                        val nextDay = finalOrdered.getOrNull(k + 1)?.dayIndex ?: Int.MAX_VALUE
                        val nextGrp = finalOrdered.getOrNull(k + 1)?.sceneGroupId ?: Int.MAX_VALUE
                        val repIdx = benchPool.indexOfFirst { cand ->
                            isPersonShot(cand) == wantP &&
                                cand.dayIndex in min(prevDay, nextDay)..max(prevDay, nextDay) &&
                                cand.sceneGroupId in min(prevGrp, nextGrp)..max(prevGrp, nextGrp) &&
                                !isNearDup(prev, cand)
                        }.takeIf { it >= 0 } ?: benchPool.indexOfFirst { cand ->
                            isPersonShot(cand) == wantP &&
                                cand.dayIndex == prevDay &&
                                abs(cand.sceneGroupId - prevGrp) <= 1 &&
                                !isNearDup(prev, cand)
                        }
                        if (repIdx >= 0) {
                            val rep = benchPool.removeAt(repIdx)
                            usedIdsNow.add(rep.id)
                            usedVidsNow.add(rep.videoId)
                            finalOrdered[k] = rep
                            k++
                        } else {
                            finalOrdered.removeAt(k)
                        }
                    } else {
                        k++
                    }
                }
            }
        }

        val finalPeopleCnt = finalOrdered.count { isPersonShot(it) }
        val finalSceneryCnt = finalOrdered.size - finalPeopleCnt

        // Step 3: Assign meaningful 4-Act Labels aligned to real Music Chorus / Story Position
        val n = finalOrdered.size
        val chorusStartIdx = ((n * (chorusCenterFrac - 0.10f)).roundToInt()).coerceIn(1, max(1, n - 2))
        val chorusEndIdx = ((n * (chorusCenterFrac + 0.18f)).roundToInt()).coerceIn(chorusStartIdx + 1, max(chorusStartIdx + 1, n - 1))
        val acts = finalOrdered.mapIndexed { idx, _ ->
            when {
                idx == 0 && hookStyle == HookStyle.VISUAL -> "🔥 倒敘破題 Hook"
                idx == 0 -> "第1幕 開場建立"
                idx == n - 1 -> "第4幕 餘韻收尾"
                idx in chorusStartIdx..chorusEndIdx -> "第3幕 副歌高潮"
                idx < chorusStartIdx -> if (idx < (n * 0.22f).roundToInt().coerceAtLeast(1)) "第1幕 啟程" else "第2幕 探索體驗"
                else -> "第4幕 呼吸沉澱"
            }
        }

        val skeletonName = narrativeRecipeTitle(theme, hookStyle)
        val orderTag = when {
            orderBias <= 0.35f -> "嚴格順敘"
            orderBias < 0.70f -> "章節微調"
            else -> "神畫面優先"
        }
        val summary = "${theme.label} · $skeletonName(${numChapters}站·$orderTag) · 精選${n}鏡(人物${finalPeopleCnt}/風景${finalSceneryCnt})"
        return NarrativePlan(finalOrdered, acts, numChapters, summary)
    }

    /**
     * v13.0 5-Theme Micro-Narrative Cinema Grammar v2 + Pendulum People/Scenery Alternation:
     */
    private fun orderWithinChapterGrammar(
        clips: List<SelectClip>,
        theme: ContentTheme,
        scoreFn: (SelectClip) -> Float
    ): List<SelectClip> {
        if (clips.size <= 1) return clips
        val ordered = when (theme) {
            ContentTheme.FOOD_EXPLORE -> {
                clips.sortedWith(
                    compareBy<SelectClip> { c ->
                        when {
                            c.shotScale == ShotScale.WIDE || c.detectedSignText.isNotBlank() -> 0
                            c.subjectType == SubjectType.SHOP_CAFE && c.shotScale != ShotScale.CLOSE_UP -> 1
                            c.subjectType == SubjectType.FOOD_SHOP && !c.isTruePersonShot() -> 2
                            c.isTruePersonShot() && c.faceExpressionLabel.contains("笑") -> 3
                            else -> 2
                        }
                    }.thenByDescending(scoreFn)
                )
            }
            ContentTheme.FRIENDS_HANGOUT, ContentTheme.EVENT_RECORD -> {
                val wides = clips.filter { it.shotScale == ShotScale.WIDE }.sortedByDescending(scoreFn).toMutableList()
                val interactions = clips.filter { it.shotScale != ShotScale.WIDE && (it.isTruePersonShot() || it.audioSceneTag == "laughter") }.sortedByDescending(scoreFn).toMutableList()
                val brolls = clips.filter { it.shotScale != ShotScale.WIDE && !it.isTruePersonShot() && it.audioSceneTag != "laughter" }.sortedByDescending(scoreFn).toMutableList()
                val seq = mutableListOf<SelectClip>()
                if (wides.isNotEmpty()) seq.add(wides.removeAt(0))
                while (interactions.isNotEmpty() || brolls.isNotEmpty() || wides.isNotEmpty()) {
                    if (interactions.isNotEmpty()) seq.add(interactions.removeAt(0))
                    if (interactions.isNotEmpty()) seq.add(interactions.removeAt(0))
                    if (brolls.isNotEmpty()) seq.add(brolls.removeAt(0))
                    if (wides.isNotEmpty()) seq.add(wides.removeAt(0))
                }
                seq
            }
            else -> {
                val wides = clips.filter { it.shotScale == ShotScale.WIDE }.sortedByDescending(scoreFn).toMutableList()
                val mediums = clips.filter { it.shotScale == ShotScale.MEDIUM }.sortedByDescending(scoreFn).toMutableList()
                val closeups = clips.filter { it.shotScale == ShotScale.CLOSE_UP }.sortedByDescending(scoreFn).toMutableList()
                val seq = mutableListOf<SelectClip>()
                while (wides.isNotEmpty() || mediums.isNotEmpty() || closeups.isNotEmpty()) {
                    if (wides.isNotEmpty()) seq.add(wides.removeAt(0))
                    if (mediums.isNotEmpty()) seq.add(mediums.removeAt(0))
                    if (closeups.isNotEmpty()) seq.add(closeups.removeAt(0))
                }
                seq
            }
        }
        return ordered.sortedBy { if (it.lightingMood == LightingMood.NIGHT && it.captureHourOfDay !in 8..16) 1 else 0 }
    }

    private fun enforceCinematicCloser(
        list: MutableList<SelectClip>,
        theme: ContentTheme,
        peopleBias: Float,
        sameChapterOnly: Boolean = true
    ) {
        if (list.size < 4 || peopleBias >= 0.85f) return
        val last = list.lastOrNull() ?: return
        val badCloser = last.personBehaviorTag == "MASK_WALK" || last.isAwkwardExpr ||
            (last.isTruePersonShot() && last.shotScale == ShotScale.CLOSE_UP && last.storyRole != "OUTRO" && !last.faceExpressionLabel.contains("笑"))
        if (!badCloser) return
        val tailStart = max(1, list.size - 5)
        val bestTail = (tailStart until list.lastIndex)
            .filter { idx ->
                val c = list[idx]
                (!sameChapterOnly || (c.dayIndex == last.dayIndex && c.sceneGroupId == last.sceneGroupId)) &&
                    !c.isTruePersonShot() && (c.storyRole == "OUTRO" || c.shotScale == ShotScale.WIDE || c.endsWithSettle)
            }
            .maxByOrNull { idx ->
                val c = list[idx]
                editorialScore(c, theme) + (if (c.storyRole == "OUTRO") 0.35f else 0f)
            }
        if (bestTail != null) {
            val tmp = list[list.lastIndex]
            list[list.lastIndex] = list[bestTail]
            list[bestTail] = tmp
        }
    }

    private fun dedupWithinChapter(sortedDesc: List<SelectClip>): List<SelectClip> {
        val kept = mutableListOf<SelectClip>()
        for (cand in sortedDesc) {
            if (cand.mustInclude) {
                kept.add(cand)
                continue
            }
            val isDup = kept.any { prev ->
                prev.videoId == cand.videoId ||
                    (prev.semanticSig.isNotEmpty() && cand.semanticSig.isNotEmpty() && semanticDist(prev.semanticSig, cand.semanticSig) <= 0.14f)
            }
            if (!isDup) kept.add(cand)
        }
        return kept
    }

    private fun semanticDist(a: List<Float>, b: List<Float>): Float {
        val n = min(a.size, b.size)
        if (n == 0) return 1f
        if (n >= 48) {
            var dot = 0f; var na = 0f; var nb = 0f
            for (i in 0 until n) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
            return (1f - (dot / sqrt((na * nb).coerceAtLeast(1e-6f))).coerceIn(-1f, 1f)).coerceIn(0f, 1f)
        }
        var s = 0f
        for (i in 0 until n) s += abs(a[i] - b[i])
        return s / n
    }
}
