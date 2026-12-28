package com.travelaieditor.nativeapp.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode as VisionRunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder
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
        val hasCrowdOrFood: Boolean = false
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
        val usedOnnxModel: Boolean = false
    )

    @Volatile private var yamnetInterpreter: Interpreter? = null
    @Volatile private var handLandmarker: HandLandmarker? = null
    @Volatile private var imageEmbedder: ImageEmbedder? = null
    @Volatile private var ortEnv: OrtEnvironment? = null
    @Volatile private var sileroSession: OrtSession? = null
    @Volatile private var depthSession: OrtSession? = null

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
            val opts = Interpreter.Options().apply { setNumThreads(2) }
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
            // YAMNet expects 15600-sample (0.975s @ 16kHz) float32 waveform window
            val winSize = 15600
            val input = FloatArray(winSize)
            val copyLen = min(winSize, pcmFloat16k.size)
            System.arraycopy(pcmFloat16k, 0, input, 0, copyLen)

            val outShape = interp.getOutputTensor(0).shape()
            val numClasses = outShape.lastOrNull()?.coerceAtLeast(1) ?: 521
            val numFrames = if (outShape.size >= 2) outShape[0].coerceAtLeast(1) else 1
            val scores = Array(numFrames) { FloatArray(numClasses) }
            synchronized(interp) {
                if (interp.getInputTensor(0).shape().size == 1) {
                    interp.run(input, scores)
                } else {
                    interp.run(arrayOf(input), scores)
                }
            }
            // Average across output frames
            val avg = FloatArray(numClasses)
            for (f in 0 until numFrames) {
                for (c in 0 until numClasses) avg[c] += scores[f][c] / numFrames
            }

            fun maxIdx(vararg idxs: Int): Float = idxs.filter { it in avg.indices }.maxOfOrNull { avg[it] } ?: 0f
            val speechScore = maxIdx(0, 1, 2, 3)
            val laughScore = maxIdx(13, 14, 15, 16, 17, 18, 63, 64)
            val crowdFoodScore = maxIdx(65, 66, 67, 358, 359, 360, 361)
            val natureScore = maxIdx(106, 107, 284, 285, 286, 287, 288, 289, 290, 291)
            val windScore = maxIdx(280, 281, 282)
            val musicScore = maxIdx(132, 133, 134, 137)

            val top = listOf(
                "speech" to speechScore,
                "laughter" to laughScore,
                "crowd_food" to crowdFoodScore,
                "nature_water" to natureScore,
                "wind" to windScore,
                "music" to musicScore
            ).filter { it.second >= 0.08f }.sortedByDescending { it.second }.take(4)

            val hasLaughter = laughScore >= 0.16f
            val hasSpeech = speechScore >= 0.22f
            val hasNature = natureScore >= 0.18f
            val hasWind = windScore >= 0.28f
            val hasCrowdFood = crowdFoodScore >= 0.16f

            val hint = top.take(2).joinToString(", ") { "${it.first}(${(it.second * 100).toInt()}%)" }.ifBlank { "clean" }
            AiRuntimeTelemetry.recordSuccess("yamnet", System.currentTimeMillis() - t0, hint)
            YamnetResult(top, hasLaughter, hasSpeech, hasNature, hasWind, hasCrowdFood)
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
            val res = hl.detect(mpImage)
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
            val res = emb.embed(mpImage)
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
            sileroSession = env.createSession(bytes, OrtSession.SessionOptions())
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
            val prob = session.run(inputs).use { out ->
                val rawOut = out[0].value
                when (rawOut) {
                    is Array<*> -> (rawOut[0] as? FloatArray)?.firstOrNull() ?: 0f
                    is FloatArray -> rawOut.firstOrNull() ?: 0f
                    else -> 0f
                }
            }.coerceIn(0f, 1f)
            inTensor.close(); srTensor.close()
            stateTensor?.close(); hTensor?.close(); cTensor?.close()
            AiRuntimeTelemetry.recordSuccess("silero_vad", System.currentTimeMillis() - t0, "人聲機率 ${(prob * 100).toInt()}%")
            prob
        } catch (e: Exception) {
            AiRuntimeTelemetry.recordFallback("silero_vad", e.message ?: "fallback")
            null
        }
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
            depthSession = env.createSession(bytes, OrtSession.SessionOptions())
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
            val depthResult = session.run(mapOf(inputName to tensor)).use { out ->
                val flat = extractFloatGrid(out[0].value)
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
                    val yLo = (side * 0.30f).toInt()
                    val yHi = (side * 0.70f).toInt()
                    for (y in 0 until side) {
                        for (x in 0 until side) {
                            val idx = y * side + x
                            if (idx >= flat.size) break
                            val norm = (flat[idx] - minD) / range
                            if (norm >= 0.80f) nearCnt++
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
                    val fgWipe = (nearCnt.toFloat() / flat.size) >= 0.70f
                    AiRuntimeTelemetry.recordSuccess("depth", System.currentTimeMillis() - t0, "中帶景深 ${(shallow * 100).toInt()}%")
                    DepthOnnxResult(shallow, fgWipe, true)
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

    /** Phase-Serialized Memory Cleanup: releases native model sessions immediately after batch completes (Zero OOM!). */
    @Synchronized
    fun releaseAll() {
        runCatching { yamnetInterpreter?.close() }; yamnetInterpreter = null
        runCatching { handLandmarker?.close() }; handLandmarker = null
        runCatching { imageEmbedder?.close() }; imageEmbedder = null
        runCatching { sileroSession?.close() }; sileroSession = null
        runCatching { depthSession?.close() }; depthSession = null
    }
}
