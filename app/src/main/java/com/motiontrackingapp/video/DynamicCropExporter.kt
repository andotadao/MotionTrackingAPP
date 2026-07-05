package com.motiontrackingapp.video

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.Collections

interface DynamicCropExporter {
    fun export(context: Context, request: ExportRequest): ExportHandle
}

data class ExportRequest(
    val inputUri: Uri,
    val outputPath: String,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val aspect: CropAspect,
    val cropKeyframes: List<CropKeyframe>,
    val onCompleted: (String) -> Unit = {},
    val onError: (Throwable) -> Unit = {}
)

data class ExportHandle(
    val outputPath: String,
    val cancel: () -> Unit,
    val progressPercent: () -> Int?
)

@UnstableApi
class Media3DynamicCropExporter : DynamicCropExporter {
    override fun export(context: Context, request: ExportRequest): ExportHandle {
        cleanupStaleExportTemps(context, keepPath = request.outputPath)
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    Thread {
                        runCatching {
                            saveVideoToGallery(context, File(request.outputPath))
                        }.onSuccess { galleryLocation ->
                            request.onCompleted(galleryLocation)
                        }.onFailure { error ->
                            request.onError(error)
                        }
                    }.start()
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    File(request.outputPath).delete()
                    request.onError(exportException)
                }
            })
            .build()
        val outputSize = request.aspect.exportSize()
        val mediaItem = MediaItem.Builder()
            .setUri(request.inputUri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(request.trimStartMs)
                    .setEndPositionMs(request.trimEndMs)
                    .build()
            )
            .build()
        val effects = Effects(
            Collections.emptyList(),
            listOf(
                DynamicCropMatrixTransformation(
                    aspect = request.aspect,
                    keyframes = request.cropKeyframes.ifEmpty {
                        listOf(CropKeyframe(request.trimStartMs, 0.5f, 0.5f, 0.72f))
                    },
                    trimStartMs = request.trimStartMs,
                    outputWidth = outputSize.width,
                    outputHeight = outputSize.height
                ) as Effect
            )
        )
        val edited = EditedMediaItem.Builder(mediaItem)
            .setEffects(effects)
            .build()

        transformer.start(edited, request.outputPath)

        return ExportHandle(
            outputPath = request.outputPath,
            cancel = {
                transformer.cancel()
                File(request.outputPath).delete()
            },
            progressPercent = {
                val holder = ProgressHolder()
                when (transformer.getProgress(holder)) {
                    Transformer.PROGRESS_STATE_AVAILABLE -> holder.progress
                    Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY -> 0
                    Transformer.PROGRESS_STATE_NOT_STARTED -> null
                    Transformer.PROGRESS_STATE_UNAVAILABLE -> null
                    else -> null
                }
            }
        )
    }

    private fun cleanupStaleExportTemps(context: Context, keepPath: String) {
        val keepFile = File(keepPath)
        context.cacheDir
            ?.listFiles { file -> file.name.startsWith("motiontrack_") && file.extension == "mp4" }
            ?.filter { it.absolutePath != keepFile.absolutePath }
            ?.forEach { it.delete() }
    }

    private fun saveVideoToGallery(context: Context, source: File): String {
        if (!source.exists()) error("Export file was not created.")
        val fileName = source.name
        val displayLocation = "Movies/MotionTrack Studio/$fileName"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, MimeTypes.VIDEO_MP4)
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/MotionTrack Studio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create gallery entry.")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Could not open gallery output stream.")
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (error: Throwable) {
                resolver.delete(uri, null, null)
                throw error
            } finally {
                source.delete()
            }
            return displayLocation
        }

        try {
            val moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            val outputDir = File(moviesDir, "MotionTrack Studio").apply { mkdirs() }
            val outputFile = File(outputDir, fileName)
            source.inputStream().use { input ->
                outputFile.outputStream().use { output -> input.copyTo(output) }
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(outputFile.absolutePath),
                arrayOf(MimeTypes.VIDEO_MP4),
                null
            )
            return outputFile.absolutePath
        } finally {
            source.delete()
        }
    }

    private fun CropAspect.exportSize(): ExportSize {
        return when (this) {
            CropAspect.VerticalShorts -> ExportSize(1080, 1920)
            CropAspect.Square -> ExportSize(1080, 1080)
            CropAspect.Portrait -> ExportSize(1080, 1350)
            CropAspect.Landscape -> ExportSize(1920, 1080)
        }
    }

    private data class ExportSize(val width: Int, val height: Int)
}
