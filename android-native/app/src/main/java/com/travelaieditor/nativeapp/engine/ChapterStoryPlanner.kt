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

        // High-Value vs Low-Value People Grading (v10.0 enhanced with Face Landmarker 52-Blendshape!)
        val isProtagonist = clip.hasPeople && clip.personRole != PersonRole.PASSERBY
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
        targetDurationSec: Float = 30f
    ): NarrativePlan {
        val usable = clusteredSelects.filter { !it.excluded && it.subjectType != SubjectType.NO_SUBJECT_DEFECT }
        if (usable.isEmpty()) return NarrativePlan(emptyList(), emptyList(), 0, "無可用素材")

        val wantTotal = targetClipCount.coerceIn(3, usable.size)
        val peopleBias = peopleFocusBias.coerceIn(0f, 1f)
        val orderBias = highlightOrderBias.coerceIn(0f, 1f)
        val wantPeople = (wantTotal * peopleBias).roundToInt().coerceIn(0, wantTotal)
        val wantScenery = (wantTotal - wantPeople).coerceAtLeast(0)

        fun isPersonShot(c: SelectClip): Boolean =
            c.personRole == PersonRole.PROTAGONIST || c.personRole == PersonRole.SUPPORTING ||
                (c.hasPeople && c.personRole != PersonRole.PASSERBY)

        fun isWalkingSelfie(c: SelectClip): Boolean =
            isPersonShot(c) && (
                c.clipTopSummary.substringBefore("·").contains("邊走邊拍") ||
                    c.clipTopSummary.substringBefore("·").contains("低頭看手機") ||
                    (c.shotScale == ShotScale.CLOSE_UP && c.audioSceneTag != "laughter" && !c.hasActionPose && c.motionScore > 0.36f)
                )

        // v10.2 Project-Relative NIMA 75th-Percentile Threshold (adapts automatically to real phone footage range!)
        val nimaSorted = usable.mapNotNull { it.nimaScore10.takeIf { v -> v > 0f } }.sorted()
        val nimaP75 = if (nimaSorted.isNotEmpty()) {
            nimaSorted[((nimaSorted.size - 1) * 0.75f).roundToInt().coerceIn(0, nimaSorted.lastIndex)]
        } else 5.0f

        // v11.0 Orientation-Aware Smart Selection:
        // Prefer 9:16/3:4 clips when exporting 9:16, and 16:9/4:3 clips when exporting 16:9;
        // gracefully opens cross-orientation clips whenever matching-orientation supply is scarce!
        fun isOrientationMatch(c: SelectClip): Boolean = when (targetAspectRatio) {
            com.travelaieditor.nativeapp.model.AspectRatioMode.PORTRAIT_9_16 -> c.sourceAspectRatio <= 0.88f
            com.travelaieditor.nativeapp.model.AspectRatioMode.LANDSCAPE_16_9 -> c.sourceAspectRatio >= 1.15f
        }
        val matchingOrientCount = usable.count { isOrientationMatch(it) }
        val orientBonus = if (matchingOrientCount >= (wantTotal * 0.50f).roundToInt().coerceAtLeast(2)) 0.36f else 0.14f

        // v9.2 True Pool-Wide Material Substitution for "🎲 變奏":
        // Penalizes previously-used videoIds so variation pulls 35%-50%+ genuinely fresh bench clips instead of shuffling the same 21!
        fun seededScore(c: SelectClip): Float {
            var base = editorialScore(c, theme, nimaP75)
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
        var pickedPeopleCnt = 0
        var pickedSceneryCnt = 0

        fun tryAddClip(chIdx: Int, clip: SelectClip, enforceQuota: Boolean): Boolean {
            if (clip.videoId in usedVideoIds && !clip.mustInclude) return false
            val person = isPersonShot(clip)
            if (enforceQuota && !clip.mustInclude) {
                if (person && pickedPeopleCnt >= wantPeople) return false
                if (!person && pickedSceneryCnt >= wantScenery) return false
            }
            // Prevent >2 identical-scale walking selfies in the same chapter
            if (person && chosenByChapter[chIdx].count { isPersonShot(it) } >= max(2, basePerChapter) && peopleBias < 0.75f) {
                return false
            }
            chosenByChapter[chIdx].add(clip)
            usedVideoIds.add(clip.videoId)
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
                tryAddClip(chIdx, cand, enforceQuota = true)
            }
        }

        // Pass 1C: Fill remaining slots up to wantTotal prioritizing highest editorialScore while honoring people/scenery quota!
        val allRemaining = chaptersChrono.flatMapIndexed { chIdx, list -> list.map { chIdx to it } }
            .sortedByDescending { (_, c) -> seededScore(c) }
        for ((chIdx, cand) in allRemaining) {
            if (pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
            tryAddClip(chIdx, cand, enforceQuota = true)
        }
        // Pass 1D-1 (v9.1 True 0% People / 100% People Support):
        // If user strongly prefers scenery (<=15% people) or people (>=85%) and unique videos ran out,
        // unlock non-overlapping 2nd highlight slices (>=4.0s apart) from the preferred pool BEFORE crossing over!
        if (pickedPeopleCnt + pickedSceneryCnt < wantTotal && (peopleBias <= 0.15f || peopleBias >= 0.85f)) {
            val wantPersonOnly = peopleBias >= 0.85f
            val chosenSoFar = chosenByChapter.flatten().toMutableList()
            val secondaryCands = usable
                .filter { c -> isPersonShot(c) == wantPersonOnly && chosenSoFar.none { it.id == c.id } }
                .sortedByDescending { seededScore(it) }
            for (cand in secondaryCands) {
                if (pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
                val farEnough = chosenSoFar.filter { it.videoId == cand.videoId }.all { abs(it.inSec - cand.inSec) >= 4.0f }
                if (farEnough) {
                    val chIdx = chaptersChrono.indexOfFirst { ch -> ch.any { it.dayIndex == cand.dayIndex && it.sceneGroupId == cand.sceneGroupId } }
                        .coerceIn(0, numChapters - 1)
                    chosenByChapter[chIdx].add(cand)
                    chosenSoFar.add(cand)
                    if (isPersonShot(cand)) pickedPeopleCnt++ else pickedSceneryCnt++
                }
            }
        }
        // Pass 1D-2: Final safety fill if still short
        if (pickedPeopleCnt + pickedSceneryCnt < wantTotal) {
            for ((chIdx, cand) in allRemaining) {
                if (pickedPeopleCnt + pickedSceneryCnt >= wantTotal) break
                tryAddClip(chIdx, cand, enforceQuota = false)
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

        // Step 2: Order Strictly According to Selected Narrative Skeleton + highlightOrderBias (0%..100%)!
        val strictChronoGuard = (hookStyle == HookStyle.CHRONOLOGICAL) && orderBias < 0.70f
        val finalOrdered: MutableList<SelectClip> = when {
            hookStyle == HookStyle.MONTAGE_TEASER || orderBias >= 0.70f -> {
                val flat = chosenByChapter.flatten()
                val arranged = if (orderBias >= 0.70f && hookStyle != HookStyle.MONTAGE_TEASER) {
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
                    flat.sortedWith(
                        compareBy<SelectClip> { it.lightingMood.order }
                            .thenBy { it.colorTemp }
                            .thenBy { seededScore(it) }
                    ).toMutableList()
                }
                enforceCinematicCloser(arranged, theme, peopleBias, sameChapterOnly = false)
                arranged
            }
            else -> {
                val chapterBlocks = chosenByChapter.map { chClips ->
                    if (orderBias <= 0.35f) {
                        chClips.sortedWith(compareBy<SelectClip> { if (it.capturedAtMs > 0L) it.capturedAtMs else Long.MAX_VALUE }.thenBy { it.displayName })
                    } else {
                        orderWithinChapterGrammar(chClips, theme, ::seededScore)
                    }
                }.filter { it.isNotEmpty() }.toMutableList()

                val stitched = if (strictChronoGuard) {
                    chapterBlocks.flatten().toMutableList()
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
            val unusedScenery = usable
                .filter { !isPersonShot(it) && it.id !in chosenIds && it.videoId !in finalOrdered.map { f -> f.videoId }.toSet() }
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
                        // 1. Try local swap (+1..+3) strictly inside the SAME chapter (zero cross-chapter teleportation!)
                        val localSwapIdx = (i + 1..min(finalOrdered.lastIndex, i + 3)).firstOrNull { j ->
                            val cand = finalOrdered[j]
                            val chapterOk = !sameChapterOnly || cand.sceneGroupId == c.sceneGroupId
                            chapterOk && !(isPersonShot(cand) && cand.shotScale == ShotScale.CLOSE_UP)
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
                            c.subjectType == SubjectType.FOOD_SHOP && !c.hasPeople -> 2
                            c.hasPeople && c.faceExpressionLabel.contains("笑") -> 3
                            else -> 2
                        }
                    }.thenByDescending(scoreFn)
                )
            }
            ContentTheme.FRIENDS_HANGOUT, ContentTheme.EVENT_RECORD -> {
                val wides = clips.filter { it.shotScale == ShotScale.WIDE }.sortedByDescending(scoreFn).toMutableList()
                val interactions = clips.filter { it.shotScale != ShotScale.WIDE && (it.hasPeople || it.audioSceneTag == "laughter") }.sortedByDescending(scoreFn).toMutableList()
                val brolls = clips.filter { it.shotScale != ShotScale.WIDE && !it.hasPeople && it.audioSceneTag != "laughter" }.sortedByDescending(scoreFn).toMutableList()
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
        val last = list.last()
        val badCloser = last.hasPeople && last.shotScale == ShotScale.CLOSE_UP && last.motionScore > 0.42f
        if (!badCloser) return
        val tailStart = max(1, list.size - 4)
        val bestTail = (tailStart until list.lastIndex)
            .filter { idx ->
                val c = list[idx]
                (!sameChapterOnly || (c.dayIndex == last.dayIndex && c.sceneGroupId == last.sceneGroupId)) &&
                    !c.hasPeople && (c.shotScale == ShotScale.WIDE || c.endsWithSettle)
            }
            .maxByOrNull { editorialScore(list[it], theme) }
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
