package com.travelaieditor.nativeapp.engine

import com.travelaieditor.nativeapp.model.SubjectType
import java.util.Locale

/**
 * Travel AI Studio v6.0 — Global 5-Language Vision & OCR Taxonomy Catalog
 *
 * Designed specifically around Google ML Kit's 400-class on-device English label vocabulary
 * PLUS 5-language travel OCR keywords (Traditional Chinese, Japanese, Korean, English, Vietnamese).
 *
 * Each target uses a 3-tier precision rule:
 * 1. corePositive  (weight 1.00): high-confidence direct visual indicators
 * 2. supportContext (weight 0.58): secondary context clues (cannot override strong core subjects alone)
 * 3. negativeVeto  (penalty/veto): explicit cross-class false-positive blockers
 */
object VisionTaxonomyCatalog {

    data class TargetRule(
        val subject: SubjectType,
        val corePositive: Set<String>,
        val supportContext: Set<String>,
        val negativeVeto: Set<String>,
        val ocrKeywords: Set<String>,
        val minThreshold: Float
    )

    // Generic noise / material / geometry stop-labels (excluded from TF-IDF Dynamic 12 Sub-Clusters)
    val GENERIC_STOP_LABELS = setOf(
        "fun", "event", "leisure", "recreation", "vacation", "tourism", "travel",
        "daytime", "outdoor", "outdoors", "light", "color", "pattern", "design",
        "space", "area", "line", "material", "wood", "metal", "plastic", "glass",
        "hand", "finger", "arm", "leg", "clothing", "outerwear", "sleeve", "footwear",
        "eyewear", "eyelash", "textile", "paper", "rectangle", "font", "circle",
        "snapshot", "photography", "image", "world", "nature", "landscape"
    )

    val RULES: List<TargetRule> = listOf(
        TargetRule(
            subject = SubjectType.PEOPLE_INTERACTION,
            corePositive = setOf(
                "smile", "selfie", "portrait", "couple", "family", "friends", "crowd",
                "audience", "cheer", "laugh", "hug", "wedding", "party", "concert", "festival"
            ),
            supportContext = setOf(
                "person", "people", "human", "face", "hair", "beard", "hat", "beanie",
                "scarf", "jacket", "sunglasses", "glasses", "dress", "jeans", "backpack"
            ),
            negativeVeto = setOf(
                "poster", "billboard", "painting", "drawing", "illustration", "cartoon",
                "statue", "sculpture", "mannequin", "figurine", "doll", "toy", "television", "monitor", "screen"
            ),
            ocrKeywords = setOf(),
            minThreshold = 0.62f
        ),
        TargetRule(
            subject = SubjectType.FOOD_SHOP,
            corePositive = setOf(
                "food", "dish", "cuisine", "meal", "noodle", "soup", "ramen", "sushi",
                "cake", "dessert", "pastry", "coffee", "espresso", "latte", "tea",
                "ice cream", "gelato", "pizza", "burger", "steak", "meat", "seafood",
                "bread", "bakery", "snack", "fruit", "salad", "rice", "stew", "hot pot",
                "barbecue", "grill", "sandwich", "pasta", "dumpling", "bento", "breakfast",
                "brunch", "lunch", "dinner", "chocolate", "cookie", "donut", "waffle", "pancake"
            ),
            supportContext = setOf(
                "drink", "beverage", "tableware", "bowl", "plate", "cup", "mug",
                "cutlery", "chopsticks", "spoon", "fork", "baking", "cooking", "kitchenware", "tray"
            ),
            negativeVeto = setOf(
                "menu", "billboard", "poster", "shelf", "supermarket", "aisle", "packaging", "vending"
            ),
            ocrKeywords = setOf(
                // ZH / JA
                "拉麵", "ラーメン", "壽司", "寿司", "燒肉", "焼肉", "定食", "丼", "鍋", "甜點", "蛋糕",
                "抹茶", "冰淇淋", "美食", "料理", "食堂", "居酒屋", "麵", "飯", "茶", "點心", "小吃", "夜市",
                // KO
                "맛집", "식당", "고기", "라멘", "김치", "치킨", "디저트", "빵", "국수", "분식", "포차",
                // EN / VI / TH-EN
                "ramen", "sushi", "bbq", "grill", "noodle", "pho", "phở", "banh mi", "bánh mì",
                "bun cha", "pad thai", "dim sum", "steak", "burger", "pizza", "bakery", "dessert", "gelato", "bistro"
            ),
            minThreshold = 0.56f
        ),
        TargetRule(
            subject = SubjectType.SHOP_CAFE,
            corePositive = setOf(
                "cafe", "coffeehouse", "restaurant", "bakery", "bar", "pub", "bistro",
                "boutique", "bookstore", "market", "bazaar", "mall", "shop", "store", "shopping"
            ),
            supportContext = setOf(
                "counter", "interior", "shelf", "product", "lantern", "menu", "signage",
                "chandelier", "furniture", "table", "chair", "window display", "souvenir", "gift"
            ),
            negativeVeto = setOf(
                "station", "subway", "railway", "train", "airport", "highway", "mountain", "beach"
            ),
            ocrKeywords = setOf(
                // ZH / JA
                "咖啡", "珈琲", "喫茶", "茶屋", "商店", "百貨", "市場", "選物", "書店", "伴手禮", "免稅", "商店街",
                // KO
                "카페", "커피", "시장", "백화점", "상점", "면세", "베이커리",
                // EN / VI
                "cafe", "café", "coffee", "cà phê", "roastery", "market", "night market", "mall", "shop", "store", "plaza", "mart"
            ),
            minThreshold = 0.62f
        ),
        TargetRule(
            subject = SubjectType.ARCHITECTURE_LANDMARK,
            corePositive = setOf(
                "temple", "shrine", "pagoda", "castle", "palace", "tower", "skyscraper",
                "cathedral", "church", "mosque", "monument", "landmark", "museum",
                "architecture", "building", "bridge", "arch", "gate", "torii", "ferris wheel",
                "amusement", "theme park", "historic", "ruins", "fortress", "plaza", "alley", "street"
            ),
            supportContext = setOf(
                "city", "urban", "town", "downtown", "house", "roof", "facade", "column",
                "staircase", "balcony", "courtyard", "statue", "sculpture", "lantern", "sign"
            ),
            negativeVeto = setOf(
                // Explicitly blocks TV/computer screens & plain indoor walls from masquerading as landmarks!
                "television", "monitor", "screen", "computer", "laptop", "phone", "tablet",
                "ceiling", "asphalt", "pavement", "bathroom", "toilet"
            ),
            ocrKeywords = setOf(
                // ZH / JA
                "神社", "寺", "大社", "神宮", "城", "天守", "塔", "展望台", "美術館", "博物館", "公園", "老街", "大橋", "廣場", "溫泉",
                // KO
                "궁", "타워", "박물관", "미술관", "전망대", "마을", "한옥", "광장", "사찰", "성",
                // EN / VI / TH-EN
                "temple", "wat", "shrine", "castle", "palace", "tower", "museum", "gallery",
                "bridge", "pier", "square", "monument", "memorial", "cathedral", "church", "chùa", "old quarter"
            ),
            minThreshold = 0.56f
        ),
        TargetRule(
            subject = SubjectType.TRANSPORT_RIDE,
            corePositive = setOf(
                "train", "railway", "locomotive", "subway", "tram", "cable car", "gondola",
                "airplane", "aircraft", "jet", "helicopter", "ferry", "ship", "yacht",
                "sailboat", "boat", "cruise", "bus", "coach", "motorcycle", "scooter", "bicycle"
            ),
            supportContext = setOf(
                "station", "airport", "runway", "harbor", "port", "highway", "freeway",
                "car", "vehicle", "taxi", "wheel", "steering", "cockpit", "cabin", "track"
            ),
            negativeVeto = setOf(
                "food", "dish", "meal", "cafe", "museum", "temple", "bedroom", "living room"
            ),
            ocrKeywords = setOf(
                // ZH / JA
                "駅", "站", "新幹線", "電車", "地鐵", "捷運", "纜車", "空港", "機場", "航廈", "碼頭", "渡輪", "巴士",
                // KO
                "역", "공항", "지하철", "버스", "케이블카", "터미널",
                // EN / VI
                "station", "metro", "subway", "bts", "mrt", "airport", "terminal", "express", "ferry", "pier", "cable car"
            ),
            minThreshold = 0.66f
        ),
        TargetRule(
            subject = SubjectType.NATURE_SCENERY,
            corePositive = setOf(
                "mountain", "peak", "summit", "volcano", "glacier", "canyon", "valley",
                "cliff", "forest", "woodland", "jungle", "rainforest", "sakura", "cherry blossom",
                "blossom", "flower", "garden", "meadow", "grassland", "hill", "highland",
                "snow", "alps", "wilderness", "desert", "dune", "autumn", "foliage"
            ),
            supportContext = setOf(
                "tree", "plant", "leaf", "branch", "park", "rock", "stone", "trail",
                "scenery", "botanical", "bamboo", "pine", "moss", "fern"
            ),
            negativeVeto = setOf(
                "food", "dish", "plate", "bowl", "interior", "room", "furniture", "television", "screen"
            ),
            ocrKeywords = setOf(
                "山", "岳", "森", "林", "花", "櫻", "桜", "楓", "紅葉", "峽谷", "國家公園",
                "산", "공원", "숲", "park", "mountain", "canyon", "forest", "garden", "valley", "trail"
            ),
            minThreshold = 0.56f
        ),
        TargetRule(
            subject = SubjectType.NATURE_WATER,
            corePositive = setOf(
                "ocean", "sea", "beach", "coast", "coastline", "shore", "wave", "surf",
                "waterfall", "cascade", "lake", "lagoon", "river", "stream", "creek",
                "bay", "fjord", "island", "reef", "coral", "aquarium", "underwater", "pool"
            ),
            supportContext = setOf(
                "water", "pond", "canal", "harbor", "marina", "sand", "tide", "reflection"
            ),
            negativeVeto = setOf(
                // Blocks indoor drinking glasses / restaurant cups / sinks from triggering coastal water!
                "cup", "mug", "glass", "bottle", "tableware", "dish", "bowl", "bathroom", "sink", "kitchen"
            ),
            ocrKeywords = setOf(
                "海", "灘", "灣", "湖", "瀑布", "溪", "島", "港", "水族館",
                "바다", "해변", "해수욕장", "폭포", "호수", "beach", "bay", "island", "falls", "lake", "ocean", "aquarium", "biển"
            ),
            minThreshold = 0.64f
        ),
        TargetRule(
            subject = SubjectType.ANIMAL_PET,
            corePositive = setOf(
                // Specific living species ONLY (generic "animal" / "wildlife" moved to supportContext to kill plush/statue false positives!)
                "dog", "puppy", "cat", "kitten", "deer", "fawn", "bird", "seagull", "pigeon",
                "swan", "duck", "goose", "owl", "eagle", "horse", "pony", "monkey", "macaque",
                "panda", "bear", "elephant", "giraffe", "zebra", "lion", "tiger", "penguin",
                "dolphin", "whale", "turtle", "fish", "koi", "butterfly", "rabbit", "alpaca", "sheep", "cow", "capybara"
            ),
            supportContext = setOf(
                "animal", "pet", "wildlife", "zoo", "mammal", "fur", "feather", "paw", "snout"
            ),
            negativeVeto = setOf(
                // Strictly vetoes Daruma dolls, Maneki-neko, stone temple lions, plushies, souvenir shelves!
                "toy", "plush", "stuffed", "figurine", "doll", "statue", "sculpture", "carving",
                "monument", "temple", "shrine", "shelf", "shop", "store", "cartoon", "illustration",
                "poster", "painting", "clothing", "bag", "keychain", "mascot", "ceramic", "pottery"
            ),
            ocrKeywords = setOf(
                "動物園", "牧場", "貓咖啡", "柴犬", "鹿公園", "動物", "zoo", "safari", "aquarium", "동물원"
            ),
            minThreshold = 0.78f
        ),
        TargetRule(
            subject = SubjectType.ACTIVITY_EVENT,
            corePositive = setOf(
                "fireworks", "concert", "stage", "performance", "dance", "dancing", "carnival",
                "parade", "festival", "skiing", "snowboarding", "surfing", "diving", "snorkeling",
                "kayaking", "swimming", "hiking", "climbing", "camping", "cycling", "skateboarding",
                "roller coaster", "amusement park", "stadium", "arena", "sports", "marathon", "yoga"
            ),
            supportContext = setOf(
                "music", "musician", "guitar", "drum", "microphone", "spotlight", "tent",
                "campfire", "bonfire", "balloon", "kite", "ticket", "gear", "helmet", "surfboard", "ski"
            ),
            negativeVeto = setOf(
                "television", "monitor", "screen", "bedroom", "bathroom", "kitchen"
            ),
            ocrKeywords = setOf(
                "花火", "煙火", "祭", "祭典", "演唱會", "音樂祭", "樂園", "滑雪", "潛水", "露營", "展覽", "活動",
                "축제", "콘서트", "불꽃", "스키", "캠핑", "festival", "concert", "show", "live", "expo", "fireworks", "ski", "surf"
            ),
            minThreshold = 0.62f
        ),
        TargetRule(
            subject = SubjectType.HOTEL_STAY,
            corePositive = setOf(
                "hotel", "resort", "villa", "bedroom", "bed", "mattress", "pillow", "suite",
                "swimming pool", "infinity pool", "hot tub", "jacuzzi", "spa", "sauna",
                "balcony", "terrace", "lobby", "lounge", "living room", "cabin", "cottage", "ryokan"
            ),
            supportContext = setOf(
                "room", "curtain", "lamp", "sofa", "couch", "bathtub", "towel", "robe", "slipper", "cushion"
            ),
            negativeVeto = setOf(
                "street", "highway", "station", "subway", "supermarket", "office"
            ),
            ocrKeywords = setOf(
                "飯店", "酒店", "民宿", "旅館", "溫泉", "湯屋", "渡假村", "露營區", "別墅",
                "호텔", "리조트", "펜션", "온천", "hotel", "resort", "villa", "hostel", "inn", "ryokan", "spa", "onsen", "airbnb"
            ),
            minThreshold = 0.64f
        ),
        TargetRule(
            subject = SubjectType.CRAFT_SOUVENIR,
            corePositive = setOf(
                "ceramic", "pottery", "porcelain", "craft", "handicraft", "art", "artwork",
                "painting", "calligraphy", "sculpture", "figurine", "doll", "toy", "plush",
                "souvenir", "gift", "present", "bouquet", "jewelry", "bracelet", "necklace",
                "ornament", "charm", "amulet", "mask", "lantern", "origami", "stamp", "postmark", "postcard"
            ),
            supportContext = setOf(
                "vase", "box", "packaging", "ribbon", "craftsmanship", "gallery", "exhibit", "collection", "miniature"
            ),
            negativeVeto = setOf(
                "asphalt", "pavement", "highway", "car", "traffic"
            ),
            ocrKeywords = setOf(
                "御守", "達摩", "伴手禮", "紀念品", "手作", "文創", "限定", "印章", "朱印", "明信片", "展覽",
                "기념품", "선물", "전시", "공방", "souvenir", "gift", "craft", "handmade", "art", "limited", "gallery"
            ),
            minThreshold = 0.62f
        ),
        TargetRule(
            subject = SubjectType.AMBIENT_BROLL,
            corePositive = setOf(
                "sunset", "sunrise", "dusk", "dawn", "twilight", "afterglow", "aurora",
                "star", "night sky", "milky way", "rainbow", "fog", "mist", "cloudscape"
            ),
            supportContext = setOf(
                "sky", "cloud", "sunlight", "sun", "moon", "night", "horizon", "shadow", "silhouette", "road"
            ),
            negativeVeto = setOf(
                "asphalt", "pavement", "floor", "ceiling", "concrete", "dirt", "trash"
            ),
            ocrKeywords = setOf(),
            minThreshold = 0.54f
        )
    )

    val DEAD_SURFACE_KEYWORDS = setOf(
        "asphalt", "pavement", "floor", "flooring", "concrete", "ceiling", "tile",
        "gravel", "soil", "dirt", "carpet", "wall", "plaster", "drywall"
    )

    // Friendly Traditional Chinese sub-cluster label mapping for TF-IDF Dynamic 12 Sub-Clusters (v9.1 Precision-Hardened)
    private val DYNAMIC_CLUSTER_MAP: List<Pair<Set<String>, Pair<String, SubjectType>>> = listOf(
        setOf("temple", "shrine", "pagoda", "torii", "神社", "寺", "神宮", "大社", "鳥居", "本殿", "wat", "chùa") to ("⛩️ 神社古寺" to SubjectType.ARCHITECTURE_LANDMARK),
        setOf("castle", "palace", "fortress", "天守", "大阪城", "姬路城", "名古屋城", "熊本城", "二條城", "경복궁", "창덕궁") to ("🏯 城堡宮殿" to SubjectType.ARCHITECTURE_LANDMARK),
        setOf("skyscraper", "ferris wheel", "observation", "展望台", "鐵塔", "晴空塔", "101", "타워", "tower") to ("🗼 地標高塔" to SubjectType.ARCHITECTURE_LANDMARK),
        setOf("street", "alley", "downtown", "urban", "city", "lantern", "crosswalk", "intersection", "sidewalk", "road", "arcade", "老街", "廣場", "商店街", "路口") to ("🏮 城市街景" to SubjectType.ARCHITECTURE_LANDMARK),
        setOf("ramen", "noodle", "soup", "pho", "phở", "拉麵", "麵", "라멘") to ("🍜 麵食湯品" to SubjectType.FOOD_SHOP),
        setOf("sushi", "seafood", "sashimi", "壽司", "海鮮") to ("🍣 壽司海鮮" to SubjectType.FOOD_SHOP),
        setOf("cake", "dessert", "pastry", "ice cream", "gelato", "waffle", "甜點", "蛋糕", "抹茶", "디저트") to ("🍰 甜點午茶" to SubjectType.FOOD_SHOP),
        setOf("coffee", "espresso", "latte", "cafe", "café", "咖啡", "珈琲", "카페", "cà phê") to ("☕ 咖啡館" to SubjectType.SHOP_CAFE),
        setOf("meat", "steak", "barbecue", "grill", "bbq", "燒肉", "고기", "burger", "pizza") to ("🥩 燒肉主餐" to SubjectType.FOOD_SHOP),
        setOf("market", "bazaar", "shop", "store", "boutique", "mall", "stall", "booth", "tent", "clothing", "flea", "市場", "夜市", "市集", "攤", "시장", "商店街") to ("🛍️ 市集探店" to SubjectType.SHOP_CAFE),
        setOf("train", "railway", "subway", "tram", "station", "駅", "電車", "地鐵", "역") to ("🚃 電車鐵道" to SubjectType.TRANSPORT_RIDE),
        setOf("cable car", "gondola", "airplane", "ferry", "ship", "boat", "纜車", "機場", "渡輪") to ("🚡 纜車航程" to SubjectType.TRANSPORT_RIDE),
        setOf("beach", "ocean", "sea", "coast", "wave", "island", "海", "灘", "바다", "biển") to ("🌊 海岸沙灘" to SubjectType.NATURE_WATER),
        setOf("waterfall", "lake", "river", "stream", "canal", "pond", "bridge", "瀑布", "湖", "溪", "川", "河", "호수") to ("🌊 河岸水景" to SubjectType.NATURE_WATER),
        setOf("mountain", "peak", "volcano", "valley", "canyon", "cliff", "snow", "山", "산") to ("🏔️ 山岳壯景" to SubjectType.NATURE_SCENERY),
        setOf("forest", "woodland", "flower", "blossom", "sakura", "garden", "tree", "櫻", "楓", "花") to ("🌸 森林花景" to SubjectType.NATURE_SCENERY),
        setOf("sunset", "sunrise", "dusk", "dawn", "twilight", "sky", "cloud") to ("🌇 夕陽雲景" to SubjectType.AMBIENT_BROLL),
        setOf("dog", "cat", "deer", "bird", "horse", "duck", "fish", "animal", "wildlife") to ("🐾 活體萌寵" to SubjectType.ANIMAL_PET),
        setOf("fireworks", "concert", "stage", "festival", "parade", "skiing", "surfing", "camping", "花火", "祭", "活動") to ("🎡 活動體驗" to SubjectType.ACTIVITY_EVENT),
        setOf("hotel", "resort", "bedroom", "bed", "pool", "spa", "ryokan", "飯店", "溫泉", "民宿", "호텔") to ("🏨 住宿空間" to SubjectType.HOTEL_STAY),
        setOf("ceramic", "pottery", "craft", "art", "figurine", "doll", "souvenir", "gift", "御守", "達摩", "手作", "伴手禮") to ("🎁 文創小物" to SubjectType.CRAFT_SOUVENIR),
        setOf("smile", "selfie", "portrait", "couple", "family", "friends", "person", "people") to ("🥰 主角互動" to SubjectType.PEOPLE_INTERACTION)
    )

    /**
     * Evaluates a single frame's ML Kit labels + OCR text against all 10 precision rules.
     * Returns map of SubjectType -> refined score [0..1.2], applying negative vetoes and optional learned penalties.
     */
    fun scoreAllTargets(
        labelsWithConf: List<Pair<String, Float>>,
        ocrText: String,
        isForegroundFace: Boolean,
        faceCount: Int,
        motionScore: Float = 0.35f,
        learnedPenaltyFn: ((String, SubjectType) -> Float)? = null
    ): Map<SubjectType, Float> {
        val lowerLabels = labelsWithConf.map { it.first.lowercase(Locale.US) to it.second }
        val lowerOcr = ocrText.lowercase(Locale.US)
        val scores = mutableMapOf<SubjectType, Float>()

        for (rule in RULES) {
            var coreMax = 0f
            var supportMax = 0f
            var vetoHits = 0
            var matchedTopLabel = ""

            // v20.0 Word-boundary match for short English tokens (prevents "bowl"->"owl", "cathedral"->"cat", "street"->"tree", "seat"->"sea")
            fun matchToken(lbl: String, kw: String): Boolean {
                if (kw.length <= 4 && kw.all { it in 'a'..'z' }) {
                    val idx = lbl.indexOf(kw)
                    if (idx < 0) return false
                    val beforeOk = idx == 0 || !lbl[idx - 1].isLetter()
                    val afterIdx = idx + kw.length
                    val afterOk = afterIdx == lbl.length || !lbl[afterIdx].isLetter()
                    return beforeOk && afterOk
                }
                return lbl.contains(kw)
            }
            for ((lbl, conf) in lowerLabels) {
                if (rule.corePositive.any { matchToken(lbl, it) }) {
                    val adj = conf + (learnedPenaltyFn?.invoke(lbl, rule.subject) ?: 0f)
                    if (adj > coreMax) {
                        coreMax = adj
                        matchedTopLabel = lbl
                    }
                } else if (rule.supportContext.any { matchToken(lbl, it) }) {
                    val adj = conf * 0.58f + (learnedPenaltyFn?.invoke(lbl, rule.subject) ?: 0f)
                    if (adj > supportMax) supportMax = adj
                }
                if (rule.negativeVeto.any { matchToken(lbl, it) } && conf >= 0.52f) {
                    vetoHits++
                }
            }

            // 5-Language OCR Boost (ZH / JA / KO / EN / VI)
            var ocrBoost = 0f
            if (lowerOcr.isNotBlank() && rule.ocrKeywords.isNotEmpty()) {
                if (rule.ocrKeywords.any { lowerOcr.contains(it) }) {
                    ocrBoost = 0.28f
                }
            }

            var raw = maxOf(coreMax, supportMax) + ocrBoost

            // Special domain precision guards
            when (rule.subject) {
                SubjectType.PEOPLE_INTERACTION -> {
                    val faceBase = if (isForegroundFace) 0.94f else if (faceCount > 0) 0.50f else 0f
                    raw = maxOf(raw, faceBase)
                    // Poster / statue / screen fake face veto!
                    if (vetoHits > 0 && !isForegroundFace) raw -= 0.45f
                    else if (vetoHits >= 2) raw -= 0.38f
                }
                SubjectType.ANIMAL_PET -> {
                    // Require specific living species OR strong animal with zero toy/statue/temple veto!
                    if (vetoHits > 0) raw -= (0.35f * vetoHits)
                    if (coreMax < 0.65f) raw *= 0.72f // generic "animal" alone cannot easily trigger!
                }
                SubjectType.TRANSPORT_RIDE -> {
                    // Parked car in a static street scene should NOT hijack ARCHITECTURE_LANDMARK
                    val onlyCarSupport = coreMax < 0.55f && supportMax > 0f
                    if (onlyCarSupport && motionScore < 0.22f) raw -= 0.30f
                    if (vetoHits > 0) raw -= 0.25f
                }
                SubjectType.NATURE_WATER -> {
                    // Indoor cup / glass / tableware vetoes coastal water
                    if (vetoHits > 0) raw -= 0.42f
                }
                SubjectType.ARCHITECTURE_LANDMARK -> {
                    // TV / monitor / screen vetoes landmark
                    if (vetoHits > 0) raw -= 0.45f
                }
                else -> {
                    if (vetoHits > 0) raw -= (0.22f * vetoHits)
                }
            }

            // v20.0 Removed duplicate 0.5x learnedPenaltyFn (already applied once inside coreMax/supportMax loop)
            scores[rule.subject] = raw.coerceIn(0f, 1.20f)
        }
        return scores
    }

    /**
     * v9.1 Maps a clip's top distinctive labels + OCR + parent subject into a human-friendly
     * Traditional Chinese sub-cluster tag with Physical Veto Matrix + Confidence-Gated Honesty!
     * Fixes false-specific labels like Kamo River -> Castle and Japanese Shrine/Torii -> Tower.
     */
    fun inferSubClusterTag(
        rawLabels: List<String>,
        ocrText: String,
        parentSubject: SubjectType,
        isNight: Boolean,
        isGoldenHour: Boolean,
        colorTemp: Float = 0f,
        shotScale: com.travelaieditor.nativeapp.model.ShotScale = com.travelaieditor.nativeapp.model.ShotScale.MEDIUM,
        subjectClarity: Float = 0.75f
    ): String {
        if (parentSubject == SubjectType.NO_SUBJECT_DEFECT) return "⚠️ 無效淘汰"
        val lowerRaw = rawLabels.map { it.lowercase(Locale.US) }
        val lowerOcr = ocrText.lowercase(Locale.US)
        val combined = (lowerRaw + lowerOcr).joinToString(" ")

        // Physical Veto 1: Indoor close-up warm drink/cup NEVER becomes coastal/river water
        val hasDrinkCue = listOf("coffee", "cup", "glass", "drink", "latte", "espresso", "tea", "cafe", "咖啡", "茶").any { combined.contains(it) }
        if (hasDrinkCue && shotScale == com.travelaieditor.nativeapp.model.ShotScale.CLOSE_UP && colorTemp >= 0.05f) {
            return "☕ 咖啡館"
        }

        // Physical Veto 2: River / Waterway / Bridge scenes (e.g. Kamo River) NEVER become Castle or Tower!
        val hasWaterCue = listOf("river", "water", "stream", "canal", "lake", "pond", "waterway", "reflection", "bridge", "川", "河", "湖", "鴨川").any { combined.contains(it) }
        if (hasWaterCue && parentSubject in setOf(SubjectType.NATURE_WATER, SubjectType.ARCHITECTURE_LANDMARK, SubjectType.NATURE_SCENERY, SubjectType.AMBIENT_BROLL)) {
            if (isNight) return "🌃 河岸夜景"
            if (isGoldenHour) return "🌇 河岸夕陽"
            return "🌊 河岸水景"
        }

        // Physical Veto 2B (v9.2): Parked van/car inside a shopping arcade or crosswalk NEVER becomes 🚃 電車鐵道!
        val hasRailCue = listOf("train", "railway", "subway", "tram", "rail", "station", "駅", "電車", "地鐵", "역", "新幹線").any { combined.contains(it) }
        val hasStreetRoadCue = listOf("street", "alley", "crosswalk", "sidewalk", "road", "intersection", "arcade", "building", "shop", "store", "pedestrian").any { combined.contains(it) }
        if (!hasRailCue && hasStreetRoadCue && parentSubject in setOf(SubjectType.TRANSPORT_RIDE, SubjectType.OTHER_DETAIL, SubjectType.AMBIENT_BROLL)) {
            return "🏮 城市街景"
        }

        // Physical Veto 2C (v9.2): Outdoor market stalls / tents / clothing racks / omamori / fortune sticks rescue from 其他特寫!
        val hasMarketStallCue = listOf("tent", "booth", "stall", "market", "bazaar", "clothing", "jacket", "rack", "souvenir", "gift", "craft", "御守", "籤", "市集").any { combined.contains(it) }
        if (hasMarketStallCue && parentSubject in setOf(SubjectType.OTHER_DETAIL, SubjectType.AMBIENT_BROLL, SubjectType.SHOP_CAFE)) {
            return "🛍️ 市集探店"
        }

        // Physical Veto 3: Wide nature/forest shot NEVER becomes Food (salad)
        fun hasBoundWord(text: String, kw: String): Boolean {
            if (kw.length <= 4 && kw.all { it in 'a'..'z' }) {
                return Regex("\\b" + Regex.escape(kw) + "\\b").containsMatchIn(text)
            }
            return text.contains(kw)
        }
        val hasForestCue = listOf("forest", "tree", "woodland", "mountain", "sky", "sakura", "blossom").any { hasBoundWord(combined, it) }
        if (shotScale == com.travelaieditor.nativeapp.model.ShotScale.WIDE && hasForestCue && parentSubject == SubjectType.FOOD_SHOP) {
            return "🌸 森林花景"
        }

        // Physical Veto 4: Shrine / Torii / Temple vs High Tower disambiguation!
        val hasShrineOcr = listOf("神社", "神宮", "大社", "鳥居", "寺", "本殿", "temple", "shrine", "pagoda", "torii", "wat", "chùa").any { hasBoundWord(combined, it) }
        if (hasShrineOcr && parentSubject == SubjectType.ARCHITECTURE_LANDMARK) {
            return "⛩️ 神社古寺"
        }
        val hasWoodArchNature = listOf("arch", "gate", "wood", "tree", "forest", "roof", "lantern").any { combined.contains(it) }
        val hasTrueSkyscraper = listOf("skyscraper", "ferris wheel", "observation", "展望台", "鐵塔", "晴空塔", "101", "타워").any { combined.contains(it) }

        for ((keys, tagPair) in DYNAMIC_CLUSTER_MAP) {
            if (keys.any { hasBoundWord(combined, it) }) {
                val parentMatches = tagPair.second == parentSubject ||
                    (parentSubject == SubjectType.FOOD_SHOP && tagPair.second == SubjectType.SHOP_CAFE) ||
                    (parentSubject == SubjectType.SHOP_CAFE && tagPair.second == SubjectType.FOOD_SHOP)
                if (!parentMatches) continue
                val candidateTag = tagPair.first
                // Confidence-Gated Honesty for high-risk specific labels!
                if (candidateTag == "🗼 地標高塔") {
                    if (!hasTrueSkyscraper && (hasWoodArchNature || hasWaterCue || subjectClarity < 0.80f)) {
                        return if (hasWoodArchNature) "⛩️ 神社古寺" else "🏛️ 歷史建築"
                    }
                }
                if (candidateTag == "🏯 城堡宮殿") {
                    val explicitCastleOcr = listOf("天守", "大阪城", "姬路城", "名古屋城", "熊本城", "二條城", "경복궁", "창덕궁").any { lowerOcr.contains(it) }
                    if (!explicitCastleOcr && (hasWaterCue || subjectClarity < 0.82f)) {
                        return "🏛️ 歷史建築"
                    }
                }
                return candidateTag
            }
        }
        if (isNight && parentSubject in setOf(SubjectType.ARCHITECTURE_LANDMARK, SubjectType.AMBIENT_BROLL, SubjectType.SHOP_CAFE)) {
            return "🌃 夜景燈火"
        }
        if (isGoldenHour && parentSubject in setOf(SubjectType.AMBIENT_BROLL, SubjectType.NATURE_SCENERY, SubjectType.NATURE_WATER)) {
            return "🌇 黃金夕陽"
        }
        return "${parentSubject.icon} ${parentSubject.label}"
    }
}
