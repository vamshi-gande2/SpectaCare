package com.spectacare.app.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SpectacleClassifierPostprocessorTest {

    @Test
    fun `interpretProbability classifies wearing spectacles above threshold`() {
        val output = SpectacleClassifierPostprocessor.interpretProbability(0.87f)
        assertTrue(output.wearingSpectacles)
        assertEquals(0.87f, output.confidence, 0.001f)
        assertEquals("Spectacles Detected", output.label)
    }

    @Test
    fun `interpretProbability classifies missing spectacles below threshold`() {
        val output = SpectacleClassifierPostprocessor.interpretProbability(0.12f)
        assertFalse(output.wearingSpectacles)
        assertEquals(0.88f, output.confidence, 0.001f)
        assertEquals("No Spectacles Detected", output.label)
    }

    @Test
    fun `packRgbPixelsToFloatBuffer extracts RGB channels in order`() {
        val argbRedGreen = (0xFF shl 24) or (200 shl 16) or (100 shl 8) or 50
        val buffer = ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder())

        SpectacleClassifierPostprocessor.packRgbPixelsToFloatBuffer(intArrayOf(argbRedGreen), buffer)

        assertEquals(200f, buffer.getFloat(), 0.001f)
        assertEquals(100f, buffer.getFloat(), 0.001f)
        assertEquals(50f, buffer.getFloat(), 0.001f)
    }
}
