package com.motiontrackingapp.video

import android.content.Context
import androidx.media3.common.MediaItem
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions

interface TrackingPipeline {
    suspend fun analyze(context: Context, request: TrackingRequest): TrackingResult
}

data class TrackingRequest(
    val mediaItem: MediaItem,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val initialTarget: TargetBox,
    val cropAspect: CropAspect
)

data class TrackingResult(
    val cropKeyframes: List<CropKeyframe>,
    val warnings: List<String> = emptyList(),
    val poseDebugFrames: List<PoseDebugFrame> = emptyList()
)

class MlKitTrackingPipeline : TrackingPipeline {
    private val detector: ObjectDetector by lazy {
        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
        ObjectDetection.getClient(options)
    }

    override suspend fun analyze(context: Context, request: TrackingRequest): TrackingResult {
        // Production implementation:
        // 1. Decode frames from the trimmed segment with MediaMetadataRetriever or MediaCodec.
        // 2. Run ML Kit object tracking against sampled frames.
        // 3. Associate detections with request.initialTarget using IoU and center distance.
        // 4. Smooth target centers, convert them to crop centers, and emit editable keyframes.
        // 5. Fall back to optical-flow/template matching where ML Kit loses the target.
        return TrackingResult(
            cropKeyframes = emptyList(),
            warnings = listOf("ML Kit tracking pipeline is not wired yet. The app currently uses TemplateTrackingAnalyzer for decoded-frame tracking.")
        )
    }
}
