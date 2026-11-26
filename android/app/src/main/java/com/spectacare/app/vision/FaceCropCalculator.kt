package com.spectacare.app.vision

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class PixelCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

/**
 * Pure Kotlin geometry helpers for normalizing ML Kit face bounding boxes
 * and extracting an eye/spectacle-bridge crop safely within image bounds.
 */
object FaceCropCalculator {

    fun normalizeBox(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        imageWidth: Int,
        imageHeight: Int
    ): NormalizedBox {
        if (imageWidth <= 0 || imageHeight <= 0) {
            return NormalizedBox(0f, 0f, 0f, 0f)
        }
        return NormalizedBox(
            left = (left.toFloat() / imageWidth).coerceIn(0f, 1f),
            top = (top.toFloat() / imageHeight).coerceIn(0f, 1f),
            right = (right.toFloat() / imageWidth).coerceIn(0f, 1f),
            bottom = (bottom.toFloat() / imageHeight).coerceIn(0f, 1f)
        )
    }

    /**
     * Computes a square-ish crop covering both eyes and the nose bridge where spectacle
     * frames sit. Uses eye landmarks when available, falling back to upper-face ratios.
     */
    fun computeEyeRegionCrop(
        faceLeft: Int,
        faceTop: Int,
        faceRight: Int,
        faceBottom: Int,
        leftEyeX: Float?,
        leftEyeY: Float?,
        rightEyeX: Float?,
        rightEyeY: Float?,
        imageWidth: Int,
        imageHeight: Int
    ): PixelCropRect {
        if (imageWidth <= 0 || imageHeight <= 0) {
            return PixelCropRect(0, 0, 0, 0)
        }

        val faceW = (faceRight - faceLeft).coerceAtLeast(1)
        val faceH = (faceBottom - faceTop).coerceAtLeast(1)

        val rawLeft: Int
        val rawRight: Int
        val rawTop: Int
        val rawBottom: Int

        if (leftEyeX != null && leftEyeY != null && rightEyeX != null && rightEyeY != null) {
            val minEyeX = min(leftEyeX, rightEyeX)
            val maxEyeX = max(leftEyeX, rightEyeX)
            val eyeSpan = (maxEyeX - minEyeX).coerceAtLeast(faceW * 0.25f)
            val avgEyeY = (leftEyeY + rightEyeY) / 2f

            rawLeft = (minEyeX - eyeSpan * 0.55f).roundToInt()
            rawRight = (maxEyeX + eyeSpan * 0.55f).roundToInt()
            rawTop = (avgEyeY - eyeSpan * 0.55f).roundToInt()
            rawBottom = (avgEyeY + eyeSpan * 0.55f).roundToInt()
        } else {
            // Fallback to typical human upper-face band where eyewear rests.
            rawLeft = (faceLeft + faceW * 0.08f).roundToInt()
            rawRight = (faceRight - faceW * 0.08f).roundToInt()
            rawTop = (faceTop + faceH * 0.18f).roundToInt()
            rawBottom = (faceTop + faceH * 0.56f).roundToInt()
        }

        val clampedLeft = rawLeft.coerceIn(0, imageWidth - 1)
        val clampedTop = rawTop.coerceIn(0, imageHeight - 1)
        val clampedRight = rawRight.coerceIn(clampedLeft + 1, imageWidth)
        val clampedBottom = rawBottom.coerceIn(clampedTop + 1, imageHeight)

        return PixelCropRect(
            left = clampedLeft,
            top = clampedTop,
            width = (clampedRight - clampedLeft).coerceAtLeast(1),
            height = (clampedBottom - clampedTop).coerceAtLeast(1)
        )
    }

    /**
     * Checks whether the face fills enough of the frame for reliable spectacle inference.
     */
    fun isFaceFramingAdequate(faceBox: NormalizedBox): Boolean {
        val widthFraction = faceBox.right - faceBox.left
        val heightFraction = faceBox.bottom - faceBox.top
        return widthFraction >= 0.22f && heightFraction >= 0.22f
    }
}
