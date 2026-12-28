package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.travelaieditor.nativeapp.model.CutCueTier
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicSection
import com.travelaieditor.nativeapp.model.MusicStartSuggestion
import com.travelaieditor.nativeapp.model.MusicTransient
import com.travelaieditor.nativeapp.model.MusicalCutCue
import com.travelaieditor.nativeapp.model.RapidBurstZone
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * v7.0 Persistent Content-Fingerprinted Analysis Cache:
 * - Caches MusicAnalyzerV7 results by file fingerprint (displayName + byteSize + duration)
 *   so re-selecting a song or re-running analysis is instant!
 * - Tracks per-video analysis fingerprints so incremental re-analysis only processes new/changed videos.
 */
object AnalysisCacheStore {
    const val CACHE_SCHEMA_VERSION = 7

    private fun cacheDir(context: Context): File {
        val dir = File(context.filesDir, "v7_analysis_cache")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun computeFingerprint(context: Context, uri: Uri, durationHintSec: Float = 0f): String {
        var name = uri.lastPathSegment ?: "media"
        var size = -1L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0) name = c.getString(nIdx) ?: name
                    if (sIdx >= 0) size = c.getLong(sIdx)
                }
            }
        } catch (_: Exception) {}
        val raw = "v$CACHE_SCHEMA_VERSION|$name|$size|${(durationHintSec * 10).toInt()}"
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    }

    fun saveMusicCache(context: Context, fingerprint: String, m: MusicItem) {
        try {
            val file = File(cacheDir(context), "music_$fingerprint.json")
            val obj = JSONObject().apply {
                put("schemaVersion", CACHE_SCHEMA_VERSION)
                put("displayName", m.displayName)
                put("durationSec", m.durationSec.toDouble())
                put("bpm", m.bpm.toDouble())
                put("dropSec", m.dropSec.toDouble())
                put("beats", JSONArray(m.beats.map { it.toDouble() }))
                put("energyCurve", JSONArray(m.energyCurve.map { it.toDouble() }))
                put("tempoDensityCurve", JSONArray(m.tempoDensityCurve.map { it.toDouble() }))
                put("tensionCurve", JSONArray(m.tensionCurve.map { it.toDouble() }))
                put("vocalCurve", JSONArray(m.vocalCurve.map { it.toDouble() }))
                put("drumCurve", JSONArray(m.drumCurve.map { it.toDouble() }))
                put("pitchTensionCurve", JSONArray(m.pitchTensionCurve.map { it.toDouble() }))
                put("lufsCurve", JSONArray(m.lufsCurve.map { it.toDouble() }))
                val tArr = JSONArray()
                m.transients.forEach { tr ->
                    tArr.put(JSONObject().apply {
                        put("t", tr.timeSec.toDouble())
                        put("s", tr.strength.toDouble())
                        put("b", tr.band)
                    })
                }
                put("transients", tArr)
                val rbArr = JSONArray()
                m.rapidBursts.forEach { rb ->
                    rbArr.put(JSONObject().apply {
                        put("s", rb.startSec.toDouble())
                        put("h", JSONArray(rb.hits.map { it.toDouble() }))
                    })
                }
                put("rapidBursts", rbArr)
                put("phrasePoints", JSONArray(m.phrasePoints.map { it.toDouble() }))
                put("preDropBreathSec", m.preDropBreathSec.toDouble())
                put("introEndSec", m.introEndSec.toDouble())
                put("outroStartSec", m.outroStartSec.toDouble())
                put("strongDownbeats", JSONArray(m.strongDownbeats.map { it.toDouble() }))
                put("pauseStutterPoints", JSONArray(m.pauseStutterPoints.map { it.toDouble() }))
                put("dynamicShiftPoints", JSONArray(m.dynamicShiftPoints.map { it.toDouble() }))
                val cueArr = JSONArray()
                m.cutCues.forEach { c ->
                    cueArr.put(JSONObject().apply {
                        put("t", c.timeSec.toDouble())
                        put("r", c.tier.name)
                        put("k", c.kind)
                        put("s", c.strength.toDouble())
                    })
                }
                put("cutCues", cueArr)
                val secArr = JSONArray()
                m.sections.forEach { s ->
                    secArr.put(JSONObject().apply {
                        put("l", s.label)
                        put("s", s.startSec.toDouble())
                        put("e", s.endSec.toDouble())
                        put("en", s.avgEnergy.toDouble())
                        put("v", s.avgVocal.toDouble())
                    })
                }
                put("sections", secArr)
                val sugArr = JSONArray()
                m.startSuggestions.forEach { sg ->
                    sugArr.put(JSONObject().apply {
                        put("s", sg.startSec.toDouble())
                        put("e", sg.suggestedEndSec.toDouble())
                        put("l", sg.label)
                        put("r", sg.reason)
                        put("c", sg.colorHex)
                    })
                }
                put("startSuggestions", sugArr)
                put("moodLabel", m.moodLabel)
            }
            file.writeText(obj.toString())
        } catch (_: Exception) {}
    }

    fun loadMusicCache(context: Context, fingerprint: String, uri: Uri, displayName: String): MusicItem? {
        return try {
            val file = File(cacheDir(context), "music_$fingerprint.json")
            if (!file.exists()) return null
            val o = JSONObject(file.readText())
            if (o.optInt("schemaVersion", 0) != CACHE_SCHEMA_VERSION) return null
            fun fList(key: String): List<Float> =
                (o.optJSONArray(key) ?: JSONArray()).let { a -> List(a.length()) { i -> a.optDouble(i, 0.0).toFloat() } }

            val transients = (o.optJSONArray("transients") ?: JSONArray()).let { a ->
                List(a.length()) { i ->
                    val to = a.getJSONObject(i)
                    MusicTransient(to.optDouble("t", 0.0).toFloat(), to.optDouble("s", 0.5).toFloat(), to.optString("b", "KICK"))
                }
            }
            val rapidBursts = (o.optJSONArray("rapidBursts") ?: JSONArray()).let { a ->
                List(a.length()) { i ->
                    val ro = a.getJSONObject(i)
                    val hArr = ro.optJSONArray("h") ?: JSONArray()
                    RapidBurstZone(ro.optDouble("s", 0.0).toFloat(), List(hArr.length()) { hi -> hArr.optDouble(hi, 0.0).toFloat() })
                }
            }
            val cutCues = (o.optJSONArray("cutCues") ?: JSONArray()).let { a ->
                List(a.length()) { i ->
                    val co = a.getJSONObject(i)
                    MusicalCutCue(
                        timeSec = co.optDouble("t", 0.0).toFloat(),
                        tier = runCatching { CutCueTier.valueOf(co.optString("r", "B_BEAT")) }.getOrDefault(CutCueTier.B_BEAT),
                        kind = co.optString("k", "beat"),
                        strength = co.optDouble("s", 0.7).toFloat()
                    )
                }
            }
            val sections = (o.optJSONArray("sections") ?: JSONArray()).let { a ->
                List(a.length()) { i ->
                    val so = a.getJSONObject(i)
                    MusicSection(
                        label = so.optString("l", "verse"),
                        startSec = so.optDouble("s", 0.0).toFloat(),
                        endSec = so.optDouble("e", 10.0).toFloat(),
                        avgEnergy = so.optDouble("en", 0.5).toFloat(),
                        avgVocal = so.optDouble("v", 0.3).toFloat()
                    )
                }
            }
            val suggestions = (o.optJSONArray("startSuggestions") ?: JSONArray()).let { a ->
                List(a.length()) { i ->
                    val so = a.getJSONObject(i)
                    MusicStartSuggestion(
                        startSec = so.optDouble("s", 0.0).toFloat(),
                        suggestedEndSec = so.optDouble("e", 60.0).toFloat(),
                        label = so.optString("l", "推薦起點"),
                        reason = so.optString("r", ""),
                        colorHex = so.optLong("c", 0xFF34D399)
                    )
                }
            }
            MusicItem(
                uri = uri,
                displayName = displayName,
                durationSec = o.optDouble("durationSec", 120.0).toFloat(),
                bpm = o.optDouble("bpm", 116.0).toFloat(),
                dropSec = o.optDouble("dropSec", 20.0).toFloat(),
                beats = fList("beats"),
                energyCurve = fList("energyCurve"),
                tempoDensityCurve = fList("tempoDensityCurve"),
                tensionCurve = fList("tensionCurve"),
                transients = transients,
                rapidBursts = rapidBursts,
                phrasePoints = fList("phrasePoints"),
                preDropBreathSec = o.optDouble("preDropBreathSec", -1.0).toFloat(),
                introEndSec = o.optDouble("introEndSec", 8.0).toFloat(),
                outroStartSec = o.optDouble("outroStartSec", 0.0).toFloat(),
                strongDownbeats = fList("strongDownbeats"),
                pauseStutterPoints = fList("pauseStutterPoints"),
                dynamicShiftPoints = fList("dynamicShiftPoints"),
                startSuggestions = suggestions,
                moodLabel = o.optString("moodLabel", ""),
                vocalCurve = fList("vocalCurve"),
                drumCurve = fList("drumCurve"),
                pitchTensionCurve = fList("pitchTensionCurve"),
                lufsCurve = fList("lufsCurve"),
                cutCues = cutCues,
                sections = sections,
                analysisVersion = CACHE_SCHEMA_VERSION
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clearAllCache(context: Context) {
        try {
            cacheDir(context).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {}
    }
}
