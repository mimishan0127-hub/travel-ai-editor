package com.travelaieditor.nativeapp.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode as VisionRunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * v8.0 On-Device Neural Network Suite (100% Offline, Real Bundled Weights + Phase-Serialized RAM Release):
 * 1. YAMNet (models/yamnet.tflite) -> 521-class audio event detection (Laughter, Speech, Ocean, Wind, Food/Dishes, Music)
 * 2. Hand Landmarker (models/hand_landmarker.task) -> 21-point hand tracking for craft/food/stamp action-hold envelope!
 * 3. MobileNetV3 Image Embedder (models/mobilenet_v3_large.tflite) -> True neural semantic embeddings for dedup & scene-split!
 * 4. Silero VAD (models/silero_vad.onnx) -> Neural speech & vocal lyric boundary detection!
 * 5. Depth Anything V2 Small (models/depth_anything_v2_small.onnx, if bundled) -> True monocular depth map for shot scale!
 */
object OnDeviceNeuralSuite {

    data class YamnetResult(
        val topLabels: List<Pair<String, Float>> = emptyList(),
        val hasLaughter: Boolean = false,
        val hasSpeech: Boolean = false,
        val hasNature: Boolean = false,
        val hasWind: Boolean = false,
        val hasCrowdOrFood: Boolean = false,
        val hasApplauseCheer: Boolean = false,
        val hasTempleBell: Boolean = false,
        val hasTrainRail: Boolean = false,
        val musicGenreHint: String = "" // "acoustic" | "rock_drum" | "edm_beat" | "vocal_pop"
    )

    data class VadScanResult(
        val meanProb: Float = 0f,
        val maxProb: Float = 0f,
        val activeRatio: Float = 0f,
        val speechAtTail: Boolean = false
    )

    data class PoseActionResult(
        val hasBodyPose: Boolean = false,
        val bodyCenterX: Float = 0.5f,
        val bodyCenterY: Float = 0.5f,
        val bodyTopY: Float = 0.2f,
        val isRaisedArmsOrAction: Boolean = false,
        val isBackViewLikely: Boolean = false
    )

    data class SubjectSegmentResult(
        val usedSegmenter: Boolean = false,
        val subjectAreaRatio: Float = 0f,
        val subjectCenterX: Float = 0.5f,
        val subjectTopY: Float = 0.25f,
        val isBacklitDarkSubject: Boolean = false
    )

    data class HandActionResult(
        val handCount: Int = 0,
        val centerX: Float = 0.5f,
        val centerY: Float = 0.5f,
        val spreadRatio: Float = 0f // larger = open display hand (holding Daruma/food), smaller = tight grip/pinch
    )

    data class DepthOnnxResult(
        val shallowDepthScore: Float = 0.5f,
        val isForegroundWipe: Boolean = false,
        val usedOnnxModel: Boolean = false,
        val depthFocusX: Float = 0.5f,
        val depthFocusY: Float = 0.5f,
        val nearAreaRatio: Float = 0.25f
    )

    data class FaceExpressionResult(
        val hasFace: Boolean = false,
        val smileScore: Float = 0f,
        val blinkScore: Float = 0f,
        val mouthOpenScore: Float = 0f,
        val isGenuineSmile: Boolean = false,
        val isEyesClosed: Boolean = false,
        val expressionLabel: String = "",
        val headYawDeg: Float = 0f,
        val faceTopY: Float = 0.22f,
        val faceCenterX: Float = 0.5f,
        val isWowSurprise: Boolean = false
    )

    data class ClipConceptEntry(
        val subTag: String,
        val subjectName: String,
        val descZh: String,
        val vec: FloatArray
    )

    data class ClipZeroShotResult(
        val topSubTag: String = "",
        val topSubjectName: String = "",
        val topDescZh: String = "",
        val topConfidence: Float = 0f,
        val top3Summary: String = "",
        val usedClipModel: Boolean = false,
        val aestheticNetDelta: Float = 0f, // Positive aesthetic cosine - Negative defect cosine
        val criticNote: String = "",
        val clipSig64: List<Float> = emptyList()
    )

    data class NimaAestheticResult(
        val meanScore10: Float = 5.5f,
        val normalizedScore: Float = 0.55f,
        val usedNimaModel: Boolean = false,
        val dramaSpread: Float = 1.4f
    )

    @Volatile private var yamnetInterpreter: Interpreter? = null
    @Volatile private var nimaInterpreter: Interpreter? = null
    @Volatile private var faceLandmarker: FaceLandmarker? = null
    @Volatile private var handLandmarker: HandLandmarker? = null
    @Volatile private var poseLandmarker: PoseLandmarker? = null
    @Volatile private var imageSegmenter: ImageSegmenter? = null
    @Volatile private var imageEmbedder: ImageEmbedder? = null
    @Volatile private var ortEnv: OrtEnvironment? = null
    @Volatile private var sileroSession: OrtSession? = null
    @Volatile private var depthSession: OrtSession? = null
    @Volatile private var clipSession: OrtSession? = null
    @Volatile private var clipSession2: OrtSession? = null
    @Volatile private var clipConcepts: List<ClipConceptEntry>? = null
    private val clipPoolCounter = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * v18.1 Zero-Thrash Flagship Thread Budget:
     * With 4 parallel video workers on an 8-core flagship (Dimensity 9400 / Snapdragon 8 Elite),
     * 2 intra-op threads per ONNX session = 4 × 2 = 8 threads (100% core saturation, ZERO context-switch thrashing!).
     * Transformer models (MobileCLIP2 / DepthAnything) run strictly on CPU ALL_OPT (XNNPACK/NEON) to avoid
     * Android NNAPI graph-fragmentation NPU<->CPU copy ping-pong!
     */
    private fun flagshipThreadCount(): Int =
        (Runtime.getRuntime().availableProcessors() / 4).coerceIn(2, 3)

    private fun createFlagshipOrtSession(env: OrtEnvironment, modelBytes: ByteArray, tryNnapi: Boolean = false): OrtSession {
        if (tryNnapi && android.os.Build.VERSION.SDK_INT >= 29) {
            val nnapiSess = runCatching {
                OrtSession.SessionOptions().use { opts ->
                    opts.setIntraOpNumThreads(flagshipThreadCount())
                    opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    opts.addNnapi(java.util.EnumSet.of(ai.onnxruntime.providers.NNAPIFlags.USE_FP16))
                    env.createSession(modelBytes, opts)
                }
            }.getOrNull()
            if (nnapiSess != null) return nnapiSess
        }
        return OrtSession.SessionOptions().use { cpuOpts ->
            cpuOpts.setIntraOpNumThreads(flagshipThreadCount())
            cpuOpts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            env.createSession(modelBytes, cpuOpts)
        }
    }

    private fun assetExists(context: Context, path: String): Boolean {
        return try {
            context.assets.open(path).use { true }
        } catch (_: Exception) {
            false
        }
    }

    // ==================== 1. YAMNet 521-Class Audio Neural Network (Native TFLite — Zero MediaPipe .so Collision!) ====================
    @Synchronized
    private fun getYamnet(context: Context): Interpreter? {
        if (yamnetInterpreter != null) return yamnetInterpreter
        return try {
            val bytes = context.assets.open("models/yamnet.tflite").use { it.readBytes() }
            val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buf.put(bytes)
            buf.rewind()
            val opts = Interpreter.Options().apply {
                setNumThreads(flagshipThreadCount())
                setUseXNNPACK(true)
            }
            yamnetInterpreter = Interpreter(buf, opts)
            yamnetInterpreter
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("yamnet", e.message ?: "tflite init failed")
            null
        }
    }

    fun classifyAudioYamnet(context: Context, pcmFloat16k: FloatArray, sampleRate: Int = 16000): YamnetResult {
        if (pcmFloat16k.size < 1600) return YamnetResult()
        val t0 = System.currentTimeMillis()
        val interp = getYamnet(context) ?: return YamnetResult()
        return try {
            // v13.0 Multi-Window YAMNet Scan (evaluates up to 3 windows across Start/Middle/Tail of buffer!)
            val winSize = 15600
            val outShape = interp.getOutputTensor(0).shape()
            val numClasses = outShape.lastOrNull()?.coerceAtLeast(1) ?: 521
            val numFrames = if (outShape.size >= 2) outShape[0].coerceAtLeast(1) else 1
            val avg = FloatArray(numClasses)
            val offsets = when {
                pcmFloat16k.size >= winSize * 3 -> listOf(0, pcmFloat16k.size / 2 - winSize / 2, pcmFloat16k.size - winSize)
                pcmFloat16k.size >= winSize * 2 -> listOf(0, pcmFloat16k.size - winSize)
                else -> listOf(0)
            }
            val input = FloatArray(winSize)
            val scores = Array(numFrames) { FloatArray(numClasses) }
            for (off in offsets) {
                input.fill(0f)
                val copyLen = min(winSize, pcmFloat16k.size - off)
                if (copyLen > 0) System.arraycopy(pcmFloat16k, off, input, 0, copyLen)
                synchronized(interp) {
                    if (interp.getInputTensor(0).shape().size == 1) {
                        interp.run(input, scores)
                    } else {
                        interp.run(arrayOf(input), scores)
                    }
                }
                val scale = 1f / (numFrames * offsets.size)
                for (f in 0 until numFrames) {
                    for (c in 0 until numClasses) avg[c] += scores[f][c] * scale
                }
            }

            fun maxIdx(vararg idxs: Int): Float = idxs.filter { it in avg.indices }.maxOfOrNull { avg[it] } ?: 0f
            val speechScore = maxIdx(0, 1, 2, 3)
            val laughScore = maxIdx(13, 14, 15, 16, 17, 18, 63, 64)
            val applauseScore = maxIdx(56, 57, 58, 59, 60, 61, 62)
            val crowdFoodScore = maxIdx(65, 66, 67, 358, 359, 360, 361, 369, 370)
            val natureScore = maxIdx(106, 107, 283, 284, 285, 286, 287, 288, 289, 290, 291)
            val windScore = maxIdx(280, 281, 282)
            val templeBellScore = maxIdx(194, 195, 196, 197, 198, 199, 200)
            val trainRailScore = maxIdx(325, 326, 327, 328, 329, 330)
            val musicScore = maxIdx(132, 133, 134, 137)
            val singingScore = maxIdx(24, 25, 26, 27, 135, 136)
            val acousticScore = maxIdx(138, 139, 140, 148, 149, 150)
            val drumRockScore = maxIdx(156, 157, 158, 159, 160, 212, 213)
            val edmScore = maxIdx(180, 181, 247, 248, 249, 250)

            val genreHint = when {
                edmScore >= 0.14f && edmScore >= acousticScore -> "edm_beat"
                drumRockScore >= 0.15f && drumRockScore > acousticScore -> "rock_drum"
                singingScore >= 0.14f -> "vocal_pop"
                acousticScore >= 0.12f -> "acoustic"
                else -> ""
            }

            val top = listOf(
                "speech" to speechScore,
                "laughter" to laughScore,
                "applause" to applauseScore,
                "crowd_food" to crowdFoodScore,
                "nature_water" to natureScore,
                "temple_bell" to templeBellScore,
                "train_rail" to trainRailScore,
                "wind" to windScore,
                "music" to musicScore
            ).filter { it.second >= 0.08f }.sortedByDescending { it.second }.take(4)

            val hasLaughter = laughScore >= 0.15f || applauseScore >= 0.22f
            val hasSpeech = speechScore >= 0.21f
            val hasNature = natureScore >= 0.17f
            val hasWind = windScore >= 0.28f
            val hasCrowdFood = crowdFoodScore >= 0.15f
            val hasApplause = applauseScore >= 0.18f
            val hasBell = templeBellScore >= 0.15f
            val hasTrain = trainRailScore >= 0.18f

            val hint = top.take(2).joinToString(", ") { "${it.first}(${(it.second * 100).toInt()}%)" }.ifBlank { "clean" }
            AiRuntimeTelemetry.recordSuccess("yamnet", System.currentTimeMillis() - t0, hint)
            YamnetResult(top, hasLaughter, hasSpeech, hasNature, hasWind, hasCrowdFood, hasApplause, hasBell, hasTrain, genreHint)
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("yamnet", e.message ?: "tflite infer error")
            YamnetResult()
        }
    }

    // ==================== 2. MediaPipe Hand Landmarker (21-Point Hand Tracking) ====================
    @Synchronized
    private fun getHandLandmarker(context: Context): HandLandmarker? {
        if (handLandmarker != null) return handLandmarker
        return try {
            val opts = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/hand_landmarker.task").build())
                .setRunningMode(VisionRunningMode.IMAGE)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.45f)
                .build()
            handLandmarker = HandLandmarker.createFromOptions(context.applicationContext, opts)
            handLandmarker
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("hand", e.message ?: "init failed")
            null
        }
    }

    fun detectHandAction(context: Context, bmp: Bitmap): HandActionResult {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return HandActionResult()
        val t0 = System.currentTimeMillis()
        val hl = getHandLandmarker(context) ?: return HandActionResult()
        return try {
            val mpImage = BitmapImageBuilder(bmp).build()
            val res = synchronized(hl) { hl.detect(mpImage) }
            val hands = res.landmarks()
            if (hands.isEmpty()) {
                AiRuntimeTelemetry.recordSuccess("hand", System.currentTimeMillis() - t0, "0隻手")
                return HandActionResult(0)
            }
            var cx = 0f; var cy = 0f; var pts = 0
            var minX = 1f; var maxX = 0f; var minY = 1f; var maxY = 0f
            hands.forEach { lmList ->
                lmList.forEach { lm ->
                    cx += lm.x(); cy += lm.y(); pts++
                    minX = min(minX, lm.x()); maxX = max(maxX, lm.x())
                    minY = min(minY, lm.y()); maxY = max(maxY, lm.y())
                }
            }
            val spread = ((maxX - minX) * (maxY - minY)).coerceIn(0f, 1f)
            AiRuntimeTelemetry.recordSuccess("hand", System.currentTimeMillis() - t0, "偵測到 ${hands.size} 隻手(動作區)")
            HandActionResult(
                handCount = hands.size,
                centerX = if (pts > 0) (cx / pts).coerceIn(0f, 1f) else 0.5f,
                centerY = if (pts > 0) (cy / pts).coerceIn(0f, 1f) else 0.5f,
                spreadRatio = spread
            )
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("hand", e.message ?: "infer error")
            HandActionResult()
        }
    }

    // ==================== 3. MobileNetV3 Neural Semantic Image Embedder ====================
    @Synchronized
    private fun getImageEmbedder(context: Context): ImageEmbedder? {
        if (imageEmbedder != null) return imageEmbedder
        return try {
            val opts = ImageEmbedder.ImageEmbedderOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/mobilenet_v3_large.tflite").build())
                .setRunningMode(VisionRunningMode.IMAGE)
                .setL2Normalize(true)
                .build()
            imageEmbedder = ImageEmbedder.createFromOptions(context.applicationContext, opts)
            imageEmbedder
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("embedder", e.message ?: "init failed")
            null
        }
    }

    /** Extracts a true L2-normalized 64-dim neural semantic vector from MobileNetV3-Large! */
    fun extractNeuralEmbedding(context: Context, bmp: Bitmap): List<Float> {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return emptyList()
        val t0 = System.currentTimeMillis()
        val emb = getImageEmbedder(context) ?: return emptyList()
        return try {
            val mpImage = BitmapImageBuilder(bmp).build()
            val res = synchronized(emb) { emb.embed(mpImage) }
            val raw = res.embeddingResult().embeddings().firstOrNull()?.floatEmbedding() ?: return emptyList()
            if (raw.isEmpty()) return emptyList()
            // Down-project 1024-dim neural vector into 64-dim L2-normalized semantic signature (compact & fast cosine!)
            val outDims = 64
            val bucket = max(1, raw.size / outDims)
            val compact = FloatArray(outDims)
            var normSq = 1e-6f
            for (d in 0 until outDims) {
                var sum = 0f
                val start = d * bucket
                val end = min(raw.size, start + bucket)
                for (k in start until end) sum += raw[k]
                val v = sum / max(1, end - start)
                compact[d] = v
                normSq += v * v
            }
            val invNorm = 1f / sqrt(normSq)
            val vec = List(outDims) { i -> compact[i] * invNorm }
            AiRuntimeTelemetry.recordSuccess("embedder", System.currentTimeMillis() - t0, "${raw.size}D→64D 語意向量")
            vec
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("embedder", e.message ?: "infer error")
            emptyList()
        }
    }

    // ==================== 4. Silero VAD (ONNX Runtime) ====================
    @Synchronized
    private fun getSileroSession(context: Context): OrtSession? {
        if (sileroSession != null) return sileroSession
        return try {
            if (!assetExists(context, "models/silero_vad.onnx")) return null
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val bytes = context.assets.open("models/silero_vad.onnx").use { it.readBytes() }
            sileroSession = createFlagshipOrtSession(env, bytes, tryNnapi = false)
            sileroSession
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("silero_vad", e.message ?: "init failed")
            null
        }
    }

    /** Computes neural voice/lyric probability (0..1) on a 512-sample (32ms @ 16kHz) audio window! */
    fun estimateSpeechProbVad(context: Context, pcm16k512: FloatArray): Float? {
        if (pcm16k512.size < 512) return null
        val t0 = System.currentTimeMillis()
        val session = getSileroSession(context) ?: return null
        val env = ortEnv ?: return null
        return try {
            val inputNames = session.inputNames
            val inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(pcm16k512, 0, 512), longArrayOf(1, 512))
            val srTensor = OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(longArrayOf(16000L)), longArrayOf(1))
            val inputs = mutableMapOf<String, OnnxTensor>()
            inputs["input"] = inTensor
            if ("sr" in inputNames) inputs["sr"] = srTensor
            var stateTensor: OnnxTensor? = null
            var hTensor: OnnxTensor? = null
            var cTensor: OnnxTensor? = null
            if ("state" in inputNames) {
                // Silero VAD v5 signature: state [2, 1, 128]
                stateTensor = OnnxTensor.createTensor(env, FloatBuffer.allocate(2 * 1 * 128), longArrayOf(2, 1, 128))
                inputs["state"] = stateTensor
            } else if ("h" in inputNames && "c" in inputNames) {
                // Silero VAD v4 signature: h/c [2, 1, 64]
                hTensor = OnnxTensor.createTensor(env, FloatBuffer.allocate(2 * 1 * 64), longArrayOf(2, 1, 64))
                cTensor = OnnxTensor.createTensor(env, FloatBuffer.allocate(2 * 1 * 64), longArrayOf(2, 1, 64))
                inputs["h"] = hTensor
                inputs["c"] = cTensor
            }
            val prob = try {
                synchronized(session) {
                    session.run(inputs).use { out ->
                        val rawOut = out[0].value
                        when (rawOut) {
                            is Array<*> -> (rawOut[0] as? FloatArray)?.firstOrNull() ?: 0f
                            is FloatArray -> rawOut.firstOrNull() ?: 0f
                            else -> 0f
                        }
                    }
                }.coerceIn(0f, 1f)
            } finally {
                runCatching { inTensor.close() }
                runCatching { srTensor.close() }
                runCatching { stateTensor?.close() }
                runCatching { hTensor?.close() }
                runCatching { cTensor?.close() }
            }
            AiRuntimeTelemetry.recordSuccess("silero_vad", System.currentTimeMillis() - t0, "人聲機率 ${(prob * 100).toInt()}%")
            prob
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordFallback("silero_vad", e.message ?: "fallback")
            null
        }
    }

    /**
     * v20.0 Stateful Continuous Silero VAD Scanner:
     * Feeds sequential 512-sample (32ms) chunks while preserving Silero RNN state (v5 state / v4 h,c)
     * across consecutive frames so continuous speech & end-of-sentence dialogue are accurately tracked!
     */
    fun scanContinuousSpeechVad(context: Context, pcm16k: FloatArray): VadScanResult {
        if (pcm16k.size < 512) return VadScanResult()
        val session = getSileroSession(context) ?: return VadScanResult()
        val env = ortEnv ?: return VadScanResult()
        val totalChunks = (pcm16k.size / 512).coerceIn(1, 64)
        val chunkStride = max(1, (pcm16k.size / 512) / totalChunks)
        var sum = 0f
        var maxP = 0f
        var active = 0
        var tailActive = false
        val win = FloatArray(512)
        val inputNames = session.inputNames
        val isV5 = "state" in inputNames
        val isV4 = !isV5 && "h" in inputNames && "c" in inputNames
        var stateArr = FloatArray(2 * 1 * 128)
        var hArr = FloatArray(2 * 1 * 64)
        var cArr = FloatArray(2 * 1 * 64)

        fun flattenTo(raw: Any?, dst: FloatArray) {
            var idx = 0
            fun rec(a: Any?) {
                if (idx >= dst.size || a == null) return
                when (a) {
                    is FloatArray -> {
                        val n = min(a.size, dst.size - idx)
                        System.arraycopy(a, 0, dst, idx, n)
                        idx += n
                    }
                    is Array<*> -> for (el in a) rec(el)
                }
            }
            rec(raw)
        }

        val t0 = System.currentTimeMillis()
        try {
            synchronized(session) {
                for (w in 0 until totalChunks) {
                    val start = (w * chunkStride * 512).coerceAtMost(pcm16k.size - 512)
                    System.arraycopy(pcm16k, start, win, 0, 512)
                    val inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(win, 0, 512), longArrayOf(1, 512))
                    val srTensor = OnnxTensor.createTensor(env, java.nio.LongBuffer.wrap(longArrayOf(16000L)), longArrayOf(1))
                    var stTensor: OnnxTensor? = null
                    var hTensor: OnnxTensor? = null
                    var cTensor: OnnxTensor? = null
                    try {
                        val inputs = mutableMapOf<String, OnnxTensor>("input" to inTensor)
                        if ("sr" in inputNames) inputs["sr"] = srTensor
                        if (isV5) {
                            stTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(stateArr), longArrayOf(2, 1, 128))
                            inputs["state"] = stTensor
                        } else if (isV4) {
                            hTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(hArr), longArrayOf(2, 1, 64))
                            cTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(cArr), longArrayOf(2, 1, 64))
                            inputs["h"] = hTensor
                            inputs["c"] = cTensor
                        }
                        session.run(inputs).use { out ->
                            val rawOut = out[0].value
                            val p = when (rawOut) {
                                is Array<*> -> (rawOut[0] as? FloatArray)?.firstOrNull() ?: 0f
                                is FloatArray -> rawOut.firstOrNull() ?: 0f
                                else -> 0f
                            }.coerceIn(0f, 1f)
                            if (isV5 && out.size() >= 2) flattenTo(out[1].value, stateArr)
                            else if (isV4 && out.size() >= 3) {
                                flattenTo(out[1].value, hArr)
                                flattenTo(out[2].value, cArr)
                            }
                            sum += p
                            if (p > maxP) maxP = p
                            if (p >= 0.48f) {
                                active++
                                if (w >= totalChunks - 3) tailActive = true
                            }
                        }
                    } finally {
                        runCatching { inTensor.close() }
                        runCatching { srTensor.close() }
                        runCatching { stTensor?.close() }
                        runCatching { hTensor?.close() }
                        runCatching { cTensor?.close() }
                    }
                }
            }
            AiRuntimeTelemetry.recordSuccess("silero_vad", System.currentTimeMillis() - t0, "連續人聲 ${(maxP * 100).toInt()}%")
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordFallback("silero_vad", e.message ?: "fallback")
        }
        return VadScanResult(
            meanProb = sum / totalChunks,
            maxProb = maxP,
            activeRatio = active.toFloat() / totalChunks,
            speechAtTail = tailActive
        )
    }

    // ==================== 5. Depth Anything V2 Small (ONNX Runtime, Optional Bundled) ====================
    @Synchronized
    private fun getDepthSession(context: Context): OrtSession? {
        if (depthSession != null) return depthSession
        return try {
            if (!assetExists(context, "models/depth_anything_v2_small.onnx")) {
                AiRuntimeTelemetry.recordFallback("depth", "改用空間景深物理引擎")
                return null
            }
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val bytes = context.assets.open("models/depth_anything_v2_small.onnx").use { it.readBytes() }
            depthSession = createFlagshipOrtSession(env, bytes, tryNnapi = false)
            depthSession
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordFallback("depth", e.message ?: "fallback")
            null
        }
    }

    fun estimateDepthOnnx(context: Context, bmp: Bitmap): DepthOnnxResult {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return DepthOnnxResult()
        val t0 = System.currentTimeMillis()
        val session = getDepthSession(context) ?: return DepthOnnxResult()
        val env = ortEnv ?: return DepthOnnxResult()
        return try {
            val sz = 224
            val scaled = Bitmap.createScaledBitmap(bmp, sz, sz, true)
            val pixels = IntArray(sz * sz)
            scaled.getPixels(pixels, 0, sz, 0, 0, sz, sz)
            if (scaled != bmp) scaled.recycle()

            val buf = FloatBuffer.allocate(3 * sz * sz)
            val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
            val std = floatArrayOf(0.229f, 0.224f, 0.225f)
            for (c in 0..2) {
                for (i in pixels.indices) {
                    val px = pixels[i]
                    val v = when (c) {
                        0 -> ((px shr 16) and 0xFF) / 255f
                        1 -> ((px shr 8) and 0xFF) / 255f
                        else -> (px and 0xFF) / 255f
                    }
                    buf.put((v - mean[c]) / std[c])
                }
            }
            buf.rewind()
            val inputName = session.inputNames.first()
            val tensor = OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, sz.toLong(), sz.toLong()))
            val flat = synchronized(session) {
                session.run(mapOf(inputName to tensor)).use { out ->
                    extractFloatGrid(out[0].value)
                }
            }
            val depthResult = run {
                if (flat.isEmpty()) DepthOnnxResult()
                else {
                    val minD = flat.minOrNull() ?: 0f
                    val maxD = flat.maxOrNull() ?: 1f
                    val range = (maxD - minD).coerceAtLeast(1e-4f)
                    val side = sqrt(flat.size.toDouble()).toInt().coerceAtLeast(1)
                    // v8.1 Calibrated Horizontal-Midband Depth Contrast (ignores top sky & bottom ground!)
                    // Compares center subject [32%..68% X, 32%..68% Y] vs same-height left/right background flanks!
                    var cSum = 0f; var cCnt = 0
                    var bSum = 0f; var bCnt = 0
                    var nearCnt = 0
                    var fgWeightSum = 0f; var fgWeightedX = 0f; var fgWeightedY = 0f
                    val yLo = (side * 0.30f).toInt()
                    val yHi = (side * 0.70f).toInt()
                    for (y in 0 until side) {
                        for (x in 0 until side) {
                            val idx = y * side + x
                            if (idx >= flat.size) break
                            val norm = (flat[idx] - minD) / range
                            if (norm >= 0.72f) {
                                if (norm >= 0.80f) nearCnt++
                                val w = norm - 0.65f
                                fgWeightSum += w
                                fgWeightedX += (x.toFloat() / side) * w
                                fgWeightedY += (y.toFloat() / side) * w
                            }
                            if (y in yLo..yHi) {
                                if (x in (side * 0.32f).toInt()..(side * 0.68f).toInt()) {
                                    cSum += norm; cCnt++
                                } else if (x <= (side * 0.22f).toInt() || x >= (side * 0.78f).toInt()) {
                                    bSum += norm; bCnt++
                                }
                            }
                        }
                    }
                    val cAvg = if (cCnt > 0) cSum / cCnt else 0.5f
                    val bAvg = if (bCnt > 0) bSum / bCnt else 0.5f
                    val shallow = (0.45f + (cAvg - bAvg) * 1.15f).coerceIn(0.12f, 0.96f)
                    val nearRatio = nearCnt.toFloat() / flat.size.coerceAtLeast(1)
                    val fgWipe = nearRatio >= 0.70f
                    val dFx = if (fgWeightSum > 1e-3f) (fgWeightedX / fgWeightSum).coerceIn(0.15f, 0.85f) else 0.5f
                    val dFy = if (fgWeightSum > 1e-3f) (fgWeightedY / fgWeightSum).coerceIn(0.15f, 0.85f) else 0.5f
                    AiRuntimeTelemetry.recordSuccess("depth", System.currentTimeMillis() - t0, "景深 ${(shallow * 100).toInt()}% · 重心X=${"%.2f".format(dFx)}")
                    DepthOnnxResult(shallow, fgWipe, true, dFx, dFy, nearRatio)
                }
            }
            tensor.close()
            depthResult
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordFallback("depth", e.message ?: "infer fallback")
            DepthOnnxResult()
        }
    }

    private fun extractFloatGrid(value: Any?): FloatArray {
        return when (value) {
            is FloatArray -> value
            is Array<*> -> {
                val list = mutableListOf<Float>()
                fun flatten(obj: Any?) {
                    when (obj) {
                        is FloatArray -> obj.forEach { list.add(it) }
                        is Array<*> -> obj.forEach { flatten(it) }
                    }
                }
                flatten(value)
                list.toFloatArray()
            }
            else -> FloatArray(0)
        }
    }

    // ==================== 6. MediaPipe Face Landmarker (52-Dim Micro-Expression Blendshapes) ====================
    @Synchronized
    private fun getFaceLandmarker(context: Context): FaceLandmarker? {
        if (faceLandmarker != null) return faceLandmarker
        if (!assetExists(context, "models/face_landmarker.task")) return null
        return try {
            val opts = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/face_landmarker.task").build())
                .setRunningMode(VisionRunningMode.IMAGE)
                .setNumFaces(2)
                .setOutputFaceBlendshapes(true)
                .setMinFaceDetectionConfidence(0.45f)
                .build()
            faceLandmarker = FaceLandmarker.createFromOptions(context.applicationContext, opts)
            faceLandmarker
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("face_expr", e.message ?: "init failed")
            null
        }
    }

    fun detectFaceExpression(context: Context, bmp: Bitmap): FaceExpressionResult {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return FaceExpressionResult()
        val t0 = System.currentTimeMillis()
        val fl = getFaceLandmarker(context) ?: return FaceExpressionResult()
        return try {
            val mpImg = BitmapImageBuilder(bmp).build()
            val res = synchronized(fl) { fl.detect(mpImg) }
            val blendOpt = res.faceBlendshapes()
            if (!blendOpt.isPresent || blendOpt.get().isEmpty()) {
                AiRuntimeTelemetry.recordSuccess("face_expr", System.currentTimeMillis() - t0, "無人臉微表情")
                return FaceExpressionResult(hasFace = false)
            }
            var bestSmile = 0f; var maxBlink = 0f; var maxJaw = 0f; var maxCheek = 0f; var maxBrowUp = 0f
            blendOpt.get().forEach { cats ->
                val map = cats.associate { it.categoryName() to it.score() }
                val sm = ((map["mouthSmileLeft"] ?: 0f) + (map["mouthSmileRight"] ?: 0f)) * 0.5f
                val bl = ((map["eyeBlinkLeft"] ?: 0f) + (map["eyeBlinkRight"] ?: 0f)) * 0.5f
                val jw = map["jawOpen"] ?: 0f
                val ck = ((map["cheekSquintLeft"] ?: 0f) + (map["cheekSquintRight"] ?: 0f)) * 0.5f
                val br = map["browInnerUp"] ?: 0f
                if (sm > bestSmile) bestSmile = sm
                if (bl > maxBlink) maxBlink = bl
                if (jw > maxJaw) maxJaw = jw
                if (ck > maxCheek) maxCheek = ck
                if (br > maxBrowUp) maxBrowUp = br
            }
            // v13.0 Extract real 3D Head Pose Yaw + Face Top/Center for Eye-Line Match & Title Safe Zone!
            var yawDeg = 0f
            var faceTopY = 0.22f
            var faceCenterX = 0.5f
            val lms = res.faceLandmarks()
            if (lms.isNotEmpty() && lms[0].size > 454) {
                val face0 = lms[0]
                val nose = face0[1]
                val leftCheek = face0[234]
                val rightCheek = face0[454]
                val forehead = face0[10]
                val span = (rightCheek.x() - leftCheek.x()).coerceAtLeast(0.04f)
                val noseRel = ((nose.x() - leftCheek.x()) / span) - 0.5f
                yawDeg = (noseRel * 110f).coerceIn(-55f, 55f)
                faceTopY = forehead.y().coerceIn(0.02f, 0.85f)
                faceCenterX = nose.x().coerceIn(0.10f, 0.90f)
            }
            val genuineSmile = bestSmile >= 0.24f || (bestSmile >= 0.16f && maxCheek >= 0.16f)
            val wowSurprise = maxJaw >= 0.38f && maxBrowUp >= 0.28f && !genuineSmile
            val eyesClosed = maxBlink >= 0.62f && !genuineSmile
            val label = when {
                bestSmile >= 0.54f -> "😄 開懷大笑"
                genuineSmile -> "😊 真誠微笑"
                wowSurprise -> "🤩 驚喜讚嘆"
                eyesClosed -> "😑 閉眼避開"
                maxJaw >= 0.45f -> "😮 說話張嘴"
                else -> "🙂 自然神態"
            }
            AiRuntimeTelemetry.recordSuccess("face_expr", System.currentTimeMillis() - t0, "$label · Yaw=${yawDeg.toInt()}°")
            FaceExpressionResult(true, bestSmile, maxBlink, maxJaw, genuineSmile, eyesClosed, label, yawDeg, faceTopY, faceCenterX, wowSurprise)
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("face_expr", e.message ?: "infer error")
            FaceExpressionResult()
        }
    }

    // ==================== 7. MobileCLIP2-S0 Zero-Shot Global Scene Semantics (Thermal-Aware 2-Slot Pool) ====================
    @Synchronized
    private fun getClipSessionAndBank(context: Context): Pair<OrtSession, List<ClipConceptEntry>>? {
        val curB = clipConcepts
        val curS1 = clipSession
        val curS2 = clipSession2
        val isWarm = try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
                (pm?.currentThermalStatus ?: 0) >= android.os.PowerManager.THERMAL_STATUS_MODERATE
        } catch (_: Exception) { false }

        if (curS1 != null && curB != null) {
            val chosen = if (!isWarm && curS2 != null && (clipPoolCounter.getAndIncrement() and 1) == 1) curS2 else curS1
            return chosen to curB
        }
        val flagshipDir = java.io.File(context.filesDir, "models")
        val flagshipModel = listOf("siglip2_base_vision.onnx", "mobileclip_s2_vision.onnx")
            .map { java.io.File(flagshipDir, it) }
            .firstOrNull { it.exists() && it.length() > 10_000_000L }
        val flagshipBin = java.io.File(flagshipDir, "clip_concepts_flagship.bin")
        val flagshipTsv = java.io.File(flagshipDir, "clip_concepts_flagship.tsv")
        val useFlagship = flagshipModel != null && flagshipBin.exists() && flagshipTsv.exists()
        if (!useFlagship && (!assetExists(context, "models/mobileclip_s0_vision.onnx") || !assetExists(context, "models/clip_concepts.bin"))) return null
        return try {
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val modelBytes = if (useFlagship && flagshipModel != null) {
                flagshipModel.readBytes()
            } else {
                context.assets.open("models/mobileclip_s0_vision.onnx").use { it.readBytes() }
            }
            val sess1 = createFlagshipOrtSession(env, modelBytes, tryNnapi = false)
            // v18.6 Thermal-Aware 2-Slot Pool: doubles 20-frame FP32 throughput on >= 8GB flagships while leaving 4 cores cool!
            val sess2 = if (Runtime.getRuntime().availableProcessors() >= 6) {
                runCatching { createFlagshipOrtSession(env, modelBytes, tryNnapi = false) }.getOrNull()
            } else null

            // Load pre-compiled concept vectors (flagship hot-swap OR bundled clip_concepts.bin + clip_concepts.tsv)
            val binBytes = if (useFlagship) flagshipBin.readBytes() else context.assets.open("models/clip_concepts.bin").use { it.readBytes() }
            val bb = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)
            val n = bb.int
            val dim = bb.int
            val tsvLines = if (useFlagship) flagshipTsv.readLines(Charsets.UTF_8) else context.assets.open("models/clip_concepts.tsv").bufferedReader(Charsets.UTF_8).readLines()
            val bank = ArrayList<ClipConceptEntry>(n)
            for (i in 0 until n) {
                val vec = FloatArray(dim) { bb.float }
                val parts = tsvLines.getOrNull(i)?.split("\t") ?: listOf("", "", "")
                bank.add(ClipConceptEntry(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" }, vec))
            }
            clipSession = sess1
            clipSession2 = sess2
            clipConcepts = bank
            sess1 to bank
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("mobileclip", e.message ?: "clip init failed")
            null
        }
    }

    // v12.0 + v23.0 Zero-Allocation ThreadLocal Tensor Buffers + Dual-Session Parallel Executor for 100% Full-Watch 20-Frame CLIP!
    private val clipPxBuf = ThreadLocal.withInitial { IntArray(256 * 256) }
    private val clipChwBuf = ThreadLocal.withInitial { FloatArray(3 * 256 * 256) }
    private val clipDualExec: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
        Thread(r, "clip-dual-worker").apply { isDaemon = true }
    }

    private fun extractClipEmbedding(sess: OrtSession, env: OrtEnvironment, bmp: Bitmap): FloatArray? {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return null
        val sz = 256
        // v25.0 Layer 15: Auto-strip top/bottom black letterbox bars so AI never mistakes black bars for night sky!
        val activeBmp = run {
            val w = bmp.width; val h = bmp.height
            if (h >= 120 && w >= 120) {
                var topBar = 0; var botBar = h - 1
                val stepX = max(1, w / 16)
                while (topBar < h / 5) {
                    var sumL = 0
                    var x = 0
                    var cnt = 0
                    while (x < w) {
                        val c = bmp.getPixel(x, topBar)
                        sumL += ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)
                        x += stepX; cnt++
                    }
                    if (sumL / max(1, cnt * 3) > 14) break
                    topBar += 4
                }
                while (botBar > h - h / 5) {
                    var sumL = 0
                    var x = 0
                    var cnt = 0
                    while (x < w) {
                        val c = bmp.getPixel(x, botBar)
                        sumL += ((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)
                        x += stepX; cnt++
                    }
                    if (sumL / max(1, cnt * 3) > 14) break
                    botBar -= 4
                }
                val cropH = (botBar - topBar).coerceAtLeast(h / 2)
                if (topBar >= 8 || botBar <= h - 9) Bitmap.createBitmap(bmp, 0, topBar, w, cropH) else bmp
            } else bmp
        }
        val scaled = Bitmap.createScaledBitmap(activeBmp, sz, sz, true)
        if (activeBmp != bmp) activeBmp.recycle()
        val px = clipPxBuf.get() ?: IntArray(sz * sz)
        scaled.getPixels(px, 0, sz, 0, 0, sz, sz)
        if (scaled != bmp) scaled.recycle()

        val chw = clipChwBuf.get() ?: FloatArray(3 * sz * sz)
        val plane = sz * sz
        var lumaSum = 0f; var lumaSqSum = 0f; var satSum = 0f
        var minV = 1f; var maxV = 0f
        for (i in 0 until plane) {
            val c = px[i]
            val r = ((c shr 16) and 0xFF) / 255f
            val g = ((c shr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            chw[i] = r
            chw[plane + i] = g
            chw[2 * plane + i] = b
            if ((i and 15) == 0) {
                val y = 0.299f * r + 0.587f * g + 0.114f * b
                lumaSum += y; lumaSqSum += y * y
                val hi = max(r, max(g, b)); val lo = min(r, min(g, b))
                satSum += (hi - lo)
                if (y < minV) minV = y
                if (y > maxV) maxV = y
            }
        }
        // v25.0 Layer 19: DJI D-Log M / 10-bit HDR Auto Tone-Stretch (for AI analysis tensor ONLY, zero export impact!)
        val sampleN = max(1, plane / 16)
        val meanY = lumaSum / sampleN
        val stdY = sqrt((lumaSqSum / sampleN - meanY * meanY).coerceAtLeast(0f))
        val meanSat = satSum / sampleN
        if (stdY < 0.145f && meanSat < 0.165f && (maxV - minV) > 0.08f) {
            val span = (maxV - minV).coerceAtLeast(0.12f)
            for (i in 0 until plane) {
                val r = ((chw[i] - minV) / span).coerceIn(0f, 1f)
                val g = ((chw[plane + i] - minV) / span).coerceIn(0f, 1f)
                val b = ((chw[2 * plane + i] - minV) / span).coerceIn(0f, 1f)
                val y = 0.299f * r + 0.587f * g + 0.114f * b
                chw[i] = (y + (r - y) * 1.28f).coerceIn(0f, 1f)
                chw[plane + i] = (y + (g - y) * 1.28f).coerceIn(0f, 1f)
                chw[2 * plane + i] = (y + (b - y) * 1.28f).coerceIn(0f, 1f)
            }
        }
        val inName = sess.inputNames.firstOrNull() ?: "pixel_values"
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, sz.toLong(), sz.toLong()))
        val emb = synchronized(sess) {
            sess.run(mapOf(inName to tensor)).use { res ->
                extractFloatGrid(res[0].value)
            }
        }
        tensor.close()
        if (emb.isEmpty()) return null
        var normSq = 0f
        for (v in emb) normSq += v * v
        val invNorm = 1f / sqrt(normSq.coerceAtLeast(1e-6f))
        for (i in emb.indices) emb[i] *= invNorm
        return emb
    }

    fun classifyZeroShotClip(context: Context, bmp: Bitmap): ClipZeroShotResult =
        classifyZeroShotClipMultiFrame(context, listOf(bmp), geoPriorHint = "", hasFace = true, lockedRegionCode = "AUTO")

    /**
     * v18.0 Region-Aware & Face-Aware 20-Frame Multi-Temporal + Dual-View Center-50% Crop MobileCLIP2 Consensus:
     * - Consumes up to 20 temporal frames across the highlight slice (zero 3-frame cap!)
     * - Synthesizes a Center-50% detail crop on the peak frame so distant landmarks, dishes, shrines, and signs
     *   get crystal-clear zoomed recognition without background distraction!
     * - hasFace=false filters out smile/portrait aesthetic critic entries (fixes empty shrine "燦爛笑容" bug!)
     * - lockedRegionCode ("JP"|"KR"|"TH"|"VN"|"HK"|"US"|"TW") boosts same-country scenes & suppresses wrong-country concepts.
     */
    fun classifyZeroShotClipMultiFrame(
        context: Context,
        bmps: List<Bitmap>,
        geoPriorHint: String = "",
        hasFace: Boolean = true,
        lockedRegionCode: String = "AUTO",
        isForegroundSmile: Boolean = false,
        hasWinterOuterwear: Boolean = false
    ): ClipZeroShotResult {
        val valid = bmps.filter { !it.isRecycled && it.width >= 32 && it.height >= 32 }.take(20)
        if (valid.isEmpty()) return ClipZeroShotResult()
        val t0 = System.currentTimeMillis()
        val pair = getClipSessionAndBank(context) ?: return ClipZeroShotResult()
        val (sess, bank) = pair
        val env = ortEnv ?: return ClipZeroShotResult()
        return try {
            val restCount = (valid.size - 1).coerceAtLeast(0)
            var peakEmb: FloatArray? = null
            var centerEmb: FloatArray? = null
            var fused: FloatArray? = null

            fun accumulate(e: FloatArray, w: Float) {
                if (fused == null) {
                    fused = FloatArray(e.size) { i -> e[i] * w }
                } else {
                    val f = fused ?: return
                    val len = min(f.size, e.size)
                    for (i in 0 until len) f[i] += e[i] * w
                }
            }

            // 1. Peak frame (full view) + Dual-View Center-50% Detail Crop
            val peakBmp = valid[0]
            val pEmbRaw = extractClipEmbedding(sess, env, peakBmp)
            if (pEmbRaw != null) {
                peakEmb = pEmbRaw
                val peakWeight = if (restCount == 0) 0.65f else 0.26f
                accumulate(pEmbRaw, peakWeight)
            }
            if (peakBmp.width >= 96 && peakBmp.height >= 96) {
                val cw = (peakBmp.width * 0.50f).toInt().coerceAtLeast(48)
                val ch = (peakBmp.height * 0.50f).toInt().coerceAtLeast(48)
                val cx = ((peakBmp.width - cw) / 2).coerceAtLeast(0)
                val cy = ((peakBmp.height - ch) / 2).coerceAtLeast(0)
                val cropBmp = try { Bitmap.createBitmap(peakBmp, cx, cy, cw, ch) } catch (_: Exception) { null }
                if (cropBmp != null) {
                    try {
                        val cEmb = extractClipEmbedding(sess, env, cropBmp)
                        if (cEmb != null) {
                            centerEmb = cEmb
                            val cropWeight = if (restCount == 0) 0.35f else 0.16f
                            accumulate(cEmb, cropWeight)
                        }
                    } finally {
                        if (cropBmp != peakBmp && !cropBmp.isRecycled) cropBmp.recycle()
                    }
                }
            }

            // 2. Remaining temporal frames across the slice (up to 19 frames) — v23.0 100% FULL POWER + DUAL-SESSION PARALLEL:
            // Zero deduplication, zero frame skipping! Splits even/odd frames across clipSession & clipSession2 concurrently (~35-45% faster)!
            if (restCount > 0) {
                val perFrameW = 0.58f / restCount.toFloat()
                val altSess = clipSession2
                if (altSess != null && altSess !== sess && restCount >= 4 && ThermalMemoryWatchdog.shouldUseDualClipSession()) {
                    val oddFuture = clipDualExec.submit(java.util.concurrent.Callable {
                        val out = ArrayList<FloatArray>(restCount / 2 + 1)
                        var idx = 1
                        while (idx < valid.size) {
                            extractClipEmbedding(altSess, env, valid[idx])?.let { out.add(it) }
                            idx += 2
                        }
                        out
                    })
                    var idx = 2
                    while (idx < valid.size) {
                        extractClipEmbedding(sess, env, valid[idx])?.let { accumulate(it, perFrameW) }
                        idx += 2
                    }
                    val oddEmbs = runCatching { oddFuture.get() }.getOrDefault(emptyList())
                    for (e in oddEmbs) accumulate(e, perFrameW)
                } else {
                    for (idx in 1 until valid.size) {
                        val e = extractClipEmbedding(sess, env, valid[idx]) ?: continue
                        accumulate(e, perFrameW)
                    }
                }
            }

            val emb = fused ?: return ClipZeroShotResult()
            var normSq = 0f
            for (v in emb) normSq += v * v
            val invNorm = 1f / sqrt(normSq.coerceAtLeast(1e-6f))
            for (i in emb.indices) emb[i] *= invNorm

            // v18.0 Separate Scene Bank from Cinematography Aesthetic Positive & Negative Critic!
            val pEmb = peakEmb ?: emb
            val cEmb = centerEmb ?: emb
            var bestPosCritic = -1f
            var bestPosDesc = ""
            var bestNegCritic = -1f
            var bestNegDesc = ""
            val sceneScored = ArrayList<Pair<ClipConceptEntry, Float>>(bank.size)

            for (entry in bank) {
                var dotFused = 0f
                var dotPeak = 0f
                var dotCenter = 0f
                val d = min(emb.size, entry.vec.size)
                for (k in 0 until d) {
                    dotFused += emb[k] * entry.vec[k]
                    dotPeak += pEmb[k] * entry.vec[k]
                    dotCenter += cEmb[k] * entry.vec[k]
                }
                // Fused 10-20 frame consensus is primary; peak & center-crop can rescue crisp focal subjects!
                var dot = max(dotFused, max(dotPeak * 0.97f, dotCenter * 0.96f))
                when (entry.subjectName) {
                    "AESTHETIC_CRITIC_POS" -> {
                        // v14.1 Bug C Fix: Smile praise requires REAL foreground smile; portrait praise requires foreground face!
                        val isSmileCritic = entry.descZh.contains("笑") || entry.descZh.contains("喜悅") || entry.descZh.contains("燦爛")
                        val isPortraitCritic = entry.descZh.contains("人像") || entry.descZh.contains("眼神") || entry.descZh.contains("旅伴")
                        val allowed = (!isSmileCritic || isForegroundSmile) && (!isPortraitCritic || hasFace)
                        if (allowed && dot > bestPosCritic) {
                            bestPosCritic = dot
                            bestPosDesc = entry.descZh
                        }
                    }
                    "AESTHETIC_CRITIC_NEG" -> {
                        val isPortraitNeg = entry.descZh.contains("人臉") || entry.descZh.contains("閉眼") || entry.descZh.contains("切頭")
                        // Universal Black-Jacket & Landmark Shield: never falsely flag selfies or open landmark shots as "路人黑外套背影擋死主體"!
                        // v20.0: Only shield open landmark/street scenes when actually detected as landmark/street, not blindly true
                        val isOpenScene = geoPriorHint in setOf("SHRINE_TEMPLE", "WATER_RIVER", "NATURE_MOUNTAIN")
                        val blockedPasserbyBack = isPasserbyBackCriticBlocked(entry.descZh, hasFace, isOpenLandmarkOrStreet = isOpenScene)
                        if ((hasFace || !isPortraitNeg) && !blockedPasserbyBack && dot > bestNegCritic) {
                            bestNegCritic = dot
                            bestNegDesc = entry.descZh
                        }
                    }
                    "NO_SUBJECT_DEFECT" -> {
                        // v25.0 Zero Critic Leak Shield: NEVER allow defect/critic strings into clipTopSummary or topic ranking!
                        if (dot > bestNegCritic) {
                            bestNegCritic = dot
                            bestNegDesc = entry.descZh
                        }
                    }
                    else -> {
                        val desc = entry.descZh + entry.subTag
                        if (geoPriorHint.isNotBlank()) {
                            val matchPrior = when (geoPriorHint) {
                                "SHRINE_TEMPLE" -> desc.contains("神社") || desc.contains("鳥居") || desc.contains("寺") || desc.contains("古都") || desc.contains("廟") || desc.contains("宮")
                                "WATER_RIVER" -> desc.contains("鴨川") || desc.contains("河") || desc.contains("湖") || desc.contains("海") || desc.contains("水")
                                "FOOD_MARKET" -> desc.contains("美食") || desc.contains("市場") || desc.contains("夜市") || desc.contains("小吃") || desc.contains("商店街") || desc.contains("料理")
                                "NATURE_MOUNTAIN" -> desc.contains("山") || desc.contains("森林") || desc.contains("竹林") || desc.contains("自然")
                                else -> false
                            }
                            if (matchPrior) dot += 0.042f
                        }
                        // Region Mutual-Exclusion Shield & Winter Outerwear Kimono/Hanbok Veto
                        if (lockedRegionCode != "AUTO" && lockedRegionCode.isNotBlank()) {
                            dot += regionPriorAdjustment(desc, lockedRegionCode)
                        }
                        if (hasWinterOuterwear && (desc.contains("和服") || desc.contains("韓服"))) {
                            dot -= 0.085f
                        }
                        sceneScored.add(entry to dot)
                    }
                }
            }
            sceneScored.sortByDescending { it.second }

            val netDelta = if (bestPosCritic > -0.5f && bestNegCritic > -0.5f) (bestPosCritic - bestNegCritic) else 0f
            val criticNote = if (netDelta >= -0.01f) "✨$bestPosDesc" else "⚠️$bestNegDesc"
            AiRuntimeTelemetry.recordSuccess("clip_critic", max(1L, (System.currentTimeMillis() - t0) / 4), "$criticNote (${"%.2f".format(netDelta)})")

            // Compact 64-dim L2-normalized CLIP world-knowledge signature for cross-clip narrative matching!
            val clip64 = run {
                val outDims = 64
                val bkt = max(1, emb.size / outDims)
                val arr = FloatArray(outDims)
                var ns = 1e-6f
                for (i in 0 until outDims) {
                    var s = 0f
                    val st = i * bkt
                    val en = min(emb.size, st + bkt)
                    for (k in st until en) s += emb[k]
                    val v = s / max(1, en - st)
                    arr[i] = v; ns += v * v
                }
                val inv = 1f / sqrt(ns)
                List(outDims) { i -> arr[i] * inv }
            }

            val top3 = sceneScored.take(3)
            val best = top3.firstOrNull() ?: return ClipZeroShotResult()
            val conf = ((best.second - 0.16f) / 0.18f).coerceIn(0.10f, 0.99f)
            val summary = top3.joinToString(" · ") { (e, s) ->
                val pct = (((s - 0.16f) / 0.18f).coerceIn(0.10f, 0.99f) * 100f).toInt()
                "${e.descZh}(${pct}%)"
            }
            AiRuntimeTelemetry.recordSuccess("mobileclip", System.currentTimeMillis() - t0, "${best.first.descZh} (${(conf * 100).toInt()}%)")
            ClipZeroShotResult(best.first.subTag, best.first.subjectName, best.first.descZh, conf, summary, true, netDelta, criticNote, clip64)
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("mobileclip", e.message ?: "clip infer error")
            ClipZeroShotResult()
        }
    }

    // ==================== 8. NIMA MobileNetV2 FP16 Cinema Aesthetic Scorer (Native TFLite) ====================
    @Synchronized
    private fun getNima(context: Context): Interpreter? {
        if (nimaInterpreter != null) return nimaInterpreter
        if (!assetExists(context, "models/nima_aesthetic_fp16.tflite")) return null
        return try {
            val bytes = context.assets.open("models/nima_aesthetic_fp16.tflite").use { it.readBytes() }
            val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buf.put(bytes)
            buf.rewind()
            val opts = Interpreter.Options().apply {
                setNumThreads(flagshipThreadCount())
                setUseXNNPACK(true)
            }
            nimaInterpreter = Interpreter(buf, opts)
            nimaInterpreter
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("nima", e.message ?: "nima init failed")
            null
        }
    }

    fun scoreNimaAesthetic(context: Context, bmp: Bitmap): NimaAestheticResult {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return NimaAestheticResult()
        val t0 = System.currentTimeMillis()
        val interp = getNima(context) ?: return NimaAestheticResult()
        return try {
            val sz = 224
            val scaled = Bitmap.createScaledBitmap(bmp, sz, sz, true)
            val px = IntArray(sz * sz)
            scaled.getPixels(px, 0, sz, 0, 0, sz, sz)
            if (scaled != bmp) scaled.recycle()

            val inBuf = ByteBuffer.allocateDirect(4 * sz * sz * 3).order(ByteOrder.nativeOrder())
            for (c in px) {
                inBuf.putFloat(((c shr 16) and 0xFF) / 127.5f - 1.0f)
                inBuf.putFloat(((c shr 8) and 0xFF) / 127.5f - 1.0f)
                inBuf.putFloat((c and 0xFF) / 127.5f - 1.0f)
            }
            inBuf.rewind()

            val outArr = Array(1) { FloatArray(10) }
            synchronized(interp) {
                interp.run(inBuf, outArr)
            }
            var mean10 = 0f
            for (i in 0 until 10) mean10 += (i + 1) * outArr[0][i]
            var variance = 0f
            for (i in 0 until 10) {
                val diff = (i + 1) - mean10
                variance += diff * diff * outArr[0][i]
            }
            val dramaSpread = sqrt(variance.coerceAtLeast(0f))
            val norm = ((mean10 - 3.6f) / 3.4f).coerceIn(0.15f, 0.99f)
            AiRuntimeTelemetry.recordSuccess("nima", System.currentTimeMillis() - t0, "電影美學 ${"%.2f".format(mean10)}/10")
            NimaAestheticResult(mean10, norm, true, dramaSpread)
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("nima", e.message ?: "nima infer error")
            NimaAestheticResult()
        }
    }

    // ==================== 9. v13.0 MediaPipe Pose Landmarker Lite (33-Point Full-Body & Back-View Skeleton!) ====================
    @Synchronized
    private fun getPoseLandmarker(context: Context): PoseLandmarker? {
        if (poseLandmarker != null) return poseLandmarker
        if (!assetExists(context, "models/pose_landmarker_lite.task")) return null
        return try {
            val opts = PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/pose_landmarker_lite.task").build())
                .setRunningMode(VisionRunningMode.IMAGE)
                .setNumPoses(2)
                .setMinPoseDetectionConfidence(0.45f)
                .build()
            poseLandmarker = PoseLandmarker.createFromOptions(context.applicationContext, opts)
            poseLandmarker
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("pose", e.message ?: "pose init failed")
            null
        }
    }

    fun detectPoseAction(context: Context, bmp: Bitmap): PoseActionResult {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return PoseActionResult()
        val t0 = System.currentTimeMillis()
        val pl = getPoseLandmarker(context) ?: return PoseActionResult()
        return try {
            val mpImg = BitmapImageBuilder(bmp).build()
            val res = synchronized(pl) { pl.detect(mpImg) }
            val poses = res.landmarks()
            if (poses.isEmpty() || poses[0].size < 25) {
                AiRuntimeTelemetry.recordSuccess("pose", System.currentTimeMillis() - t0, "無全身骨架")
                return PoseActionResult(false)
            }
            val p0 = poses[0]
            val nose = p0[0]
            val lShoulder = p0[11]; val rShoulder = p0[12]
            val lWrist = p0[15]; val rWrist = p0[16]
            val lHip = p0[23]; val rHip = p0[24]
            val cx = ((lShoulder.x() + rShoulder.x() + lHip.x() + rHip.x()) * 0.25f).coerceIn(0.08f, 0.92f)
            val cy = ((lShoulder.y() + rShoulder.y() + lHip.y() + rHip.y()) * 0.25f).coerceIn(0.08f, 0.92f)
            val topY = minOf(nose.y(), lShoulder.y(), rShoulder.y()).coerceIn(0.02f, 0.85f)
            val shoulderY = (lShoulder.y() + rShoulder.y()) * 0.5f
            val raisedArms = lWrist.y() < shoulderY + 0.04f || rWrist.y() < shoulderY + 0.04f
            // Back-view heuristic: in MediaPipe Pose, left_shoulder.x < right_shoulder.x when seen from behind!
            val isBackView = lShoulder.x() < rShoulder.x()
            val tag = when {
                raisedArms -> "舉手/互動骨架"
                isBackView -> "旅人背影骨架"
                else -> "正面全身骨架"
            }
            AiRuntimeTelemetry.recordSuccess("pose", System.currentTimeMillis() - t0, "$tag (X=${"%.2f".format(cx)})")
            PoseActionResult(true, cx, cy, topY, raisedArms, isBackView)
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("pose", e.message ?: "pose infer error")
            PoseActionResult()
        }
    }

    // ==================== 10. v13.0 MediaPipe Subject Segmenter (Foreground Mask & Backlit Auto-Exposure!) ====================
    @Synchronized
    private fun getImageSegmenter(context: Context): ImageSegmenter? {
        if (imageSegmenter != null) return imageSegmenter
        if (!assetExists(context, "models/selfie_segmenter.tflite")) return null
        return try {
            val opts = ImageSegmenter.ImageSegmenterOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/selfie_segmenter.tflite").build())
                .setRunningMode(VisionRunningMode.IMAGE)
                .setOutputConfidenceMasks(true)
                .setOutputCategoryMask(false)
                .build()
            imageSegmenter = ImageSegmenter.createFromOptions(context.applicationContext, opts)
            imageSegmenter
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("segmenter", e.message ?: "segmenter init failed")
            null
        }
    }

    fun segmentForegroundSubject(context: Context, bmp: Bitmap): SubjectSegmentResult {
        if (bmp.isRecycled || bmp.width < 32 || bmp.height < 32) return SubjectSegmentResult()
        val t0 = System.currentTimeMillis()
        val seg = getImageSegmenter(context) ?: return SubjectSegmentResult()
        return try {
            val mpImg = BitmapImageBuilder(bmp).build()
            val res = synchronized(seg) { seg.segment(mpImg) }
            val masksOpt = res.confidenceMasks()
            if (!masksOpt.isPresent || masksOpt.get().isEmpty()) {
                return SubjectSegmentResult()
            }
            // Selfie segmenter outputs either 1 fg mask or [bg, fg]; pick the last mask safely (v23.0 zero NoSuchElementException!)
            val fgImg = masksOpt.get().lastOrNull() ?: return SubjectSegmentResult()
            val mw = fgImg.width.coerceAtLeast(1)
            val mh = fgImg.height.coerceAtLeast(1)
            val fb = com.google.mediapipe.framework.image.ByteBufferExtractor.extract(fgImg).order(ByteOrder.nativeOrder()).asFloatBuffer()
            var fgCnt = 0; var totalCnt = 0
            var fgLumaSum = 0f; var bgLumaSum = 0f; var bgCnt = 0
            var sumX = 0f; var minY = 1f
            val step = max(1, min(mw, mh) / 48)
            for (y in 0 until mh step step) {
                val by = ((y.toFloat() / mh) * (bmp.height - 1)).toInt().coerceIn(0, bmp.height - 1)
                for (x in 0 until mw step step) {
                    val idx = y * mw + x
                    if (idx >= fb.limit()) break
                    val conf = fb.get(idx)
                    val bx = ((x.toFloat() / mw) * (bmp.width - 1)).toInt().coerceIn(0, bmp.width - 1)
                    val px = bmp.getPixel(bx, by)
                    val luma = (((px shr 16) and 0xFF) * 0.299f + ((px shr 8) and 0xFF) * 0.587f + (px and 0xFF) * 0.114f) / 255f
                    totalCnt++
                    if (conf >= 0.52f) {
                        fgCnt++
                        fgLumaSum += luma
                        sumX += x.toFloat() / mw
                        val ny = y.toFloat() / mh
                        if (ny < minY) minY = ny
                    } else {
                        bgCnt++
                        bgLumaSum += luma
                    }
                }
            }
            val areaRatio = if (totalCnt > 0) (fgCnt.toFloat() / totalCnt).coerceIn(0f, 1f) else 0f
            val fgLuma = if (fgCnt > 4) fgLumaSum / fgCnt else 0.5f
            val bgLuma = if (bgCnt > 4) bgLumaSum / bgCnt else 0.5f
            val backlit = areaRatio >= 0.06f && fgLuma < 0.36f && (bgLuma - fgLuma) >= 0.20f
            val cx = if (fgCnt > 4) (sumX / fgCnt).coerceIn(0.10f, 0.90f) else 0.5f
            val topY = if (fgCnt > 4) minY.coerceIn(0.02f, 0.88f) else 0.25f
            AiRuntimeTelemetry.recordSuccess(
                "segmenter",
                System.currentTimeMillis() - t0,
                "主體佔比 ${(areaRatio * 100).toInt()}%${if (backlit) "·逆光補亮" else ""}"
            )
            SubjectSegmentResult(true, areaRatio, cx, topY, backlit)
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordError("segmenter", e.message ?: "segmenter infer error")
            SubjectSegmentResult()
        }
    }

    /**
     * v14.0 Zero-GPS & Per-Day Region Mutual-Exclusion Shield:
     * Boosts same-country scenes (+0.028) and physically suppresses conflicting-country landmarks (-0.088)
     * so a Kyoto street NEVER gets mislabeled as "首爾明洞弘大潮流街區"!
     */
    fun regionPriorAdjustment(desc: String, lockedRegionCode: String): Float {
        if (lockedRegionCode == "AUTO" || lockedRegionCode.isBlank()) return 0f
        val jpKeys = listOf("日本", "京都", "大阪", "東京", "神社", "鳥居", "鴨川", "抹茶", "拉麵", "和服", "嵐山", "清水", "富士山", "北海道", "沖繩", "居酒屋", "町家", "通天閣")
        val krKeys = listOf("首爾", "韓國", "明洞", "弘大", "韓屋", "韓服", "釜山", "濟州", "南山", "韓式烤肉")
        val thKeys = listOf("泰國", "曼谷", "清邁", "嘟嘟車", "泰式", "水上市場", "普吉")
        val vnKeys = listOf("越南", "胡志明", "河內", "峴港", "河粉", "奧黛", "下龍灣")
        val hkKeys = listOf("香港", "維多利亞", "尖沙咀", "旺角", "叮叮車", "港式", "茶餐廳")
        val usKeys = listOf("美國", "紐約", "洛杉磯", "舊金山", "大峽谷", "好萊塢", "金門大橋", "拉斯維加斯")
        val twKeys = listOf("台灣", "台北", "九份", "台灣夜市", "墾丁", "阿里山", "太魯閣", "101")

        val buckets = mapOf(
            "JP" to jpKeys, "KR" to krKeys, "TH" to thKeys,
            "VN" to vnKeys, "HK" to hkKeys, "US" to usKeys, "TW" to twKeys
        )
        val matched = buckets.entries.filter { (_, keys) -> keys.any { desc.contains(it) } }.map { it.key }
        if (matched.isEmpty()) return 0f
        return when {
            lockedRegionCode in matched -> 0.018f
            else -> -0.045f // Balanced cross-country guidance (guides cleanly without hallucinating!)
        }
    }

    /**
     * Universal Passerby-Back Critic Shield:
     * Prevents false "路人黑外套背影擋死主體" on traveler selfies AND open landmark/street scenes.
     */
    fun isPasserbyBackCriticBlocked(descZh: String, hasFace: Boolean, isOpenLandmarkOrStreet: Boolean = false): Boolean =
        (hasFace || isOpenLandmarkOrStreet) && (descZh.contains("路人") || descZh.contains("黑外套") || descZh.contains("背影擋"))

    /** Phase-Serialized Memory Cleanup: releases native model sessions immediately after batch completes (Zero OOM!). */
    @Synchronized
    fun releaseAll(force: Boolean = false) {
        if (!ModelLifecycleManager.canSafelyReleaseModels(force)) {
            DecisionTelemetryEngine.recordEvent("MODEL_LIFECYCLE", "Deferred releaseAll() because activeRefs=${ModelLifecycleManager.activeRefCount()}")
            return
        }
        runCatching { yamnetInterpreter?.close() }; yamnetInterpreter = null
        runCatching { nimaInterpreter?.close() }; nimaInterpreter = null
        runCatching { faceLandmarker?.close() }; faceLandmarker = null
        runCatching { handLandmarker?.close() }; handLandmarker = null
        runCatching { poseLandmarker?.close() }; poseLandmarker = null
        runCatching { imageSegmenter?.close() }; imageSegmenter = null
        runCatching { imageEmbedder?.close() }; imageEmbedder = null
        runCatching { sileroSession?.close() }; sileroSession = null
        runCatching { depthSession?.close() }; depthSession = null
        runCatching { clipSession?.close() }; clipSession = null
        runCatching { clipSession2?.close() }; clipSession2 = null
    }
}
