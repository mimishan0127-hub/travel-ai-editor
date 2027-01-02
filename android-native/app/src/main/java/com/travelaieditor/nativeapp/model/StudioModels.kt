package com.travelaieditor.nativeapp.model

import android.graphics.Bitmap
import android.net.Uri
import java.util.UUID

enum class ColorTag(val id: String, val label: String, val hex: Long) {
    RED("red", "紅標・神畫面", 0xFFFF5C72),
    BLUE("blue", "藍標・大遠景", 0xFF4F8CFF),
    GREEN("green", "綠標・特寫動作", 0xFF34D399),
    YELLOW("yellow", "黃標・人物情緒", 0xFFFBBF24)
}

enum class AspectRatioMode(val label: String, val width1080: Int, val height1080: Int, val width4k: Int, val height4k: Int) {
    PORTRAIT_9_16("9:16 直式 Reels", 1080, 1920, 2160, 3840),
    LANDSCAPE_16_9("16:9 橫式電影", 1920, 1080, 3840, 2160)
}

enum class ContentTheme(
    val id: String,
    val label: String,
    val desc: String,
    val avgClipSec: Float,
    val openingRoll: String,
    val bodyPattern: List<String>,
    val fillerCapPct: Float = 0.16f
) {
    TRAVEL_VLOG("travel_vlog", "✈️ 旅遊 Vlog", "大景建立(B) → 沿途細節(B) → 景點亮點體驗(A) → 呼吸空景(B) → 餘韻收尾", 3.4f, "B", listOf("B", "A", "A", "B"), 0.16f),
    FOOD_EXPLORE("food_explore", "🍜 美食探店", "門面氛圍(B) → 料理特寫(A) → 入口情緒(A) → 環境呼吸(B)", 2.6f, "B", listOf("A", "A", "B", "A"), 0.12f),
    ATTRACTION_GUIDE("attraction_guide", "🏯 景點介紹", "地標建立(B) → 建築細節(B) → 必做體驗(A) → 標誌性大景收尾", 3.2f, "B", listOf("B", "A", "B", "A"), 0.20f),
    EVENT_RECORD("event_record", "🎉 活動紀錄", "場地人潮(B) → 高光快剪(A) → 笑臉特寫(A) → 圓滿收尾", 2.4f, "B", listOf("A", "A", "A", "B"), 0.10f),
    FRIENDS_HANGOUT("friends_hangout", "👯 朋友出遊", "人物聚會(A) → 互動笑聲(A) → 環境美食呼吸(B) → 溫馨道別", 2.9f, "A", listOf("A", "A", "B", "A"), 0.14f)
}

data class LutPreset(
    val id: String,
    val shaderIdx: Int,
    val name: String,
    val category: String,
    val desc: String
)

data class FontPreset(
    val id: String,
    val name: String,
    val assetFile: String?, // null = system font
    val category: String = "手寫文青",
    val isSerif: Boolean = false
)

data class TransitionPreset(
    val id: String,
    val name: String,
    val category: String
)

data class VideoItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val displayName: String,
    val durationSec: Float,
    val width: Int,
    val height: Int,
    val capturedAtMs: Long = 0L,
    val gpsLat: Double? = null,
    val gpsLng: Double? = null,
    val dayIndex: Int = 1,
    val qualityScore: Float = 0.7f,
    val thumbnail: Bitmap? = null
)

enum class PersonRole(val id: String, val label: String, val icon: String) {
    PROTAGONIST("protagonist", "主角群", "⭐"),
    SUPPORTING("supporting", "旅伴配角", "🤝"),
    PASSERBY("passerby", "路人過場", "🚶"),
    NONE("none", "無人物", "")
}

enum class ClipKind(val id: String, val label: String) {
    VIDEO("video", "一般影片"),
    SOLID_COLOR("solid_color", "純色幕"),
    GRADIENT("gradient", "漸層幕"),
    CUSTOM_MEDIA("custom_media", "自訂免分析片")
}

data class SolidCardPreset(
    val id: String,
    val label: String,
    val kind: ClipKind,
    val startColorHex: Long,
    val endColorHex: Long,
    val defaultTextHex: Long = 0xFFFFFFFF
)

enum class SubjectType(val id: String, val label: String, val icon: String) {
    PEOPLE_INTERACTION("people", "主角互動", "🥰"),
    FOOD_SHOP("food_shop", "美食特寫", "🍜"),
    SHOP_CAFE("shop_cafe", "探店環境", "☕"),
    ARCHITECTURE_LANDMARK("architecture", "地標建築", "🏯"),
    TRANSPORT_RIDE("transport", "交通移動", "🚠"),
    NATURE_SCENERY("nature", "山林自然", "🏔️"),
    NATURE_WATER("nature_water", "海岸湖泊", "🌊"),
    ANIMAL_PET("animal", "動物萌寵", "🐾"),
    ACTIVITY_EVENT("activity", "活動體驗", "🎡"),
    HOTEL_STAY("hotel_stay", "住宿空間", "🏨"),
    CRAFT_SOUVENIR("craft_souvenir", "文創小物", "🎁"),
    OTHER_DETAIL("other_detail", "其他特寫", "📦"),
    AMBIENT_BROLL("ambient", "空景過場", "☁️"),
    NO_SUBJECT_DEFECT("defect", "無效淘汰", "⚠️")
}

enum class CutCueTier(val weight: Float, val label: String) {
    S_CLIMAX(3.0f, "S級高潮／頓點"),
    A_PHRASE(2.0f, "A級重拍／樂句"),
    B_BEAT(1.0f, "B級鼓點"),
    C_SUBBEAT(0.45f, "C級快閃連擊")
}

data class MusicalCutCue(
    val timeSec: Float,
    val tier: CutCueTier,
    val kind: String,     // "drop" | "stutter_return" | "dynamic_shift" | "vocal_climax" | "vocal_phrase" | "downbeat" | "beat" | "snare" | "subbeat"
    val strength: Float = 0.8f
)

data class MusicSection(
    val label: String,    // "intro" | "verse" | "pre_chorus" | "chorus" | "bridge" | "outro"
    val startSec: Float,
    val endSec: Float,
    val avgEnergy: Float,
    val avgVocal: Float
)

enum class ClipLockLevel(val label: String) {
    NONE("未鎖定"),
    SOFT_AI("AI 軟鎖定"),
    HARD_USER("🔒 使用者硬鎖定")
}

data class DiagnosticReport(
    val avgCutErrorMs: Int = 0,
    val sTierHitRatePct: Int = 0,
    val energyCorrPct: Int = 0,
    val actionIntactPct: Int = 100,
    val vocalMidCuts: Int = 0,
    val adjSemanticDupCount: Int = 0,
    val scaleVarietyPct: Int = 0,
    val eyeMotionSmoothPct: Int = 0,
    val colorMoodFlowPct: Int = 0,
    val breathingContrastPct: Int = 0,
    val stopReason: String = ""
)

data class MusicTransient(
    val timeSec: Float,
    val strength: Float, // 0.3..1.0
    val band: String     // "KICK" (咚) | "SNARE" (噠/刷琴)
)

data class RapidBurstZone(
    val startSec: Float,
    val hits: List<Float> // 2..4 tightly packed drum/strum hit timestamps
)

data class MusicStartSuggestion(
    val startSec: Float,
    val suggestedEndSec: Float,
    val label: String,
    val reason: String,
    val colorHex: Long
)

data class MusicSegment(
    val id: String = UUID.randomUUID().toString(),
    val musicId: String,
    val displayName: String,
    val uri: Uri,
    val sourceDurationSec: Float,
    val startSec: Float = 0f,
    val endSec: Float = 60f,
    val gain: Float = 0.72f,
    val crossfadeSec: Float = 1.2f
) {
    val playDurationSec: Float get() = (endSec - startSec).coerceAtLeast(1.5f)
}

data class MusicItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val displayName: String,
    val durationSec: Float,
    val bpm: Float = 115f,
    val dropSec: Float = 20f,
    val beats: List<Float> = emptyList(),
    val energyCurve: List<Float> = emptyList(),
    val tempoDensityCurve: List<Float> = emptyList(), // 0.0 (慢板溫柔) -> 1.0 (密集快節奏)
    val tensionCurve: List<Float> = emptyList(),      // 0.0 (溫柔和緩) -> 1.0 (激昂熱血)
    val transients: List<MusicTransient> = emptyList(),
    val rapidBursts: List<RapidBurstZone> = emptyList(),
    val phrasePoints: List<Float> = emptyList(),
    val preDropBreathSec: Float = -1f,
    val introEndSec: Float = 8f,
    val outroStartSec: Float = 0f,
    val strongDownbeats: List<Float> = emptyList(),   // Bar-1 heavy downbeats (重拍)
    val pauseStutterPoints: List<Float> = emptyList(),// Sudden quiet pause/stutter drops (卡頓點)
    val dynamicShiftPoints: List<Float> = emptyList(),// Quiet<->Loud volume shifts (大小聲轉換點)
    val startSuggestions: List<MusicStartSuggestion> = emptyList(), // Color-coded AI-recommended song entry points!
    val moodLabel: String = "",                        // Auto-classified song mood (e.g. 🎹溫柔抒情 / 🎸輕快旅拍 / 🥁動感節拍)
    // v7.0 High-Res Music Engine 2.0 fields (20ms DSP + HPSS Vocal/Drum + YIN F0 + SSM + S/A/B/C Cues)
    val vocalCurve: List<Float> = emptyList(),         // Per-0.25s vocal activity & loudness curve (0..1)
    val drumCurve: List<Float> = emptyList(),          // Per-0.25s percussive drum impulse curve (0..1)
    val pitchTensionCurve: List<Float> = emptyList(),  // Per-0.25s vocal pitch climax / soaring tension (0..1)
    val lufsCurve: List<Float> = emptyList(),          // Per-0.25s short-term LUFS perceptual loudness (0..1)
    val cutCues: List<MusicalCutCue> = emptyList(),    // Graded S/A/B/C cut cues with ±0.02s precision!
    val sections: List<MusicSection> = emptyList(),    // Intro / Verse / Pre-Chorus / Chorus / Bridge / Outro
    val musicGenreHint: String = "",                   // v13.0 YAMNet BGM genre ("vocal_pop" | "acoustic" | "rock_drum" | "edm_beat")
    val analysisVersion: Int = 13
)

enum class ShotScale(val label: String) {
    WIDE("大景"),
    MEDIUM("中景"),
    CLOSE_UP("特寫")
}

enum class LightingMood(val label: String, val icon: String, val order: Int) {
    DAYLIGHT("日景", "☀️", 1),
    INDOOR_WARM("室內暖光", "☕", 2),
    GOLDEN_HOUR("黃金夕陽", "🌇", 3),
    NIGHT("夜景", "🌙", 4)
}

/**
 * v16.3 Per-0.10s Forensic Timeline Micro-Sample (captured in Stage 3 0.25s + calibrated in Stage 4 0.10s!).
 * Enables zero-lag 0.2s Editor Pre-Flight, 0.1s Seam Cut Precision, and 0.5s Self-Review Full-Film Audit!
 */
data class ClipMicroSample(
    val tSec: Float,
    val appeal: Float = 0.70f,
    val motion: Float = 0.25f,
    val luma: Float = 0.50f,
    val focusX: Float = 0.50f,
    val faceTopY: Float = 0.25f,
    val faceAreaRatio: Float = 0f,
    val faceCropped: Boolean = false,
    val headCut: Boolean = false,
    val bigHead: Boolean = false,
    val smileProb: Float = 0f,
    val eyesOpenProb: Float = 1f,
    val speechActive: Boolean = false,
    val halfFaceCut: Boolean = false,
    val subjectCropped: Boolean = false,
    val objectAreaRatio: Float = 0f,
    val blownHighlightPct: Float = 0f,
    val roiSharpness: Float = 0.50f
)

data class SelectClip(
    val id: String = UUID.randomUUID().toString(),
    val videoId: String,
    val uri: Uri,
    val displayName: String,
    val sourceDurationSec: Float,
    val inSec: Float,
    val outSec: Float,
    val stableInSec: Float = inSec,         // Shake-free safe leading boundary!
    val stableOutSec: Float = outSec,       // Shake-free safe trailing boundary!
    val capturedAtMs: Long = 0L,
    val gpsLat: Double? = null,
    val gpsLng: Double? = null,
    val dayIndex: Int = 1,
    val colorTag: ColorTag,
    val rollType: String, // "A" or "B"
    val qualityScore: Float,
    val highlightScore: Float = qualityScore,
    val motionScore: Float = 0.45f,
    val centerPop: Float = 0.5f,
    val emptyGround: Boolean = false,
    val visualClutter: Boolean = false,
    val fastPanBlur: Boolean = false,
    val endsWithSettle: Boolean = false,
    val peakSec: Float = (inSec + outSec) * 0.5f,
    val coreStartSec: Float = (peakSec - 0.60f).coerceAtLeast(inSec),
    val coreEndSec: Float = (peakSec + 0.60f).coerceAtMost(outSec),
    val rawLabels: List<String> = emptyList(),
    val subClusterTag: String = "",
    val isMemoryLocked: Boolean = false,
    val panX: Float = 0f,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    val focusStartX: Float = 0.5f,          // Dynamic subject tracking start X (20% of clip)
    val focusEndX: Float = 0.5f,            // Dynamic subject tracking end X (80% of clip)
    val colorTemp: Float = 0f,
    val shotScale: ShotScale = ShotScale.MEDIUM,
    val lightingMood: LightingMood = LightingMood.DAYLIGHT,
    val hasPeople: Boolean = false,
    val hasSpeech: Boolean = false,
    val personRole: PersonRole = PersonRole.NONE,
    val faceAreaRatio: Float = 0f,
    val faceSig: List<Float> = emptyList(), // 24-dim on-device face/upper-body signature for protagonist clustering!
    val semanticSig: List<Float> = emptyList(), // 32-dim spatial+structural semantic embedding for deep dedup!
    val subjectType: SubjectType = SubjectType.AMBIENT_BROLL,
    val subjectClarity: Float = 0.65f,
    val aestheticScore: Float = 0.68f,
    val detectedSignText: String = "",
    val hasActionPose: Boolean = false,
    val audioSceneTag: String = "clean",
    val lufsNormGain: Float = 1.0f,         // Auto -14 LUFS broadcast loudness gain multiplier!
    val sceneGroupId: Int = 0,
    val colorSig: List<Float> = emptyList(),
    val summary: String,
    val thumbnail: Bitmap? = null,
    val mustInclude: Boolean = false,
    val excluded: Boolean = false,
    // v7.0 Deep Vision & Action Envelope fields
    val actionStartSec: Float = inSec,
    val actionHoldEndSec: Float = outSec,
    val horizonTiltDeg: Float = 0f,
    val isWhipPan: Boolean = false,
    val isBokeh: Boolean = false,
    val shallowDepthScore: Float = 0.5f,
    val foregroundWipeSec: Float = -1f,
    val headYawDeg: Float = 0f,
    val exclamationSec: Float = -1f,
    val visualLuminance: Float = 0.5f,
    // v10.0 Flagship Neural Suite fields (MobileCLIP2-S0 + Face 52-Blendshape + NIMA Aesthetics)
    val clipTopSummary: String = "",
    val faceExpressionLabel: String = "",
    val nimaScore10: Float = 0f,
    // v11.0 Orientation-Aware Smart Selection (effective display width / height after rotation)
    val sourceAspectRatio: Float = 1.777f,
    // v12.0 Full-Metadata Brain fields (FPS, HDR10/HLG, Silent Timelapse, Spot GPS, Album, Local Hour)
    val captureFps: Float = 30f,
    val isHdr10Bit: Boolean = false,
    val isSilentTimelapse: Boolean = false,
    val geoSpotName: String = "",
    val albumBucketName: String = "",
    val captureHourOfDay: Int = -1,
    // v13.0 13-Engine 100% Full-Chain Synergy fields
    val subjectTopY: Float = 0.25f,
    val isBacklitDarkSubject: Boolean = false,
    val hasBackViewPose: Boolean = false,
    val clipAestheticDelta: Float = 0f,
    val clipCriticNote: String = "",
    // v14.0 10-Axis 3,000-Scenario Holographic Clip DNA fields (100% offline, backward-compatible defaults!)
    // Axis 1: Secondary Subject + Person Behavior + Group/Animal Hero
    val secondarySubject: SubjectType? = null,
    val personBehaviorTag: String = "NONE",     // SMILE_BONDING | TALKING | FOCUS_OBJECT | BACK_VIEW | MASK_WALK | GROUP_HERO | ANIMAL_HERO | NONE
    val isGroupHero: Boolean = false,
    val isAnimalHero: Boolean = false,
    // Axis 2: Region & Environment Consensus (GPS / 720p OCR / Landmark / Album)
    val regionCode: String = "AUTO",            // JP | KR | TH | VN | HK | US | TW | AUTO
    val regionSource: String = "",              // GPS | 720p OCR共識 | 地標共識 | 相簿名稱 | 手動鎖定
    // Axis 3: Emotional Energy & Mood
    val emotionalEnergy: Float = 0.50f,         // 0.0..1.0 composite smile + color + cheer + action + animal energy
    val moodTone: String = "CASUAL_FILLER",     // HIGH_CLIMAX | WARM_JOY | EPIC_SCENIC | CALM_HEALING | CASUAL_FILLER
    // Axis 4: Narrative Function & Cause-Effect Lock
    val storyRole: String = "EXPERIENCE",       // ESTABLISHING | CHAPTER_BRIDGE | SETUP_ACTION | EXPERIENCE | CLIMAX | PAYOFF_REVEAL | OUTRO
    // Axis 5: Intra-Clip Dynamic Trajectory
    val trajectoryType: String = "STATIC_HOLD", // SETTLE_END | REVEAL_ARC | SMOOTH_PAN | WALKING_FOLLOW | STATIC_HOLD
    // Axis 6: Readability & Awkward/Privacy Guard
    val minReadabilitySec: Float = 1.4f,        // 1.2..3.0s minimum hold for dense signs/menus/vistas
    val isAwkwardExpr: Boolean = false,         // Non-smile wide jaw / closed eyes / frown guard
    val privacyCaution: Boolean = false,        // Passport MRZ / 16-digit card number caution
    // Axis 7: Audio Cut Fitness & Native Audio Priority / Wind Guard
    val audioCutFitness: String = "A_GROOVE",   // S_IMPACT | A_GROOVE | SOFT_FLOW
    val nativeAudioPriority: Boolean = false,   // Cheer / countdown / speech worth ducking BGM
    val windClippedNoise: Boolean = false,      // Severe wind/clipping -> force mute original audio
    // Axis 8: Trip Uniqueness & Sibling Dedup Cluster (Stage 6 computed!)
    val siblingGroupId: Int = 0,
    val tripUniqueness: Float = 0.80f,          // 0.1..1.0 rarity across the entire trip
    val isStepProgression: Boolean = false,     // Same-table cooking/unboxing/craft steps -> immune to DUP!
    // Axis 9: Extreme Weather & Micro-Environment Shield
    val envProfile: String = "CLEAR",           // CLEAR | RAIN_OVERCAST | SNOW_HIGH_KEY | MIST_STEAM | LOW_LIGHT_WARM | NEON_STAGE | GLASS_MIRROR | SILHOUETTE_ART
    // Axis 10: Capture Grammar & Tempo Mode
    val captureGrammar: String = "NORMAL",      // NORMAL | SLOW_MO_READY | TIMELAPSE | SPORTS_IMPACT | POV_MOTION | TRIPOD_STATIC
    // Stage 5/6 Audit Badge
    val rescuedInStage56: Boolean = false,
    // v16.3 Pixel-Accurate 4-Edge Framing + Stage 3/4 0.10s Forensic Timeline Notebook!
    val faceCroppedRatio: Float = 0f,
    val headCutRatio: Float = 0f,
    val foregroundFaceCount: Int = 0,
    val trimmedHeadBadSec: Float = 0f,
    val trimmedTailBadSec: Float = 0f,
    val forensicNotebook: String = "",
    val microSamples: List<ClipMicroSample> = emptyList(),
    // v19.1 Orthogonal 5-Root Global Taxonomy (70 branches, zero cross-overwrite!)
    val root1Entity: String = "",
    val root2Activity: String = "",
    val root3Place: String = "",
    val root4Climate: String = "",
    val root5Intent: String = "",
    // v22.0 Universal Daily-Life + Global-Travel 6D Extensions (dual-label + camera grammar + narrative role)
    val secondarySubjectType: SubjectType? = null,
    val root6NarrativeRole: String = "",
    val cameraGrammarTag: String = "",
    // v25.0 24-Layer Cognitive Reasoning Brain fields (100% backward-compatible defaults!)
    val cognitiveTrunkId: String = "",
    val cognitiveBranchLabel: String = "",
    val secondaryTrunkLabel: String = "",
    val cognitiveReason: String = "",
    val needsUserConfirm: Boolean = false,
    val narrativeRole: String = ""
) {
    val durationSec: Float get() = (outSec - inSec).coerceAtLeast(0.5f)
    fun root5DSignature(): String = "$root1Entity|$root2Activity|$root3Place"

    /**
     * Single Source of Truth for People Quota (respects Root-1 NON_HUMAN_PURE hard lock!).
     */
    fun isTruePersonShot(): Boolean {
        if (root1Entity == "NON_HUMAN_PURE" || cognitiveTrunkId == "TRUNK_07_ART_EXHIBITION") return false
        if (hasBackViewPose && faceAreaRatio < 0.25f && subjectType != SubjectType.PEOPLE_INTERACTION) return false
        if (root1Entity.startsWith("PROTAGONIST") || root1Entity == "COMPANION_CANDID" || root1Entity == "SILHOUETTE_HUMAN") return true
        if (isGroupHero) return true
        if (subjectType == SubjectType.PEOPLE_INTERACTION) return true
        if (faceAreaRatio >= 0.035f) return true
        if (hasPeople && (personRole == PersonRole.PROTAGONIST || personRole == PersonRole.SUPPORTING)) return true
        if (personBehaviorTag in setOf("SMILE_BONDING", "TALKING", "MASK_WALK", "GROUP_HERO")) return true
        return false
    }
}

data class TimelineClip(
    val clipId: String = UUID.randomUUID().toString(),
    val selectId: String,
    val videoId: String,
    val uri: Uri,
    val displayName: String,
    val sourceDurationSec: Float,
    val inSec: Float,
    val outSec: Float,
    val stableInSec: Float = 0f,
    val stableOutSec: Float = sourceDurationSec,
    val capturedAtMs: Long = 0L,
    val speed: Float = 1.0f,
    val speedRamp: String = "none", // none | whip_in_out | hero_slowmo
    val colorTag: ColorTag = ColorTag.BLUE,
    val rollType: String = "B",
    val shotScale: ShotScale = ShotScale.MEDIUM,
    val lightingMood: LightingMood = LightingMood.DAYLIGHT,
    val hasPeople: Boolean = false,
    val hasSpeech: Boolean = false,
    val personRole: PersonRole = PersonRole.NONE,
    val subjectType: SubjectType = SubjectType.AMBIENT_BROLL,
    val subjectClarity: Float = 0.65f,
    val aestheticScore: Float = 0.68f,
    val detectedSignText: String = "",
    val hasActionPose: Boolean = false,
    val audioSceneTag: String = "clean",
    val lufsNormGain: Float = 1.0f,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val warmth: Float = 0f,
    val cropZoom: Float = 1.0f,
    val cropPanX: Float = 0f, // -0.45..+0.45
    val cropPanEndX: Float = 0f, // Dynamic Auto-Reframe end pan X (-0.45..+0.45)
    val cropPanY: Float = 0f, // -0.45..+0.45
    val sceneGroupId: Int = 0,
    val motionScore: Float = 0.45f,
    val panX: Float = 0f,
    val semanticSig: List<Float> = emptyList(),
    val endsWithSettle: Boolean = false,
    val peakSec: Float = (inSec + outSec) * 0.5f,
    val coreStartSec: Float = inSec,
    val coreEndSec: Float = outSec,
    val clipKind: ClipKind = ClipKind.VIDEO,
    val bgColorStartHex: Long = 0xFF0A0C12,
    val bgColorEndHex: Long = 0xFF1A2236,
    val cardTitle: String = "",
    val cardSubtitle: String = "",
    val bypassSelfReview: Boolean = false,
    val actLabel: String = "",
    val reason: String = "",
    val transitionIn: String = "hard_cut",
    val transitionDurSec: Float = 0.60f,
    val keepOriginalAudio: Boolean = true,
    val originalAudioGain: Float = 0.45f,
    val subtitleText: String = "",
    val locked: Boolean = false,
    val lockLevel: ClipLockLevel = if (locked) ClipLockLevel.HARD_USER else ClipLockLevel.NONE,
    val colorTemp: Float = 0f,
    val actionStartSec: Float = inSec,
    val actionHoldEndSec: Float = outSec,
    val matchedCueTier: String = "",
    val cutErrorMs: Int = 0,
    // v10.2 Full 10-Engine Synergy fields carried directly on TimelineClip
    val clipTopSummary: String = "",
    val faceExpressionLabel: String = "",
    val nimaScore10: Float = 0f,
    val foregroundWipeSec: Float = -1f,
    val isBokeh: Boolean = false,
    // v12.0 Full-Metadata fields carried onto TimelineClip (60fps slowmo, HDR tone-map, GPS chapter cards)
    val captureFps: Float = 30f,
    val isHdr10Bit: Boolean = false,
    val geoSpotName: String = "",
    // v13.0 Eye-Line Continuity + Title Safe Zone + Backlit Exposure Boost
    val headYawDeg: Float = 0f,
    val subjectTopY: Float = 0.25f,
    val isBacklitDarkSubject: Boolean = false,
    // v14.0 10-Axis Full-Chain Wiring fields carried directly on TimelineClip!
    val faceAreaRatio: Float = 0f,
    val personBehaviorTag: String = "NONE",
    val isGroupHero: Boolean = false,
    val isAnimalHero: Boolean = false,
    val emotionalEnergy: Float = 0.50f,
    val storyRole: String = "EXPERIENCE",
    val trajectoryType: String = "STATIC_HOLD",
    val minReadabilitySec: Float = 1.4f,
    val isAwkwardExpr: Boolean = false,
    val audioCutFitness: String = "A_GROOVE",
    val nativeAudioPriority: Boolean = false,
    val windClippedNoise: Boolean = false,
    val siblingGroupId: Int = 0,
    val tripUniqueness: Float = 0.80f,
    val isStepProgression: Boolean = false,
    val envProfile: String = "CLEAR",
    val captureGrammar: String = "NORMAL",
    val dayIndex: Int = 1,
    val faceCroppedRatio: Float = 0f,
    val headCutRatio: Float = 0f,
    val forensicNotebook: String = "",
    val microSamples: List<ClipMicroSample> = emptyList(),
    val root1Entity: String = "",
    val root2Activity: String = "",
    val root3Place: String = "",
    val root4Climate: String = "",
    val root5Intent: String = "",
    // v22.0 Universal Daily-Life + Global-Travel 6D Extensions
    val secondarySubjectType: SubjectType? = null,
    val root6NarrativeRole: String = "",
    val cameraGrammarTag: String = "",
    // v25.0 24-Layer Cognitive Reasoning Brain passthrough
    val cognitiveTrunkId: String = "",
    val narrativeRole: String = "",
    val thumbnail: Bitmap? = null
) {
    val rawDurationSec: Float get() = (outSec - inSec).coerceAtLeast(0.5f)
    val playDurationSec: Float get() = rawDurationSec / speed.coerceAtLeast(0.5f)
    fun root5DSignature(): String = "$root1Entity|$root2Activity|$root3Place"

    fun isTruePersonShot(): Boolean {
        if (clipKind != ClipKind.VIDEO) return false
        if (root1Entity == "NON_HUMAN_PURE" || cognitiveTrunkId == "TRUNK_07_ART_EXHIBITION") return false
        if (root1Entity.startsWith("PROTAGONIST") || root1Entity == "COMPANION_CANDID" || root1Entity == "SILHOUETTE_HUMAN") return true
        if (isGroupHero) return true
        if (subjectType == SubjectType.PEOPLE_INTERACTION) return true
        if (faceAreaRatio >= 0.035f) return true
        if (hasPeople && (personRole == PersonRole.PROTAGONIST || personRole == PersonRole.SUPPORTING)) return true
        if (personBehaviorTag in setOf("SMILE_BONDING", "TALKING", "MASK_WALK", "GROUP_HERO")) return true
        return false
    }
}

data class TextOverlayLayer(
    val id: String = UUID.randomUUID().toString(),
    val role: String = "title", // title | subtitle | tag | body
    val text: String,
    val fontId: String = "jason_handwriting",
    val fontSizePct: Float = 100f,
    val colorHex: Long = 0xFFFFFFFF,
    val bgStyle: String = "shadow", // shadow | pill_dark | pill_light | outline | none
    val posXPct: Float = 50f,
    val posYPct: Float = 18f,
    val bold: Boolean = true,
    val enabled: Boolean = true,
    val startSec: Float = 0f,           // When this text card appears in the timeline
    val durationSec: Float = 0f,        // 0f = full video; >0f = exact display duration in seconds
    val transitionStyle: String = "fade",// none | fade | slide_up | slide_left | zoom_in | typewriter
    val linkedClipId: String = "",      // v9.0 Linked solid/gradient card ID (moves/deletes together!)
    // v11.0 Rich Typography (Thin/Regular/Medium/Bold/Black + Italic + Cinema Letter Spacing)
    val fontWeight: Int = if (bold) 700 else 400, // 300=細, 400=標準, 500=中粗, 700=粗, 900=特粗
    val italic: Boolean = false,
    val letterSpacingEm: Float = 0.04f  // 0.00..0.35 em
)

data class MusicPlan(
    val musicItem: MusicItem? = null,
    val startOffsetSec: Float = 0f,
    val musicGain: Float = 0.7f,
    val fadeInSec: Float = 0.6f,
    val fadeOutSec: Float = 1.6f,
    val duckingEnabled: Boolean = true,
    val userAnchors: List<Float> = emptyList(), // User-tapped custom beat/cut anchor timestamps (in song seconds)
    val segments: List<MusicSegment> = emptyList() // Multi-segment chained BGM for 3m..20m+ feature films!
)

enum class HookStyle(val id: String, val label: String) {
    CHRONOLOGICAL("chronological", "自然順敘開場"),
    VISUAL("visual", "倒敘王牌開場"),
    MONTAGE_TEASER("montage_teaser", "快閃3鏡預告")
}

enum class PacingDensity(val id: String, val label: String, val multiplier: Float, val beatsPerCut: Int) {
    ULTRA_SLOW("ultra_slow", "🐢 慢", 1.65f, 8),
    RELAXED("relaxed", "🌿 中慢", 1.28f, 6),
    BALANCED("balanced", "⚖️ 中", 1.0f, 4),
    DYNAMIC("dynamic", "⚡ 中快", 0.68f, 3),
    MUSIC_DRIVEN("music_driven", "🔥 快", 0.48f, 2)
}

enum class TransitionStrategy(val id: String, val label: String) {
    HARD_CUT_FOCUS("hard_cut_focus", "純粹硬切（預設手動加轉場）"),
    ENERGY_PEAKS("energy_peaks", "音樂重拍轉場"),
    CINEMATIC_DISSOLVE("cinematic_dissolve", "柔和電影淡化")
}

enum class BeatCutMode(val id: String, val label: String) {
    SMOOTH("smooth", "🌊 柔和順流"),
    DRUM_HITS("drum_hits", "🥁 真實鼓點卡點"),
    DYNAMIC_STUTTER("dynamic_stutter", "🎯 頓點與大小聲轉換"),
    RAPID_BURST("rapid_burst", "⚡ 咚咚咚連擊快切")
}

enum class VideoCodecMode(val id: String, val label: String) {
    H264("h264", "H.264（通用相容）"),
    H265("h265", "H.265 HEVC（高畫質省空間）")
}

enum class SubtitleMode(val id: String, val label: String) {
    OFF("off", "關閉字幕（純畫面）"),
    TITLES_ONLY("titles_only", "僅片頭與標題"),
    FULL("full", "完整字幕與旁白")
}

data class TimelineDoc(
    val projectName: String = "我的旅遊影片",
    val theme: ContentTheme = ContentTheme.TRAVEL_VLOG,
    val aspectRatio: AspectRatioMode = AspectRatioMode.PORTRAIT_9_16,
    val targetDurationSec: Int = 45,
    val beatCutMode: BeatCutMode = BeatCutMode.DRUM_HITS,
    val peopleFocusBias: Float = 0.5f, // 0f = 風景建築優先, 1f = 人物情緒優先
    val highlightOrderBias: Float = 0.2f, // 0f = 嚴格時間順敘, 1f = 極致高光優先
    val threeSecShieldEnabled: Boolean = true,
    val variationSeed: Int = 0,
    val hookStyle: HookStyle = HookStyle.CHRONOLOGICAL,
    val pacingDensity: PacingDensity = PacingDensity.BALANCED,
    val transitionStrategy: TransitionStrategy = TransitionStrategy.HARD_CUT_FOCUS,
    val kenBurnsEnabled: Boolean = true,
    val cinemaBookendsEnabled: Boolean = true,
    val autoColorMatchEnabled: Boolean = true,
    val jCutEnabled: Boolean = true,
    val speedRampEnabled: Boolean = true,
    val lutId: String = "japanese_airy",
    val lutIntensity: Float = 0.75f,
    val introTransition: String = "fade_black",
    val introTransitionDurSec: Float = 0.60f,
    val outroTransition: String = "fade_black",
    val outroTransitionDurSec: Float = 0.60f,
    val subtitleMode: SubtitleMode = SubtitleMode.TITLES_ONLY,
    val mainFontId: String = "jason_handwriting",
    val openingTitle: String = "",
    val subtitleScale: Float = 1.0f,
    val subtitlePosYPct: Float = 82f,
    val exportFps: Int = 30,
    val exportBitrateQuality: Int = 75, // 30..100
    val videoCodec: VideoCodecMode = VideoCodecMode.H264,
    val exportCleanCopy: Boolean = false,
    val exportDualAspect: Boolean = false,
    val muteAllOriginalAudio: Boolean = false,
    val windNoiseFilterEnabled: Boolean = true, // 120Hz High-Pass DSP + auto wind-noise attenuation!
    val autoDynamicPacing: Boolean = true,      // Auto-accelerate on chorus drop, slow down on calm intro/outro!
    val autoRemixMusicEnabled: Boolean = false, // v7.0 Auto-Remix seamless Intro -> Pre-Chorus -> Chorus -> Outro!
    val tripRegionOverride: String = "AUTO",    // v14.0 Optional manual country lock ("AUTO" | "JP" | "KR" | "TH" | "VN" | "HK" | "US" | "TW")
    val overlays: List<TextOverlayLayer> = emptyList(),
    val musicPlan: MusicPlan = MusicPlan(),
    val clips: List<TimelineClip> = emptyList(),
    val directorNote: String = "",
    val ratioReport: String = "",
    val reviewScore: Int = 0,
    val reviewRounds: Int = 0,
    val reviewAuditLog: List<String> = emptyList(),
    val diagnosticReport: DiagnosticReport? = null
) {
    val totalPlaySec: Float get() = clips.sumOf { it.playDurationSec.toDouble() }.toFloat()
}

object StudioCatalogs {
    val LUTS: List<LutPreset> = listOf(
        LutPreset("japanese_airy", 1, "日系清新空氣", "日系空氣", "柔和提亮、微青高光、通透日常感"),
        LutPreset("kyoto_cyan_film", 2, "京都微青膠片", "日系空氣", "低飽和青綠調、古都靜謐氛圍"),
        LutPreset("hokkaido_snow", 3, "北海道冷調雪白", "日系空氣", "乾淨冷白高光、清澈藍灰陰影"),
        LutPreset("tokyo_street", 4, "東京街頭高對比", "日系空氣", "俐落對比、都會藍青暗部"),
        LutPreset("island_aqua", 5, "海島透明藍綠", "日系空氣", "強化海洋蒂芬妮藍綠與陽光感"),
        LutPreset("kodak_portra_gold", 6, "柯達 Portra 暖金", "底片復古", "自然暖膚色、金色午後光澤"),
        LutPreset("fuji_classic_chrome", 7, "富士 Classic Chrome", "底片復古", "經典紀實低飽和、沉穩層次"),
        LutPreset("retro_90s_brown", 8, "懷舊 90s 暖棕", "底片復古", "溫暖焦糖棕調、微淡黑位復古感"),
        LutPreset("old_town_amber", 9, "老城琥珀夕陽", "底片復古", "濃厚黃昏琥珀橘、歐陸古城氛圍"),
        LutPreset("bw_documentary", 10, "黑白紀實高反差", "底片復古", "經典銀鹽黑白、強烈光影張力"),
        LutPreset("cinematic_teal_orange", 11, "經典青橙電影", "電影質感", "陰影微青、高光暖橙大片感"),
        LutPreset("nordic_wilderness", 12, "北歐荒野冷冽", "電影質感", "冷峻深藍灰與墨綠、孤獨史詩感"),
        LutPreset("morocco_warm_sand", 13, "摩洛哥沙漠暖砂", "電影質感", "大地陶土暖砂色、異國風情"),
        LutPreset("cyber_neon_night", 14, "賽博霓虹夜景", "電影質感", "強化紫紅與青藍霓虹、都會夜遊"),
        LutPreset("epic_moody_dark", 15, "低飽和史詩暗調", "電影質感", "壓低高光、沉鬱深邃電影氛圍"),
        LutPreset("cafe_warm_roast", 16, "咖啡館暖烘焙", "美食探店", "焦糖木質暖調、提升咖啡甜點食慾"),
        LutPreset("dessert_cream_soft", 17, "甜點奶油柔光", "美食探店", "粉嫩奶油柔和曲線、可愛探店風"),
        LutPreset("night_market_vivid", 18, "夜市霓虹鮮活", "美食探店", "高活力暖色與清晰暗部、夜市感"),
        LutPreset("natural_true_color", 0, "自然真實還原", "美食探店", "忠實還原現場色彩、微調通透度"),
        LutPreset("clean_bright_white", 19, "通透白平衡提亮", "美食探店", "明亮乾淨白平衡、萬用日常 Vlog")
    )

    val FONTS: List<FontPreset> = listOf(
        // 手寫文青 (8)
        FontPreset("jason_handwriting", "清松手寫體（文青首選）", "fonts/JasonHandwriting1-Regular.ttf", "手寫文青"),
        FontPreset("chenyuluoyan", "辰宇落雁體（細膩手寫）", "fonts/ChenYuluoyan-Thin-Monospaced.ttf", "手寫文青"),
        FontPreset("iansui", "芫荽體（台灣硬筆楷手寫）", "fonts/Iansui-Regular.ttf", "手寫文青"),
        FontPreset("lxgw_wenkai", "霞鶩文楷繁中（溫潤手寫）", "fonts/LXGWWenKaiTC-Regular.ttf", "手寫文青"),
        FontPreset("klee_one", "Klee 教科書手寫體", "fonts/KleeOne-Regular.ttf", "手寫文青"),
        FontPreset("zen_kurenaido", "紅道鋼筆手寫體", "fonts/ZenKurenaido-Regular.ttf", "手寫文青"),
        FontPreset("yomogi", "蓬萊手帳可愛手寫", "fonts/Yomogi-Regular.ttf", "手寫文青"),
        FontPreset("hachi_maru", "蜂丸 POP 少女手寫", "fonts/HachiMaruPop-Regular.ttf", "手寫文青"),
        // 明體宋體 / 類新細明體 (7)
        FontPreset("cactus_serif", "仙人掌古典明體（類新細明體）", "fonts/CactusClassicalSerif-Regular.ttf", "明體宋體", isSerif = true),
        FontPreset("noto_serif_tc", "思源宋體繁中（經典電影明體）", "fonts/NotoSerifTC-Regular.ttf", "明體宋體", isSerif = true),
        FontPreset("shippori_mincho", "築紫古典明體（日系雜誌）", "fonts/ShipporiMincho-Regular.ttf", "明體宋體", isSerif = true),
        FontPreset("zen_old_mincho", "禪韻舊明體（文青書卷）", "fonts/ZenOldMincho-Regular.ttf", "明體宋體", isSerif = true),
        FontPreset("kaisei_opti", "解星現代明體（精緻標題）", "fonts/KaiseiOpti-Regular.ttf", "明體宋體", isSerif = true),
        FontPreset("kaisei_decol", "解星裝飾明體（柔美筆鋒）", "fonts/KaiseiDecol-Regular.ttf", "明體宋體", isSerif = true),
        FontPreset("system_serif", "系統襯線明體", null, "明體宋體", isSerif = true),
        // 黑體圓體 (8)
        FontPreset("jf_openhuninn", "粉圓體（人氣探店圓體）", "fonts/jf-openhuninn-2.0.ttf", "黑體圓體"),
        FontPreset("noto_sans_tc", "思源黑體繁中（現代萬用）", "fonts/NotoSansTC-Regular.ttf", "黑體圓體"),
        FontPreset("chocolate_sans", "朱古力古典黑體（台北質感）", "fonts/ChocolateClassicalSans-Regular.ttf", "黑體圓體"),
        FontPreset("zen_maru", "禪圓體（柔和 Vlog 字幕）", "fonts/ZenMaruGothic-Regular.ttf", "黑體圓體"),
        FontPreset("kiwi_maru", "奇異果圓體（清甜可愛）", "fonts/KiwiMaru-Regular.ttf", "黑體圓體"),
        FontPreset("mplus_rounded", "M+ 日系圓黑體", "fonts/MPLUSRounded1c-Regular.ttf", "黑體圓體"),
        FontPreset("dela_gothic", "超粗海報黑體（震撼大標）", "fonts/DelaGothicOne-Regular.ttf", "黑體圓體"),
        FontPreset("system_sans", "系統俐落黑體", null, "黑體圓體"),
        // 書法與特色風格 (3)
        FontPreset("yuji_syuku", "佑字書法體（古寺禪意）", "fonts/YujiSyuku-Regular.ttf", "書法風格"),
        FontPreset("yuji_mai", "佑字毛筆行書（大氣旅拍）", "fonts/YujiMai-Regular.ttf", "書法風格"),
        FontPreset("cubic_11", "俐方體 11（復古像素點陣）", "fonts/Cubic_11.ttf", "書法風格"),
        // 歐美英標 (7)
        FontPreset("montserrat", "Montserrat（極簡英標）", "fonts/Montserrat-Regular.ttf", "歐美英標"),
        FontPreset("bebas_neue", "Bebas Neue（海報粗體）", "fonts/BebasNeue-Regular.ttf", "歐美英標"),
        FontPreset("caveat", "Caveat（英文手寫日記）", "fonts/Caveat-Regular.ttf", "歐美英標"),
        FontPreset("playfair", "Playfair Display（雜誌英標）", "fonts/PlayfairDisplay-Regular.ttf", "歐美英標", isSerif = true),
        FontPreset("cinzel", "Cinzel（史詩羅馬體）", "fonts/Cinzel-Regular.ttf", "歐美英標", isSerif = true),
        FontPreset("cormorant", "Cormorant（法式優雅襯線）", "fonts/CormorantGaramond-Regular.ttf", "歐美英標", isSerif = true),
        FontPreset("pacifico", "Pacifico（海島度假草寫）", "fonts/Pacifico-Regular.ttf", "歐美英標")
    )

    val TRANSITIONS: List<TransitionPreset> = listOf(
        // 雙鏡重疊融合 (12) — TRUE Two-Clip GPU Overlap Blending!
        TransitionPreset("cross_dissolve", "雙鏡絲滑疊化", "雙鏡融合"),
        TransitionPreset("blend_luma", "雙鏡光影溶合", "雙鏡融合"),
        TransitionPreset("blend_whip_left", "雙鏡左甩融合", "雙鏡融合"),
        TransitionPreset("blend_whip_right", "雙鏡右甩融合", "雙鏡融合"),
        TransitionPreset("blend_zoom_in", "雙鏡穿越推近", "雙鏡融合"),
        TransitionPreset("blend_zoom_out", "雙鏡穿越拉遠", "雙鏡融合"),
        TransitionPreset("blend_dream_blur", "雙鏡夢幻柔焦", "雙鏡融合"),
        TransitionPreset("blend_light_leak", "雙鏡膠片漏光", "雙鏡融合"),
        TransitionPreset("blend_film_burn", "雙鏡暖橘燒片", "雙鏡融合"),
        TransitionPreset("blend_prism_split", "雙鏡稜鏡折射", "雙鏡融合"),
        TransitionPreset("blend_curtain", "雙鏡電影雙開", "雙鏡融合"),
        TransitionPreset("blend_radial", "雙鏡旋轉光圈", "雙鏡融合"),
        // 電影基礎 (8)
        TransitionPreset("hard_cut", "硬切（無轉場）", "電影基礎"),
        TransitionPreset("fade_black", "淡入黑場", "電影基礎"),
        TransitionPreset("fade_white", "淡入白場", "電影基礎"),
        TransitionPreset("dip_warm", "暖灰疊化", "電影基礎"),
        TransitionPreset("dissolve", "顆粒溶解", "電影基礎"),
        TransitionPreset("dip_teal", "青藍暗場過渡", "電影基礎"),
        TransitionPreset("cinema_flash", "電影快門閃白", "電影基礎"),
        TransitionPreset("soft_vignette_fade", "柔暗角收合", "電影基礎"),
        // 動感運鏡 (12)
        TransitionPreset("whip_pan_left", "左甩鏡", "動感運鏡"),
        TransitionPreset("whip_pan_right", "右甩鏡", "動感運鏡"),
        TransitionPreset("smooth_up", "柔滑上推", "動感運鏡"),
        TransitionPreset("smooth_down", "柔滑下推", "動感運鏡"),
        TransitionPreset("slide_left", "左滑切換", "動感運鏡"),
        TransitionPreset("slide_right", "右滑切換", "動感運鏡"),
        TransitionPreset("slide_up", "上推過渡", "動感運鏡"),
        TransitionPreset("slide_down", "下推過渡", "動感運鏡"),
        TransitionPreset("zoom_in", "推近縮放", "動感運鏡"),
        TransitionPreset("zoom_out", "拉遠縮放", "動感運鏡"),
        TransitionPreset("squeeze_h", "水平擠壓", "動感運鏡"),
        TransitionPreset("spin_zoom", "旋渦推鏡", "動感運鏡"),
        // 幾何遮罩 (10)
        TransitionPreset("smooth_rotate", "左上斜切", "幾何遮罩"),
        TransitionPreset("diag_tr", "右上斜切", "幾何遮罩"),
        TransitionPreset("wipe_left", "向左擦拭", "幾何遮罩"),
        TransitionPreset("wipe_right", "向右擦拭", "幾何遮罩"),
        TransitionPreset("wipe_up", "向上拉簾", "幾何遮罩"),
        TransitionPreset("wipe_down", "向下拉簾", "幾何遮罩"),
        TransitionPreset("circle_open", "圓形展開", "幾何遮罩"),
        TransitionPreset("circle_close", "圓形收合", "幾何遮罩"),
        TransitionPreset("rect_crop", "矩形收展", "幾何遮罩"),
        TransitionPreset("diamond_open", "菱形綻放", "幾何遮罩"),
        // 風格光效 (8)
        TransitionPreset("horz_open", "電影雙開門", "風格光效"),
        TransitionPreset("radial_scan", "徑向掃描", "風格光效"),
        TransitionPreset("smooth_blur", "柔和模糊", "風格光效"),
        TransitionPreset("pixelize", "復古像素", "風格光效"),
        TransitionPreset("glitch_rgb", "故障色散閃切", "風格光效"),
        TransitionPreset("film_flash", "底片過曝閃光", "風格光效"),
        TransitionPreset("halftone_fade", "柔光微粒淡入", "風格光效"),
        TransitionPreset("kaleidoscope", "萬花筒光影", "風格光效")
    )

    val TEXT_TRANSITIONS: List<Pair<String, String>> = listOf(
        "fade" to "✨ 柔光淡入淡出",
        "slide_up" to "⬆️ 下方電影滑入",
        "slide_left" to "⬅️ 右側俐落切入",
        "zoom_in" to "🔍 微縮放彈入",
        "typewriter" to "⌨️ 打字機逐字浮現",
        "none" to "⏹️ 無動畫（常駐）"
    )

    val SOLID_CARD_PRESETS: List<SolidCardPreset> = listOf(
        SolidCardPreset("pure_black", "🎬 電影純黑幕", ClipKind.SOLID_COLOR, 0xFF06070A, 0xFF06070A, 0xFFFFFFFF),
        SolidCardPreset("cream_white", "🤍 奶油文青白", ClipKind.SOLID_COLOR, 0xFFF6F1E7, 0xFFF6F1E7, 0xFF1E222B),
        SolidCardPreset("midnight_blue", "🌌 深夜電影藍", ClipKind.GRADIENT, 0xFF0B132B, 0xFF1C2541, 0xFFFFFFFF),
        SolidCardPreset("sunset_gold", "🌇 日落暖金漸層", ClipKind.GRADIENT, 0xFF2B1B17, 0xFF8C4A27, 0xFFFFF5E1),
        SolidCardPreset("kyoto_moss", "🍵 京都茶綠漸層", ClipKind.GRADIENT, 0xFF132A13, 0xFF31572C, 0xFFF3F6F1),
        SolidCardPreset("morandi_gray", "🌫️ 莫蘭迪暖灰", ClipKind.GRADIENT, 0xFF2B2D42, 0xFF5C6274, 0xFFFFFFFF),
        SolidCardPreset("sakura_mist", "🌸 櫻花霧粉漸層", ClipKind.GRADIENT, 0xFF3D2636, 0xFF8E5572, 0xFFFFF5F8),
        SolidCardPreset("aurora_teal", "🌊 極光青藍漸層", ClipKind.GRADIENT, 0xFF082032, 0xFF1B4965, 0xFFE0F7FA)
    )

    fun lutById(id: String): LutPreset = LUTS.firstOrNull { it.id == id } ?: LUTS.first()
    fun transitionById(id: String): TransitionPreset = TRANSITIONS.firstOrNull { it.id == id } ?: TRANSITIONS.first()
}
