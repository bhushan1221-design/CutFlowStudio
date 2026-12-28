package com.cutflow.studio.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

data class AiMediaResult(
    val file: File,
    val uriString: String,
    val mimeType: String,
    val textNote: String? = null
)

class GeminiApiClient(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val interactionsUrl = "https://generativelanguage.googleapis.com/v1beta/interactions"

    /**
     * Generates an image or transparent PNG sticker using Nano Banana 3 / 2.1 / 3.1 Flash Lite Image.
     */
    suspend fun generateNanoBananaImage(
        apiKey: String,
        model: String,
        prompt: String,
        aspectRatio: String = "1:1",
        transparentBackground: Boolean = false,
        imageSize: String = "1K",
        referenceImageUri: Uri? = null
    ): Result<AiMediaResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "Add your Gemini API key in Settings first." }

            val inputPayload: Any = if (referenceImageUri != null) {
                val (b64, mime) = readUriAsBase64Image(referenceImageUri)
                JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "image")
                        put("mime_type", mime)
                        put("data", b64)
                    })
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", prompt)
                    })
                }
            } else {
                prompt
            }

            val body = JSONObject().apply {
                put("model", model)
                put("input", inputPayload)
                put("response_modalities", JSONArray().put("text").put("image"))
                put("response_format", JSONObject().apply {
                    put("type", "image")
                    put("aspect_ratio", aspectRatio)
                    put("image_size", imageSize)
                    if (model == "gemini-nano-banana-3") {
                        put("mime_type", "image/png")
                        if (transparentBackground) {
                            put("background", "transparent")
                        }
                    }
                })
                if (model == "gemini-nano-banana-3") {
                    put("generation_config", JSONObject().apply {
                        put("thinking_level", "medium")
                    })
                }
            }

            val json = executeInteraction(apiKey, body)
            val extracted = extractMedia(json, expectedType = "image")
                ?: throw IllegalStateException(
                    extractText(json) ?: "Nano Banana returned no image data. Check API key tier and prompt."
                )

            val ext = if (extracted.mimeType.contains("png")) "png" else "jpg"
            val outDir = File(context.filesDir, "ai_media").apply { mkdirs() }
            val outFile = File(outDir, "nanobanana_${System.currentTimeMillis()}.$ext")
            outFile.writeBytes(Base64.decode(extracted.base64Data, Base64.DEFAULT))

            AiMediaResult(
                file = outFile,
                uriString = Uri.fromFile(outFile).toString(),
                mimeType = extracted.mimeType,
                textNote = extractText(json)
            )
        }
    }

    /**
     * AI Background Cutout: Extracts foreground subject onto a native transparent RGBA PNG
     * using Nano Banana 3 (v1beta response_format.background = "transparent").
     */
    suspend fun extractSubjectCutout(
        apiKey: String,
        model: String,
        sourceBitmap: Bitmap
    ): Result<AiMediaResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "Add your Gemini API key in Settings first." }

            val scaled = scaleDownBitmap(sourceBitmap, 1024)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val body = JSONObject().apply {
                put("model", if (model == "gemini-3.1-flash-lite-image") "gemini-nano-banana-3" else model)
                put("input", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "image")
                        put("mime_type", "image/png")
                        put("data", b64)
                    })
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", "Extract the main foreground subject cleanly with crisp hair and edges on a completely transparent background. Remove the entire background. Do not crop or reposition the subject.")
                    })
                })
                put("response_modalities", JSONArray().put("image"))
                put("response_format", JSONObject().apply {
                    put("type", "image")
                    put("mime_type", "image/png")
                    put("background", "transparent")
                    put("image_size", "1K")
                })
                put("generation_config", JSONObject().apply {
                    put("thinking_level", "medium")
                })
            }

            val json = executeInteraction(apiKey, body)
            val extracted = extractMedia(json, expectedType = "image")
                ?: throw IllegalStateException("AI Cutout returned no image. Try Chroma Key or verify Nano Banana 3 paid-tier key.")

            val outDir = File(context.filesDir, "ai_cutouts").apply { mkdirs() }
            val outFile = File(outDir, "cutout_${System.currentTimeMillis()}.png")
            outFile.writeBytes(Base64.decode(extracted.base64Data, Base64.DEFAULT))

            AiMediaResult(
                file = outFile,
                uriString = Uri.fromFile(outFile).toString(),
                mimeType = "image/png"
            )
        }
    }

    /**
     * Generates a video clip using Gemini Omni 1.2 Flash (3s–15s, 9:16 or 16:9).
     */
    suspend fun generateOmniVideo(
        apiKey: String,
        model: String = "gemini-omni-1.2-flash",
        prompt: String,
        durationSeconds: Int = 6,
        aspectRatio: String = "9:16",
        resolution: String = "720p",
        firstFrameUri: Uri? = null,
        lastFrameUri: Uri? = null
    ): Result<AiMediaResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "Add your Gemini API key in Settings first." }

            val inputArray = JSONArray()
            if (firstFrameUri != null) {
                val (b64, mime) = readUriAsBase64Image(firstFrameUri)
                inputArray.put(JSONObject().apply {
                    put("type", "image")
                    put("mime_type", mime)
                    put("data", b64)
                })
            }
            if (lastFrameUri != null && firstFrameUri != null) {
                val (b64, mime) = readUriAsBase64Image(lastFrameUri)
                inputArray.put(JSONObject().apply {
                    put("type", "image")
                    put("mime_type", mime)
                    put("data", b64)
                })
            }
            val finalPrompt = buildString {
                if (firstFrameUri != null && lastFrameUri != null) {
                    append("Use the first image as the starting frame and the second image as the final frame. ")
                } else if (firstFrameUri != null) {
                    append("Use this image as the starting frame. ")
                }
                append(prompt.trim())
            }
            inputArray.put(JSONObject().apply {
                put("type", "text")
                put("text", finalPrompt)
            })

            val body = JSONObject().apply {
                put("model", model)
                put("input", inputArray)
                put("response_modalities", JSONArray().put("video"))
                put("response_format", JSONObject().apply {
                    put("type", "video")
                    put("aspect_ratio", aspectRatio)
                    put("resolution", resolution)
                    put("duration_seconds", durationSeconds.coerceIn(3, 10))
                })
            }

            val json = executeInteraction(apiKey, body)
            val extracted = extractMedia(json, expectedType = "video")
                ?: throw IllegalStateException(
                    extractText(json) ?: "Gemini Omni returned no video data. Check API key and quota."
                )

            val outDir = File(context.filesDir, "ai_videos").apply { mkdirs() }
            val outFile = File(outDir, "omni_${System.currentTimeMillis()}.mp4")
            outFile.writeBytes(Base64.decode(extracted.base64Data, Base64.DEFAULT))

            AiMediaResult(
                file = outFile,
                uriString = Uri.fromFile(outFile).toString(),
                mimeType = "video/mp4",
                textNote = extractText(json)
            )
        }
    }

    /**
     * Generates Creator hooks, Hinglish/Hindi/English captions, and hashtags with Gemini Helium.
     */
    suspend fun generateCreatorCopy(
        apiKey: String,
        model: String = "gemini-helium",
        topic: String,
        language: String = "Hinglish"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "Add your Gemini API key in Settings first." }
            val prompt = """
                You are an expert Indian short-form video creator (Instagram Reels / YouTube Shorts).
                Language: $language.
                Video topic: $topic

                Return a crisp, ready-to-use pack with:
                1. 3 Punchy Opening Hooks (first 2 seconds)
                2. 1 Viral Caption (short & engaging)
                3. 10 Trending India-relevant Hashtags
                4. Suggested Transitions & Music Vibe
            """.trimIndent()

            val body = JSONObject().apply {
                put("model", model)
                put("input", prompt)
            }
            val json = executeInteraction(apiKey, body)
            extractText(json) ?: throw IllegalStateException("No text response received.")
        }
    }

    private fun executeInteraction(apiKey: String, body: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(interactionsUrl)
            .addHeader("x-goog-api-key", apiKey.trim())
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull() ?: raw.take(280)
                throw IllegalStateException("Gemini API (${resp.code}): $msg")
            }
            return JSONObject(raw)
        }
    }

    private data class ExtractedMedia(val base64Data: String, val mimeType: String)

    private fun extractMedia(json: JSONObject, expectedType: String): ExtractedMedia? {
        val steps = json.optJSONArray("steps") ?: return null
        var lastFound: ExtractedMedia? = null
        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: continue
            if (step.optString("type") != "model_output") continue
            val content = step.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val item = content.optJSONObject(j) ?: continue
                if (item.optString("type") == expectedType && item.has("data")) {
                    val data = item.optString("data")
                    if (data.isNotBlank()) {
                        val mime = item.optString("mime_type", if (expectedType == "video") "video/mp4" else "image/png")
                        lastFound = ExtractedMedia(data, mime)
                    }
                }
            }
        }
        return lastFound
    }

    private fun extractText(json: JSONObject): String? {
        val steps = json.optJSONArray("steps") ?: return null
        val sb = StringBuilder()
        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: continue
            if (step.optString("type") != "model_output") continue
            val content = step.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val item = content.optJSONObject(j) ?: continue
                if (item.optString("type") == "text") {
                    val t = item.optString("text")
                    if (t.isNotBlank()) {
                        if (sb.isNotEmpty()) sb.append("\n")
                        sb.append(t)
                    }
                }
            }
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    private fun readUriAsBase64Image(uri: Uri): Pair<String, String> {
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open selected image.")
        val bitmap = inputStream.use { BitmapFactory.decodeStream(it) }
            ?: throw IllegalStateException("Could not decode image.")
        val scaled = scaleDownBitmap(bitmap, 1024)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP) to "image/jpeg"
    }

    private fun scaleDownBitmap(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val max = maxOf(w, h)
        if (max <= maxDim) return bitmap
        val scale = maxDim.toFloat() / max.toFloat()
        return Bitmap.createScaledBitmap(bitmap, (w * scale).toInt(), (h * scale).toInt(), true)
    }
}
