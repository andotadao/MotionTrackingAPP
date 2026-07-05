package com.motiontrackingapp.video

import android.graphics.Matrix
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import kotlin.math.roundToInt

@UnstableApi
class DynamicCropMatrixTransformation(
    private val aspect: CropAspect,
    private val keyframes: List<CropKeyframe>,
    private val trimStartMs: Long,
    private val outputWidth: Int,
    private val outputHeight: Int
) : MatrixTransformation {
    private var inputWidth: Int = 1
    private var inputHeight: Int = 1

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        this.inputWidth = inputWidth.coerceAtLeast(1)
        this.inputHeight = inputHeight.coerceAtLeast(1)
        return Size(outputWidth, outputHeight)
    }

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val sourceTimeMs = trimStartMs + (presentationTimeUs / 1_000L)
        val keyframe = interpolatedKeyframe(sourceTimeMs)
        val rect = cropRectFor(keyframe)

        val leftNdc = rect.left / inputWidth.toFloat() * 2f - 1f
        val rightNdc = rect.right / inputWidth.toFloat() * 2f - 1f
        val topNdc = 1f - rect.top / inputHeight.toFloat() * 2f
        val bottomNdc = 1f - rect.bottom / inputHeight.toFloat() * 2f
        val centerX = (leftNdc + rightNdc) / 2f
        val centerY = (bottomNdc + topNdc) / 2f
        val scaleX = (rightNdc - leftNdc) / 2f
        val scaleY = (topNdc - bottomNdc) / 2f

        return Matrix().apply {
            postTranslate(-centerX, -centerY)
            postScale(1f / scaleX, 1f / scaleY)
        }
    }

    private fun cropRectFor(keyframe: CropKeyframe): CropRect {
        val inputAspect = inputWidth.toFloat() / inputHeight.toFloat()
        val targetAspect = aspect.width.toFloat() / aspect.height.toFloat()
        val scale = keyframe.scale.coerceIn(0.35f, 0.98f)
        val cropWidth: Float
        val cropHeight: Float
        if (targetAspect > inputAspect) {
            cropWidth = inputWidth * scale
            cropHeight = cropWidth / targetAspect
        } else {
            cropHeight = inputHeight * scale
            cropWidth = cropHeight * targetAspect
        }

        val centerX = inputWidth * keyframe.centerX.coerceIn(0f, 1f)
        val centerY = inputHeight * keyframe.centerY.coerceIn(0f, 1f)
        val left = (centerX - cropWidth / 2f).coerceIn(0f, (inputWidth - cropWidth).coerceAtLeast(0f))
        val top = (centerY - cropHeight / 2f).coerceIn(0f, (inputHeight - cropHeight).coerceAtLeast(0f))
        return CropRect(
            left = left,
            top = top,
            right = (left + cropWidth).coerceIn(0f, inputWidth.toFloat()),
            bottom = (top + cropHeight).coerceIn(0f, inputHeight.toFloat())
        )
    }

    private fun interpolatedKeyframe(timeMs: Long): CropKeyframe {
        val sorted = keyframes.sortedBy { it.timeMs }
        if (sorted.isEmpty()) {
            return CropKeyframe(timeMs, 0.5f, 0.5f, 0.72f)
        }
        val first = sorted.first()
        val last = sorted.last()
        if (timeMs <= first.timeMs) return first
        if (timeMs >= last.timeMs) return last
        val nextIndex = sorted.indexOfFirst { it.timeMs >= timeMs }.coerceAtLeast(1)
        val previous = sorted[nextIndex - 1]
        val next = sorted[nextIndex]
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

    private data class CropRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )
}
