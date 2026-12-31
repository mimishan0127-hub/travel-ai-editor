package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.PersonRole
import com.travelaieditor.nativeapp.model.StudioCatalogs
import com.travelaieditor.nativeapp.model.SubjectType
import com.travelaieditor.nativeapp.model.TimelineDoc

/**
 * 100% Offline, Zero-API AI-Vision-Backed Travel Copywriter & LUT Recommender (v4.8):
 * Reads REAL ML Kit OCR signs (detectedSignText), 10-class visual subjects, Protagonist laughter/action
 * counts, and lighting moods to craft genuinely scene-aware Reels titles, captions, and LUT recommendations!
 */
object LocalStoryEngine {

    private val variantCounter = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * AI-Vision LUT Recommender: analyzes the timeline's real 10-class subjects & lighting mood
     * to recommend the single best matching LUT from the 20 built-in cinema LUTs!
     */
    fun recommendBestLut(doc: TimelineDoc): Pair<String, String> {
        val clips = doc.clips
        if (clips.isEmpty()) return "japanese_airy" to "萬用清新空氣感"

        val domLight = clips.groupingBy { it.lightingMood }.eachCount().maxByOrNull { it.value }?.key ?: LightingMood.DAYLIGHT
        val subjCounts = clips.groupingBy { it.subjectType }.eachCount()
        val foodCnt = (subjCounts[SubjectType.FOOD_SHOP] ?: 0) + (subjCounts[SubjectType.SHOP_CAFE] ?: 0)
        val waterCnt = subjCounts[SubjectType.NATURE_WATER] ?: 0
        val natureCnt = subjCounts[SubjectType.NATURE_SCENERY] ?: 0
        val archCnt = subjCounts[SubjectType.ARCHITECTURE_LANDMARK] ?: 0
        val peopleCnt = clips.count { it.personRole == PersonRole.PROTAGONIST || it.subjectType == SubjectType.PEOPLE_INTERACTION }
        val total = clips.size.coerceAtLeast(1)

        return when {
            domLight == LightingMood.NIGHT && foodCnt >= 2 ->
                "night_market_vivid" to "偵測到夜景＋美食畫面，強化暖色食慾與霓虹層次"
            domLight == LightingMood.NIGHT ->
                "cyber_neon_night" to "偵測到多顆夜色畫面，強化霓虹燈火與暗部質感"
            domLight == LightingMood.GOLDEN_HOUR ->
                "old_town_amber" to "偵測到夕陽黃金時刻，放大琥珀暖金餘暉"
            doc.theme == ContentTheme.FOOD_EXPLORE || foodCnt >= total * 0.35f ->
                "cafe_warm_roast" to "偵測到 $foodCnt 顆美食／探店鏡頭，焦糖暖調最勾食慾"
            waterCnt >= total * 0.25f ->
                "island_aqua" to "偵測到海岸湖泊水域畫面，強化清透蒂芬妮藍綠"
            natureCnt >= total * 0.35f ->
                "kyoto_cyan_film" to "偵測到山林自然大景，低飽和微青膠片最具電影感"
            peopleCnt >= total * 0.45f ->
                "kodak_portra_gold" to "偵測到大量主角人物互動，Portra 暖金最襯自然膚色"
            archCnt >= total * 0.35f ->
                "tokyo_street" to "偵測到地標建築街道，俐落對比凸顯空間層次"
            else ->
                "japanese_airy" to "均衡旅拍畫面，日系清透空氣感最耐看"
        }
    }

    fun generateLocalReelsCopy(doc: TimelineDoc): CloudCopyResult {
        val v = (variantCounter.getAndIncrement() and 0x7FFFFFFF)
        val clips = doc.clips

        // 1. Read REAL sanitized OCR landmark/shop signs + MobileCLIP2 Zero-Shot Recognized Scenes!
        val signs = clips
            .map { OnDeviceVisionAI.sanitizeOcrSignText(it.detectedSignText) }
            .filter { it.length >= 2 }
            .distinct()
        val clipScenes = clips
            .map { it.clipTopSummary.substringBefore("(").trim() }
            .filter {
                it.length >= 3 && !it.contains("邊走邊拍") && !it.contains("低頭") &&
                    !it.contains("廢片") && !it.contains("和服") && !it.contains("韓服") && !it.contains("路人")
            }
            .groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
            .map { it.key }
        val placeName = signs.firstOrNull()
            ?: clipScenes.firstOrNull()
            ?: doc.projectName.takeIf { it.isNotBlank() && it != "我的旅遊影片" }
            ?: "這趟旅程"

        // 2. Read REAL 10-class visual scenes & protagonist laughter/actions!
        val subjCounts = clips.groupingBy { it.subjectType }.eachCount()
        val hasFood = (subjCounts[SubjectType.FOOD_SHOP] ?: 0) + (subjCounts[SubjectType.SHOP_CAFE] ?: 0) > 0
        val hasWater = (subjCounts[SubjectType.NATURE_WATER] ?: 0) > 0
        val hasMountain = (subjCounts[SubjectType.NATURE_SCENERY] ?: 0) > 0
        val hasTransport = (subjCounts[SubjectType.TRANSPORT_RIDE] ?: 0) > 0
        val hasAnimal = (subjCounts[SubjectType.ANIMAL_PET] ?: 0) > 0
        val hasLaughter = clips.any { it.audioSceneTag == "laughter" }
        val protagCnt = clips.count { it.personRole == PersonRole.PROTAGONIST }

        val sceneHighlights = mutableListOf<String>()
        if (hasFood) sceneHighlights.add("熱氣美食")
        if (hasWater) sceneHighlights.add("湖海微光")
        if (hasMountain) sceneHighlights.add("山林風景")
        if (hasTransport) sceneHighlights.add("沿途車窗")
        if (hasAnimal) sceneHighlights.add("療癒動物")
        if (hasLaughter || protagCnt >= 2) sceneHighlights.add("笑聲瞬間")
        val scenePhrase = sceneHighlights.take(2).joinToString("與").ifBlank { "最喜歡的光影" }

        val dominantLight = clips.groupingBy { it.lightingMood }.eachCount().maxByOrNull { it.value }?.key ?: LightingMood.DAYLIGHT
        val lightWord = when (dominantLight) {
            LightingMood.DAYLIGHT -> listOf("晴朗光影", "微風午後", "清透日光")[v % 3]
            LightingMood.GOLDEN_HOUR -> listOf("金色黃昏", "日落餘暉", "琥珀夕陽")[v % 3]
            LightingMood.NIGHT -> listOf("微醺夜色", "城市燈火", "晚風霓虹")[v % 3]
            LightingMood.INDOOR_WARM -> listOf("暖黃慢時光", "巷弄香氣", "治癒日常")[v % 3]
        }

        val openingTitle = when (doc.theme) {
            ContentTheme.TRAVEL_VLOG -> listOf(
                "$placeName · $scenePhrase",
                "把 $placeName 拍成電影",
                "漫步 $placeName 的 $lightWord"
            )[v % 3]
            ContentTheme.FOOD_EXPLORE -> listOf(
                "$placeName · 味蕾收藏",
                "專程為 $placeName 這口而來",
                "$placeName 必訪口袋清單"
            )[v % 3]
            ContentTheme.ATTRACTION_GUIDE -> listOf(
                "$placeName 絕美實拍",
                "走進 $placeName 的 $scenePhrase",
                "私藏必去 · $placeName"
            )[v % 3]
            ContentTheme.EVENT_RECORD -> listOf(
                "$placeName · 閃耀現場",
                "這一刻值得永遠重播",
                "$placeName 高光全紀錄"
            )[v % 3]
            ContentTheme.FRIENDS_HANGOUT -> listOf(
                "和喜歡的人去 $placeName",
                "$placeName · $scenePhrase",
                "我們在 $placeName 的笑聲日常"
            )[v % 3]
        }

        val curYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val subtitleLine = when {
            hasWater -> listOf("OCEAN BREEZE · CINEMA CUT", "BY THE WATER · TRAVEL FILM", "BLUE HORIZON · $curYear")[v % 3]
            hasFood -> listOf("TASTE OF THE JOURNEY", "WARM FLAVORS · FOOD DIARY", "CRAVING FIRST · REELS")[v % 3]
            hasMountain -> listOf("INTO THE WILD · SLOW TRAVEL", "MOUNTAIN LIGHT · 35MM", "NATURE ARCHIVE · $curYear")[v % 3]
            protagCnt >= 2 -> listOf("A SHORT FILM OF US", "GOOD VIBES & LAUGHTER", "OUR TRAVEL MEMORIES")[v % 3]
            else -> listOf("SLOW TRAVEL · WARM MEMORIES", "CINEMATIC DIARY · 35MM", "SOFT MOMENTS · $curYear")[v % 3]
        }

        val locationTag = if (signs.isNotEmpty()) {
            "📍 ${signs.take(2).joinToString(" · ")}"
        } else {
            when (doc.theme) {
                ContentTheme.FOOD_EXPLORE -> listOf("📍 值得專程跑一趟的美味", "☕ 收藏這間店的溫度", "🍜 今日份的幸福感")[v % 3]
                ContentTheme.FRIENDS_HANGOUT -> listOf("✨ 最好的風景是身邊的人", "📍 一起浪費時間才叫旅行", "🎞️ 把笑聲留在這捲底片裡")[v % 3]
                else -> listOf("📍 收藏 $placeName 的 $lightWord", "🎞️ 把喜歡的日子慢慢重播", "✨ 每一幀都是不想忘記的瞬間")[v % 3]
            }
        }

        val extraTags = buildList {
            if (signs.isNotEmpty()) {
                val cleanTag = signs.first().replace(Regex("[\\s·/#@!?,。、]+"), "")
                if (cleanTag.isNotBlank()) add("#$cleanTag")
            }
            if (hasFood) add("#美食紀錄")
            if (hasWater) add("#海景旅拍")
            if (hasMountain) add("#山林散步")
            if (hasAnimal) add("#療癒萌寵")
        }.joinToString(" ")
        val baseTags = when (doc.theme) {
            ContentTheme.FOOD_EXPLORE -> "#美食探店 #旅遊Vlog #口袋名單 #質感日常"
            ContentTheme.ATTRACTION_GUIDE -> "#景點推薦 #旅遊攝影 #自由行 #電影感"
            ContentTheme.FRIENDS_HANGOUT -> "#朋友出遊 #旅行紀錄 #日常碎片 #青春紀念"
            else -> "#旅遊Vlog #旅行電影感 #日常碎片 #Reels剪輯"
        }

        val lutName = StudioCatalogs.lutById(doc.lutId).name
        val igCaption = """
            $openingTitle ✨
            在 $placeName 收集了滿滿的 $scenePhrase，搭配「$lutName」把這 ${clips.size} 顆最喜歡的瞬間剪成一部小電影，留給以後想念的時候慢慢重播。🎞️

            $baseTags $extraTags
        """.trimIndent()

        return CloudCopyResult(
            openingTitle = openingTitle,
            subtitleLine = subtitleLine,
            locationTag = locationTag,
            igCaption = igCaption
        )
    }
}
