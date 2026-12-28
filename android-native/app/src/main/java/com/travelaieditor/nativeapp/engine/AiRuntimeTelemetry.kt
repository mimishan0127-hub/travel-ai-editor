package com.travelaieditor.nativeapp.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * v8.0 Real-Time On-Device AI Runtime Telemetry:
 * Tracks live initialization status, inference count, average latency (ms), and last output
 * for EVERY bundled offline neural network so the user can verify 100% real execution!
 */
object AiRuntimeTelemetry {

    data class ModelStatus(
        val id: String,
        val displayName: String,
        val engine: String,          // "MediaPipe TFLite" | "MediaPipe Vision" | "ONNX Runtime" | "ML Kit" | "DSP"
        val assetFile: String,
        val state: String = "STANDBY", // "STANDBY" | "ACTIVE" | "FALLBACK" | "ERROR"
        val inferenceCount: Int = 0,
        val avgLatencyMs: Int = 0,
        val lastResultHint: String = "尚未執行",
        val lastError: String = ""
    )

    private val statuses = ConcurrentHashMap<String, ModelStatus>()

    init {
        register("mobileclip", "MobileCLIP2-S0 零樣本全球語意", "ONNX Runtime 1.20 (FP32)", "models/mobileclip_s0_vision.onnx")
        register("face_expr", "Face Landmarker 52維微表情引擎", "MediaPipe Vision (.task)", "models/face_landmarker.task")
        register("nima", "NIMA 電影構圖美學評分網路", "Native TFLite (FP16)", "models/nima_aesthetic_fp16.tflite")
        register("yamnet", "YAMNet 521類環境音神經網路", "Native TensorFlow Lite", "models/yamnet.tflite")
        register("hand", "Hand Landmarker 手部21點動作追蹤", "MediaPipe Vision (.task)", "models/hand_landmarker.task")
        register("embedder", "MobileNetV3 神經語意向量引擎", "MediaPipe Vision (TFLite)", "models/mobilenet_v3_large.tflite")
        register("silero_vad", "Silero VAD 人聲與歌詞句界偵測", "ONNX Runtime (CPU/NNAPI)", "models/silero_vad.onnx")
        register("depth", "Depth Anything V2 單目深度估計", "ONNX Runtime / 空間深度引擎", "models/depth_anything_v2_small.onnx")
        register("mlkit", "ML Kit 視覺套件 (人臉/OCR/物件/姿態)", "Google ML Kit Bundled", "bundled")
        register("music_v7", "MusicAnalyzerV7 20ms高解析DSP", "Native PCM DSP + Ellis DP", "native")
    }

    private fun register(id: String, name: String, engine: String, asset: String) {
        statuses[id] = ModelStatus(id = id, displayName = name, engine = engine, assetFile = asset)
    }

    fun recordSuccess(id: String, latencyMs: Long, resultHint: String) {
        val cur = statuses[id] ?: return
        val newCount = cur.inferenceCount + 1
        val newAvg = if (cur.inferenceCount == 0) latencyMs.toInt() else ((cur.avgLatencyMs * 0.8f) + latencyMs * 0.2f).toInt()
        statuses[id] = cur.copy(
            state = "ACTIVE",
            inferenceCount = newCount,
            avgLatencyMs = newAvg.coerceAtLeast(1),
            lastResultHint = resultHint.take(48),
            lastError = ""
        )
    }

    fun recordFallback(id: String, reason: String) {
        val cur = statuses[id] ?: return
        statuses[id] = cur.copy(
            state = "FALLBACK",
            lastError = reason.take(64)
        )
    }

    fun recordError(id: String, err: String) {
        val cur = statuses[id] ?: return
        statuses[id] = cur.copy(
            state = "ERROR",
            lastError = err.take(64)
        )
    }

    fun getAllStatuses(): List<ModelStatus> {
        val order = listOf("mobileclip", "face_expr", "nima", "yamnet", "hand", "embedder", "silero_vad", "depth", "mlkit", "music_v7")
        return order.mapNotNull { statuses[it] }
    }
}
