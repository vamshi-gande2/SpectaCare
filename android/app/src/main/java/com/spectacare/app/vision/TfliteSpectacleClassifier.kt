package com.spectacare.app.vision

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Pure Kotlin postprocessing and RGB buffer packing helpers for unit testing on the JVM.
 */
object SpectacleClassifierPostprocessor {
    const val MODEL_INPUT_SIZE = 128
    const val DEFAULT_THRESHOLD = 0.50f

    fun interpretProbability(
        probSpectacles: Float,
        threshold: Float = DEFAULT_THRESHOLD
    ): SpectacleClassificationOutput {
        val clamped = probSpectacles.coerceIn(0f, 1f)
        val wearing = clamped >= threshold
        val confidence = if (wearing) clamped else (1f - clamped)
        val label = if (wearing) "Spectacles Detected" else "No Spectacles Detected"
        return SpectacleClassificationOutput(
            wearingSpectacles = wearing,
            confidence = confidence,
            label = label
        )
    }

    fun packRgbPixelsToFloatBuffer(
        pixels: IntArray,
        buffer: ByteBuffer
    ) {
        buffer.rewind()
        for (pixel in pixels) {
            val r = ((pixel shr 16) and 0xFF).toFloat()
            val g = ((pixel shr 8) and 0xFF).toFloat()
            val b = (pixel and 0xFF).toFloat()
            buffer.putFloat(r)
            buffer.putFloat(g)
            buffer.putFloat(b)
        }
        buffer.rewind()
    }
}

/**
 * On-device TensorFlow Lite classifier reading the memory-mapped model from assets/spectacle_classifier.tflite.
 * Input: 128x128 RGB float32 [0..255] (the exported Keras model performs Rescaling to [-1..1] internally).
 */
class TfliteSpectacleClassifier(
    context: Context,
    modelAssetName: String = "spectacle_classifier.tflite"
) : AutoCloseable {

    private val interpreter: Interpreter?
    private val inputBuffer: ByteBuffer = ByteBuffer
        .allocateDirect(4 * SpectacleClassifierPostprocessor.MODEL_INPUT_SIZE * SpectacleClassifierPostprocessor.MODEL_INPUT_SIZE * 3)
        .apply { order(ByteOrder.nativeOrder()) }
    private val pixelBuffer = IntArray(
        SpectacleClassifierPostprocessor.MODEL_INPUT_SIZE * SpectacleClassifierPostprocessor.MODEL_INPUT_SIZE
    )
    private val outputArray = Array(1) { FloatArray(1) }

    init {
        interpreter = try {
            val model = loadModelFile(context, modelAssetName)
            val options = Interpreter.Options().apply {
                setNumThreads(2)
            }
            Interpreter(model, options)
        } catch (_: Throwable) {
            null
        }
    }

    val isModelLoaded: Boolean
        get() = interpreter != null

    @Synchronized
    fun classify(eyeCropBitmap: Bitmap): SpectacleClassificationOutput? {
        val tflite = interpreter ?: return null
        val size = SpectacleClassifierPostprocessor.MODEL_INPUT_SIZE
        val resized = if (eyeCropBitmap.width == size && eyeCropBitmap.height == size) {
            eyeCropBitmap
        } else {
            Bitmap.createScaledBitmap(eyeCropBitmap, size, size, true)
        }

        try {
            resized.getPixels(pixelBuffer, 0, size, 0, 0, size, size)
            SpectacleClassifierPostprocessor.packRgbPixelsToFloatBuffer(pixelBuffer, inputBuffer)
            outputArray[0][0] = 0f
            tflite.run(inputBuffer, outputArray)
            return SpectacleClassifierPostprocessor.interpretProbability(outputArray[0][0])
        } finally {
            if (resized !== eyeCropBitmap) {
                resized.recycle()
            }
        }
    }

    private fun loadModelFile(context: Context, assetName: String): MappedByteBuffer {
        val fileDescriptor = context.assets.openFd(assetName)
        FileInputStream(fileDescriptor.fileDescriptor).use { inputStream ->
            val fileChannel = inputStream.channel
            return fileChannel.map(
                FileChannel.MapMode.READ_ONLY,
                fileDescriptor.startOffset,
                fileDescriptor.declaredLength
            )
        }
    }

    override fun close() {
        interpreter?.close()
    }
}
