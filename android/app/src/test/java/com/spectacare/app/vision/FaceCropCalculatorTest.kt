package com.spectacare.app.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceCropCalculatorTest {

    @Test
    fun `normalizeBox clamps values between 0 and 1`() {
        val normalized = FaceCropCalculator.normalizeBox(
            left = -20,
            top = 100,
            right = 600,
            bottom = 400,
            imageWidth = 500,
            imageHeight = 400
        )
        assertEquals(0f, normalized.left, 0.001f)
        assertEquals(0.25f, normalized.top, 0.001f)
        assertEquals(1f, normalized.right, 0.001f)
        assertEquals(1f, normalized.bottom, 0.001f)
    }

    @Test
    fun `computeEyeRegionCrop uses landmarks and stays within image bounds`() {
        val crop = FaceCropCalculator.computeEyeRegionCrop(
            faceLeft = 100,
            faceTop = 80,
            faceRight = 300,
            faceBottom = 320,
            leftEyeX = 155f,
            leftEyeY = 170f,
            rightEyeX = 245f,
            rightEyeY = 172f,
            imageWidth = 480,
            imageHeight = 640
        )
        assertTrue(crop.left >= 0)
        assertTrue(crop.top >= 0)
        assertTrue(crop.left + crop.width <= 480)
        assertTrue(crop.top + crop.height <= 640)
        assertTrue(crop.width > 80)
        assertTrue(crop.height > 60)
    }

    @Test
    fun `computeEyeRegionCrop falls back cleanly when landmarks are missing`() {
        val crop = FaceCropCalculator.computeEyeRegionCrop(
            faceLeft = 10,
            faceTop = 10,
            faceRight = 210,
            faceBottom = 250,
            leftEyeX = null,
            leftEyeY = null,
            rightEyeX = null,
            rightEyeY = null,
            imageWidth = 220,
            imageHeight = 260
        )
        assertTrue(crop.width > 0)
        assertTrue(crop.height > 0)
        assertTrue(crop.top >= 40)
    }

    @Test
    fun `isFaceFramingAdequate rejects tiny distant faces`() {
        assertFalse(
            FaceCropCalculator.isFaceFramingAdequate(
                NormalizedBox(0.4f, 0.4f, 0.5f, 0.5f)
            )
        )
        assertTrue(
            FaceCropCalculator.isFaceFramingAdequate(
                NormalizedBox(0.25f, 0.20f, 0.70f, 0.72f)
            )
        )
    }
}
