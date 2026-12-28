package com.cutflow.studio.media

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.cutflow.studio.model.AdjustmentConfig
import com.cutflow.studio.model.FilterPreset
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

object MediaUtils {

    fun getMediaDurationMs(context: Context, uri: Uri, isImage: Boolean): Long {
        if (isImage) return 4000L
        return runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
            retriever.release()
            dur.coerceAtLeast(500L)
        }.getOrDefault(5000L)
    }

    fun extractFrameBitmap(context: Context, uri: Uri, timeMs: Long, isImage: Boolean): Bitmap? {
        return runCatching {
            if (isImage) {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            } else {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, uri)
                val bmp = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                retriever.release()
                bmp
            }
        }.getOrNull()
    }

    fun isImageUri(context: Context, uri: Uri): Boolean {
        val type = context.contentResolver.getType(uri) ?: ""
        if (type.startsWith("image/")) return true
        val path = uri.toString().lowercase()
        return path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") || path.endsWith(".webp")
    }

    fun getDisplayName(context: Context, uri: Uri, fallback: String = "Clip"): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: fallback
        }.getOrDefault(fallback)
    }

    /**
     * Generates a sleek demo gradient card image locally so users can try transitions,
     * effects, text, filters, and cutout immediately without picking from gallery.
     */
    fun createDemoSlide(context: Context, index: Int): File {
        val dir = File(context.filesDir, "demo_slides").apply { mkdirs() }
        val file = File(dir, "demo_slide_$index.png")
        if (file.exists()) return file

        val w = 720
        val h = 1280
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val colors = when (index % 3) {
            0 -> intArrayOf(Color.parseColor("#0F2027"), Color.parseColor("#203A43"), Color.parseColor("#00E5CC"))
            1 -> intArrayOf(Color.parseColor("#2B1055"), Color.parseColor("#7597DE"), Color.parseColor("#FF3B6B"))
            else -> intArrayOf(Color.parseColor("#1D1B31"), Color.parseColor("#8B5CF6"), Color.parseColor("#FFB020"))
        }

        val bgPaint = Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors, null, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(60, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawCircle(w / 2f, h / 2f - 40f, 190f, glowPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 64f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val labels = listOf("SCENE 01", "SCENE 02", "SCENE 03")
        val subs = listOf("Tap Transition ↓", "Try Effects & Filters", "Gemini AI Ready")
        canvas.drawText(labels[index % 3], w / 2f, h / 2f - 30f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textSize = 34f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(subs[index % 3], w / 2f, h / 2f + 40f, subPaint)

        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        bmp.recycle()
        return file
    }

    /**
     * Produces a 4x5 Android ColorMatrix array for both real-time preview and Media3 export.
     */
    fun buildColorMatrixArray(filter: FilterPreset, adj: AdjustmentConfig): FloatArray {
        val cm = ColorMatrix()

        // Filter preset matrix
        val presetMatrix = when (filter) {
            FilterPreset.NORMAL -> ColorMatrix()
            FilterPreset.VIVID -> ColorMatrix().apply { setSaturation(1.45f) }
            FilterPreset.BW -> ColorMatrix().apply { setSaturation(0f) }
            FilterPreset.WARM -> ColorMatrix(floatArrayOf(
                1.12f, 0f, 0f, 0f, 12f,
                0f, 1.02f, 0f, 0f, 4f,
                0f, 0f, 0.88f, 0f, -10f,
                0f, 0f, 0f, 1f, 0f
            ))
            FilterPreset.COOL -> ColorMatrix(floatArrayOf(
                0.90f, 0f, 0f, 0f, -6f,
                0f, 1.02f, 0f, 0f, 4f,
                0f, 0f, 1.18f, 0f, 14f,
                0f, 0f, 0f, 1f, 0f
            ))
            FilterPreset.CINEMATIC -> ColorMatrix(floatArrayOf(
                1.08f, 0f, 0f, 0f, -8f,
                0f, 1.02f, 0f, 0f, -2f,
                0f, 0f, 1.10f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            ))
            FilterPreset.BOLLYWOOD -> ColorMatrix(floatArrayOf(
                1.18f, 0.05f, 0f, 0f, 10f,
                0.02f, 1.08f, 0f, 0f, 6f,
                0f, 0f, 0.92f, 0f, -4f,
                0f, 0f, 0f, 1f, 0f
            ))
            FilterPreset.GOLDEN -> ColorMatrix(floatArrayOf(
                1.20f, 0.08f, 0f, 0f, 16f,
                0f, 1.10f, 0f, 0f, 8f,
                0f, 0f, 0.78f, 0f, -14f,
                0f, 0f, 0f, 1f, 0f
            ))
            FilterPreset.VINTAGE -> ColorMatrix(floatArrayOf(
                0.95f, 0.25f, 0.05f, 0f, 14f,
                0.08f, 0.90f, 0.08f, 0f, 8f,
                0.04f, 0.12f, 0.75f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            ))
            FilterPreset.CYBERPUNK -> ColorMatrix(floatArrayOf(
                1.18f, 0f, 0.12f, 0f, 6f,
                0f, 0.92f, 0.18f, 0f, -4f,
                0.15f, 0f, 1.25f, 0f, 18f,
                0f, 0f, 0f, 1f, 0f
            ))
        }
        cm.postConcat(presetMatrix)

        // Saturation adjustment
        if (abs(adj.saturation - 1f) > 0.01f) {
            val sat = ColorMatrix().apply { setSaturation(adj.saturation) }
            cm.postConcat(sat)
        }

        // Contrast + Brightness + Warmth
        val c = adj.contrast
        val b = adj.brightness * 255f
        val wShift = adj.warmth * 35f
        val t = 0.5f * (1f - c) * 255f + b
        val adjMatrix = ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, t + wShift,
            0f, c, 0f, 0f, t,
            0f, 0f, c, 0f, t - wShift,
            0f, 0f, 0f, 1f, 0f
        ))
        cm.postConcat(adjMatrix)
        return cm.array
    }

    /**
     * Real-time Chroma Key processor for a Bitmap preview frame.
     */
    fun applyChromaKey(
        src: Bitmap,
        keyColorInt: Int,
        similarity: Float,
        smoothness: Float
    ): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val kr = Color.red(keyColorInt)
        val kg = Color.green(keyColorInt)
        val kb = Color.blue(keyColorInt)
        val maxDist = 441.67f
        val simThresh = similarity.coerceIn(0.05f, 0.85f) * maxDist
        val smoothRange = (smoothness.coerceIn(0.01f, 0.45f) * maxDist).coerceAtLeast(1f)

        for (i in pixels.indices) {
            val px = pixels[i]
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            val dr = (r - kr).toFloat()
            val dg = (g - kg).toFloat()
            val db = (b - kb).toFloat()
            val dist = kotlin.math.sqrt(dr * dr + dg * dg + db * db)

            when {
                dist < simThresh -> pixels[i] = Color.TRANSPARENT
                dist < simThresh + smoothRange -> {
                    val alpha = ((dist - simThresh) / smoothRange * 255f).toInt().coerceIn(0, 255)
                    pixels[i] = Color.argb(alpha, r, g, b)
                }
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private val thumbCache = mutableMapOf<String, Bitmap>()

    fun loadThumbnailBitmap(context: Context, uriString: String, timeMs: Long, isImage: Boolean): Bitmap? {
        val key = "$uriString@${timeMs / 1000L}"
        thumbCache[key]?.let { return it }
        val bmp = runCatching {
            val uri = Uri.parse(uriString)
            val raw = extractFrameBitmap(context, uri, timeMs, isImage) ?: return@runCatching null
            val targetH = 112
            val ratio = raw.width.toFloat() / raw.height.coerceAtLeast(1).toFloat()
            val targetW = (targetH * ratio).toInt().coerceIn(64, 200)
            Bitmap.createScaledBitmap(raw, targetW, targetH, true)
        }.getOrNull()
        if (bmp != null) {
            if (thumbCache.size > 60) thumbCache.clear()
            thumbCache[key] = bmp
        }
        return bmp
    }

    fun formatTimeMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        val tenths = (ms % 1000L) / 100L
        return "%02d:%02d.%d".format(min, sec, tenths)
    }

    fun formatTimeShort(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return "%02d:%02d".format(min, sec)
    }
}
