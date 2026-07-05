package com.motiontrackingapp.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class TemplateTrackingAnalyzer {
    fun analyze(context: Context, project: MotionProject): TrackingResult {
        val sourceUri = project.sourceUri ?: return TrackingResult(emptyList(), listOf("No source video."))
        val target = project.targetBox ?: return TrackingResult(emptyList(), listOf("No target box."))
        val trimStart = project.trimStartMs
        val trimEnd = if (project.trimEndMs > trimStart) project.trimEndMs else project.durationMs
        if (trimEnd <= trimStart) return TrackingResult(emptyList(), listOf("Invalid trim range."))

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, sourceUri)
            val templateFrame = retriever.frameAt(project.targetTimeMs.coerceIn(trimStart, trimEnd))
                ?: return TrackingResult(emptyList(), listOf("Could not decode target frame."))
            val backgroundFrame = retriever.frameAt(trimStart)?.scaledForTracking()
            val templateSource = templateFrame.scaledForTracking()
            val templateRect = target.toPixelRect(templateSource.width, templateSource.height).clamped(templateSource.width, templateSource.height)
            if (templateRect.width < 8 || templateRect.height < 8) {
                return TrackingResult(emptyList(), listOf("Target box is too small."))
            }

            val template = templateSource.cropGray(templateRect)
            val backgroundGray = backgroundFrame?.takeIf {
                it.width == templateSource.width && it.height == templateSource.height
            }?.toGray()
            val sampleCount = 24
            val duration = trimEnd - trimStart
            var previousCenterX = target.x + target.width / 2f
            var previousCenterY = target.y + target.height / 2f
            val keyframes = mutableListOf<CropKeyframe>()
            var foregroundHits = 0

            repeat(sampleCount) { index ->
                val t = if (sampleCount == 1) trimStart else trimStart + (duration * index / (sampleCount - 1))
                val frame = retriever.frameAt(t) ?: return@repeat
                val scaled = frame.scaledForTracking()
                val templateMatch = scaled.findBestTemplateMatch(
                    template = template,
                    templateWidth = templateRect.width,
                    templateHeight = templateRect.height,
                    previousCenterX = previousCenterX,
                    previousCenterY = previousCenterY
                )
                val foregroundMatch = backgroundGray?.let {
                    scaled.findMovingSubject(
                        background = it,
                        previousCenterX = previousCenterX,
                        previousCenterY = previousCenterY,
                        targetCenterX = target.x + target.width / 2f,
                        targetCenterY = target.y + target.height / 2f
                    )
                }
                val match = foregroundMatch ?: templateMatch
                if (foregroundMatch != null) foregroundHits += 1
                previousCenterX = match.centerX
                previousCenterY = match.centerY
                keyframes += CropKeyframe(
                    timeMs = t,
                    centerX = match.centerX,
                    centerY = match.centerY,
                    scale = project.cropScale
                )
            }

            TrackingResult(
                cropKeyframes = smoothKeyframes(keyframes),
                warnings = buildList {
                    if (keyframes.size < 3) add("Only ${keyframes.size} tracking samples were generated.")
                    if (foregroundHits == 0) add("Used template matching only; foreground motion was not detected.")
                    if (foregroundHits in 1 until keyframes.size / 2) add("Foreground tracking was intermittent; some keyframes used template fallback.")
                }
            )
        } catch (error: RuntimeException) {
            TrackingResult(emptyList(), listOf(error.message ?: "Tracking failed."))
        } finally {
            retriever.release()
        }
    }

    private fun MediaMetadataRetriever.frameAt(timeMs: Long): Bitmap? {
        return getFrameAtTime(timeMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)
    }

    private fun Bitmap.scaledForTracking(maxWidth: Int = 320): Bitmap {
        if (width <= maxWidth) return this
        val newHeight = (height * (maxWidth.toFloat() / width.toFloat())).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(this, maxWidth, newHeight, true)
    }

    private fun TargetBox.toPixelRect(width: Int, height: Int): PixelRect {
        return PixelRect(
            left = (x * width).roundToInt(),
            top = (y * height).roundToInt(),
            width = (this.width * width).roundToInt(),
            height = (this.height * height).roundToInt()
        )
    }

    private fun PixelRect.clamped(frameWidth: Int, frameHeight: Int): PixelRect {
        val nextWidth = width.coerceIn(8, frameWidth)
        val nextHeight = height.coerceIn(8, frameHeight)
        val nextLeft = left.coerceIn(0, (frameWidth - nextWidth).coerceAtLeast(0))
        val nextTop = top.coerceIn(0, (frameHeight - nextHeight).coerceAtLeast(0))
        return PixelRect(nextLeft, nextTop, nextWidth, nextHeight)
    }

    private fun Bitmap.cropGray(rect: PixelRect): IntArray {
        val pixels = IntArray(rect.width * rect.height)
        getPixels(pixels, 0, rect.width, rect.left, rect.top, rect.width, rect.height)
        return pixels.toGray()
    }

    private fun Bitmap.toGray(): IntArray {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.toGray()
    }

    private fun Bitmap.findMovingSubject(
        background: IntArray,
        previousCenterX: Float,
        previousCenterY: Float,
        targetCenterX: Float,
        targetCenterY: Float
    ): Match? {
        val gray = toGray()
        if (gray.size != background.size) return null

        val previousX = (previousCenterX * width).roundToInt().coerceIn(0, width - 1)
        val previousY = (previousCenterY * height).roundToInt().coerceIn(0, height - 1)
        val radiusX = max(width / 3, 64)
        val radiusY = max(height / 3, 64)
        val minX = (previousX - radiusX).coerceAtLeast(0)
        val maxX = (previousX + radiusX).coerceAtMost(width - 1)
        val minY = (previousY - radiusY).coerceAtLeast(0)
        val maxY = (previousY + radiusY).coerceAtMost(height - 1)
        val visited = BooleanArray(gray.size)
        val queue = ArrayDeque<Int>()
        val threshold = 34
        val minimumArea = (width * height / 1_800).coerceAtLeast(24)
        var best: MovingComponent? = null

        fun isMoving(index: Int): Boolean = abs(gray[index] - background[index]) >= threshold

        var y = minY
        while (y <= maxY) {
            var x = minX
            while (x <= maxX) {
                val start = y * width + x
                if (!visited[start] && isMoving(start)) {
                    queue.clear()
                    queue.add(start)
                    visited[start] = true
                    var area = 0
                    var sumX = 0L
                    var sumY = 0L
                    var left = x
                    var right = x
                    var top = y
                    var bottom = y

                    while (!queue.isEmpty()) {
                        val index = queue.removeFirst()
                        val cx = index % width
                        val cy = index / width
                        area += 1
                        sumX += cx
                        sumY += cy
                        left = min(left, cx)
                        right = max(right, cx)
                        top = min(top, cy)
                        bottom = max(bottom, cy)

                        val neighbors = arrayOf(
                            cx - 1 to cy,
                            cx + 1 to cy,
                            cx to cy - 1,
                            cx to cy + 1
                        )
                        neighbors.forEach { (nx, ny) ->
                            if (nx in minX..maxX && ny in minY..maxY) {
                                val next = ny * width + nx
                                if (!visited[next] && isMoving(next)) {
                                    visited[next] = true
                                    queue.add(next)
                                }
                            }
                        }
                    }

                    val boxWidth = right - left + 1
                    val boxHeight = bottom - top + 1
                    if (area >= minimumArea && boxWidth >= 6 && boxHeight >= 8) {
                        val centerX = (sumX.toFloat() / area.toFloat()) / width.toFloat()
                        val centerY = (sumY.toFloat() / area.toFloat()) / height.toFloat()
                        val previousDistance = abs(centerX - previousCenterX) + abs(centerY - previousCenterY)
                        val targetDistance = abs(centerX - targetCenterX) + abs(centerY - targetCenterY)
                        val areaBonus = min(area.toFloat() / (width * height * 0.08f), 1f) * 0.22f
                        val score = previousDistance + targetDistance * 0.35f - areaBonus
                        val component = MovingComponent(centerX, centerY, score)
                        if (best == null || component.score < best!!.score) {
                            best = component
                        }
                    }
                }
                x += 2
            }
            y += 2
        }

        return best?.let { Match(it.centerX.coerceIn(0f, 1f), it.centerY.coerceIn(0f, 1f)) }
    }

    private fun Bitmap.findBestTemplateMatch(
        template: IntArray,
        templateWidth: Int,
        templateHeight: Int,
        previousCenterX: Float,
        previousCenterY: Float
    ): Match {
        val framePixels = IntArray(width * height)
        getPixels(framePixels, 0, width, 0, 0, width, height)
        val gray = framePixels.toGray()

        val previousX = (previousCenterX * width).roundToInt()
        val previousY = (previousCenterY * height).roundToInt()
        val radiusX = max(width / 5, templateWidth)
        val radiusY = max(height / 5, templateHeight)
        val step = max(2, min(templateWidth, templateHeight) / 8)

        val minX = (previousX - radiusX - templateWidth / 2).coerceAtLeast(0)
        val maxX = (previousX + radiusX - templateWidth / 2).coerceAtMost(width - templateWidth)
        val minY = (previousY - radiusY - templateHeight / 2).coerceAtLeast(0)
        val maxY = (previousY + radiusY - templateHeight / 2).coerceAtMost(height - templateHeight)

        var bestX = minX
        var bestY = minY
        var bestScore = Long.MAX_VALUE

        var y = minY
        while (y <= maxY) {
            var x = minX
            while (x <= maxX) {
                val score = sad(gray, width, template, templateWidth, templateHeight, x, y)
                if (score < bestScore) {
                    bestScore = score
                    bestX = x
                    bestY = y
                }
                x += step
            }
            y += step
        }

        return Match(
            centerX = ((bestX + templateWidth / 2f) / width.toFloat()).coerceIn(0f, 1f),
            centerY = ((bestY + templateHeight / 2f) / height.toFloat()).coerceIn(0f, 1f)
        )
    }

    private fun IntArray.toGray(): IntArray {
        return IntArray(size) { index ->
            val pixel = this[index]
            val r = (pixel shr 16) and 0xff
            val g = (pixel shr 8) and 0xff
            val b = pixel and 0xff
            (r * 30 + g * 59 + b * 11) / 100
        }
    }

    private fun sad(
        frame: IntArray,
        frameWidth: Int,
        template: IntArray,
        templateWidth: Int,
        templateHeight: Int,
        x: Int,
        y: Int
    ): Long {
        var total = 0L
        var ty = 0
        while (ty < templateHeight) {
            val frameRow = (y + ty) * frameWidth + x
            val templateRow = ty * templateWidth
            var tx = 0
            while (tx < templateWidth) {
                total += abs(frame[frameRow + tx] - template[templateRow + tx])
                tx += 2
            }
            ty += 2
        }
        return total
    }

    private fun smoothKeyframes(keyframes: List<CropKeyframe>): List<CropKeyframe> {
        if (keyframes.size < 3) return keyframes
        return keyframes.mapIndexed { index, keyframe ->
            if (index == 0 || index == keyframes.lastIndex) {
                keyframe
            } else {
                val previous = keyframes[index - 1]
                val next = keyframes[index + 1]
                keyframe.copy(
                    centerX = (previous.centerX + keyframe.centerX * 2f + next.centerX) / 4f,
                    centerY = (previous.centerY + keyframe.centerY * 2f + next.centerY) / 4f
                )
            }
        }
    }

    private data class PixelRect(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int
    )

    private data class Match(
        val centerX: Float,
        val centerY: Float
    )

    private data class MovingComponent(
        val centerX: Float,
        val centerY: Float,
        val score: Float
    )
}
