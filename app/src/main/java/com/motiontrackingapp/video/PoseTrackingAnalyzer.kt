package com.motiontrackingapp.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class PoseTrackingAnalyzer {
    suspend fun analyze(context: Context, project: MotionProject): TrackingResult {
        val sourceUri = project.sourceUri ?: return TrackingResult(emptyList(), listOf("No source video."))
        val trimStart = project.trimStartMs
        val trimEnd = if (project.trimEndMs > trimStart) project.trimEndMs else project.durationMs
        if (trimEnd <= trimStart) return TrackingResult(emptyList(), listOf("Invalid trim range."))

        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
        val detector = PoseDetection.getClient(options)
        val retriever = MediaMetadataRetriever()

        return try {
            retriever.setDataSource(context, sourceUri)
            val userTargetAnchor = project.targetBox?.let { target ->
                CropKeyframe(
                    timeMs = project.targetTimeMs.coerceIn(trimStart, trimEnd),
                    centerX = (target.x + target.width / 2f).coerceIn(0f, 1f),
                    centerY = (target.y + target.height / 2f).coerceIn(0f, 1f),
                    scale = project.cropScale
                )
            }
            val landmarkGuidance = project.landmarkGuidance(trimStart, trimEnd)
            val manualAnchors = (project.manualKeyframes + (landmarkGuidance?.anchors.orEmpty()) + listOfNotNull(userTargetAnchor))
                .distinctBy { it.timeMs }
                .sortedBy { it.timeMs }
            val sampleTimes = (sampleTimes(trimStart, trimEnd) + manualAnchors.map { it.timeMs })
                .distinct()
                .sorted()
            val targetHint = landmarkGuidance?.center ?: project.targetBox?.let { it.x + it.width / 2f to it.y + it.height / 2f }

            val firstPassSamples = detectSamples(retriever, detector, sampleTimes)
            val firstPassTrack = buildTrack(firstPassSamples, project, manualAnchors, targetHint, landmarkGuidance)
            val adaptiveTimes = adaptiveSampleTimes(firstPassTrack, sampleTimes, trimStart, trimEnd)
            val adaptiveSamples = detectSamples(retriever, detector, adaptiveTimes)
            val allSamples = (firstPassSamples + adaptiveSamples).distinctBy { it.timeMs }.sortedBy { it.timeMs }
            val rawTrack = buildTrack(allSamples, project, manualAnchors, targetHint, landmarkGuidance)

            val smoothedKeyframes = smoothKeyframes(rawTrack)
            val keyframes = simplifyKeyframes(smoothedKeyframes, manualAnchors)
            TrackingResult(
                cropKeyframes = mergeManualAnchors(keyframes, manualAnchors),
                warnings = buildList {
                    add("Pose tracker generated ${keyframes.size} crop keyframes.")
                    if (smoothedKeyframes.size > keyframes.size) add("Reduced ${smoothedKeyframes.size - keyframes.size} low-motion keyframes for smoother motion.")
                    if (adaptiveTimes.isNotEmpty()) add("Added ${adaptiveTimes.size} focused samples in uncertain motion sections.")
                    if (userTargetAnchor != null) add("Used selected target as an analysis anchor.")
                    if (landmarkGuidance != null) add("Used ${landmarkGuidance.count} body landmark points as a guided tracking model.")
                    if (project.manualKeyframes.isNotEmpty()) add("Applied ${project.manualKeyframes.size} manual refine anchors.")
                    if (keyframes.size < 6) add("Pose detection was sparse. Trim closer to the climbing section or select a larger visible person.")
                }
            )
        } catch (error: RuntimeException) {
            TrackingResult(emptyList(), listOf(error.message ?: "Pose tracking failed."))
        } finally {
            detector.close()
            retriever.release()
        }
    }

    private fun MotionProject.landmarkGuidance(
        trimStartMs: Long,
        trimEndMs: Long
    ): LandmarkGuidance? {
        val valid = bodyLandmarks
            .filter { it.x in 0f..1f && it.y in 0f..1f }
            .filter { it.timeMs in trimStartMs..trimEndMs }
        if (valid.size < 3) return null

        val centerX = valid.weightedBodyCenterX().coerceIn(0f, 1f)
        val centerY = valid.weightedBodyCenterY().coerceIn(0f, 1f)
        val minX = valid.minOf { it.x }
        val maxX = valid.maxOf { it.x }
        val minY = valid.minOf { it.y }
        val maxY = valid.maxOf { it.y }
        val bodySpan = max(maxX - minX, maxY - minY).coerceAtLeast(0.08f)
        val anchorScale = max(cropScale, (bodySpan * 1.65f).coerceIn(0.42f, 0.94f))
        val anchorTime = valid
            .groupingBy { it.timeMs }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?: valid.first().timeMs

        return LandmarkGuidance(
            center = centerX to centerY,
            bounds = LandmarkBounds(
                left = minX,
                top = minY,
                right = maxX,
                bottom = maxY
            ).expanded(0.18f),
            count = valid.size,
            anchors = listOf(
                CropKeyframe(
                    timeMs = anchorTime.coerceIn(trimStartMs, trimEndMs),
                    centerX = centerX,
                    centerY = centerY,
                    scale = anchorScale
                )
            )
        )
    }

    private fun List<UserBodyLandmark>.weightedBodyCenterX(): Float {
        val torso = firstOrNull { it.kind == BodyLandmarkKind.Torso }
        val face = firstOrNull { it.kind == BodyLandmarkKind.Face }
        if (torso != null && face != null) {
            return torso.x * 0.62f + face.x * 0.38f
        }
        return map { it.x }.average().toFloat()
    }

    private fun List<UserBodyLandmark>.weightedBodyCenterY(): Float {
        val torso = firstOrNull { it.kind == BodyLandmarkKind.Torso }
        val face = firstOrNull { it.kind == BodyLandmarkKind.Face }
        if (torso != null && face != null) {
            return torso.y * 0.66f + face.y * 0.34f
        }
        return map { it.y }.average().toFloat()
    }

    private suspend fun detectSamples(
        retriever: MediaMetadataRetriever,
        detector: com.google.mlkit.vision.pose.PoseDetector,
        timesMs: List<Long>
    ): List<PoseSample> {
        return timesMs.mapNotNull { timeMs ->
            val frame = retriever.frameAt(timeMs)?.scaledForPose() ?: return@mapNotNull null
            val pose = detector.processBitmap(frame)
            PoseSample(timeMs = timeMs, detection = pose?.toDetection(frame.width, frame.height))
        }
    }

    private fun buildTrack(
        samples: List<PoseSample>,
        project: MotionProject,
        manualAnchors: List<CropKeyframe>,
        targetHint: Pair<Float, Float>?,
        landmarkGuidance: LandmarkGuidance?
    ): List<TrackPoint> {
        val landmarkSeed = landmarkGuidance?.anchors?.firstOrNull()
        if (landmarkSeed != null) {
            val forward = traceFromAnchor(
                samples = samples
                    .filter { it.timeMs >= landmarkSeed.timeMs - 260L }
                    .sortedBy { it.timeMs },
                project = project,
                seedAnchor = landmarkSeed,
                manualAnchors = manualAnchors,
                targetHint = targetHint,
                landmarkGuidance = landmarkGuidance
            )
            val backward = traceFromAnchor(
                samples = samples
                    .filter { it.timeMs <= landmarkSeed.timeMs + 260L }
                    .sortedByDescending { it.timeMs },
                project = project,
                seedAnchor = landmarkSeed,
                manualAnchors = manualAnchors,
                targetHint = targetHint,
                landmarkGuidance = landmarkGuidance
            )
            return (backward + forward)
                .distinctBy { it.keyframe.timeMs }
                .sortedBy { it.keyframe.timeMs }
        }

        return traceFromStart(samples, project, manualAnchors, targetHint)
    }

    private fun traceFromAnchor(
        samples: List<PoseSample>,
        project: MotionProject,
        seedAnchor: CropKeyframe,
        manualAnchors: List<CropKeyframe>,
        targetHint: Pair<Float, Float>?,
        landmarkGuidance: LandmarkGuidance?
    ): List<TrackPoint> {
        val rawKeyframes = mutableListOf(
            TrackPoint(
                keyframe = seedAnchor.copy(scale = project.cropScale),
                score = 1f,
                measured = true
            )
        )
        var state = MotionState(
            centerX = seedAnchor.centerX,
            centerY = seedAnchor.centerY,
            velocityX = 0f,
            velocityY = 0f,
            scale = project.cropScale
        )
        var missedFrames = 0

        samples.forEach { sample ->
            if (abs(sample.timeMs - seedAnchor.timeMs) <= 260L) return@forEach

            val exactAnchor = manualAnchors
                .filterNot { abs(it.timeMs - seedAnchor.timeMs) <= 260L }
                .firstOrNull { abs(it.timeMs - sample.timeMs) <= 260L }
            if (exactAnchor != null) {
                state = state.copy(
                    centerX = exactAnchor.centerX,
                    centerY = exactAnchor.centerY,
                    velocityX = 0f,
                    velocityY = 0f
                )
                rawKeyframes += TrackPoint(
                    keyframe = exactAnchor.copy(scale = project.cropScale),
                    score = 1f,
                    measured = true
                )
                missedFrames = 0
                return@forEach
            }

            val detection = sample.detection
            val useStaticGuidance = if (abs(sample.timeMs - seedAnchor.timeMs) <= 1_600L) landmarkGuidance else null
            val score = detection?.scoreFor(state, rawKeyframes.size <= 1, targetHint, useStaticGuidance) ?: 0f
            if (detection != null && detection.isPlausibleFor(state, rawKeyframes.size <= 1, targetHint, useStaticGuidance, score)) {
                val corrected = state.corrected(detection, score)
                state = corrected
                rawKeyframes += TrackPoint(
                    keyframe = CropKeyframe(
                        timeMs = sample.timeMs,
                        centerX = corrected.centerX,
                        centerY = corrected.centerY,
                        scale = project.cropScale
                    ),
                    score = score,
                    measured = true
                )
                missedFrames = 0
            } else if (missedFrames < 2) {
                state = state.predicted()
                rawKeyframes += TrackPoint(
                    keyframe = CropKeyframe(
                        timeMs = sample.timeMs,
                        centerX = state.centerX,
                        centerY = state.centerY,
                        scale = project.cropScale
                    ),
                    score = 0.18f,
                    measured = false
                )
                missedFrames += 1
            } else if (rawKeyframes.isNotEmpty()) {
                rawKeyframes += TrackPoint(
                    keyframe = CropKeyframe(
                        timeMs = sample.timeMs,
                        centerX = state.centerX,
                        centerY = state.centerY,
                        scale = project.cropScale
                    ),
                    score = 0.06f,
                    measured = false
                )
            }
        }
        return rawKeyframes
    }

    private fun traceFromStart(
        samples: List<PoseSample>,
        project: MotionProject,
        manualAnchors: List<CropKeyframe>,
        targetHint: Pair<Float, Float>?
    ): List<TrackPoint> {
        val rawKeyframes = mutableListOf<TrackPoint>()
        val firstAnchor = manualAnchors.firstOrNull()
        var state = MotionState(
            centerX = firstAnchor?.centerX ?: project.targetBox?.let { it.x + it.width / 2f } ?: project.cropCenterX,
            centerY = firstAnchor?.centerY ?: project.targetBox?.let { it.y + it.height / 2f } ?: project.cropCenterY,
            velocityX = 0f,
            velocityY = 0f,
            scale = project.cropScale
        )
        var missedFrames = 0

        samples.forEach { sample ->
            val exactAnchor = manualAnchors.firstOrNull { abs(it.timeMs - sample.timeMs) <= 260L }
            if (exactAnchor != null) {
                state = state.copy(
                    centerX = exactAnchor.centerX,
                    centerY = exactAnchor.centerY,
                    velocityX = 0f,
                    velocityY = 0f
                )
                rawKeyframes += TrackPoint(
                    keyframe = CropKeyframe(
                        timeMs = exactAnchor.timeMs,
                        centerX = exactAnchor.centerX,
                        centerY = exactAnchor.centerY,
                        scale = project.cropScale
                    ),
                    score = 1f,
                    measured = true
                )
                missedFrames = 0
                return@forEach
            }

            val detection = sample.detection
            val score = detection?.scoreFor(state, rawKeyframes.isEmpty(), targetHint, null) ?: 0f
            if (detection != null && detection.isPlausibleFor(state, rawKeyframes.isEmpty(), targetHint, null, score)) {
                val corrected = state.corrected(detection, score)
                state = corrected
                rawKeyframes += TrackPoint(
                    keyframe = CropKeyframe(
                        timeMs = sample.timeMs,
                        centerX = corrected.centerX,
                        centerY = corrected.centerY,
                        scale = project.cropScale
                    ),
                    score = score,
                    measured = true
                )
                missedFrames = 0
            } else if (rawKeyframes.isNotEmpty() && missedFrames < 2) {
                state = state.predicted()
                rawKeyframes += TrackPoint(
                    keyframe = CropKeyframe(
                        timeMs = sample.timeMs,
                        centerX = state.centerX,
                        centerY = state.centerY,
                        scale = project.cropScale
                    ),
                    score = 0.18f,
                    measured = false
                )
                missedFrames += 1
            } else if (rawKeyframes.isNotEmpty()) {
                rawKeyframes += TrackPoint(
                    keyframe = CropKeyframe(
                        timeMs = sample.timeMs,
                        centerX = state.centerX,
                        centerY = state.centerY,
                        scale = project.cropScale
                    ),
                    score = 0.06f,
                    measured = false
                )
            }
        }
        return rawKeyframes
    }

    private fun adaptiveSampleTimes(
        firstPassTrack: List<TrackPoint>,
        existingTimes: List<Long>,
        trimStartMs: Long,
        trimEndMs: Long
    ): List<Long> {
        if (firstPassTrack.size < 2) return emptyList()
        val existing = existingTimes.toSet()
        val extra = mutableSetOf<Long>()

        firstPassTrack.zipWithNext().forEach { (previous, next) ->
            val timeGap = next.keyframe.timeMs - previous.keyframe.timeMs
            if (timeGap < 360L) return@forEach
            val movement = abs(next.keyframe.centerX - previous.keyframe.centerX) +
                abs(next.keyframe.centerY - previous.keyframe.centerY)
            val uncertain = !previous.measured || !next.measured || previous.score < 0.48f || next.score < 0.48f
            val highMotion = movement > 0.075f
            val longGap = timeGap > 850L

            if (uncertain || highMotion || longGap) {
                extra += previous.keyframe.timeMs + timeGap / 2L
            }
            if ((uncertain && longGap) || movement > 0.14f) {
                extra += previous.keyframe.timeMs + timeGap / 3L
                extra += previous.keyframe.timeMs + timeGap * 2L / 3L
            }
        }

        return extra
            .map { it.coerceIn(trimStartMs, trimEndMs) }
            .filter { timeMs -> existing.none { abs(it - timeMs) < 140L } }
            .distinct()
            .sorted()
            .take(96)
    }

    private fun sampleTimes(trimStartMs: Long, trimEndMs: Long): List<Long> {
        val durationMs = (trimEndMs - trimStartMs).coerceAtLeast(1L)
        val baseCount = ((durationMs / 1_000L).coerceAtLeast(1L) * 2L).coerceIn(18L, 96L).toInt()
        return List(baseCount) { index ->
            if (baseCount == 1) trimStartMs else trimStartMs + (durationMs * index / (baseCount - 1))
        }
    }

    private fun MediaMetadataRetriever.frameAt(timeMs: Long): Bitmap? {
        return getFrameAtTime(timeMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)
    }

    private fun Bitmap.scaledForPose(maxLongSide: Int = 960): Bitmap {
        val longSide = max(width, height)
        if (longSide <= maxLongSide) return this
        val ratio = maxLongSide.toFloat() / longSide.toFloat()
        val nextWidth = (width * ratio).roundToInt().coerceAtLeast(1)
        val nextHeight = (height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(this, nextWidth, nextHeight, true)
    }

    private suspend fun com.google.mlkit.vision.pose.PoseDetector.processBitmap(bitmap: Bitmap): Pose? {
        val image = InputImage.fromBitmap(bitmap, 0)
        return suspendCancellableCoroutine { continuation ->
            val task = process(image)
            task.addOnSuccessListener { continuation.resume(it) }
            task.addOnFailureListener { continuation.resume(null) }
            task.addOnCanceledListener { continuation.resume(null) }
        }
    }

    private fun Pose.toDetection(frameWidth: Int, frameHeight: Int): PoseDetectionBox? {
        val reliable = allPoseLandmarks
            .filter { it.inFrameLikelihood >= 0.25f }
            .filter { it.landmarkType in bodyLandmarkTypes }

        if (reliable.size < 3) return null

        val xs = reliable.map { it.position.x }
        val ys = reliable.map { it.position.y }
        val width = max((xs.maxOrNull() ?: return null) - (xs.minOrNull() ?: return null), 1f)
        val height = max((ys.maxOrNull() ?: return null) - (ys.minOrNull() ?: return null), 1f)
        val left = (xs.minOrNull() ?: return null) / frameWidth.toFloat()
        val right = (xs.maxOrNull() ?: return null) / frameWidth.toFloat()
        val top = (ys.minOrNull() ?: return null) / frameHeight.toFloat()
        val bottom = (ys.maxOrNull() ?: return null) / frameHeight.toFloat()
        val normalizedWidth = width / frameWidth.toFloat()
        val normalizedHeight = height / frameHeight.toFloat()
        if (normalizedWidth < 0.018f || normalizedHeight < 0.03f) return null

        return PoseDetectionBox(
            centerX = ((left + right) / 2f).coerceIn(0f, 1f),
            centerY = ((top + bottom) / 2f).coerceIn(0f, 1f),
            bounds = LandmarkBounds(left, top, right, bottom),
            width = normalizedWidth.coerceIn(0f, 1f),
            height = normalizedHeight.coerceIn(0f, 1f),
            confidence = reliable.map { it.inFrameLikelihood }.average().toFloat().coerceIn(0f, 1f),
            landmarkCount = reliable.size
        )
    }

    private fun MotionState.corrected(detection: PoseDetectionBox, score: Float): MotionState {
        val distance = abs(detection.centerX - centerX) + abs(detection.centerY - centerY)
        val motionBoost = (distance * 0.95f).coerceIn(0f, 0.28f)
        val measurementWeight = (0.24f + score * 0.44f + motionBoost).coerceIn(0.30f, 0.86f)
        val nextCenterX = centerX + (detection.centerX - centerX) * measurementWeight
        val nextCenterY = centerY + (detection.centerY - centerY) * measurementWeight
        return MotionState(
            centerX = nextCenterX.coerceIn(0.08f, 0.92f),
            centerY = nextCenterY.coerceIn(0.08f, 0.92f),
            velocityX = (nextCenterX - centerX).coerceIn(-0.095f, 0.095f),
            velocityY = (nextCenterY - centerY).coerceIn(-0.12f, 0.12f),
            scale = scale
        )
    }

    private fun MotionState.predicted(): MotionState {
        return copy(
            centerX = (centerX + velocityX * 0.72f).coerceIn(0.08f, 0.92f),
            centerY = (centerY + velocityY * 0.72f).coerceIn(0.08f, 0.92f),
            velocityX = velocityX * 0.72f,
            velocityY = velocityY * 0.72f
        )
    }

    private fun PoseDetectionBox.isPlausibleFor(
        state: MotionState,
        isFirstDetection: Boolean,
        targetHint: Pair<Float, Float>?,
        landmarkGuidance: LandmarkGuidance?,
        score: Float
    ): Boolean {
        val minimumScore = if (landmarkGuidance != null) {
            if (isFirstDetection) 0.20f else 0.22f
        } else {
            if (isFirstDetection) 0.28f else 0.24f
        }
        if (score < minimumScore) return false
        if (isFirstDetection && targetHint != null) {
            val hintDistance = abs(centerX - targetHint.first) + abs(centerY - targetHint.second)
            val allowedHintDistance = if (landmarkGuidance != null) 0.74f else 0.58f
            if (hintDistance > allowedHintDistance && score < 0.58f) return false
        }
        if (!isFirstDetection) {
            val predictedX = (state.centerX + state.velocityX).coerceIn(0f, 1f)
            val predictedY = (state.centerY + state.velocityY).coerceIn(0f, 1f)
            val jumpDistance = abs(centerX - predictedX) + abs(centerY - predictedY)
            val allowedJump = when {
                score > 0.70f -> 0.72f
                score > 0.48f -> 0.56f
                else -> 0.40f
            }
            if (jumpDistance > allowedJump) return false
        }
        return true
    }

    private fun PoseDetectionBox.scoreFor(
        state: MotionState,
        isFirstDetection: Boolean,
        targetHint: Pair<Float, Float>?,
        landmarkGuidance: LandmarkGuidance?
    ): Float {
        val landmarkScore = (landmarkCount / 10f).coerceIn(0f, 1f)
        val sizeScore = ((width * height) * 30f).coerceIn(0f, 1f)
        val predictedX = (state.centerX + state.velocityX).coerceIn(0f, 1f)
        val predictedY = (state.centerY + state.velocityY).coerceIn(0f, 1f)
        val motionDistance = abs(centerX - predictedX) + abs(centerY - predictedY)
        val motionScore = if (isFirstDetection) {
            0.62f
        } else {
            (1f - motionDistance / 0.72f).coerceIn(0f, 1f)
        }
        val hintScore = targetHint?.let { hint ->
            val hintDistance = abs(centerX - hint.first) + abs(centerY - hint.second)
            (1f - hintDistance / 0.70f).coerceIn(0f, 1f)
        } ?: 0.55f
        val guidanceScore = landmarkGuidance?.let { guidance ->
            val guidanceDistance = abs(centerX - guidance.center.first) + abs(centerY - guidance.center.second)
            val centerScore = (1f - guidanceDistance / 0.72f).coerceIn(0f, 1f)
            val overlapScore = bounds.overlapRatio(guidance.bounds)
            val sizeRatio = min(width, guidance.bounds.width) / max(width, guidance.bounds.width).coerceAtLeast(0.001f)
            (centerScore * 0.52f + overlapScore * 0.34f + sizeRatio * 0.14f).coerceIn(0f, 1f)
        } ?: 0.55f

        return if (landmarkGuidance != null) {
            (confidence * 0.26f +
                landmarkScore * 0.16f +
                sizeScore * 0.08f +
                motionScore * 0.18f +
                hintScore * 0.10f +
                guidanceScore * 0.22f).coerceIn(0f, 1f)
        } else {
            (confidence * 0.38f +
                landmarkScore * 0.22f +
                sizeScore * 0.12f +
                motionScore * 0.18f +
                hintScore * 0.10f).coerceIn(0f, 1f)
        }
    }

    private fun smoothKeyframes(track: List<TrackPoint>): List<CropKeyframe> {
        val keyframes = suppressIsolatedJitter(track)
        if (keyframes.size < 3) return keyframes
        val softlyAveraged = keyframes.mapIndexed { index, keyframe ->
            if (index == 0 || index == keyframes.lastIndex) {
                keyframe
            } else {
                val previous = keyframes[index - 1]
                val next = keyframes[index + 1]
                val movement =
                    abs(next.centerX - previous.centerX) + abs(next.centerY - previous.centerY)
                if (movement > 0.18f) {
                    keyframe
                } else {
                    keyframe.copy(
                        centerX = weightedAverage(previous.centerX, keyframe.centerX, next.centerX),
                        centerY = weightedAverage(previous.centerY, keyframe.centerY, next.centerY),
                        scale = weightedAverage(previous.scale, keyframe.scale, next.scale)
                    )
                }
            }
        }
        return limitCropVelocity(softlyAveraged)
    }

    private fun suppressIsolatedJitter(track: List<TrackPoint>): List<CropKeyframe> {
        if (track.size < 3) return track.map { it.keyframe }
        return track.mapIndexed { index, point ->
            if (index == 0 || index == track.lastIndex) {
                point.keyframe
            } else {
                val previous = track[index - 1].keyframe
                val current = point.keyframe
                val next = track[index + 1].keyframe
                val span = (next.timeMs - previous.timeMs).coerceAtLeast(1L).toFloat()
                val t = ((current.timeMs - previous.timeMs).toFloat() / span).coerceIn(0f, 1f)
                val expectedX = previous.centerX + (next.centerX - previous.centerX) * t
                val expectedY = previous.centerY + (next.centerY - previous.centerY) * t
                val deviation = abs(current.centerX - expectedX) + abs(current.centerY - expectedY)
                val neighborMovement = abs(next.centerX - previous.centerX) + abs(next.centerY - previous.centerY)
                val weakOrPredicted = !point.measured || point.score < 0.50f

                if (deviation > 0.055f && neighborMovement < 0.16f && weakOrPredicted) {
                    current.copy(centerX = expectedX, centerY = expectedY)
                } else {
                    current
                }
            }
        }
    }

    private fun limitCropVelocity(keyframes: List<CropKeyframe>): List<CropKeyframe> {
        if (keyframes.size < 2) return keyframes
        val limited = mutableListOf(keyframes.first())
        keyframes.drop(1).forEach { keyframe ->
            val previous = limited.last()
            val dtSec = ((keyframe.timeMs - previous.timeMs).coerceAtLeast(1L) / 1_000f)
            val maxStep = (0.040f + dtSec * 0.155f).coerceIn(0.055f, 0.145f)
            val dx = keyframe.centerX - previous.centerX
            val dy = keyframe.centerY - previous.centerY
            val distance = abs(dx) + abs(dy)
            limited += if (distance > maxStep) {
                val ratio = maxStep / distance
                keyframe.copy(
                    centerX = previous.centerX + dx * ratio,
                    centerY = previous.centerY + dy * ratio
                )
            } else {
                keyframe
            }
        }
        return limited.reversed().let { reversed ->
            val backwardLimited = mutableListOf(reversed.first())
            reversed.drop(1).forEach { keyframe ->
                val previous = backwardLimited.last()
                val dtSec = ((previous.timeMs - keyframe.timeMs).coerceAtLeast(1L) / 1_000f)
                val maxStep = (0.040f + dtSec * 0.155f).coerceIn(0.055f, 0.145f)
                val dx = keyframe.centerX - previous.centerX
                val dy = keyframe.centerY - previous.centerY
                val distance = abs(dx) + abs(dy)
                backwardLimited += if (distance > maxStep) {
                    val ratio = maxStep / distance
                    keyframe.copy(
                        centerX = previous.centerX + dx * ratio,
                        centerY = previous.centerY + dy * ratio
                    )
                } else {
                    keyframe
                }
            }
            backwardLimited.reversed()
        }
    }

    private fun simplifyKeyframes(
        keyframes: List<CropKeyframe>,
        anchors: List<CropKeyframe>
    ): List<CropKeyframe> {
        if (keyframes.size < 4) return keyframes
        val anchorTimes = anchors.map { it.timeMs }.toSet()
        val protectedTimes = keyframes
            .filter { keyframe -> anchorTimes.any { abs(it - keyframe.timeMs) <= 260L } }
            .map { it.timeMs }
            .toSet()
        val simplified = simplifySegment(
            keyframes = keyframes.sortedBy { it.timeMs },
            startIndex = 0,
            endIndex = keyframes.lastIndex,
            protectedTimes = protectedTimes
        )
        return enforceMaximumGap(simplified.sortedBy { it.timeMs }, keyframes)
    }

    private fun simplifySegment(
        keyframes: List<CropKeyframe>,
        startIndex: Int,
        endIndex: Int,
        protectedTimes: Set<Long>
    ): List<CropKeyframe> {
        if (endIndex <= startIndex + 1) {
            return listOf(keyframes[startIndex], keyframes[endIndex]).distinctBy { it.timeMs }
        }

        var maxDeviation = 0f
        var keepIndex = -1
        for (index in startIndex + 1 until endIndex) {
            val keyframe = keyframes[index]
            val deviation = interpolationDeviation(
                previous = keyframes[startIndex],
                current = keyframe,
                next = keyframes[endIndex]
            )
            val protectedBoost = if (keyframe.timeMs in protectedTimes) 1f else 0f
            val candidateDeviation = deviation + protectedBoost
            if (candidateDeviation > maxDeviation) {
                maxDeviation = candidateDeviation
                keepIndex = index
            }
        }

        val spanMs = keyframes[endIndex].timeMs - keyframes[startIndex].timeMs
        val shouldSplit = keepIndex >= 0 && (maxDeviation > 0.020f || spanMs > 2_200L)
        if (!shouldSplit) {
            return listOf(keyframes[startIndex], keyframes[endIndex])
        }

        val left = simplifySegment(keyframes, startIndex, keepIndex, protectedTimes)
        val right = simplifySegment(keyframes, keepIndex, endIndex, protectedTimes)
        return (left.dropLast(1) + right).distinctBy { it.timeMs }
    }

    private fun interpolationDeviation(
        previous: CropKeyframe,
        current: CropKeyframe,
        next: CropKeyframe
    ): Float {
        val span = (next.timeMs - previous.timeMs).coerceAtLeast(1L).toFloat()
        val t = ((current.timeMs - previous.timeMs).toFloat() / span).coerceIn(0f, 1f)
        val expectedX = previous.centerX + (next.centerX - previous.centerX) * t
        val expectedY = previous.centerY + (next.centerY - previous.centerY) * t
        val expectedScale = previous.scale + (next.scale - previous.scale) * t
        return abs(current.centerX - expectedX) +
            abs(current.centerY - expectedY) +
            abs(current.scale - expectedScale) * 0.5f
    }

    private fun enforceMaximumGap(
        simplified: List<CropKeyframe>,
        original: List<CropKeyframe>
    ): List<CropKeyframe> {
        if (simplified.size < 2) return simplified
        val result = mutableListOf<CropKeyframe>()
        simplified.zipWithNext().forEach { (previous, next) ->
            result += previous
            val gapMs = next.timeMs - previous.timeMs
            if (gapMs > 2_400L) {
                val midpointTime = previous.timeMs + gapMs / 2L
                original.minByOrNull { abs(it.timeMs - midpointTime) }?.let { result += it }
            }
        }
        result += simplified.last()
        return result.distinctBy { it.timeMs }.sortedBy { it.timeMs }
    }

    private fun mergeManualAnchors(
        keyframes: List<CropKeyframe>,
        anchors: List<CropKeyframe>
    ): List<CropKeyframe> {
        if (anchors.isEmpty()) return keyframes
        val replaceWindowMs = 260L
        val auto = keyframes.filter { keyframe ->
            anchors.none { anchor -> abs(anchor.timeMs - keyframe.timeMs) <= replaceWindowMs }
        }
        return (auto + anchors).sortedBy { it.timeMs }
    }

    private fun weightedAverage(previous: Float, current: Float, next: Float): Float {
        return (previous + current * 2f + next) / 4f
    }

    private data class PoseDetectionBox(
        val centerX: Float,
        val centerY: Float,
        val bounds: LandmarkBounds,
        val width: Float,
        val height: Float,
        val confidence: Float,
        val landmarkCount: Int
    )

    private data class PoseSample(
        val timeMs: Long,
        val detection: PoseDetectionBox?
    )

    private data class TrackPoint(
        val keyframe: CropKeyframe,
        val score: Float,
        val measured: Boolean
    )

    private data class MotionState(
        val centerX: Float,
        val centerY: Float,
        val velocityX: Float,
        val velocityY: Float,
        val scale: Float
    )

    private data class LandmarkGuidance(
        val center: Pair<Float, Float>,
        val bounds: LandmarkBounds,
        val count: Int,
        val anchors: List<CropKeyframe>
    )

    private data class LandmarkBounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0.001f)
        val height: Float get() = (bottom - top).coerceAtLeast(0.001f)

        fun expanded(ratio: Float): LandmarkBounds {
            val padX = width * ratio
            val padY = height * ratio
            return LandmarkBounds(
                left = (left - padX).coerceIn(0f, 1f),
                top = (top - padY).coerceIn(0f, 1f),
                right = (right + padX).coerceIn(0f, 1f),
                bottom = (bottom + padY).coerceIn(0f, 1f)
            )
        }

        fun overlapRatio(other: LandmarkBounds): Float {
            val intersectionLeft = max(left, other.left)
            val intersectionTop = max(top, other.top)
            val intersectionRight = min(right, other.right)
            val intersectionBottom = min(bottom, other.bottom)
            val intersection = (intersectionRight - intersectionLeft).coerceAtLeast(0f) *
                (intersectionBottom - intersectionTop).coerceAtLeast(0f)
            val union = width * height + other.width * other.height - intersection
            return if (union <= 0f) 0f else (intersection / union).coerceIn(0f, 1f)
        }
    }

    private companion object {
        val bodyLandmarkTypes = setOf(
            PoseLandmark.LEFT_SHOULDER,
            PoseLandmark.RIGHT_SHOULDER,
            PoseLandmark.LEFT_ELBOW,
            PoseLandmark.RIGHT_ELBOW,
            PoseLandmark.LEFT_WRIST,
            PoseLandmark.RIGHT_WRIST,
            PoseLandmark.LEFT_HIP,
            PoseLandmark.RIGHT_HIP,
            PoseLandmark.LEFT_KNEE,
            PoseLandmark.RIGHT_KNEE,
            PoseLandmark.LEFT_ANKLE,
            PoseLandmark.RIGHT_ANKLE,
            PoseLandmark.LEFT_HEEL,
            PoseLandmark.RIGHT_HEEL,
            PoseLandmark.LEFT_FOOT_INDEX,
            PoseLandmark.RIGHT_FOOT_INDEX
        )
    }
}
