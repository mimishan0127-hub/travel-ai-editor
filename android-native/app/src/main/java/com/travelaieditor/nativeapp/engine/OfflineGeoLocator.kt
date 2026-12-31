package com.travelaieditor.nativeapp.engine

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 100% Offline Travel GPS Reverse-Geocoder (Zero Network, Zero API):
 * Maps embedded video GPS coordinates (+lat+lng) to recognizable travel landmarks & cities
 * across Taiwan, Japan, Korea, SE Asia, Europe, and North America.
 */
object OfflineGeoLocator {

    private data class Spot(val name: String, val lat: Double, val lng: Double, val radiusKm: Double)

    private val SPOTS = listOf(
        // Japan — Kyoto Precision Landmarks (check small radius first via min-distance!)
        Spot("伏見稻荷大社", 34.9671, 135.7727, 1.2),
        Spot("清水寺", 34.9949, 135.7850, 1.2),
        Spot("祇園花見小路", 35.0037, 135.7751, 0.9),
        Spot("鴨川", 35.0085, 135.7707, 1.1),
        Spot("錦市場", 35.0050, 135.7649, 0.7),
        Spot("嵐山竹林", 35.0169, 135.6713, 2.2),
        Spot("金閣寺", 35.0394, 135.7292, 1.2),
        Spot("二條城", 35.0142, 135.7482, 1.0),
        Spot("京都車站", 34.9858, 135.7588, 1.0),
        // Japan — Osaka Precision Landmarks
        Spot("勝尾寺", 34.8659, 135.4909, 1.8),
        Spot("道頓堀心齋橋", 34.6687, 135.5013, 1.2),
        Spot("大阪城", 34.6873, 135.5262, 1.4),
        Spot("大阪環球影城", 34.6654, 135.4323, 1.5),
        Spot("梅田藍天大廈", 34.7053, 135.4896, 1.2),
        Spot("黑門市場", 34.6655, 135.5064, 0.7),
        // Japan — Tokyo / Fuji / Kanto Precision Landmarks
        Spot("明治神宮", 35.6764, 139.6993, 1.1),
        Spot("晴空塔", 35.7101, 139.8107, 1.2),
        Spot("東京鐵塔", 35.6586, 139.7454, 1.1),
        Spot("銀座", 35.6717, 139.7649, 1.2),
        Spot("秋葉原", 35.6984, 139.7731, 1.2),
        Spot("台場", 35.6272, 139.7760, 2.2),
        Spot("河口湖", 35.5171, 138.7518, 12.0),
        Spot("富士山", 35.3606, 138.7274, 20.0),
        Spot("箱根", 35.2324, 139.1069, 14.0),
        Spot("淺草", 35.7148, 139.7967, 4.0),
        Spot("澀谷", 35.6580, 139.7016, 4.0),
        Spot("新宿", 35.6896, 139.7006, 4.0),
        Spot("鎌倉", 35.3192, 139.5467, 10.0),
        Spot("東京", 35.6762, 139.6503, 32.0),
        Spot("橫濱", 35.4437, 139.6380, 18.0),
        Spot("輕井澤", 36.3489, 138.5970, 15.0),
        // Japan — Kansai / Hokkaido / Kyushu / Okinawa
        Spot("京都", 35.0116, 135.7681, 22.0),
        Spot("大阪", 34.6937, 135.5023, 25.0),
        Spot("奈良", 34.6851, 135.8048, 12.0),
        Spot("神戶", 34.6901, 135.1955, 16.0),
        Spot("札幌", 43.0618, 141.3545, 24.0),
        Spot("小樽", 43.1907, 140.9947, 14.0),
        Spot("函館", 41.7687, 140.7288, 16.0),
        Spot("福岡", 33.5902, 130.4017, 22.0),
        Spot("由布院", 33.2650, 131.3550, 12.0),
        Spot("沖繩那霸", 26.2124, 127.6809, 24.0),
        Spot("名古屋", 35.1815, 136.9066, 24.0),
        // Taiwan
        Spot("台北101", 25.0339, 121.5645, 3.5),
        Spot("九份", 25.1099, 121.8452, 6.0),
        Spot("淡水", 25.1720, 121.4434, 8.0),
        Spot("台北", 25.0330, 121.5654, 22.0),
        Spot("宜蘭", 24.7570, 121.7530, 26.0),
        Spot("台中", 24.1477, 120.6736, 26.0),
        Spot("日月潭", 23.8620, 120.9154, 14.0),
        Spot("阿里山", 23.5100, 120.8020, 16.0),
        Spot("台南", 22.9999, 120.2269, 24.0),
        Spot("高雄", 22.6273, 120.3014, 24.0),
        Spot("墾丁", 21.9465, 120.7966, 18.0),
        Spot("花蓮太魯閣", 24.1586, 121.6214, 26.0),
        Spot("台東", 22.7583, 121.1444, 30.0),
        Spot("澎湖", 23.5711, 119.5793, 25.0),
        // Korea — Precision Landmarks
        Spot("景福宮", 37.5796, 126.9770, 1.2),
        Spot("北村韓屋村", 37.5826, 126.9830, 0.9),
        Spot("南山首爾塔", 37.5512, 126.9882, 1.2),
        Spot("首爾明洞", 37.5636, 126.9827, 2.0),
        Spot("首爾弘大", 37.5563, 126.9237, 2.0),
        Spot("首爾聖水洞", 37.5445, 127.0559, 2.0),
        Spot("甘川文化村", 35.0975, 129.0106, 1.4),
        Spot("首爾", 37.5665, 126.9780, 28.0),
        Spot("釜山海雲台", 35.1587, 129.1604, 6.0),
        Spot("釜山", 35.1796, 129.0756, 24.0),
        Spot("濟州島", 33.4996, 126.5312, 35.0),
        Spot("慶州", 35.8562, 129.2247, 18.0),
        // Hong Kong & Macau
        Spot("香港中環", 22.2819, 114.1585, 3.0),
        Spot("香港尖沙咀", 22.2988, 114.1722, 3.0),
        Spot("香港", 22.3193, 114.1694, 25.0),
        Spot("澳門", 22.1987, 113.5439, 14.0),
        // Thailand — Precision Landmarks
        Spot("曼谷鄭王廟", 13.7437, 100.4888, 1.2),
        Spot("曼谷大皇宮", 13.7500, 100.4913, 1.2),
        Spot("洽圖洽市集", 13.7999, 100.5509, 1.4),
        Spot("曼谷", 13.7563, 100.5018, 30.0),
        Spot("清邁", 18.7883, 98.9853, 24.0),
        Spot("普吉島", 7.8804, 98.3923, 28.0),
        Spot("芭達雅", 12.9236, 100.8825, 18.0),
        // Vietnam
        Spot("胡志明市", 10.8231, 106.6297, 26.0),
        Spot("河內", 21.0285, 105.8542, 24.0),
        Spot("峴港", 16.0544, 108.2022, 20.0),
        Spot("會安古鎮", 15.8801, 108.3380, 8.0),
        Spot("富國島", 10.2899, 103.9840, 24.0),
        Spot("下龍灣", 20.9101, 107.1839, 24.0),
        // Singapore / Europe / US
        Spot("新加坡", 1.3521, 103.8198, 22.0),
        Spot("巴黎", 48.8566, 2.3522, 26.0),
        Spot("倫敦", 51.5074, -0.1278, 28.0),
        Spot("瑞士少女峰", 46.5475, 7.9851, 28.0),
        Spot("羅馬", 41.9028, 12.4964, 25.0),
        Spot("紐約", 40.7128, -74.0060, 30.0),
        Spot("洛杉磯", 34.0522, -118.2437, 35.0),
        Spot("舊金山", 37.7749, -122.4194, 28.0),
        Spot("拉斯維加斯", 36.1699, -115.1398, 28.0),
        Spot("大峽谷", 36.1069, -112.1129, 40.0),
        Spot("西雅圖", 47.6062, -122.3321, 28.0),
        Spot("夏威夷檀香山", 21.3069, -157.8583, 28.0)
    )

    fun lookup(lat: Double?, lng: Double?): String? {
        if (lat == null || lng == null || !lat.isFinite() || !lng.isFinite()) return null
        if ((lat == 0.0 && lng == 0.0) || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) return null
        // Prefer most specific landmark (smallest radius first, then closest distance)
        var bestName: String? = null
        var bestScore = Double.MAX_VALUE
        for (s in SPOTS) {
            val d = haversineKm(lat, lng, s.lat, s.lng)
            if (d <= s.radiusKm) {
                val specificityScore = s.radiusKm * 0.65 + d
                if (specificityScore < bestScore) {
                    bestScore = specificityScore
                    bestName = s.name
                }
            }
        }
        return bestName
    }

    /**
     * v12.0 Geo-Prior Hint: returns expected primary subject category for known landmark spots
     * to cross-validate MobileCLIP2 / ML Kit and eliminate shrine->tower or river->castle mislabels!
     */
    fun geoPriorHint(spotName: String): String {
        if (spotName.isBlank()) return ""
        return when {
            spotName.contains("寺") || spotName.contains("神社") || spotName.contains("稻荷") || spotName.contains("神宮") || spotName.contains("宮") || spotName.contains("廟") || spotName.contains("韓屋") -> "SHRINE_TEMPLE"
            spotName.contains("鴨川") || spotName.contains("湖") || spotName.contains("海") || spotName.contains("淡水") || spotName.contains("墾丁") || spotName.contains("沖繩") || spotName.contains("普吉") || spotName.contains("下龍灣") -> "WATER_RIVER"
            spotName.contains("市場") || spotName.contains("道頓堀") || spotName.contains("夜市") || spotName.contains("市集") -> "FOOD_MARKET"
            (spotName.contains("山") && !spotName.contains("釜山") && !spotName.contains("舊金山") && !spotName.contains("檀香山") && !spotName.contains("岡山") && !spotName.contains("富山")) || spotName.contains("竹林") || spotName.contains("太魯閣") || spotName.contains("峽谷") -> "NATURE_MOUNTAIN"
            else -> ""
        }
    }

    /** Optional online Android Geocoder fallback when offline landmark table has no close match. */
    @Suppress("DEPRECATION")
    fun resolveSpotName(context: android.content.Context?, lat: Double?, lng: Double?): String {
        val offline = lookup(lat, lng)
        if (offline != null) return offline
        if (context == null || lat == null || lng == null || !lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return ""
        return try {
            if (!android.location.Geocoder.isPresent()) return ""
            val geocoder = android.location.Geocoder(context, java.util.Locale.TRADITIONAL_CHINESE)
            val addrs = geocoder.getFromLocation(lat, lng, 1)
            val a = addrs?.firstOrNull() ?: return ""
            val locality = a.subLocality ?: a.locality ?: a.adminArea ?: ""
            val feature = a.featureName?.takeIf { it.length in 2..12 && !it.all { ch -> ch.isDigit() || ch == '-' } } ?: ""
            when {
                feature.isNotBlank() && locality.isNotBlank() && feature != locality -> "$locality·$feature"
                locality.isNotBlank() -> locality
                else -> feature
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * r * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
    }
}
