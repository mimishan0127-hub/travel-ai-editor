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
    const val FEATURE_SCHEMA_VERSION = 240
    const val RULE_SCHEMA_VERSION = 250
    const val CACHE_SCHEMA_VERSION = 240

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
                put("musicGenreHint", m.musicGenreHint)
            }
            val tmpMusic = File(file.parentFile, "${file.name}.tmp")
            tmpMusic.writeText(obj.toString())
            if (!tmpMusic.renameTo(file)) { file.writeText(obj.toString()); tmpMusic.delete() }
        } catch (_: Exception) {}
    }

    fun loadMusicCache(
        context: Context,
        fingerprint: String,
        uri: Uri,
        displayName: String,
        allowLegacySchema: Boolean = false
    ): MusicItem? {
        return try {
            val file = File(cacheDir(context), "music_$fingerprint.json")
            if (!file.exists()) return null
            val o = JSONObject(file.readText())
            val ver = o.optInt("schemaVersion", 0)
            if (ver != CACHE_SCHEMA_VERSION && ver < 230 && !(allowLegacySchema && ver >= 18)) return null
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
                musicGenreHint = o.optString("musicGenreHint", ""),
                analysisVersion = CACHE_SCHEMA_VERSION
            )
        } catch (_: Exception) {
            null
        }
    }

    /** v12.0 Persistent Video Analysis Fingerprint Cache (B2 Fix — 100x instant reload across projects!). */
    fun saveVideoCache(
        context: Context,
        fingerprint: String,
        video: com.travelaieditor.nativeapp.model.VideoItem,
        slices: List<com.travelaieditor.nativeapp.model.SelectClip>
    ) {
        try {
            val obj = JSONObject().apply {
                put("schemaVersion", CACHE_SCHEMA_VERSION)
                put("video", JSONObject().apply {
                    put("durationSec", video.durationSec.toDouble())
                    put("width", video.width)
                    put("height", video.height)
                    put("capturedAtMs", video.capturedAtMs)
                    if (video.gpsLat != null) put("gpsLat", video.gpsLat)
                    if (video.gpsLng != null) put("gpsLng", video.gpsLng)
                    put("qualityScore", video.qualityScore.toDouble())
                })
                val arr = JSONArray()
                slices.forEach { s ->
                    arr.put(JSONObject().apply {
                        put("inSec", s.inSec.toDouble())
                        put("outSec", s.outSec.toDouble())
                        put("stableInSec", s.stableInSec.toDouble())
                        put("stableOutSec", s.stableOutSec.toDouble())
                        put("capturedAtMs", s.capturedAtMs)
                        if (s.gpsLat != null) put("gpsLat", s.gpsLat)
                        if (s.gpsLng != null) put("gpsLng", s.gpsLng)
                        put("colorTag", s.colorTag.name)
                        put("rollType", s.rollType)
                        put("qualityScore", s.qualityScore.toDouble())
                        put("highlightScore", s.highlightScore.toDouble())
                        put("motionScore", s.motionScore.toDouble())
                        put("centerPop", s.centerPop.toDouble())
                        put("emptyGround", s.emptyGround)
                        put("visualClutter", s.visualClutter)
                        put("fastPanBlur", s.fastPanBlur)
                        put("endsWithSettle", s.endsWithSettle)
                        put("peakSec", s.peakSec.toDouble())
                        put("coreStartSec", s.coreStartSec.toDouble())
                        put("coreEndSec", s.coreEndSec.toDouble())
                        put("rawLabels", JSONArray(s.rawLabels))
                        put("subClusterTag", s.subClusterTag)
                        put("panX", s.panX.toDouble())
                        put("focusX", s.focusX.toDouble())
                        put("focusY", s.focusY.toDouble())
                        put("focusStartX", s.focusStartX.toDouble())
                        put("focusEndX", s.focusEndX.toDouble())
                        put("colorTemp", s.colorTemp.toDouble())
                        put("shotScale", s.shotScale.name)
                        put("lightingMood", s.lightingMood.name)
                        put("hasPeople", s.hasPeople)
                        put("hasSpeech", s.hasSpeech)
                        put("personRole", s.personRole.name)
                        put("faceAreaRatio", s.faceAreaRatio.toDouble())
                        put("faceSig", JSONArray(s.faceSig.map { it.toDouble() }))
                        put("semanticSig", JSONArray(s.semanticSig.map { it.toDouble() }))
                        put("subjectType", s.subjectType.name)
                        put("subjectClarity", s.subjectClarity.toDouble())
                        put("aestheticScore", s.aestheticScore.toDouble())
                        put("detectedSignText", s.detectedSignText)
                        put("hasActionPose", s.hasActionPose)
                        put("audioSceneTag", s.audioSceneTag)
                        put("lufsNormGain", s.lufsNormGain.toDouble())
                        put("colorSig", JSONArray(s.colorSig.map { it.toDouble() }))
                        put("summary", s.summary)
                        put("excluded", s.excluded)
                        put("mustInclude", s.mustInclude)
                        put("isMemoryLocked", s.isMemoryLocked)
                        put("dayIndex", s.dayIndex)
                        put("sceneGroupId", s.sceneGroupId)
                        put("actionStartSec", s.actionStartSec.toDouble())
                        put("actionHoldEndSec", s.actionHoldEndSec.toDouble())
                        put("horizonTiltDeg", s.horizonTiltDeg.toDouble())
                        put("isWhipPan", s.isWhipPan)
                        put("isBokeh", s.isBokeh)
                        put("shallowDepthScore", s.shallowDepthScore.toDouble())
                        put("foregroundWipeSec", s.foregroundWipeSec.toDouble())
                        put("exclamationSec", s.exclamationSec.toDouble())
                        put("visualLuminance", s.visualLuminance.toDouble())
                        put("clipTopSummary", s.clipTopSummary)
                        put("faceExpressionLabel", s.faceExpressionLabel)
                        put("nimaScore10", s.nimaScore10.toDouble())
                        put("sourceAspectRatio", s.sourceAspectRatio.toDouble())
                        put("captureFps", s.captureFps.toDouble())
                        put("isHdr10Bit", s.isHdr10Bit)
                        put("isSilentTimelapse", s.isSilentTimelapse)
                        put("geoSpotName", s.geoSpotName)
                        put("albumBucketName", s.albumBucketName)
                        put("captureHourOfDay", s.captureHourOfDay)
                        put("headYawDeg", s.headYawDeg.toDouble())
                        put("subjectTopY", s.subjectTopY.toDouble())
                        put("isBacklitDarkSubject", s.isBacklitDarkSubject)
                        put("hasBackViewPose", s.hasBackViewPose)
                        put("clipAestheticDelta", s.clipAestheticDelta.toDouble())
                        put("clipCriticNote", s.clipCriticNote)
                        // v14.0 10-Axis Full-Spectrum DNA
                        if (s.secondarySubject != null) put("secondarySubject", s.secondarySubject.name)
                        put("personBehaviorTag", s.personBehaviorTag)
                        put("isGroupHero", s.isGroupHero)
                        put("isAnimalHero", s.isAnimalHero)
                        put("regionCode", s.regionCode)
                        put("regionSource", s.regionSource)
                        put("emotionalEnergy", s.emotionalEnergy.toDouble())
                        put("moodTone", s.moodTone)
                        put("storyRole", s.storyRole)
                        put("trajectoryType", s.trajectoryType)
                        put("minReadabilitySec", s.minReadabilitySec.toDouble())
                        put("isAwkwardExpr", s.isAwkwardExpr)
                        put("privacyCaution", s.privacyCaution)
                        put("audioCutFitness", s.audioCutFitness)
                        put("nativeAudioPriority", s.nativeAudioPriority)
                        put("windClippedNoise", s.windClippedNoise)
                        put("siblingGroupId", s.siblingGroupId)
                        put("tripUniqueness", s.tripUniqueness.toDouble())
                        put("isStepProgression", s.isStepProgression)
                        put("envProfile", s.envProfile)
                        put("captureGrammar", s.captureGrammar)
                        put("rescuedInStage56", s.rescuedInStage56)
                        put("faceCroppedRatio", s.faceCroppedRatio.toDouble())
                        put("headCutRatio", s.headCutRatio.toDouble())
                        put("foregroundFaceCount", s.foregroundFaceCount)
                        put("trimmedHeadBadSec", s.trimmedHeadBadSec.toDouble())
                        put("trimmedTailBadSec", s.trimmedTailBadSec.toDouble())
                        put("forensicNotebook", s.forensicNotebook)
                        put("root1Entity", s.root1Entity)
                        put("root2Activity", s.root2Activity)
                        put("root3Place", s.root3Place)
                        put("root4Climate", s.root4Climate)
                        put("root5Intent", s.root5Intent)
                        put("secondarySubjectType", s.secondarySubjectType?.name ?: "")
                        put("root6NarrativeRole", s.root6NarrativeRole)
                        put("cameraGrammarTag", s.cameraGrammarTag)
                        val msArr = JSONArray()
                        s.microSamples.forEach { ms ->
                            msArr.put(JSONObject().apply {
                                put("t", ms.tSec.toDouble())
                                put("a", ms.appeal.toDouble())
                                put("m", ms.motion.toDouble())
                                put("l", ms.luma.toDouble())
                                put("x", ms.focusX.toDouble())
                                put("y", ms.faceTopY.toDouble())
                                put("f", ms.faceAreaRatio.toDouble())
                                if (ms.faceCropped) put("fc", true)
                                if (ms.headCut) put("hc", true)
                                if (ms.bigHead) put("bh", true)
                                if (ms.smileProb > 0.05f) put("sm", ms.smileProb.toDouble())
                                if (ms.eyesOpenProb < 0.95f) put("eo", ms.eyesOpenProb.toDouble())
                                if (ms.speechActive) put("sp", true)
                            })
                        }
                        put("microSamples", msArr)
                    })
                }
                put("slices", arr)
            }
            val target = File(cacheDir(context), "video_$fingerprint.json")
            val tmp = File(cacheDir(context), "video_${fingerprint}_${System.nanoTime()}.tmp")
            tmp.writeText(obj.toString())
            try {
                java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                if (!tmp.renameTo(target)) { target.writeText(obj.toString()); tmp.delete() }
            }
        } catch (_: Exception) {}
    }

    fun loadVideoCache(
        context: Context,
        fingerprint: String,
        uri: Uri,
        displayName: String,
        allowLegacySchema: Boolean = false
    ): Pair<com.travelaieditor.nativeapp.model.VideoItem, List<com.travelaieditor.nativeapp.model.SelectClip>>? {
        return try {
            val file = File(cacheDir(context), "video_$fingerprint.json")
            if (!file.exists()) return null
            val root = JSONObject(file.readText())
            val ver = root.optInt("schemaVersion", 0)
            if (ver != CACHE_SCHEMA_VERSION && ver < 230 && !(allowLegacySchema && ver >= 18)) return null
            val vObj = root.optJSONObject("video") ?: return null
            val sArr = root.optJSONArray("slices") ?: return null
            val videoId = java.util.UUID.randomUUID().toString()
            val durSec = vObj.optDouble("durationSec", 5.0).toFloat()
            val video = com.travelaieditor.nativeapp.model.VideoItem(
                id = videoId,
                uri = uri,
                displayName = displayName,
                durationSec = durSec,
                width = vObj.optInt("width", 1920),
                height = vObj.optInt("height", 1080),
                capturedAtMs = vObj.optLong("capturedAtMs", 0L),
                gpsLat = if (!vObj.isNull("gpsLat")) vObj.optDouble("gpsLat").takeIf { it.isFinite() } else null,
                gpsLng = if (!vObj.isNull("gpsLng")) vObj.optDouble("gpsLng").takeIf { it.isFinite() } else null,
                qualityScore = vObj.optDouble("qualityScore", 0.7).toFloat(),
                thumbnail = null
            )
            fun fList(o: JSONObject, k: String): List<Float> =
                (o.optJSONArray(k) ?: JSONArray()).let { a -> List(a.length()) { i -> a.optDouble(i, 0.0).toFloat() } }
            fun sList(o: JSONObject, k: String): List<String> =
                (o.optJSONArray(k) ?: JSONArray()).let { a -> List(a.length()) { i -> a.optString(i, "") }.filter { it.isNotBlank() } }

            val slices = List(sArr.length()) { idx ->
                val o = sArr.getJSONObject(idx)
                com.travelaieditor.nativeapp.model.SelectClip(
                    videoId = videoId,
                    uri = uri,
                    displayName = displayName,
                    sourceDurationSec = durSec,
                    inSec = o.optDouble("inSec", 0.0).toFloat(),
                    outSec = o.optDouble("outSec", 3.0).toFloat(),
                    stableInSec = o.optDouble("stableInSec", 0.0).toFloat(),
                    stableOutSec = o.optDouble("stableOutSec", 3.0).toFloat(),
                    capturedAtMs = o.optLong("capturedAtMs", video.capturedAtMs),
                    gpsLat = if (o.has("gpsLat")) o.optDouble("gpsLat") else video.gpsLat,
                    gpsLng = if (o.has("gpsLng")) o.optDouble("gpsLng") else video.gpsLng,
                    colorTag = runCatching { com.travelaieditor.nativeapp.model.ColorTag.valueOf(o.optString("colorTag", "BLUE")) }.getOrDefault(com.travelaieditor.nativeapp.model.ColorTag.BLUE),
                    rollType = o.optString("rollType", "B"),
                    qualityScore = o.optDouble("qualityScore", 0.7).toFloat(),
                    highlightScore = o.optDouble("highlightScore", 0.7).toFloat(),
                    motionScore = o.optDouble("motionScore", 0.45).toFloat(),
                    centerPop = o.optDouble("centerPop", 0.5).toFloat(),
                    emptyGround = o.optBoolean("emptyGround", false),
                    visualClutter = o.optBoolean("visualClutter", false),
                    fastPanBlur = o.optBoolean("fastPanBlur", false),
                    endsWithSettle = o.optBoolean("endsWithSettle", false),
                    peakSec = o.optDouble("peakSec", 1.5).toFloat(),
                    coreStartSec = o.optDouble("coreStartSec", 0.8).toFloat(),
                    coreEndSec = o.optDouble("coreEndSec", 2.2).toFloat(),
                    rawLabels = sList(o, "rawLabels"),
                    subClusterTag = o.optString("subClusterTag", ""),
                    panX = o.optDouble("panX", 0.0).toFloat(),
                    focusX = o.optDouble("focusX", 0.5).toFloat(),
                    focusY = o.optDouble("focusY", 0.5).toFloat(),
                    focusStartX = o.optDouble("focusStartX", 0.5).toFloat(),
                    focusEndX = o.optDouble("focusEndX", 0.5).toFloat(),
                    colorTemp = o.optDouble("colorTemp", 0.0).toFloat(),
                    shotScale = runCatching { com.travelaieditor.nativeapp.model.ShotScale.valueOf(o.optString("shotScale", "MEDIUM")) }.getOrDefault(com.travelaieditor.nativeapp.model.ShotScale.MEDIUM),
                    lightingMood = runCatching { com.travelaieditor.nativeapp.model.LightingMood.valueOf(o.optString("lightingMood", "DAYLIGHT")) }.getOrDefault(com.travelaieditor.nativeapp.model.LightingMood.DAYLIGHT),
                    hasPeople = o.optBoolean("hasPeople", false),
                    hasSpeech = o.optBoolean("hasSpeech", false),
                    personRole = runCatching { com.travelaieditor.nativeapp.model.PersonRole.valueOf(o.optString("personRole", "NONE")) }.getOrDefault(com.travelaieditor.nativeapp.model.PersonRole.NONE),
                    faceAreaRatio = o.optDouble("faceAreaRatio", 0.0).toFloat(),
                    faceSig = fList(o, "faceSig"),
                    semanticSig = fList(o, "semanticSig"),
                    subjectType = runCatching { com.travelaieditor.nativeapp.model.SubjectType.valueOf(o.optString("subjectType", "AMBIENT_BROLL")) }.getOrDefault(com.travelaieditor.nativeapp.model.SubjectType.AMBIENT_BROLL),
                    subjectClarity = o.optDouble("subjectClarity", 0.65).toFloat(),
                    aestheticScore = o.optDouble("aestheticScore", 0.68).toFloat(),
                    detectedSignText = o.optString("detectedSignText", ""),
                    hasActionPose = o.optBoolean("hasActionPose", false),
                    audioSceneTag = o.optString("audioSceneTag", "clean"),
                    lufsNormGain = o.optDouble("lufsNormGain", 1.0).toFloat(),
                    colorSig = fList(o, "colorSig"),
                    summary = o.optString("summary", ""),
                    excluded = o.optBoolean("excluded", false),
                    mustInclude = o.optBoolean("mustInclude", false),
                    isMemoryLocked = o.optBoolean("isMemoryLocked", false),
                    dayIndex = o.optInt("dayIndex", 1),
                    sceneGroupId = o.optInt("sceneGroupId", 0),
                    actionStartSec = o.optDouble("actionStartSec", 0.0).toFloat(),
                    actionHoldEndSec = o.optDouble("actionHoldEndSec", 3.0).toFloat(),
                    horizonTiltDeg = o.optDouble("horizonTiltDeg", 0.0).toFloat(),
                    isWhipPan = o.optBoolean("isWhipPan", false),
                    isBokeh = o.optBoolean("isBokeh", false),
                    shallowDepthScore = o.optDouble("shallowDepthScore", 0.5).toFloat(),
                    foregroundWipeSec = o.optDouble("foregroundWipeSec", -1.0).toFloat(),
                    exclamationSec = o.optDouble("exclamationSec", -1.0).toFloat(),
                    visualLuminance = o.optDouble("visualLuminance", 0.5).toFloat(),
                    clipTopSummary = o.optString("clipTopSummary", ""),
                    faceExpressionLabel = o.optString("faceExpressionLabel", ""),
                    nimaScore10 = o.optDouble("nimaScore10", 0.0).toFloat(),
                    sourceAspectRatio = o.optDouble("sourceAspectRatio", 1.777).toFloat(),
                    captureFps = o.optDouble("captureFps", 30.0).toFloat(),
                    isHdr10Bit = o.optBoolean("isHdr10Bit", false),
                    isSilentTimelapse = o.optBoolean("isSilentTimelapse", false),
                    geoSpotName = o.optString("geoSpotName", ""),
                    albumBucketName = o.optString("albumBucketName", ""),
                    captureHourOfDay = o.optInt("captureHourOfDay", -1),
                    headYawDeg = o.optDouble("headYawDeg", 0.0).toFloat(),
                    subjectTopY = o.optDouble("subjectTopY", 0.25).toFloat(),
                    isBacklitDarkSubject = o.optBoolean("isBacklitDarkSubject", false),
                    hasBackViewPose = o.optBoolean("hasBackViewPose", false),
                    clipAestheticDelta = o.optDouble("clipAestheticDelta", 0.0).toFloat(),
                    clipCriticNote = o.optString("clipCriticNote", ""),
                    secondarySubject = if (o.has("secondarySubject")) runCatching { com.travelaieditor.nativeapp.model.SubjectType.valueOf(o.optString("secondarySubject")) }.getOrNull() else null,
                    personBehaviorTag = o.optString("personBehaviorTag", "NONE"),
                    isGroupHero = o.optBoolean("isGroupHero", false),
                    isAnimalHero = o.optBoolean("isAnimalHero", false),
                    regionCode = o.optString("regionCode", "AUTO"),
                    regionSource = o.optString("regionSource", ""),
                    emotionalEnergy = o.optDouble("emotionalEnergy", 0.50).toFloat(),
                    moodTone = o.optString("moodTone", "CASUAL_FILLER"),
                    storyRole = o.optString("storyRole", "EXPERIENCE"),
                    trajectoryType = o.optString("trajectoryType", "STATIC_HOLD"),
                    minReadabilitySec = o.optDouble("minReadabilitySec", 1.4).toFloat(),
                    isAwkwardExpr = o.optBoolean("isAwkwardExpr", false),
                    privacyCaution = o.optBoolean("privacyCaution", false),
                    audioCutFitness = o.optString("audioCutFitness", "A_GROOVE"),
                    nativeAudioPriority = o.optBoolean("nativeAudioPriority", false),
                    windClippedNoise = o.optBoolean("windClippedNoise", false),
                    siblingGroupId = o.optInt("siblingGroupId", 0),
                    tripUniqueness = o.optDouble("tripUniqueness", 0.80).toFloat(),
                    isStepProgression = o.optBoolean("isStepProgression", false),
                    envProfile = o.optString("envProfile", "CLEAR"),
                    captureGrammar = o.optString("captureGrammar", "NORMAL"),
                    rescuedInStage56 = o.optBoolean("rescuedInStage56", false),
                    faceCroppedRatio = o.optDouble("faceCroppedRatio", 0.0).toFloat(),
                    headCutRatio = o.optDouble("headCutRatio", 0.0).toFloat(),
                    foregroundFaceCount = o.optInt("foregroundFaceCount", 0),
                    trimmedHeadBadSec = o.optDouble("trimmedHeadBadSec", 0.0).toFloat(),
                    trimmedTailBadSec = o.optDouble("trimmedTailBadSec", 0.0).toFloat(),
                    forensicNotebook = o.optString("forensicNotebook", ""),
                    root1Entity = o.optString("root1Entity", ""),
                    root2Activity = o.optString("root2Activity", ""),
                    root3Place = o.optString("root3Place", ""),
                    root4Climate = o.optString("root4Climate", ""),
                    root5Intent = o.optString("root5Intent", ""),
                    secondarySubjectType = o.optString("secondarySubjectType", "").takeIf { it.isNotBlank() }?.let { runCatching { com.travelaieditor.nativeapp.model.SubjectType.valueOf(it) }.getOrNull() },
                    root6NarrativeRole = o.optString("root6NarrativeRole", ""),
                    cameraGrammarTag = o.optString("cameraGrammarTag", ""),
                    microSamples = (o.optJSONArray("microSamples") ?: JSONArray()).let { ma ->
                        List(ma.length()) { mi ->
                            val mo = ma.getJSONObject(mi)
                            com.travelaieditor.nativeapp.model.ClipMicroSample(
                                tSec = mo.optDouble("t", 0.0).toFloat(),
                                appeal = mo.optDouble("a", 0.7).toFloat(),
                                motion = mo.optDouble("m", 0.25).toFloat(),
                                luma = mo.optDouble("l", 0.5).toFloat(),
                                focusX = mo.optDouble("x", 0.5).toFloat(),
                                faceTopY = mo.optDouble("y", 0.25).toFloat(),
                                faceAreaRatio = mo.optDouble("f", 0.0).toFloat(),
                                faceCropped = mo.optBoolean("fc", false),
                                headCut = mo.optBoolean("hc", false),
                                bigHead = mo.optBoolean("bh", false),
                                smileProb = mo.optDouble("sm", 0.0).toFloat(),
                                eyesOpenProb = mo.optDouble("eo", 1.0).toFloat(),
                                speechActive = mo.optBoolean("sp", false)
                            )
                        }
                    }
                )
            }
            video to slices
        } catch (_: Exception) {
            null
        }
    }

    /**
     * v18.6 Stage 1 Persistent Checkpoint Cache:
     * Saves each video's lightweight 0.25s heatmap & HD OCR (~6KB JSON) immediately after Stage 1 finishes
     * so interrupted or cancelled 50+ video imports resume instantly without re-scanning completed videos!
     */
    fun saveStage1Profile(
        context: Context,
        profile: MediaAnalyzer.VideoFullScanProfile
    ) {
        try {
            val obj = JSONObject().apply {
                put("schemaVersion", CACHE_SCHEMA_VERSION)
                put("durationSec", profile.durationSec.toDouble())
                put("width", profile.width)
                put("height", profile.height)
                put("capturedAtMs", profile.capturedAtMs)
                if (profile.gpsLat != null) put("gpsLat", profile.gpsLat)
                if (profile.gpsLng != null) put("gpsLng", profile.gpsLng)
                put("geoSpotName", profile.geoSpotName)
                put("albumBucketName", profile.albumBucketName)
                put("captureHourOfDay", profile.captureHourOfDay)
                put("captureFps", profile.captureFps.toDouble())
                put("isHdr10Bit", profile.isHdr10Bit)
                put("isSilentTimelapse", profile.isSilentTimelapse)
                put("hdOcrSignText", profile.hdOcrSignText)
                put("hdOcrRegion", profile.hdOcrRegion)
                val fArr = JSONArray()
                profile.frames.forEach { f ->
                    fArr.put(JSONObject().apply {
                        put("t", f.timeSec.toDouble())
                        put("a", f.appeal.toDouble())
                        put("m", f.motion.toDouble())
                        put("l", f.meanLuma.toDouble())
                        if (f.isPocketOrBlown) put("p", true)
                        put("c", JSONArray(f.colorSig.map { it.toDouble() }))
                    })
                }
                put("frames", fArr)
                val wArr = JSONArray()
                profile.candidateWindows.forEach { (s, e) ->
                    wArr.put(JSONArray().put(s.toDouble()).put(e.toDouble()))
                }
                put("candidateWindows", wArr)
            }
            val target = File(cacheDir(context), "stage1_${profile.fingerprint}.json")
            val tmp = File(cacheDir(context), "stage1_${profile.fingerprint}_${System.nanoTime()}.tmp")
            tmp.writeText(obj.toString())
            try {
                java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                if (!tmp.renameTo(target)) { target.writeText(obj.toString()); tmp.delete() }
            }
        } catch (_: Exception) {}
    }

    fun loadStage1Profile(
        context: Context,
        fingerprint: String,
        uri: Uri,
        displayName: String
    ): MediaAnalyzer.VideoFullScanProfile? {
        return try {
            val file = File(cacheDir(context), "stage1_$fingerprint.json")
            if (!file.exists()) return null
            val o = JSONObject(file.readText())
            if (o.optInt("schemaVersion", 0) != CACHE_SCHEMA_VERSION) return null
            val fArr = o.optJSONArray("frames") ?: JSONArray()
            val frames = List(fArr.length()) { i ->
                val fo = fArr.getJSONObject(i)
                val cArr = fo.optJSONArray("c") ?: JSONArray()
                MediaAnalyzer.VideoScanFrame(
                    timeSec = fo.optDouble("t", 0.0).toFloat(),
                    appeal = fo.optDouble("a", 0.5).toFloat(),
                    motion = fo.optDouble("m", 0.3).toFloat(),
                    meanLuma = fo.optDouble("l", 0.5).toFloat(),
                    isPocketOrBlown = fo.optBoolean("p", false),
                    colorSig = List(cArr.length()) { ci -> cArr.optDouble(ci, 0.0).toFloat() }
                )
            }
            val wArr = o.optJSONArray("candidateWindows") ?: JSONArray()
            val windows = List(wArr.length()) { i ->
                val wa = wArr.getJSONArray(i)
                wa.optDouble(0, 0.0).toFloat() to wa.optDouble(1, 0.0).toFloat()
            }
            MediaAnalyzer.VideoFullScanProfile(
                uri = uri,
                displayName = displayName,
                fingerprint = fingerprint,
                durationSec = o.optDouble("durationSec", 5.0).toFloat(),
                width = o.optInt("width", 1920),
                height = o.optInt("height", 1080),
                capturedAtMs = o.optLong("capturedAtMs", 0L),
                gpsLat = if (!o.isNull("gpsLat")) o.optDouble("gpsLat").takeIf { it.isFinite() } else null,
                gpsLng = if (!o.isNull("gpsLng")) o.optDouble("gpsLng").takeIf { it.isFinite() } else null,
                geoSpotName = o.optString("geoSpotName", ""),
                albumBucketName = o.optString("albumBucketName", ""),
                captureHourOfDay = o.optInt("captureHourOfDay", -1),
                captureFps = o.optDouble("captureFps", 30.0).toFloat(),
                isHdr10Bit = o.optBoolean("isHdr10Bit", false),
                isSilentTimelapse = o.optBoolean("isSilentTimelapse", false),
                hdOcrSignText = o.optString("hdOcrSignText", ""),
                hdOcrRegion = o.optString("hdOcrRegion", ""),
                frames = frames,
                candidateWindows = windows
            )
        } catch (_: Exception) {
            null
        }
    }

    fun getTotalCacheBytes(context: Context): Long {
        return try {
            cacheDir(context).listFiles()?.sumOf { it.length() } ?: 0L
        } catch (_: Exception) { 0L }
    }

    fun clearAllCache(context: Context) {
        try {
            cacheDir(context).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {}
    }
}
