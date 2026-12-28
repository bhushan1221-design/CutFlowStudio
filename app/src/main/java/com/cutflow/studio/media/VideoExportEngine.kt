package com.cutflow.studio.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.*
import com.cutflow.studio.model.ProjectData
import java.io.File
import java.io.FileInputStream

interface ExportCallback {
    fun onProgress(percent: Int)
    fun onSuccess(outputFile: File, galleryUri: Uri?)
    fun onError(message: String)
}

@OptIn(UnstableApi::class)
class VideoExportEngine(private val context: Context) {

    private var activeTransformer: Transformer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var progressRunnable: Runnable? = null

    fun exportProject(project: ProjectData, callback: ExportCallback) {
        if (project.clips.isEmpty()) {
            callback.onError("Add at least one video or image clip before exporting.")
            return
        }

        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = project.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "CutFlow" }
        val outFile = File(outDir, "${safeName}_${System.currentTimeMillis()}.mp4")

        val editedItems = project.clips.map { clip ->
            val uri = Uri.parse(clip.uriString)
            val mediaItemBuilder = MediaItem.Builder().setUri(uri)

            if (clip.isImage) {
                mediaItemBuilder.setImageDurationMs(clip.effectiveDurationMs)
            } else {
                mediaItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 300L))
                        .build()
                )
            }

            val videoEffects = mutableListOf<androidx.media3.common.Effect>()
            if (clip.rotationDegrees != 0 || clip.flipHorizontal) {
                videoEffects.add(
                    ScaleAndRotateTransformation.Builder()
                        .setRotationDegrees(clip.rotationDegrees.toFloat())
                        .setScale(if (clip.flipHorizontal) -1f else 1f, 1f)
                        .build()
                )
            }

            // Output resolution normalization
            val targetH = project.exportResolution.heightPx
            val targetW = (targetH * project.aspectRatio.ratio).toInt().let { if (it % 2 == 0) it else it + 1 }
            videoEffects.add(
                Presentation.createForWidthAndHeight(
                    targetW.coerceAtLeast(360),
                    targetH.coerceAtLeast(360),
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            )

            EditedMediaItem.Builder(mediaItemBuilder.build())
                .setRemoveAudio(clip.volume <= 0.01f || clip.isImage)
                .setFrameRate(30)
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
        }

        val sequence = EditedMediaItemSequence(editedItems)
        val composition = Composition.Builder(listOf(sequence)).build()

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopProgressPolling()
                    val galleryUri = saveToGalleryMovies(outFile, outFile.name)
                    callback.onProgress(100)
                    callback.onSuccess(outFile, galleryUri)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    stopProgressPolling()
                    callback.onError(exportException.message ?: "Video export failed.")
                }
            })
            .build()

        activeTransformer = transformer
        transformer.start(composition, outFile.absolutePath)

        val holder = ProgressHolder()
        progressRunnable = object : Runnable {
            override fun run() {
                val state = transformer.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    callback.onProgress(holder.progress.coerceIn(0, 99))
                }
                mainHandler.postDelayed(this, 250L)
            }
        }
        mainHandler.post(progressRunnable!!)
    }

    fun cancel() {
        stopProgressPolling()
        activeTransformer?.cancel()
        activeTransformer = null
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun saveToGalleryMovies(file: File, displayName: String): Uri? {
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CutFlow")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        }.getOrNull()
    }
}
