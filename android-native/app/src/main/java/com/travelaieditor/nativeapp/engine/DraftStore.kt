package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.travelaieditor.nativeapp.model.AspectRatioMode
import com.travelaieditor.nativeapp.model.BeatCutMode
import com.travelaieditor.nativeapp.model.ColorTag
import com.travelaieditor.nativeapp.model.ContentTheme
import com.travelaieditor.nativeapp.model.HookStyle
import com.travelaieditor.nativeapp.model.LightingMood
import com.travelaieditor.nativeapp.model.MusicItem
import com.travelaieditor.nativeapp.model.MusicPlan
import com.travelaieditor.nativeapp.model.MusicTransient
import com.travelaieditor.nativeapp.model.PacingDensity
import com.travelaieditor.nativeapp.model.RapidBurstZone
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
import com.travelaieditor.nativeapp.model.SubtitleMode
import com.travelaieditor.nativeapp.model.TextOverlayLayer
import com.travelaieditor.nativeapp.model.TimelineClip
import com.travelaieditor.nativeapp.model.TimelineDoc
import com.travelaieditor.nativeapp.model.TransitionStrategy
import com.travelaieditor.nativeapp.model.VideoCodecMode
import com.travelaieditor.nativeapp.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max

data class DraftSummary(
    val id: String,
    val name: String,
    val videoCount: Int,
    val clipCount: Int,
    val updatedAtMs: Long,
    val totalPlaySec: Float = 0f,
    val coverThumbPath: String? = null
)

data class LoadedDraft(
    val id: String,
    val videos: List<VideoItem>,
    val musicList: List<MusicItem>,
    val selects: List<SelectClip>,
    val timeline: TimelineDoc
)

/**
 * Local Multi-Project Draft Auto-Save Store (like CapCut Draft Box):
 * Stores projects as compact JSON files in app-private storage (filesDir/drafts/).
 */
object DraftStore {

    private fun draftsDir(context: Context): File {
        val dir = File(context.filesDir, "drafts")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun thumbsDir(context: Context): File {
        val dir = File(context.cacheDir, "thumbs")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Automatically prunes disk thumbnail cache (>14 days old or >120 MB total) so phone storage stays lean!
     */
    fun pruneThumbCache(context: Context) {
        try {
            val files = thumbsDir(context).listFiles() ?: return
            val cutoff = System.currentTimeMillis() - 14L * 24L * 3600L * 1000L
            var remainingBytes = 0L
            val kept = mutableListOf<File>()
            for (f in files) {
                if (f.lastModified() < cutoff) {
                    f.delete()
                } else {
                    remainingBytes += f.length()
                    kept.add(f)
                }
            }
            val maxBytes = 120L * 1024L * 1024L
            if (remainingBytes > maxBytes) {
                kept.sortedBy { it.lastModified() }.forEach { f ->
                    if (remainingBytes <= maxBytes * 0.75) return
                    val len = f.length()
                    if (f.delete()) remainingBytes -= len
                }
            }
        } catch (_: Exception) {}
    }

    private fun thumbCacheFile(context: Context, uriStr: String, secInt: Int): File {
        val hash = "${uriStr}|$secInt".hashCode().toUInt().toString(16)
        return File(thumbsDir(context), "t_$hash.jpg")
    }

    fun listDrafts(context: Context): List<DraftSummary> {
        val files = draftsDir(context).listFiles { f -> f.extension == "json" } ?: return emptyList()
        return files.mapNotNull { file ->
            try {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                val tl = obj.optJSONObject("timeline")
                val cArr = tl?.optJSONArray("clips")
                var totalSec = 0f
                var coverPath: String? = null
                if (cArr != null && cArr.length() > 0) {
                    for (i in 0 until cArr.length()) {
                        val c = cArr.getJSONObject(i)
                        val dur = (c.optDouble("outSec", 3.0) - c.optDouble("inSec", 0.0)).coerceAtLeast(0.5)
                        val spd = c.optDouble("speed", 1.0).coerceAtLeast(0.5)
                        totalSec += (dur / spd).toFloat()
                    }
                    val firstC = cArr.getJSONObject(0)
                    val fUri = firstC.optString("uri", "")
                    val midSec = ((firstC.optDouble("inSec", 0.0) + firstC.optDouble("outSec", 3.0)) * 0.5).toInt()
                    val cf = thumbCacheFile(context, fUri, midSec)
                    if (cf.exists()) coverPath = cf.absolutePath
                }
                DraftSummary(
                    id = obj.getString("id"),
                    name = obj.optString("name", "未命名專案"),
                    videoCount = obj.optJSONArray("videos")?.length() ?: 0,
                    clipCount = cArr?.length() ?: 0,
                    updatedAtMs = obj.optLong("updatedAtMs", file.lastModified()),
                    totalPlaySec = totalSec,
                    coverThumbPath = coverPath
                )
            } catch (_: Exception) {
                null
            }
        }.sortedByDescending { it.updatedAtMs }
    }

    fun duplicateDraft(context: Context, draftId: String): String? {
        val src = File(draftsDir(context), "$draftId.json")
        if (!src.exists()) return null
        return try {
            val obj = JSONObject(src.readText(Charsets.UTF_8))
            val newId = java.util.UUID.randomUUID().toString()
            val oldName = obj.optString("name", "旅遊草稿")
            val newName = "${oldName.take(18)} (A/B副本)"
            obj.put("id", newId)
            obj.put("name", newName)
            obj.put("updatedAtMs", System.currentTimeMillis())
            obj.optJSONObject("timeline")?.put("projectName", newName)
            val dupTarget = File(draftsDir(context), "$newId.json")
            val dupTmp = File(draftsDir(context), "$newId.json.tmp")
            dupTmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!dupTmp.renameTo(dupTarget)) { dupTarget.writeText(obj.toString(), Charsets.UTF_8); dupTmp.delete() }
            newId
        } catch (_: Exception) {
            null
        }
    }

    fun deleteDraft(context: Context, draftId: String) {
        val f = File(draftsDir(context), "$draftId.json")
        if (f.exists()) f.delete()
    }

    fun saveDraft(
        context: Context,
        draftId: String,
        videos: List<VideoItem>,
        musicList: List<MusicItem>,
        selects: List<SelectClip>,
        timeline: TimelineDoc
    ) {
        try {
            val root = JSONObject()
            root.put("id", draftId)
            root.put("name", timeline.projectName.ifBlank { "我的旅遊影片" })
            root.put("updatedAtMs", System.currentTimeMillis())

            val vArr = JSONArray()
            videos.forEach { v ->
                vArr.put(JSONObject().apply {
                    put("id", v.id)
                    put("uri", v.uri.toString())
                    put("displayName", v.displayName)
                    put("durationSec", v.durationSec.toDouble())
                    put("width", v.width)
                    put("height", v.height)
                    put("capturedAtMs", v.capturedAtMs)
                    if (v.gpsLat != null) put("gpsLat", v.gpsLat)
                    if (v.gpsLng != null) put("gpsLng", v.gpsLng)
                    put("dayIndex", v.dayIndex)
                    put("qualityScore", v.qualityScore.toDouble())
                })
            }
            root.put("videos", vArr)

            val mArr = JSONArray()
            musicList.forEach { m ->
                mArr.put(JSONObject().apply {
                    put("id", m.id)
                    put("uri", m.uri.toString())
                    put("displayName", m.displayName)
                    put("durationSec", m.durationSec.toDouble())
                    put("bpm", m.bpm.toDouble())
                    put("dropSec", m.dropSec.toDouble())
                    put("beats", JSONArray(m.beats.take(1500).map { it.toDouble() }))
                    put("energyCurve", JSONArray(m.energyCurve.take(1200).map { it.toDouble() }))
                    put("musicGenreHint", m.musicGenreHint)
                    put("tempoDensityCurve", JSONArray(m.tempoDensityCurve.take(1200).map { it.toDouble() }))
                    put("tensionCurve", JSONArray(m.tensionCurve.take(1200).map { it.toDouble() }))
                    val tArr = JSONArray()
                    m.transients.take(1500).forEach { tr ->
                        tArr.put(JSONObject().apply {
                            put("t", tr.timeSec.toDouble())
                            put("s", tr.strength.toDouble())
                            put("b", tr.band)
                        })
                    }
                    put("transients", tArr)
                    val rbArr = JSONArray()
                    m.rapidBursts.take(200).forEach { rb ->
                        rbArr.put(JSONObject().apply {
                            put("s", rb.startSec.toDouble())
                            put("h", JSONArray(rb.hits.map { it.toDouble() }))
                        })
                    }
                    put("rapidBursts", rbArr)
                    put("phrasePoints", JSONArray(m.phrasePoints.take(600).map { it.toDouble() }))
                    put("preDropBreathSec", m.preDropBreathSec.toDouble())
                    put("introEndSec", m.introEndSec.toDouble())
                    put("outroStartSec", m.outroStartSec.toDouble())
                    put("strongDownbeats", JSONArray(m.strongDownbeats.take(800).map { it.toDouble() }))
                    put("pauseStutterPoints", JSONArray(m.pauseStutterPoints.take(400).map { it.toDouble() }))
                    put("dynamicShiftPoints", JSONArray(m.dynamicShiftPoints.take(400).map { it.toDouble() }))
                    val sugArr = JSONArray()
                    m.startSuggestions.take(12).forEach { sg ->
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
                    put("vocalCurve", JSONArray(m.vocalCurve.take(2400).map { it.toDouble() }))
                    put("drumCurve", JSONArray(m.drumCurve.take(2400).map { it.toDouble() }))
                    put("pitchTensionCurve", JSONArray(m.pitchTensionCurve.take(2400).map { it.toDouble() }))
                    put("lufsCurve", JSONArray(m.lufsCurve.take(2400).map { it.toDouble() }))
                    val cueArr = JSONArray()
                    m.cutCues.take(1800).forEach { cue ->
                        cueArr.put(JSONObject().apply {
                            put("t", cue.timeSec.toDouble())
                            put("r", cue.tier.name)
                            put("k", cue.kind)
                            put("s", cue.strength.toDouble())
                        })
                    }
                    put("cutCues", cueArr)
                    val secArr = JSONArray()
                    m.sections.forEach { sec ->
                        secArr.put(JSONObject().apply {
                            put("l", sec.label)
                            put("s", sec.startSec.toDouble())
                            put("e", sec.endSec.toDouble())
                            put("en", sec.avgEnergy.toDouble())
                            put("v", sec.avgVocal.toDouble())
                        })
                    }
                    put("sections", secArr)
                    put("analysisVersion", m.analysisVersion)
                })
            }
            root.put("musicList", mArr)

            val sArr = JSONArray()
            selects.forEach { s ->
                sArr.put(JSONObject().apply {
                    put("id", s.id)
                    put("videoId", s.videoId)
                    put("uri", s.uri.toString())
                    put("displayName", s.displayName)
                    put("sourceDurationSec", s.sourceDurationSec.toDouble())
                    put("inSec", s.inSec.toDouble())
                    put("outSec", s.outSec.toDouble())
                    put("stableInSec", s.stableInSec.toDouble())
                    put("stableOutSec", s.stableOutSec.toDouble())
                    put("capturedAtMs", s.capturedAtMs)
                    if (s.gpsLat != null) put("gpsLat", s.gpsLat)
                    if (s.gpsLng != null) put("gpsLng", s.gpsLng)
                    put("dayIndex", s.dayIndex)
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
                    put("isMemoryLocked", s.isMemoryLocked)
                    put("panX", s.panX.toDouble())
                    put("focusX", s.focusX.toDouble())
                    put("focusY", s.focusY.toDouble())
                    put("colorTemp", s.colorTemp.toDouble())
                    put("shotScale", s.shotScale.name)
                    put("lightingMood", s.lightingMood.name)
                    put("hasPeople", s.hasPeople)
                    put("hasSpeech", s.hasSpeech)
                    put("subjectType", s.subjectType.name)
                    put("subjectClarity", s.subjectClarity.toDouble())
                    put("aestheticScore", s.aestheticScore.toDouble())
                    put("detectedSignText", s.detectedSignText)
                    put("hasActionPose", s.hasActionPose)
                    put("audioSceneTag", s.audioSceneTag)
                    put("personRole", s.personRole.name)
                    put("lufsNormGain", s.lufsNormGain.toDouble())
                    put("focusStartX", s.focusStartX.toDouble())
                    put("focusEndX", s.focusEndX.toDouble())
                    put("sceneGroupId", s.sceneGroupId)
                    put("colorSig", JSONArray(s.colorSig.map { it.toDouble() }))
                    put("faceSig", JSONArray(s.faceSig.map { it.toDouble() }))
                    put("semanticSig", JSONArray(s.semanticSig.map { it.toDouble() }))
                    put("summary", s.summary)
                    put("mustInclude", s.mustInclude)
                    put("excluded", s.excluded)
                    put("actionStartSec", s.actionStartSec.toDouble())
                    put("actionHoldEndSec", s.actionHoldEndSec.toDouble())
                    put("horizonTiltDeg", s.horizonTiltDeg.toDouble())
                    put("isWhipPan", s.isWhipPan)
                    put("isBokeh", s.isBokeh)
                    put("shallowDepthScore", s.shallowDepthScore.toDouble())
                    put("foregroundWipeSec", s.foregroundWipeSec.toDouble())
                    put("headYawDeg", s.headYawDeg.toDouble())
                    put("exclamationSec", s.exclamationSec.toDouble())
                    put("visualLuminance", s.visualLuminance.toDouble())
                    put("clipTopSummary", s.clipTopSummary)
                    put("faceExpressionLabel", s.faceExpressionLabel)
                    put("nimaScore10", s.nimaScore10.toDouble())
                    put("sourceAspectRatio", s.sourceAspectRatio.toDouble())
                    // v14.0 Full 10-Axis DNA + v12/v13 metadata persistence across app restarts!
                    put("captureFps", s.captureFps.toDouble())
                    put("isHdr10Bit", s.isHdr10Bit)
                    put("geoSpotName", s.geoSpotName)
                    put("clipCriticNote", s.clipCriticNote)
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
                    // v18.8 Complete Forensic Notebook & 0.10s MicroSample Persistence (zero field loss on reload!)
                    put("faceAreaRatio", s.faceAreaRatio.toDouble())
                    put("faceCroppedRatio", s.faceCroppedRatio.toDouble())
                    put("headCutRatio", s.headCutRatio.toDouble())
                    put("subjectTopY", s.subjectTopY.toDouble())
                    put("foregroundFaceCount", s.foregroundFaceCount)
                    put("captureHourOfDay", s.captureHourOfDay)
                    put("forensicNotebook", s.forensicNotebook)
                    put("root1Entity", s.root1Entity)
                    put("root2Activity", s.root2Activity)
                    put("root3Place", s.root3Place)
                    put("root4Climate", s.root4Climate)
                    put("root5Intent", s.root5Intent)
                    put("secondarySubjectType", s.secondarySubjectType?.name ?: "")
                    put("root6NarrativeRole", s.root6NarrativeRole)
                    put("cameraGrammarTag", s.cameraGrammarTag)
                    put("cognitiveTrunkId", s.cognitiveTrunkId)
                    put("cognitiveBranchLabel", s.cognitiveBranchLabel)
                    put("secondaryTrunkLabel", s.secondaryTrunkLabel)
                    put("cognitiveReason", s.cognitiveReason)
                    put("needsUserConfirm", s.needsUserConfirm)
                    put("narrativeRole", s.narrativeRole)
                    put("trimmedHeadBadSec", s.trimmedHeadBadSec.toDouble())
                    put("trimmedTailBadSec", s.trimmedTailBadSec.toDouble())
                    put("clipAestheticDelta", s.clipAestheticDelta.toDouble())
                    put("isBacklitDarkSubject", s.isBacklitDarkSubject)
                    put("hasBackViewPose", s.hasBackViewPose)
                    put("isSilentTimelapse", s.isSilentTimelapse)
                    put("albumBucketName", s.albumBucketName)
                    put("microSamples", JSONArray().apply {
                        s.microSamples.forEach { m ->
                            put(JSONObject().apply {
                                put("t", m.tSec.toDouble())
                                put("a", m.appeal.toDouble())
                                put("m", m.motion.toDouble())
                                put("l", m.luma.toDouble())
                                put("fx", m.focusX.toDouble())
                                put("fy", m.faceTopY.toDouble())
                                put("fa", m.faceAreaRatio.toDouble())
                                put("fc", m.faceCropped)
                                put("hc", m.headCut)
                                put("bh", m.bigHead)
                                put("sm", m.smileProb.toDouble())
                                put("eo", m.eyesOpenProb.toDouble())
                                put("sp", m.speechActive)
                                put("hfc", m.halfFaceCut)
                                put("sc", m.subjectCropped)
                                put("oa", m.objectAreaRatio.toDouble())
                                put("bh2", m.blownHighlightPct.toDouble())
                                put("rs", m.roiSharpness.toDouble())
                            })
                        }
                    })
                })
            }
            root.put("selects", sArr)

            val tl = JSONObject().apply {
                put("projectName", timeline.projectName)
                put("tripRegionOverride", timeline.tripRegionOverride)
                put("theme", timeline.theme.name)
                put("aspectRatio", timeline.aspectRatio.name)
                put("targetDurationSec", timeline.targetDurationSec)
                put("beatCutMode", timeline.beatCutMode.name)
                put("peopleFocusBias", timeline.peopleFocusBias.toDouble())
                put("highlightOrderBias", timeline.highlightOrderBias.toDouble())
                put("threeSecShieldEnabled", timeline.threeSecShieldEnabled)
                put("variationSeed", timeline.variationSeed)
                put("hookStyle", timeline.hookStyle.name)
                put("pacingDensity", timeline.pacingDensity.name)
                put("transitionStrategy", timeline.transitionStrategy.name)
                put("kenBurnsEnabled", timeline.kenBurnsEnabled)
                put("cinemaBookendsEnabled", timeline.cinemaBookendsEnabled)
                put("autoColorMatchEnabled", timeline.autoColorMatchEnabled)
                put("jCutEnabled", timeline.jCutEnabled)
                put("speedRampEnabled", timeline.speedRampEnabled)
                put("lutId", timeline.lutId)
                put("lutIntensity", timeline.lutIntensity.toDouble())
                put("introTransition", timeline.introTransition)
                put("introTransitionDurSec", timeline.introTransitionDurSec.toDouble())
                put("outroTransition", timeline.outroTransition)
                put("outroTransitionDurSec", timeline.outroTransitionDurSec.toDouble())
                put("subtitleMode", timeline.subtitleMode.name)
                put("mainFontId", timeline.mainFontId)
                put("openingTitle", timeline.openingTitle)
                put("subtitleScale", timeline.subtitleScale.toDouble())
                put("subtitlePosYPct", timeline.subtitlePosYPct.toDouble())
                put("exportFps", timeline.exportFps)
                put("exportBitrateQuality", timeline.exportBitrateQuality)
                put("videoCodec", timeline.videoCodec.name)
                put("exportCleanCopy", timeline.exportCleanCopy)
                put("exportDualAspect", timeline.exportDualAspect)
                put("muteAllOriginalAudio", timeline.muteAllOriginalAudio)
                put("windNoiseFilterEnabled", timeline.windNoiseFilterEnabled)
                put("autoDynamicPacing", timeline.autoDynamicPacing)
                put("autoRemixMusicEnabled", timeline.autoRemixMusicEnabled)
                put("directorNote", timeline.directorNote)
                put("ratioReport", timeline.ratioReport)
                put("reviewScore", timeline.reviewScore)
                put("reviewRounds", timeline.reviewRounds)
                put("reviewAuditLog", JSONArray(timeline.reviewAuditLog))

                put("musicPlan", JSONObject().apply {
                    put("musicId", timeline.musicPlan.musicItem?.id ?: "")
                    put("startOffsetSec", timeline.musicPlan.startOffsetSec.toDouble())
                    put("musicGain", timeline.musicPlan.musicGain.toDouble())
                    put("fadeInSec", timeline.musicPlan.fadeInSec.toDouble())
                    put("fadeOutSec", timeline.musicPlan.fadeOutSec.toDouble())
                    put("duckingEnabled", timeline.musicPlan.duckingEnabled)
                    put("userAnchors", JSONArray(timeline.musicPlan.userAnchors.map { it.toDouble() }))
                    val segArr = JSONArray()
                    timeline.musicPlan.segments.forEach { seg ->
                        segArr.put(JSONObject().apply {
                            put("id", seg.id)
                            put("musicId", seg.musicId)
                            put("displayName", seg.displayName)
                            put("uri", seg.uri.toString())
                            put("sourceDurationSec", seg.sourceDurationSec.toDouble())
                            put("startSec", seg.startSec.toDouble())
                            put("endSec", seg.endSec.toDouble())
                            put("gain", seg.gain.toDouble())
                            put("crossfadeSec", seg.crossfadeSec.toDouble())
                        })
                    }
                    put("segments", segArr)
                })

                val ovArr = JSONArray()
                timeline.overlays.forEach { ov ->
                    ovArr.put(JSONObject().apply {
                        put("id", ov.id)
                        put("role", ov.role)
                        put("text", ov.text)
                        put("fontId", ov.fontId)
                        put("fontSizePct", ov.fontSizePct.toDouble())
                        put("colorHex", ov.colorHex)
                        put("bgStyle", ov.bgStyle)
                        put("posXPct", ov.posXPct.toDouble())
                        put("posYPct", ov.posYPct.toDouble())
                        put("bold", ov.bold)
                        put("enabled", ov.enabled)
                        put("startSec", ov.startSec.toDouble())
                        put("durationSec", ov.durationSec.toDouble())
                        put("transitionStyle", ov.transitionStyle)
                        put("linkedClipId", ov.linkedClipId)
                        put("fontWeight", ov.fontWeight)
                        put("italic", ov.italic)
                        put("letterSpacingEm", ov.letterSpacingEm.toDouble())
                    })
                }
                put("overlays", ovArr)

                val cArr = JSONArray()
                timeline.clips.forEach { c ->
                    cArr.put(JSONObject().apply {
                        put("clipId", c.clipId)
                        put("selectId", c.selectId)
                        put("videoId", c.videoId)
                        put("uri", c.uri.toString())
                        put("displayName", c.displayName)
                        put("sourceDurationSec", c.sourceDurationSec.toDouble())
                        put("inSec", c.inSec.toDouble())
                        put("outSec", c.outSec.toDouble())
                        put("stableInSec", c.stableInSec.toDouble())
                        put("stableOutSec", c.stableOutSec.toDouble())
                        put("capturedAtMs", c.capturedAtMs)
                        put("speed", c.speed.toDouble())
                        put("speedRamp", c.speedRamp)
                        put("colorTag", c.colorTag.name)
                        put("rollType", c.rollType)
                        put("shotScale", c.shotScale.name)
                        put("lightingMood", c.lightingMood.name)
                        put("hasPeople", c.hasPeople)
                        put("hasSpeech", c.hasSpeech)
                        put("subjectType", c.subjectType.name)
                        put("subjectClarity", c.subjectClarity.toDouble())
                        put("aestheticScore", c.aestheticScore.toDouble())
                        put("detectedSignText", c.detectedSignText)
                        put("hasActionPose", c.hasActionPose)
                        put("audioSceneTag", c.audioSceneTag)
                        put("personRole", c.personRole.name)
                        put("lufsNormGain", c.lufsNormGain.toDouble())
                        put("cropPanEndX", c.cropPanEndX.toDouble())
                        put("exposure", c.exposure.toDouble())
                        put("contrast", c.contrast.toDouble())
                        put("warmth", c.warmth.toDouble())
                        put("cropZoom", c.cropZoom.toDouble())
                        put("cropPanX", c.cropPanX.toDouble())
                        put("cropPanY", c.cropPanY.toDouble())
                        put("sceneGroupId", c.sceneGroupId)
                        put("motionScore", c.motionScore.toDouble())
                        put("panX", c.panX.toDouble())
                        put("semanticSig", JSONArray(c.semanticSig.map { it.toDouble() }))
                        put("endsWithSettle", c.endsWithSettle)
                        put("peakSec", c.peakSec.toDouble())
                        put("coreStartSec", c.coreStartSec.toDouble())
                        put("coreEndSec", c.coreEndSec.toDouble())
                        put("clipKind", c.clipKind.name)
                        put("bgColorStartHex", c.bgColorStartHex)
                        put("bgColorEndHex", c.bgColorEndHex)
                        put("cardTitle", c.cardTitle)
                        put("cardSubtitle", c.cardSubtitle)
                        put("bypassSelfReview", c.bypassSelfReview)
                        put("actLabel", c.actLabel)
                        put("reason", c.reason)
                        put("transitionIn", c.transitionIn)
                        put("transitionDurSec", c.transitionDurSec.toDouble())
                        put("keepOriginalAudio", c.keepOriginalAudio)
                        put("originalAudioGain", c.originalAudioGain.toDouble())
                        put("subtitleText", c.subtitleText)
                        put("locked", c.locked)
                        put("lockLevel", c.lockLevel.name)
                        put("colorTemp", c.colorTemp.toDouble())
                        put("actionHoldEndSec", c.actionHoldEndSec.toDouble())
                        put("matchedCueTier", c.matchedCueTier)
                        put("cutErrorMs", c.cutErrorMs)
                        put("captureFps", c.captureFps.toDouble())
                        put("isHdr10Bit", c.isHdr10Bit)
                        put("geoSpotName", c.geoSpotName)
                        put("headYawDeg", c.headYawDeg.toDouble())
                        put("subjectTopY", c.subjectTopY.toDouble())
                        put("isBacklitDarkSubject", c.isBacklitDarkSubject)
                        put("actionStartSec", c.actionStartSec.toDouble())
                        put("root1Entity", c.root1Entity)
                        put("root2Activity", c.root2Activity)
                        put("root3Place", c.root3Place)
                        put("root4Climate", c.root4Climate)
                        put("root5Intent", c.root5Intent)
                        put("secondarySubjectType", c.secondarySubjectType?.name ?: "")
                        put("root6NarrativeRole", c.root6NarrativeRole)
                        put("cameraGrammarTag", c.cameraGrammarTag)
                        put("cognitiveTrunkId", c.cognitiveTrunkId)
                        put("narrativeRole", c.narrativeRole)
                    })
                }
                put("clips", cArr)
            }
            root.put("timeline", tl)

            // v12.0 Atomic Temp-File Swap (B7 Fix): never corrupts draft JSON if OS kills app mid-write!
            val safeId = draftId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val targetFile = File(draftsDir(context), "$safeId.json")
            val tmpFile = File(draftsDir(context), "$safeId.${System.nanoTime()}.tmp")
            tmpFile.writeText(root.toString(), Charsets.UTF_8)
            // v20.0: True atomic replace via java.nio.file.Files.move (minSdk 26)
            try {
                java.nio.file.Files.move(
                    tmpFile.toPath(),
                    targetFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                try {
                    java.nio.file.Files.move(
                        tmpFile.toPath(),
                        targetFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (_: Exception) {
                    if (!tmpFile.renameTo(targetFile)) {
                        targetFile.writeText(root.toString(), Charsets.UTF_8)
                        tmpFile.delete()
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun getThumbCacheBytes(context: Context): Long {
        return try {
            thumbsDir(context).listFiles()?.sumOf { it.length() } ?: 0L
        } catch (_: Exception) { 0L }
    }

    fun clearThumbCache(context: Context) {
        try {
            thumbsDir(context).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {}
    }

    suspend fun loadDraft(context: Context, draftId: String): LoadedDraft? = withContext(Dispatchers.IO) {
        val file = File(draftsDir(context), "$draftId.json")
        if (!file.exists()) return@withContext null
        try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val thumbCache = mutableMapOf<String, Bitmap?>()

            fun getThumb(uriStr: String, sec: Float): Bitmap? {
                val secInt = sec.toInt()
                val key = "$uriStr|$secInt"
                if (thumbCache.containsKey(key)) return thumbCache[key]
                val diskFile = thumbCacheFile(context, uriStr, secInt)
                if (diskFile.exists() && diskFile.length() > 100L) {
                    val decoded = try { android.graphics.BitmapFactory.decodeFile(diskFile.absolutePath) } catch (_: Exception) { null }
                    if (decoded != null) {
                        thumbCache[key] = decoded
                        return decoded
                    }
                }
                val bmp = try {
                    val mmr = MediaMetadataRetriever()
                    mmr.setDataSource(context, Uri.parse(uriStr))
                    val raw = mmr.getFrameAtTime((sec * 1_000_000L).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    mmr.release()
                    raw?.let {
                        val res = if (it.width > 300) {
                            val h = max(1, (it.height * (300f / it.width)).toInt())
                            val scaled = Bitmap.createScaledBitmap(it, 300, h, true)
                            if (scaled != it) it.recycle()
                            scaled
                        } else it
                        try {
                            diskFile.outputStream().use { os -> res.compress(Bitmap.CompressFormat.JPEG, 82, os) }
                        } catch (_: Exception) {}
                        res
                    }
                } catch (_: Exception) {
                    null
                }
                thumbCache[key] = bmp
                return bmp
            }

            val videos = mutableListOf<VideoItem>()
            val vArr = root.optJSONArray("videos") ?: JSONArray()
            for (i in 0 until vArr.length()) {
                val o = vArr.getJSONObject(i)
                val uriStr = o.getString("uri")
                val dur = o.optDouble("durationSec", 5.0).toFloat()
                videos.add(
                    VideoItem(
                        id = o.getString("id"),
                        uri = Uri.parse(uriStr),
                        displayName = o.optString("displayName", "video.mp4"),
                        durationSec = dur,
                        width = o.optInt("width", 1920),
                        height = o.optInt("height", 1080),
                        capturedAtMs = o.optLong("capturedAtMs", 0L),
                        gpsLat = if (!o.isNull("gpsLat")) o.optDouble("gpsLat").takeIf { it.isFinite() } else null,
                        gpsLng = if (!o.isNull("gpsLng")) o.optDouble("gpsLng").takeIf { it.isFinite() } else null,
                        dayIndex = o.optInt("dayIndex", 1),
                        qualityScore = o.optDouble("qualityScore", 0.7).toFloat(),
                        thumbnail = getThumb(uriStr, dur * 0.35f)
                    )
                )
            }

            val musicList = mutableListOf<MusicItem>()
            val mArr = root.optJSONArray("musicList") ?: JSONArray()
            for (i in 0 until mArr.length()) {
                val o = mArr.getJSONObject(i)
                val beatsArr = o.optJSONArray("beats") ?: JSONArray()
                val beats = List(beatsArr.length()) { idx -> beatsArr.optDouble(idx, 0.0).toFloat() }
                val eArr = o.optJSONArray("energyCurve") ?: JSONArray()
                val curve = List(eArr.length()) { idx -> eArr.optDouble(idx, 0.5).toFloat() }
                val tdArr = o.optJSONArray("tempoDensityCurve") ?: JSONArray()
                val tdCurve = List(tdArr.length()) { idx -> tdArr.optDouble(idx, 0.5).toFloat() }
                val tsArr = o.optJSONArray("tensionCurve") ?: JSONArray()
                val tsCurve = List(tsArr.length()) { idx -> tsArr.optDouble(idx, 0.5).toFloat() }
                val tArr = o.optJSONArray("transients") ?: JSONArray()
                val transients = List(tArr.length()) { idx ->
                    val to = tArr.getJSONObject(idx)
                    MusicTransient(
                        timeSec = to.optDouble("t", 0.0).toFloat(),
                        strength = to.optDouble("s", 0.5).toFloat(),
                        band = to.optString("b", "KICK")
                    )
                }
                val rbArr = o.optJSONArray("rapidBursts") ?: JSONArray()
                val rapidBursts = List(rbArr.length()) { idx ->
                    val ro = rbArr.getJSONObject(idx)
                    val hArr = ro.optJSONArray("h") ?: JSONArray()
                    RapidBurstZone(
                        startSec = ro.optDouble("s", 0.0).toFloat(),
                        hits = List(hArr.length()) { hi -> hArr.optDouble(hi, 0.0).toFloat() }
                    )
                }
                val ppArr = o.optJSONArray("phrasePoints") ?: JSONArray()
                val sdArr = o.optJSONArray("strongDownbeats") ?: JSONArray()
                val psArr = o.optJSONArray("pauseStutterPoints") ?: JSONArray()
                val dsArr = o.optJSONArray("dynamicShiftPoints") ?: JSONArray()
                val sugArr = o.optJSONArray("startSuggestions") ?: JSONArray()
                val suggestions = List(sugArr.length()) { idx ->
                    val so = sugArr.getJSONObject(idx)
                    com.travelaieditor.nativeapp.model.MusicStartSuggestion(
                        startSec = so.optDouble("s", 0.0).toFloat(),
                        suggestedEndSec = so.optDouble("e", 60.0).toFloat(),
                        label = so.optString("l", "推薦起點"),
                        reason = so.optString("r", ""),
                        colorHex = so.optLong("c", 0xFF34D399)
                    )
                }
                musicList.add(
                    MusicItem(
                        id = o.getString("id"),
                        uri = Uri.parse(o.getString("uri")),
                        displayName = o.optString("displayName", "music.mp3"),
                        durationSec = o.optDouble("durationSec", 120.0).toFloat(),
                        bpm = o.optDouble("bpm", 116.0).toFloat(),
                        dropSec = o.optDouble("dropSec", 20.0).toFloat(),
                        beats = beats,
                        energyCurve = curve,
                        musicGenreHint = o.optString("musicGenreHint", ""),
                        tempoDensityCurve = tdCurve,
                        tensionCurve = tsCurve,
                        transients = transients,
                        rapidBursts = rapidBursts,
                        phrasePoints = List(ppArr.length()) { idx -> ppArr.optDouble(idx, 0.0).toFloat() },
                        preDropBreathSec = o.optDouble("preDropBreathSec", -1.0).toFloat(),
                        introEndSec = o.optDouble("introEndSec", 8.0).toFloat(),
                        outroStartSec = o.optDouble("outroStartSec", 0.0).toFloat(),
                        strongDownbeats = List(sdArr.length()) { idx -> sdArr.optDouble(idx, 0.0).toFloat() },
                        pauseStutterPoints = List(psArr.length()) { idx -> psArr.optDouble(idx, 0.0).toFloat() },
                        dynamicShiftPoints = List(dsArr.length()) { idx -> dsArr.optDouble(idx, 0.0).toFloat() },
                        startSuggestions = suggestions,
                        moodLabel = o.optString("moodLabel", ""),
                        vocalCurve = (o.optJSONArray("vocalCurve") ?: JSONArray()).let { a -> List(a.length()) { idx -> a.optDouble(idx, 0.0).toFloat() } },
                        drumCurve = (o.optJSONArray("drumCurve") ?: JSONArray()).let { a -> List(a.length()) { idx -> a.optDouble(idx, 0.0).toFloat() } },
                        pitchTensionCurve = (o.optJSONArray("pitchTensionCurve") ?: JSONArray()).let { a -> List(a.length()) { idx -> a.optDouble(idx, 0.0).toFloat() } },
                        lufsCurve = (o.optJSONArray("lufsCurve") ?: JSONArray()).let { a -> List(a.length()) { idx -> a.optDouble(idx, 0.0).toFloat() } },
                        cutCues = (o.optJSONArray("cutCues") ?: JSONArray()).let { a ->
                            List(a.length()) { idx ->
                                val co = a.getJSONObject(idx)
                                com.travelaieditor.nativeapp.model.MusicalCutCue(
                                    timeSec = co.optDouble("t", 0.0).toFloat(),
                                    tier = runCatching { com.travelaieditor.nativeapp.model.CutCueTier.valueOf(co.optString("r", "B_BEAT")) }.getOrDefault(com.travelaieditor.nativeapp.model.CutCueTier.B_BEAT),
                                    kind = co.optString("k", "beat"),
                                    strength = co.optDouble("s", 0.7).toFloat()
                                )
                            }
                        },
                        sections = (o.optJSONArray("sections") ?: JSONArray()).let { a ->
                            List(a.length()) { idx ->
                                val so = a.getJSONObject(idx)
                                com.travelaieditor.nativeapp.model.MusicSection(
                                    label = so.optString("l", "verse"),
                                    startSec = so.optDouble("s", 0.0).toFloat(),
                                    endSec = so.optDouble("e", 10.0).toFloat(),
                                    avgEnergy = so.optDouble("en", 0.5).toFloat(),
                                    avgVocal = so.optDouble("v", 0.3).toFloat()
                                )
                            }
                        },
                        analysisVersion = o.optInt("analysisVersion", 6)
                    )
                )
            }

            val selects = mutableListOf<SelectClip>()
            val sArr = root.optJSONArray("selects") ?: JSONArray()
            for (i in 0 until sArr.length()) {
                val o = sArr.getJSONObject(i)
                val uriStr = o.getString("uri")
                val inS = o.optDouble("inSec", 0.0).toFloat()
                val outS = o.optDouble("outSec", 3.0).toFloat()
                val srcDur = o.optDouble("sourceDurationSec", 5.0).toFloat()
                selects.add(
                    SelectClip(
                        id = o.getString("id"),
                        videoId = o.getString("videoId"),
                        uri = Uri.parse(uriStr),
                        displayName = o.optString("displayName", "clip.mp4"),
                        sourceDurationSec = srcDur,
                        inSec = inS,
                        outSec = outS,
                        stableInSec = o.optDouble("stableInSec", inS.toDouble()).toFloat(),
                        stableOutSec = o.optDouble("stableOutSec", outS.toDouble()).toFloat(),
                        capturedAtMs = o.optLong("capturedAtMs", 0L),
                        gpsLat = if (!o.isNull("gpsLat")) o.optDouble("gpsLat").takeIf { it.isFinite() } else null,
                        gpsLng = if (!o.isNull("gpsLng")) o.optDouble("gpsLng").takeIf { it.isFinite() } else null,
                        dayIndex = o.optInt("dayIndex", 1),
                        colorTag = runCatching { ColorTag.valueOf(o.getString("colorTag")) }.getOrDefault(ColorTag.BLUE),
                        rollType = o.optString("rollType", "B"),
                        qualityScore = o.optDouble("qualityScore", 0.7).toFloat(),
                        highlightScore = o.optDouble("highlightScore", o.optDouble("qualityScore", 0.7)).toFloat(),
                        motionScore = o.optDouble("motionScore", 0.45).toFloat(),
                        centerPop = o.optDouble("centerPop", 0.5).toFloat(),
                        emptyGround = o.optBoolean("emptyGround", false),
                        visualClutter = o.optBoolean("visualClutter", false),
                        fastPanBlur = o.optBoolean("fastPanBlur", false),
                        endsWithSettle = o.optBoolean("endsWithSettle", false),
                        peakSec = o.optDouble("peakSec", ((inS + outS) * 0.5).toDouble()).toFloat(),
                        coreStartSec = o.optDouble("coreStartSec", inS.toDouble()).toFloat(),
                        coreEndSec = o.optDouble("coreEndSec", outS.toDouble()).toFloat(),
                        rawLabels = (o.optJSONArray("rawLabels") ?: JSONArray()).let { arr -> List(arr.length()) { idx -> arr.optString(idx, "") }.filter { it.isNotBlank() } },
                        subClusterTag = o.optString("subClusterTag", ""),
                        isMemoryLocked = o.optBoolean("isMemoryLocked", false),
                        panX = o.optDouble("panX", 0.0).toFloat(),
                        focusX = o.optDouble("focusX", 0.5).toFloat(),
                        focusY = o.optDouble("focusY", 0.5).toFloat(),
                        colorTemp = o.optDouble("colorTemp", 0.0).toFloat(),
                        shotScale = runCatching { ShotScale.valueOf(o.optString("shotScale", "MEDIUM")) }.getOrDefault(ShotScale.MEDIUM),
                        lightingMood = runCatching { LightingMood.valueOf(o.optString("lightingMood", "DAYLIGHT")) }.getOrDefault(LightingMood.DAYLIGHT),
                        hasPeople = o.optBoolean("hasPeople", false),
                        hasSpeech = o.optBoolean("hasSpeech", false),
                        subjectType = runCatching { SubjectType.valueOf(o.optString("subjectType", "AMBIENT_BROLL")) }.getOrDefault(SubjectType.AMBIENT_BROLL),
                        subjectClarity = o.optDouble("subjectClarity", 0.65).toFloat(),
                        aestheticScore = o.optDouble("aestheticScore", 0.68).toFloat(),
                        detectedSignText = o.optString("detectedSignText", ""),
                        hasActionPose = o.optBoolean("hasActionPose", false),
                        audioSceneTag = o.optString("audioSceneTag", "clean"),
                        personRole = runCatching { com.travelaieditor.nativeapp.model.PersonRole.valueOf(o.optString("personRole", "NONE")) }.getOrDefault(com.travelaieditor.nativeapp.model.PersonRole.NONE),
                        lufsNormGain = o.optDouble("lufsNormGain", 1.0).toFloat(),
                        focusStartX = o.optDouble("focusStartX", o.optDouble("focusX", 0.5)).toFloat(),
                        focusEndX = o.optDouble("focusEndX", o.optDouble("focusX", 0.5)).toFloat(),
                        sceneGroupId = o.optInt("sceneGroupId", 0),
                        colorSig = (o.optJSONArray("colorSig") ?: JSONArray()).let { arr -> List(arr.length()) { idx -> arr.optDouble(idx, 0.0).toFloat() } },
                        faceSig = (o.optJSONArray("faceSig") ?: JSONArray()).let { arr -> List(arr.length()) { idx -> arr.optDouble(idx, 0.0).toFloat() } },
                        semanticSig = (o.optJSONArray("semanticSig") ?: JSONArray()).let { arr -> List(arr.length()) { idx -> arr.optDouble(idx, 0.0).toFloat() } },
                        summary = o.optString("summary", ""),
                        thumbnail = getThumb(uriStr, (inS + outS) * 0.5f),
                        mustInclude = o.optBoolean("mustInclude", false),
                        excluded = o.optBoolean("excluded", false),
                        actionStartSec = o.optDouble("actionStartSec", inS.toDouble()).toFloat(),
                        actionHoldEndSec = o.optDouble("actionHoldEndSec", outS.toDouble()).toFloat(),
                        horizonTiltDeg = o.optDouble("horizonTiltDeg", 0.0).toFloat(),
                        isWhipPan = o.optBoolean("isWhipPan", false),
                        isBokeh = o.optBoolean("isBokeh", false),
                        shallowDepthScore = o.optDouble("shallowDepthScore", 0.5).toFloat(),
                        foregroundWipeSec = o.optDouble("foregroundWipeSec", -1.0).toFloat(),
                        headYawDeg = o.optDouble("headYawDeg", 0.0).toFloat(),
                        exclamationSec = o.optDouble("exclamationSec", -1.0).toFloat(),
                        visualLuminance = o.optDouble("visualLuminance", 0.5).toFloat(),
                        clipTopSummary = o.optString("clipTopSummary", ""),
                        faceExpressionLabel = o.optString("faceExpressionLabel", ""),
                        nimaScore10 = o.optDouble("nimaScore10", 0.0).toFloat(),
                        sourceAspectRatio = o.optDouble("sourceAspectRatio", 1.777).toFloat(),
                        captureFps = o.optDouble("captureFps", 30.0).toFloat(),
                        isHdr10Bit = o.optBoolean("isHdr10Bit", false),
                        geoSpotName = o.optString("geoSpotName", ""),
                        clipCriticNote = o.optString("clipCriticNote", ""),
                        secondarySubject = if (o.has("secondarySubject")) runCatching { SubjectType.valueOf(o.optString("secondarySubject")) }.getOrNull() else null,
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
                        faceAreaRatio = o.optDouble("faceAreaRatio", 0.0).toFloat(),
                        faceCroppedRatio = o.optDouble("faceCroppedRatio", 0.0).toFloat(),
                        headCutRatio = o.optDouble("headCutRatio", 0.0).toFloat(),
                        subjectTopY = o.optDouble("subjectTopY", 0.28).toFloat(),
                        foregroundFaceCount = o.optInt("foregroundFaceCount", 0),
                        captureHourOfDay = o.optInt("captureHourOfDay", -1),
                        forensicNotebook = o.optString("forensicNotebook", ""),
                        root1Entity = o.optString("root1Entity", ""),
                        root2Activity = o.optString("root2Activity", ""),
                        root3Place = o.optString("root3Place", ""),
                        root4Climate = o.optString("root4Climate", ""),
                        root5Intent = o.optString("root5Intent", ""),
                        secondarySubjectType = o.optString("secondarySubjectType", "").takeIf { it.isNotBlank() }?.let { runCatching { com.travelaieditor.nativeapp.model.SubjectType.valueOf(it) }.getOrNull() },
                        root6NarrativeRole = o.optString("root6NarrativeRole", ""),
                        cameraGrammarTag = o.optString("cameraGrammarTag", ""),
                        cognitiveTrunkId = o.optString("cognitiveTrunkId", ""),
                        cognitiveBranchLabel = o.optString("cognitiveBranchLabel", ""),
                        secondaryTrunkLabel = o.optString("secondaryTrunkLabel", ""),
                        cognitiveReason = o.optString("cognitiveReason", ""),
                        needsUserConfirm = o.optBoolean("needsUserConfirm", false),
                        narrativeRole = o.optString("narrativeRole", ""),
                        trimmedHeadBadSec = o.optDouble("trimmedHeadBadSec", 0.0).toFloat(),
                        trimmedTailBadSec = o.optDouble("trimmedTailBadSec", 0.0).toFloat(),
                        clipAestheticDelta = o.optDouble("clipAestheticDelta", 0.0).toFloat(),
                        isBacklitDarkSubject = o.optBoolean("isBacklitDarkSubject", false),
                        hasBackViewPose = o.optBoolean("hasBackViewPose", false),
                        isSilentTimelapse = o.optBoolean("isSilentTimelapse", false),
                        albumBucketName = o.optString("albumBucketName", ""),
                        microSamples = (o.optJSONArray("microSamples") ?: JSONArray()).let { arr ->
                            List(arr.length()) { idx ->
                                val mo = arr.optJSONObject(idx) ?: JSONObject()
                                com.travelaieditor.nativeapp.model.ClipMicroSample(
                                    tSec = mo.optDouble("t", 0.0).toFloat(),
                                    appeal = mo.optDouble("a", 0.5).toFloat(),
                                    motion = mo.optDouble("m", 0.2).toFloat(),
                                    luma = mo.optDouble("l", 0.5).toFloat(),
                                    focusX = mo.optDouble("fx", 0.5).toFloat(),
                                    faceTopY = mo.optDouble("fy", 0.28).toFloat(),
                                    faceAreaRatio = mo.optDouble("fa", 0.0).toFloat(),
                                    faceCropped = mo.optBoolean("fc", false),
                                    headCut = mo.optBoolean("hc", false),
                                    bigHead = mo.optBoolean("bh", false),
                                    smileProb = mo.optDouble("sm", 0.0).toFloat(),
                                    eyesOpenProb = mo.optDouble("eo", 1.0).toFloat(),
                                    speechActive = mo.optBoolean("sp", false),
                                    halfFaceCut = mo.optBoolean("hfc", false),
                                    subjectCropped = mo.optBoolean("sc", false),
                                    objectAreaRatio = mo.optDouble("oa", 0.0).toFloat(),
                                    blownHighlightPct = mo.optDouble("bh2", 0.0).toFloat(),
                                    roiSharpness = mo.optDouble("rs", 0.5).toFloat()
                                )
                            }
                        }
                    )
                )
            }

            val tlObj = root.optJSONObject("timeline") ?: JSONObject()
            val mpObj = tlObj.optJSONObject("musicPlan") ?: JSONObject()
            val chosenMusicId = mpObj.optString("musicId", "")
            val uaArr = mpObj.optJSONArray("userAnchors") ?: JSONArray()
            val userAnchors = List(uaArr.length()) { idx -> uaArr.optDouble(idx, 0.0).toFloat() }
            val segArr = mpObj.optJSONArray("segments") ?: JSONArray()
            val musicSegments = List(segArr.length()) { idx ->
                val so = segArr.getJSONObject(idx)
                com.travelaieditor.nativeapp.model.MusicSegment(
                    id = so.optString("id", java.util.UUID.randomUUID().toString()),
                    musicId = so.optString("musicId", ""),
                    displayName = so.optString("displayName", "配樂分段"),
                    uri = Uri.parse(so.optString("uri", "")),
                    sourceDurationSec = so.optDouble("sourceDurationSec", 120.0).toFloat(),
                    startSec = so.optDouble("startSec", 0.0).toFloat(),
                    endSec = so.optDouble("endSec", 60.0).toFloat(),
                    gain = so.optDouble("gain", 0.72).toFloat(),
                    crossfadeSec = so.optDouble("crossfadeSec", 1.2).toFloat()
                )
            }
            val musicPlan = MusicPlan(
                musicItem = musicList.firstOrNull { it.id == chosenMusicId },
                startOffsetSec = mpObj.optDouble("startOffsetSec", 0.0).toFloat(),
                musicGain = mpObj.optDouble("musicGain", 0.7).toFloat(),
                fadeInSec = mpObj.optDouble("fadeInSec", 0.6).toFloat(),
                fadeOutSec = mpObj.optDouble("fadeOutSec", 1.6).toFloat(),
                duckingEnabled = mpObj.optBoolean("duckingEnabled", true),
                userAnchors = userAnchors,
                segments = musicSegments
            )

            val overlays = mutableListOf<TextOverlayLayer>()
            val ovArr = tlObj.optJSONArray("overlays") ?: JSONArray()
            for (i in 0 until ovArr.length()) {
                val o = ovArr.getJSONObject(i)
                overlays.add(
                    TextOverlayLayer(
                        id = o.optString("id", java.util.UUID.randomUUID().toString()),
                        role = o.optString("role", "title"),
                        text = o.optString("text", ""),
                        fontId = o.optString("fontId", "jason_handwriting"),
                        fontSizePct = o.optDouble("fontSizePct", 100.0).toFloat(),
                        colorHex = o.optLong("colorHex", 0xFFFFFFFF),
                        bgStyle = o.optString("bgStyle", "shadow"),
                        posXPct = o.optDouble("posXPct", 50.0).toFloat(),
                        posYPct = o.optDouble("posYPct", 18.0).toFloat(),
                        bold = o.optBoolean("bold", true),
                        enabled = o.optBoolean("enabled", true),
                        startSec = o.optDouble("startSec", 0.0).toFloat(),
                        durationSec = o.optDouble("durationSec", 0.0).toFloat(),
                        transitionStyle = o.optString("transitionStyle", "fade"),
                        linkedClipId = o.optString("linkedClipId", ""),
                        fontWeight = o.optInt("fontWeight", if (o.optBoolean("bold", true)) 700 else 400),
                        italic = o.optBoolean("italic", false),
                        letterSpacingEm = o.optDouble("letterSpacingEm", 0.04).toFloat()
                    )
                )
            }

            val clips = mutableListOf<TimelineClip>()
            val cArr = tlObj.optJSONArray("clips") ?: JSONArray()
            for (i in 0 until cArr.length()) {
                val o = cArr.getJSONObject(i)
                val uriStr = o.getString("uri")
                val inS = o.optDouble("inSec", 0.0).toFloat()
                val outS = o.optDouble("outSec", 3.0).toFloat()
                val cSrcDur = o.optDouble("sourceDurationSec", 5.0).toFloat()
                clips.add(
                    TimelineClip(
                        clipId = o.optString("clipId", java.util.UUID.randomUUID().toString()),
                        selectId = o.optString("selectId", ""),
                        videoId = o.optString("videoId", ""),
                        uri = Uri.parse(uriStr),
                        displayName = o.optString("displayName", "clip.mp4"),
                        sourceDurationSec = cSrcDur,
                        inSec = inS,
                        outSec = outS,
                        stableInSec = o.optDouble("stableInSec", 0.0).toFloat(),
                        stableOutSec = o.optDouble("stableOutSec", cSrcDur.toDouble()).toFloat(),
                        capturedAtMs = o.optLong("capturedAtMs", 0L),
                        speed = o.optDouble("speed", 1.0).toFloat(),
                        speedRamp = o.optString("speedRamp", "none"),
                        colorTag = runCatching { ColorTag.valueOf(o.optString("colorTag", "BLUE")) }.getOrDefault(ColorTag.BLUE),
                        rollType = o.optString("rollType", "B"),
                        shotScale = runCatching { ShotScale.valueOf(o.optString("shotScale", "MEDIUM")) }.getOrDefault(ShotScale.MEDIUM),
                        lightingMood = runCatching { LightingMood.valueOf(o.optString("lightingMood", "DAYLIGHT")) }.getOrDefault(LightingMood.DAYLIGHT),
                        hasPeople = o.optBoolean("hasPeople", false),
                        hasSpeech = o.optBoolean("hasSpeech", false),
                        personRole = runCatching { com.travelaieditor.nativeapp.model.PersonRole.valueOf(o.optString("personRole", "NONE")) }.getOrDefault(com.travelaieditor.nativeapp.model.PersonRole.NONE),
                        subjectType = runCatching { SubjectType.valueOf(o.optString("subjectType", "AMBIENT_BROLL")) }.getOrDefault(SubjectType.AMBIENT_BROLL),
                        subjectClarity = o.optDouble("subjectClarity", 0.65).toFloat(),
                        aestheticScore = o.optDouble("aestheticScore", 0.68).toFloat(),
                        detectedSignText = o.optString("detectedSignText", ""),
                        hasActionPose = o.optBoolean("hasActionPose", false),
                        audioSceneTag = o.optString("audioSceneTag", "clean"),
                        lufsNormGain = o.optDouble("lufsNormGain", 1.0).toFloat(),
                        exposure = o.optDouble("exposure", 0.0).toFloat(),
                        contrast = o.optDouble("contrast", 0.0).toFloat(),
                        warmth = o.optDouble("warmth", 0.0).toFloat(),
                        cropZoom = o.optDouble("cropZoom", 1.0).toFloat(),
                        cropPanX = o.optDouble("cropPanX", 0.0).toFloat(),
                        cropPanEndX = o.optDouble("cropPanEndX", o.optDouble("cropPanX", 0.0)).toFloat(),
                        cropPanY = o.optDouble("cropPanY", 0.0).toFloat(),
                        sceneGroupId = o.optInt("sceneGroupId", 0),
                        motionScore = o.optDouble("motionScore", 0.45).toFloat(),
                        panX = o.optDouble("panX", 0.0).toFloat(),
                        semanticSig = (o.optJSONArray("semanticSig") ?: JSONArray()).let { arr -> List(arr.length()) { idx -> arr.optDouble(idx, 0.0).toFloat() } },
                        endsWithSettle = o.optBoolean("endsWithSettle", false),
                        peakSec = o.optDouble("peakSec", ((inS + outS) * 0.5).toDouble()).toFloat(),
                        coreStartSec = o.optDouble("coreStartSec", inS.toDouble()).toFloat(),
                        coreEndSec = o.optDouble("coreEndSec", outS.toDouble()).toFloat(),
                        clipKind = runCatching { com.travelaieditor.nativeapp.model.ClipKind.valueOf(o.optString("clipKind", "VIDEO")) }.getOrDefault(com.travelaieditor.nativeapp.model.ClipKind.VIDEO),
                        bgColorStartHex = o.optLong("bgColorStartHex", 0xFF0A0C12),
                        bgColorEndHex = o.optLong("bgColorEndHex", 0xFF1A2236),
                        cardTitle = o.optString("cardTitle", ""),
                        cardSubtitle = o.optString("cardSubtitle", ""),
                        bypassSelfReview = o.optBoolean("bypassSelfReview", false),
                        actLabel = o.optString("actLabel", ""),
                        reason = o.optString("reason", ""),
                        transitionIn = o.optString("transitionIn", "hard_cut"),
                        transitionDurSec = o.optDouble("transitionDurSec", 0.60).toFloat().coerceIn(0.50f, 5.00f),
                        keepOriginalAudio = o.optBoolean("keepOriginalAudio", true),
                        originalAudioGain = o.optDouble("originalAudioGain", 0.45).toFloat(),
                        subtitleText = o.optString("subtitleText", ""),
                        locked = o.optBoolean("locked", false),
                        lockLevel = runCatching { com.travelaieditor.nativeapp.model.ClipLockLevel.valueOf(o.optString("lockLevel", if (o.optBoolean("locked", false)) "HARD_USER" else "NONE")) }.getOrDefault(com.travelaieditor.nativeapp.model.ClipLockLevel.NONE),
                        colorTemp = o.optDouble("colorTemp", 0.0).toFloat(),
                        actionHoldEndSec = o.optDouble("actionHoldEndSec", outS.toDouble()).toFloat(),
                        matchedCueTier = o.optString("matchedCueTier", ""),
                        cutErrorMs = o.optInt("cutErrorMs", 0),
                        captureFps = o.optDouble("captureFps", 30.0).toFloat(),
                        isHdr10Bit = o.optBoolean("isHdr10Bit", false),
                        geoSpotName = o.optString("geoSpotName", ""),
                        headYawDeg = o.optDouble("headYawDeg", 0.0).toFloat(),
                        subjectTopY = o.optDouble("subjectTopY", 0.25).toFloat(),
                        isBacklitDarkSubject = o.optBoolean("isBacklitDarkSubject", false),
                        actionStartSec = o.optDouble("actionStartSec", inS.toDouble()).toFloat(),
                        root1Entity = o.optString("root1Entity", ""),
                        root2Activity = o.optString("root2Activity", ""),
                        root3Place = o.optString("root3Place", ""),
                        root4Climate = o.optString("root4Climate", ""),
                        root5Intent = o.optString("root5Intent", ""),
                        secondarySubjectType = o.optString("secondarySubjectType", "").takeIf { it.isNotBlank() }?.let { s ->
                            runCatching { SubjectType.valueOf(s) }.getOrNull()
                        },
                        root6NarrativeRole = o.optString("root6NarrativeRole", ""),
                        cameraGrammarTag = o.optString("cameraGrammarTag", ""),
                        cognitiveTrunkId = o.optString("cognitiveTrunkId", ""),
                        narrativeRole = o.optString("narrativeRole", ""),
                        thumbnail = getThumb(uriStr, (inS + outS) * 0.5f)
                    )
                )
            }

            val timeline = TimelineDoc(
                projectName = tlObj.optString("projectName", "我的旅遊影片"),
                tripRegionOverride = tlObj.optString("tripRegionOverride", ""),
                theme = runCatching { ContentTheme.valueOf(tlObj.optString("theme", "TRAVEL_VLOG")) }.getOrDefault(ContentTheme.TRAVEL_VLOG),
                aspectRatio = runCatching { AspectRatioMode.valueOf(tlObj.optString("aspectRatio", "PORTRAIT_9_16")) }.getOrDefault(AspectRatioMode.PORTRAIT_9_16),
                targetDurationSec = tlObj.optInt("targetDurationSec", 45),
                beatCutMode = runCatching { BeatCutMode.valueOf(tlObj.optString("beatCutMode", "DRUM_HITS")) }.getOrDefault(BeatCutMode.DRUM_HITS),
                peopleFocusBias = tlObj.optDouble("peopleFocusBias", 0.5).toFloat(),
                highlightOrderBias = tlObj.optDouble("highlightOrderBias", 0.5).toFloat().let { raw ->
                    if (raw in 0.15f..0.35f) 0.5f else raw.coerceIn(0f, 1f)
                },
                threeSecShieldEnabled = tlObj.optBoolean("threeSecShieldEnabled", true),
                variationSeed = tlObj.optInt("variationSeed", 0),
                hookStyle = runCatching { HookStyle.valueOf(tlObj.optString("hookStyle", "CHRONOLOGICAL")) }.getOrDefault(HookStyle.CHRONOLOGICAL),
                pacingDensity = runCatching { PacingDensity.valueOf(tlObj.optString("pacingDensity", "BALANCED")) }.getOrDefault(PacingDensity.BALANCED),
                transitionStrategy = runCatching { TransitionStrategy.valueOf(tlObj.optString("transitionStrategy", "HARD_CUT_FOCUS")) }.getOrDefault(TransitionStrategy.HARD_CUT_FOCUS),
                kenBurnsEnabled = tlObj.optBoolean("kenBurnsEnabled", true),
                cinemaBookendsEnabled = tlObj.optBoolean("cinemaBookendsEnabled", true),
                autoColorMatchEnabled = tlObj.optBoolean("autoColorMatchEnabled", true),
                jCutEnabled = tlObj.optBoolean("jCutEnabled", true),
                speedRampEnabled = tlObj.optBoolean("speedRampEnabled", true),
                lutId = tlObj.optString("lutId", "japanese_airy"),
                lutIntensity = tlObj.optDouble("lutIntensity", 0.75).toFloat(),
                introTransition = tlObj.optString("introTransition", "fade_black"),
                introTransitionDurSec = tlObj.optDouble("introTransitionDurSec", 0.60).toFloat().coerceIn(0.50f, 5.00f),
                outroTransition = tlObj.optString("outroTransition", "fade_black"),
                outroTransitionDurSec = tlObj.optDouble("outroTransitionDurSec", 0.60).toFloat().coerceIn(0.50f, 5.00f),
                subtitleMode = runCatching { SubtitleMode.valueOf(tlObj.optString("subtitleMode", "TITLES_ONLY")) }.getOrDefault(SubtitleMode.TITLES_ONLY),
                mainFontId = tlObj.optString("mainFontId", "jason_handwriting"),
                openingTitle = tlObj.optString("openingTitle", ""),
                subtitleScale = tlObj.optDouble("subtitleScale", 1.0).toFloat(),
                subtitlePosYPct = tlObj.optDouble("subtitlePosYPct", 82.0).toFloat(),
                exportFps = tlObj.optInt("exportFps", 30),
                exportBitrateQuality = tlObj.optInt("exportBitrateQuality", 75),
                videoCodec = runCatching { VideoCodecMode.valueOf(tlObj.optString("videoCodec", "H264")) }.getOrDefault(VideoCodecMode.H264),
                exportCleanCopy = tlObj.optBoolean("exportCleanCopy", false),
                exportDualAspect = tlObj.optBoolean("exportDualAspect", false),
                muteAllOriginalAudio = tlObj.optBoolean("muteAllOriginalAudio", false),
                windNoiseFilterEnabled = tlObj.optBoolean("windNoiseFilterEnabled", true),
                autoDynamicPacing = tlObj.optBoolean("autoDynamicPacing", true),
                autoRemixMusicEnabled = tlObj.optBoolean("autoRemixMusicEnabled", false),
                overlays = overlays,
                musicPlan = musicPlan,
                clips = clips,
                directorNote = tlObj.optString("directorNote", ""),
                ratioReport = tlObj.optString("ratioReport", ""),
                reviewScore = tlObj.optInt("reviewScore", 0),
                reviewRounds = tlObj.optInt("reviewRounds", 0),
                reviewAuditLog = (tlObj.optJSONArray("reviewAuditLog") ?: JSONArray()).let { arr -> List(arr.length()) { idx -> arr.optString(idx, "") }.filter { it.isNotBlank() } }
            )

            LoadedDraft(draftId, videos, musicList, selects, timeline)
        } catch (_: Exception) {
            null
        }
    }
}
