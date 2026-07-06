package com.motiontrackingapp.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MediaPipePoseTrackingAnalyzer {
    fun analyze(context: Context, project: MotionProject): TrackingResult {
        if (!isSupportedRuntime()) {
            return TrackingResult(emptyList(), listOf("MediaPipe skipped on this emulator/runtime; using fallback tracker."))
        }
        val sourceUri = project.sourceUri ?: return TrackingResult(emptyList(), listOf("No source video."))
        val trimStart = project.trimStartMs
        val trimEnd = if (project.trimEndMs > trimStart) project.trimEndMs else project.durationMs
        if (trimEnd <= trimStart) return TrackingResult(emptyList(), listOf("Invalid trim range."))

        val retriever = MediaMetadataRetriever()
        val landmarker = createPoseLandmarker(context)

        return try {
            retriever.setDataSource(context, sourceUri)
            val times = sampleTimes(trimStart, trimEnd)
            val samples = detectSamples(retriever, landmarker, times)
            val guide = buildSmartAnchorGuide(project, samples)
                ?: return TrackingResult(emptyList(), listOf("MediaPipe could not build a six-point anchor guide."))

            val rawTrack = trackWithSmartAnchor(samples, project, guide)
            val smoothed = smooth(rawTrack.map { it.keyframe })
            val keyframes = simplify(smoothed, project.manualKeyframes + guide.seedKeyframe)
            TrackingResult(
                cropKeyframes = mergeAnchors(keyframes, project.manualKeyframes + guide.seedKeyframe),
                warnings = buildList {
                    add("MediaPipe Pose Landmarker tracked ${keyframes.size} crop keyframes.")
                    add("Smart anchor seed at ${guide.seedTimeMs} ms with ${guide.visiblePartCount} visible body parts.")
                    if (guide.occlusionCorrections > 0) add("Corrected ${guide.occlusionCorrections} low-visibility body-part samples.")
                },
                poseDebugFrames = samples.mapNotNull { sample ->
                    sample.pose?.let { pose ->
                        PoseDebugFrame(
                            timeMs = sample.timeMs,
                            landmarks = pose.allLandmarks.map {
                                PoseDebugLandmark(it.x, it.y, it.visibility)
                            }
                        )
                    }
                }
            )
        } catch (error: RuntimeException) {
            TrackingResult(emptyList(), listOf(error.message ?: "MediaPipe pose tracking failed."))
        } finally {
            landmarker.close()
            retriever.release()
        }
    }

    fun findBestGuideFrame(context: Context, project: MotionProject): Long? {
        if (!isSupportedRuntime()) return null
        val sourceUri = project.sourceUri ?: return null
        val trimStart = project.trimStartMs
        val trimEnd = if (project.trimEndMs > trimStart) project.trimEndMs else project.durationMs
        if (trimEnd <= trimStart) return null

        val retriever = MediaMetadataRetriever()
        val landmarker = createPoseLandmarker(context)
        return try {
            retriever.setDataSource(context, sourceUri)
            detectSamples(retriever, landmarker, sampleTimes(trimStart, trimEnd, targetCount = 42))
                .maxByOrNull { it.stabilityScore }
                ?.timeMs
        } finally {
            landmarker.close()
            retriever.release()
        }
    }

    private fun createPoseLandmarker(context: Context): PoseLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("pose_landmarker_lite.task")
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.VIDEO)
            .setMinPoseDetectionConfidence(0.45f)
            .setMinPosePresenceConfidence(0.45f)
            .setMinTrackingConfidence(0.42f)
            .build()
        return PoseLandmarker.createFromOptions(context, options)
    }

    private fun detectSamples(
        retriever: MediaMetadataRetriever,
        landmarker: PoseLandmarker,
        timesMs: List<Long>
    ): List<PoseFrameSample> {
        return timesMs.mapNotNull { timeMs ->
            val bitmap = retriever.frameAt(timeMs)?.scaledForPose() ?: return@mapNotNull null
            val result = landmarker.detectForVideo(BitmapImageBuilder(bitmap).build(), timeMs)
            val pose = result.toPoseSkeleton() ?: return@mapNotNull PoseFrameSample(timeMs, null)
            PoseFrameSample(timeMs, pose)
        }
    }

    private fun buildSmartAnchorGuide(
        project: MotionProject,
        samples: List<PoseFrameSample>
    ): SmartAnchorGuide? {
        val userAnchors = project.bodyLandmarks
            .filter { it.x in 0f..1f && it.y in 0f..1f }
        val seedTime = userAnchors
            .groupingBy { it.timeMs }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?: samples.maxByOrNull { it.stabilityScore }?.timeMs
            ?: return null
        val userAtSeed = userAnchors.filter { abs(it.timeMs - seedTime) <= 400L }
        if (userAtSeed.size < 3) return null

        val center = userAtSeed.guidedCenter()
        val seedPose = samples.minByOrNull { abs(it.timeMs - seedTime) }?.pose
        val offsets = BodyLandmarkKind.values().associateWith { kind ->
            val user = userAtSeed.firstOrNull { it.kind == kind }
            val posePart = seedPose?.part(kind)
            when {
                user != null -> AnchorOffset(user.x - center.x, user.y - center.y, 1f)
                posePart != null -> AnchorOffset(posePart.x - center.x, posePart.y - center.y, posePart.visibility)
                else -> AnchorOffset(0f, 0f, 0f)
            }
        }
        val bounds = userAtSeed.bounds().expanded(0.18f)
        val scale = project.cropScale
        return SmartAnchorGuide(
            seedTimeMs = seedTime,
            center = center,
            offsets = offsets,
            bounds = bounds,
            seedKeyframe = CropKeyframe(seedTime, center.x, center.y, scale),
            visiblePartCount = offsets.values.count { it.visibility >= 0.35f }
        )
    }

    private fun trackWithSmartAnchor(
        samples: List<PoseFrameSample>,
        project: MotionProject,
        guide: SmartAnchorGuide
    ): List<TrackPoint> {
        val ordered = samples.sortedBy { it.timeMs }
        val seedIndex = ordered.indexOfFirst { it.timeMs >= guide.seedTimeMs }.coerceAtLeast(0)
        val backward = traceDirection(ordered.take(seedIndex + 1).asReversed(), project, guide)
        val forward = traceDirection(ordered.drop(seedIndex), project, guide)
        guide.occlusionCorrections = backward.count { it.correctedOcclusion } + forward.count { it.correctedOcclusion }
        return (backward + forward).distinctBy { it.keyframe.timeMs }.sortedBy { it.keyframe.timeMs }
    }

    private fun traceDirection(
        samples: List<PoseFrameSample>,
        project: MotionProject,
        guide: SmartAnchorGuide
    ): List<TrackPoint> {
        val points = mutableListOf<TrackPoint>()
        var state = MotionState(guide.center.x, guide.center.y, 0f, 0f, project.cropScale)
        samples.forEach { sample ->
            val estimate = sample.pose?.estimateCenter(guide, state)
            val next = if (estimate != null) {
                val weight = (0.28f + estimate.confidence * 0.52f).coerceIn(0.24f, 0.82f)
                val nextX = state.centerX + (estimate.center.x - state.centerX) * weight
                val nextY = state.centerY + (estimate.center.y - state.centerY) * weight
                state = MotionState(
                    centerX = nextX.coerceIn(0.08f, 0.92f),
                    centerY = nextY.coerceIn(0.08f, 0.92f),
                    velocityX = (nextX - state.centerX).coerceIn(-0.08f, 0.08f),
                    velocityY = (nextY - state.centerY).coerceIn(-0.10f, 0.10f),
                    scale = project.cropScale
                )
                TrackPoint(CropKeyframe(sample.timeMs, state.centerX, state.centerY, project.cropScale), estimate.confidence, estimate.correctedOcclusion)
            } else {
                state = state.predicted()
                TrackPoint(CropKeyframe(sample.timeMs, state.centerX, state.centerY, project.cropScale), 0.08f, true)
            }
            points += next
        }
        return points
    }

    private fun PoseSkeleton.estimateCenter(
        guide: SmartAnchorGuide,
        previous: MotionState
    ): CenterEstimate? {
        val votes = BodyLandmarkKind.values().mapNotNull { kind ->
            val part = part(kind) ?: return@mapNotNull null
            val offset = guide.offsets[kind] ?: return@mapNotNull null
            val visibility = part.visibility.coerceIn(0f, 1f)
            val predictedX = part.x - offset.dx
            val predictedY = part.y - offset.dy
            val motionDistance = abs(predictedX - previous.centerX) + abs(predictedY - previous.centerY)
            val motionScore = (1f - motionDistance / 0.55f).coerceIn(0f, 1f)
            val weight = (visibility * 0.72f + motionScore * 0.28f) * offset.visibility.coerceAtLeast(0.25f)
            WeightedVote(Point(predictedX, predictedY), weight, visibility < OCCLUSION_VISIBILITY)
        }
        if (votes.isEmpty()) return null
        val reliable = votes.filter { it.weight >= 0.18f }
        val used = reliable.ifEmpty {
            votes.map { it.copy(point = Point(previous.centerX, previous.centerY), weight = 0.12f, correctedOcclusion = true) }
        }
        val total = used.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.001f)
        val center = Point(
            x = used.sumOf { (it.point.x * it.weight).toDouble() }.toFloat() / total,
            y = used.sumOf { (it.point.y * it.weight).toDouble() }.toFloat() / total
        )
        val confidence = (total / BodyLandmarkKind.values().size.toFloat()).coerceIn(0f, 1f)
        return CenterEstimate(center, confidence, used.any { it.correctedOcclusion })
    }

    private fun PoseLandmarkerResult.toPoseSkeleton(): PoseSkeleton? {
        val pose = landmarks().firstOrNull() ?: return null
        if (pose.size < 33) return null
        fun landmark(index: Int): LandmarkPoint {
            val item = pose[index]
            return LandmarkPoint(
                x = item.x().coerceIn(0f, 1f),
                y = item.y().coerceIn(0f, 1f),
                visibility = item.visibility().orElse(0f).coerceIn(0f, 1f)
            )
        }
        return PoseSkeleton(
            allLandmarks = List(33) { landmark(it) },
            nose = landmark(0),
            leftShoulder = landmark(11),
            rightShoulder = landmark(12),
            leftElbow = landmark(13),
            rightElbow = landmark(14),
            leftWrist = landmark(15),
            rightWrist = landmark(16),
            leftHip = landmark(23),
            rightHip = landmark(24),
            leftKnee = landmark(25),
            rightKnee = landmark(26),
            leftAnkle = landmark(27),
            rightAnkle = landmark(28)
        )
    }

    private fun PoseSkeleton.part(kind: BodyLandmarkKind): LandmarkPoint? =
        when (kind) {
            BodyLandmarkKind.Face -> nose
            BodyLandmarkKind.Torso -> averageOf(leftShoulder, rightShoulder, leftHip, rightHip)
            BodyLandmarkKind.LeftHand -> averageOf(leftElbow, leftWrist)
            BodyLandmarkKind.RightHand -> averageOf(rightElbow, rightWrist)
            BodyLandmarkKind.LeftFoot -> averageOf(leftKnee, leftAnkle)
            BodyLandmarkKind.RightFoot -> averageOf(rightKnee, rightAnkle)
        }

    private fun averageOf(vararg landmarks: LandmarkPoint): LandmarkPoint {
        val totalVisibility = landmarks.sumOf { it.visibility.toDouble() }.toFloat().coerceAtLeast(0.001f)
        return LandmarkPoint(
            x = landmarks.sumOf { (it.x * it.visibility).toDouble() }.toFloat() / totalVisibility,
            y = landmarks.sumOf { (it.y * it.visibility).toDouble() }.toFloat() / totalVisibility,
            visibility = landmarks.map { it.visibility }.average().toFloat()
        )
    }

    private fun List<UserBodyLandmark>.guidedCenter(): Point {
        val torso = firstOrNull { it.kind == BodyLandmarkKind.Torso }
        val face = firstOrNull { it.kind == BodyLandmarkKind.Face }
        return if (torso != null && face != null) {
            Point(torso.x * 0.62f + face.x * 0.38f, torso.y * 0.66f + face.y * 0.34f)
        } else {
            Point(map { it.x }.average().toFloat(), map { it.y }.average().toFloat())
        }
    }

    private fun List<UserBodyLandmark>.bounds(): Bounds {
        return Bounds(
            left = minOf { it.x },
            top = minOf { it.y },
            right = maxOf { it.x },
            bottom = maxOf { it.y }
        )
    }

    private fun sampleTimes(trimStartMs: Long, trimEndMs: Long, targetCount: Int = 90): List<Long> {
        val durationMs = (trimEndMs - trimStartMs).coerceAtLeast(1L)
        val count = max(18, min(targetCount, (durationMs / 420L).toInt().coerceAtLeast(18)))
        return List(count) { index ->
            trimStartMs + durationMs * index / (count - 1).coerceAtLeast(1)
        }
    }

    private fun MediaMetadataRetriever.frameAt(timeMs: Long): Bitmap? =
        getFrameAtTime(timeMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)

    private fun Bitmap.scaledForPose(maxLongSide: Int = 960): Bitmap {
        val longSide = max(width, height)
        if (longSide <= maxLongSide) return this
        val ratio = maxLongSide.toFloat() / longSide.toFloat()
        return Bitmap.createScaledBitmap(
            this,
            (width * ratio).roundToInt().coerceAtLeast(1),
            (height * ratio).roundToInt().coerceAtLeast(1),
            true
        )
    }

    private fun MotionState.predicted(): MotionState =
        copy(
            centerX = (centerX + velocityX * 0.72f).coerceIn(0.08f, 0.92f),
            centerY = (centerY + velocityY * 0.72f).coerceIn(0.08f, 0.92f),
            velocityX = velocityX * 0.72f,
            velocityY = velocityY * 0.72f
        )

    private fun smooth(keyframes: List<CropKeyframe>): List<CropKeyframe> {
        if (keyframes.size < 3) return keyframes
        return keyframes.mapIndexed { index, current ->
            if (index == 0 || index == keyframes.lastIndex) {
                current
            } else {
                val previous = keyframes[index - 1]
                val next = keyframes[index + 1]
                current.copy(
                    centerX = (previous.centerX + current.centerX * 2f + next.centerX) / 4f,
                    centerY = (previous.centerY + current.centerY * 2f + next.centerY) / 4f
                )
            }
        }
    }

    private fun simplify(keyframes: List<CropKeyframe>, anchors: List<CropKeyframe>): List<CropKeyframe> {
        if (keyframes.size <= 36) return keyframes
        val anchorTimes = anchors.map { it.timeMs }.toSet()
        return keyframes.filterIndexed { index, keyframe ->
            index == 0 ||
                index == keyframes.lastIndex ||
                index % 2 == 0 ||
                anchorTimes.any { abs(it - keyframe.timeMs) <= 260L }
        }
    }

    private fun mergeAnchors(keyframes: List<CropKeyframe>, anchors: List<CropKeyframe>): List<CropKeyframe> {
        val auto = keyframes.filter { keyframe -> anchors.none { abs(it.timeMs - keyframe.timeMs) <= 260L } }
        return (auto + anchors).distinctBy { it.timeMs }.sortedBy { it.timeMs }
    }

    private val PoseFrameSample.stabilityScore: Float
        get() = pose?.stabilityScore ?: 0f

    private val PoseSkeleton.stabilityScore: Float
        get() {
            val parts = BodyLandmarkKind.values().mapNotNull { part(it) }
            val visibility = parts.map { it.visibility }.average().toFloat()
            val spread = sqrt((boundsWidth().pow(2) + boundsHeight().pow(2))).coerceIn(0f, 1f)
            return visibility * 0.78f + spread * 0.22f
        }

    private fun PoseSkeleton.boundsWidth(): Float {
        val points = listOf(nose, leftWrist, rightWrist, leftAnkle, rightAnkle, leftShoulder, rightShoulder, leftHip, rightHip)
        return (points.maxOf { it.x } - points.minOf { it.x }).coerceAtLeast(0.001f)
    }

    private fun PoseSkeleton.boundsHeight(): Float {
        val points = listOf(nose, leftWrist, rightWrist, leftAnkle, rightAnkle, leftShoulder, rightShoulder, leftHip, rightHip)
        return (points.maxOf { it.y } - points.minOf { it.y }).coerceAtLeast(0.001f)
    }

    private data class PoseFrameSample(val timeMs: Long, val pose: PoseSkeleton?)
    private data class Point(val x: Float, val y: Float)
    private data class AnchorOffset(val dx: Float, val dy: Float, val visibility: Float)
    private data class WeightedVote(val point: Point, val weight: Float, val correctedOcclusion: Boolean)
    private data class CenterEstimate(val center: Point, val confidence: Float, val correctedOcclusion: Boolean)
    private data class LandmarkPoint(val x: Float, val y: Float, val visibility: Float)
    private data class TrackPoint(val keyframe: CropKeyframe, val confidence: Float, val correctedOcclusion: Boolean)
    private data class MotionState(val centerX: Float, val centerY: Float, val velocityX: Float, val velocityY: Float, val scale: Float)

    private data class PoseSkeleton(
        val allLandmarks: List<LandmarkPoint>,
        val nose: LandmarkPoint,
        val leftShoulder: LandmarkPoint,
        val rightShoulder: LandmarkPoint,
        val leftElbow: LandmarkPoint,
        val rightElbow: LandmarkPoint,
        val leftWrist: LandmarkPoint,
        val rightWrist: LandmarkPoint,
        val leftHip: LandmarkPoint,
        val rightHip: LandmarkPoint,
        val leftKnee: LandmarkPoint,
        val rightKnee: LandmarkPoint,
        val leftAnkle: LandmarkPoint,
        val rightAnkle: LandmarkPoint
    )

    private data class SmartAnchorGuide(
        val seedTimeMs: Long,
        val center: Point,
        val offsets: Map<BodyLandmarkKind, AnchorOffset>,
        val bounds: Bounds,
        val seedKeyframe: CropKeyframe,
        val visiblePartCount: Int,
        var occlusionCorrections: Int = 0
    )

    private data class Bounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0.001f)
        val height: Float get() = (bottom - top).coerceAtLeast(0.001f)

        fun expanded(ratio: Float): Bounds {
            val padX = width * ratio
            val padY = height * ratio
            return Bounds(
                left = (left - padX).coerceIn(0f, 1f),
                top = (top - padY).coerceIn(0f, 1f),
                right = (right + padX).coerceIn(0f, 1f),
                bottom = (bottom + padY).coerceIn(0f, 1f)
            )
        }
    }

    private companion object {
        const val OCCLUSION_VISIBILITY = 0.34f

        fun isSupportedRuntime(): Boolean {
            val abis = Build.SUPPORTED_ABIS.joinToString(",").lowercase()
            val fingerprint = Build.FINGERPRINT.lowercase()
            val model = Build.MODEL.lowercase()
            val product = Build.PRODUCT.lowercase()
            val manufacturer = Build.MANUFACTURER.lowercase()
            val isEmulator = fingerprint.contains("generic") ||
                fingerprint.contains("emulator") ||
                model.contains("sdk") ||
                model.contains("emulator") ||
                product.contains("sdk") ||
                product.contains("emulator") ||
                manufacturer.contains("genymotion")
            val isArm64 = abis.contains("arm64-v8a")
            return isArm64 && !isEmulator
        }
    }
}
