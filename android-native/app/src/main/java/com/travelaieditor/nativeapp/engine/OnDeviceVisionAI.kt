package com.travelaieditor.nativeapp.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.travelaieditor.nativeapp.model.SubjectType
import kotlinx.coroutines.tasks.await
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class VisionAnalysisResult(
    val faceCount: Int = 0,
    val isSmiling: Boolean = false,
    val faceAreaRatio: Float = 0f,     // Dominant face area / frame area (distinguishes protagonist vs tiny passerby!)
    val isForegroundFace: Boolean = false,
    val faceSig: List<Float> = emptyList(),     // 24-dim face+upper-body appearance signature for cross-video protagonist clustering!
    val semanticSig: List<Float> = emptyList(), // 32-dim spatial+structural semantic embedding for deep dedup!
    val rawLabels: List<String> = emptyList(),
    val subjectType: SubjectType = SubjectType.AMBIENT_BROLL,
    val subjectConfidence: Float = 0.55f,
    val tagHint: String = "",
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    val detectedSignText: String = "",
    val hasActionPose: Boolean = false,
    val isDeadUselessSurface: Boolean = false,  // Empty floor/asphalt/ceiling/wall with zero clear subject!
    val aestheticScore: Float = 0.68f
)

/**
 * 100% On-Device Offline Full-Stack Neural Vision Suite (v4.7):
 * 1. Face Detection + Face Area + 24-dim Face Appearance Signature (Protagonist vs Supporting vs Passerby!)
 * 2. 10-Class Fine-Grained Travel Scene Classifier + Dead-Surface Useless-Footage Elimination
 * 3. Object Detection + Dynamic Start/End Subject Tracking (focusStartX -> focusEndX Auto-Reframe!)
 * 4. Chinese / Japanese / Latin Sign OCR
 * 5. Human 33-Point Pose Action Detection
 * 6. 32-dim Semantic Perceptual Embedding + Photographic Aesthetic Composition Scorer
 */
object OnDeviceVisionAI {

    private val faceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.06f)
                .build()
        )
    }

    private val imageLabeler by lazy {
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.50f)
                .build()
        )
    }

    private val objectDetector by lazy {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .build()
        )
    }

    private val chineseOcr by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val japaneseOcr by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    private val poseDetector by lazy {
        PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }

    private val FOOD_KEYWORDS = setOf(
        "food", "dish", "cuisine", "meal", "noodle", "soup", "ramen", "sushi", "cake", "dessert",
        "coffee", "drink", "beverage", "tableware", "bowl", "plate", "cup", "snack", "bread",
        "meat", "seafood", "fruit", "vegetable", "fast food", "ice cream", "tea", "baking",
        "cooking", "pizza", "burger", "rice", "stew", "hot pot", "cutlery"
    )
    private val SHOP_CAFE_KEYWORDS = setOf(
        "cafe", "restaurant", "shop", "store", "mall", "bakery", "bar", "market", "menu",
        "counter", "interior", "boutique", "shelf", "product", "poster", "billboard", "lantern"
    )
    private val TRANSPORT_KEYWORDS = setOf(
        "cable car", "gondola", "train", "railway", "station", "subway", "bus", "car", "vehicle",
        "boat", "ship", "ferry", "airplane", "bicycle", "motorcycle", "bridge", "highway"
    )
    private val WATER_KEYWORDS = setOf(
        "sea", "ocean", "beach", "coast", "wave", "lake", "river", "water", "waterfall", "pond",
        "shore", "bay", "harbor", "island", "aquarium"
    )
    private val ANIMAL_KEYWORDS = setOf(
        "animal", "dog", "cat", "bird", "deer", "fish", "wildlife", "pet", "zoo", "horse", "duck", "monkey"
    )
    private val NATURE_KEYWORDS = setOf(
        "mountain", "hill", "peak", "volcano", "forest", "woodland", "tree", "plant", "flower",
        "blossom", "sakura", "leaf", "garden", "park", "snow", "ice", "valley", "canyon", "rock",
        "cliff", "nature", "landscape", "wilderness", "scenery"
    )
    private val ARCH_KEYWORDS = setOf(
        "building", "architecture", "house", "temple", "shrine", "tower", "castle", "street",
        "city", "urban", "town", "downtown", "sign", "signage", "traffic", "television", "screen",
        "monitor", "museum", "amusement", "ferris wheel", "landmark", "monument", "statue"
    )
    private val PEOPLE_KEYWORDS = setOf(
        "person", "people", "smile", "selfie", "portrait", "crowd", "audience", "hair", "beard",
        "hat", "beanie", "scarf", "jacket", "sunglasses", "face", "couple", "family", "friends", "event"
    )
    private val AMBIENT_KEYWORDS = setOf(
        "sky", "cloud", "sunset", "sunrise", "dusk", "dawn", "sunlight", "night", "reflection", "horizon", "road"
    )
    private val DEAD_SURFACE_KEYWORDS = setOf(
        "asphalt", "pavement", "floor", "flooring", "concrete", "ceiling", "tile", "gravel", "soil", "dirt"
    )

    /**
     * Extracts a compact 24-dim normalized appearance signature around a detected face
     * (face skin/hair + upper clothing collar) for cross-video Protagonist Clustering!
     */
    private fun extractFaceSignature(bmp: Bitmap, box: Rect): List<Float> {
        val w = bmp.width
        val h = bmp.height
        val x0 = (box.left - box.width() / 3).coerceIn(0, w - 1)
        val x1 = (box.right + box.width() / 3).coerceIn(x0 + 1, w)
        val y0 = (box.top - box.height() / 3).coerceIn(0, h - 1)
        val y1 = (box.bottom + box.height()).coerceIn(y0 + 1, h) // includes upper torso/jacket/scarf!

        val bins = FloatArray(24) // 8 R + 8 G + 8 B
        val stepX = max(1, (x1 - x0) / 16)
        val stepY = max(1, (y1 - y0) / 16)
        var cnt = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val c = bmp.getPixel(x, y)
                bins[(Color.red(c) * 8 / 256).coerceIn(0, 7)] += 1f
                bins[8 + (Color.green(c) * 8 / 256).coerceIn(0, 7)] += 1f
                bins[16 + (Color.blue(c) * 8 / 256).coerceIn(0, 7)] += 1f
                cnt++
                x += stepX
            }
            y += stepY
        }
        val norm = max(1, cnt).toFloat()
        return bins.map { it / norm }
    }

    /**
     * Computes a 32-dim Spatial + Structural Semantic Embedding (4x4 luminance + 4x4 chroma-edge grid)
     * so the same landmark under different lighting (noon vs sunset) is still recognized!
     */
    private fun extractSemanticEmbedding(bmp: Bitmap): List<Float> {
        val w = bmp.width
        val h = bmp.height
        val out = FloatArray(32)
        val cellW = max(1, w / 4)
        val cellH = max(1, h / 4)
        var lumMean = 0f
        for (cy in 0 until 4) {
            for (cx in 0 until 4) {
                val x0 = cx * cellW
                val y0 = cy * cellH
                val x1 = min(w - 1, x0 + cellW)
                val y1 = min(h - 1, y0 + cellH)
                var lumSum = 0f
                var edgeSum = 0f
                var n = 0
                val sx = max(1, (x1 - x0) / 6)
                val sy = max(1, (y1 - y0) / 6)
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val c = bmp.getPixel(x, y)
                        val l = (Color.red(c) * 0.299f + Color.green(c) * 0.587f + Color.blue(c) * 0.114f) / 255f
                        lumSum += l
                        if (x + sx < w) {
                            val c2 = bmp.getPixel(x + sx, y)
                            val l2 = (Color.red(c2) * 0.299f + Color.green(c2) * 0.587f + Color.blue(c2) * 0.114f) / 255f
                            edgeSum += abs(l - l2)
                        }
                        n++
                        x += sx
                    }
                    y += sy
                }
                val idx = cy * 4 + cx
                val avgL = lumSum / max(1, n)
                out[idx] = avgL
                out[16 + idx] = (edgeSum / max(1, n) * 4f).coerceIn(0f, 1f)
                lumMean += avgL
            }
        }
        // Normalize luminance cells to zero-mean lighting-invariant structure!
        lumMean /= 16f
        for (i in 0 until 16) {
            out[i] = ((out[i] - lumMean) + 0.5f).coerceIn(0f, 1f)
        }
        return out.toList()
    }

    /**
     * Ultra-fast subject X-coordinate tracker for Dynamic Auto-Reframe (start 20% -> end 80%!)
     */
    suspend fun detectQuickFocusX(bitmap: Bitmap?): Float {
        if (bitmap == null || bitmap.isRecycled || bitmap.width < 32) return 0.5f
        return try {
            val w = bitmap.width.toFloat().coerceAtLeast(1f)
            val img = InputImage.fromBitmap(bitmap, 0)
            val faces = runCatching { faceDetector.process(img).await() }.getOrDefault(emptyList())
            val bestFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            if (bestFace != null) {
                return (bestFace.boundingBox.exactCenterX() / w).coerceIn(0.10f, 0.90f)
            }
            val objs = runCatching { objectDetector.process(img).await() }.getOrDefault(emptyList())
            val bestObj = objs.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            bestObj?.let { (it.boundingBox.exactCenterX() / w).coerceIn(0.10f, 0.90f) } ?: 0.5f
        } catch (_: Exception) {
            0.5f
        }
    }

    suspend fun analyzeFrame(bitmap: Bitmap?): VisionAnalysisResult {
        if (bitmap == null || bitmap.isRecycled || bitmap.width < 32 || bitmap.height < 32) {
            return VisionAnalysisResult()
        }
        return try {
            val w = bitmap.width.toFloat().coerceAtLeast(1f)
            val h = bitmap.height.toFloat().coerceAtLeast(1f)
            val frameArea = w * h
            val image = InputImage.fromBitmap(bitmap, 0)

            // 1. Face Detection + Dominant Face Area + 24-dim Appearance Signature
            val faces = runCatching { faceDetector.process(image).await() }.getOrDefault(emptyList())
            val faceCount = faces.size
            val isSmiling = faces.any { (it.smilingProbability ?: 0f) >= 0.45f }
            val domFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            val faceAreaRatio = domFace?.let { (it.boundingBox.width() * it.boundingBox.height()) / frameArea } ?: 0f
            val isForegroundFace = domFace != null && (faceAreaRatio >= 0.020f || (faceAreaRatio >= 0.012f && abs(domFace.headEulerAngleY) <= 32f))
            val faceSig = domFace?.let { extractFaceSignature(bitmap, it.boundingBox) } ?: emptyList()

            // 2. 400-Class Image Labeling + 32-dim Semantic Embedding
            val labels = runCatching { imageLabeler.process(image).await() }.getOrDefault(emptyList())
            val semanticSig = extractSemanticEmbedding(bitmap)

            // 3. Object Detection (Primary Subject Bounding Box)
            val objects = runCatching { objectDetector.process(image).await() }.getOrDefault(emptyList())
            val primaryBox = when {
                domFace != null -> domFace.boundingBox
                objects.isNotEmpty() -> objects.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }?.boundingBox
                else -> null
            }
            val focusX = primaryBox?.let { (it.exactCenterX() / w).coerceIn(0.08f, 0.92f) } ?: 0.5f
            val focusY = primaryBox?.let { (it.exactCenterY() / h).coerceIn(0.08f, 0.92f) } ?: 0.5f

            // 4. Offline Chinese / Japanese / English Sign OCR
            var signText = ""
            val ocrCn = runCatching { chineseOcr.process(image).await().text }.getOrDefault("")
            val ocrRaw = if (ocrCn.isNotBlank()) ocrCn else {
                runCatching { japaneseOcr.process(image).await().text }.getOrDefault("")
            }
            if (ocrRaw.isNotBlank()) {
                val cleaned = ocrRaw.lines()
                    .map { it.trim().replace(Regex("[^\\p{L}\\p{N}\\s]"), "") }
                    .firstOrNull { it.length in 2..10 && !it.all { ch -> ch.isDigit() } }
                if (cleaned != null) signText = cleaned.take(8)
            }

            // 5. Offline Human Pose Action Detection
            var hasActionPose = false
            if (isForegroundFace || labels.any { lbl -> PEOPLE_KEYWORDS.any { lbl.text.lowercase(Locale.US).contains(it) } }) {
                val pose = runCatching { poseDetector.process(image).await() }.getOrNull()
                if (pose != null) {
                    val lSh = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
                    val rSh = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
                    val lWr = pose.getPoseLandmark(PoseLandmark.LEFT_WRIST)
                    val rWr = pose.getPoseLandmark(PoseLandmark.RIGHT_WRIST)
                    val raisedL = lSh != null && lWr != null && lWr.position.y < lSh.position.y
                    val raisedR = rSh != null && rWr != null && rWr.position.y < rSh.position.y
                    val wideArms = lSh != null && rSh != null && lWr != null && rWr != null &&
                        abs(lWr.position.x - rWr.position.x) > abs(lSh.position.x - rSh.position.x) * 1.9f
                    hasActionPose = raisedL || raisedR || wideArms
                }
            }

            // 6. 10-Class Fine-Grained Travel Scene Scoring + Dead-Surface Useless-Shot Check
            var foodScore = 0f
            var shopScore = if (signText.isNotBlank()) 0.60f else 0f
            var transportScore = 0f
            var waterScore = 0f
            var animalScore = 0f
            var natureScore = 0f
            var archScore = if (signText.isNotBlank()) 0.68f else 0f
            var peopleScore = if (isForegroundFace) 0.95f else if (faceCount > 0) 0.55f else 0f
            var ambientScore = 0f
            var deadSurfaceHits = 0

            val labelTexts = labels.sortedByDescending { it.confidence }.map { it.text }
            for (lbl in labels) {
                val lower = lbl.text.lowercase(Locale.US)
                val conf = lbl.confidence
                if (FOOD_KEYWORDS.any { lower.contains(it) }) foodScore = maxOf(foodScore, conf)
                if (SHOP_CAFE_KEYWORDS.any { lower.contains(it) }) shopScore = maxOf(shopScore, conf)
                if (TRANSPORT_KEYWORDS.any { lower.contains(it) }) transportScore = maxOf(transportScore, conf)
                if (WATER_KEYWORDS.any { lower.contains(it) }) waterScore = maxOf(waterScore, conf)
                if (ANIMAL_KEYWORDS.any { lower.contains(it) }) animalScore = maxOf(animalScore, conf)
                if (NATURE_KEYWORDS.any { lower.contains(it) }) natureScore = maxOf(natureScore, conf)
                if (ARCH_KEYWORDS.any { lower.contains(it) }) archScore = maxOf(archScore, conf)
                if (PEOPLE_KEYWORDS.any { lower.contains(it) }) peopleScore = maxOf(peopleScore, conf * 0.80f)
                if (AMBIENT_KEYWORDS.any { lower.contains(it) }) ambientScore = maxOf(ambientScore, conf)
                if (DEAD_SURFACE_KEYWORDS.any { lower.contains(it) } && conf >= 0.62f) deadSurfaceHits++
            }

            val bestMeaningful = maxOf(foodScore, shopScore, transportScore, waterScore, animalScore, natureScore, archScore, peopleScore)
            val isDeadUselessSurface = deadSurfaceHits > 0 && faceCount == 0 && signText.isBlank() && bestMeaningful < 0.54f

            val (subject, conf, hint) = when {
                isDeadUselessSurface ->
                    Triple(SubjectType.NO_SUBJECT_DEFECT, 0.25f, "空地面/牆面")
                foodScore >= 0.60f && !isForegroundFace ->
                    Triple(SubjectType.FOOD_SHOP, foodScore, "美食")
                isForegroundFace ->
                    Triple(
                        SubjectType.PEOPLE_INTERACTION,
                        0.95f,
                        when {
                            isSmiling && hasActionPose -> "人臉×$faceCount·歡笑動作"
                            isSmiling -> "人臉×$faceCount·微笑"
                            hasActionPose -> "人臉×$faceCount·動作"
                            else -> "人臉×$faceCount"
                        }
                    )
                animalScore >= 0.60f ->
                    Triple(SubjectType.ANIMAL_PET, animalScore, "動物萌寵")
                foodScore >= 0.52f ->
                    Triple(SubjectType.FOOD_SHOP, foodScore, "美食")
                transportScore >= 0.58f && transportScore >= archScore ->
                    Triple(SubjectType.TRANSPORT_RIDE, transportScore, "交通移動")
                waterScore >= 0.58f && waterScore >= natureScore ->
                    Triple(SubjectType.NATURE_WATER, waterScore, "海岸湖泊")
                shopScore >= 0.62f && shopScore >= archScore ->
                    Triple(SubjectType.SHOP_CAFE, shopScore, if (signText.isNotBlank()) "🪧$signText" else "探店")
                archScore >= natureScore && archScore >= 0.52f ->
                    Triple(SubjectType.ARCHITECTURE_LANDMARK, archScore, if (signText.isNotBlank()) "🪧$signText" else "地標建築")
                natureScore >= 0.52f ->
                    Triple(SubjectType.NATURE_SCENERY, natureScore, "山林自然")
                faceCount > 0 ->
                    // Small/distant background face -> tentatively AMBIENT_BROLL until cross-video Protagonist check!
                    Triple(SubjectType.AMBIENT_BROLL, 0.58f, "遠景路人")
                ambientScore >= 0.50f ->
                    Triple(SubjectType.AMBIENT_BROLL, ambientScore, "空景")
                labels.isNotEmpty() || objects.isNotEmpty() ->
                    Triple(SubjectType.ARCHITECTURE_LANDMARK, maxOf(labels.firstOrNull()?.confidence ?: 0.58f, 0.58f), "實景")
                else ->
                    Triple(SubjectType.AMBIENT_BROLL, 0.45f, "")
            }

            // 7. Photographic Aesthetic Composition Score
            val distThirdX = min(abs(focusX - 0.333f), min(abs(focusX - 0.667f), abs(focusX - 0.50f)))
            val distThirdY = min(abs(focusY - 0.333f), min(abs(focusY - 0.667f), abs(focusY - 0.50f)))
            val ruleOfThirdsBonus = ((0.22f - (distThirdX + distThirdY) * 0.5f).coerceIn(0f, 0.22f)) / 0.22f * 0.22f
            val boxAreaFrac = primaryBox?.let { (it.width() * it.height()) / frameArea } ?: 0.25f
            val framingBalance = if (boxAreaFrac in 0.06f..0.68f) 0.14f else 0.05f
            val aestheticScore = (
                0.48f +
                    conf * 0.18f +
                    ruleOfThirdsBonus +
                    framingBalance +
                    (if (isSmiling) 0.07f else 0f) +
                    (if (hasActionPose) 0.05f else 0f)
                ).coerceIn(0.35f, 0.99f)

            VisionAnalysisResult(
                faceCount = faceCount,
                isSmiling = isSmiling,
                faceAreaRatio = faceAreaRatio,
                isForegroundFace = isForegroundFace,
                faceSig = faceSig,
                semanticSig = semanticSig,
                rawLabels = labelTexts.take(5),
                subjectType = subject,
                subjectConfidence = conf,
                tagHint = hint,
                focusX = focusX,
                focusY = focusY,
                detectedSignText = signText,
                hasActionPose = hasActionPose,
                isDeadUselessSurface = isDeadUselessSurface,
                aestheticScore = aestheticScore
            )
        } catch (_: Exception) {
            VisionAnalysisResult()
        }
    }
}
