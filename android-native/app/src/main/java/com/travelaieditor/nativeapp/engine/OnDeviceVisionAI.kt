package com.travelaieditor.nativeapp.engine

import android.graphics.Bitmap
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
import kotlin.math.min

data class VisionAnalysisResult(
    val faceCount: Int = 0,
    val isSmiling: Boolean = false,
    val rawLabels: List<String> = emptyList(),
    val subjectType: SubjectType = SubjectType.AMBIENT_BROLL,
    val subjectConfidence: Float = 0.55f,
    val tagHint: String = "",
    val focusX: Float = 0.5f,          // Exact neural bounding-box center X (0..1) for Auto-Reframe & Eye-Trace!
    val focusY: Float = 0.5f,          // Exact neural bounding-box center Y (0..1)
    val detectedSignText: String = "", // Offline Chinese / Japanese / English Sign OCR!
    val hasActionPose: Boolean = false,// Offline Human Pose dynamic action detection!
    val aestheticScore: Float = 0.68f  // Photographic composition score (Rule-of-Thirds + Subject Balance)
)

/**
 * 100% On-Device Offline Full-Stack Neural Vision Suite (Google ML Kit Bundled — Zero Cloud!):
 * 1. Face Detection (real human faces + smile classification + exact face center)
 * 2. 400-Class Image Labeling (Food, Building, Cable car, Sign, TV, Mountain, Sea, Animal, People...)
 * 3. Object Detection (exact primary subject bounding box -> Smart 9:16 Auto-Reframe & Eye-Trace!)
 * 4. Chinese / Japanese / Latin Sign OCR (reads temple/shop/station signs -> chapter establishing!)
 * 5. Human Pose Detection (detects waving/cheering/jumping/toasting dynamic action poses!)
 * 6. Photographic Aesthetic Composition Scorer (Rule-of-Thirds alignment + visual balance!)
 */
object OnDeviceVisionAI {

    private val faceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.08f)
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
        "meat", "seafood", "fruit", "vegetable", "fast food", "ice cream", "tea", "cafe",
        "restaurant", "baking", "cooking", "pizza", "burger", "rice", "stew", "hot pot", "cutlery"
    )

    private val PEOPLE_KEYWORDS = setOf(
        "person", "people", "smile", "selfie", "portrait", "crowd", "audience", "hair", "beard",
        "hat", "beanie", "scarf", "jacket", "sunglasses", "glasses", "hand", "finger", "face",
        "child", "couple", "family", "friends", "tourist", "pedestrian", "event", "concert", "party"
    )

    private val ARCH_OBJECT_KEYWORDS = setOf(
        "building", "architecture", "house", "temple", "shrine", "tower", "bridge", "castle",
        "shop", "store", "mall", "street", "road", "city", "urban", "town", "downtown", "station",
        "sign", "signage", "traffic", "vehicle", "car", "bus", "train", "cable car", "gondola",
        "boat", "ship", "airplane", "television", "screen", "monitor", "room", "interior", "wall",
        "door", "window", "stairs", "corridor", "hallway", "museum", "aquarium", "amusement",
        "ferris wheel", "landmark", "monument", "statue", "lamp", "lantern", "chair", "table",
        "furniture", "electronics", "gadget", "product", "poster", "billboard"
    )

    private val NATURE_KEYWORDS = setOf(
        "mountain", "hill", "peak", "volcano", "forest", "woodland", "tree", "plant", "flower",
        "blossom", "sakura", "leaf", "garden", "park", "sea", "ocean", "beach", "coast", "wave",
        "lake", "river", "water", "waterfall", "pond", "snow", "ice", "valley", "canyon", "rock",
        "cliff", "island", "nature", "landscape", "wilderness", "scenery", "animal", "dog", "cat",
        "bird", "deer", "fish", "wildlife", "pet"
    )

    private val AMBIENT_KEYWORDS = setOf(
        "sky", "cloud", "sunset", "sunrise", "dusk", "dawn", "sunlight", "night", "shadow",
        "reflection", "horizon", "atmosphere", "weather", "fog", "mist"
    )

    suspend fun analyzeFrame(bitmap: Bitmap?): VisionAnalysisResult {
        if (bitmap == null || bitmap.isRecycled || bitmap.width < 32 || bitmap.height < 32) {
            return VisionAnalysisResult()
        }
        return try {
            val w = bitmap.width.toFloat().coerceAtLeast(1f)
            val h = bitmap.height.toFloat().coerceAtLeast(1f)
            val image = InputImage.fromBitmap(bitmap, 0)

            // 1. Face Detection
            val faces = runCatching { faceDetector.process(image).await() }.getOrDefault(emptyList())
            val faceCount = faces.size
            val isSmiling = faces.any { (it.smilingProbability ?: 0f) >= 0.45f }

            // 2. 400-Class Image Labeling
            val labels = runCatching { imageLabeler.process(image).await() }.getOrDefault(emptyList())

            // 3. Object Detection (Primary Subject Bounding Box -> focusX / focusY!)
            val objects = runCatching { objectDetector.process(image).await() }.getOrDefault(emptyList())
            val primaryBox = when {
                faces.isNotEmpty() -> faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }?.boundingBox
                objects.isNotEmpty() -> objects.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }?.boundingBox
                else -> null
            }
            val focusX = primaryBox?.let { (it.exactCenterX() / w).coerceIn(0.08f, 0.92f) } ?: 0.5f
            val focusY = primaryBox?.let { (it.exactCenterY() / h).coerceIn(0.08f, 0.92f) } ?: 0.5f

            // 4. Offline Chinese / Japanese / English Sign OCR (extract clean landmark/shop text <= 8 chars!)
            var signText = ""
            val ocrTextCn = runCatching { chineseOcr.process(image).await().text }.getOrDefault("")
            val ocrRaw = if (ocrTextCn.isNotBlank()) ocrTextCn else {
                runCatching { japaneseOcr.process(image).await().text }.getOrDefault("")
            }
            if (ocrRaw.isNotBlank()) {
                val cleaned = ocrRaw.lines()
                    .map { it.trim().replace(Regex("[^\\p{L}\\p{N}\\s]"), "") }
                    .firstOrNull { it.length in 2..10 && !it.all { ch -> ch.isDigit() } }
                if (cleaned != null) signText = cleaned.take(8)
            }

            // 5. Offline Human Pose Detection (only run when people/faces likely present to save battery!)
            var hasActionPose = false
            if (faceCount > 0 || labels.any { lbl -> PEOPLE_KEYWORDS.any { lbl.text.lowercase(Locale.US).contains(it) } }) {
                val pose = runCatching { poseDetector.process(image).await() }.getOrNull()
                if (pose != null) {
                    val lShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
                    val rShoulder = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
                    val lWrist = pose.getPoseLandmark(PoseLandmark.LEFT_WRIST)
                    val rWrist = pose.getPoseLandmark(PoseLandmark.RIGHT_WRIST)
                    val raisedLeft = lShoulder != null && lWrist != null && lWrist.position.y < lShoulder.position.y
                    val raisedRight = rShoulder != null && rWrist != null && rWrist.position.y < rShoulder.position.y
                    val wideArms = lShoulder != null && rShoulder != null && lWrist != null && rWrist != null &&
                        abs(lWrist.position.x - rWrist.position.x) > abs(lShoulder.position.x - rShoulder.position.x) * 1.9f
                    hasActionPose = raisedLeft || raisedRight || wideArms
                }
            }

            // 6. Classify Primary Subject Type
            var foodScore = 0f
            var peopleScore = if (faceCount > 0) 0.95f else 0f
            var archScore = if (signText.isNotBlank()) 0.72f else 0f
            var natureScore = 0f
            var ambientScore = 0f

            val labelTexts = labels.sortedByDescending { it.confidence }.map { it.text }
            for (lbl in labels) {
                val lower = lbl.text.lowercase(Locale.US)
                val conf = lbl.confidence
                if (FOOD_KEYWORDS.any { lower.contains(it) }) foodScore = maxOf(foodScore, conf)
                if (PEOPLE_KEYWORDS.any { lower.contains(it) }) peopleScore = maxOf(peopleScore, conf * 0.85f)
                if (ARCH_OBJECT_KEYWORDS.any { lower.contains(it) }) archScore = maxOf(archScore, conf)
                if (NATURE_KEYWORDS.any { lower.contains(it) }) natureScore = maxOf(natureScore, conf)
                if (AMBIENT_KEYWORDS.any { lower.contains(it) }) ambientScore = maxOf(ambientScore, conf)
            }

            val (subject, conf, hint) = when {
                foodScore >= 0.62f && faceCount == 0 ->
                    Triple(SubjectType.FOOD_SHOP, foodScore, "美食")
                faceCount > 0 ->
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
                foodScore >= 0.52f ->
                    Triple(SubjectType.FOOD_SHOP, foodScore, "美食")
                archScore >= natureScore && archScore >= peopleScore && archScore >= 0.52f ->
                    Triple(SubjectType.ARCHITECTURE_LANDMARK, archScore, if (signText.isNotBlank()) "🪧$signText" else "建築設施")
                natureScore >= peopleScore && natureScore >= 0.52f ->
                    Triple(SubjectType.NATURE_SCENERY, natureScore, "山海自然")
                peopleScore >= 0.65f ->
                    Triple(SubjectType.PEOPLE_INTERACTION, peopleScore, if (hasActionPose) "人物動作" else "人物")
                ambientScore >= 0.50f ->
                    Triple(SubjectType.AMBIENT_BROLL, ambientScore, "空景")
                labels.isNotEmpty() || objects.isNotEmpty() ->
                    Triple(SubjectType.ARCHITECTURE_LANDMARK, maxOf(labels.firstOrNull()?.confidence ?: 0.58f, 0.58f), "實景主體")
                else ->
                    Triple(SubjectType.AMBIENT_BROLL, 0.45f, "")
            }

            // 7. Photographic Aesthetic Composition Score (Rule-of-Thirds + Center Symmetry + Subject Balance)
            val distThirdX = min(abs(focusX - 0.333f), min(abs(focusX - 0.667f), abs(focusX - 0.50f)))
            val distThirdY = min(abs(focusY - 0.333f), min(abs(focusY - 0.667f), abs(focusY - 0.50f)))
            val ruleOfThirdsBonus = ((0.22f - (distThirdX + distThirdY) * 0.5f).coerceIn(0f, 0.22f)) / 0.22f * 0.22f
            val boxAreaFrac = primaryBox?.let { (it.width() * it.height()) / (w * h) } ?: 0.25f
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
                rawLabels = labelTexts.take(5),
                subjectType = subject,
                subjectConfidence = conf,
                tagHint = hint,
                focusX = focusX,
                focusY = focusY,
                detectedSignText = signText,
                hasActionPose = hasActionPose,
                aestheticScore = aestheticScore
            )
        } catch (_: Exception) {
            VisionAnalysisResult()
        }
    }
}
