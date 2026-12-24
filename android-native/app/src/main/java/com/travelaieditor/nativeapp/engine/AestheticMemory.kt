package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.ColorTag

data class SelfLearnedWeights(
    val scalePenaltyBoost: Float = 0f,       // 0.0..0.35 (learned from fixing TRIPLE_SAME_SCALE)
    val beatSnapTolerance: Float = 0.62f,    // 0.62..0.88 (learned from fixing WEAK_BEAT_SYNC)
    val endingFloorSec: Float = 3.0f,        // 3.0..4.2 (learned from fixing WEAK_ENDING)
    val durationScaleCorrection: Float = 1f, // 0.88..1.14 (learned from fixing DURATION_SHORT/LONG)
    val userTrimLengthBias: Float = 1.0f,    // 0.85..1.18 (learned from user's manual clip trims!)
    val humanEditsLearned: Int = 0,          // Total manual user tweaks learned
    val totalSelfFixes: Int = 0,
    val passes90Plus: Int = 0
)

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

    fun recordExportStyle(context: Context, lutId: String, themeId: String) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val count = sp.getInt("export_count", 0) + 1
        val xp = sp.getInt("director_xp", 0) + 35
        sp.edit()
            .putString("last_lut", lutId)
            .putString("last_theme", themeId)
            .putInt("export_count", count)
            .putInt("director_xp", xp)
            .apply()
    }

    fun getTagBoost(context: Context, tag: ColorTag): Float {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return sp.getFloat("tag_${tag.id}", 0f)
    }

    fun recordSubjectPreference(
        context: Context,
        subject: com.travelaieditor.nativeapp.model.SubjectType,
        delta: Float,
        theme: com.travelaieditor.nativeapp.model.ContentTheme? = null
    ) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "subj_${subject.id}"
        val cur = sp.getFloat(key, 0f)
        val ed = sp.edit()
            .putFloat(key, (cur + delta).coerceIn(-0.22f, 0.25f))
            .putInt("learn_human_edits", sp.getInt("learn_human_edits", 0) + 1)
            .putInt("director_xp", sp.getInt("director_xp", 0) + 4)
        if (theme != null) {
            val tKey = "subj_${theme.id}_${subject.id}"
            val tCur = sp.getFloat(tKey, 0f)
            ed.putFloat(tKey, (tCur + delta).coerceIn(-0.25f, 0.28f))
        }
        ed.apply()
    }

    /**
     * Contrastive Swap Learning: simultaneously boosts what the user chose and down-weights what they replaced,
     * scoped to both global taste and the active ContentTheme!
     */
    fun recordContrastiveSwap(
        context: Context,
        theme: com.travelaieditor.nativeapp.model.ContentTheme,
        chosenSubject: com.travelaieditor.nativeapp.model.SubjectType,
        rejectedSubject: com.travelaieditor.nativeapp.model.SubjectType
    ) {
        recordSubjectPreference(context, chosenSubject, +0.05f, theme)
        if (rejectedSubject != chosenSubject) {
            recordSubjectPreference(context, rejectedSubject, -0.035f, theme)
        }
    }

    fun getSubjectBoost(
        context: Context,
        subject: com.travelaieditor.nativeapp.model.SubjectType,
        theme: com.travelaieditor.nativeapp.model.ContentTheme? = null
    ): Float {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val globalB = sp.getFloat("subj_${subject.id}", 0f)
        if (theme == null) return globalB
        val themeB = sp.getFloat("subj_${theme.id}_${subject.id}", globalB)
        return (globalB * 0.5f + themeB * 0.5f).coerceIn(-0.25f, 0.28f)
    }

    fun recordPreferredTransition(context: Context, transId: String) {
        if (transId == "hard_cut" || transId.isBlank()) return
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = (sp.getString("fav_transitions", "") ?: "").split(",").filter { it.isNotBlank() }.toMutableList()
        cur.remove(transId)
        cur.add(0, transId)
        sp.edit().putString("fav_transitions", cur.take(4).joinToString(",")).apply()
    }

    fun getPreferredTransitions(context: Context): List<String> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return (sp.getString("fav_transitions", "") ?: "").split(",").filter { it.isNotBlank() }
    }

    fun getSelfLearnedWeights(context: Context): SelfLearnedWeights {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return SelfLearnedWeights(
            scalePenaltyBoost = sp.getFloat("learn_scale_boost", 0f).coerceIn(0f, 0.35f),
            beatSnapTolerance = sp.getFloat("learn_beat_tol", 0.62f).coerceIn(0.62f, 0.88f),
            endingFloorSec = sp.getFloat("learn_end_floor", 3.0f).coerceIn(3.0f, 4.2f),
            durationScaleCorrection = sp.getFloat("learn_dur_corr", 1.0f).coerceIn(0.88f, 1.14f),
            userTrimLengthBias = sp.getFloat("learn_user_trim_bias", 1.0f).coerceIn(0.85f, 1.18f),
            humanEditsLearned = sp.getInt("learn_human_edits", 0),
            totalSelfFixes = sp.getInt("learn_total_fixes", 0),
            passes90Plus = sp.getInt("learn_passes_90", 0)
        )
    }

    /**
     * Human-in-the-Loop Learning: learns silently from every manual clip delete, trim, or swap!
     */
    fun recordManualClipDelete(context: Context, tag: ColorTag) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "tag_${tag.id}"
        val cur = sp.getFloat(key, 0f)
        sp.edit()
            .putFloat(key, (cur - 0.04f).coerceIn(-0.25f, 0.25f))
            .putInt("learn_human_edits", sp.getInt("learn_human_edits", 0) + 1)
            .putInt("director_xp", sp.getInt("director_xp", 0) + 4)
            .apply()
    }

    fun recordManualClipTrim(context: Context, oldDurSec: Float, newDurSec: Float) {
        if (kotlin.math.abs(newDurSec - oldDurSec) < 0.25f) return
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val curBias = sp.getFloat("learn_user_trim_bias", 1.0f)
        val delta = if (newDurSec > oldDurSec) 0.025f else -0.025f
        sp.edit()
            .putFloat("learn_user_trim_bias", (curBias + delta).coerceIn(0.85f, 1.18f))
            .putInt("learn_human_edits", sp.getInt("learn_human_edits", 0) + 1)
            .putInt("director_xp", sp.getInt("director_xp", 0) + 3)
            .apply()
    }

    fun recordManualClipSwap(context: Context, chosenTag: ColorTag) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "tag_${chosenTag.id}"
        val cur = sp.getFloat(key, 0f)
        sp.edit()
            .putFloat(key, (cur + 0.05f).coerceIn(-0.25f, 0.25f))
            .putInt("learn_human_edits", sp.getInt("learn_human_edits", 0) + 1)
            .putInt("director_xp", sp.getInt("director_xp", 0) + 5)
            .apply()
    }

    /**
     * Records lessons learned from the 6-Stage Autonomous Self-Healing Review Loop!
     * Future AI Director generations automatically start with these improved weights.
     */
    fun recordSelfReviewLearning(
        context: Context,
        fixedCodes: Set<String>,
        finalScore: Int
    ) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var scaleBoost = sp.getFloat("learn_scale_boost", 0f)
        var beatTol = sp.getFloat("learn_beat_tol", 0.62f)
        var endFloor = sp.getFloat("learn_end_floor", 3.0f)
        var durCorr = sp.getFloat("learn_dur_corr", 1.0f)

        if ("TRIPLE_SAME_SCALE" in fixedCodes) scaleBoost = (scaleBoost + 0.06f).coerceIn(0f, 0.35f)
        if ("WEAK_BEAT_SYNC" in fixedCodes) beatTol = (beatTol + 0.05f).coerceIn(0.62f, 0.88f)
        if ("WEAK_ENDING" in fixedCodes) endFloor = (endFloor + 0.25f).coerceIn(3.0f, 4.2f)
        if ("DURATION_SHORT" in fixedCodes) durCorr = (durCorr + 0.03f).coerceIn(0.88f, 1.14f)
        if ("DURATION_LONG" in fixedCodes) durCorr = (durCorr - 0.03f).coerceIn(0.88f, 1.14f)

        val totalFixes = sp.getInt("learn_total_fixes", 0) + fixedCodes.size
        val passes90 = sp.getInt("learn_passes_90", 0) + if (finalScore >= 95) 1 else 0
        val xpGain = (fixedCodes.size * 4) + if (finalScore >= 95) 20 else if (finalScore >= 90) 12 else 5
        val xp = sp.getInt("director_xp", 0) + xpGain

        sp.edit()
            .putFloat("learn_scale_boost", scaleBoost)
            .putFloat("learn_beat_tol", beatTol)
            .putFloat("learn_end_floor", endFloor)
            .putFloat("learn_dur_corr", durCorr)
            .putInt("learn_total_fixes", totalFixes)
            .putInt("learn_passes_90", passes90)
            .putInt("director_xp", xp)
            .apply()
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
        val totalFixes = sp.getInt("learn_total_fixes", 0)
        val passes90 = sp.getInt("learn_passes_90", 0)
        val humanEdits = sp.getInt("learn_human_edits", 0)
        val dna = if (exports == 0 && totalFixes == 0 && humanEdits == 0 && bestVal <= 0.01f) {
            "標記 ★必用 或手動微調鏡頭後，大腦會持續向你學習專屬剪輯手感"
        } else {
            val parts = mutableListOf<String>()
            if (passes90 > 0) parts.add("95分+達標 ${passes90}次")
            if (humanEdits > 0) parts.add("學會你的習慣 ${humanEdits}次")
            if (totalFixes > 0) parts.add("自我精修 ${totalFixes}項")
            if (exports > 0) parts.add("完成 ${exports}支成片")
            if (bestVal > 0.01f && bestTag != null) parts.add("最愛：${bestTag.label}")
            parts.joinToString("｜")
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
     * Export personal Director DNA & Aesthetic Memory (v3: includes ALL 8 SelfLearnedWeights + 10 SubjectType weights!)
     * as portable JSON for backup / phone migration.
     */
    fun exportDnaJson(context: Context): String {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = org.json.JSONObject().apply {
            put("app", "TravelAIStudioPro")
            put("version", 3)
            put("director_xp", sp.getInt("director_xp", 0))
            put("export_count", sp.getInt("export_count", 0))
            put("last_lut", sp.getString("last_lut", "japanese_airy"))
            put("learn_scale_boost", sp.getFloat("learn_scale_boost", 0f).toDouble())
            put("learn_beat_tol", sp.getFloat("learn_beat_tol", 0.62f).toDouble())
            put("learn_end_floor", sp.getFloat("learn_end_floor", 3.0f).toDouble())
            put("learn_dur_corr", sp.getFloat("learn_dur_corr", 1.0f).toDouble())
            put("learn_user_trim_bias", sp.getFloat("learn_user_trim_bias", 1.0f).toDouble())
            put("learn_human_edits", sp.getInt("learn_human_edits", 0))
            put("learn_total_fixes", sp.getInt("learn_total_fixes", 0))
            put("learn_passes_90", sp.getInt("learn_passes_90", 0))
            val tags = org.json.JSONObject()
            ColorTag.entries.forEach { t ->
                tags.put(t.id, sp.getFloat("tag_${t.id}", 0f).toDouble())
            }
            put("tag_weights", tags)
            val subjs = org.json.JSONObject()
            com.travelaieditor.nativeapp.model.SubjectType.entries.forEach { s ->
                subjs.put(s.id, sp.getFloat("subj_${s.id}", 0f).toDouble())
            }
            put("subject_weights", subjs)
            put("fav_transitions", sp.getString("fav_transitions", "") ?: "")
        }
        return obj.toString()
    }

    /**
     * Restore personal Director DNA (supports v2 & v3) from exported JSON string.
     */
    fun importDnaJson(context: Context, jsonStr: String): Boolean {
        return try {
            val obj = org.json.JSONObject(jsonStr.trim())
            if (obj.optString("app") != "TravelAIStudioPro") return false
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            sp.putInt("director_xp", obj.optInt("director_xp", 0))
            sp.putInt("export_count", obj.optInt("export_count", 0))
            sp.putString("last_lut", obj.optString("last_lut", "japanese_airy"))
            if (obj.has("learn_scale_boost")) sp.putFloat("learn_scale_boost", obj.optDouble("learn_scale_boost", 0.0).toFloat().coerceIn(0f, 0.35f))
            if (obj.has("learn_beat_tol")) sp.putFloat("learn_beat_tol", obj.optDouble("learn_beat_tol", 0.62).toFloat().coerceIn(0.62f, 0.88f))
            if (obj.has("learn_end_floor")) sp.putFloat("learn_end_floor", obj.optDouble("learn_end_floor", 3.0).toFloat().coerceIn(3.0f, 4.2f))
            if (obj.has("learn_dur_corr")) sp.putFloat("learn_dur_corr", obj.optDouble("learn_dur_corr", 1.0).toFloat().coerceIn(0.88f, 1.14f))
            if (obj.has("learn_user_trim_bias")) sp.putFloat("learn_user_trim_bias", obj.optDouble("learn_user_trim_bias", 1.0).toFloat().coerceIn(0.85f, 1.18f))
            if (obj.has("learn_human_edits")) sp.putInt("learn_human_edits", obj.optInt("learn_human_edits", 0))
            if (obj.has("learn_total_fixes")) sp.putInt("learn_total_fixes", obj.optInt("learn_total_fixes", 0))
            if (obj.has("learn_passes_90")) sp.putInt("learn_passes_90", obj.optInt("learn_passes_90", 0))
            val tags = obj.optJSONObject("tag_weights")
            if (tags != null) {
                ColorTag.entries.forEach { t ->
                    sp.putFloat("tag_${t.id}", tags.optDouble(t.id, 0.0).toFloat().coerceIn(-0.25f, 0.25f))
                }
            }
            val subjs = obj.optJSONObject("subject_weights")
            if (subjs != null) {
                com.travelaieditor.nativeapp.model.SubjectType.entries.forEach { s ->
                    sp.putFloat("subj_${s.id}", subjs.optDouble(s.id, 0.0).toFloat().coerceIn(-0.22f, 0.25f))
                }
            }
            if (obj.has("fav_transitions")) {
                sp.putString("fav_transitions", obj.optString("fav_transitions", ""))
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
