package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.PersonRole
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
import java.util.Locale

/**
 * Single-Pass Orthogonal 5-Root Global Taxonomy Engine (v19.1):
 * - 5 independent, non-overlapping Main Roots (70 global branches) so Entity, Activity, Place,
 *   Micro-Climate, and Director Intent NEVER overwrite each other!
 * - 3-Tier Global Fallback Tree + 12 Extreme Photography Exception Shields (fake statue/screen face,
 *   drone top-down, underwater, fireworks, timelapse, macro showcase, glass ghost, tilt-up reveal,
 *   tunnel dark-to-light, dense OCR text card, letterbox/120fps slowmo, silhouette human).
 */
object RootTaxonomyEngine {

    /** v24.0 Core #2: Type-safe Root3 Place constants (prevents string typos from falling through to AMBIENT_BROLL!) */
    object Root3Const {
        const val MODERN_SKYLINE_TOWER = "MODERN_SKYLINE_TOWER"
        const val RELIGIOUS_SACRED_SITE = "RELIGIOUS_SACRED_SITE"
        const val HISTORIC_CASTLE_RUINS = "HISTORIC_CASTLE_RUINS"
        const val OLD_TOWN_COBBLESTONE = "OLD_TOWN_COBBLESTONE"
        const val DINING_CAFE_AMBIENCE = "DINING_CAFE_AMBIENCE"
        const val LOCAL_MARKET_ARCADE = "LOCAL_MARKET_ARCADE"
        const val GALLERY_INDOOR_CULTURE = "GALLERY_INDOOR_CULTURE"
        const val GENERAL_INDOOR_SPACE = "GENERAL_INDOOR_SPACE"
        const val GENERAL_OUTDOOR_SPACE = "GENERAL_OUTDOOR_SPACE"
        const val URBAN_GENERAL_STREET = "URBAN_GENERAL_STREET"
    }

    const val CLIP_ABSTENTION_THRESHOLD_PCT = 78
    const val CLIP_LANDMARK_UPGRADE_PCT = 82
    const val CLIP_MIN_MARGIN_PCT = 8

    /** v24.0 Core #2: Single Source of Truth for Human vs Scenery Ratio (eliminates 12% vs 純景純物 contradiction!) */
    fun computeUnifiedHumanRatio(
        root1Entity: String,
        faceAreaRatio: Float,
        foregroundFaceCount: Int,
        hasBackViewPose: Boolean
    ): Float {
        if (root1Entity == "NON_HUMAN_PURE") return 0f
        return kotlin.math.max(
            faceAreaRatio,
            when (root1Entity) {
                "PROTAGONIST_SOLO" -> 0.24f
                "PROTAGONIST_COUPLE" -> 0.34f
                "PROTAGONIST_GROUP", "FAMILY_KIDS_PLAY" -> 0.30f
                "PROTAGONIST_BACK_TRACK", "SILHOUETTE_HUMAN" -> 0.18f
                "PASSERBY_STREET", "CROWD_FESTIVAL", "COMPANION_CANDID", "STREET_HUMAN_HERO" -> 0.16f
                "HAND_ACTION_POV", "HANDS_POV_CRAFT" -> 0.14f
                else -> when {
                    foregroundFaceCount > 0 -> 0.12f
                    hasBackViewPose -> 0.18f
                    else -> 0f
                }
            }
        ).coerceIn(0f, 1f)
    }

    data class Root5DResult(
        val root1Entity: String,    // Protected Entity / Who (12 branches)
        val root2Activity: String,  // Global Activity / Object (16 branches)
        val root3Place: String,     // Global Place / Terrain (16 branches)
        val root4Climate: String,   // Global Light / Micro-Climate (12 branches)
        val root5Intent: String,    // Director Intent / Expression / Audio / Gate (14 branches)
        val canonicalSubject: SubjectType,
        val canonicalSubCluster: String,
        val criticScorePenalty: Float,
        val isHardRejected: Boolean,
        val isTransitExempt: Boolean,
        // v22.0 6D Universal Extensions (dual-label + camera grammar + narrative role)
        val secondarySubject: SubjectType? = null,
        val root6NarrativeRole: String = "CORE_EXPERIENCE",
        val cameraGrammarTag: String = "MEDIUM_ACTION",
        // v25.0 24-Layer Cognitive Reasoning Brain outputs
        val cognitiveTrunkId: String = "",
        val cognitiveBranchLabel: String = "",
        val secondaryTrunkLabel: String = "",
        val cognitiveReason: String = "",
        val needsUserConfirm: Boolean = false,
        val narrativeRole: String = ""
    )

    data class Signals(
        val rawLabels: List<String>,
        val clipTopSummary: String,
        val clipCriticNote: String,
        val ocrText: String,
        val faceAreaRatio: Float,
        val foregroundFaceCount: Int,
        val hasBodyPose: Boolean,
        val isBackViewPose: Boolean,
        val isSilhouetteHuman: Boolean,
        val hasHandAction: Boolean,
        val objectAreaRatio: Float,
        val isSmiling: Boolean,
        val isLaughingAudio: Boolean,
        val isAwkwardExpr: Boolean,
        val motionScore: Float,
        val panX: Float,
        val endsWithSettle: Boolean,
        val isRevealArc: Boolean,
        val meanLuma: Float,
        val lumaSpan: Float,
        val saturation: Float,
        val warmth: Float,
        val centerPop: Float,
        val blownHighlightPct: Float,
        val roiSharpness: Float,
        val captureHourOfDay: Int,
        val captureFps: Float,
        val isSilentTimelapse: Boolean,
        val shotScale: ShotScale,
        val lightingMood: LightingMood,
        val headCutRatioPostTrim: Float,
        val faceCroppedRatioPostTrim: Float,
        val halfFaceCutRatioPostTrim: Float,
        val hasGenuineVocal: Boolean,
        val audioSceneTag: String,
        // v22.2 + v23.0 6-Layer Probabilistic Evidence Fusion Signals (backward-compatible defaults)
        val clipTopSubjectName: String = "",
        val clipTopConfidence: Float = 0f,
        val personSegAreaRatio: Float = 0f,
        val clipTopDescZh: String = ""
    )

    fun classify5D(sig: Signals): Root5DResult {
        val lbls = sig.rawLabels.map { it.lowercase(Locale.US) }.toSet()
        val lblStr = lbls.joinToString(" ")
        // v23.0 Layer 1 Top-1 Sovereignty: NEVER scan concatenated Top-2/Top-3 summary equally!
        // Only trust Top-1 dominant CLIP concept (and Top-2 ONLY if within 12% of Top-1) so a weak #3 ("串炸") or #2 ("46% 御守")
        // NEVER overrides a decisive Top-1 ("99% 日本商店街入口鐵牌樓" or "72% 神社雙手合十虔誠參拜")!
        val clipParts = sig.clipTopSummary.split(" · ").filter { it.isNotBlank() }
        val clipTop1Raw = sig.clipTopDescZh.ifBlank { clipParts.firstOrNull().orEmpty() }
        val top1Pct = Regex("""\((\d+)%\)""").find(clipParts.getOrNull(0).orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: (sig.clipTopConfidence * 100f).toInt()
        val top2Part = clipParts.getOrNull(1).orEmpty()
        val top2Pct = Regex("""\((\d+)%\)""").find(top2Part)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val clip = if (top2Part.isNotBlank() && top2Pct >= 60 && (top1Pct - top2Pct) <= 12) {
            "$clipTop1Raw · $top2Part"
        } else {
            clipTop1Raw
        }
        val ocr = sig.ocrText.lowercase(Locale.US)

        // v22.1 Word-boundary matcher at TOP of classify5D so short tokens ("cat" in "vacation",
        // "pet" in "carpet", "ice" in "rice", "star" in "restaurant", "spa" in "space", "ski" in "skin") NEVER false-match!
        val lblTokens = Regex("[a-z0-9]+").findAll(lblStr).map { it.value }.toSet()
        fun hasWord(w: String): Boolean = if (' ' in w) lblStr.contains(w) else w in lblTokens

        // v22.1 Core Semantic Guards (Iconic Landmarks / Souvenirs / Explicit Transit)
        val clipIsIconicLandmarkOrWater = clip.contains("鳥居") || clip.contains("神社") || clip.contains("古寺") ||
            clip.contains("天守閣") || clip.contains("城堡") || clip.contains("河畔") || clip.contains("鴨川") ||
            clip.contains("跳石") || clip.contains("海岸") || clip.contains("沙灘") || clip.contains("瀑布") ||
            clip.contains("展望台") || clip.contains("通天閣") || clip.contains("二年坂") || clip.contains("三年坂")
        val clipIsSouvenirOrDaruma = clip.contains("伴手禮") || clip.contains("達摩") || clip.contains("招財貓") ||
            clip.contains("御守") || clip.contains("繪馬") || clip.contains("藥妝") || clip.contains("紀念品") ||
            clip.contains("文創") || clip.contains("市集")
        val clipIsExplicitTransit = clip.contains("電車") || clip.contains("鐵道") || clip.contains("新幹線") ||
            clip.contains("纜車") || clip.contains("航程") || clip.contains("機場") || clip.contains("地鐵") ||
            clip.contains("車窗") || clip.contains("自駕") || clip.contains("搭船") || clip.contains("渡輪")

        // === 12 Extreme Exception Detectors ===
        val isFakeStatueOrScreenFace = (hasWord("statue") || hasWord("sculpture") || hasWord("painting") ||
            hasWord("billboard") || hasWord("poster") || hasWord("screen") || hasWord("monitor")) &&
            !sig.isSmiling && !sig.hasHandAction
        val isUnderwater = hasWord("underwater") || hasWord("coral") || hasWord("fish") || hasWord("aquarium") || hasWord("scuba")
        val isFireworksOrStage = sig.meanLuma <= 0.34f && sig.saturation >= 0.42f
        // v22.0 Extreme Global & Daily-Life Exemptions (Snow/Glacier, Aurora Night Sky, Steam/Mist Food/Onsen, Ticket/Sign Bridge)
        val isSnowAlpine = sig.meanLuma >= 0.72f && sig.saturation <= 0.22f && (
            hasWord("snow") || hasWord("ski") || hasWord("skiing") || hasWord("glacier") || hasWord("ice") ||
                clip.contains("雪") || clip.contains("冰川") || clip.contains("滑雪")
        )
        val isAuroraNightSky = sig.meanLuma <= 0.32f && sig.saturation >= 0.34f && (
            hasWord("aurora") || hasWord("sky") || hasWord("star") || hasWord("stars") || hasWord("night") ||
                clip.contains("極光") || clip.contains("星空") || clip.contains("銀河")
        )
        val isSteamMistFood = (clip.contains("拉麵") || clip.contains("火鍋") || clip.contains("咖啡") || clip.contains("溫泉") || clip.contains("料理") || clip.contains("煎") || clip.contains("湯")) &&
            sig.saturation <= 0.34f
        val isDenseTextCard = sig.ocrText.length >= 10 && sig.motionScore <= 0.28f && sig.faceAreaRatio < 0.015f
        val isTicketOrSignBridge = (sig.ocrText.length in 3..40 || clip.contains("招牌") || clip.contains("門票") || clip.contains("車站") || clip.contains("菜單")) &&
            sig.faceAreaRatio < 0.018f && sig.motionScore <= 0.36f
        val isMacroShowcase = sig.objectAreaRatio >= 0.65f && sig.roiSharpness >= 0.30f && sig.motionScore <= 0.26f && sig.faceAreaRatio < 0.015f
        val isTunnelOrDarkReveal = sig.lumaSpan >= 0.40f && !sig.isSilentTimelapse
        val isSuperSlowMo = sig.captureFps >= 100f

        val realFgFaceRatio = if (isFakeStatueOrScreenFace) 0f else sig.faceAreaRatio
        val realFgFaceCount = if (isFakeStatueOrScreenFace) 0 else sig.foregroundFaceCount

        // === ROOT 1: Protected Entity / Who (12 Global Branches) ===
        // v22.1 Fixed: NEVER match bare "鳥" (千本鳥居) or "馬" (繪馬/馬路) or substring "cat" (vacation) / "pet" (carpet)!
        val clipHasAnimalConcept = (!clip.contains("招財貓") && (clip.contains("貓咪") || clip.contains("小貓") || clip.contains("貓咖啡"))) ||
            clip.contains("柴犬") || clip.contains("狗狗") || clip.contains("小狗") || clip.contains("小鹿") || clip.contains("奈良鹿") ||
            clip.contains("飛鳥") || clip.contains("海鷗") || clip.contains("鴿子") || clip.contains("鴨子") || clip.contains("天鵝") ||
            clip.contains("動物") || clip.contains("水族") || clip.contains("海豚") || clip.contains("寵物") || clip.contains("騎馬")
        val clipIsGalleryOrFlatArt = clip.contains("美術館") || clip.contains("展覽") || clip.contains("畫作") ||
            clip.contains("teamlab") || clip.contains("博物館") ||
            Regex("([¥￥$€£]|nt\\$|円)\\s*\\d{2,6}", RegexOption.IGNORE_CASE).containsMatchIn(sig.ocrText)
        val clipIsStrongScenicOrStreet = clipIsIconicLandmarkOrWater || clipIsSouvenirOrDaruma || clipIsGalleryOrFlatArt ||
            clip.contains("步道") || clip.contains("夜景") || clip.contains("商店街") ||
            clip.contains("建築") || clip.contains("街道") || clip.contains("運河") ||
            clip.contains("雪頂") || clip.contains("雪山") || clip.contains("山岳") || clip.contains("富士") ||
            clip.contains("全景") || clip.contains("湖") || clip.contains("海")
        // v25.0 Real-Animal 3-Lock Gate: NEVER fire inside Art Gallery / 2D Flat Art or Wide Scenic Vistas without strong CLIP animal consensus!
        val hasAnimalLbl = !clipIsGalleryOrFlatArt && !(clipIsStrongScenicOrStreet && !clipHasAnimalConcept) &&
            !(sig.shotScale == ShotScale.WIDE && !clipHasAnimalConcept) && (
            hasWord("cat") || hasWord("cats") || hasWord("kitten") || hasWord("dog") || hasWord("dogs") || hasWord("puppy") ||
                hasWord("deer") || hasWord("bird") || hasWord("birds") || hasWord("animal") || hasWord("horse") ||
                hasWord("wildlife") || hasWord("pet") || hasWord("pets") || clipHasAnimalConcept
        )
        val hasMarineLbl = !(clipIsStrongScenicOrStreet && !clipHasAnimalConcept) && (
            isUnderwater || hasWord("dolphin") || hasWord("turtle") || hasWord("whale")
        )
        val hasCrowdLbl = hasWord("crowd") || hasWord("audience") || hasWord("festival") || hasWord("parade")
        val hasPerformerLbl = hasWord("musician") || hasWord("dance") || hasWord("dancer") || hasWord("chef") || hasWord("concert") || hasWord("stage")
        val hasMlHuman = !isFakeStatueOrScreenFace && (
            hasWord("person") || hasWord("people") || hasWord("selfie") || hasWord("portrait") || hasWord("smile")
        )

        // v22.2 Layer 1: CLIP Visual-Semantic Authority (20-frame average embedding sovereignty)
        val clipAuthoritativeSubject: SubjectType? = if (sig.clipTopConfidence >= 0.72f && sig.clipTopSubjectName.isNotBlank()) {
            runCatching { SubjectType.valueOf(sig.clipTopSubjectName) }.getOrNull()
        } else null
        val clipAuthIsScenicOrLandmark = clipAuthoritativeSubject in setOf(
            SubjectType.ARCHITECTURE_LANDMARK, SubjectType.NATURE_WATER, SubjectType.NATURE_SCENERY,
            SubjectType.CRAFT_SOUVENIR, SubjectType.SHOP_CAFE, SubjectType.HOTEL_STAY
        )

        // v22.2 Layer 2: Multi-Sensor Human Fusion (Face + BodyPose + PersonSegmenter + CLIP Selfie)
        // Solves bucket-hat / mask / side-profile protagonists whose face box is < 2% yet clearly occupy the foreground!
        val clipHasSelfieOrProtagonist = clip.contains("自拍") || clip.contains("主角") || clip.contains("情侶") ||
            clip.contains("雙人") || clip.contains("合照") || clip.contains("微笑") || clip.contains("回眸") ||
            clip.contains("參拜") || clip.contains("抽籤") || clip.contains("體驗") ||
            (clip.contains("旅人") && !clip.contains("路人"))
        val humanPresenceScore = (
            (if (realFgFaceRatio >= 0.020f) 0.55f else realFgFaceRatio * 20f) +
                (if (sig.hasBodyPose) 0.28f else 0f) +
                (if (sig.personSegAreaRatio >= 0.18f) 0.25f else sig.personSegAreaRatio) +
                (if (hasMlHuman) 0.18f else 0f) +
                (if (clipHasSelfieOrProtagonist) 0.30f else 0f)
            ).coerceIn(0f, 1f)
        val hasOccludedHumanHero = !isFakeStatueOrScreenFace && !clipIsSouvenirOrDaruma && !clipIsIconicLandmarkOrWater && (
            humanPresenceScore >= 0.55f ||
                (clipHasSelfieOrProtagonist && (sig.hasBodyPose || hasMlHuman || sig.personSegAreaRatio >= 0.14f || realFgFaceRatio >= 0.005f)) ||
                (sig.hasBodyPose && hasMlHuman && sig.personSegAreaRatio >= 0.20f && sig.shotScale != ShotScale.WIDE)
        )

        val isKidsFamily = (hasWord("child") || hasWord("toddler") || hasWord("baby") || hasWord("kid") ||
            clip.contains("親子") || clip.contains("小孩") || clip.contains("寶寶")) && realFgFaceRatio >= 0.015f
        val isHandsPovCraft = sig.hasHandAction && realFgFaceRatio < 0.022f && sig.objectAreaRatio >= 0.18f &&
            !clipIsIconicLandmarkOrWater && !hasOccludedHumanHero && !clipHasSelfieOrProtagonist

        val root1 = when {
            isKidsFamily -> "FAMILY_KIDS_PLAY"
            realFgFaceCount >= 3 -> "PROTAGONIST_GROUP"
            realFgFaceCount == 2 && realFgFaceRatio >= 0.020f -> "PROTAGONIST_COUPLE"
            realFgFaceRatio >= 0.020f -> "PROTAGONIST_SOLO"
            hasOccludedHumanHero -> if (realFgFaceCount >= 2 || clip.contains("雙人") || clip.contains("情侶")) "PROTAGONIST_COUPLE" else "PROTAGONIST_SOLO"
            sig.isSilhouetteHuman && !isFakeStatueOrScreenFace -> "SILHOUETTE_HUMAN"
            hasMarineLbl -> "ANIMAL_MARINE_AQUATIC"
            hasAnimalLbl && !clipAuthIsScenicOrLandmark -> if (hasWord("cat") || hasWord("cats") || hasWord("kitten") || hasWord("dog") || hasWord("dogs") || hasWord("puppy") || hasWord("pet") || hasWord("pets") || clip.contains("貓咪") || clip.contains("柴犬") || clip.contains("狗狗") || clip.contains("寵物")) "PET_DAILY_COMPANION" else "ANIMAL_WILD_SAFARI"
            hasPerformerLbl -> "ARTISAN_PERFORMER"
            isHandsPovCraft -> "HANDS_POV_CRAFT"
            sig.isBackViewPose && (sig.hasBodyPose || hasMlHuman || clip.contains("背影")) -> "PROTAGONIST_BACK_TRACK"
            hasMlHuman && !clipIsSouvenirOrDaruma && sig.objectAreaRatio in 0.12f..0.65f && sig.shotScale != ShotScale.WIDE -> "STREET_HUMAN_HERO"
            hasCrowdLbl && realFgFaceRatio < 0.020f -> "CROWD_FESTIVAL"
            isMacroShowcase -> "OBJECT_HERO_MACRO"
            sig.isBackViewPose -> "PROTAGONIST_BACK_TRACK"
            else -> "NON_HUMAN_PURE"
        }

        // === ROOT 2: Global Activity / Food / Transit / Object (Expanded v20.0 Coverage) ===
        // v22.2 CLIP Food Concept & Archway/Landmark Sovereignty (evaluated FIRST so iron archways with ML Kit "grill" NEVER become FOOD_GRILL!)
        val clipHasFoodConcept = clip.contains("美食") || clip.contains("小吃") || clip.contains("章魚燒") || clip.contains("拉麵") ||
            clip.contains("燒肉") || clip.contains("串炸") || clip.contains("壽司") || clip.contains("甜點") || clip.contains("咖啡") ||
            clip.contains("料理") || clip.contains("餐") || clip.contains("麵") || clip.contains("飯") || clip.contains("海鮮") ||
            clip.contains("麵包") || clip.contains("抹茶") || clip.contains("蛋糕") || clip.contains("飲料") || clip.contains("酒")
        val clipIsStreetArchwayOrLandmark = clipIsIconicLandmarkOrWater || clip.contains("商店街入口") || clip.contains("商店街與拱廊") ||
            clip.contains("鐵牌樓") || clip.contains("新世界") || clip.contains("老街")
        val allowMlFood = !((clipAuthIsScenicOrLandmark || clipIsStreetArchwayOrLandmark) && !clipHasFoodConcept)

        val isFoodHot = clip.contains("拉麵") || clip.contains("烏龍麵") || clip.contains("河粉") || clip.contains("牛肉麵") || clip.contains("火鍋") || clip.contains("湯") || clip.contains("小籠包") ||
            (allowMlFood && (hasWord("soup") || hasWord("noodle") || hasWord("noodles") || hasWord("ramen") || hasWord("curry") || hasWord("stew") || hasWord("rice")))
        // v22.2 Fixed: NEVER trigger on bare ML Kit "grill" (matches iron archways, gates, car grilles!) without food corroboration!
        val isFoodGrill = clip.contains("燒肉") || clip.contains("串炸") || clip.contains("烤") ||
            (allowMlFood && (hasWord("steak") || hasWord("barbecue") || hasWord("bbq") || hasWord("kebab") || hasWord("meat") ||
                (hasWord("grill") && (hasWord("food") || hasWord("dish") || hasWord("meal") || hasWord("cuisine")))))
        val isFoodSeafood = clip.contains("海鮮") || clip.contains("壽司") ||
            (allowMlFood && (hasWord("sushi") || hasWord("seafood") || hasWord("sashimi") || hasWord("crab")))
        val isFoodBakeryPasta = clip.contains("麵包") || clip.contains("早午餐") || clip.contains("義大利麵") ||
            (allowMlFood && (hasWord("bread") || hasWord("pasta") || hasWord("pizza") || hasWord("burger") || hasWord("brunch") || hasWord("sandwich") || hasWord("pastry")))
        val isFoodDessertDrink = clip.contains("咖啡") || clip.contains("甜點") || clip.contains("抹茶") || clip.contains("和菓子") || clip.contains("聖代") || clip.contains("霜淇淋") || clip.contains("珍珠奶茶") ||
            (allowMlFood && (hasWord("dessert") || hasWord("cake") || hasWord("ice cream") || hasWord("coffee") || hasWord("tea") || hasWord("drink") || hasWord("beverage")))
        val isFoodStreet = clip.contains("美食") || clip.contains("小吃") || clip.contains("章魚燒") ||
            (allowMlFood && (hasWord("snack") || hasWord("food") || hasWord("dish") || hasWord("cuisine") || hasWord("meal")))
        val isToast = clip.contains("乾杯") || clip.contains("舉杯") || (hasWord("wine") && sig.hasHandAction)
        val isRail = hasWord("train") || hasWord("railway") || hasWord("subway") || hasWord("tram") || hasWord("locomotive") || clip.contains("電車") || clip.contains("鐵道")
        val isRoadVehicle = hasWord("car") || hasWord("vehicle") || hasWord("bus") || hasWord("windshield") || hasWord("bicycle") || hasWord("motorcycle")
        val isAirSeaCable = hasWord("airplane") || hasWord("aircraft") || hasWord("boat") || hasWord("ship") || hasWord("ferry") || hasWord("gondola") || hasWord("cable car") || hasWord("balloon") || clip.contains("纜車") || clip.contains("航程")
        val isWorshipRitual = clip.contains("參拜") || clip.contains("祈福") || clip.contains("達摩") || clip.contains("御守") || hasWord("temple") || hasWord("shrine") || hasWord("church")
        val isMuseumCraft = hasWord("museum") || hasWord("art") || hasWord("souvenir") || hasWord("gift") || hasWord("shop") || hasWord("store") || clip.contains("伴手禮") || clip.contains("開箱") || clip.contains("市集") || clip.contains("文創")
        // v22.0 Daily-Life + Global-Travel Activity Detectors
        val isCookingBaking = hasWord("cooking") || hasWord("kitchen") || hasWord("pan") || hasWord("baking") || clip.contains("下廚") || clip.contains("烘焙") || clip.contains("料理") || clip.contains("手沖")
        val isWorkStudyDesk = hasWord("laptop") || hasWord("desk") || hasWord("computer") || hasWord("notebook") || hasWord("reading") || hasWord("book") || clip.contains("工作") || clip.contains("讀書") || clip.contains("書桌")
        val isUnboxingHaul = (hasWord("box") || hasWord("package") || hasWord("unboxing") || clip.contains("開箱") || clip.contains("戰利品")) && (sig.hasHandAction || isMacroShowcase)
        val isFitnessSport = hasWord("gym") || hasWord("fitness") || hasWord("workout") || hasWord("running") || hasWord("basketball") || hasWord("tennis") || hasWord("badminton") || hasWord("yoga") || clip.contains("運動") || clip.contains("健身")
        val isCampingPicnic = hasWord("camping") || hasWord("tent") || hasWord("campfire") || hasWord("picnic") || clip.contains("露營") || clip.contains("野餐")
        val isCelebrationParty = hasWord("birthday") || hasWord("party") || hasWord("wedding") || hasWord("candle") || hasWord("fireworks") || clip.contains("生日") || clip.contains("慶生") || clip.contains("煙火")
        val isThemeParkRide = hasWord("roller coaster") || hasWord("amusement") || hasWord("ferris wheel") || hasWord("carousel") || clip.contains("樂園") || clip.contains("遊樂") || clip.contains("迪士尼") || clip.contains("環球")
        val isWaterSportDive = isUnderwater || hasWord("surf") || hasWord("kayak") || hasWord("snorkel") || hasWord("diving") || clip.contains("浮潛") || clip.contains("衝浪")
        val isWinterSnowPlay = hasWord("ski") || hasWord("skiing") || hasWord("snowboard") || hasWord("sled") || clip.contains("滑雪") || clip.contains("玩雪")
        // v22.1 Fixed: NEVER label fast indoor/Torii pans as OUTDOOR_ADVENTURE; use strict word boundaries for hiking/climb/spa!
        val isAdventure = hasWord("hiking") || hasWord("hike") || hasWord("climbing") || hasWord("climb") ||
            hasWord("trekking") || clip.contains("健行") || clip.contains("登山") || clip.contains("攀岩")
        val isStayRelax = hasWord("hotel") || hasWord("resort") || hasWord("pool") || hasWord("bed") || hasWord("spa") ||
            clip.contains("溫泉") || clip.contains("飯店") || clip.contains("民宿")

        val isCouplePlayful = (root1 == "PROTAGONIST_COUPLE" || root1 == "PROTAGONIST_GROUP" || root1 == "FAMILY_KIDS_PLAY") &&
            (sig.isSmiling || sig.isLaughingAudio || sig.hasHandAction || sig.motionScore >= 0.25f)

        val root2 = when {
            isCelebrationParty -> "CELEBRATION_PARTY"
            isToast -> "DRINK_TOAST_NIGHTLIFE"
            isCookingBaking -> "COOKING_BAKING"
            isFoodHot -> "FOOD_WARM_BOWL_SOUP"
            isFoodGrill -> "FOOD_GRILL_STEAK_BBQ"
            isFoodSeafood -> "FOOD_SEAFOOD_FRESH"
            isFoodBakeryPasta -> "FOOD_BAKERY_PASTA_CAFE"
            isFoodDessertDrink -> "FOOD_DESSERT_BEVERAGE"
            // v22.1 Daruma/Souvenir/Omamori shop guard BEFORE isFoodStreet so souvenir stalls never become Food!
            clipIsSouvenirOrDaruma && !isFoodHot && !isFoodGrill && !isFoodSeafood -> "MUSEUM_ART_CRAFT"
            isFoodStreet -> "FOOD_STREET_SNACK_MARKET"
            isUnboxingHaul -> "UNBOXING_HAUL"
            isWorkStudyDesk -> "WORK_STUDY_DESK"
            isFitnessSport -> "FITNESS_SPORT"
            isCampingPicnic -> "CAMPING_PICNIC"
            isThemeParkRide -> "THEME_PARK_RIDE"
            isWaterSportDive -> "WATER_SPORT_DIVE"
            isWinterSnowPlay -> "WINTER_SNOW_PLAY"
            sig.hasHandAction && realFgFaceRatio < 0.03f && !clipIsIconicLandmarkOrWater && !hasOccludedHumanHero && !clipHasSelfieOrProtagonist -> "POV_HAND_OBJECT"
            isCouplePlayful -> "PLAYFUL_INTERACTION"
            isAirSeaCable && (!clipIsIconicLandmarkOrWater || clipIsExplicitTransit) -> "TRANSIT_AIR_SEA_CABLE"
            isRail -> "TRANSIT_RAIL_TRAM"
            // v22.1 Iconic Landmark/River Veto: passing cars in front of Heian Shrine Torii or Kamogawa NEVER hijack to Transit!
            isRoadVehicle && (!clipIsIconicLandmarkOrWater && !clipIsStreetArchwayOrLandmark || clipIsExplicitTransit) && (root1 == "NON_HUMAN_PURE" || realFgFaceRatio < 0.025f) -> "TRANSIT_ROAD_SCENIC"
            isAdventure -> "OUTDOOR_ADVENTURE"
            isWorshipRitual -> "CULTURE_HERITAGE_RITUAL"
            isMuseumCraft -> "MUSEUM_ART_CRAFT"
            isStayRelax -> "STAY_WELLNESS_CHILL"
            else -> "WALKING_EXPLORE"
        }

        // === ROOT 3: Global Place / Terrain (16 Global Branches + Attribute Fallback) ===
        val root3 = when {
            isUnderwater || hasWord("ocean") || hasWord("beach") || hasWord("coast") || hasWord("sea") || clip.contains("海岸") || clip.contains("沙灘") || clip.contains("大海") -> "OCEAN_ISLAND_COAST"
            hasWord("river") || hasWord("lake") || hasWord("waterfall") || hasWord("canal") || clip.contains("河") || clip.contains("湖") || clip.contains("鴨川") || clip.contains("瀑布") -> "RIVER_WATERFALL_LAKE"
            // v22.1 Sacred shrines & historic old-towns take precedence over generic background mountain/hill labels!
            hasWord("cathedral") || hasWord("church") || hasWord("mosque") || hasWord("shrine") || hasWord("temple") || clip.contains("神社") || clip.contains("鳥居") || clip.contains("古寺") || ocr.contains("神社") || ocr.contains("cathedral") -> "RELIGIOUS_SACRED_SITE"
            hasWord("castle") || hasWord("palace") || hasWord("ruin") || hasWord("monument") || clip.contains("城堡") || clip.contains("天守閣") -> "HISTORIC_CASTLE_RUINS"
            clip.contains("老街") || clip.contains("町家") || clip.contains("二年坂") || clip.contains("三年坂") || hasWord("alley") -> "OLD_TOWN_COBBLESTONE"
            isSnowAlpine || hasWord("glacier") || hasWord("snow") || hasWord("volcano") || clip.contains("富士山") || clip.contains("雪山") -> "ALPINE_MOUNTAIN_GLACIER"
            hasWord("desert") || hasWord("canyon") || hasWord("dune") || hasWord("sand") -> "CANYON_DESERT_DUNES"
            hasWord("flower") || hasWord("blossom") || hasWord("sakura") || hasWord("maple") || hasWord("garden") || clip.contains("櫻花") || clip.contains("楓") || clip.contains("花景") -> "SEASONAL_BOTANICAL"
            hasWord("forest") || hasWord("woodland") || hasWord("bamboo") || hasWord("jungle") || (hasWord("tree") && !hasWord("building") && !hasWord("street")) -> "FOREST_WOODLAND_TRAIL"
            hasWord("mountain") || hasWord("hill") || clip.contains("山岳") || clip.contains("山林") -> "MOUNTAIN_HILL_TRAIL"
            // v24.1 Physical Evidence Gate for Transit Hubs: require concrete rail/platform/airport evidence or >=78% CLIP confidence!
            ((hasWord("station") || hasWord("airport") || hasWord("harbor") || hasWord("platform") || hasWord("subway")) &&
                (top1Pct >= CLIP_ABSTENTION_THRESHOLD_PCT || hasWord("train") || hasWord("rail") || hasWord("airplane"))) -> "TRANSIT_HUB_STATION"
            // v24.0 Core #2 Physical Evidence Gate: require >=78% CLIP confidence OR concrete food/cup/table evidence!
            (hasWord("food") || hasWord("drink") || hasWord("coffee") || hasWord("cup") || hasWord("meal") || hasWord("dish") ||
                ((hasWord("cafe") || hasWord("restaurant") || hasWord("bistro") || hasWord("bar") || clip.contains("咖啡") || clip.contains("居酒屋")) &&
                    (top1Pct >= CLIP_ABSTENTION_THRESHOLD_PCT && (top2Pct == 0 || (top1Pct - top2Pct) >= CLIP_MIN_MARGIN_PCT)))) -> Root3Const.DINING_CAFE_AMBIENCE
            (clip.contains("鐵牌樓") || clip.contains("通天閣") || clip.contains("新世界鐵塔") || clip.contains("商店街入口")) -> Root3Const.MODERN_SKYLINE_TOWER
            hasWord("market") || hasWord("bazaar") || hasWord("mall") || hasWord("arcade") || clip.contains("商店街") || clip.contains("市集") || clip.contains("夜市") -> "LOCAL_MARKET_ARCADE"
            hasWord("museum") || hasWord("gallery") || hasWord("library") -> "GALLERY_INDOOR_CULTURE"
            hasWord("kitchen") || hasWord("living room") || hasWord("sofa") || hasWord("couch") || hasWord("home") || clip.contains("居家") || clip.contains("客廳") || clip.contains("廚房") -> "HOME_KITCHEN_LIVING"
            hasWord("gym") || hasWord("stadium") || hasWord("court") || hasWord("studio") || clip.contains("健身房") || clip.contains("球場") -> "GYM_COURT_STUDIO"
            hasWord("plaza") || hasWord("fountain") || clip.contains("歐式") || clip.contains("廣場") -> "EURO_PLAZA_CATHEDRAL"
            hasWord("park") || hasWord("playground") || clip.contains("公園") -> "PARK_NEIGHBORHOOD"
            hasWord("hotel") || hasWord("resort") || hasWord("room") || hasWord("interior") || clip.contains("住宿") -> "RESORT_STAY_INTERIOR"
            sig.lightingMood == LightingMood.NIGHT && (hasWord("neon") || hasWord("city") || hasWord("street") || isFireworksOrStage || isAuroraNightSky) -> "NEON_NIGHT_DISTRICT"
            hasWord("skyscraper") || hasWord("tower") || hasWord("bridge") || hasWord("skyline") || clip.contains("展望台") || clip.contains("通天閣") -> "MODERN_SKYLINE_TOWER"
            sig.lightingMood == LightingMood.INDOOR_WARM || hasWord("window") || hasWord("glass") || hasWord("building interior") -> Root3Const.GENERAL_INDOOR_SPACE
            else -> Root3Const.URBAN_GENERAL_STREET
        }

        // === ROOT 4: Global Light & Micro-Climate (12 Global Branches) ===
        val root4 = when {
            sig.lightingMood == LightingMood.NIGHT || (sig.captureHourOfDay >= 18 || sig.captureHourOfDay in 0..4) && sig.meanLuma <= 0.50f ->
                if (sig.saturation >= 0.36f || isFireworksOrStage) "NEON_URBAN_NIGHT" else "MOODY_QUIET_NIGHT"
            sig.meanLuma >= 0.76f && sig.saturation <= 0.15f -> "SNOW_POLAR_HIGHKEY"
            sig.lightingMood == LightingMood.GOLDEN_HOUR && sig.captureHourOfDay !in 9..15 -> "GOLDEN_SUNRISE_SUNSET"
            sig.warmth <= -0.05f && sig.meanLuma in 0.22f..0.46f && !isUnderwater -> "BLUE_HOUR_TWILIGHT"
            sig.lightingMood == LightingMood.INDOOR_WARM -> "WARM_COZY_INDOOR"
            sig.saturation <= 0.11f && sig.meanLuma in 0.30f..0.48f && sig.centerPop < 0.48f && sig.warmth < 0.01f -> "RAIN_STORMY_WET"
            sig.saturation in 0.12f..0.24f && sig.meanLuma in 0.34f..0.62f && sig.blownHighlightPct in 0.03f..0.28f -> "OVERCAST_SUNBREAK"
            sig.saturation <= 0.20f && sig.centerPop < 0.45f && (root2.startsWith("FOOD_") || root3 == "FOREST_WOODLAND_TRAIL") -> "MIST_FOG_STEAM"
            sig.meanLuma >= 0.60f && sig.saturation >= 0.34f -> "CLEAR_TROPICAL_BRIGHT"
            sig.meanLuma >= 0.56f && sig.saturation <= 0.26f -> "BACKLIT_AIRY_GLOW"
            else -> "CRISP_ALPINE_DAYLIGHT"
        }

        // === Negative Critic Score Penalty (Directly links Critic Note -> Score & Gate!) ===
        // v20.0 Full coverage of all 12 AESTHETIC_CRITIC_NEG concepts from clip_concepts.tsv
        val criticPen = when {
            sig.clipCriticNote.contains("誤拍地板") || sig.clipCriticNote.contains("手指包包遮住") || sig.clipCriticNote.contains("嚴重手震") -> 0.22f
            sig.clipCriticNote.contains("低頭滑手機") || sig.clipCriticNote.contains("呆滯無神") -> 0.18f
            sig.clipCriticNote.contains("嚴重歪斜") || sig.clipCriticNote.contains("切頭") -> 0.18f
            sig.clipCriticNote.contains("歪嘴") || sig.clipCriticNote.contains("閉眼") -> 0.16f
            sig.clipCriticNote.contains("慘白過曝") -> if (sig.blownHighlightPct >= 0.22f) 0.16f else 0.06f
            sig.clipCriticNote.contains("陰暗混濁噪點") || sig.clipCriticNote.contains("凌亂吃剩餐桌") || sig.clipCriticNote.contains("空白水泥牆柱") -> 0.14f
            sig.clipCriticNote.contains("雜亂") || sig.clipCriticNote.contains("人頭海") || sig.clipCriticNote.contains("路人黑外套") -> 0.12f
            else -> 0f
        }

        // === Post-Trim Hard Redline Gate (Evaluated STRICTLY AFTER Stage 4 Trim!) ===
        // v22.0 Walking-Vlog + Lively Kids/Pets Exemption + Snow/Aurora/Steam Blown-Highlight Exemption!
        val isVividKidsOrPet = root1 == "FAMILY_KIDS_PLAY" || root1 == "PET_DAILY_COMPANION"
        val isIntactVlogProtagonist = (root1.startsWith("PROTAGONIST") || isVividKidsOrPet) && !sig.isAwkwardExpr &&
            sig.faceCroppedRatioPostTrim < (if (isVividKidsOrPet) 0.50f else 0.42f) &&
            sig.halfFaceCutRatioPostTrim < (if (isVividKidsOrPet) 0.34f else 0.28f)
        val headCutLimit = if (isIntactVlogProtagonist) 0.74f else 0.45f
        val isSevereFraming = sig.headCutRatioPostTrim >= headCutLimit ||
            sig.faceCroppedRatioPostTrim >= (if (isVividKidsOrPet) 0.52f else 0.42f) ||
            sig.halfFaceCutRatioPostTrim >= (if (isVividKidsOrPet) 0.35f else 0.28f)
        val isSevereBlown = sig.blownHighlightPct >= 0.55f && !isFireworksOrStage && !isSnowAlpine && !isAuroraNightSky && !isSteamMistFood
        val isHardReject = isSevereFraming || isSevereBlown

        // === Foreground Interaction Transit Exemption ===
        val isTransitExempt = (root1 == "PROTAGONIST_COUPLE" || root1 == "PROTAGONIST_GROUP" || root1 == "PROTAGONIST_SOLO") &&
            (sig.isSmiling || sig.isLaughingAudio || root2 == "PLAYFUL_INTERACTION")

        // === ROOT 5: Director Intent / Expression / Audio / Gate (14 Branches) ===
        val isAsmrAudio = sig.audioSceneTag == "nature" || isUnderwater || root2 == "TRANSIT_RAIL_TRAM" || root2 == "FOOD_GRILL_STEAK_BBQ"
        val root5 = when {
            isHardReject -> "GATE_REJECT_REDLINE"
            sig.isAwkwardExpr || sig.clipCriticNote.contains("低頭滑手機") -> "EXPR_NEGATIVE_PHONE_BLINK"
            isDenseTextCard || isMacroShowcase || root2.startsWith("FOOD_") || root2 == "POV_HAND_OBJECT" -> "INTENT_SHOWCASE_HOLD"
            sig.isRevealArc || isTunnelOrDarkReveal -> "INTENT_REVEAL_PUSH"
            (root1.startsWith("PROTAGONIST") && (sig.isSmiling || sig.isLaughingAudio)) -> "EXPR_JOY_LAUGH_SMILE"
            root2 == "PLAYFUL_INTERACTION" -> "EXPR_PLAYFUL_SURPRISE"
            sig.hasGenuineVocal || isAsmrAudio -> if (sig.hasGenuineVocal) "AUDIO_VOCAL_CLEAR" else "AUDIO_GLOBAL_ASMR"
            root2.startsWith("TRANSIT_") && !isTransitExempt -> "INTENT_TRANSIT_BRIDGE"
            sig.shotScale == ShotScale.WIDE && root1 == "NON_HUMAN_PURE" && sig.motionScore <= 0.32f -> "INTENT_ESTABLISH_VISTA"
            kotlin.math.abs(sig.panX) >= 0.28f && sig.objectAreaRatio in 0.10f..0.55f -> "INTENT_ORBIT_HERO"
            sig.motionScore >= 0.38f && !sig.isSilentTimelapse -> "INTENT_FOLLOW_TRACK"
            isSuperSlowMo || sig.endsWithSettle -> "INTENT_HOOK_OPENING"
            else -> "INTENT_BONDING_VIBE"
        }

        // === Single-Direction Derived SubjectType, Dual-Label Secondary Subject, Camera Grammar & Root 6 Narrative Role ===
        val canonicalSubject = deriveSubjectType(root1, root2, root3, isHardReject)
        val canonicalSubCluster = deriveSubCluster(root1, root2, root3, root4, isHardReject)

        // v22.0 Dual-Label Secondary Subject (e.g. Couple + Cafe/Food, Eating on Train, Person + Landmark)
        val secondarySubject: SubjectType? = when {
            isHardReject -> null
            canonicalSubject == SubjectType.PEOPLE_INTERACTION && (root2.startsWith("FOOD_") || root2 == "COOKING_BAKING" || root2 == "DRINK_TOAST_NIGHTLIFE") -> SubjectType.FOOD_SHOP
            canonicalSubject == SubjectType.PEOPLE_INTERACTION && root2.startsWith("TRANSIT_") -> SubjectType.TRANSPORT_RIDE
            canonicalSubject == SubjectType.PEOPLE_INTERACTION && (root3 == "DINING_CAFE_AMBIENCE" || root3 == "LOCAL_MARKET_ARCADE") -> SubjectType.SHOP_CAFE
            canonicalSubject == SubjectType.PEOPLE_INTERACTION && (root3 == "RELIGIOUS_SACRED_SITE" || root3 == "HISTORIC_CASTLE_RUINS" || root3 == "EURO_PLAZA_CATHEDRAL") -> SubjectType.ARCHITECTURE_LANDMARK
            canonicalSubject == SubjectType.FOOD_SHOP && root2.startsWith("TRANSIT_") -> SubjectType.TRANSPORT_RIDE
            canonicalSubject == SubjectType.FOOD_SHOP && (root3 == "DINING_CAFE_AMBIENCE" || root3 == "HOME_KITCHEN_LIVING") -> SubjectType.SHOP_CAFE
            else -> null
        }

        // v22.0 Dimension 5 Camera Grammar Tag
        val cameraGrammar = when {
            sig.isRevealArc || isTunnelOrDarkReveal -> "PUSH_REVEAL"
            kotlin.math.abs(sig.panX) >= 0.28f -> "PAN_ORBIT"
            root1 == "HANDS_POV_CRAFT" || root2 == "POV_HAND_OBJECT" || root2 == "UNBOXING_HAUL" -> "POV_INSERT"
            sig.motionScore <= 0.14f && root1 == "NON_HUMAN_PURE" -> "STATIC_BREATHE"
            sig.shotScale == ShotScale.WIDE -> "ESTABLISHING_WIDE"
            sig.shotScale == ShotScale.CLOSE_UP || isMacroShowcase -> "CLOSE_UP_DETAIL"
            sig.motionScore >= 0.36f -> "FOLLOW_WALK"
            else -> "MEDIUM_ACTION"
        }

        // v22.0 Dimension 6 Human-Editor Narrative Role
        val root6Role = when {
            isHardReject -> "REJECTED"
            isTicketOrSignBridge && !root1.startsWith("PROTAGONIST") -> "CHAPTER_BRIDGE_INSERT"
            root2.startsWith("TRANSIT_") && !isTransitExempt && secondarySubject != SubjectType.FOOD_SHOP -> "TRANSIT_CONNECTOR"
            root5 == "INTENT_HOOK_OPENING" || root2 == "CELEBRATION_PARTY" || sig.isRevealArc || isTunnelOrDarkReveal -> "HOOK_MAGNET"
            root1 == "HANDS_POV_CRAFT" || root2 == "POV_HAND_OBJECT" || root2 == "UNBOXING_HAUL" || root2 == "COOKING_BAKING" ||
                (sig.shotScale == ShotScale.CLOSE_UP && (root2.startsWith("FOOD_") || isMacroShowcase)) -> "DETAIL_INSERT"
            (sig.lightingMood == LightingMood.GOLDEN_HOUR || sig.lightingMood == LightingMood.NIGHT || isAuroraNightSky || root1 == "PROTAGONIST_BACK_TRACK" || root1 == "SILHOUETTE_HUMAN") &&
                sig.motionScore <= 0.34f -> "CLOSER_ECHO"
            (cameraGrammar == "STATIC_BREATHE" || root3 in setOf("OCEAN_ISLAND_COAST", "RIVER_WATERFALL_LAKE", "ALPINE_MOUNTAIN_GLACIER", "FOREST_WOODLAND_TRAIL", "SEASONAL_BOTANICAL", "PARK_NEIGHBORHOOD")) &&
                root1 == "NON_HUMAN_PURE" && sig.motionScore <= 0.30f -> "BREATHING_VISTA"
            sig.shotScale == ShotScale.WIDE && root1 == "NON_HUMAN_PURE" -> "ESTABLISHER"
            else -> "CORE_EXPERIENCE"
        }

        // v25.0 24-Layer Cognitive Hypothesis Courtroom Adjudication
        val cogEvidence = CognitiveReasoningEngine.SensoryEvidence(
            clipTopSummary = sig.clipTopSummary,
            clipTopDesc = sig.clipTopSummary.substringBefore("("),
            clipTopSubjectName = sig.clipTopSubjectName,
            clipTopConf = sig.clipTopConfidence,
            labels = sig.rawLabels,
            ocrText = sig.ocrText,
            yamnetTopHint = sig.audioSceneTag,
            speechRatio = if (sig.hasGenuineVocal) 0.50f else 0f,
            faceAreaRatio = sig.faceAreaRatio,
            foregroundFaceCount = sig.foregroundFaceCount,
            hasBackViewPose = sig.isBackViewPose,
            hasHandInteraction = sig.hasHandAction || root1 == "HAND_ACTION_POV" || root1 == "HANDS_POV_CRAFT",
            shotScale = sig.shotScale,
            luma = sig.meanLuma,
            sharpness = sig.roiSharpness,
            shakeScore = if (sig.roiSharpness < 14f) 0.72f else sig.motionScore.coerceIn(0f, 0.7f),
            depthFlatnessAroundSubject = if (clipIsGalleryOrFlatArt || isFakeStatueOrScreenFace) 0.94f else 0.45f,
            topSkyRatio = if (sig.shotScale == ShotScale.WIDE && !clipIsGalleryOrFlatArt && root3 !in setOf("DINING_CAFE_AMBIENCE", "RESORT_STAY_INTERIOR", "GALLERY_INDOOR_CULTURE", "GENERAL_INDOOR_SPACE")) 0.26f else 0.04f,
            topThirdDepth = if (root3 in setOf("DINING_CAFE_AMBIENCE", "RESORT_STAY_INTERIOR", "GALLERY_INDOOR_CULTURE", "GENERAL_INDOOR_SPACE")) 0.35f else 0.92f,
            internalMotionDelta = if (clipIsGalleryOrFlatArt || isFakeStatueOrScreenFace) 0.01f else sig.motionScore.coerceAtLeast(0.15f),
            startEndSemanticSim = if (sig.isRevealArc) 0.65f else 0.90f,
            isSlowMo = isSuperSlowMo
        )
        val cogVerdict = CognitiveReasoningEngine.adjudicateClip(cogEvidence)
        val finalSubject = when {
            isHardReject || cogVerdict.isHygieneQuarantined -> SubjectType.NO_SUBJECT_DEFECT
            cogVerdict.primaryTrunk == CognitiveReasoningEngine.PhysicalTrunk.ART_EXHIBITION -> SubjectType.CRAFT_SOUVENIR
            canonicalSubject == SubjectType.ANIMAL_PET && cogVerdict.primaryTrunk != CognitiveReasoningEngine.PhysicalTrunk.REAL_ANIMAL -> cogVerdict.canonicalSubject
            canonicalSubject == SubjectType.PEOPLE_INTERACTION && sig.isBackViewPose && sig.faceAreaRatio < 0.25f -> cogVerdict.canonicalSubject
            cogVerdict.zScore >= 2.15f -> cogVerdict.canonicalSubject
            else -> canonicalSubject
        }
        val finalSecondary = secondarySubject ?: cogVerdict.secondaryTrunk?.canonicalSubject
        val finalSubCluster = if (cogVerdict.primaryBranch.isNotBlank()) {
            "${cogVerdict.primaryTrunk.icon} ${cogVerdict.primaryBranch}"
        } else {
            canonicalSubCluster
        }

        return Root5DResult(
            root1Entity = if (cogVerdict.primaryTrunk == CognitiveReasoningEngine.PhysicalTrunk.ART_EXHIBITION) "NON_HUMAN_PURE" else root1,
            root2Activity = root2,
            root3Place = root3,
            root4Climate = root4,
            root5Intent = root5,
            canonicalSubject = finalSubject,
            canonicalSubCluster = finalSubCluster,
            criticScorePenalty = criticPen,
            isHardRejected = isHardReject || cogVerdict.isHygieneQuarantined,
            isTransitExempt = isTransitExempt,
            secondarySubject = finalSecondary,
            root6NarrativeRole = root6Role,
            cameraGrammarTag = cameraGrammar,
            cognitiveTrunkId = cogVerdict.primaryTrunk.id,
            cognitiveBranchLabel = cogVerdict.primaryBranch,
            secondaryTrunkLabel = cogVerdict.secondaryTrunk?.labelZh ?: "",
            cognitiveReason = cogVerdict.cognitiveReason,
            needsUserConfirm = cogVerdict.needsUserConfirm,
            narrativeRole = cogVerdict.narrativeRole
        )
    }

    private fun deriveSubjectType(root1: String, root2: String, root3: String, isHardReject: Boolean): SubjectType = when {
        isHardReject -> SubjectType.NO_SUBJECT_DEFECT
        root1 == "ANIMAL_COMPANION" || root1 == "PET_DAILY_COMPANION" || root1 == "ANIMAL_WILD_SAFARI" || root1 == "ANIMAL_MARINE_AQUATIC" -> SubjectType.ANIMAL_PET
        root1.startsWith("PROTAGONIST") || root1 == "FAMILY_KIDS_PLAY" || root1 == "COMPANION_CANDID" || root1 == "SILHOUETTE_HUMAN" || root1 == "STREET_HUMAN_HERO" -> SubjectType.PEOPLE_INTERACTION
        root2.startsWith("FOOD_") || root2 == "COOKING_BAKING" || root2 == "DRINK_TOAST_NIGHTLIFE" -> SubjectType.FOOD_SHOP
        root2 in setOf("CELEBRATION_PARTY", "FITNESS_SPORT", "CAMPING_PICNIC", "THEME_PARK_RIDE", "WATER_SPORT_DIVE", "WINTER_SNOW_PLAY") -> SubjectType.ACTIVITY_EVENT
        root2.startsWith("TRANSIT_") -> SubjectType.TRANSPORT_RIDE
        // v22.1 Iconic Water (Kamogawa River / Coast) takes precedence over incidental hand/craft labels!
        root3 == "OCEAN_ISLAND_COAST" || root3 == "RIVER_WATERFALL_LAKE" -> SubjectType.NATURE_WATER
        root2 == "MUSEUM_ART_CRAFT" || root2 == "POV_HAND_OBJECT" -> SubjectType.CRAFT_SOUVENIR
        root3 == "ALPINE_MOUNTAIN_GLACIER" || root3 == "MOUNTAIN_HILL_TRAIL" || root3 == "CANYON_DESERT_DUNES" || root3 == "FOREST_WOODLAND_TRAIL" || root3 == "SEASONAL_BOTANICAL" -> SubjectType.NATURE_SCENERY
        root3 == "DINING_CAFE_AMBIENCE" || root3 == "LOCAL_MARKET_ARCADE" -> SubjectType.SHOP_CAFE
        root3 == "RESORT_STAY_INTERIOR" -> SubjectType.HOTEL_STAY
        root3 == "RELIGIOUS_SACRED_SITE" || root3 == "HISTORIC_CASTLE_RUINS" || root3 == "MODERN_SKYLINE_TOWER" || root3 == "NEON_NIGHT_DISTRICT" || root3 == "OLD_TOWN_COBBLESTONE" || root3 == "GALLERY_INDOOR_CULTURE" -> SubjectType.ARCHITECTURE_LANDMARK
        else -> SubjectType.AMBIENT_BROLL
    }

    private fun deriveSubCluster(root1: String, root2: String, root3: String, root4: String, isHardReject: Boolean): String = when {
        isHardReject -> "⚠️ 紅線淘汰"
        root1 == "PROTAGONIST_COUPLE" || root1 == "PROTAGONIST_GROUP" -> "🥰 雙人多人互動"
        root1 == "PROTAGONIST_SOLO" -> "😊 主角特寫"
        root1 == "PROTAGONIST_BACK_TRACK" || root1 == "SILHOUETTE_HUMAN" -> "🚶 旅人背影剪影"
        root1.startsWith("ANIMAL_") -> "🐾 動物生態"
        root2.startsWith("FOOD_") || root2 == "DRINK_TOAST_NIGHTLIFE" -> "🍽️ 全球美食飲品"
        root2 == "POV_HAND_OBJECT" -> "🖐️ 第一人稱手物"
        root2.startsWith("TRANSIT_") -> "🚆 交通載具移動"
        root3 == "RELIGIOUS_SACRED_SITE" -> "🏛️ 宗教聖地古寺"
        root3 == "HISTORIC_CASTLE_RUINS" -> "🏰 城堡古蹟遺跡"
        root3 == "OCEAN_ISLAND_COAST" || root3 == "RIVER_WATERFALL_LAKE" -> "🌊 海岸河川水景"
        root3 == "ALPINE_MOUNTAIN_GLACIER" || root3 == "CANYON_DESERT_DUNES" -> "🏔️ 山岳峽谷大景"
        root3 == "FOREST_WOODLAND_TRAIL" || root3 == "MOUNTAIN_HILL_TRAIL" || root3 == "SEASONAL_BOTANICAL" -> "🌿 森林花海自然"
        root3 == "LOCAL_MARKET_ARCADE" || root3 == "DINING_CAFE_AMBIENCE" -> "🛍️ 市集餐飲空間"
        root4 == "NEON_URBAN_NIGHT" || root4 == "MOODY_QUIET_NIGHT" -> "🌃 都市夜景燈火"
        else -> "🏙️ 城市街景地標"
    }

    fun labelZh(code: String): String = when (code) {
        // Root 1
        "PROTAGONIST_SOLO" -> "單人主角"
        "PROTAGONIST_COUPLE" -> "雙人主角"
        "PROTAGONIST_GROUP" -> "多人合影"
        "PROTAGONIST_BACK_TRACK" -> "主角背影"
        "COMPANION_CANDID" -> "旅伴側拍"
        "STREET_HUMAN_HERO" -> "街拍行人"
        "ARTISAN_PERFORMER" -> "職人表演"
        "ANIMAL_COMPANION" -> "萌寵貓狗"
        "ANIMAL_WILD_SAFARI" -> "野生動物"
        "ANIMAL_MARINE_AQUATIC" -> "海洋生物"
        "CROWD_FESTIVAL" -> "慶典人潮"
        "SILHOUETTE_HUMAN" -> "逆光剪影"
        "NON_HUMAN_PURE" -> "純景純物"
        // Root 2
        "FOOD_WARM_BOWL_SOUP" -> "熱湯麵飯"
        "FOOD_GRILL_STEAK_BBQ" -> "燒烤牛排"
        "FOOD_SEAFOOD_FRESH" -> "生鮮海鮮"
        "FOOD_BAKERY_PASTA_CAFE" -> "早午餐烘焙"
        "FOOD_STREET_SNACK_MARKET" -> "街頭小吃"
        "FOOD_DESSERT_BEVERAGE" -> "甜點咖啡"
        "DRINK_TOAST_NIGHTLIFE" -> "舉杯微醺"
        "POV_HAND_OBJECT" -> "POV手物"
        "CULTURE_HERITAGE_RITUAL" -> "文化儀式"
        "MUSEUM_ART_CRAFT" -> "看展選物"
        "TRANSIT_RAIL_TRAM" -> "軌道列車"
        "TRANSIT_ROAD_SCENIC" -> "公路車行"
        "TRANSIT_AIR_SEA_CABLE" -> "航行纜車"
        "PLAYFUL_INTERACTION" -> "打鬧互動"
        "OUTDOOR_ADVENTURE" -> "戶外探險"
        "STAY_WELLNESS_CHILL" -> "旅宿歇息"
        "WALKING_EXPLORE" -> "漫步探索"
        // Root 3
        "RELIGIOUS_SACRED_SITE" -> "宗教古蹟"
        "HISTORIC_CASTLE_RUINS" -> "城堡遺跡"
        "OLD_TOWN_COBBLESTONE" -> "老街巷弄"
        "MODERN_SKYLINE_TOWER" -> "現代高塔"
        "NEON_NIGHT_DISTRICT" -> "霓虹夜街"
        "LOCAL_MARKET_ARCADE" -> "市集拱廊"
        "DINING_CAFE_AMBIENCE" -> "餐酒咖啡"
        "TRANSIT_HUB_STATION" -> "車站港口"
        "ALPINE_MOUNTAIN_GLACIER" -> "雪山山岳"
        "MOUNTAIN_HILL_TRAIL" -> "山林步道"
        "CANYON_DESERT_DUNES" -> "峽谷沙漠"
        "FOREST_WOODLAND_TRAIL" -> "森林步道"
        "SEASONAL_BOTANICAL" -> "四季花海"
        "RIVER_WATERFALL_LAKE" -> "河川湖瀑"
        "OCEAN_ISLAND_COAST" -> "海岸海島"
        "GALLERY_INDOOR_CULTURE" -> "展館室內"
        "RESORT_STAY_INTERIOR" -> "旅宿空間"
        "GENERAL_INDOOR_SPACE" -> "室內空間"
        "GENERAL_OUTDOOR_SPACE" -> "戶外空間"
        "URBAN_GENERAL_STREET" -> "城市街景"
        // v22.0 Daily-Life & Global-Travel Labels
        "FAMILY_KIDS_PLAY" -> "親子互動"
        "PET_DAILY_COMPANION" -> "毛孩日常"
        "HANDS_POV_CRAFT" -> "雙手視角"
        "OBJECT_HERO_MACRO" -> "靜物特寫"
        "COOKING_BAKING" -> "下廚烘焙"
        "WORK_STUDY_DESK" -> "書桌專注"
        "UNBOXING_HAUL" -> "開箱好物"
        "FITNESS_SPORT" -> "運動健身"
        "CAMPING_PICNIC" -> "露營野餐"
        "CELEBRATION_PARTY" -> "慶祝派對"
        "THEME_PARK_RIDE" -> "主題樂園"
        "WATER_SPORT_DIVE" -> "水上活動"
        "WINTER_SNOW_PLAY" -> "雪地活動"
        "HOME_KITCHEN_LIVING" -> "居家日常"
        "GYM_COURT_STUDIO" -> "運動場館"
        "EURO_PLAZA_CATHEDRAL" -> "歐式廣場"
        "PARK_NEIGHBORHOOD" -> "日常公園"
        // Root 6 Narrative Roles
        "HOOK_MAGNET" -> "吸睛開場"
        "ESTABLISHER" -> "空間定場"
        "CORE_EXPERIENCE" -> "核心體驗"
        "DETAIL_INSERT" -> "細節插鏡"
        "BREATHING_VISTA" -> "情緒留白"
        "TRANSIT_CONNECTOR" -> "過場銜接"
        "CHAPTER_BRIDGE_INSERT" -> "章節路標"
        "CLOSER_ECHO" -> "結尾餘韻"
        "REJECTED" -> "紅線淘汰"
        // v23.0 Camera Grammar Chinese Labels (all 8 tags covered — zero raw English fallback!)
        "PUSH_REVEAL" -> "推進揭幕"
        "PAN_ORBIT" -> "橫移環繞"
        "POV_INSERT" -> "主觀特寫"
        "STATIC_BREATHE" -> "靜態留白"
        "ESTABLISHING_WIDE" -> "大景定場"
        "CLOSE_UP_DETAIL" -> "細節特寫"
        "FOLLOW_WALK" -> "跟拍漫步"
        "MEDIUM_ACTION" -> "中景動態"
        // Root 4
        "CLEAR_TROPICAL_BRIGHT" -> "豔陽晴日"
        "CRISP_ALPINE_DAYLIGHT" -> "清透日光"
        "BACKLIT_AIRY_GLOW" -> "逆光空氣"
        "GOLDEN_SUNRISE_SUNSET" -> "黃金晨昏"
        "BLUE_HOUR_TWILIGHT" -> "魔幻藍調"
        "NEON_URBAN_NIGHT" -> "霓虹夜拍"
        "MOODY_QUIET_NIGHT" -> "靜謐微光"
        "WARM_COZY_INDOOR" -> "暖黃室內"
        "OVERCAST_SUNBREAK" -> "陰天微光"
        "RAIN_STORMY_WET" -> "陰雨濕地"
        "SNOW_POLAR_HIGHKEY" -> "純白雪景"
        "MIST_FOG_STEAM" -> "山嵐蒸氣"
        // Root 5
        "INTENT_HOOK_OPENING" -> "開場鉤子"
        "INTENT_ESTABLISH_VISTA" -> "空間建立"
        "INTENT_REVEAL_PUSH" -> "揭幕推進"
        "INTENT_FOLLOW_TRACK" -> "跟拍追隨"
        "INTENT_ORBIT_HERO" -> "環繞運鏡"
        "INTENT_SHOWCASE_HOLD" -> "焦點展示"
        "INTENT_BONDING_VIBE" -> "情感核心"
        "INTENT_TRANSIT_BRIDGE" -> "移動過場"
        "EXPR_JOY_LAUGH_SMILE" -> "燦爛笑顏"
        "EXPR_PLAYFUL_SURPRISE" -> "驚喜打鬧"
        "EXPR_NEGATIVE_PHONE_BLINK" -> "發呆閉眼"
        "AUDIO_VOCAL_CLEAR" -> "人聲笑聲"
        "AUDIO_GLOBAL_ASMR" -> "臨場ASMR"
        "GATE_REJECT_REDLINE" -> "紅線淘汰"
        else -> code.ifBlank { "未分類" }
    }
}
