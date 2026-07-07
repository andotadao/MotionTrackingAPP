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
        var roiLandmarker: PoseLandmarker? = null

        return try {
            retriever.setDataSource(context, sourceUri)
            val manualAnchors = project.manualKeyframes
                .filter { it.timeMs in trimStart..trimEnd }
                .sortedBy { it.timeMs }
            val fullDenseReanalysis = project.refineSampleMultiplier >= 2
            if (manualAnchors.isNotEmpty() && project.keyframes.isNotEmpty() && !fullDenseReanalysis) {
                analyzeRefinePatch(
                    context = context,
                    retriever = retriever,
                    landmarker = landmarker,
                    project = project,
                    manualAnchors = manualAnchors,
                    trimStart = trimStart,
                    trimEnd = trimEnd
                )
            } else {
                val referenceAnchors = project.referenceSearchAnchors(trimStart, trimEnd)
                val referenceTimes = referenceAnchors.map { it.timeMs }
                val baseTimes = if (fullDenseReanalysis) {
                    sampleTimes(trimStart, trimEnd, targetCount = 320, intervalMs = 190L)
                } else {
                    sampleTimes(trimStart, trimEnd)
                }
                val times = (
                    baseTimes +
                        focusedAnchorTimes(manualAnchors, trimStart, trimEnd) +
                        referenceTimes
                    )
                    .distinct()
                    .sorted()
                val fullSamples = detectSamples(retriever, landmarker, times)
                val referenceRoiSamples = if (project.referenceBoxes.isNotEmpty()) {
                    roiLandmarker = createPoseLandmarker(context)
                    detectReferenceRoiSamples(retriever, roiLandmarker ?: landmarker, project)
                } else {
                    emptyList()
                }
                val roiSamples = if (manualAnchors.isNotEmpty()) {
                    if (roiLandmarker == null) roiLandmarker = createPoseLandmarker(context)
                    val roiTimes = if (fullDenseReanalysis) {
                        refinePatchTimes(manualAnchors, trimStart, trimEnd, sampleMultiplier = 1)
                    } else {
                        times
                    }
                    detectRoiSamples(retriever, roiLandmarker ?: landmarker, project, manualAnchors, roiTimes)
                } else {
                    emptyList()
                }
                val samples = mergePreferredSamples(
                    base = mergeLocalRoiSamples(fullSamples, roiSamples, manualAnchors),
                    preferred = referenceRoiSamples
                )
                val guide = buildSmartAnchorGuide(project, samples)
                    ?: return TrackingResult(emptyList(), listOf("MediaPipe could not build a six-point anchor guide."))

                val constrainedSamples = samples.constrainedToAnchorRegions(project, guide, trimStart, trimEnd)
                val rawTrack = trackWithSmartAnchor(constrainedSamples, project, guide, referenceAnchors)
                val smoothed = smooth(rawTrack.map { it.keyframe })
                val keyframes = simplify(smoothed, project.manualKeyframes + guide.seedKeyframe)
                TrackingResult(
                    cropKeyframes = mergeAnchors(keyframes, project.manualKeyframes + guide.seedKeyframe),
                    warnings = buildList {
                        add("MediaPipe Pose Landmarker tracked ${keyframes.size} crop keyframes.")
                        add("Smart anchor seed at ${guide.seedTimeMs} ms with ${guide.visiblePartCount} visible body parts.")
                        if (fullDenseReanalysis) add("2x Analyze re-ran the full trim range with denser samples.")
                        if (manualAnchors.isNotEmpty()) add("Refine anchors guided ${roiSamples.size} local ROI pose samples.")
                        if (referenceAnchors.isNotEmpty()) add("${referenceAnchors.size} reference area(s) constrained pose candidates.")
                        if (guide.occlusionCorrections > 0) add("Corrected ${guide.occlusionCorrections} low-visibility body-part samples.")
                    },
                    poseDebugFrames = constrainedSamples.mapNotNull { sample ->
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
            }
        } catch (error: RuntimeException) {
            TrackingResult(emptyList(), listOf(error.message ?: "MediaPipe pose tracking failed."))
        } finally {
            roiLandmarker?.close()
            landmarker.close()
            retriever.release()
        }
    }

    private fun analyzeRefinePatch(
        context: Context,
        retriever: MediaMetadataRetriever,
        landmarker: PoseLandmarker,
        project: MotionProject,
        manualAnchors: List<CropKeyframe>,
        trimStart: Long,
        trimEnd: Long
    ): TrackingResult {
        var roiLandmarker: PoseLandmarker? = null
        return try {
            val patchTimes = refinePatchTimes(
                manualAnchors = manualAnchors,
                trimStartMs = trimStart,
                trimEndMs = trimEnd,
                sampleMultiplier = project.refineSampleMultiplier
            )
            val fullSamples = detectSamples(retriever, landmarker, patchTimes)
            roiLandmarker = createPoseLandmarker(context)
            val roiSamples = detectRoiSamples(retriever, roiLandmarker ?: landmarker, project, manualAnchors, patchTimes)
            val samples = mergeLocalRoiSamples(fullSamples, roiSamples, manualAnchors)
            val guide = buildSmartAnchorGuide(project, samples)

            val localKeyframes = if (guide != null) {
                smooth(traceLocalPatches(samples, project, guide, manualAnchors).map { it.keyframe })
            } else {
                manualAnchors
            }
            val patched = mergeRefinePatch(
                base = project.keyframes,
                patch = localKeyframes,
                anchors = manualAnchors,
                trimStart = trimStart,
                trimEnd = trimEnd
            )
            TrackingResult(
                cropKeyframes = patched,
                warnings = buildList {
                    add("Refine re-analyzed ${samples.size} local samples around ${manualAnchors.size} anchor(s).")
                    add("Existing tracking was preserved outside each anchor window.")
                    if (guide == null) add("Six-point guide was unavailable; refine anchors were applied directly.")
                },
                poseDebugFrames = mergePoseDebugFrames(
                    base = project.poseDebugFrames,
                    patch = samples.mapNotNull { sample ->
                        sample.pose?.let { pose ->
                            PoseDebugFrame(
                                timeMs = sample.timeMs,
                                landmarks = pose.allLandmarks.map {
                                    PoseDebugLandmark(it.x, it.y, it.visibility)
                                }
                            )
                        }
                    },
                    manualAnchors = manualAnchors
                )
            )
        } finally {
            roiLandmarker?.close()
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

    private fun detectRoiSamples(
        retriever: MediaMetadataRetriever,
        landmarker: PoseLandmarker,
        project: MotionProject,
        manualAnchors: List<CropKeyframe>,
        timesMs: List<Long>
    ): List<PoseFrameSample> {
        return timesMs.mapNotNull { timeMs ->
            val prior = manualPriorAt(timeMs, manualAnchors) ?: return@mapNotNull null
            val bitmap = retriever.frameAt(timeMs) ?: return@mapNotNull null
            val crop = bitmap.localSearchCropRect(project, prior, expansion = 1.42f)
            if (crop.width() < 12 || crop.height() < 12) return@mapNotNull null
            val cropped = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height()).scaledForPose()
            val result = landmarker.detectForVideo(BitmapImageBuilder(cropped).build(), timeMs)
            val pose = result.toPoseSkeleton()?.mappedFromCrop(
                cropLeft = crop.left.toFloat(),
                cropTop = crop.top.toFloat(),
                cropWidth = crop.width().toFloat(),
                cropHeight = crop.height().toFloat(),
                frameWidth = bitmap.width.toFloat(),
                frameHeight = bitmap.height.toFloat()
            )
            PoseFrameSample(timeMs, pose)
        }
    }

    private fun detectReferenceRoiSamples(
        retriever: MediaMetadataRetriever,
        landmarker: PoseLandmarker,
        project: MotionProject
    ): List<PoseFrameSample> {
        val trimStart = project.trimStartMs
        val trimEnd = if (project.trimEndMs > trimStart) project.trimEndMs else project.durationMs
        return project.referenceBoxes
            .filter { it.timeMs in trimStart..trimEnd }
            .mapNotNull { reference ->
                val bitmap = retriever.frameAt(reference.timeMs) ?: return@mapNotNull null
                val crop = reference.box.expanded(0.16f).toPixelRect(bitmap.width, bitmap.height)
                    ?: return@mapNotNull null
                val cropped = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height()).scaledForPose()
                val result = landmarker.detectForVideo(BitmapImageBuilder(cropped).build(), reference.timeMs)
                val pose = result.toPoseSkeleton()?.mappedFromCrop(
                    cropLeft = crop.left.toFloat(),
                    cropTop = crop.top.toFloat(),
                    cropWidth = crop.width().toFloat(),
                    cropHeight = crop.height().toFloat(),
                    frameWidth = bitmap.width.toFloat(),
                    frameHeight = bitmap.height.toFloat()
                )
                PoseFrameSample(reference.timeMs, pose)
            }
    }

    private fun mergeLocalRoiSamples(
        fullSamples: List<PoseFrameSample>,
        roiSamples: List<PoseFrameSample>,
        manualAnchors: List<CropKeyframe>
    ): List<PoseFrameSample> {
        if (roiSamples.isEmpty()) return fullSamples
        val fullByTime = fullSamples.associateBy { it.timeMs }
        val roiByTime = roiSamples.associateBy { it.timeMs }
        return (fullByTime.keys + roiByTime.keys).distinct().sorted().map { timeMs ->
            val full = fullByTime[timeMs]
            val roi = roiByTime[timeMs]
            val prior = manualPriorAt(timeMs, manualAnchors)
            when {
                roi?.pose == null -> full ?: PoseFrameSample(timeMs, null)
                full?.pose == null -> roi
                prior == null -> if (roi.pose.stabilityScore >= full.pose.stabilityScore) roi else full
                roi.pose.localScore(prior) >= full.pose.localScore(prior) - 0.04f -> roi
                else -> full
            }
        }
    }

    private fun mergePreferredSamples(
        base: List<PoseFrameSample>,
        preferred: List<PoseFrameSample>
    ): List<PoseFrameSample> {
        if (preferred.isEmpty()) return base
        val baseByTime = base.associateBy { it.timeMs }
        val preferredByTime = preferred.associateBy { it.timeMs }
        return (baseByTime.keys + preferredByTime.keys).distinct().sorted().map { timeMs ->
            val preferredSample = preferredByTime[timeMs]
            if (preferredSample?.pose != null) preferredSample else baseByTime[timeMs] ?: preferredSample ?: PoseFrameSample(timeMs, null)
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
        guide: SmartAnchorGuide,
        referenceAnchors: List<CropKeyframe> = emptyList()
    ): List<TrackPoint> {
        val ordered = samples.sortedBy { it.timeMs }
        val seedIndex = ordered.indexOfFirst { it.timeMs >= guide.seedTimeMs }.coerceAtLeast(0)
        val backward = traceDirection(ordered.take(seedIndex + 1).asReversed(), project, guide, referenceAnchors = referenceAnchors)
        val forward = traceDirection(ordered.drop(seedIndex), project, guide, referenceAnchors = referenceAnchors)
        guide.occlusionCorrections = backward.count { it.correctedOcclusion } + forward.count { it.correctedOcclusion }
        return (backward + forward).distinctBy { it.keyframe.timeMs }.sortedBy { it.keyframe.timeMs }
    }

    private fun traceLocalPatches(
        samples: List<PoseFrameSample>,
        project: MotionProject,
        guide: SmartAnchorGuide,
        manualAnchors: List<CropKeyframe>
    ): List<TrackPoint> {
        if (samples.isEmpty()) return manualAnchors.map { TrackPoint(it.copy(scale = project.cropScale), 1f, false) }
        val points = mutableListOf<TrackPoint>()
        manualAnchors.forEach { anchor ->
            val window = samples
                .filter { abs(it.timeMs - anchor.timeMs) <= REFINE_PATCH_RADIUS_MS }
                .sortedBy { it.timeMs }
            val backward = traceDirection(
                samples = window.filter { it.timeMs <= anchor.timeMs }.asReversed(),
                project = project,
                guide = guide,
                initialState = MotionState(anchor.centerX, anchor.centerY, 0f, 0f, project.cropScale)
            )
            val forward = traceDirection(
                samples = window.filter { it.timeMs >= anchor.timeMs },
                project = project,
                guide = guide,
                initialState = MotionState(anchor.centerX, anchor.centerY, 0f, 0f, project.cropScale)
            )
            points += backward + forward + TrackPoint(anchor.copy(scale = project.cropScale), 1f, false)
        }
        return points.distinctBy { it.keyframe.timeMs }.sortedBy { it.keyframe.timeMs }
    }

    private fun traceDirection(
        samples: List<PoseFrameSample>,
        project: MotionProject,
        guide: SmartAnchorGuide,
        initialState: MotionState = MotionState(guide.center.x, guide.center.y, 0f, 0f, project.cropScale),
        referenceAnchors: List<CropKeyframe> = emptyList()
    ): List<TrackPoint> {
        val points = mutableListOf<TrackPoint>()
        var state = initialState
        val manualAnchors = project.manualKeyframes.sortedBy { it.timeMs }
        samples.forEach { sample ->
            manualAnchors.firstOrNull { abs(it.timeMs - sample.timeMs) <= 260L }?.let { anchor ->
                state = MotionState(anchor.centerX, anchor.centerY, 0f, 0f, project.cropScale)
                points += TrackPoint(anchor.copy(scale = project.cropScale), 1f, false)
                return@forEach
            }
            val estimate = sample.pose?.estimateCenter(guide, state)
            val referenceAnchor = referenceAnchors.firstOrNull { abs(it.timeMs - sample.timeMs) <= 420L }
            val next = if (estimate != null) {
                val weight = (0.28f + estimate.confidence * 0.52f).coerceIn(0.24f, 0.82f)
                val poseX = state.centerX + (estimate.center.x - state.centerX) * weight
                val poseY = state.centerY + (estimate.center.y - state.centerY) * weight
                val anchorWeight = referenceAnchor?.let {
                    val distanceWeight = (1f - abs(it.timeMs - sample.timeMs).toFloat() / 420f).coerceIn(0f, 1f)
                    0.48f * distanceWeight
                } ?: 0f
                val nextX = referenceAnchor?.let { poseX + (it.centerX - poseX) * anchorWeight } ?: poseX
                val nextY = referenceAnchor?.let { poseY + (it.centerY - poseY) * anchorWeight } ?: poseY
                state = MotionState(
                    centerX = nextX.coerceIn(0.08f, 0.92f),
                    centerY = nextY.coerceIn(0.08f, 0.92f),
                    velocityX = (nextX - state.centerX).coerceIn(-0.08f, 0.08f),
                    velocityY = (nextY - state.centerY).coerceIn(-0.10f, 0.10f),
                    scale = project.cropScale
                )
                TrackPoint(CropKeyframe(sample.timeMs, state.centerX, state.centerY, project.cropScale), estimate.confidence, estimate.correctedOcclusion)
            } else if (referenceAnchor != null) {
                val nextX = state.centerX + (referenceAnchor.centerX - state.centerX) * 0.52f
                val nextY = state.centerY + (referenceAnchor.centerY - state.centerY) * 0.52f
                state = MotionState(
                    centerX = nextX.coerceIn(0.08f, 0.92f),
                    centerY = nextY.coerceIn(0.08f, 0.92f),
                    velocityX = (nextX - state.centerX).coerceIn(-0.08f, 0.08f),
                    velocityY = (nextY - state.centerY).coerceIn(-0.10f, 0.10f),
                    scale = project.cropScale
                )
                TrackPoint(CropKeyframe(sample.timeMs, state.centerX, state.centerY, project.cropScale), 0.34f, true)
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

    private fun List<PoseFrameSample>.constrainedToAnchorRegions(
        project: MotionProject,
        guide: SmartAnchorGuide,
        trimStartMs: Long,
        trimEndMs: Long
    ): List<PoseFrameSample> {
        val regions = project.anchorConstraintRegions(guide, trimStartMs, trimEndMs)
        if (regions.isEmpty()) return this
        return map { sample ->
            val region = regions
                .filter { abs(it.timeMs - sample.timeMs) <= it.radiusMs }
                .minByOrNull { abs(it.timeMs - sample.timeMs) }
                ?: return@map sample
            val pose = sample.pose ?: return@map sample
            if (pose.matches(region.bounds)) sample else sample.copy(pose = null)
        }
    }

    private fun PoseSkeleton.matches(bounds: Bounds): Boolean {
        val parts = BodyLandmarkKind.values().mapNotNull { part(it) }
        if (parts.isEmpty()) return false
        val expanded = bounds.expanded(0.20f)
        val visible = parts.filter { it.visibility >= 0.25f }
        val used = visible.ifEmpty { parts }
        val insideCount = used.count { it.x in expanded.left..expanded.right && it.y in expanded.top..expanded.bottom }
        val center = weightedCenter(used)
        val centerInside = center.x in expanded.left..expanded.right && center.y in expanded.top..expanded.bottom
        return centerInside || insideCount >= 3
    }

    private fun weightedCenter(points: List<LandmarkPoint>): Point {
        val total = points.sumOf { it.visibility.toDouble().coerceAtLeast(0.08) }.toFloat().coerceAtLeast(0.001f)
        return Point(
            x = points.sumOf { (it.x * it.visibility.coerceAtLeast(0.08f)).toDouble() }.toFloat() / total,
            y = points.sumOf { (it.y * it.visibility.coerceAtLeast(0.08f)).toDouble() }.toFloat() / total
        )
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

    private fun PoseSkeleton.mappedFromCrop(
        cropLeft: Float,
        cropTop: Float,
        cropWidth: Float,
        cropHeight: Float,
        frameWidth: Float,
        frameHeight: Float
    ): PoseSkeleton {
        fun LandmarkPoint.mapped(): LandmarkPoint =
            copy(
                x = ((cropLeft + x * cropWidth) / frameWidth.coerceAtLeast(1f)).coerceIn(0f, 1f),
                y = ((cropTop + y * cropHeight) / frameHeight.coerceAtLeast(1f)).coerceIn(0f, 1f)
            )
        return PoseSkeleton(
            allLandmarks = allLandmarks.map { it.mapped() },
            nose = nose.mapped(),
            leftShoulder = leftShoulder.mapped(),
            rightShoulder = rightShoulder.mapped(),
            leftElbow = leftElbow.mapped(),
            rightElbow = rightElbow.mapped(),
            leftWrist = leftWrist.mapped(),
            rightWrist = rightWrist.mapped(),
            leftHip = leftHip.mapped(),
            rightHip = rightHip.mapped(),
            leftKnee = leftKnee.mapped(),
            rightKnee = rightKnee.mapped(),
            leftAnkle = leftAnkle.mapped(),
            rightAnkle = rightAnkle.mapped()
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

    private fun sampleTimes(trimStartMs: Long, trimEndMs: Long, targetCount: Int = 160, intervalMs: Long = 380L): List<Long> {
        val durationMs = (trimEndMs - trimStartMs).coerceAtLeast(1L)
        val count = max(18, min(targetCount, (durationMs / intervalMs).toInt().coerceAtLeast(18)))
        return List(count) { index ->
            trimStartMs + durationMs * index / (count - 1).coerceAtLeast(1)
        }
    }

    private fun focusedAnchorTimes(
        manualAnchors: List<CropKeyframe>,
        trimStartMs: Long,
        trimEndMs: Long
    ): List<Long> {
        if (manualAnchors.isEmpty()) return emptyList()
        val offsets = listOf(-2_800L, -2_200L, -1_650L, -1_100L, -660L, -330L, 0L, 330L, 660L, 1_100L, 1_650L, 2_200L, 2_800L)
        return manualAnchors.flatMap { anchor ->
            offsets.map { offset -> (anchor.timeMs + offset).coerceIn(trimStartMs, trimEndMs) }
        }.distinct().sorted()
    }

    private fun refinePatchTimes(
        manualAnchors: List<CropKeyframe>,
        trimStartMs: Long,
        trimEndMs: Long,
        sampleMultiplier: Int
    ): List<Long> {
        val stepMs = if (sampleMultiplier >= 2) 125L else 250L
        val offsets = (-REFINE_PATCH_RADIUS_MS..REFINE_PATCH_RADIUS_MS step stepMs).toList()
        return manualAnchors.flatMap { anchor ->
            offsets.map { offset -> (anchor.timeMs + offset).coerceIn(trimStartMs, trimEndMs) }
        }.distinct().sorted()
    }

    private fun MotionProject.referenceSearchAnchors(trimStartMs: Long, trimEndMs: Long): List<CropKeyframe> {
        val fromTarget = targetBox?.let { box ->
            CropKeyframe(
                timeMs = targetTimeMs.coerceIn(trimStartMs, trimEndMs),
                centerX = (box.x + box.width / 2f).coerceIn(0f, 1f),
                centerY = (box.y + box.height / 2f).coerceIn(0f, 1f),
                scale = cropScale
            )
        }
        val fromReferences = referenceBoxes
            .filter { it.timeMs in trimStartMs..trimEndMs }
            .map { reference ->
                val box = reference.box
                CropKeyframe(
                    timeMs = reference.timeMs,
                    centerX = (box.x + box.width / 2f).coerceIn(0f, 1f),
                    centerY = (box.y + box.height / 2f).coerceIn(0f, 1f),
                    scale = cropScale
                )
            }
        return (listOfNotNull(fromTarget) + fromReferences)
            .distinctBy { it.timeMs }
            .sortedBy { it.timeMs }
    }

    private fun MotionProject.anchorConstraintRegions(
        guide: SmartAnchorGuide,
        trimStartMs: Long,
        trimEndMs: Long
    ): List<AnchorConstraintRegion> {
        val seedRegion = AnchorConstraintRegion(
            timeMs = guide.seedTimeMs.coerceIn(trimStartMs, trimEndMs),
            radiusMs = 1_200L,
            bounds = guide.bounds.expanded(0.28f)
        )
        val targetRegion = targetBox?.let { box ->
            AnchorConstraintRegion(
                timeMs = targetTimeMs.coerceIn(trimStartMs, trimEndMs),
                radiusMs = 900L,
                bounds = box.toBounds().expanded(0.20f)
            )
        }
        val referenceRegions = referenceBoxes
            .filter { it.timeMs in trimStartMs..trimEndMs }
            .map { reference ->
                AnchorConstraintRegion(
                    timeMs = reference.timeMs,
                    radiusMs = 760L,
                    bounds = reference.box.toBounds().expanded(0.12f)
                )
            }
        return (listOf(seedRegion) + listOfNotNull(targetRegion) + referenceRegions)
            .distinctBy { it.timeMs }
            .sortedBy { it.timeMs }
    }

    private fun mergeRefinePatch(
        base: List<CropKeyframe>,
        patch: List<CropKeyframe>,
        anchors: List<CropKeyframe>,
        trimStart: Long,
        trimEnd: Long
    ): List<CropKeyframe> {
        val windows = anchors.map {
            (it.timeMs - REFINE_PATCH_RADIUS_MS).coerceAtLeast(trimStart)..(it.timeMs + REFINE_PATCH_RADIUS_MS).coerceAtMost(trimEnd)
        }
        val outside = base
            .filter { keyframe -> windows.none { keyframe.timeMs in it } }
            .map { keyframe -> blendTowardPatchBoundary(keyframe, patch, windows) }
        return (outside + patch + anchors)
            .distinctBy { it.timeMs }
            .sortedBy { it.timeMs }
    }

    private fun blendTowardPatchBoundary(
        keyframe: CropKeyframe,
        patch: List<CropKeyframe>,
        windows: List<ClosedRange<Long>>
    ): CropKeyframe {
        val window = windows.firstOrNull { range ->
            keyframe.timeMs in (range.start - REFINE_BLEND_RADIUS_MS) until range.start ||
                keyframe.timeMs in (range.endInclusive + 1)..(range.endInclusive + REFINE_BLEND_RADIUS_MS)
        } ?: return keyframe
        val entering = keyframe.timeMs < window.start
        val boundaryTime = if (entering) window.start else window.endInclusive
        val boundary = patch.minByOrNull { abs(it.timeMs - boundaryTime) } ?: return keyframe
        val distance = abs(keyframe.timeMs - boundaryTime).toFloat()
        val weight = (1f - distance / REFINE_BLEND_RADIUS_MS.toFloat()).coerceIn(0f, 1f) * 0.72f
        return keyframe.copy(
            centerX = keyframe.centerX + (boundary.centerX - keyframe.centerX) * weight,
            centerY = keyframe.centerY + (boundary.centerY - keyframe.centerY) * weight,
            scale = keyframe.scale + (boundary.scale - keyframe.scale) * weight
        )
    }

    private fun mergePoseDebugFrames(
        base: List<PoseDebugFrame>,
        patch: List<PoseDebugFrame>,
        manualAnchors: List<CropKeyframe>
    ): List<PoseDebugFrame> {
        if (patch.isEmpty()) return base
        val outside = base.filter { frame ->
            manualAnchors.none { anchor -> abs(frame.timeMs - anchor.timeMs) <= REFINE_PATCH_RADIUS_MS }
        }
        return (outside + patch).distinctBy { it.timeMs }.sortedBy { it.timeMs }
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

    private fun Bitmap.localSearchCropRect(
        project: MotionProject,
        keyframe: CropKeyframe,
        expansion: Float
    ): android.graphics.Rect {
        val bitmapAspect = width.toFloat() / height.toFloat().coerceAtLeast(1f)
        val targetAspect = project.aspect.width.toFloat() / project.aspect.height.toFloat()
        val scale = keyframe.scale.coerceIn(0.35f, 0.98f) * expansion
        val cropWidth: Float
        val cropHeight: Float
        if (targetAspect > bitmapAspect) {
            cropWidth = width * scale
            cropHeight = cropWidth / targetAspect
        } else {
            cropHeight = height * scale
            cropWidth = cropHeight * targetAspect
        }
        val centerX = width * keyframe.centerX.coerceIn(0f, 1f)
        val centerY = height * keyframe.centerY.coerceIn(0f, 1f)
        val left = (centerX - cropWidth / 2f).coerceIn(0f, (width - cropWidth).coerceAtLeast(0f))
        val top = (centerY - cropHeight / 2f).coerceIn(0f, (height - cropHeight).coerceAtLeast(0f))
        val right = (left + cropWidth).coerceIn(left + 1f, width.toFloat())
        val bottom = (top + cropHeight).coerceIn(top + 1f, height.toFloat())
        return android.graphics.Rect(
            left.roundToInt().coerceIn(0, width - 1),
            top.roundToInt().coerceIn(0, height - 1),
            right.roundToInt().coerceIn(1, width),
            bottom.roundToInt().coerceIn(1, height)
        )
    }

    private fun TargetBox.toBounds(): Bounds =
        Bounds(
            left = x.coerceIn(0f, 1f),
            top = y.coerceIn(0f, 1f),
            right = (x + width).coerceIn(0f, 1f),
            bottom = (y + height).coerceIn(0f, 1f)
        )

    private fun TargetBox.expanded(ratio: Float): TargetBox {
        val bounds = toBounds().expanded(ratio)
        return TargetBox(
            x = bounds.left.coerceIn(0f, 0.94f),
            y = bounds.top.coerceIn(0f, 0.92f),
            width = (bounds.right - bounds.left).coerceIn(0.06f, 1f),
            height = (bounds.bottom - bounds.top).coerceIn(0.08f, 1f)
        )
    }

    private fun TargetBox.toPixelRect(widthPx: Int, heightPx: Int): android.graphics.Rect? {
        val left = (x.coerceIn(0f, 1f) * widthPx).roundToInt().coerceIn(0, widthPx - 1)
        val top = (y.coerceIn(0f, 1f) * heightPx).roundToInt().coerceIn(0, heightPx - 1)
        val right = ((x + width).coerceIn(0f, 1f) * widthPx).roundToInt().coerceIn(left + 1, widthPx)
        val bottom = ((y + height).coerceIn(0f, 1f) * heightPx).roundToInt().coerceIn(top + 1, heightPx)
        if (right - left < 12 || bottom - top < 12) return null
        return android.graphics.Rect(left, top, right, bottom)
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

    private fun PoseSkeleton.localScore(prior: CropKeyframe): Float {
        val parts = BodyLandmarkKind.values().mapNotNull { part(it) }
        if (parts.isEmpty()) return 0f
        val totalVisibility = parts.sumOf { it.visibility.toDouble() }.toFloat().coerceAtLeast(0.001f)
        val centerX = parts.sumOf { (it.x * it.visibility).toDouble() }.toFloat() / totalVisibility
        val centerY = parts.sumOf { (it.y * it.visibility).toDouble() }.toFloat() / totalVisibility
        val distance = abs(centerX - prior.centerX) + abs(centerY - prior.centerY)
        return (stabilityScore * 0.68f + (1f - distance / 0.58f).coerceIn(0f, 1f) * 0.32f).coerceIn(0f, 1f)
    }

    private fun manualPriorAt(timeMs: Long, anchors: List<CropKeyframe>): CropKeyframe? {
        if (anchors.isEmpty()) return null
        val sorted = anchors.sortedBy { it.timeMs }
        val previous = sorted.lastOrNull { it.timeMs <= timeMs }
        val next = sorted.firstOrNull { it.timeMs >= timeMs }
        return when {
            previous != null && next != null && previous.timeMs != next.timeMs -> {
                val span = (next.timeMs - previous.timeMs).coerceAtLeast(1L).toFloat()
                val t = ((timeMs - previous.timeMs).toFloat() / span).coerceIn(0f, 1f)
                CropKeyframe(
                    timeMs = timeMs,
                    centerX = previous.centerX + (next.centerX - previous.centerX) * t,
                    centerY = previous.centerY + (next.centerY - previous.centerY) * t,
                    scale = previous.scale + (next.scale - previous.scale) * t
                )
            }
            previous != null -> previous.copy(timeMs = timeMs)
            next != null -> next.copy(timeMs = timeMs)
            else -> null
        }
    }

    private data class PoseFrameSample(val timeMs: Long, val pose: PoseSkeleton?)
    private data class Point(val x: Float, val y: Float)
    private data class AnchorOffset(val dx: Float, val dy: Float, val visibility: Float)
    private data class WeightedVote(val point: Point, val weight: Float, val correctedOcclusion: Boolean)
    private data class CenterEstimate(val center: Point, val confidence: Float, val correctedOcclusion: Boolean)
    private data class LandmarkPoint(val x: Float, val y: Float, val visibility: Float)
    private data class TrackPoint(val keyframe: CropKeyframe, val confidence: Float, val correctedOcclusion: Boolean)
    private data class MotionState(val centerX: Float, val centerY: Float, val velocityX: Float, val velocityY: Float, val scale: Float)
    private data class AnchorConstraintRegion(val timeMs: Long, val radiusMs: Long, val bounds: Bounds)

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
        const val REFINE_PATCH_RADIUS_MS = 1_500L
        const val REFINE_BLEND_RADIUS_MS = 500L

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
