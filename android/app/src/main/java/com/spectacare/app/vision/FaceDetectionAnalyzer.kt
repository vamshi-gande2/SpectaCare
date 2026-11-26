package com.spectacare.app.vision

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.util.concurrent.atomic.AtomicBoolean

data class SpectacleClassificationOutput(
    val wearingSpectacles: Boolean,
    val confidence: Float,
    val label: String
)

data class FaceCheckFrameResult(
    val faceDetected: Boolean = false,
    val leftEyeDetected: Boolean = false,
    val rightEyeDetected: Boolean = false,
    val framingAdequate: Boolean = false,
    val faceBoxNormalized: NormalizedBox? = null,
    val eyeRegionNormalized: NormalizedBox? = null,
    val statusMessage: String = "Point the front camera at your face",
    val classification: SpectacleClassificationOutput? = null,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0
)

/**
 * CameraX ImageAnalysis.Analyzer that runs Google ML Kit Face Detection completely on-device.
 * Frames remain in RAM for the current analysis pass only and are never saved or uploaded.
 */
class FaceDetectionAnalyzer(
    private val onResult: (FaceCheckFrameResult) -> Unit,
    private val eyeRegionClassifier: ((Bitmap) -> SpectacleClassificationOutput?)? = null
) : ImageAnalysis.Analyzer {

    private val detector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.20f)
            .build()
    )

    private val isBusy = AtomicBoolean(false)
    private var lastProcessedMillis = 0L

    override fun analyze(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        if (now - lastProcessedMillis < 350L || !isBusy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }
        lastProcessedMillis = now

        val uprightBitmap = try {
            val rawBitmap = imageProxy.toBitmap()
            val transformed = rotateAndMirrorFrontCamera(
                bitmap = rawBitmap,
                rotationDegrees = imageProxy.imageInfo.rotationDegrees
            )
            if (transformed !== rawBitmap) {
                rawBitmap.recycle()
            }
            transformed
        } catch (_: Throwable) {
            isBusy.set(false)
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromBitmap(uprightBitmap, 0)

        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                val result = buildFrameResult(faces, uprightBitmap)
                onResult(result)
            }
            .addOnFailureListener { error ->
                onResult(
                    FaceCheckFrameResult(
                        statusMessage = "ML Kit check error: ${error.localizedMessage ?: "Unknown"}"
                    )
                )
            }
            .addOnCompleteListener {
                uprightBitmap.recycle()
                isBusy.set(false)
                imageProxy.close()
            }
    }

    private fun buildFrameResult(
        faces: List<Face>,
        uprightBitmap: Bitmap
    ): FaceCheckFrameResult {
        val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            ?: return FaceCheckFrameResult(
                faceDetected = false,
                statusMessage = "No face detected. Hold your phone in front of you in good light.",
                frameWidth = uprightBitmap.width,
                frameHeight = uprightBitmap.height
            )

        val box = primaryFace.boundingBox
        val normalizedFace = FaceCropCalculator.normalizeBox(
            left = box.left,
            top = box.top,
            right = box.right,
            bottom = box.bottom,
            imageWidth = uprightBitmap.width,
            imageHeight = uprightBitmap.height
        )
        val framingOk = FaceCropCalculator.isFaceFramingAdequate(normalizedFace)

        val leftEye = primaryFace.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = primaryFace.getLandmark(FaceLandmark.RIGHT_EYE)?.position

        val eyeCropRect = FaceCropCalculator.computeEyeRegionCrop(
            faceLeft = box.left,
            faceTop = box.top,
            faceRight = box.right,
            faceBottom = box.bottom,
            leftEyeX = leftEye?.x,
            leftEyeY = leftEye?.y,
            rightEyeX = rightEye?.x,
            rightEyeY = rightEye?.y,
            imageWidth = uprightBitmap.width,
            imageHeight = uprightBitmap.height
        )

        val normalizedEye = FaceCropCalculator.normalizeBox(
            left = eyeCropRect.left,
            top = eyeCropRect.top,
            right = eyeCropRect.left + eyeCropRect.width,
            bottom = eyeCropRect.top + eyeCropRect.height,
            imageWidth = uprightBitmap.width,
            imageHeight = uprightBitmap.height
        )

        var classificationOutput: SpectacleClassificationOutput? = null
        if (framingOk && eyeRegionClassifier != null) {
            val cropBitmap = Bitmap.createBitmap(
                uprightBitmap,
                eyeCropRect.left,
                eyeCropRect.top,
                eyeCropRect.width,
                eyeCropRect.height
            )
            try {
                classificationOutput = eyeRegionClassifier.invoke(cropBitmap)
            } finally {
                cropBitmap.recycle()
            }
        }

        val statusMsg = when {
            !framingOk -> "Move slightly closer so your face and eyes are clearly visible."
            leftEye == null || rightEye == null -> "Face detected — keep both eyes facing the camera."
            classificationOutput != null ->
                "${classificationOutput.label} (${(classificationOutput.confidence * 100).toInt()}% confidence)"
            else -> "Face & eye landmarks locked — ready for on-device spectacle detection."
        }

        return FaceCheckFrameResult(
            faceDetected = true,
            leftEyeDetected = leftEye != null,
            rightEyeDetected = rightEye != null,
            framingAdequate = framingOk,
            faceBoxNormalized = normalizedFace,
            eyeRegionNormalized = normalizedEye,
            statusMessage = statusMsg,
            classification = classificationOutput,
            frameWidth = uprightBitmap.width,
            frameHeight = uprightBitmap.height
        )
    }

    private fun rotateAndMirrorFrontCamera(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        val matrix = Matrix().apply {
            if (rotationDegrees != 0) {
                postRotate(rotationDegrees.toFloat())
            }
            // Mirror horizontally to match front-camera PreviewView coordinates.
            postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun close() {
        detector.close()
    }
}
