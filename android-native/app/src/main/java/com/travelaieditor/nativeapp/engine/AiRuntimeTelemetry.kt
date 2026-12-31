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
        register("clip_critic", "MobileCLIP2 攝影美學正負批評庫 v2", "192組512維零樣本向量庫", "models/clip_concepts.bin")
        register("pose", "Pose Landmarker 33點全身與背影骨架", "MediaPipe Vision (.task)", "models/pose_landmarker_lite.task")
        register("segmenter", "Subject Segmenter 前景分割與逆光補光", "MediaPipe Vision (TFLite)", "models/selfie_segmenter.tflite")
        register("face_expr", "Face Landmarker 52維微表情與視線Yaw", "MediaPipe Vision (.task)", "models/face_landmarker.task")
        register("nima", "NIMA 電影構圖美學黃金核決選網路", "Native TFLite (XNNPACK)", "models/nima_aesthetic_fp16.tflite")
        register("yamnet", "YAMNet 521類環境音與曲風識別網路", "Native TFLite (XNNPACK)", "models/yamnet.tflite")
        register("hand", "Hand Landmarker 手部21點9:16跟焦", "MediaPipe Vision (.task)", "models/hand_landmarker.task")
        register("embedder", "MobileNetV3 長片語意突變分鏡引擎", "MediaPipe Vision (TFLite)", "models/mobilenet_v3_large.tflite")
        register("silero_vad", "Silero VAD 連續人聲句界與真歌聲引擎", "ONNX Runtime 1.20", "models/silero_vad.onnx")
        register("depth", "Depth Anything V2 3D前景重心與景深", "ONNX Runtime 1.20", "models/depth_anything_v2_small.onnx")
        register("mlkit", "ML Kit 視覺套件 (人臉/淨化OCR/物件)", "Google ML Kit Bundled", "bundled")
        register("music_v7", "MusicAnalyzerV7 20ms高解析聽歌大腦", "Native PCM DSP + Ellis DP", "native")
    }

    private fun register(id: String, name: String, engine: String, asset: String) {
        statuses[id] = ModelStatus(id = id, displayName = name, engine = engine, assetFile = asset)
    }

    fun recordSuccess(id: String, latencyMs: Long, resultHint: String) {
        val safeMs = latencyMs.coerceIn(0L, 600_000L).toInt()
        statuses.computeIfPresent(id) { _, cur ->
            val newCount = cur.inferenceCount + 1
            val newAvg = if (cur.inferenceCount == 0) safeMs else ((cur.avgLatencyMs * 0.8f) + safeMs * 0.2f).toInt()
            cur.copy(
                state = "ACTIVE",
                inferenceCount = newCount,
                avgLatencyMs = newAvg.coerceAtLeast(1),
                lastResultHint = resultHint.take(48),
                lastError = ""
            )
        }
    }

    fun recordFallback(id: String, reason: String) {
        statuses.computeIfPresent(id) { _, cur ->
            cur.copy(
                state = "FALLBACK",
                lastError = reason.take(64)
            )
        }
    }

    fun recordError(id: String, err: String) {
        statuses.computeIfPresent(id) { _, cur ->
            cur.copy(
                state = "ERROR",
                lastError = err.take(64)
            )
        }
    }

    fun getAllStatuses(): List<ModelStatus> {
        val order = listOf(
            "mobileclip", "clip_critic", "pose", "segmenter",
            "face_expr", "nima", "yamnet", "hand",
            "embedder", "silero_vad", "depth", "mlkit", "music_v7"
        )
        return order.mapNotNull { statuses[it] }
    }
}
