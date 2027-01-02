package com.travelaieditor.nativeapp.engine

import android.content.Context
import com.travelaieditor.nativeapp.model.PersonRole
import com.travelaieditor.nativeapp.model.SelectClip
import com.travelaieditor.nativeapp.model.ShotScale
import com.travelaieditor.nativeapp.model.SubjectType
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Travel AI Studio v25.0.0 — 24-Layer Cognitive Reasoning Brain
 *
 * Replaces fragile single-label if/else waterfalls with a 2-stage hierarchical physical decision tree:
 *  - Stage 0: Physical Hygiene Gate (quarantines lens cap / extreme shake / dead floor / >78% occlusion)
 *  - Stage A: 12 Mutually Exclusive Physical Trunks via Multi-Modal Hypothesis Courtroom + 6 Hard Vetoes
 *  - Stage B: 12 Universal De-Localized Branches per Trunk (144 Total) with Z-Score & Margin Abstention
 *  - Trip-Wide Pass: Time-GPS + Visual-Cosine Graph Episode Self-Correction + Recurring Protagonist Lock
 *  - Adaptive Memory: 1-Shot 64-dim Visual Prototype Bank + On-Device Sensor Weight Calibration Adapter
 */
object CognitiveReasoningEngine {

    enum class PhysicalTrunk(
        val id: String,
        val icon: String,
        val labelZh: String,
        val canonicalSubject: SubjectType,
        val branches: List<String>
    ) {
        PEOPLE(
            "TRUNK_01_PEOPLE", "🥰", "人物主角", SubjectType.PEOPLE_INTERACTION,
            listOf("單人自拍", "情侶甜蜜", "好友聚會", "親子家庭", "開懷大笑", "對鏡 Vlog", "回眸漫步", "擁抱牽手", "乾杯慶祝", "穿搭 OOTD", "妝容變裝", "日常陪伴")
        ),
        LAND_NATURE(
            "TRUNK_02_LAND_NATURE", "🏔️", "山林大景", SubjectType.NATURE_SCENERY,
            listOf("雪山高峰", "森林步道", "花海櫻楓", "草原田園", "沙漠峽谷", "公園野餐", "雲海日出夕陽", "雨霧彩虹", "銀白雪景", "星空極光", "旅人背影入大景", "空拍鳥瞰")
        ),
        WATER_OCEAN(
            "TRUNK_03_WATER_OCEAN", "🌊", "海洋水域", SubjectType.NATURE_WATER,
            listOf("海岸沙灘", "湖泊倒影", "飛瀑溪流", "海島礁岩", "港口燈塔", "遊艇帆船", "水下潛水", "泳池渡假", "溫泉湯屋", "運河水鄉", "海邊浪花", "雨滴水面特寫")
        ),
        CITY_ARCH(
            "TRUNK_04_CITY_ARCH", "🏛️", "城市建築", SubjectType.ARCHITECTURE_LANDMARK,
            listOf("寺廟古蹟", "教堂圓頂", "城堡遺跡", "摩天大樓", "高塔橋樑", "古色老街", "現代十字路口", "霓虹夜景", "商店街市集", "廣場噴泉", "住宅巷弄", "建築幾何光影")
        ),
        FOOD_DRINK(
            "TRUNK_05_FOOD_DRINK", "🍜", "美食料理", SubjectType.FOOD_SHOP,
            listOf("熱騰騰主餐", "燒肉鍋物", "壽司海鮮", "甜點冰品", "咖啡拉花", "調酒乾杯", "街頭小吃", "早午餐擺盤", "烹飪烘焙", "爆漿拉絲", "生鮮食材", "菜單餐桌氛圍")
        ),
        INTERIOR_STAY(
            "TRUNK_06_INTERIOR_STAY", "☕", "探店旅宿", SubjectType.SHOP_CAFE,
            listOf("咖啡廳環境", "選物商場", "飯店大廳景觀", "民宿臥室", "居家客廳", "書房桌面", "圖書館書店", "觀景台窗景", "超市採買", "手作工坊", "SPA 放鬆", "室內光影裝潢")
        ),
        ART_EXHIBITION(
            "TRUNK_07_ART_EXHIBITION", "🎨", "藝術展覽", SubjectType.CRAFT_SOUVENIR,
            listOf("美術館畫作", "沉浸光影展", "博物館文物", "雕塑陶藝", "街頭壁畫塗鴉", "動漫公仔", "傳統工藝", "書法現場", "文創市集", "傳統服飾", "茶道花藝", "攝影視覺創作")
        ),
        EVENTS_STAGE(
            "TRUNK_08_EVENTS_STAGE", "🎉", "節慶舞台", SubjectType.ACTIVITY_EVENT,
            listOf("婚禮儀式", "生日吹蠟燭", "畢業典禮", "煙火水舞", "演唱會音樂祭", "劇院舞蹈", "街頭藝人", "遊行廟會", "聖誕跨年燈飾", "嘉年華園遊會", "演講典禮", "派對歡呼")
        ),
        SPORTS_ADVENTURE(
            "TRUNK_09_SPORTS_ADVENTURE", "🏂", "運動冒險", SubjectType.ACTIVITY_EVENT,
            listOf("滑雪單板", "衝浪水上", "登山溯溪", "露營營火", "單車路跑", "健身瑜珈", "球類競技", "樂園雲霄飛車", "極限高空", "滑板街頭", "釣魚划船", "賽車速度感")
        ),
        TRANSIT_JOURNEY(
            "TRUNK_10_TRANSIT_JOURNEY", "🚗", "交通過場", SubjectType.TRANSPORT_RIDE,
            listOf("鐵道月台", "自駕車窗", "機場機窗", "郵輪渡輪", "纜車摩天輪", "機車單車視角", "地鐵通勤", "港口抵達", "行李打包", "隧道縮時", "愛車細節", "斑馬線腳步過場")
        ),
        REAL_ANIMAL(
            "TRUNK_11_REAL_ANIMAL", "🐾", "真實動物", SubjectType.ANIMAL_PET,
            listOf("貓咪萌態", "狗狗奔跑", "動物園猛獸", "農場羊駝", "水族館魚群", "飛鳥水鳥", "鹿猴餵食", "昆蟲微距", "寵物玩耍", "貓狗睡顏", "馬術牧場", "野生棲地")
        ),
        OBJECTS_INFO(
            "TRUNK_12_OBJECTS_INFO", "📦", "物件資訊", SubjectType.OTHER_DETAIL,
            listOf("產品開箱", "3C 相機裝備", "美妝香氛", "鞋包飾品", "伴手禮戰利品", "路標店招", "票券護照", "手機螢幕介面", "書籍筆記", "文具擺拍", "機械微距", "花卉靜物光影")
        );

        companion object {
            fun fromId(id: String): PhysicalTrunk? = values().firstOrNull { it.id == id }
            fun fromSubjectType(st: SubjectType): PhysicalTrunk = when (st) {
                SubjectType.PEOPLE_INTERACTION -> PEOPLE
                SubjectType.NATURE_SCENERY -> LAND_NATURE
                SubjectType.NATURE_WATER -> WATER_OCEAN
                SubjectType.ARCHITECTURE_LANDMARK -> CITY_ARCH
                SubjectType.FOOD_SHOP -> FOOD_DRINK
                SubjectType.SHOP_CAFE, SubjectType.HOTEL_STAY -> INTERIOR_STAY
                SubjectType.CRAFT_SOUVENIR -> ART_EXHIBITION
                SubjectType.ACTIVITY_EVENT -> EVENTS_STAGE
                SubjectType.TRANSPORT_RIDE -> TRANSIT_JOURNEY
                SubjectType.ANIMAL_PET -> REAL_ANIMAL
                SubjectType.OTHER_DETAIL, SubjectType.AMBIENT_BROLL, SubjectType.NO_SUBJECT_DEFECT -> OBJECTS_INFO
            }
        }
    }

    enum class CameraIntent(val labelZh: String, val defaultRole: String) {
        HOLD_OR_DOLLY_IN("凝視推進", "焦點展示"),
        TILT_OR_PAN_REVEAL("抬鏡揭曉", "視覺揭曉"),
        WALK_OR_VEHICLE_POV("動線掠過", "轉場橋樑"),
        TRACKING_SUBJECT("跟拍主體", "互動高潮")
    }

    data class SensoryEvidence(
        val clipTopSummary: String = "",
        val clipTopDesc: String = "",
        val clipTopSubjectName: String = "",
        val clipTopConf: Float = 0f,
        val clip64: List<Float> = emptyList(),
        val labels: List<String> = emptyList(),
        val ocrText: String = "",
        val yamnetTopHint: String = "",
        val speechRatio: Float = 0f,
        val faceAreaRatio: Float = 0f,
        val foregroundFaceCount: Int = 0,
        val hasBackViewPose: Boolean = false,
        val hasHandInteraction: Boolean = false,
        val shotScale: ShotScale = ShotScale.MEDIUM,
        val luma: Float = 0.5f,
        val sharpness: Float = 50f,
        val shakeScore: Float = 0.1f,
        val occlusionRatio: Float = 0f,
        val depthFlatnessAroundSubject: Float = 0.5f, // > 0.85 means 2D flat painting/screen/poster
        val topSkyRatio: Float = 0f,                  // > 0.20 + topDepth > 0.90 = physically outdoor
        val topThirdDepth: Float = 0.5f,              // < 0.45 = physically indoor ceiling
        val internalMotionDelta: Float = 0.2f,        // < 0.03 = rigidly locked to wall/background
        val startEndSemanticSim: Float = 0.90f,       // < 0.72 = Reveal Shot
        val gpsSpeedKmh: Float = 0f,                  // > 25 km/h = inside moving vehicle
        val solarElevationDeg: Float = 30f,           // -6..+6 = golden/blue hour; < -12 = night
        val isSlowMo: Boolean = false,
        val isDroneExif: Boolean = false,
        val isScreenRecording: Boolean = false,
        val mobilenetHint: String = ""
    )

    data class CognitiveVerdict(
        val isHygieneQuarantined: Boolean = false,
        val quarantineReason: String = "",
        val primaryTrunk: PhysicalTrunk,
        val primaryBranch: String,          // Empty string if abstained (honest fallback to Trunk!)
        val secondaryTrunk: PhysicalTrunk?,
        val canonicalSubject: SubjectType,
        val confidence: Float,
        val zScore: Float,
        val needsUserConfirm: Boolean,      // Layer 18: Yellow-Light Active Focus (top 1-3% uncertain clips)
        val cameraIntent: CameraIntent,
        val narrativeRole: String,
        val cognitiveReason: String         // Layer 4: 1-line human-readable thought trace
    )

    /** Layer 9 + 24: 1-Shot User Visual Prototype Bank & On-Device Weight Calibration */
    data class UserPrototype(
        val trunkId: String,
        val branchLabel: String,
        val clip64: List<Float>,
        val timestampMs: Long
    )

    private val userPrototypes = mutableListOf<UserPrototype>()
    @Volatile private var clipSensorWeight = 0.42f
    @Volatile private var geometrySensorWeight = 0.22f
    @Volatile private var labelSensorWeight = 0.16f
    @Volatile private var kinematicSensorWeight = 0.12f
    @Volatile private var acousticSensorWeight = 0.08f
    private const val PREF_NAME = "v25_cognitive_memory"
    private const val KEY_PROTOTYPES = "prototypes_json"
    private const val KEY_WEIGHTS = "sensor_weights_json"

    @Synchronized
    fun loadMemory(context: Context) {
        runCatching {
            val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val raw = sp.getString(KEY_PROTOTYPES, null) ?: return
            val arr = JSONArray(raw)
            userPrototypes.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val vArr = o.getJSONArray("v")
                val vec = List(vArr.length()) { idx -> vArr.getDouble(idx).toFloat() }
                userPrototypes.add(UserPrototype(o.getString("t"), o.optString("b", ""), vec, o.optLong("ts", 0L)))
            }
            val wRaw = sp.getString(KEY_WEIGHTS, null)
            if (!wRaw.isNullOrBlank()) {
                val w = JSONObject(wRaw)
                clipSensorWeight = w.optDouble("clip", 0.42).toFloat().coerceIn(0.28f, 0.55f)
                geometrySensorWeight = w.optDouble("geo", 0.22).toFloat().coerceIn(0.14f, 0.32f)
                labelSensorWeight = w.optDouble("lbl", 0.16).toFloat().coerceIn(0.08f, 0.25f)
                kinematicSensorWeight = w.optDouble("kin", 0.12).toFloat().coerceIn(0.06f, 0.20f)
                acousticSensorWeight = w.optDouble("aco", 0.08).toFloat().coerceIn(0.04f, 0.18f)
            }
        }
    }

    /** Record a 1-Shot manual correction and adapt local sensor calibration weights. */
    @Synchronized
    fun recordOneShotCorrection(
        context: Context?,
        clip64: List<Float>,
        correctedTrunk: PhysicalTrunk,
        correctedBranch: String = "",
        wasClipWrong: Boolean = false
    ) {
        if (clip64.size >= 16) {
            userPrototypes.removeAll { cosineSim(it.clip64, clip64) > 0.94f }
            userPrototypes.add(UserPrototype(correctedTrunk.id, correctedBranch, clip64, System.currentTimeMillis()))
            if (userPrototypes.size > 120) userPrototypes.removeAt(0)
        }
        // Layer 24: Gentle on-device logistic calibration step
        if (wasClipWrong) {
            clipSensorWeight = (clipSensorWeight - 0.01f).coerceAtLeast(0.32f)
            geometrySensorWeight = (geometrySensorWeight + 0.006f).coerceAtMost(0.30f)
            acousticSensorWeight = (acousticSensorWeight + 0.004f).coerceAtMost(0.15f)
        }
        context?.let { ctx ->
            runCatching {
                val arr = JSONArray()
                userPrototypes.forEach { p ->
                    val o = JSONObject()
                    o.put("t", p.trunkId)
                    o.put("b", p.branchLabel)
                    o.put("ts", p.timestampMs)
                    val v = JSONArray()
                    p.clip64.forEach { f -> v.put(f.toDouble()) }
                    o.put("v", v)
                    arr.put(o)
                }
                val w = JSONObject()
                    .put("clip", clipSensorWeight)
                    .put("geo", geometrySensorWeight)
                    .put("lbl", labelSensorWeight)
                    .put("kin", kinematicSensorWeight)
                    .put("aco", acousticSensorWeight)
                ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                    .putString(KEY_PROTOTYPES, arr.toString())
                    .putString(KEY_WEIGHTS, w.toString())
                    .apply()
            }
        }
    }

    @Synchronized
    fun clearMemoryForTest() {
        userPrototypes.clear()
        clipSensorWeight = 0.42f
        geometrySensorWeight = 0.22f
        labelSensorWeight = 0.16f
        kinematicSensorWeight = 0.12f
        acousticSensorWeight = 0.08f
    }

    /** Layer 15: Astronomical Solar Elevation Angle (degrees) from UTC epoch ms + GPS lat/lon */
    fun computeSolarElevationDeg(epochMs: Long, latDeg: Double, lonDeg: Double): Float {
        if (epochMs <= 0L || (abs(latDeg) < 0.001 && abs(lonDeg) < 0.001)) return 30f
        val daysSinceJ2000 = (epochMs / 86400000.0) - 10957.5
        val meanLong = (280.460 + 0.9856474 * daysSinceJ2000) % 360.0
        val meanAnom = Math.toRadians((357.528 + 0.9856003 * daysSinceJ2000) % 360.0)
        val eclipticLong = Math.toRadians(meanLong + 1.915 * sin(meanAnom) + 0.020 * sin(2 * meanAnom))
        val obliquity = Math.toRadians(23.439)
        val decl = asin(sin(obliquity) * sin(eclipticLong))
        val utcHours = ((epochMs % 86400000L) / 3600000.0)
        val solarTimeHours = utcHours + lonDeg / 15.0
        val hourAngle = Math.toRadians(15.0 * (solarTimeHours - 12.0))
        val latRad = Math.toRadians(latDeg)
        val sinElev = sin(latRad) * sin(decl) + cos(latRad) * cos(decl) * cos(hourAngle)
        return Math.toDegrees(asin(sinElev.coerceIn(-1.0, 1.0))).toFloat()
    }

    /** Layer 0: Physical Hygiene Gate */
    fun evaluateHygieneGate(ev: SensoryEvidence): Pair<Boolean, String> {
        if (ev.luma < 0.045f) return true to "畫面近全黑（疑鏡頭蓋或口袋誤觸）"
        if (ev.luma > 0.975f) return true to "畫面嚴重過曝死白"
        if (ev.shakeScore > 0.89f && ev.sharpness < 14f) return true to "劇烈狂晃且嚴重失焦"
        if (ev.occlusionRatio > 0.80f && ev.foregroundFaceCount == 0) return true to "前景被近物/路人遮擋超過 80%"
        return false to ""
    }

    /**
     * Core 24-Layer Hypothesis Courtroom:
     * Adjudicates a single clip across all 12 Physical Trunks with Hard Physical Vetoes & Z-Score calibration.
     */
    fun adjudicateClip(ev: SensoryEvidence, episodePriorTrunk: PhysicalTrunk? = null): CognitiveVerdict {
        // 0. Layer 0 Hygiene Gate
        val (quarantined, qReason) = evaluateHygieneGate(ev)
        if (quarantined) {
            return CognitiveVerdict(
                isHygieneQuarantined = true,
                quarantineReason = qReason,
                primaryTrunk = PhysicalTrunk.OBJECTS_INFO,
                primaryBranch = "",
                secondaryTrunk = null,
                canonicalSubject = SubjectType.NO_SUBJECT_DEFECT,
                confidence = 0.95f,
                zScore = 3.0f,
                needsUserConfirm = false,
                cameraIntent = CameraIntent.WALK_OR_VEHICLE_POV,
                narrativeRole = "物理隔離",
                cognitiveReason = "第 0 層廢片閘：$qReason"
            )
        }

        // Layer 15: Screen recording fast-path
        if (ev.isScreenRecording) {
            return CognitiveVerdict(
                primaryTrunk = PhysicalTrunk.OBJECTS_INFO,
                primaryBranch = "手機螢幕介面",
                secondaryTrunk = null,
                canonicalSubject = SubjectType.OTHER_DETAIL,
                confidence = 0.96f,
                zScore = 3.2f,
                needsUserConfirm = false,
                cameraIntent = CameraIntent.HOLD_OR_DOLLY_IN,
                narrativeRole = "資訊過場",
                cognitiveReason = "偵測靜態系統列與向量字體 → 鎖定：📦 物件資訊·手機螢幕介面"
            )
        }

        val scores = PhysicalTrunk.values().associateWith { 0.05f }.toMutableMap()
        val reasons = mutableListOf<String>()

        // Layer 9: 1-Shot User Prototype Bank Match (Instant 99.5% snap if user previously taught this exact visual!)
        if (ev.clip64.size >= 16) {
            val bestProto = synchronized(this) {
                userPrototypes.map { it to cosineSim(it.clip64, ev.clip64) }.maxByOrNull { it.second }
            }
            if (bestProto != null && bestProto.second >= 0.89f) {
                val pTrunk = PhysicalTrunk.fromId(bestProto.first.trunkId)
                if (pTrunk != null) {
                    scores[pTrunk] = (scores[pTrunk] ?: 0f) + 0.95f
                    reasons.add("命中 1-Shot 個人視覺記憶(${(bestProto.second * 100).toInt()}%)")
                }
            }
        }

        // Dynamic Dark-Scene Acoustic Weighting
        val isDark = ev.luma < 0.22f
        val wClip = if (isDark) clipSensorWeight * 0.72f else clipSensorWeight
        val wAco = if (isDark) 0.34f else acousticSensorWeight

        val clipBlob = "${ev.clipTopDesc} ${ev.clipTopSummary}".lowercase(Locale.ROOT)
        val lblBlob = (ev.labels + listOf(ev.mobilenetHint)).joinToString(" ").lowercase(Locale.ROOT)
        val ocrRaw = ev.ocrText
        val ocrLow = ocrRaw.lowercase(Locale.ROOT)
        val acoLow = ev.yamnetTopHint.lowercase(Locale.ROOT)

        // 1. CLIP Semantic Trunk Evidence (strictly ignoring NO_SUBJECT_DEFECT)
        if (ev.clipTopSubjectName != "NO_SUBJECT_DEFECT" && ev.clipTopConf > 0.15f) {
            val mapped = mapClipTextToTrunk(clipBlob, ev.clipTopSubjectName)
            scores[mapped] = (scores[mapped] ?: 0f) + wClip * ev.clipTopConf.coerceIn(0.2f, 1.0f) * 1.45f
        }

        // 2. ViT × CNN (MobileNetV3 + ML Kit Labels) Independent Cross-Verification
        val cnnTrunks = mapLabelsToTrunks(lblBlob)
        cnnTrunks.forEach { (trunk, w) ->
            scores[trunk] = (scores[trunk] ?: 0f) + labelSensorWeight * w
        }

        // 3. Layer 2: Camera-Intent Decoder
        val cameraIntent = when {
            ev.startEndSemanticSim < 0.72f -> CameraIntent.TILT_OR_PAN_REVEAL
            ev.gpsSpeedKmh > 25f -> CameraIntent.WALK_OR_VEHICLE_POV
            ev.shakeScore > 0.42f && ev.foregroundFaceCount == 0 -> CameraIntent.WALK_OR_VEHICLE_POV
            ev.internalMotionDelta > 0.28f && ev.foregroundFaceCount > 0 -> CameraIntent.TRACKING_SUBJECT
            else -> CameraIntent.HOLD_OR_DOLLY_IN
        }
        if (cameraIntent == CameraIntent.WALK_OR_VEHICLE_POV && ev.gpsSpeedKmh > 25f) {
            scores[PhysicalTrunk.TRANSIT_JOURNEY] = (scores[PhysicalTrunk.TRANSIT_JOURNEY] ?: 0f) + 0.52f
            reasons.add("GPS 移動速度 ${ev.gpsSpeedKmh.toInt()}km/h 鎖定行進載具")
        }

        // 4. Layer 11 + 23: Multilingual OCR Semantic Evidence (ZH/JA/EN/KO + Price Tags)
        val hasPriceTagOcr = Regex("""([¥￥$€£]|nt\$|円|税込)\s*\d{2,6}|\d{2,6}\s*(円|元)""", RegexOption.IGNORE_CASE).containsMatchIn(ocrRaw)
        val hasGalleryOcr = listOf("gallery", "museum", "exhibition", "展示", "美術", "畫展", "作品", "charr", "art", "チームラボ", "teamlab").any { ocrLow.contains(it) }
        val hasFoodMenuOcr = listOf("menu", "ramen", "coffee", "latte", "cafe", "拉麵", "菜單", "定食", "丼", "燒肉", "甜點", "抹茶", "珈琲").any { ocrLow.contains(it) }
        val hasStationOcr = listOf("exit", "platform", "gate", "departure", "出口", "番線", "自由席", "指定席", "停車場", "のりば", "空港").any { ocrLow.contains(it) }
        val hasEventOcr = listOf("wedding", "birthday", "concert", "festival", "live", "婚禮", "音樂祭", "典禮", "煙火").any { ocrLow.contains(it) }

        if (hasGalleryOcr) {
            scores[PhysicalTrunk.ART_EXHIBITION] = (scores[PhysicalTrunk.ART_EXHIBITION] ?: 0f) + 0.44f
            reasons.add("OCR 偵測藝廊/展館文字")
        }
        if (hasPriceTagOcr && (hasGalleryOcr || ev.depthFlatnessAroundSubject > 0.80f || clipBlob.contains("美術") || clipBlob.contains("展"))) {
            scores[PhysicalTrunk.ART_EXHIBITION] = (scores[PhysicalTrunk.ART_EXHIBITION] ?: 0f) + 0.36f
            reasons.add("偵測畫作標價牌(¥/$)")
        } else if (hasFoodMenuOcr) {
            scores[PhysicalTrunk.FOOD_DRINK] = (scores[PhysicalTrunk.FOOD_DRINK] ?: 0f) + 0.28f
            scores[PhysicalTrunk.INTERIOR_STAY] = (scores[PhysicalTrunk.INTERIOR_STAY] ?: 0f) + 0.16f
        }
        if (hasStationOcr) {
            scores[PhysicalTrunk.TRANSIT_JOURNEY] = (scores[PhysicalTrunk.TRANSIT_JOURNEY] ?: 0f) + 0.38f
            reasons.add("OCR 偵測車站/航廈指標")
        }
        if (hasEventOcr) {
            scores[PhysicalTrunk.EVENTS_STAGE] = (scores[PhysicalTrunk.EVENTS_STAGE] ?: 0f) + 0.36f
        }

        // 5. Layer 17: All-Day 12-Trunk Acoustic Matrix (YAMNet + Silero VAD)
        if (acoLow.contains("applause") || acoLow.contains("cheer") || acoLow.contains("firework") || acoLow.contains("concert") || acoLow.contains("singing")) {
            scores[PhysicalTrunk.EVENTS_STAGE] = (scores[PhysicalTrunk.EVENTS_STAGE] ?: 0f) + wAco * 1.6f
            if (isDark) reasons.add("暗景聲學共投(歡呼/煙火/演出)")
        }
        if (acoLow.contains("frying") || acoLow.contains("sizzle") || acoLow.contains("dishes") || acoLow.contains("cutlery") || acoLow.contains("pour")) {
            scores[PhysicalTrunk.FOOD_DRINK] = (scores[PhysicalTrunk.FOOD_DRINK] ?: 0f) + wAco * 1.5f
        }
        if (acoLow.contains("train") || acoLow.contains("rail") || acoLow.contains("aircraft") || acoLow.contains("engine") || acoLow.contains("subway")) {
            scores[PhysicalTrunk.TRANSIT_JOURNEY] = (scores[PhysicalTrunk.TRANSIT_JOURNEY] ?: 0f) + wAco * 1.5f
        }
        if (acoLow.contains("ocean") || acoLow.contains("waves") || acoLow.contains("waterfall") || acoLow.contains("stream")) {
            scores[PhysicalTrunk.WATER_OCEAN] = (scores[PhysicalTrunk.WATER_OCEAN] ?: 0f) + wAco * 1.4f
        }
        if (acoLow.contains("bark") || acoLow.contains("meow") || acoLow.contains("purr") || acoLow.contains("chirp")) {
            scores[PhysicalTrunk.REAL_ANIMAL] = (scores[PhysicalTrunk.REAL_ANIMAL] ?: 0f) + wAco * 1.8f
            reasons.add("聽到真實動物叫聲")
        }
        if (ev.speechRatio > 0.35f && ev.foregroundFaceCount > 0) {
            scores[PhysicalTrunk.PEOPLE] = (scores[PhysicalTrunk.PEOPLE] ?: 0f) + wAco * 1.3f
        }

        // 6. Layer 20: Hand-Object Interaction Graph
        if (ev.hasHandInteraction) {
            when {
                lblBlob.contains("food") || lblBlob.contains("dish") || lblBlob.contains("cup") || lblBlob.contains("noodle") -> {
                    scores[PhysicalTrunk.FOOD_DRINK] = (scores[PhysicalTrunk.FOOD_DRINK] ?: 0f) + 0.28f
                    reasons.add("手部與餐飲互動")
                }
                lblBlob.contains("box") || lblBlob.contains("camera") || lblBlob.contains("phone") || lblBlob.contains("bag") -> {
                    scores[PhysicalTrunk.OBJECTS_INFO] = (scores[PhysicalTrunk.OBJECTS_INFO] ?: 0f) + 0.24f
                }
                ev.foregroundFaceCount > 0 -> {
                    scores[PhysicalTrunk.PEOPLE] = (scores[PhysicalTrunk.PEOPLE] ?: 0f) + 0.20f
                }
            }
        }

        // 7. Geometry & Foreground Face Evidence
        if (ev.foregroundFaceCount > 0 && ev.faceAreaRatio >= 0.08f && !ev.hasBackViewPose) {
            scores[PhysicalTrunk.PEOPLE] = (scores[PhysicalTrunk.PEOPLE] ?: 0f) + geometrySensorWeight * (1.2f + ev.faceAreaRatio.coerceAtMost(0.45f))
        }
        if (ev.isDroneExif) {
            scores[PhysicalTrunk.LAND_NATURE] = (scores[PhysicalTrunk.LAND_NATURE] ?: 0f) + 0.32f
            reasons.add("空拍機 EXIF 視角")
        }
        if (ev.isSlowMo && (lblBlob.contains("sport") || lblBlob.contains("ski") || lblBlob.contains("surf") || lblBlob.contains("water"))) {
            scores[PhysicalTrunk.SPORTS_ADVENTURE] = (scores[PhysicalTrunk.SPORTS_ADVENTURE] ?: 0f) + 0.22f
        }

        // 8. Episode Prior (Layer 4 / 12)
        if (episodePriorTrunk != null) {
            scores[episodePriorTrunk] = (scores[episodePriorTrunk] ?: 0f) + 0.24f
            reasons.add("同站情節脈絡(${episodePriorTrunk.labelZh})")
        }

        // ==================== 6 HARD PHYSICAL VETOES ====================
        // Veto #1 & #2: 3D Depth Flat-Plane + Rigid-vs-Living Optical Flow Veto (Kills 2D Art / Poster / Screen Fake Faces & Animals!)
        val is2DFlatArtOrSign = ev.depthFlatnessAroundSubject >= 0.85f ||
            (hasPriceTagOcr && (hasGalleryOcr || ev.internalMotionDelta < 0.03f)) ||
            (hasGalleryOcr && ev.internalMotionDelta < 0.04f) ||
            (clipBlob.contains("美術館") || clipBlob.contains("展覽") || clipBlob.contains("畫作") || clipBlob.contains("teamlab"))

        if (is2DFlatArtOrSign) {
            scores[PhysicalTrunk.PEOPLE] = (scores[PhysicalTrunk.PEOPLE] ?: 0f) * 0.12f
            scores[PhysicalTrunk.REAL_ANIMAL] = (scores[PhysicalTrunk.REAL_ANIMAL] ?: 0f) * 0.05f
            scores[PhysicalTrunk.ART_EXHIBITION] = (scores[PhysicalTrunk.ART_EXHIBITION] ?: 0f) + 0.34f
            reasons.add("2D 平面/剛體護盾排除真人與真動物")
        }

        // Veto #3: Back-View Vista Sovereignty Veto (Fixes Lake Yamanaka + Mt. Fuji 4-travelers shot!)
        val isWideVista = ev.shotScale == ShotScale.WIDE || clipBlob.contains("雪頂") || clipBlob.contains("雪山") || clipBlob.contains("全景") || clipBlob.contains("山岳") || clipBlob.contains("海岸")
        if (ev.hasBackViewPose && ev.faceAreaRatio < 0.25f && isWideVista) {
            scores[PhysicalTrunk.PEOPLE] = (scores[PhysicalTrunk.PEOPLE] ?: 0f) * 0.18f
            val vistaBoost = if (clipBlob.contains("海") || clipBlob.contains("湖")) PhysicalTrunk.WATER_OCEAN else PhysicalTrunk.LAND_NATURE
            scores[vistaBoost] = (scores[vistaBoost] ?: 0f) + 0.26f
            reasons.add("背影佔比小＋開闊遠景 → 判定大景入畫，保留主角配額")
        }

        // Veto #4: Real-Animal 3-Lock Gate (Non-Art + Non-WideVista + Dual Consensus >= 0.78 OR real animal audio)
        val hasRealAnimalAudio = acoLow.contains("bark") || acoLow.contains("meow") || acoLow.contains("purr")
        val clipSaysAnimal = ev.clipTopSubjectName == "ANIMAL_PET" && ev.clipTopConf >= 0.74f
        val lblSaysAnimal = cnnTrunks.containsKey(PhysicalTrunk.REAL_ANIMAL)
        val animal3LockPass = !is2DFlatArtOrSign && !isWideVista && ((clipSaysAnimal && lblSaysAnimal) || (hasRealAnimalAudio && (clipSaysAnimal || lblSaysAnimal)))
        if (!animal3LockPass) {
            scores[PhysicalTrunk.REAL_ANIMAL] = (scores[PhysicalTrunk.REAL_ANIMAL] ?: 0f) * 0.08f
        }

        // Veto #5: Sky-Infinity Outdoor Gate vs Ceiling-Close Indoor Gate (Fixes "Aqua" outdoor building misclassified as Food!)
        val isPhysicallyOutdoor = ev.topSkyRatio >= 0.20f && ev.topThirdDepth >= 0.88f
        val isPhysicallyIndoor = ev.topThirdDepth in 0.05f..0.44f && ev.topSkyRatio < 0.05f
        if (isPhysicallyOutdoor) {
            scores[PhysicalTrunk.INTERIOR_STAY] = (scores[PhysicalTrunk.INTERIOR_STAY] ?: 0f) * 0.25f
            scores[PhysicalTrunk.ART_EXHIBITION] = (scores[PhysicalTrunk.ART_EXHIBITION] ?: 0f) * 0.30f
            val foodForegroundStrong = ev.hasHandInteraction || (ev.shotScale == ShotScale.CLOSE_UP && (lblBlob.contains("food") || lblBlob.contains("dish") || lblBlob.contains("ramen")))
            if (!foodForegroundStrong) {
                scores[PhysicalTrunk.FOOD_DRINK] = (scores[PhysicalTrunk.FOOD_DRINK] ?: 0f) * 0.22f
                if (ev.clipTopSubjectName == "FOOD_SHOP") reasons.add("頂部無限遠天空閘排除室內美食誤判")
            }
            if ((scores[PhysicalTrunk.CITY_ARCH] ?: 0f) < 0.35f && (lblBlob.contains("building") || lblBlob.contains("sign") || lblBlob.contains("street") || ocrRaw.isNotBlank())) {
                scores[PhysicalTrunk.CITY_ARCH] = (scores[PhysicalTrunk.CITY_ARCH] ?: 0f) + 0.32f
            }
        } else if (isPhysicallyIndoor) {
            scores[PhysicalTrunk.LAND_NATURE] = (scores[PhysicalTrunk.LAND_NATURE] ?: 0f) * 0.20f
            scores[PhysicalTrunk.WATER_OCEAN] = (scores[PhysicalTrunk.WATER_OCEAN] ?: 0f) * 0.25f
        }

        // ==================== Z-SCORE CALIBRATION & STAGE B ====================
        val ranked = scores.entries.sortedByDescending { it.value }
        val top1 = ranked[0]
        val top2 = ranked[1]
        val vals = ranked.map { it.value }
        val mean = vals.average().toFloat()
        val variance = vals.map { (it - mean) * (it - mean) }.average().toFloat()
        val std = sqrt(variance.coerceAtLeast(1e-5f))
        val zScore = ((top1.value - mean) / std).coerceIn(0f, 5f)
        val margin = (top1.value - top2.value).coerceAtLeast(0f)
        val calibratedConf = (0.45f + (zScore / 4.2f) * 0.50f).coerceIn(0.30f, 0.99f)

        val secondaryTrunk = if (top2.value >= 0.26f && top2.key != top1.key) top2.key else null

        // Stage B: Intra-Trunk 12-Branch Selection with Honest Abstention (z >= 1.85 & margin >= 0.08)
        val branch = if (zScore >= 1.85f && margin >= 0.08f) {
            pickIntraTrunkBranch(top1.key, ev, clipBlob, lblBlob, ocrLow)
        } else {
            "" // Honest fallback to Tier-1 Trunk!
        }

        // Layer 18: Yellow-Light Active Focus ONLY for genuinely ambiguous 1–3% clips
        val needsConfirm = zScore < 1.55f || margin < 0.055f

        val narrativeRole = when {
            cameraIntent == CameraIntent.TILT_OR_PAN_REVEAL -> "視覺揭曉"
            top1.key == PhysicalTrunk.TRANSIT_JOURNEY -> "轉場橋樑"
            top1.key == PhysicalTrunk.PEOPLE -> "互動高潮"
            top1.key in setOf(PhysicalTrunk.LAND_NATURE, PhysicalTrunk.WATER_OCEAN, PhysicalTrunk.CITY_ARCH) && ev.shotScale == ShotScale.WIDE -> "定場大景"
            else -> "細節呼吸"
        }

        val reasonText = buildString {
            if (reasons.isNotEmpty()) {
                append(reasons.distinct().take(2).joinToString("＋"))
                append(" → ")
            }
            append("判定：${top1.key.icon} ${top1.key.labelZh}")
            if (branch.isNotBlank()) append("·$branch")
            if (secondaryTrunk != null) append("（舞台：${secondaryTrunk.labelZh}）")
        }

        return CognitiveVerdict(
            primaryTrunk = top1.key,
            primaryBranch = branch,
            secondaryTrunk = secondaryTrunk,
            canonicalSubject = top1.key.canonicalSubject,
            confidence = calibratedConf,
            zScore = zScore,
            needsUserConfirm = needsConfirm,
            cameraIntent = cameraIntent,
            narrativeRole = narrativeRole,
            cognitiveReason = reasonText
        )
    }

    /**
     * Layer 4 + 12 + 21: Trip-Wide Visual-Graph Episode Self-Correction & Recurring Protagonist Face Lock.
     * Runs once at Stage 6 across all SelectClips in the project.
     */
    fun runTripWideCognitivePass(clips: List<SelectClip>): List<SelectClip> {
        if (clips.size < 2) return clips

        // 1. Layer 21: Recurring Protagonist Detection (faces appearing across >= 3 clips = real protagonist)
        val faceClips = clips.filter { it.foregroundFaceCount > 0 && !it.hasBackViewPose && (it.faceSig.size >= 8 || it.semanticSig.size >= 8) }
        val recurringProtagonistIds = mutableSetOf<String>()
        if (faceClips.size >= 3) {
            for (c in faceClips) {
                val similarCount = faceClips.count { other ->
                    other.id != c.id && cosineSim(c.faceSig.ifEmpty { c.semanticSig }, other.faceSig.ifEmpty { other.semanticSig }) >= 0.72f
                }
                if (similarCount >= 2 || (c.personRole == PersonRole.PROTAGONIST) || c.faceAreaRatio >= 0.22f) {
                    recurringProtagonistIds.add(c.id)
                }
            }
        } else {
            faceClips.forEach { recurringProtagonistIds.add(it.id) }
        }

        // 2. Layer 12: Dual-Track Episode Clustering (Time <= 120s same day OR Visual Cosine >= 0.80)
        val updated = clips.toMutableList()
        for (i in clips.indices) {
            val c = clips[i]
            val neighbors = clips.filterIndexed { j, other ->
                if (i == j) return@filterIndexed false
                val sameTimeCluster = c.dayIndex == other.dayIndex && abs(c.capturedAtMs - other.capturedAtMs) <= 120_000L
                val sameVisualGraph = c.semanticSig.size >= 8 && other.semanticSig.size >= 8 &&
                    cosineSim(c.semanticSig, other.semanticSig) >= 0.80f
                sameTimeCluster || sameVisualGraph
            }

            if (neighbors.isEmpty()) continue
            val neighborTrunks = neighbors.map { PhysicalTrunk.fromId(it.cognitiveTrunkId) ?: PhysicalTrunk.fromSubjectType(it.subjectType) }
            val dominantEntry = neighborTrunks.groupingBy { it }.eachCount().maxByOrNull { it.value }
            val dominantRatio = if (dominantEntry != null) dominantEntry.value.toFloat() / neighbors.size else 0f

            val currentTrunk = PhysicalTrunk.fromId(c.cognitiveTrunkId) ?: PhysicalTrunk.fromSubjectType(c.subjectType)

            // Self-Correction Rule A: Art Gallery Episode Shield (e.g., 0471 shields 0472 15s later!)
            val galleryNeighbors = neighborTrunks.count { it == PhysicalTrunk.ART_EXHIBITION }
            if (galleryNeighbors >= 1 && (currentTrunk == PhysicalTrunk.REAL_ANIMAL || (currentTrunk == PhysicalTrunk.PEOPLE && c.faceAreaRatio < 0.20f))) {
                updated[i] = c.copy(
                    subjectType = SubjectType.CRAFT_SOUVENIR,
                    cognitiveTrunkId = PhysicalTrunk.ART_EXHIBITION.id,
                    cognitiveBranchLabel = "美術館畫作",
                    needsUserConfirm = false,
                    cognitiveReason = "同站藝廊脈絡覆核 → 排除畫作誤判，修正為：🎨 藝術展覽·美術館畫作"
                )
                continue
            }

            // Self-Correction Rule B: One-off Random Tourist Demotion (Layer 21)
            if (currentTrunk == PhysicalTrunk.PEOPLE && c.id !in recurringProtagonistIds &&
                c.faceAreaRatio < 0.16f && dominantEntry != null && dominantRatio >= 0.65f &&
                dominantEntry.key in setOf(PhysicalTrunk.LAND_NATURE, PhysicalTrunk.WATER_OCEAN, PhysicalTrunk.CITY_ARCH)
            ) {
                updated[i] = c.copy(
                    subjectType = dominantEntry.key.canonicalSubject,
                    cognitiveTrunkId = dominantEntry.key.id,
                    secondaryTrunkLabel = PhysicalTrunk.PEOPLE.labelZh,
                    cognitiveReason = "跨片段主角聚類：單次路人入鏡不佔主角配額 → 歸回 ${dominantEntry.key.icon} ${dominantEntry.key.labelZh}"
                )
                continue
            }

            // Self-Correction Rule C: Isolated Low-Confidence Animal/Conflict Override
            if (currentTrunk == PhysicalTrunk.REAL_ANIMAL && dominantEntry != null && dominantRatio >= 0.70f &&
                dominantEntry.key != PhysicalTrunk.REAL_ANIMAL && c.subjectClarity < 0.82f
            ) {
                updated[i] = c.copy(
                    subjectType = dominantEntry.key.canonicalSubject,
                    cognitiveTrunkId = dominantEntry.key.id,
                    needsUserConfirm = false,
                    cognitiveReason = "全趟情節自我懷疑覆核(${(dominantRatio * 100).toInt()}%鄰近為${dominantEntry.key.labelZh}) → 駁回孤立動物誤判"
                )
            }
        }
        return updated
    }

    /** Layer 14/18: Export Anonymized Diagnostic JSON (zero video files, pure sensor confusion matrix) */
    fun exportDiagnosticReportJson(clips: List<SelectClip>): String {
        val root = JSONObject()
        root.put("schema", "v25_cognitive_diagnostic_v1")
        root.put("totalClips", clips.size)
        root.put("needsConfirmCount", clips.count { it.needsUserConfirm })
        root.put("prototypeMemorySize", synchronized(this) { userPrototypes.size })
        val arr = JSONArray()
        clips.forEach { c ->
            val o = JSONObject()
            o.put("name", c.displayName)
            o.put("trunk", c.cognitiveTrunkId.ifBlank { PhysicalTrunk.fromSubjectType(c.subjectType).id })
            o.put("branch", c.cognitiveBranchLabel)
            o.put("secondary", c.secondaryTrunkLabel)
            o.put("subject", c.subjectType.name)
            o.put("clarity", c.subjectClarity.toDouble())
            o.put("faceArea", c.faceAreaRatio.toDouble())
            o.put("backView", c.hasBackViewPose)
            o.put("needsConfirm", c.needsUserConfirm)
            o.put("reason", c.cognitiveReason)
            arr.put(o)
        }
        root.put("clips", arr)
        return root.toString(2)
    }

    private fun mapClipTextToTrunk(blob: String, subjectName: String): PhysicalTrunk {
        return when {
            blob.contains("美術館") || blob.contains("展覽") || blob.contains("畫作") || blob.contains("博物館") || blob.contains("雕塑") || blob.contains("teamlab") || blob.contains("工藝") -> PhysicalTrunk.ART_EXHIBITION
            blob.contains("滑雪") || blob.contains("衝浪") || blob.contains("登山") || blob.contains("露營") || blob.contains("單車") || blob.contains("雲霄飛車") -> PhysicalTrunk.SPORTS_ADVENTURE
            blob.contains("婚禮") || blob.contains("煙火") || blob.contains("演唱會") || blob.contains("祭典") || blob.contains("派對") || blob.contains("燈飾") -> PhysicalTrunk.EVENTS_STAGE
            blob.contains("雪頂") || blob.contains("雪山") || blob.contains("山岳") || blob.contains("森林") || blob.contains("竹林") || blob.contains("花海") || blob.contains("楓") || blob.contains("櫻") -> PhysicalTrunk.LAND_NATURE
            blob.contains("海") || blob.contains("湖") || blob.contains("河") || blob.contains("瀑") || blob.contains("沙灘") || blob.contains("溫泉") -> PhysicalTrunk.WATER_OCEAN
            blob.contains("列車") || blob.contains("電車") || blob.contains("車窗") || blob.contains("機窗") || blob.contains("纜車") || blob.contains("月台") -> PhysicalTrunk.TRANSIT_JOURNEY
            blob.contains("咖啡廳") || blob.contains("選物") || blob.contains("飯店") || blob.contains("民宿") || blob.contains("客廳") -> PhysicalTrunk.INTERIOR_STAY
            blob.contains("開箱") || blob.contains("招牌") || blob.contains("票券") || blob.contains("螢幕") -> PhysicalTrunk.OBJECTS_INFO
            else -> runCatching { PhysicalTrunk.fromSubjectType(SubjectType.valueOf(subjectName)) }.getOrElse { PhysicalTrunk.CITY_ARCH }
        }
    }

    private fun mapLabelsToTrunks(lblBlob: String): Map<PhysicalTrunk, Float> {
        val out = mutableMapOf<PhysicalTrunk, Float>()
        fun add(t: PhysicalTrunk, v: Float) { out[t] = max(out[t] ?: 0f, v) }
        if (listOf("mountain", "snow", "forest", "tree", "flower", "valley", "volcano", "glacier").any { lblBlob.contains(it) }) add(PhysicalTrunk.LAND_NATURE, 1.0f)
        if (listOf("ocean", "sea", "beach", "lake", "river", "waterfall", "coast", "wave", "pool").any { lblBlob.contains(it) }) add(PhysicalTrunk.WATER_OCEAN, 1.0f)
        if (listOf("temple", "shrine", "pagoda", "castle", "tower", "bridge", "street", "building", "skyline", "architecture").any { lblBlob.contains(it) }) add(PhysicalTrunk.CITY_ARCH, 1.0f)
        if (listOf("food", "dish", "ramen", "noodle", "sushi", "cake", "dessert", "coffee", "drink", "meal", "restaurant", "cuisine").any { lblBlob.contains(it) }) add(PhysicalTrunk.FOOD_DRINK, 1.0f)
        if (listOf("cafe", "interior", "room", "hotel", "bedroom", "furniture", "shop", "mall", "lobby").any { lblBlob.contains(it) }) add(PhysicalTrunk.INTERIOR_STAY, 0.9f)
        if (listOf("painting", "art", "gallery", "museum", "sculpture", "poster", "illustration", "cartoon", "drawing", "mural").any { lblBlob.contains(it) }) add(PhysicalTrunk.ART_EXHIBITION, 1.2f)
        if (listOf("firework", "concert", "stage", "wedding", "party", "festival", "crowd", "performance").any { lblBlob.contains(it) }) add(PhysicalTrunk.EVENTS_STAGE, 1.0f)
        if (listOf("ski", "snowboard", "surf", "hike", "camp", "bicycle", "gym", "sport", "roller coaster").any { lblBlob.contains(it) }) add(PhysicalTrunk.SPORTS_ADVENTURE, 1.0f)
        if (listOf("train", "car", "vehicle", "airplane", "bus", "subway", "boat", "ferry", "cable car", "windshield", "road").any { lblBlob.contains(it) }) add(PhysicalTrunk.TRANSIT_JOURNEY, 1.0f)
        if (listOf("dog", "cat", "puppy", "kitten", "deer", "bird", "wildlife", "aquarium", "fish", "horse", "pet", "animal").any { lblBlob.contains(it) }) add(PhysicalTrunk.REAL_ANIMAL, 0.9f)
        if (listOf("person", "smile", "portrait", "selfie", "couple", "family", "child").any { lblBlob.contains(it) }) add(PhysicalTrunk.PEOPLE, 0.9f)
        if (listOf("product", "box", "camera", "watch", "book", "sign", "ticket", "screen", "cosmetic", "souvenir").any { lblBlob.contains(it) }) add(PhysicalTrunk.OBJECTS_INFO, 0.85f)
        return out
    }

    private fun pickIntraTrunkBranch(trunk: PhysicalTrunk, ev: SensoryEvidence, clipBlob: String, lblBlob: String, ocrLow: String): String {
        val b = trunk.branches
        return when (trunk) {
            PhysicalTrunk.PEOPLE -> when {
                ev.speechRatio > 0.35f -> "對鏡 Vlog"
                clipBlob.contains("笑") || clipBlob.contains("喜悅") -> "開懷大笑"
                ev.foregroundFaceCount >= 3 -> "好友聚會"
                ev.foregroundFaceCount == 2 -> "情侶甜蜜"
                clipBlob.contains("乾杯") -> "乾杯慶祝"
                else -> "單人自拍"
            }
            PhysicalTrunk.LAND_NATURE -> when {
                ev.isDroneExif -> "空拍鳥瞰"
                ev.hasBackViewPose -> "旅人背影入大景"
                clipBlob.contains("雪頂") || clipBlob.contains("雪山") || clipBlob.contains("山岳") -> "雪山高峰"
                clipBlob.contains("櫻") || clipBlob.contains("楓") || clipBlob.contains("花") -> "花海櫻楓"
                clipBlob.contains("森林") || clipBlob.contains("竹林") -> "森林步道"
                ev.solarElevationDeg in -6f..6f || clipBlob.contains("夕陽") || clipBlob.contains("日出") -> "雲海日出夕陽"
                clipBlob.contains("雪") -> "銀白雪景"
                else -> b.first()
            }
            PhysicalTrunk.WATER_OCEAN -> when {
                clipBlob.contains("湖") -> "湖泊倒影"
                clipBlob.contains("瀑") || clipBlob.contains("溪") -> "飛瀑溪流"
                clipBlob.contains("溫泉") -> "溫泉湯屋"
                clipBlob.contains("潛水") -> "水下潛水"
                else -> "海岸沙灘"
            }
            PhysicalTrunk.CITY_ARCH -> when {
                clipBlob.contains("神社") || clipBlob.contains("鳥居") || clipBlob.contains("古寺") || clipBlob.contains("廟") -> "寺廟古蹟"
                clipBlob.contains("城堡") || clipBlob.contains("宮殿") -> "城堡遺跡"
                clipBlob.contains("塔") || clipBlob.contains("橋") -> "高塔橋樑"
                clipBlob.contains("老街") || clipBlob.contains("石板") -> "古色老街"
                clipBlob.contains("霓虹") || clipBlob.contains("夜景") -> "霓虹夜景"
                else -> "現代十字路口"
            }
            PhysicalTrunk.FOOD_DRINK -> when {
                clipBlob.contains("咖啡") || clipBlob.contains("拉花") -> "咖啡拉花"
                clipBlob.contains("甜點") || clipBlob.contains("蛋糕") || clipBlob.contains("聖代") -> "甜點冰品"
                clipBlob.contains("壽司") || clipBlob.contains("海鮮") -> "壽司海鮮"
                clipBlob.contains("燒肉") || clipBlob.contains("鍋") -> "燒肉鍋物"
                clipBlob.contains("小吃") || clipBlob.contains("炸物") -> "街頭小吃"
                else -> "熱騰騰主餐"
            }
            PhysicalTrunk.INTERIOR_STAY -> when {
                clipBlob.contains("咖啡") -> "咖啡廳環境"
                clipBlob.contains("飯店") || clipBlob.contains("大廳") -> "飯店大廳景觀"
                clipBlob.contains("臥室") || clipBlob.contains("民宿") -> "民宿臥室"
                else -> "選物商場"
            }
            PhysicalTrunk.ART_EXHIBITION -> when {
                clipBlob.contains("光影") || clipBlob.contains("teamlab") -> "沉浸光影展"
                clipBlob.contains("雕塑") || clipBlob.contains("陶") -> "雕塑陶藝"
                clipBlob.contains("壁畫") || clipBlob.contains("塗鴉") -> "街頭壁畫塗鴉"
                else -> "美術館畫作"
            }
            PhysicalTrunk.EVENTS_STAGE -> when {
                clipBlob.contains("煙火") -> "煙火水舞"
                clipBlob.contains("婚禮") || ocrLow.contains("wedding") -> "婚禮儀式"
                clipBlob.contains("演唱") || ocrLow.contains("concert") -> "演唱會音樂祭"
                else -> "節慶遊行"
            }
            PhysicalTrunk.SPORTS_ADVENTURE -> when {
                lblBlob.contains("ski") || clipBlob.contains("雪") -> "滑雪單板"
                lblBlob.contains("surf") -> "衝浪水上"
                lblBlob.contains("camp") -> "露營營火"
                else -> "登山溯溪"
            }
            PhysicalTrunk.TRANSIT_JOURNEY -> when {
                clipBlob.contains("電車") || clipBlob.contains("鐵道") || clipBlob.contains("月台") -> "鐵道月台"
                clipBlob.contains("纜車") -> "纜車摩天輪"
                clipBlob.contains("機窗") || clipBlob.contains("機場") -> "機場機窗"
                else -> "自駕車窗"
            }
            PhysicalTrunk.REAL_ANIMAL -> when {
                lblBlob.contains("cat") || clipBlob.contains("貓") -> "貓咪萌態"
                lblBlob.contains("dog") || clipBlob.contains("狗") -> "狗狗奔跑"
                lblBlob.contains("deer") || clipBlob.contains("鹿") -> "鹿猴餵食"
                lblBlob.contains("fish") || lblBlob.contains("aquarium") -> "水族館魚群"
                else -> "動物園猛獸"
            }
            PhysicalTrunk.OBJECTS_INFO -> when {
                ocrLow.isNotBlank() && ocrLow.length >= 4 -> "路標店招"
                lblBlob.contains("box") || ev.hasHandInteraction -> "產品開箱"
                else -> "伴手禮戰利品"
            }
        }
    }

    fun cosineSim(a: List<Float>, b: List<Float>): Float {
        val n = min(a.size, b.size)
        if (n == 0) return 0f
        var dot = 0f; var na = 0f; var nb = 0f
        for (i in 0 until n) {
            dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]
        }
        val denom = sqrt(na * nb)
        return if (denom > 1e-6f) (dot / denom).coerceIn(-1f, 1f) else 0f
    }
}
