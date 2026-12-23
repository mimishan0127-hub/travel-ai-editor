package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.ColorTag

data class DirectorGrowthProfile(
    val level: Int,
    val title: String,
    val xp: Int,
    val nextLevelXp: Int,
    val exportCount: Int,
    val dnaSummary: String
)

/**
 * Self-Evolving On-Device Director Growth System & Aesthetic Memory:
 * Learns the creator's personal taste (favored ColorTags, preferred LUT, edit count, XP & Level)
 * from ★ Must-Include, Exclude, AI Director runs, and Export actions — 100% private on-device.
 */
object AestheticMemory {
    private const val PREFS = "travel_ai_aesthetic_memory"

    fun recordTagPreference(context: Context, tag: ColorTag, delta: Float) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "tag_${tag.id}"
        val cur = sp.getFloat(key, 0f)
        val xp = sp.getInt("director_xp", 0) + 5
        sp.edit()
            .putFloat(key, (cur + delta).coerceIn(-0.25f, 0.25f))
            .putInt("director_xp", xp)
            .apply()
    }

    fun recordExportStyle(context: Context, lutId: String, emotionId: String) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val count = sp.getInt("export_count", 0) + 1
        val xp = sp.getInt("director_xp", 0) + 35
        sp.edit()
            .putString("last_lut", lutId)
            .putString("last_emotion", emotionId)
            .putInt("export_count", count)
            .putInt("director_xp", xp)
            .apply()
    }

    fun getTagBoost(context: Context, tag: ColorTag): Float {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return sp.getFloat("tag_${tag.id}", 0f)
    }

    fun getGrowthProfile(context: Context): DirectorGrowthProfile {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val xp = sp.getInt("director_xp", 0)
        val exports = sp.getInt("export_count", 0)
        val (lvl, title, nextXp) = when {
            xp >= 300 -> Triple(4, "Lv.4 旅遊電影大片總監", 500)
            xp >= 150 -> Triple(3, "Lv.3 電影調色導演", 300)
            xp >= 50 -> Triple(2, "Lv.2 敘事節奏剪輯師", 150)
            else -> Triple(1, "Lv.1 旅拍探索剪輯新手", 50)
        }
        val bestTag = ColorTag.entries.maxByOrNull { sp.getFloat("tag_${it.id}", 0f) }
        val bestVal = bestTag?.let { sp.getFloat("tag_${it.id}", 0f) } ?: 0f
        val dna = if (exports == 0 && bestVal <= 0.01f) {
            "標記 ★必用 或匯出成片後，大腦會持續進化學習你的專屬美感"
        } else {
            "累計完成 $exports 支成片" + if (bestVal > 0.01f && bestTag != null) "｜最愛鏡頭：${bestTag.label}" else ""
        }
        return DirectorGrowthProfile(lvl, title, xp, nextXp, exports, dna)
    }

    fun getSummary(context: Context): String {
        val p = getGrowthProfile(context)
        return "${p.title}（${p.xp}/${p.nextLevelXp} XP）· ${p.dnaSummary}"
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /**
     * Export personal Director DNA & Aesthetic Memory as portable JSON for backup / phone migration.
     */
    fun exportDnaJson(context: Context): String {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = org.json.JSONObject().apply {
            put("app", "TravelAIStudioPro")
            put("version", 2)
            put("director_xp", sp.getInt("director_xp", 0))
            put("export_count", sp.getInt("export_count", 0))
            put("last_lut", sp.getString("last_lut", "japanese_airy"))
            put("last_emotion", sp.getString("last_emotion", "warm_healing"))
            val tags = org.json.JSONObject()
            ColorTag.entries.forEach { t ->
                tags.put(t.id, sp.getFloat("tag_${t.id}", 0f).toDouble())
            }
            put("tag_weights", tags)
        }
        return obj.toString()
    }

    /**
     * Restore personal Director DNA from exported JSON string.
     */
    fun importDnaJson(context: Context, jsonStr: String): Boolean {
        return try {
            val obj = org.json.JSONObject(jsonStr.trim())
            if (obj.optString("app") != "TravelAIStudioPro") return false
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            sp.putInt("director_xp", obj.optInt("director_xp", 0))
            sp.putInt("export_count", obj.optInt("export_count", 0))
            sp.putString("last_lut", obj.optString("last_lut", "japanese_airy"))
            sp.putString("last_emotion", obj.optString("last_emotion", "warm_healing"))
            val tags = obj.optJSONObject("tag_weights")
            if (tags != null) {
                ColorTag.entries.forEach { t ->
                    sp.putFloat("tag_${t.id}", tags.optDouble(t.id, 0.0).toFloat().coerceIn(-0.25f, 0.25f))
                }
            }
            sp.apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getGeminiApiKey(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("gemini_api_key", "") ?: ""

    fun setGeminiApiKey(context: Context, key: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("gemini_api_key", key.trim()).apply()
    }

    fun isOnlineBoostEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("online_boost_enabled", false)

    fun setOnlineBoostEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("online_boost_enabled", enabled).apply()
    }
}
