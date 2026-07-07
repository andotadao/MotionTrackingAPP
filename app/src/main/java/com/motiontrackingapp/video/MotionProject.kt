package com.motiontrackingapp.video

import android.net.Uri

data class MotionProject(
    val sourceUri: Uri? = null,
    val durationMs: Long = 0,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val step: EditorStep = EditorStep.Import,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val aspect: CropAspect = CropAspect.VerticalShorts,
    val cropCenterX: Float = 0.5f,
    val cropCenterY: Float = 0.5f,
    val cropScale: Float = 0.72f,
    val targetBox: TargetBox? = null,
    val targetTimeMs: Long = 0,
    val referenceBoxes: List<TimedTargetBox> = emptyList(),
    val keyframes: List<CropKeyframe> = emptyList(),
    val manualKeyframes: List<CropKeyframe> = emptyList(),
    val bodyLandmarks: List<UserBodyLandmark> = emptyList(),
    val poseDebugFrames: List<PoseDebugFrame> = emptyList(),
    val refineSampleMultiplier: Int = 1,
    val analysisProgress: Float = 0f,
    val analysisMessage: String = ""
)

enum class EditorStep(val label: String) {
    Import("1. Import"),
    Trim("2. Trim"),
    FrameTarget("3. Frame & Target"),
    Reference("4. Reference"),
    Analyze("5. Analyze"),
    Preview("6. Preview"),
    Keyframes("7. Keyframes"),
    Export("8. Export")
}

enum class CropAspect(val label: String, val width: Int, val height: Int) {
    VerticalShorts("9:16", 9, 16),
    Square("1:1", 1, 1),
    Portrait("4:5", 4, 5),
    Landscape("16:9", 16, 9)
}

data class TargetBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
)

data class TimedTargetBox(
    val timeMs: Long,
    val box: TargetBox
)

data class CropKeyframe(
    val timeMs: Long,
    val centerX: Float,
    val centerY: Float,
    val scale: Float
)

enum class BodyLandmarkKind {
    Face,
    Torso,
    LeftHand,
    RightHand,
    LeftFoot,
    RightFoot
}

data class UserBodyLandmark(
    val kind: BodyLandmarkKind,
    val timeMs: Long,
    val x: Float,
    val y: Float
)

data class PoseDebugFrame(
    val timeMs: Long,
    val landmarks: List<PoseDebugLandmark>
)

data class PoseDebugLandmark(
    val x: Float,
    val y: Float,
    val visibility: Float
)
