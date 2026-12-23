package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.CoreEmotion
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.TimelineDoc

/**
 * 100% Offline, Zero-API Smart Travel Copywriter:
 * Generates genuinely poetic Traditional Chinese Reels titles, magazine subtitles,
 * location/vibe tags, and ready-to-paste Instagram Reels captions + hashtags
 * using the project name, theme, core emotion, and detected lighting mood.
 * Never fails with rate limits or network errors!
 */
object LocalStoryEngine {

    private var variantCounter = 0

    fun generateLocalReelsCopy(doc: TimelineDoc): CloudCopyResult {
        val v = variantCounter++
        val name = doc.projectName.ifBlank { "這趟旅程" }
        val dominantLight = doc.clips
            .groupingBy { it.lightingMood }
            .eachCount()
            .maxByOrNull { it.value }?.key ?: LightingMood.DAYLIGHT

        val lightWord = when (dominantLight) {
            LightingMood.DAYLIGHT -> listOf("晴朗光影", "微風午後", "清透日光")[v % 3]
            LightingMood.GOLDEN_HOUR -> listOf("金色黃昏", "日落餘暉", "琥珀夕陽")[v % 3]
            LightingMood.NIGHT -> listOf("微醺夜色", "城市燈火", "晚風霓虹")[v % 3]
            LightingMood.INDOOR_WARM -> listOf("暖黃慢時光", "巷弄香氣", "治癒日常")[v % 3]
        }

        val openingTitle = when (doc.theme) {
            ContentTheme.TRAVEL_VLOG -> listOf(
                "$name · $lightWord",
                "把 $name 拍成電影",
                "漫步 $name 的一天"
            )[v % 3]
            ContentTheme.FOOD_EXPLORE -> listOf(
                "$name · 味蕾收藏",
                "專程為這口而來",
                "$name 必訪口袋清單"
            )[v % 3]
            ContentTheme.ATTRACTION_GUIDE -> listOf(
                "$name 絕美機位實拍",
                "走進 $name 的光影裡",
                "私藏必去 · $name"
            )[v % 3]
            ContentTheme.EVENT_RECORD -> listOf(
                "$name · 閃耀瞬間",
                "這一刻值得永遠重播",
                "$name 現場高光紀錄"
            )[v % 3]
            ContentTheme.FRIENDS_HANGOUT -> listOf(
                "和喜歡的人去 $name",
                "$name · 笑聲與微風",
                "我們在 $name 的日常"
            )[v % 3]
        }

        val subtitleLine = when (doc.emotion) {
            CoreEmotion.WARM_HEALING -> listOf("SLOW TRAVEL · WARM MEMORIES", "GENTLE LIGHT · TRAVEL DIARY", "SOFT MOMENTS · 2026")[v % 3]
            CoreEmotion.EPIC_WILDERNESS -> listOf("INTO THE WILD · CINEMA CUT", "BEYOND THE HORIZON", "EPIC JOURNEY · 2026")[v % 3]
            CoreEmotion.FAST_EXPLORE -> listOf("CITY PULSE · NONSTOP EXPLORE", "24 HOURS IN MOTION", "URBAN VIBE · REELS")[v % 3]
            CoreEmotion.CINEMATIC_MEMORY -> listOf("A SHORT FILM OF US", "CINEMATIC ARCHIVE · 35MM", "TIME STANDS STILL")[v % 3]
            CoreEmotion.NOSTALGIC_FILM -> listOf("KODAK MEMORIES · 1998", "ANALOG WALK · FILM DIARY", "RETRO GOLDEN HOUR")[v % 3]
            CoreEmotion.JOYFUL_UPBEAT -> listOf("SUNSHINE & GOOD VIBES", "HAPPY ESCAPE · SUMMER", "PURE JOY · ON THE ROAD")[v % 3]
            CoreEmotion.SERENE_ZEN -> listOf("STILLNESS & LIGHT", "QUIET TEMPLE WALK", "ZEN MOMENTS · PEACE")[v % 3]
        }

        val locationTag = when (doc.theme) {
            ContentTheme.FOOD_EXPLORE -> listOf("📍 值得專程跑一趟的美味", "☕ 收藏這間店的溫度", "🍜 今日份的幸福感")[v % 3]
            ContentTheme.FRIENDS_HANGOUT -> listOf("✨ 最好的風景是身邊的人", "📍 一起浪費時間才叫旅行", "🎞️ 把笑聲留在這捲底片裡")[v % 3]
            else -> listOf("📍 收藏 $name 的 $lightWord", "🎞️ 把喜歡的日子慢慢重播", "✨ 每一幀都是不想忘記的瞬間")[v % 3]
        }

        val hashtags = when (doc.theme) {
            ContentTheme.FOOD_EXPLORE -> "#美食探店 #旅遊Vlog #口袋名單 #質感日常 #Reels剪輯"
            ContentTheme.ATTRACTION_GUIDE -> "#景點推薦 #旅遊攝影 #自由行 #旅行日記 #電影感"
            ContentTheme.FRIENDS_HANGOUT -> "#朋友出遊 #旅行紀錄 #日常碎片 #青春紀念 #Vlog"
            else -> "#旅遊Vlog #旅行電影感 #日常碎片 #質感調色 #Reels"
        }

        val igCaption = """
            $openingTitle ✨
            在 $name 遇見了最剛好的 $lightWord，把這 ${doc.clips.size} 顆最喜歡的瞬間剪成一部小電影，留給以後想念的時候慢慢重播。🎞️

            $hashtags
        """.trimIndent()

        return CloudCopyResult(
            openingTitle = openingTitle,
            subtitleLine = subtitleLine,
            locationTag = locationTag,
            igCaption = igCaption
        )
    }
}
