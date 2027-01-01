package com.travelaieditor.nativeapp.engine

import android.graphics.Bitmap
import android.util.Base64
import com.travelaieditor.nativeapp.model.TimelineDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class CloudCopyResult(
    val openingTitle: String,
    val subtitleLine: String,
    val locationTag: String,
    val igCaption: String
)

/**
 * Optional Online AI Director Boost (Gemini 2.0 Flash Vision):
 * Completely optional — only invoked when the user explicitly enables Online AI Boost
 * and supplies their own Gemini API key. Generates poetic Chinese Reels titles, tags,
 * and ready-to-post IG captions by inspecting keyframe thumbnails!
 */
object CloudAiDirector {

    suspend fun generateReelsCopy(
        apiKey: String,
        doc: TimelineDoc
    ): CloudCopyResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "請先輸入 Gemini API Key" }

        val parts = JSONArray()
        val prompt = """
            你是頂級旅遊電影與 Instagram Reels 導演。請根據以下旅遊影片專案與畫面截圖，用繁體中文產出極具質感的文案。
            專案名稱：${doc.projectName}
            題材公式：${doc.theme.label}
            套用濾鏡：${com.travelaieditor.nativeapp.model.StudioCatalogs.lutById(doc.lutId).name}
            鏡頭數：${doc.clips.size} 鏡（約 ${"%.0f".format(doc.totalPlaySec)} 秒）

            請嚴格只回傳一個 JSON 物件（不要 markdown 區塊），欄位如下：
            {
              "opening_title": "8字以內的電影感中文主標題",
              "subtitle_line": "簡短優雅英文副標，例如 KYOTO AUTUMN · ${java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)}",
              "location_tag": "📍 10字以內的氛圍小標",
              "ig_caption": "60字以內可直接發 IG Reels 的療癒文案加上 5 個相關 hashtag"
            }
        """.trimIndent()
        parts.put(JSONObject().put("text", prompt))

        // Attach up to 3 lightweight JPEG thumbnails so Gemini can actually "see" the trip!
        val sampleClips = doc.clips.filter { it.thumbnail != null }.take(3)
        sampleClips.forEach { clip ->
            val bmp = clip.thumbnail ?: return@forEach
            if (bmp.isRecycled) return@forEach
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 70, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", b64)
                )
            )
        }

        val payload = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", parts))
        )

        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 25000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", cleanKey)
        }

        val code: Int
        val body: String
        try {
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        } finally {
            conn.disconnect()
        }

        if (code !in 200..299) {
            throw IllegalStateException("Gemini API 回應 HTTP $code，請確認 API Key 與網路連線")
        }

        val root = JSONObject(body)
        val candidateText = root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException("Gemini API 未回傳有效文案內容，請稍後重試")
        val rawText = candidateText
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val jsonStart = rawText.indexOf('{')
        val jsonEnd = rawText.lastIndexOf('}')
        val jsonStr = if (jsonStart >= 0 && jsonEnd > jsonStart) rawText.substring(jsonStart, jsonEnd + 1) else rawText
        val parsed = JSONObject(jsonStr)

        CloudCopyResult(
            openingTitle = parsed.optString("opening_title", doc.projectName).ifBlank { doc.projectName },
            subtitleLine = parsed.optString("subtitle_line", "TRAVEL DIARY · ${java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)}"),
            locationTag = parsed.optString("location_tag", "📍 收藏此刻的光影"),
            igCaption = parsed.optString("ig_caption", "")
        )
    }
}
