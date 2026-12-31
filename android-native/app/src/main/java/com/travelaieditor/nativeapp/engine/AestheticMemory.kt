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

data class SavedLabelOverride(
    val subjectId: String,
    val personRoleId: String,
    val excluded: Boolean = false,
    val subClusterTag: String = ""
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
        if (!oldDurSec.isFinite() || !newDurSec.isFinite() || kotlin.math.abs(newDurSec - oldDurSec) < 0.25f) return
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
            put("media_label_overrides", sp.getString("media_label_overrides", "{}") ?: "{}")
            put("label_correction_matrix", sp.getString("label_correction_matrix", "{}") ?: "{}")
            put("defect_ledger", sp.getString("defect_ledger", "{}") ?: "{}")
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
            if (obj.has("media_label_overrides")) {
                sp.putString("media_label_overrides", obj.optString("media_label_overrides", "{}"))
            }
            if (obj.has("label_correction_matrix")) {
                sp.putString("label_correction_matrix", obj.optString("label_correction_matrix", "{}"))
            }
            if (obj.has("defect_ledger")) {
                sp.putString("defect_ledger", obj.optString("defect_ledger", "{}"))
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

    // ==================== v6.0 DUAL-LAYER PERMANENT LABEL CORRECTION MEMORY ====================

    fun buildMediaFingerprint(displayName: String, sourceDurationSec: Float, capturedAtMs: Long): String {
        val cleanName = displayName.trim().lowercase(java.util.Locale.US)
        val durTenths = (sourceDurationSec * 10f).toInt()
        val capBucket = if (capturedAtMs > 0L) capturedAtMs / 1000L else 0L
        return "$cleanName|$durTenths|$capBucket"
    }

    /**
     * Layer 1: Exact Media Fingerprint Override Store.
     * Even if the user deletes the project and re-imports the same videos,
     * the system immediately recalls the user's corrected subject & person role!
     */
    fun saveMediaLabelOverride(
        context: Context,
        displayName: String,
        sourceDurationSec: Float,
        capturedAtMs: Long,
        newSubject: com.travelaieditor.nativeapp.model.SubjectType,
        newRole: com.travelaieditor.nativeapp.model.PersonRole,
        excluded: Boolean = (newSubject == com.travelaieditor.nativeapp.model.SubjectType.NO_SUBJECT_DEFECT),
        subClusterTag: String = ""
    ) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fp = buildMediaFingerprint(displayName, sourceDurationSec, capturedAtMs)
        val root = try {
            org.json.JSONObject(sp.getString("media_label_overrides", "{}") ?: "{}")
        } catch (_: Exception) {
            org.json.JSONObject()
        }
        // Keep store bounded to 600 recent video fingerprints
        if (root.length() >= 600 && !root.has(fp)) {
            val firstKey = root.keys().asSequence().firstOrNull()
            if (firstKey != null) root.remove(firstKey)
        }
        val entry = org.json.JSONObject().apply {
            put("s", newSubject.id)
            put("r", newRole.id)
            put("x", excluded)
            put("c", subClusterTag)
        }
        root.put(fp, entry)
        sp.edit().putString("media_label_overrides", root.toString()).apply()
    }

    fun getMediaLabelOverride(
        context: Context,
        displayName: String,
        sourceDurationSec: Float,
        capturedAtMs: Long
    ): SavedLabelOverride? {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fp = buildMediaFingerprint(displayName, sourceDurationSec, capturedAtMs)
        return try {
            val root = org.json.JSONObject(sp.getString("media_label_overrides", "{}") ?: "{}")
            val entry = root.optJSONObject(fp) ?: return null
            SavedLabelOverride(
                subjectId = entry.optString("s", ""),
                personRoleId = entry.optString("r", "none"),
                excluded = entry.optBoolean("x", false),
                subClusterTag = entry.optString("c", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Layer 2: Label-Pair Negative/Positive Correction Matrix.
     * Learns cross-video generalization: if the user repeatedly corrects a misclassified ML label
     * (e.g. "Animal" on a temple figurine -> Architecture), brand-new future trips stop making that mistake!
     */
    fun recordLabelCorrection(
        context: Context,
        rawLabels: List<String>,
        oldSubject: com.travelaieditor.nativeapp.model.SubjectType,
        newSubject: com.travelaieditor.nativeapp.model.SubjectType
    ) {
        if (oldSubject == newSubject || rawLabels.isEmpty()) return
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val matrix = try {
            org.json.JSONObject(sp.getString("label_correction_matrix", "{}") ?: "{}")
        } catch (_: Exception) {
            org.json.JSONObject()
        }
        for (raw in rawLabels.take(4)) {
            val lbl = raw.trim().lowercase(java.util.Locale.US)
            if (lbl.isBlank() || lbl in VisionTaxonomyCatalog.GENERIC_STOP_LABELS) continue
            val badKey = "$lbl->${oldSubject.id}"
            val goodKey = "$lbl->${newSubject.id}"
            val curBad = matrix.optDouble(badKey, 0.0).toFloat()
            val curGood = matrix.optDouble(goodKey, 0.0).toFloat()
            matrix.put(badKey, (curBad - 0.14f).coerceIn(-0.45f, 0.35f).toDouble())
            matrix.put(goodKey, (curGood + 0.08f).coerceIn(-0.45f, 0.35f).toDouble())
        }
        sp.edit().putString("label_correction_matrix", matrix.toString()).apply()
    }

    fun getLabelCorrectionDelta(
        context: Context,
        rawLabelLower: String,
        target: com.travelaieditor.nativeapp.model.SubjectType
    ): Float {
        return try {
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val matrix = org.json.JSONObject(sp.getString("label_correction_matrix", "{}") ?: "{}")
            matrix.optDouble("$rawLabelLower->${target.id}", 0.0).toFloat().coerceIn(-0.45f, 0.35f)
        } catch (_: Exception) {
            0f
        }
    }

    // ==================== v6.0 PERSISTENT DEFECT LEDGER (PREVENTIVE LEARNING) ====================

    fun recordDefectLedger(context: Context, encounteredCodes: Collection<String>) {
        if (encounteredCodes.isEmpty()) return
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ledger = try {
            org.json.JSONObject(sp.getString("defect_ledger", "{}") ?: "{}")
        } catch (_: Exception) {
            org.json.JSONObject()
        }
        for (code in encounteredCodes) {
            val cnt = ledger.optInt(code, 0)
            ledger.put(code, (cnt + 1).coerceAtMost(99))
        }
        sp.edit().putString("defect_ledger", ledger.toString()).apply()
    }

    fun getPersistentDefectLedger(context: Context): Map<String, Int> {
        return try {
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val ledger = org.json.JSONObject(sp.getString("defect_ledger", "{}") ?: "{}")
            val out = mutableMapOf<String, Int>()
            val it = ledger.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = ledger.optInt(k, 0)
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    // ==================== v7.0 ZERO-FRICTION IMPLICIT LEARNING (L1/L2/L3 + SNAPSHOTS) ====================

    /** L1: Learn personal cut-timing early/late preference via bounded EMA (max ±0.12s). */
    fun recordCutTimingOffset(context: Context, deltaSec: Float) {
        if (!deltaSec.isFinite() || kotlin.math.abs(deltaSec) > 0.45f) return
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cur = sp.getFloat("v7_cut_offset_sec", 0f)
        val next = (cur * 0.92f + deltaSec.coerceIn(-0.15f, 0.15f) * 0.08f).coerceIn(-0.12f, 0.12f)
        sp.edit().putFloat("v7_cut_offset_sec", next).apply()
    }

    fun getLearnedCutOffsetSec(context: Context): Float {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat("v7_cut_offset_sec", 0f).coerceIn(-0.12f, 0.12f)
    }

    /** L2: Zero-friction A/B Variation preference learning (chosen vs skipped variation avg clip length). */
    fun recordVariationPreference(context: Context, themeId: String, chosenAvgSec: Float, skippedAvgSec: Float) {
        if (!chosenAvgSec.isFinite() || !skippedAvgSec.isFinite() || kotlin.math.abs(chosenAvgSec - skippedAvgSec) < 0.15f) return
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "v7_theme_avg_sec_$themeId"
        val cur = sp.getFloat(key, chosenAvgSec)
        val next = (cur * 0.94f + chosenAvgSec.coerceIn(1.2f, 6.0f) * 0.06f).coerceIn(1.2f, 6.0f)
        sp.edit().putFloat(key, next).apply()
    }

    /** L3: Export Exemplar Fingerprint per ContentTheme + Automatic Rollback Snapshot! */
    fun recordExportExemplar(context: Context, doc: com.travelaieditor.nativeapp.model.TimelineDoc) {
        if (doc.clips.isEmpty()) return
        saveMemorySnapshot(context)
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val themeKey = "v7_exemplar_${doc.theme.id}"
        val avgSec = doc.totalPlaySec / doc.clips.size.coerceAtLeast(1)
        val curAvg = sp.getFloat("${themeKey}_avg_sec", avgSec)
        val nextAvg = (curAvg * 0.90f + avgSec.coerceIn(1.2f, 6.5f) * 0.10f).coerceIn(1.2f, 6.5f)
        val exports = sp.getInt("${themeKey}_count", 0) + 1
        sp.edit()
            .putFloat("${themeKey}_avg_sec", nextAvg)
            .putInt("${themeKey}_count", exports)
            .putString("${themeKey}_fav_lut", doc.lutId)
            .putString("${themeKey}_fav_beat_mode", doc.beatCutMode.name)
            .apply()
    }

    /** Versioned snapshot so user can 1-tap restore memory if preferences ever drift. */
    fun saveMemorySnapshot(context: Context) {
        try {
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val snap = org.json.JSONObject().apply {
                put("cut_offset", sp.getFloat("v7_cut_offset_sec", 0f).toDouble())
                put("label_matrix", sp.getString("label_correction_matrix", "{}") ?: "{}")
                put("savedAt", System.currentTimeMillis())
            }
            sp.edit().putString("v7_last_snapshot", snap.toString()).apply()
        } catch (_: Exception) {}
    }

    fun restoreLastMemorySnapshot(context: Context): Boolean {
        return try {
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val raw = sp.getString("v7_last_snapshot", null) ?: return false
            val snap = org.json.JSONObject(raw)
            sp.edit()
                .putFloat("v7_cut_offset_sec", snap.optDouble("cut_offset", 0.0).toFloat())
                .putString("label_correction_matrix", snap.optString("label_matrix", "{}"))
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }
}
