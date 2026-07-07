package com.motiontrackingapp

import android.content.Context
import android.app.Activity
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.motiontrackingapp.ui.MotionTrackTheme
import com.motiontrackingapp.video.CropAspect
import com.motiontrackingapp.video.CropKeyframe
import com.motiontrackingapp.video.BodyLandmarkKind
import com.motiontrackingapp.video.EditorStep
import com.motiontrackingapp.video.ExportHandle
import com.motiontrackingapp.video.ExportRequest
import com.motiontrackingapp.video.Media3DynamicCropExporter
import com.motiontrackingapp.video.MediaPipePoseTrackingAnalyzer
import com.motiontrackingapp.video.MotionProject
import com.motiontrackingapp.video.PoseTrackingAnalyzer
import com.motiontrackingapp.video.PoseDebugFrame
import com.motiontrackingapp.video.TargetBox
import com.motiontrackingapp.video.TemplateTrackingAnalyzer
import com.motiontrackingapp.video.TimedTargetBox
import com.motiontrackingapp.video.UserBodyLandmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.system.exitProcess

private val Ink = Color(0xFFD0B8AC)
private val Graphite = Color(0xFFEFE5DC)
private val Paper = Color(0xFFFBFEFB)
private val Line = Color(0xFFD0B8AC)
private val Muted = Color(0xFFD0B8AC)
private val Cyan = Color(0xFFD0B8AC)
private val Coral = Color(0xFFF3D8C7)
private val Gold = Color(0xFFEFE5DC)
private val Green = Color(0xFFD0B8AC)
private val Glass = Color(0xFFFBFEFB)
private val Dock = Color(0xEED0B8AC)
private val Powder = Color(0xFFF3D8C7)
private val Linen = Color(0xFFEFE5DC)
private val Porcelain = Color(0xFFFBFEFB)
private val PureWhite = Color(0xFFFFFFFF)

private enum class TrimDragHandle {
    Start,
    End,
    Playhead
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterImmersiveMode()
        setContent {
            MotionTrackTheme {
                MotionTrackApp()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    private fun enterImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.decorView.windowInsetsController?.let { controller ->
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }
}

@Composable
private fun MotionTrackApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? Activity
    var project by remember { mutableStateOf(MotionProject()) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var showReferencePrompt by remember { mutableStateOf(false) }
    fun requestExit() {
        showExitConfirm = true
    }
    fun exitApp() {
        activity?.finishAndRemoveTask()
        activity?.finishAffinity()
        exitProcess(0)
    }

    BackHandler(enabled = true) {
        requestExit()
    }

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("앱을 종료할까요?", color = Ink, fontWeight = FontWeight.Black) },
            text = { Text("현재 작업을 종료하고 프로세스를 닫습니다.", color = Muted) },
            confirmButton = {
                TextButton(onClick = ::exitApp) {
                    Text("종료", color = Ink, fontWeight = FontWeight.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) {
                    Text("취소", color = Ink)
                }
            }
        )
    }

    if (showReferencePrompt) {
        AlertDialog(
            onDismissRequest = { showReferencePrompt = false },
            title = { Text("Reference 영역을 추가할까요?", color = Ink, fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "영상이 흐리거나 움직임이 큰 경우 자동 추적이 흔들릴 수 있습니다. 원한다면 중간 지점의 인물 영역을 몇 개 더 지정해 분석 정확도를 높일 수 있습니다.",
                    color = Muted
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showReferencePrompt = false
                        scrubPosition = 0f
                        project = project.copy(step = EditorStep.Reference)
                    }
                ) {
                    Text("Reference 추가", color = Ink, fontWeight = FontWeight.Black)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showReferencePrompt = false
                        project = project.copy(step = EditorStep.Analyze)
                    }
                ) {
                    Text("바로 분석", color = Ink)
                }
            }
        )
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val videoInfo = readVideoInfo(context, uri)
            project = project.copy(
                sourceUri = uri,
                durationMs = videoInfo.durationMs,
                sourceWidth = videoInfo.width,
                sourceHeight = videoInfo.height,
                step = EditorStep.Trim,
                trimStartMs = 0,
                trimEndMs = videoInfo.durationMs
            )
            scrubPosition = 0f
        }
    }

    Surface(Modifier.fillMaxSize(), color = Porcelain) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(PureWhite, Porcelain, Linen, Powder)
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.weight(1f)) {
                    when (project.step) {
                        EditorStep.Import -> ImportScreen(onImport = { picker.launch("video/*") })
                        EditorStep.Trim -> TrimScreen(
                            project = project,
                            scrubPosition = scrubPosition,
                            onScrub = { scrubPosition = it },
                            onTrimChange = { startMs, endMs ->
                                project = project.copy(trimStartMs = startMs, trimEndMs = endMs)
                                scrubPosition = scrubPosition.coerceIn(0f, 1f)
                            },
                            onBack = { project = project.copy(step = EditorStep.Import) },
                            onNext = {
                                scrubPosition = 0f
                                project = project.copy(step = EditorStep.FrameTarget)
                            }
                        )
                        EditorStep.FrameTarget -> FrameTargetScreen(
                            project = project,
                            scrubPosition = scrubPosition,
                            onScrub = { scrubPosition = it },
                            onAspectChange = { project = project.copy(aspect = it) },
                            onCropScaleChange = { project = project.copy(cropScale = it) },
                            onBodyLandmark = { landmark ->
                                val nextLandmarks = project.bodyLandmarks
                                    .filterNot { it.kind == landmark.kind }
                                    .plus(landmark)
                                project = project.copy(
                                    bodyLandmarks = nextLandmarks,
                                    targetBox = nextLandmarks.toTargetBox() ?: project.targetBox,
                                    targetTimeMs = landmark.timeMs
                                )
                            },
                            onBack = { project = project.copy(step = EditorStep.Trim) },
                            onNext = { showReferencePrompt = true }
                        )
                        EditorStep.Reference -> ReferenceBoxScreen(
                            project = project,
                            scrubPosition = scrubPosition,
                            onScrub = { scrubPosition = it },
                            onProjectChange = { project = it },
                            onBack = { project = project.copy(step = EditorStep.FrameTarget) },
                            onAnalyze = { project = project.copy(step = EditorStep.Analyze) }
                        )
                        EditorStep.Analyze -> AnalyzeScreen(
                            project = project,
                            onCancel = {
                                requestExit()
                            },
                            onComplete = { analyzedKeyframes, warnings, poseDebugFrames ->
                                scrubPosition = 0f
                                project = project.copy(
                                    step = EditorStep.Preview,
                                    analysisProgress = 1f,
                                    keyframes = analyzedKeyframes,
                                    poseDebugFrames = poseDebugFrames,
                                    cropCenterX = analyzedKeyframes.firstOrNull()?.centerX ?: project.cropCenterX,
                                    cropCenterY = analyzedKeyframes.firstOrNull()?.centerY ?: project.cropCenterY,
                                    analysisMessage = warnings.joinToString(" ").ifBlank {
                                        "Tracked ${analyzedKeyframes.size} crop keyframes."
                                    }
                                )
                            }
                        )
                        EditorStep.Preview -> PreviewScreen(
                            project = project,
                            scrubPosition = scrubPosition,
                            onScrub = { scrubPosition = it },
                            onExport = { project = project.copy(step = EditorStep.Export) },
                            onRefine = { project = project.copy(step = EditorStep.Keyframes) }
                        )
                        EditorStep.Keyframes -> KeyframeScreen(
                            project = project,
                            scrubPosition = scrubPosition,
                            onScrub = { scrubPosition = it },
                            onProjectChange = {
                                project = it
                            },
                            onReanalyze = { sampleMultiplier ->
                                project = project.copy(
                                    step = EditorStep.Analyze,
                                    refineSampleMultiplier = sampleMultiplier
                                )
                            },
                            onBack = {
                                scrubPosition = 0f
                                project = project.copy(step = EditorStep.Preview)
                            }
                        )
                        EditorStep.Export -> ExportScreen(
                            project = project,
                            onPreview = {
                                scrubPosition = 0f
                                project = project.copy(step = EditorStep.Preview)
                            },
                            onDone = { project = MotionProject() }
                        )
                    }
                    if (project.step != EditorStep.Import && project.step != EditorStep.Analyze) {
                        HomeButton(
                            onClick = {
                                project = MotionProject()
                                scrubPosition = 0f
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportScreen(onImport: () -> Unit) {
    ScreenColumn {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable { onImport() }
                .background(Graphite)
                .border(1.dp, Ink.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
        ) {
            Image(
                painter = painterResource(id = R.drawable.import_hero_climber),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Canvas(Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to PureWhite.copy(alpha = 0.02f),
                        0.52f to Ink.copy(alpha = 0.08f),
                        1f to Ink.copy(alpha = 0.82f)
                    )
                )
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Powder.copy(alpha = 0.22f),
                        0.55f to Color.Transparent,
                        1f to Linen.copy(alpha = 0.18f)
                    )
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text("Import video", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = PureWhite)
                Text("Track the climber. Reframe the motion. Export the moment.", color = PureWhite.copy(alpha = 0.82f), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun TrimScreen(
    project: MotionProject,
    scrubPosition: Float,
    onScrub: (Float) -> Unit,
    onTrimChange: (Long, Long) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    var playing by remember(project.sourceUri, project.trimStartMs, project.trimEndMs) { mutableStateOf(false) }
    ScreenColumn {
        VideoStage(
            project = project,
            scrubPosition = scrubPosition,
            autoPlay = playing,
            showTrim = true,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            fillContainer = true,
            loopStartMs = project.trimStartMs,
            loopEndMs = effectiveTrimEndMs(project),
            onPositionUpdate = { positionMs ->
                val start = project.trimStartMs
                val end = effectiveTrimEndMs(project)
                if (end > start) {
                    onScrub(((positionMs - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f))
                }
            }
        )
        ControlDock("Select clip range", "Drag in/out handles, scrub, or play the selected range.") {
            TrimRangeSelector(
                project = project,
                scrubPosition = scrubPosition,
                onScrub = onScrub,
                onTrimChange = onTrimChange
            )
            PlaybackControls(
                playing = playing,
                positionLabel = formatTime(playbackPositionMs(project, scrubPosition)),
                durationLabel = formatTime((effectiveTrimEndMs(project) - project.trimStartMs).coerceAtLeast(0)),
                onToggle = { playing = !playing }
            )
            NavigationRow(onBack, "Next", onNext)
        }
    }
}

@Composable
private fun FrameTargetScreen(
    project: MotionProject,
    scrubPosition: Float,
    onScrub: (Float) -> Unit,
    onAspectChange: (CropAspect) -> Unit,
    onCropScaleChange: (Float) -> Unit,
    onBodyLandmark: (UserBodyLandmark) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    var selectedLandmark by remember(project.sourceUri) { mutableStateOf(BodyLandmarkKind.Face) }
    val completedLandmarkKinds = project.bodyLandmarks.map { it.kind }.toSet()

    LaunchedEffect(completedLandmarkKinds) {
        firstMissingBodyLandmarkKind(project.bodyLandmarks)?.let { selectedLandmark = it }
    }

    LaunchedEffect(project.sourceUri, project.trimStartMs, project.trimEndMs) {
        onScrub(0f)
    }

    ScreenColumn {
        AnchorVideoStage(
            project = project,
            scrubPosition = scrubPosition,
            selectedLandmark = selectedLandmark,
            onLandmark = { landmark ->
                onBodyLandmark(landmark)
                selectedLandmark = firstMissingBodyLandmarkKind(project.bodyLandmarks + landmark)
                    ?: nextBodyLandmarkKind(selectedLandmark, project.bodyLandmarks + landmark)
            },
            modifier = Modifier.weight(1f)
        )
        CompactControlDock {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AspectSelector(
                    current = project.aspect,
                    onAspectChange = onAspectChange
                )
                BodyLandmarkSelector(
                    selected = selectedLandmark,
                    landmarks = project.bodyLandmarks,
                    onSelect = { selectedLandmark = it }
                )
                SliderLabelDark("Crop size", "${(project.cropScale * 100).roundToLong()}%")
                Slider(
                    value = project.cropScale,
                    onValueChange = { onCropScaleChange(it.coerceIn(0.42f, 0.94f)) },
                    valueRange = 0.42f..0.94f,
                    modifier = Modifier.height(28.dp),
                    colors = paletteSliderColors()
                )
                Timeline(project, scrubPosition, onScrub, showTrim = false, compact = true)
            }
            NavigationRow(onBack, "Analyze", onNext)
        }
    }
}

@Composable
private fun ReferenceBoxScreen(
    project: MotionProject,
    scrubPosition: Float,
    onScrub: (Float) -> Unit,
    onProjectChange: (MotionProject) -> Unit,
    onBack: () -> Unit,
    onAnalyze: () -> Unit
) {
    val currentTimeMs = playbackPositionMs(project, scrubPosition)
    var draftBox by remember(project.sourceUri, currentTimeMs) {
        mutableStateOf(
            project.referenceBoxes.minByOrNull { kotlin.math.abs(it.timeMs - currentTimeMs) }?.box
                ?: project.targetBox
                ?: TargetBox(0.32f, 0.22f, 0.36f, 0.46f)
        )
    }

    ScreenColumn {
        ReferenceBoxStage(
            project = project,
            scrubPosition = scrubPosition,
            draftBox = draftBox,
            onDraftBoxChange = { draftBox = it },
            modifier = Modifier.weight(1f)
        )
        CompactControlDock {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    "필요한 지점에서 인물 영역을 박스로 직접 잡아주세요.",
                    color = Ink,
                    fontWeight = FontWeight.Black,
                    style = MaterialTheme.typography.labelMedium
                )
                Timeline(project, scrubPosition, onScrub, showTrim = false, compact = true)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton(
                        "+ Reference",
                        {
                            onProjectChange(project.withReferenceBox(currentTimeMs, draftBox))
                        },
                        Modifier.weight(1f)
                    )
                    SecondaryButton(
                        "Clear",
                        { onProjectChange(project.copy(referenceBoxes = emptyList())) },
                        Modifier.weight(1f),
                        enabled = project.referenceBoxes.isNotEmpty()
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Back", onBack, Modifier.weight(1f))
                    PrimaryButton(
                        "Analyze ${if (project.referenceBoxes.isNotEmpty()) "(${project.referenceBoxes.size})" else ""}",
                        onAnalyze,
                        Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReferenceBoxStage(
    project: MotionProject,
    scrubPosition: Float,
    draftBox: TargetBox,
    onDraftBoxChange: (TargetBox) -> Unit,
    modifier: Modifier = Modifier
) {
    val sourceUri = project.sourceUri
    val playbackPositionMs = playbackPositionMs(project, scrubPosition)
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    val stageSizePx = Size(stageSize.width.toFloat(), stageSize.height.toFloat())
    val videoRect = if (stageSize.width > 0 && stageSize.height > 0) {
        videoContentRect(project, stageSizePx)
    } else {
        Rect(Offset.Zero, Size.Zero)
    }

    fun targetToStage(box: TargetBox): Rect {
        val left = videoRect.left + videoRect.width * box.x
        val top = videoRect.top + videoRect.height * box.y
        return Rect(
            Offset(left, top),
            Size(videoRect.width * box.width, videoRect.height * box.height)
        )
    }

    fun stageRectToTarget(rect: Rect): TargetBox {
        val clippedLeft = rect.left.coerceIn(videoRect.left, videoRect.right)
        val clippedTop = rect.top.coerceIn(videoRect.top, videoRect.bottom)
        val clippedRight = rect.right.coerceIn(videoRect.left, videoRect.right)
        val clippedBottom = rect.bottom.coerceIn(videoRect.top, videoRect.bottom)
        val left = minOf(clippedLeft, clippedRight)
        val top = minOf(clippedTop, clippedBottom)
        val right = maxOf(clippedLeft, clippedRight)
        val bottom = maxOf(clippedTop, clippedBottom)
        return TargetBox(
            x = ((left - videoRect.left) / videoRect.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
            y = ((top - videoRect.top) / videoRect.height.coerceAtLeast(1f)).coerceIn(0f, 1f),
            width = ((right - left) / videoRect.width.coerceAtLeast(1f)).coerceIn(0.06f, 1f),
            height = ((bottom - top) / videoRect.height.coerceAtLeast(1f)).coerceIn(0.08f, 1f)
        ).coerced()
    }
    var dragStart by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(sourceAspectRatio(project))
            .clip(RoundedCornerShape(12.dp))
            .background(Graphite)
            .border(1.dp, Ink.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .onSizeChanged { stageSize = it }
            .pointerInput(videoRect, playbackPositionMs) {
                detectDragGestures(
                    onDragStart = { offset ->
                        if (videoRect.contains(offset)) {
                            dragStart = offset
                            onDraftBoxChange(stageRectToTarget(Rect(offset, Size(1f, 1f))))
                        }
                    },
                    onDragEnd = { dragStart = null },
                    onDragCancel = { dragStart = null },
                    onDrag = { change, _ ->
                        val start = dragStart ?: return@detectDragGestures
                        val current = Offset(
                            change.position.x.coerceIn(videoRect.left, videoRect.right),
                            change.position.y.coerceIn(videoRect.top, videoRect.bottom)
                        )
                        onDraftBoxChange(
                            stageRectToTarget(
                                Rect(
                                    left = minOf(start.x, current.x),
                                    top = minOf(start.y, current.y),
                                    right = maxOf(start.x, current.x),
                                    bottom = maxOf(start.y, current.y)
                                )
                            )
                        )
                    }
                )
            }
    ) {
        if (sourceUri != null) {
            RealVideoSurface(
                uri = sourceUri,
                positionMs = playbackPositionMs,
                autoPlay = false,
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
                modifier = Modifier.fillMaxSize()
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                color = Ink.copy(alpha = 0.08f),
                topLeft = videoRect.topLeft,
                size = videoRect.size,
                cornerRadius = CornerRadius(20f, 20f)
            )
            project.referenceBoxes.forEachIndexed { index, reference ->
                val rect = targetToStage(reference.box)
                drawRoundRect(
                    color = Cyan.copy(alpha = 0.18f),
                    topLeft = rect.topLeft,
                    size = rect.size,
                    cornerRadius = CornerRadius(14f, 14f)
                )
                drawRoundRect(
                    color = Cyan.copy(alpha = 0.72f),
                    topLeft = rect.topLeft,
                    size = rect.size,
                    cornerRadius = CornerRadius(14f, 14f),
                    style = Stroke(width = 3f)
                )
                drawCircle(
                    color = Ink,
                    radius = 10f,
                    center = Offset(rect.left + 16f, rect.top + 16f)
                )
                drawContext.canvas.nativeCanvas.drawText(
                    "${index + 1}",
                    rect.left + 12f,
                    rect.top + 21f,
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.WHITE
                        textSize = 20f
                        isFakeBoldText = true
                    }
                )
            }
            val draft = targetToStage(draftBox)
            drawRoundRect(
                color = Graphite.copy(alpha = 0.26f),
                topLeft = videoRect.topLeft,
                size = videoRect.size,
                cornerRadius = CornerRadius(20f, 20f)
            )
            drawRoundRect(
                color = Coral.copy(alpha = 0.20f),
                topLeft = draft.topLeft,
                size = draft.size,
                cornerRadius = CornerRadius(16f, 16f)
            )
            drawRoundRect(
                color = Coral,
                topLeft = draft.topLeft,
                size = draft.size,
                cornerRadius = CornerRadius(16f, 16f),
                style = Stroke(width = 4.5f)
            )
        }
        VideoStatusBadge(
            text = "Reference ${formatTime(playbackPositionMs)}",
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
        )
    }
}

@Composable
private fun BodyLandmarkSelector(
    selected: BodyLandmarkKind,
    landmarks: List<UserBodyLandmark>,
    onSelect: (BodyLandmarkKind) -> Unit
) {
    val completed = landmarks.map { it.kind }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "다음 점: ${bodyLandmarkLabel(selected)}",
            color = Ink,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Black
        )
        BodyLandmarkKind.values().toList().chunked(3).forEach { rowKinds ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                rowKinds.forEach { kind ->
                    val isSelected = selected == kind
                    val isDone = kind in completed
                    Button(
                        onClick = { onSelect(kind) },
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp),
                        shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                isSelected -> Ink
                                isDone -> bodyLandmarkColor(kind).copy(alpha = 0.30f)
                                else -> PureWhite.copy(alpha = 0.74f)
                            },
                            contentColor = if (isSelected) PureWhite else Ink
                        ),
                        contentPadding = ButtonDefaults.ContentPadding
                    ) {
                        Text(
                            text = "${bodyLandmarkLabel(kind)}${if (isDone) " ✓" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnchorVideoStage(
    project: MotionProject,
    scrubPosition: Float,
    selectedLandmark: BodyLandmarkKind,
    onLandmark: (UserBodyLandmark) -> Unit,
    modifier: Modifier = Modifier
) {
    val sourceUri = project.sourceUri
    val playbackPositionMs = playbackPositionMs(project, scrubPosition)
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    val stageSizePx = Size(stageSize.width.toFloat(), stageSize.height.toFloat())
    val videoRect = if (stageSize.width > 0 && stageSize.height > 0) {
        videoContentRect(project, stageSizePx)
    } else {
        Rect(Offset.Zero, Size.Zero)
    }
    var anchorZoom by remember(sourceUri) { mutableFloatStateOf(1f) }
    var anchorPan by remember(sourceUri) { mutableStateOf(Offset.Zero) }
    val displayZoom by animateFloatAsState(
        targetValue = anchorZoom,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "anchorZoom"
    )
    val displayPan by animateOffsetAsState(
        targetValue = anchorPan,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "anchorPan"
    )
    val stageCenter = Offset(stageSize.width / 2f, stageSize.height / 2f)
    fun clampAnchorPan(nextPan: Offset, zoom: Float): Offset {
        if (stageSize.width <= 0 || stageSize.height <= 0 || zoom <= 1f) return Offset.Zero
        val maxX = stageSize.width * (zoom - 1f) / 2f
        val maxY = stageSize.height * (zoom - 1f) / 2f
        return Offset(
            x = nextPan.x.coerceIn(-maxX, maxX),
            y = nextPan.y.coerceIn(-maxY, maxY)
        )
    }
    fun transformedPoint(base: Offset): Offset =
        stageCenter + (base - stageCenter) * displayZoom + displayPan
    fun inverseTransformedPoint(transformed: Offset): Offset =
        stageCenter + (transformed - anchorPan - stageCenter) / anchorZoom.coerceAtLeast(1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(sourceAspectRatio(project))
            .clip(RoundedCornerShape(12.dp))
            .background(Graphite)
            .border(1.dp, Ink.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .onSizeChanged { stageSize = it }
    ) {
        if (sourceUri != null) {
            RealVideoSurface(
                uri = sourceUri,
                positionMs = playbackPositionMs,
                autoPlay = false,
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = displayZoom
                        scaleY = displayZoom
                        translationX = displayPan.x
                        translationY = displayPan.y
                    }
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            if (sourceUri != null) {
                val transformedVideoTopLeft = transformedPoint(videoRect.topLeft)
                val transformedVideoBottomRight = transformedPoint(videoRect.bottomRight)
                drawRoundRect(
                    color = Ink.copy(alpha = 0.08f),
                    topLeft = transformedVideoTopLeft,
                    size = Size(
                        transformedVideoBottomRight.x - transformedVideoTopLeft.x,
                        transformedVideoBottomRight.y - transformedVideoTopLeft.y
                    ),
                    cornerRadius = CornerRadius(20f, 20f)
                )
            }

            val activeCrop = interpolatedCropKeyframe(project, playbackPositionMs)
            val crop = cropRectFor(
                project.copy(
                    cropCenterX = activeCrop.centerX,
                    cropCenterY = activeCrop.centerY,
                    cropScale = activeCrop.scale
                ),
                videoRect.size
            )
            val cropTopLeft = transformedPoint(Offset(videoRect.left + crop.left, videoRect.top + crop.top))
            val cropBottomRight = transformedPoint(Offset(videoRect.left + crop.right, videoRect.top + crop.bottom))
            val cropSize = Size(cropBottomRight.x - cropTopLeft.x, cropBottomRight.y - cropTopLeft.y)
            drawRoundRect(Ink.copy(alpha = 0.16f), topLeft = cropTopLeft, size = cropSize, cornerRadius = CornerRadius(18f, 18f))
            drawRoundRect(Cyan, topLeft = cropTopLeft, size = cropSize, cornerRadius = CornerRadius(18f, 18f), style = Stroke(width = 4.5f))

            project.targetBox?.let { target ->
                val targetTopLeft = transformedPoint(
                    Offset(videoRect.left + videoRect.width * target.x, videoRect.top + videoRect.height * target.y)
                )
                val targetBottomRight = transformedPoint(
                    Offset(
                        videoRect.left + videoRect.width * (target.x + target.width),
                        videoRect.top + videoRect.height * (target.y + target.height)
                    )
                )
                drawRoundRect(
                    Coral,
                    topLeft = targetTopLeft,
                    size = Size(targetBottomRight.x - targetTopLeft.x, targetBottomRight.y - targetTopLeft.y),
                    cornerRadius = CornerRadius(14f, 14f),
                    style = Stroke(width = 4f)
                )
            }

            project.bodyLandmarks.forEach { landmark ->
                val center = transformedPoint(
                    Offset(
                        videoRect.left + videoRect.width * landmark.x,
                        videoRect.top + videoRect.height * landmark.y
                    )
                )
                drawCircle(PureWhite.copy(alpha = 0.92f), radius = 13f, center = center)
                drawCircle(bodyLandmarkColor(landmark.kind), radius = 9f, center = center)
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(stageSize) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val oldZoom = anchorZoom.coerceAtLeast(1f)
                        val nextZoom = (anchorZoom * zoom).coerceIn(1f, 4f)
                        val zoomRatio = nextZoom / oldZoom
                        val focalPan = centroid - stageCenter - (centroid - stageCenter - anchorPan) * zoomRatio
                        val nextPan = if (nextZoom <= 1.01f) Offset.Zero else focalPan + pan
                        anchorZoom = nextZoom
                        anchorPan = clampAnchorPan(nextPan, nextZoom)
                    }
                }
                .pointerInput(selectedLandmark, playbackPositionMs, videoRect) {
                    detectTapGestures(
                        onDoubleTap = {
                            anchorZoom = 1f
                            anchorPan = Offset.Zero
                        },
                        onTap = { offset ->
                            val base = inverseTransformedPoint(offset)
                            if (!videoRect.contains(base) || videoRect.width <= 0f || videoRect.height <= 0f) return@detectTapGestures
                            val videoLocal = base - videoRect.topLeft
                        val landmark = UserBodyLandmark(
                            kind = selectedLandmark,
                            timeMs = playbackPositionMs,
                                x = (videoLocal.x / videoRect.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                                y = (videoLocal.y / videoRect.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        )
                        onLandmark(landmark)
                        }
                    )
                }
        ) {
            if (displayZoom > 1.01f) {
                VideoStatusBadge(
                    text = "${displayZoom.roundToInt()}x · 두 번 탭 초기화",
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                )
            }
        }
        VideoStatusBadge(
            text = "다음 점: ${bodyLandmarkLabel(selectedLandmark)}",
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
        )
    }
}

private fun nextBodyLandmarkKind(
    current: BodyLandmarkKind,
    existing: List<UserBodyLandmark>
): BodyLandmarkKind {
    val sequence = BodyLandmarkKind.values().toList()
    val completed = existing.map { it.kind }.toMutableSet().apply { add(current) }
    return sequence.firstOrNull { it !in completed }
        ?: sequence[(sequence.indexOf(current).coerceAtLeast(0) + 1) % sequence.size]
}

private fun firstMissingBodyLandmarkKind(existing: List<UserBodyLandmark>): BodyLandmarkKind? {
    val completed = existing.map { it.kind }.toSet()
    return BodyLandmarkKind.values().firstOrNull { it !in completed }
}

private fun List<UserBodyLandmark>.toTargetBox(): TargetBox? {
    val valid = filter { it.x in 0f..1f && it.y in 0f..1f }
    if (valid.size < 3) return null
    val minX = valid.minOf { it.x }
    val maxX = valid.maxOf { it.x }
    val minY = valid.minOf { it.y }
    val maxY = valid.maxOf { it.y }
    val paddingX = ((maxX - minX) * 0.25f).coerceIn(0.04f, 0.14f)
    val paddingY = ((maxY - minY) * 0.20f).coerceIn(0.05f, 0.16f)
    val left = (minX - paddingX).coerceIn(0f, 1f)
    val top = (minY - paddingY).coerceIn(0f, 1f)
    val right = (maxX + paddingX).coerceIn(left + 0.08f, 1f)
    val bottom = (maxY + paddingY).coerceIn(top + 0.12f, 1f)
    return TargetBox(left, top, right - left, bottom - top)
}

private fun TargetBox.coerced(): TargetBox {
    val left = x.coerceIn(0f, 0.94f)
    val top = y.coerceIn(0f, 0.92f)
    val right = (x + width).coerceIn(left + 0.06f, 1f)
    val bottom = (y + height).coerceIn(top + 0.08f, 1f)
    return TargetBox(left, top, right - left, bottom - top)
}

private fun MotionProject.withReferenceBox(timeMs: Long, box: TargetBox): MotionProject {
    val next = TimedTargetBox(timeMs = timeMs, box = box.coerced())
    val replaceWindowMs = 700L
    val withoutNearby = referenceBoxes.filter { kotlin.math.abs(it.timeMs - timeMs) > replaceWindowMs }
    return copy(
        referenceBoxes = (withoutNearby + next).sortedBy { it.timeMs },
        analysisMessage = "Reference area added. Analyze will use it as a local search hint."
    )
}

private fun bodyLandmarkLabel(kind: BodyLandmarkKind): String =
    when (kind) {
        BodyLandmarkKind.Face -> "얼굴"
        BodyLandmarkKind.Torso -> "몸통"
        BodyLandmarkKind.LeftHand -> "왼손"
        BodyLandmarkKind.RightHand -> "오른손"
        BodyLandmarkKind.LeftFoot -> "왼발"
        BodyLandmarkKind.RightFoot -> "오른발"
    }

private fun bodyLandmarkColor(kind: BodyLandmarkKind): Color =
    when (kind) {
        BodyLandmarkKind.Face -> Color(0xFF7D4F42)
        BodyLandmarkKind.Torso -> Color(0xFFB3745A)
        BodyLandmarkKind.LeftHand -> Color(0xFFCB997E)
        BodyLandmarkKind.RightHand -> Color(0xFFE29578)
        BodyLandmarkKind.LeftFoot -> Color(0xFFA98467)
        BodyLandmarkKind.RightFoot -> Color(0xFF6D6875)
    }

@Composable
private fun AnalyzeScreen(
    project: MotionProject,
    onCancel: () -> Unit,
    onComplete: (List<CropKeyframe>, List<String>, List<PoseDebugFrame>) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var progress by remember(project.sourceUri, project.targetBox, project.targetTimeMs, project.bodyLandmarks, project.manualKeyframes, project.refineSampleMultiplier) { mutableFloatStateOf(0.08f) }
    val isRefineAnalysis = project.manualKeyframes.isNotEmpty() && project.keyframes.isNotEmpty()
    var failed by remember(project.sourceUri, project.targetBox, project.targetTimeMs, project.bodyLandmarks, project.manualKeyframes, project.refineSampleMultiplier) { mutableStateOf(false) }
    var analyzing by remember(project.sourceUri, project.targetBox, project.targetTimeMs, project.bodyLandmarks, project.manualKeyframes, project.refineSampleMultiplier) { mutableStateOf(false) }
    var retryCount by remember(project.sourceUri, project.targetBox, project.targetTimeMs, project.bodyLandmarks, project.manualKeyframes, project.refineSampleMultiplier) { mutableLongStateOf(0L) }
    var routeLoopStep by remember(project.sourceUri, project.targetBox, project.targetTimeMs, project.bodyLandmarks, project.manualKeyframes, project.refineSampleMultiplier) { mutableLongStateOf(0L) }
    val sessionTips = remember(project.sourceUri, project.targetBox, project.targetTimeMs, project.bodyLandmarks, project.manualKeyframes, project.refineSampleMultiplier, retryCount) {
        climbingAnalyzeTips.shuffled()
    }

    LaunchedEffect(analyzing, retryCount) {
        while (analyzing && !failed) {
            delay(180L)
            progress = (progress + 0.025f).coerceAtMost(0.88f)
        }
    }

    LaunchedEffect(analyzing, failed, retryCount) {
        while (analyzing && !failed) {
            delay(800L)
            routeLoopStep += 1
        }
    }

    LaunchedEffect(project.sourceUri, project.targetBox, project.targetTimeMs, project.bodyLandmarks, project.manualKeyframes, project.refineSampleMultiplier, project.trimStartMs, project.trimEndMs, project.cropScale, retryCount) {
        failed = false
        analyzing = true
        progress = 0.18f
        routeLoopStep = 0L
        val result = withContext(Dispatchers.Default) { runTrackingAnalysis(context, project) }
        analyzing = false
        if (result.cropKeyframes.isNotEmpty()) {
            progress = 1f
            onComplete(result.cropKeyframes, result.warnings, result.poseDebugFrames)
        } else {
            failed = true
            progress = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.radialGradient(listOf(PureWhite, Porcelain, Powder)))
            .border(1.dp, Ink.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
            .padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                if (failed) "Analyze failed" else if (isRefineAnalysis) "Re-analyzing" else "Analyzing",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                color = Ink
            )
            BoulderingRouteProgress(
                progress = progress,
                failed = failed,
                loopStep = if (analyzing) routeLoopStep else null
            )
            AnalyzeTipCard(loopStep = routeLoopStep, failed = failed, tips = sessionTips)
            if (failed) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Cancel", onCancel, Modifier.weight(1f))
                    PrimaryButton("Retry", { retryCount += 1 }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AnalyzeTipCard(loopStep: Long, failed: Boolean, tips: List<String>) {
    val tip = if (failed) {
        "분석이 실패했다면 trim 구간을 조금 줄이거나, 인물이 잘 보이는 지점에 Reference 박스를 추가해 주세요."
    } else {
        val tipWindow = (loopStep / ANALYZE_ROUTE_HOLD_CYCLE_STEPS).coerceAtLeast(0L)
        tips[(tipWindow % tips.size).toInt()]
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PureWhite.copy(alpha = 0.72f))
            .border(1.dp, Ink.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "Climbing tip",
            color = Ink.copy(alpha = 0.56f),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Black
        )
        Text(
            tip,
            color = Ink,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PreviewScreen(
    project: MotionProject,
    scrubPosition: Float,
    onScrub: (Float) -> Unit,
    onExport: () -> Unit,
    onRefine: () -> Unit
) {
    var seekToken by remember(project.sourceUri, project.keyframes) { mutableLongStateOf(0L) }
    var showMotionGraph by remember(project.sourceUri, project.keyframes) { mutableStateOf(false) }
    var showPoseLandmarks by remember(project.sourceUri, project.poseDebugFrames) { mutableStateOf(false) }
    fun seekFromUser(nextScrub: Float) {
        onScrub(nextScrub)
        seekToken += 1L
    }

    ScreenColumn {
        OutputPreviewStage(
            project = project,
            scrubPosition = scrubPosition,
            modifier = Modifier.weight(1f),
            seekToken = seekToken,
            showMotionGraph = showMotionGraph,
            showPoseLandmarks = showPoseLandmarks,
            onPlaybackPosition = { positionMs ->
                val start = project.trimStartMs
                val end = effectiveTrimEndMs(project)
                if (end > start) {
                    onScrub(((positionMs - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f))
                }
            }
        )
        ToolDock {
            Timeline(project, scrubPosition, onScrub = ::seekFromUser, showTrim = false, compact = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    if (showMotionGraph) "Graph On" else "Graph",
                    { showMotionGraph = !showMotionGraph },
                    Modifier.weight(1f)
                )
                SecondaryButton(
                    if (showPoseLandmarks) "Pose On" else "Pose",
                    { showPoseLandmarks = !showPoseLandmarks },
                    Modifier.weight(1f),
                    enabled = project.poseDebugFrames.isNotEmpty()
                )
                SecondaryButton("Refine", onRefine, Modifier.weight(1f))
                PrimaryButton("Export", onExport, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun KeyframeScreen(
    project: MotionProject,
    scrubPosition: Float,
    onScrub: (Float) -> Unit,
    onProjectChange: (MotionProject) -> Unit,
    onReanalyze: (Int) -> Unit,
    onBack: () -> Unit
) {
    val currentTimeMs = playbackPositionMs(project, scrubPosition)
    val currentKeyframe = interpolatedCropKeyframe(project, currentTimeMs)
    var showPoseLandmarks by remember(project.sourceUri, project.poseDebugFrames) { mutableStateOf(false) }

    fun applyManualEdit(centerX: Float, centerY: Float, scale: Float = currentKeyframe.scale) {
        onProjectChange(
            project.withManualKeyframe(
                timeMs = currentTimeMs,
                centerX = centerX,
                centerY = centerY,
                scale = scale
            )
        )
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            VideoStage(
                project,
                scrubPosition,
                autoPlay = false,
                showCrop = true,
                showTarget = true,
                showPoseLandmarks = showPoseLandmarks,
                tall = true,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(project.keyframes, scrubPosition) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                val videoRect = videoContentRect(project, Size(size.width.toFloat(), size.height.toFloat()))
                                applyManualEdit(
                                    centerX = ((offset.x - videoRect.left) / videoRect.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                                    centerY = ((offset.y - videoRect.top) / videoRect.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                )
                            },
                            onDrag = { change, _ ->
                                val videoRect = videoContentRect(project, Size(size.width.toFloat(), size.height.toFloat()))
                                applyManualEdit(
                                    centerX = ((change.position.x - videoRect.left) / videoRect.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                                    centerY = ((change.position.y - videoRect.top) / videoRect.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                )
                            }
                        )
                    }
                    .pointerInput(project.keyframes, scrubPosition) {
                        detectTapGestures { offset ->
                            val videoRect = videoContentRect(project, Size(size.width.toFloat(), size.height.toFloat()))
                            applyManualEdit(
                                centerX = ((offset.x - videoRect.left) / videoRect.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                                centerY = ((offset.y - videoRect.top) / videoRect.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                            )
                        }
                    }
            )
            RefineOverlay(
                project = project,
                scrubPosition = scrubPosition,
                currentKeyframe = currentKeyframe,
                onScrub = onScrub,
                onScaleChange = { scale ->
                    applyManualEdit(
                        centerX = currentKeyframe.centerX,
                        centerY = currentKeyframe.centerY,
                        scale = scale
                    )
                },
                onReanalyze = onReanalyze,
                showPoseLandmarks = showPoseLandmarks,
                onTogglePoseLandmarks = { showPoseLandmarks = !showPoseLandmarks },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
        SecondaryButton("Back to Preview", onBack, Modifier.fillMaxWidth())
    }
}

@Composable
private fun RefineOverlay(
    project: MotionProject,
    scrubPosition: Float,
    currentKeyframe: CropKeyframe,
    onScrub: (Float) -> Unit,
    onScaleChange: (Float) -> Unit,
    onReanalyze: (Int) -> Unit,
    showPoseLandmarks: Boolean,
    onTogglePoseLandmarks: () -> Unit,
    modifier: Modifier = Modifier
) {
    DarkPanel(
        modifier = modifier.padding(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Refine ${formatTime(currentKeyframe.timeMs)}", color = Ink, fontWeight = FontWeight.Black)
                StatusPill("${project.manualKeyframes.size} anchors", Coral)
            }
            Timeline(project, scrubPosition, onScrub = onScrub, showTrim = false, compact = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    if (showPoseLandmarks) "Pose On" else "Pose",
                    onTogglePoseLandmarks,
                    Modifier.weight(1f),
                    enabled = project.poseDebugFrames.isNotEmpty()
                )
                PrimaryButton(
                    "Re-analyze",
                    { onReanalyze(1) },
                    Modifier.weight(1f),
                    enabled = project.manualKeyframes.isNotEmpty()
                )
                SecondaryButton(
                    "2x Analyze",
                    { onReanalyze(2) },
                    Modifier.weight(1f),
                    enabled = project.manualKeyframes.isNotEmpty()
                )
            }
            SliderLabelDark("Crop size", "${(currentKeyframe.scale * 100).roundToLong()}%")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = currentKeyframe.scale.coerceIn(0.42f, 0.94f),
                    onValueChange = { onScaleChange(it.coerceIn(0.42f, 0.94f)) },
                    valueRange = 0.42f..0.94f,
                    modifier = Modifier.weight(1f),
                    colors = paletteSliderColors()
                )
            }
        }
    }
}

@Composable
private fun ExportScreen(project: MotionProject, onPreview: () -> Unit, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var exportPath by remember(project.sourceUri, project.keyframes) { mutableStateOf("") }
    var exportStatus by remember(project.sourceUri, project.keyframes) { mutableStateOf("Ready") }
    var exporting by remember(project.sourceUri, project.keyframes) { mutableStateOf(false) }
    var completed by remember(project.sourceUri, project.keyframes) { mutableStateOf(false) }
    var exportProgress by remember(project.sourceUri, project.keyframes) { mutableFloatStateOf(0f) }
    var exportHandle by remember(project.sourceUri, project.keyframes) { mutableStateOf<ExportHandle?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    LaunchedEffect(exporting, exportHandle) {
        while (exporting) {
            exportHandle?.progressPercent?.invoke()?.let { percent ->
                exportProgress = (percent / 100f).coerceIn(0f, 1f)
                exportStatus = "Exporting $percent%"
            }
            delay(250L)
        }
    }

    ScreenColumn {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.radialGradient(listOf(PureWhite, Porcelain, Powder)))
                .border(1.dp, Ink.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                .padding(22.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SuccessMark()
                Text(exportStatus, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = Ink)
                Text(
                    if (exportPath.isBlank()) {
                        "Tracked crop keyframes and refinements will be saved to your gallery."
                    } else {
                        exportPath
                    },
                    color = Muted,
                    textAlign = TextAlign.Center
                )
            }
        }
        ControlDock("Export", "Render the tracked crop and save the final MP4.") {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (exporting || completed) {
                    LinearProgressIndicator(
                        progress = { if (completed) 1f else exportProgress.coerceIn(0f, 1f) },
                        color = if (completed) Green else Cyan,
                        trackColor = Linen,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SettingRowDark("Progress", "${((if (completed) 1f else exportProgress) * 100).roundToLong()}%")
                }
                SettingRowDark("Destination", "Gallery / Movies")
                SettingRowDark("Format", "MP4")
                SettingRowDark("Ratio", project.aspect.label)
                SettingRowDark("Tracking keys", "${project.keyframes.size}")
                SettingRowDark("Range", "${formatTime(project.trimStartMs)} - ${formatTime(effectiveTrimEndMs(project))}")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Preview", onPreview, Modifier.weight(1f))
                PrimaryButton(
                    if (exporting) "Exporting" else if (!completed) "Export MP4" else "Start New",
                    {
                        if (completed) {
                            onDone()
                        } else {
                            val sourceUri = project.sourceUri
                            if (sourceUri == null) {
                                exportStatus = "No source video"
                            } else {
                                val output = File(context.cacheDir, "motiontrack_${System.currentTimeMillis()}.mp4")
                                exporting = true
                                exportStatus = "Export started"
                                exportProgress = 0f
                                exportPath = "Preparing gallery export..."
                                completed = false
                                exportHandle = Media3DynamicCropExporter().export(
                                    context,
                                    ExportRequest(
                                        inputUri = sourceUri,
                                        outputPath = output.absolutePath,
                                        trimStartMs = project.trimStartMs,
                                        trimEndMs = effectiveTrimEndMs(project),
                                        aspect = project.aspect,
                                        cropKeyframes = project.keyframes,
                                        onCompleted = {
                                            mainHandler.post {
                                                exporting = false
                                                completed = true
                                                exportProgress = 1f
                                                exportStatus = "Export complete"
                                                exportPath = it
                                                exportHandle = null
                                            }
                                        },
                                        onError = {
                                            mainHandler.post {
                                                exporting = false
                                                completed = false
                                                exportStatus = "Export failed"
                                                exportPath = it.message ?: output.absolutePath
                                                exportHandle = null
                                            }
                                        }
                                    )
                                )
                            }
                        }
                    },
                    Modifier.weight(1f),
                    enabled = !exporting
                )
            }
        }
    }
}

@Composable
private fun VideoStage(
    project: MotionProject,
    scrubPosition: Float,
    autoPlay: Boolean,
    modifier: Modifier = Modifier,
    showTrim: Boolean = false,
    showCrop: Boolean = false,
    showTarget: Boolean = false,
    showBodyLandmarks: Boolean = false,
    showPoseLandmarks: Boolean = false,
    tall: Boolean = false,
    fixedHeight: Dp? = null,
    fillContainer: Boolean = false,
    loopStartMs: Long? = null,
    loopEndMs: Long? = null,
    onPositionUpdate: (Long) -> Unit = {},
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT
) {
    val sourceUri = project.sourceUri
    val playbackPositionMs = playbackPositionMs(project, scrubPosition)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                when {
                    fillContainer -> Modifier.fillMaxSize()
                    fixedHeight != null -> Modifier.height(fixedHeight)
                    else -> Modifier.aspectRatio(if (tall) sourceAspectRatio(project) else 1.55f)
                }
            )
            .clip(RoundedCornerShape(12.dp))
            .background(Graphite)
            .border(1.dp, Ink.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .padding(8.dp)
    ) {
        if (sourceUri != null) {
            RealVideoSurface(
                uri = sourceUri,
                positionMs = playbackPositionMs,
                autoPlay = autoPlay,
                loopStartMs = loopStartMs,
                loopEndMs = loopEndMs,
                onPositionUpdate = onPositionUpdate,
                resizeMode = resizeMode,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (sourceUri == null) {
                for (i in 0..8) {
                    drawLine(PureWhite.copy(alpha = 0.08f), Offset(w * i / 8f, 0f), Offset(w * i / 8f, h), 1f)
                }
                for (i in 0..6) {
                    drawLine(PureWhite.copy(alpha = 0.08f), Offset(0f, h * i / 6f), Offset(w, h * i / 6f), 1f)
                }
                drawCircle(PureWhite.copy(alpha = 0.28f), radius = h * 0.14f, center = Offset(w * (0.31f + scrubPosition * 0.2f), h * 0.38f))
                drawRoundRect(
                    color = Linen.copy(alpha = 0.70f),
                    topLeft = Offset(w * 0.62f, h * 0.43f),
                    size = Size(w * 0.17f, h * 0.12f),
                    cornerRadius = CornerRadius(16f, 16f)
                )
                drawRoundRect(
                    color = Ink.copy(alpha = 0.26f),
                    topLeft = Offset(w * 0.6f, h * 0.15f),
                    size = Size(w * 0.22f, h * 0.48f),
                    cornerRadius = CornerRadius(18f, 18f)
                )
            } else {
                drawRoundRect(
                    color = Ink.copy(alpha = 0.08f),
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(20f, 20f)
                )
            }
            if (showTrim) {
                drawLine(Gold, Offset(w * 0.18f, h * 0.86f), Offset(w * 0.86f, h * 0.86f), 9f, StrokeCap.Round)
                drawLine(Coral, Offset(w * scrubPosition, h * 0.78f), Offset(w * scrubPosition, h * 0.94f), 4f, StrokeCap.Round)
            }
            if (showCrop) {
                val videoRect = videoContentRect(project, size)
                val activeCrop = interpolatedCropKeyframe(project, playbackPositionMs)
                val crop = cropRectFor(
                    project.copy(
                        cropCenterX = activeCrop.centerX,
                        cropCenterY = activeCrop.centerY,
                        cropScale = activeCrop.scale
                    ),
                    videoRect.size
                )
                val cropTopLeft = Offset(videoRect.left + crop.left, videoRect.top + crop.top)
                drawRoundRect(Ink.copy(alpha = 0.16f), topLeft = cropTopLeft, size = crop.size, cornerRadius = CornerRadius(18f, 18f))
                drawRoundRect(Cyan, topLeft = cropTopLeft, size = crop.size, cornerRadius = CornerRadius(18f, 18f), style = Stroke(width = 4.5f))
            }
            if (showTarget) {
                project.targetBox?.let { target ->
                    val videoRect = videoContentRect(project, size)
                    drawRoundRect(
                        Coral,
                        topLeft = Offset(videoRect.left + videoRect.width * target.x, videoRect.top + videoRect.height * target.y),
                        size = Size(videoRect.width * target.width, videoRect.height * target.height),
                        cornerRadius = CornerRadius(14f, 14f),
                        style = Stroke(width = 4f)
                    )
                }
            }
            if (showBodyLandmarks && project.bodyLandmarks.isNotEmpty()) {
                val videoRect = videoContentRect(project, size)
                project.bodyLandmarks.forEach { landmark ->
                    val center = Offset(
                        videoRect.left + videoRect.width * landmark.x,
                        videoRect.top + videoRect.height * landmark.y
                    )
                    drawCircle(PureWhite.copy(alpha = 0.90f), radius = 12f, center = center)
                    drawCircle(bodyLandmarkColor(landmark.kind), radius = 8f, center = center)
                }
            }
            if (showPoseLandmarks && project.poseDebugFrames.isNotEmpty()) {
                val videoRect = videoContentRect(project, size)
                val frame = project.poseDebugFrames.minByOrNull { kotlin.math.abs(it.timeMs - playbackPositionMs) }
                frame?.landmarks?.forEachIndexed { index, landmark ->
                    val visibility = landmark.visibility.coerceIn(0f, 1f)
                    if (visibility >= 0.12f) {
                        val center = Offset(
                            videoRect.left + videoRect.width * landmark.x,
                            videoRect.top + videoRect.height * landmark.y
                        )
                        drawCircle(
                            color = if (visibility >= 0.45f) Color(0xFF37D67A).copy(alpha = 0.86f) else Color(0xFFFF6B5F).copy(alpha = 0.56f),
                            radius = if (index == 0) 7f else if (visibility >= 0.45f) 5f else 3.5f,
                            center = center
                        )
                    }
                }
            }
            if (autoPlay) {
                drawLine(Gold, Offset(w * 0.23f, h * 0.66f), Offset(w * 0.76f, h * 0.52f), 6f, StrokeCap.Round)
                drawCircle(Cyan, 9f, Offset(w * 0.45f, h * 0.6f))
                drawCircle(Coral, 9f, Offset(w * 0.62f, h * 0.55f))
            }
        }
        VideoStatusBadge(
            text = if (autoPlay) "Auto-playing preview" else "Paused ${formatTime(playbackPositionMs)}",
            modifier = Modifier.align(Alignment.BottomStart)
        )
    }
}

@Composable
private fun OutputPreviewStage(
    project: MotionProject,
    scrubPosition: Float,
    modifier: Modifier = Modifier,
    seekToken: Long = 0L,
    showMotionGraph: Boolean = false,
    showPoseLandmarks: Boolean = false,
    onPlaybackPosition: (Long) -> Unit = {}
) {
    val sourceUri = project.sourceUri
    val previewStartMs = playbackPositionMs(project, scrubPosition)
    val trimStart = project.trimStartMs
    val trimEnd = effectiveTrimEndMs(project)
    val outputAspect = project.aspect.width.toFloat() / project.aspect.height.toFloat()
    var previewClockMs by remember(sourceUri, previewStartMs, project.keyframes) { mutableLongStateOf(previewStartMs) }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(sourceUri, previewStartMs, trimStart, trimEnd) {
        previewClockMs = previewStartMs
    }

    val crop = interpolatedCropKeyframe(project, previewClockMs)
    val previewScale = crop.scale.coerceIn(0.42f, 0.94f).let { 1f + (0.94f - it) * 1.15f }
    val maxTranslateX = stageSize.width * (previewScale - 1f) / 2f
    val maxTranslateY = stageSize.height * (previewScale - 1f) / 2f
    val translateX = ((0.5f - crop.centerX.coerceIn(0f, 1f)) * stageSize.width * previewScale)
        .coerceIn(-maxTranslateX, maxTranslateX)
    val translateY = ((0.5f - crop.centerY.coerceIn(0f, 1f)) * stageSize.height * previewScale)
        .coerceIn(-maxTranslateY, maxTranslateY)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        val outputModifier = if (maxWidth / outputAspect <= maxHeight) {
            Modifier.fillMaxWidth().aspectRatio(outputAspect)
        } else {
            Modifier.fillMaxHeight().aspectRatio(outputAspect)
        }
        Box(
            modifier = outputModifier
                .onSizeChanged { stageSize = it }
                .clip(RoundedCornerShape(12.dp))
                .background(Graphite)
                .border(2.dp, Cyan.copy(alpha = 0.62f), RoundedCornerShape(12.dp))
        ) {
            if (sourceUri != null) {
                RealVideoSurface(
                    uri = sourceUri,
                    positionMs = previewStartMs,
                    autoPlay = true,
                    seekToken = seekToken,
                    loopStartMs = trimStart,
                    loopEndMs = trimEnd,
                    onPositionUpdate = {
                        val bounded = it.coerceIn(trimStart, trimEnd)
                        previewClockMs = bounded
                        onPlaybackPosition(bounded)
                    },
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = previewScale
                            scaleY = previewScale
                            translationX = translateX
                            translationY = translateY
                        }
                )
            } else {
                Canvas(Modifier.fillMaxSize()) {
                    drawRoundRect(
                        brush = Brush.linearGradient(listOf(Graphite, Powder, PureWhite)),
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = CornerRadius(20f, 20f)
                    )
                }
            }
            VideoStatusBadge(
                text = "Tracking ${project.aspect.label} · ${formatTime(previewClockMs)}",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(14.dp)
            )
            if (showMotionGraph) {
                CropMotionGraphOverlay(
                    project = project,
                    currentTimeMs = previewClockMs,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp)
                        .fillMaxWidth()
                        .height(112.dp)
                )
            }
            if (showPoseLandmarks) {
                PoseLandmarkOverlay(
                    project = project,
                    currentTimeMs = previewClockMs,
                    previewScale = previewScale,
                    translation = Offset(translateX, translateY),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun PoseLandmarkOverlay(
    project: MotionProject,
    currentTimeMs: Long,
    previewScale: Float,
    translation: Offset,
    modifier: Modifier = Modifier
) {
    val frame = project.poseDebugFrames.minByOrNull { kotlin.math.abs(it.timeMs - currentTimeMs) } ?: return
    Canvas(modifier) {
        val videoRect = videoContentRect(project, size)
        val stageCenter = Offset(size.width / 2f, size.height / 2f)
        frame.landmarks.forEachIndexed { index, landmark ->
            val visibility = landmark.visibility.coerceIn(0f, 1f)
            if (visibility < 0.12f) return@forEachIndexed
            val base = Offset(
                x = videoRect.left + videoRect.width * landmark.x,
                y = videoRect.top + videoRect.height * landmark.y
            )
            val center = stageCenter + (base - stageCenter) * previewScale + translation
            if (center.x < -20f || center.x > size.width + 20f || center.y < -20f || center.y > size.height + 20f) {
                return@forEachIndexed
            }
            drawCircle(
                color = if (visibility >= 0.45f) Color(0xFF37D67A).copy(alpha = 0.86f) else Color(0xFFFF6B5F).copy(alpha = 0.52f),
                radius = if (index == 0) 7f else if (visibility >= 0.45f) 5f else 3.5f,
                center = center
            )
        }
    }
}

@Composable
private fun CropMotionGraphOverlay(
    project: MotionProject,
    currentTimeMs: Long,
    modifier: Modifier = Modifier
) {
    val keyframes = project.keyframes.sortedBy { it.timeMs }
    if (keyframes.size < 2) return

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(PureWhite.copy(alpha = 0.84f))
            .border(1.dp, Ink.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val start = project.trimStartMs
            val end = effectiveTrimEndMs(project)
            val duration = (end - start).coerceAtLeast(1L).toFloat()
            val graphTop = 10f
            val graphBottom = size.height - 16f
            val graphHeight = (graphBottom - graphTop).coerceAtLeast(1f)

            repeat(4) { index ->
                val y = graphTop + graphHeight * index / 3f
                drawLine(
                    color = Ink.copy(alpha = 0.16f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.5f
                )
            }

            fun pointFor(keyframe: CropKeyframe, value: Float): Offset {
                val x = ((keyframe.timeMs - start).toFloat() / duration).coerceIn(0f, 1f) * size.width
                val y = graphBottom - value.coerceIn(0f, 1f) * graphHeight
                return Offset(x, y)
            }

            keyframes.zipWithNext().forEach { (previous, next) ->
                drawLine(
                    color = Color(0xFF7D4F42).copy(alpha = 0.86f),
                    start = pointFor(previous, previous.centerX),
                    end = pointFor(next, next.centerX),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFF6D6875).copy(alpha = 0.86f),
                    start = pointFor(previous, previous.centerY),
                    end = pointFor(next, next.centerY),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round
                )
            }

            val playheadX = ((currentTimeMs - start).toFloat() / duration).coerceIn(0f, 1f) * size.width
            drawLine(
                color = Coral,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, size.height),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )
        }
        Row(
            modifier = Modifier.align(Alignment.BottomStart),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GraphLegend("X", Color(0xFF7D4F42))
            GraphLegend("Y", Color(0xFF6D6875))
        }
    }
}

@Composable
private fun GraphLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(color)
        )
        Text(label, color = Ink, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun RealVideoSurface(
    uri: Uri,
    positionMs: Long,
    autoPlay: Boolean,
    seekToken: Long = 0L,
    loopStartMs: Long? = null,
    loopEndMs: Long? = null,
    onPositionUpdate: (Long) -> Unit = {},
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
    }

    LaunchedEffect(player, positionMs, autoPlay) {
        if (!autoPlay) {
            player.seekTo(positionMs.coerceAtLeast(0))
            player.playWhenReady = false
            player.pause()
            onPositionUpdate(player.currentPosition.coerceAtLeast(0))
        }
    }

    LaunchedEffect(player, seekToken) {
        if (autoPlay && seekToken > 0L) {
            player.seekTo(positionMs.coerceAtLeast(0))
            onPositionUpdate(positionMs.coerceAtLeast(0))
        }
    }

    LaunchedEffect(player, autoPlay, loopStartMs, loopEndMs) {
        val loopStart = loopStartMs ?: positionMs
        val loopEnd = loopEndMs?.takeIf { it > loopStart }
        player.playWhenReady = autoPlay
        if (autoPlay) {
            player.seekTo(positionMs.coerceAtLeast(0))
            player.play()
        } else {
            player.pause()
        }
        onPositionUpdate(player.currentPosition.coerceAtLeast(0))
        while (autoPlay) {
            val current = player.currentPosition.coerceAtLeast(0)
            if (loopEnd != null && current >= loopEnd) {
                player.seekTo(loopStart)
                onPositionUpdate(loopStart)
            } else if (current < loopStart) {
                player.seekTo(loopStart)
                onPositionUpdate(loopStart)
            } else {
                onPositionUpdate(current)
            }
            delay(60L)
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            PlayerView(it).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                useController = false
                this.resizeMode = resizeMode
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                this.player = player
            }
        },
        update = { it.player = player }
    )
}

private fun cropRectFor(project: MotionProject, size: Size): Rect {
    val stageAspect = size.width / size.height
    val targetAspect = project.aspect.width.toFloat() / project.aspect.height.toFloat()
    val scale = project.cropScale.coerceIn(0.35f, 0.98f)
    val cropWidth: Float
    val cropHeight: Float
    if (targetAspect > stageAspect) {
        cropWidth = size.width * scale
        cropHeight = cropWidth / targetAspect
    } else {
        cropHeight = size.height * scale
        cropWidth = cropHeight * targetAspect
    }
    val centerX = size.width * project.cropCenterX.coerceIn(0f, 1f)
    val centerY = size.height * project.cropCenterY.coerceIn(0f, 1f)
    val left = (centerX - cropWidth / 2f).coerceIn(0f, (size.width - cropWidth).coerceAtLeast(0f))
    val top = (centerY - cropHeight / 2f).coerceIn(0f, (size.height - cropHeight).coerceAtLeast(0f))
    return Rect(Offset(left, top), Size(cropWidth, cropHeight))
}

private fun videoContentRect(project: MotionProject, size: Size): Rect {
    val containerAspect = (size.width / size.height.coerceAtLeast(1f)).coerceAtLeast(0.001f)
    val videoAspect = sourceAspectRatio(project)
    return if (videoAspect > containerAspect) {
        val contentWidth = size.width
        val contentHeight = contentWidth / videoAspect
        val top = (size.height - contentHeight) / 2f
        Rect(Offset(0f, top), Size(contentWidth, contentHeight))
    } else {
        val contentHeight = size.height
        val contentWidth = contentHeight * videoAspect
        val left = (size.width - contentWidth) / 2f
        Rect(Offset(left, 0f), Size(contentWidth, contentHeight))
    }
}

private data class VideoInfo(
    val durationMs: Long,
    val width: Int,
    val height: Int
)

private fun readVideoInfo(context: Context, uri: Uri): VideoInfo {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()
            ?.coerceAtLeast(1_000L)
            ?: 18_000L
        val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val displayWidth = if (rotation == 90 || rotation == 270) rawHeight else rawWidth
        val displayHeight = if (rotation == 90 || rotation == 270) rawWidth else rawHeight
        VideoInfo(durationMs, displayWidth, displayHeight)
    } catch (_: RuntimeException) {
        VideoInfo(18_000L, 9, 16)
    } finally {
        retriever.release()
    }
}

private suspend fun runTrackingAnalysis(context: Context, project: MotionProject) =
    withContext(Dispatchers.Default) {
        val mediaPipeResult = MediaPipePoseTrackingAnalyzer().analyze(context, project)
        if (mediaPipeResult.cropKeyframes.size >= 4) {
            return@withContext mediaPipeResult
        }

        val poseResult = PoseTrackingAnalyzer().analyze(context, project)
        if (poseResult.cropKeyframes.size >= 4) {
            poseResult.copy(warnings = mediaPipeResult.warnings + poseResult.warnings)
        } else {
            val fallback = TemplateTrackingAnalyzer().analyze(context, project)
            if (fallback.cropKeyframes.size > poseResult.cropKeyframes.size) {
                fallback.copy(warnings = mediaPipeResult.warnings + listOf("Pose tracker was sparse; used motion/template fallback.") + fallback.warnings)
            } else {
                poseResult.copy(warnings = mediaPipeResult.warnings + poseResult.warnings)
            }
        }
    }

private fun loadVideoThumbnails(
    context: Context,
    uri: Uri,
    durationMs: Long,
    count: Int,
    startMs: Long = 0L,
    endMs: Long = durationMs
): List<Bitmap> {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val safeDuration = durationMs.coerceAtLeast(1L)
        val safeStart = startMs.coerceIn(0L, safeDuration)
        val safeEnd = endMs.coerceIn(safeStart, safeDuration)
        val span = (safeEnd - safeStart).coerceAtLeast(1L)
        List(count.coerceAtLeast(1)) { index ->
            val timeMs = if (count <= 1) {
                safeStart
            } else {
                safeStart + span * index / (count - 1)
            }
            retriever.getFrameAtTime(timeMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?.scaledThumbnail()
        }.filterNotNull()
    } catch (_: RuntimeException) {
        emptyList()
    } finally {
        retriever.release()
    }
}

private fun Bitmap.scaledThumbnail(maxLongSide: Int = 240): Bitmap {
    val longSide = kotlin.math.max(width, height)
    if (longSide <= maxLongSide) return this
    val ratio = maxLongSide.toFloat() / longSide.toFloat()
    val nextWidth = (width * ratio).roundToLong().toInt().coerceAtLeast(1)
    val nextHeight = (height * ratio).roundToLong().toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(this, nextWidth, nextHeight, true)
}

private fun sourceAspectRatio(project: MotionProject): Float {
    val width = project.sourceWidth.takeIf { it > 0 } ?: project.aspect.width
    val height = project.sourceHeight.takeIf { it > 0 } ?: project.aspect.height
    return (width.toFloat() / height.toFloat()).coerceIn(0.35f, 2.4f)
}

private fun playbackPositionMs(project: MotionProject, scrubPosition: Float): Long {
    val startMs = project.trimStartMs
    val endMs = effectiveTrimEndMs(project)
    val boundedScrub = scrubPosition.coerceIn(0f, 1f)
    return startMs + ((endMs - startMs).coerceAtLeast(0) * boundedScrub).roundToLong()
}

private fun effectiveTrimEndMs(project: MotionProject): Long {
    return when {
        project.trimEndMs > project.trimStartMs -> project.trimEndMs
        project.durationMs > project.trimStartMs -> project.durationMs
        else -> 18_000L
    }
}

private fun effectiveDurationMs(project: MotionProject): Long {
    return project.durationMs.coerceAtLeast(effectiveTrimEndMs(project)).coerceAtLeast(1_000L)
}

private fun playbackAbsoluteFraction(project: MotionProject, scrubPosition: Float): Float {
    val durationMs = effectiveDurationMs(project)
    return (playbackPositionMs(project, scrubPosition).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

private fun interpolatedCropKeyframe(project: MotionProject, timeMs: Long): CropKeyframe {
    val keyframes = project.keyframes.sortedBy { it.timeMs }
    if (keyframes.isEmpty()) {
        return CropKeyframe(timeMs, project.cropCenterX, project.cropCenterY, project.cropScale)
    }
    val first = keyframes.first()
    val last = keyframes.last()
    if (timeMs <= first.timeMs) return first
    if (timeMs >= last.timeMs) return last
    val nextIndex = keyframes.indexOfFirst { it.timeMs >= timeMs }.coerceAtLeast(1)
    val previous = keyframes[nextIndex - 1]
    val next = keyframes[nextIndex]
    val span = (next.timeMs - previous.timeMs).coerceAtLeast(1L).toFloat()
    val linearT = ((timeMs - previous.timeMs).toFloat() / span).coerceIn(0f, 1f)
    val t = linearT * linearT * (3f - 2f * linearT)
    return CropKeyframe(
        timeMs = timeMs,
        centerX = previous.centerX + (next.centerX - previous.centerX) * t,
        centerY = previous.centerY + (next.centerY - previous.centerY) * t,
        scale = previous.scale + (next.scale - previous.scale) * t
    )
}

private fun upsertCropKeyframe(
    project: MotionProject,
    timeMs: Long,
    centerX: Float,
    centerY: Float,
    scale: Float
): List<CropKeyframe> {
    val next = CropKeyframe(
        timeMs = timeMs,
        centerX = centerX.coerceIn(0f, 1f),
        centerY = centerY.coerceIn(0f, 1f),
        scale = scale.coerceIn(0.42f, 0.94f)
    )
    val replaceWindowMs = 220L
    val withoutNearby = project.keyframes.filter { kotlin.math.abs(it.timeMs - timeMs) > replaceWindowMs }
    return (withoutNearby + next).sortedBy { it.timeMs }
}

private fun MotionProject.withManualKeyframe(
    timeMs: Long,
    centerX: Float,
    centerY: Float,
    scale: Float
): MotionProject {
    val manualProject = copy(keyframes = manualKeyframes)
    val nextManual = upsertCropKeyframe(
        project = manualProject,
        timeMs = timeMs,
        centerX = centerX,
        centerY = centerY,
        scale = scale
    )
    val nextKeyframes = upsertCropKeyframe(
        project = this,
        timeMs = timeMs,
        centerX = centerX,
        centerY = centerY,
        scale = scale
    )
    return copy(
        keyframes = nextKeyframes,
        manualKeyframes = nextManual,
        analysisMessage = "Manual anchor added. Re-analyze to rebuild tracking around the edit."
    )
}

private fun formatTime(timeMs: Long): String {
    val totalSeconds = (timeMs.coerceAtLeast(0) / 1_000L).toInt()
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

private fun DrawScope.drawTrimHandle(centerX: Float, centerY: Float, color: Color) {
    drawRoundRect(
        color = color,
        topLeft = Offset(centerX - 13f, centerY - 34f),
        size = Size(26f, 68f),
        cornerRadius = CornerRadius(9f, 9f)
    )
    drawLine(PureWhite, Offset(centerX - 4f, centerY - 18f), Offset(centerX - 4f, centerY + 18f), 2.5f, StrokeCap.Round)
    drawLine(PureWhite, Offset(centerX + 4f, centerY - 18f), Offset(centerX + 4f, centerY + 18f), 2.5f, StrokeCap.Round)
}

@Composable
private fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        content = content
    )
}

@Composable
private fun PremiumPanel(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Glass)
            .border(1.dp, Ink.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        content()
    }
}

@Composable
private fun DarkPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    listOf(PureWhite, Porcelain, Linen)
                )
            )
            .border(1.dp, Ink.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        content()
    }
}

@Composable
private fun ControlDock(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    DarkPanel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            content()
        }
    }
}

@Composable
private fun CompactControlDock(content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    listOf(PureWhite, Porcelain, Linen)
                )
            )
            .border(1.dp, Ink.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
private fun ToolDock(content: @Composable ColumnScope.() -> Unit) {
    DarkPanel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = Ink)
        Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Timeline(
    project: MotionProject,
    scrubPosition: Float,
    onScrub: (Float) -> Unit,
    showTrim: Boolean,
    compact: Boolean = false
) {
    val durationMs = effectiveDurationMs(project)
    val endMs = effectiveTrimEndMs(project)
    val panel: @Composable (@Composable () -> Unit) -> Unit = if (compact) {
        { inner -> Box(Modifier.fillMaxWidth()) { inner() } }
    } else {
        { inner -> PremiumPanel { inner() } }
    }
    panel {
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 9.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 44.dp else 64.dp)
            ) {
                ThumbnailStrip(
                    uri = project.sourceUri,
                    durationMs = durationMs,
                    startMs = project.trimStartMs,
                    endMs = endMs,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(10.dp))
                )
                Canvas(Modifier.fillMaxSize()) {
                    val playheadX = size.width * scrubPosition.coerceIn(0f, 1f)
                    drawRoundRect(
                        color = Ink.copy(alpha = if (compact) 0.16f else 0.10f),
                        size = size,
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                    project.keyframes.forEach { keyframe ->
                        val position = if (endMs > project.trimStartMs) {
                            ((keyframe.timeMs - project.trimStartMs).toFloat() / (endMs - project.trimStartMs).toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        drawCircle(
                            color = if (position <= scrubPosition) Cyan else PureWhite.copy(alpha = 0.54f),
                            radius = if (compact) 4f else 6f,
                            center = Offset(size.width * position, size.height - if (compact) 8f else 10f)
                        )
                    }
                    if (showTrim) {
                        drawRoundRect(
                            color = Gold,
                            size = size,
                            cornerRadius = CornerRadius(10f, 10f),
                            style = Stroke(width = 4f)
                        )
                    }
                    drawLine(
                        color = Coral,
                        start = Offset(playheadX, 0f),
                        end = Offset(playheadX, size.height),
                        strokeWidth = if (compact) 4f else 5f,
                        cap = StrokeCap.Round
                    )
                }
                Slider(
                    value = scrubPosition.coerceIn(0f, 1f),
                    onValueChange = onScrub,
                    valueRange = 0f..1f,
                    colors = paletteSliderColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center)
                        .graphicsLayer(alpha = 0f)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val textColor = if (compact) Muted else Muted
                Text(formatTime(project.trimStartMs), color = textColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text(if (showTrim) "Trim range" else "Scrub to inspect", color = textColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text(formatTime(endMs), color = textColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TrimRangeSelector(
    project: MotionProject,
    scrubPosition: Float,
    onScrub: (Float) -> Unit,
    onTrimChange: (Long, Long) -> Unit
) {
    val durationMs = effectiveDurationMs(project)
    val trimStartFraction = (project.trimStartMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val trimEndFraction = (effectiveTrimEndMs(project).toFloat() / durationMs).coerceIn(0f, 1f)
    var activeHandle by remember { mutableStateOf<TrimDragHandle?>(null) }
    val currentProject by rememberUpdatedState(project)
    val currentScrubPosition by rememberUpdatedState(scrubPosition)
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentOnTrimChange by rememberUpdatedState(onTrimChange)

    PremiumPanel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("In", formatTime(project.trimStartMs))
                Metric("Duration", formatTime((effectiveTrimEndMs(project) - project.trimStartMs).coerceAtLeast(0)))
                Metric("Out", formatTime(effectiveTrimEndMs(project)))
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .pointerInput(durationMs) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                val dragProject = currentProject
                                val startX = (dragProject.trimStartMs.toFloat() / durationMs).coerceIn(0f, 1f) * width
                                val endX = (effectiveTrimEndMs(dragProject).toFloat() / durationMs).coerceIn(0f, 1f) * width
                                val playheadX = playbackAbsoluteFraction(dragProject, currentScrubPosition) * width
                                activeHandle = listOf(
                                    TrimDragHandle.Start to kotlin.math.abs(offset.x - startX),
                                    TrimDragHandle.End to kotlin.math.abs(offset.x - endX),
                                    TrimDragHandle.Playhead to kotlin.math.abs(offset.x - playheadX)
                                ).minBy { it.second }.first
                            },
                            onDragEnd = { activeHandle = null },
                            onDragCancel = { activeHandle = null },
                            onDrag = { change, _ ->
                                change.consume()
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                val fraction = (change.position.x / width).coerceIn(0f, 1f)
                                val minTrimMs = 500L.coerceAtMost(durationMs)
                                val dragProject = currentProject
                                when (activeHandle) {
                                    TrimDragHandle.Start -> {
                                        val proposedStart = (durationMs * fraction).roundToLong()
                                        val maxStart = (effectiveTrimEndMs(dragProject) - minTrimMs).coerceAtLeast(0)
                                        val nextStart = proposedStart.coerceIn(0, maxStart)
                                        currentOnTrimChange(nextStart, effectiveTrimEndMs(dragProject))
                                        currentOnScrub(0f)
                                    }
                                    TrimDragHandle.End -> {
                                        val proposedEnd = (durationMs * fraction).roundToLong()
                                        val minEnd = (dragProject.trimStartMs + minTrimMs).coerceAtMost(durationMs)
                                        val nextEnd = proposedEnd.coerceIn(minEnd, durationMs)
                                        currentOnTrimChange(dragProject.trimStartMs, nextEnd)
                                        currentOnScrub(1f)
                                    }
                                    TrimDragHandle.Playhead, null -> {
                                        val start = dragProject.trimStartMs
                                        val end = effectiveTrimEndMs(dragProject)
                                        val absoluteMs = (durationMs * fraction).roundToLong().coerceIn(start, end)
                                        val nextScrub = if (end > start) {
                                            ((absoluteMs - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                        currentOnScrub(nextScrub)
                                    }
                                }
                            }
                        )
                    }
            ) {
                ThumbnailStrip(
                    uri = project.sourceUri,
                    durationMs = durationMs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(10.dp))
                )
                Canvas(Modifier.fillMaxSize()) {
                    val width = size.width
                    val height = size.height
                    val stripTop = height * 0.18f
                    val stripHeight = height * 0.54f

                    val startX = trimStartFraction * width
                    val endX = trimEndFraction * width
                    val playheadX = playbackAbsoluteFraction(project, scrubPosition) * width

                    drawRoundRect(
                        color = Ink.copy(alpha = 0.34f),
                        topLeft = Offset(0f, stripTop),
                        size = Size(startX, stripHeight),
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                    drawRoundRect(
                        color = Ink.copy(alpha = 0.34f),
                        topLeft = Offset(endX, stripTop),
                        size = Size((width - endX).coerceAtLeast(0f), stripHeight),
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                    drawRoundRect(
                        color = Gold,
                        topLeft = Offset(startX, stripTop - 5f),
                        size = Size((endX - startX).coerceAtLeast(0f), stripHeight + 10f),
                        cornerRadius = CornerRadius(12f, 12f),
                        style = Stroke(width = 5f)
                    )
                    drawLine(Coral, Offset(playheadX, 0f), Offset(playheadX, height), 4f, StrokeCap.Round)
                    drawTrimHandle(startX, stripTop + stripHeight / 2f, Gold)
                    drawTrimHandle(endX, stripTop + stripHeight / 2f, Gold)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(0), color = Muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text(formatTime(durationMs), color = Muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun NavigationRow(onBack: () -> Unit, nextLabel: String, onNext: () -> Unit, enabled: Boolean = true) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SecondaryButton("Back", onBack, Modifier.weight(1f))
        PrimaryButton(nextLabel, onNext, Modifier.weight(1f), enabled)
    }
}

@Composable
private fun PlaybackControls(
    playing: Boolean,
    positionLabel: String,
    durationLabel: String,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(if (playing) Coral else Cyan)
                .clickable { onToggle() },
            contentAlignment = Alignment.Center
        ) {
            Text(if (playing) "II" else "▶", color = Ink, fontWeight = FontWeight.Black)
        }
        Column(Modifier.weight(1f)) {
            Text(positionLabel, color = Ink, fontWeight = FontWeight.Black)
            Text("of $durationLabel", color = Muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
        StatusPill(if (playing) "Playing" else "Paused", if (playing) Cyan else PureWhite)
    }
}

@Composable
private fun ThumbnailStrip(
    uri: Uri?,
    durationMs: Long,
    modifier: Modifier = Modifier,
    startMs: Long = 0L,
    endMs: Long = durationMs
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var thumbnails by remember(uri, durationMs, startMs, endMs) { mutableStateOf<List<Bitmap>>(emptyList()) }

    LaunchedEffect(uri, durationMs, startMs, endMs) {
        thumbnails = if (uri == null) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                loadVideoThumbnails(context, uri, durationMs, count = 8, startMs = startMs, endMs = endMs)
            }
        }
    }

    Row(modifier = modifier.background(Graphite), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (thumbnails.isEmpty()) {
            repeat(8) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .background(Brush.linearGradient(listOf(Graphite, Powder, PureWhite)))
                )
            }
        } else {
            thumbnails.forEach { bitmap ->
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                )
            }
        }
    }
}

@Composable
private fun AspectSelector(
    current: CropAspect,
    onAspectChange: (CropAspect) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        CropAspect.entries.forEach { aspect ->
            val selected = current == aspect
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) Ink.copy(alpha = 0.96f) else PureWhite.copy(alpha = 0.74f))
                    .border(
                        1.dp,
                        if (selected) Ink else Line.copy(alpha = 0.24f),
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { onAspectChange(aspect) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    aspect.label,
                    color = if (selected) PureWhite else Ink,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = PureWhite, disabledContainerColor = Linen, disabledContentColor = Muted),
        modifier = modifier.height(48.dp)
    ) {
        Text(label, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SecondaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.height(48.dp)
    ) {
        Text(label, fontWeight = FontWeight.Black, color = if (enabled) Ink else Muted)
    }
}

@Composable
private fun HomeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(PureWhite.copy(alpha = 0.88f))
            .border(1.dp, Ink.copy(alpha = 0.30f), RoundedCornerShape(99.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("Home", color = Ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun paletteSliderColors() = SliderDefaults.colors(
    thumbColor = Ink,
    activeTrackColor = Ink,
    inactiveTrackColor = Linen,
    activeTickColor = PureWhite,
    inactiveTickColor = Muted.copy(alpha = 0.34f)
)

@Composable
private fun StatusPill(text: String, color: Color = Cyan) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(99.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(text, color = if (color == PureWhite) Ink else color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun StatusBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (color == PureWhite) PureWhite.copy(alpha = 0.88f) else color.copy(alpha = 0.92f))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(text, color = Ink, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun VideoStatusBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(Color(0x99000000))
            .border(1.dp, PureWhite.copy(alpha = 0.34f), RoundedCornerShape(99.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(text, color = PureWhite, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun KeyframeStrip(project: MotionProject, scrubPosition: Float, compact: Boolean = false) {
    val keyframes = project.keyframes
    val trimStart = project.trimStartMs
    val trimEnd = effectiveTrimEndMs(project)
    val strip: @Composable () -> Unit = {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 34.dp else 68.dp)
        ) {
            val y = size.height / 2f
            drawLine(if (compact) Linen else Line.copy(alpha = 0.46f), Offset(0f, y), Offset(size.width, y), 4f, StrokeCap.Round)
            keyframes.forEach { keyframe ->
                val position = if (trimEnd > trimStart) {
                    ((keyframe.timeMs - trimStart).toFloat() / (trimEnd - trimStart).toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                drawCircle(if (position < scrubPosition) Cyan else Linen, if (compact) 5f else 9f, Offset(size.width * position, y))
            }
            drawCircle(Coral, if (compact) 8f else 12f, Offset(size.width * scrubPosition, y))
        }
    }
    if (compact) {
        strip()
    } else {
        PremiumPanel { strip() }
    }
}

@Composable
private fun BoulderingRouteProgress(progress: Float, failed: Boolean, loopStep: Long? = null) {
    val boundedProgress = progress.coerceIn(0f, 1f)
    val holdImages = listOf(
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_1),
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_2),
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_3),
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_4),
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_5),
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_6),
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_7),
        ImageBitmap.imageResource(id = R.drawable.analyze_hold_8)
    )
    val revealedSteps = if (failed) {
        1
    } else if (loopStep != null) {
        (loopStep % (holdImages.size + 1)).toInt()
    } else {
        when {
            boundedProgress < 0.10f -> 1
            boundedProgress < 0.20f -> 2
            boundedProgress < 0.30f -> 3
            boundedProgress < 0.42f -> 4
            boundedProgress < 0.55f -> 5
            boundedProgress < 0.68f -> 6
            boundedProgress < 0.80f -> 7
            else -> 8
        }
    }
    val placements = listOf(
        HoldPlacement(0.30f, 0.87f, 0.30f),
        HoldPlacement(0.42f, 0.72f, 0.32f),
        HoldPlacement(0.43f, 0.62f, 0.26f),
        HoldPlacement(0.58f, 0.52f, 0.32f),
        HoldPlacement(0.49f, 0.42f, 0.24f),
        HoldPlacement(0.64f, 0.30f, 0.26f),
        HoldPlacement(0.68f, 0.20f, 0.28f),
        HoldPlacement(0.76f, 0.08f, 0.30f)
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(390.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Porcelain)
            .border(1.dp, Ink.copy(alpha = 0.22f), RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.BottomCenter
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            holdImages.take(revealedSteps).forEachIndexed { index, holdImage ->
                val placement = placements[index]
                val dstWidth = size.width * placement.width
                val dstHeight = dstWidth * holdImage.height.toFloat() / holdImage.width.toFloat()
                val dstLeft = size.width * placement.centerX - dstWidth / 2f
                val dstTop = size.height * placement.centerY - dstHeight / 2f
                drawImage(
                    image = holdImage,
                    srcOffset = IntOffset(0, 0),
                    srcSize = IntSize(holdImage.width, holdImage.height),
                    dstOffset = IntOffset(dstLeft.roundToLong().toInt(), dstTop.roundToLong().toInt()),
                    dstSize = IntSize(
                        dstWidth.roundToLong().toInt().coerceAtLeast(1),
                        dstHeight.roundToLong().toInt().coerceAtLeast(1)
                    )
                )
            }
        }
    }
}

private data class HoldPlacement(
    val centerX: Float,
    val centerY: Float,
    val width: Float
)

private const val ANALYZE_ROUTE_HOLD_CYCLE_STEPS = 9L

private val climbingAnalyzeTips = listOf(
    "암벽화의 앞코 끝부분에 체중을 정확히 실어야 손의 피로를 줄일 수 있습니다.",
    "팔을 굽혀 버티면 금방 지치므로, 가급적 팔을 길게 펴서 골격으로 매달리세요.",
    "벽에 붙기 전 손동작과 발동작을 끝까지 그려보는 인스펙션은 완등률을 높입니다.",
    "양발과 양손 중 최소 세 곳이 벽에 지지되는 삼지점을 유지하면 균형이 잡힙니다.",
    "크림프 그립은 손가락 부상의 큰 원인이므로 필요한 순간에만 짧게 사용하세요.",
    "손가락을 자연스럽게 펴서 홀드를 감싸 쥐는 오픈 그립은 인대를 보호합니다.",
    "다음 홀드로 손을 뻗기 전, 골반과 무게 중심이 어디에 있는지 먼저 확인하세요.",
    "발을 홀드에 올릴 때는 끝까지 눈으로 보며 소리 나지 않게 부드럽게 딛으세요.",
    "몸이 벽에서 떨어진다면 발끝을 딛는 순간 코어 힘이 풀렸을 가능성이 큽니다.",
    "진행 방향 반대쪽 다리를 길게 뻗는 플래깅은 몸이 회전하는 것을 막아줍니다.",
    "무릎을 안쪽으로 꺾어 몸을 벽에 붙이는 드롭니는 리치를 늘려줍니다.",
    "오버행에서는 발끝으로 홀드를 당겨오는 토 훅 힘이 중요합니다.",
    "손가락 힘이 모자랄 때는 손목 각도를 살짝 비틀어 마찰력을 높여보세요.",
    "슬로퍼 홀드는 누르기보다 몸의 중심을 낮춰 아래로 매달릴 때 마찰이 생깁니다.",
    "핀치 홀드는 엄지손가락으로 옆면을 강하게 압착해야 악력을 아낄 수 있습니다.",
    "휴식할 수 있는 홀드에서는 한 손씩 번갈아 아래로 털어 전완을 풀어주세요.",
    "낮은 곳에서 좌우로 이동하는 트래버스 연습은 지구력 향상에 좋습니다.",
    "리치가 닿지 않을 때는 손을 더 뻗기보다 디딘 발을 한 칸 더 올려보세요.",
    "힐훅은 뒤꿈치만 얹지 말고 허벅지 뒤 근육으로 몸쪽으로 당겨야 합니다.",
    "볼륨 홀드는 암벽화 바닥면 전체로 넓게 압착하듯 딛는 것이 안정적입니다.",
    "다이노는 손으로 당기는 힘보다 발판을 강하게 차내는 추진력이 핵심입니다.",
    "몸이 잠깐 멈추는 데드포인트 타이밍에 홀드를 잡으면 더 안전합니다.",
    "다이나믹한 동작에서는 시선을 끝까지 목표 홀드에 고정하세요.",
    "코디네이션 무브는 첫 발의 리듬과 몸의 탄력을 이용해 멈추지 않고 이어가야 합니다.",
    "런앤점프에서는 매트에 발이 닿는 순간의 탄성을 위쪽 추진력으로 전환하세요.",
    "실패한 무브는 힘으로 밀어붙이기보다 영상으로 골반 궤적을 확인해 보세요.",
    "다른 사람의 완등 무브가 항상 정답은 아니니 내 체형에 맞게 바꿔보세요.",
    "스타트에서 떨어져도 실망하지 마세요. 무게 중심을 배우는 과정입니다.",
    "고난도 루트일수록 동작 사이에 깊게 내쉬는 호흡이 완등을 좌우합니다.",
    "온사이트를 노린다면 손 홀드뿐 아니라 발 홀드 위치도 함께 외워야 합니다.",
    "몸이 지쳤을 때는 억지로 매달리지 말고 루트의 흐름을 다시 읽어보세요.",
    "크럭스를 넘었다면 흥분하지 말고 다음 홀드까지 차분함을 유지하세요.",
    "완등 홀드 직전이 가장 놓치기 쉬우니 마지막까지 발끝 힘을 유지하세요.",
    "손가락 마디에 갑작스러운 통증이 오면 즉시 등반을 멈추세요.",
    "추락할 때는 손으로 매트를 짚지 말고 몸을 둥글게 말며 구르세요.",
    "손가락 인대와 힘줄은 회복이 느리므로 무리한 크림프 트레이닝은 피하세요.",
    "등반 전 회전근개 웜업은 어깨 부상을 줄이는 데 큰 도움이 됩니다.",
    "액상 초크는 미세먼지를 줄이고 호흡기를 보호하는 데 도움이 됩니다.",
    "턱걸이할 때는 어깨가 귀에 붙지 않도록 숄더 패킹을 유지하세요.",
    "푸시업 같은 길항근 운동은 어깨 불균형을 막아줍니다.",
    "행보드는 완전히 웜업한 뒤 반동 없이 실행해야 합니다.",
    "암벽화를 너무 작게 신으면 족저근막염이나 무지외반증을 유발할 수 있습니다.",
    "인대와 관절은 휴식 중 성장하므로 강도 높은 등반 뒤에는 쉬는 날이 필요합니다.",
    "코어 운동은 벽에서 발이 터지는 것을 막아주는 필수 훈련입니다.",
    "굳은살이 너무 두꺼우면 통째로 뜯어질 수 있으니 평소에 정리하세요.",
    "등반 직후 가벼운 유산소와 스트레칭은 젖산 배출에 도움이 됩니다.",
    "홀드를 잡은 방향과 체중이 걸리는 방향이 반대가 되어야 안정적인 제동력이 생깁니다.",
    "상체를 벽에 바짝 붙이면 손가락 힘이 빠졌을 때도 무게 중심을 보완할 수 있습니다.",
    "강하게 움켜쥐기보다 손바닥의 마찰 면적을 넓히는 것이 악력을 아끼는 비결입니다.",
    "다운 클라이밍을 연습하면 몸의 제어력과 발 홀드를 찾는 시야가 넓어집니다.",
    "볼륨 홀드는 손으로 잡기보다 발로 밟고 일어서는 징검다리처럼 활용해 보세요.",
    "포켓 홀드는 손가락을 모아 하중을 분산시켜야 인대 부담을 줄일 수 있습니다.",
    "오버행에서 다리가 터졌다면 당황하지 말고 코어로 다리를 다시 끌어올리세요.",
    "중심을 잃었다면 억지로 버티기보다 안전하게 떨어질 타이밍을 잡는 편이 낫습니다.",
    "무브가 뻣뻣하다면 골반 유연성 부족으로 벽에 몸을 붙이지 못하는 상황일 수 있습니다.",
    "컨디션이 좋지 않은 날은 고난도 트라이보다 쉬운 완등 수를 늘려 지구력을 채우세요.",
    "손목 통증 예방을 위해 등반 전후 손목 스트레칭을 충분히 해주세요.",
    "펌핑을 빨리 풀고 싶다면 팔을 심장보다 높이 들어 손가락을 쥐었다 펴보세요.",
    "암벽화 속 땀은 마찰력을 떨어뜨리므로 섹션 사이에 신발을 말려주세요.",
    "강한 등반 뒤 가벼운 마사지와 충분한 수분 섭취는 다음 날 뻣뻣함을 줄여줍니다."
)

@Composable
private fun AnalysisGraphic(project: MotionProject, progress: Float, failed: Boolean) {
    Canvas(Modifier.size(240.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val boundedProgress = progress.coerceIn(0f, 1f)
        val active = if (failed) Coral else Cyan
        drawCircle(active.copy(alpha = 0.08f), radius = size.minDimension * 0.45f, center = center)
        drawCircle(active.copy(alpha = 0.12f), radius = size.minDimension * 0.3f, center = center)
        drawArc(
            color = Linen,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(size.width * 0.08f, size.height * 0.08f),
            size = Size(size.width * 0.84f, size.height * 0.84f),
            style = Stroke(width = 10f, cap = StrokeCap.Round)
        )
        drawArc(
            color = active,
            startAngle = -90f,
            sweepAngle = 360f * boundedProgress,
            useCenter = false,
            topLeft = Offset(size.width * 0.08f, size.height * 0.08f),
            size = Size(size.width * 0.84f, size.height * 0.84f),
            style = Stroke(width = 10f, cap = StrokeCap.Round)
        )
        val target = project.targetBox ?: TargetBox(0.38f, 0.2f, 0.25f, 0.5f)
        val targetCenter = Offset(size.width * (target.x + target.width / 2f), size.height * (target.y + target.height / 2f))
        val end = Offset(size.width * (0.34f + boundedProgress * 0.36f), size.height * (0.66f - boundedProgress * 0.16f))
        drawLine(active.copy(alpha = 0.75f), targetCenter, end, 7f, StrokeCap.Round)
        drawCircle(Coral, radius = 18f, center = targetCenter)
        drawCircle(Gold, radius = 12f + boundedProgress * 5f, center = end)
        repeat(6) { index ->
            val x = size.width * (0.24f + index * 0.104f)
            val y = size.height * 0.78f
            drawCircle(
                color = if (boundedProgress >= (index + 1) / 6f) active else Linen,
                radius = 5.5f,
                center = Offset(x, y)
            )
        }
        val cropRect = cropRectFor(project, Size(size.width, size.height))
        drawRoundRect(
            active.copy(alpha = 0.52f),
            topLeft = cropRect.topLeft,
            size = cropRect.size,
            cornerRadius = CornerRadius(18f, 18f),
            style = Stroke(width = 5f)
        )
    }
}

@Composable
private fun MotionGraphic(size: androidx.compose.ui.unit.Dp = 180.dp) {
    Canvas(Modifier.size(size)) {
        drawCircle(Cyan.copy(alpha = 0.08f), radius = this.size.minDimension / 2)
        drawCircle(Cyan.copy(alpha = 0.1f), radius = this.size.minDimension / 3)
        drawRoundRect(
            Cyan.copy(alpha = 0.18f),
            topLeft = Offset(this.size.width * 0.2f, this.size.height * 0.24f),
            size = Size(this.size.width * 0.6f, this.size.height * 0.52f),
            cornerRadius = CornerRadius(20f, 20f),
            style = Stroke(width = 6f)
        )
        drawCircle(Coral, radius = this.size.minDimension * 0.09f, center = Offset(this.size.width * 0.38f, this.size.height * 0.44f))
        drawLine(Cyan, Offset(this.size.width * 0.4f, this.size.height * 0.45f), Offset(this.size.width * 0.68f, this.size.height * 0.61f), 7f, StrokeCap.Round)
        drawCircle(PureWhite, radius = this.size.minDimension * 0.06f, center = Offset(this.size.width * 0.68f, this.size.height * 0.61f))
        drawCircle(Gold, radius = this.size.minDimension * 0.035f, center = Offset(this.size.width * 0.76f, this.size.height * 0.35f))
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text(value, color = Ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun MetricDark(label: String, value: String) {
    Column {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text(value, color = Ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SliderLabel(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Ink, fontWeight = FontWeight.Black)
        Text(value, color = Muted, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SliderLabelDark(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Ink, fontWeight = FontWeight.Black)
        Text(value, color = Muted, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontWeight = FontWeight.Bold)
        Text(value, color = Ink, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SettingRowDark(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontWeight = FontWeight.Bold)
        Text(value, color = Ink, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SuccessMark() {
    Box(
        modifier = Modifier
            .size(96.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(Green.copy(alpha = 0.14f))
            .border(1.dp, Green.copy(alpha = 0.28f), RoundedCornerShape(99.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text("✓", color = Green, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
    }
}
