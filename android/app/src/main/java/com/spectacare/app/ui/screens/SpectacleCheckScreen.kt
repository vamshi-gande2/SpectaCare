package com.spectacare.app.ui.screens

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spectacare.app.ui.theme.ErrorRed
import com.spectacare.app.ui.theme.SuccessGreen
import com.spectacare.app.ui.theme.WarningAmber
import com.spectacare.app.vision.FaceCheckFrameResult
import com.spectacare.app.vision.FaceDetectionAnalyzer
import com.spectacare.app.vision.NormalizedBox
import com.spectacare.app.vision.TfliteSpectacleClassifier
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * User-initiated front-camera spectacle check screen using CameraX, ML Kit Face Detection,
 * and on-device TensorFlow Lite classification.
 */
@Composable
fun SpectacleCheckScreen(
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onConfirmWearing: () -> Unit,
    onSendMissingReminder: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val classifier = remember { TfliteSpectacleClassifier(context) }

    DisposableEffect(classifier) {
        onDispose {
            classifier.close()
        }
    }

    var isCameraSessionActive by remember { mutableStateOf(false) }
    var autoAlertOnMissing by remember { mutableStateOf(true) }
    var frameResult by remember { mutableStateOf(FaceCheckFrameResult()) }
    var consecutiveMissingCount by remember { mutableIntStateOf(0) }
    var hasAutoAlertedThisSession by remember { mutableStateOf(false) }

    LaunchedEffect(frameResult, isCameraSessionActive, autoAlertOnMissing) {
        if (!isCameraSessionActive) {
            consecutiveMissingCount = 0
            hasAutoAlertedThisSession = false
            return@LaunchedEffect
        }
        val prediction = frameResult.classification ?: return@LaunchedEffect
        if (prediction.wearingSpectacles) {
            consecutiveMissingCount = 0
        } else if (frameResult.framingAdequate && prediction.confidence >= 0.65f) {
            consecutiveMissingCount += 1
            if (autoAlertOnMissing && consecutiveMissingCount >= 3 && !hasAutoAlertedThisSession) {
                hasAutoAlertedThisSession = true
                onSendMissingReminder()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isCameraSessionActive) {
                        "Front Camera Active • On-Device ML Kit + TFLite • Never Saved"
                    } else {
                        "Camera Idle • TFLite model: ${if (classifier.isModelLoaded) "Ready" else "Missing"}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        if (!hasCameraPermission) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Camera Permission Required",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "SpectaCare uses the front camera only when you explicitly start a check session. Frames stay in memory and are immediately discarded.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onRequestCameraPermission) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Allow Front Camera")
                    }
                }
            }
        } else if (!isCameraSessionActive) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "User-Initiated AI Spectacle Check",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Runs CameraX + ML Kit face cropping + TensorFlow Lite MobileNetV2 completely offline on your phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            hasAutoAlertedThisSession = false
                            consecutiveMissingCount = 0
                            isCameraSessionActive = true
                        }
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Start Camera Check")
                    }
                }
            }
        } else {
            CameraPreviewWithFaceOverlay(
                classifier = classifier,
                frameResult = frameResult,
                onFrameResult = { frameResult = it }
            )

            OutlinedButton(
                onClick = {
                    isCameraSessionActive = false
                    frameResult = FaceCheckFrameResult()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.StopCircle, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Stop Camera Check")
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "On-Device AI Detection Result",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(6.dp))
                val prediction = frameResult.classification
                val statusColor = when {
                    prediction == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    prediction.wearingSpectacles -> SuccessGreen
                    else -> ErrorRed
                }
                Text(
                    text = frameResult.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Face: ${if (frameResult.faceDetected) "Detected" else "Waiting"} • " +
                        "Left Eye: ${if (frameResult.leftEyeDetected) "OK" else "—"} • " +
                        "Right Eye: ${if (frameResult.rightEyeDetected) "OK" else "—"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Auto-notify after 3 frames without spectacles",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = autoAlertOnMissing,
                        onCheckedChange = { autoAlertOnMissing = it }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalButton(
                onClick = onConfirmWearing,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Wearing Them")
            }

            OutlinedButton(
                onClick = onSendMissingReminder,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Log Missed")
            }
        }
    }
}

@Composable
private fun CameraPreviewWithFaceOverlay(
    classifier: TfliteSpectacleClassifier,
    frameResult: FaceCheckFrameResult,
    onFrameResult: (FaceCheckFrameResult) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember(classifier) {
        FaceDetectionAnalyzer(
            onResult = onFrameResult,
            eyeRegionClassifier = { crop -> classifier.classify(crop) }
        )
    }

    DisposableEffect(lifecycleOwner, analyzer) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(analysisExecutor, analyzer)
                }

            val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
            } catch (_: Exception) {
                onFrameResult(
                    FaceCheckFrameResult(
                        statusMessage = "Unable to start front camera on this device/emulator."
                    )
                )
            }
        }, mainExecutor)

        onDispose {
            try {
                if (cameraProviderFuture.isDone) {
                    cameraProviderFuture.get().unbindAll()
                }
            } catch (_: Exception) {
            }
            analyzer.close()
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val faceBox = frameResult.faceBoxNormalized ?: return@Canvas
            val frameW = frameResult.frameWidth.toFloat()
            val frameH = frameResult.frameHeight.toFloat()
            if (frameW <= 0f || frameH <= 0f) return@Canvas

            val scale = max(size.width / frameW, size.height / frameH)
            val scaledW = frameW * scale
            val scaledH = frameH * scale
            val offsetX = (size.width - scaledW) / 2f
            val offsetY = (size.height - scaledH) / 2f

            fun mapBox(box: NormalizedBox): Pair<Offset, Size> {
                val left = offsetX + box.left * scaledW
                val top = offsetY + box.top * scaledH
                val right = offsetX + box.right * scaledW
                val bottom = offsetY + box.bottom * scaledH
                return Offset(left, top) to Size(right - left, bottom - top)
            }

            val faceColor = when {
                frameResult.classification?.wearingSpectacles == true -> SuccessGreen
                frameResult.classification?.wearingSpectacles == false -> ErrorRed
                frameResult.framingAdequate -> WarningAmber
                else -> WarningAmber
            }

            val (faceOrigin, faceSize) = mapBox(faceBox)
            drawRect(
                color = faceColor,
                topLeft = faceOrigin,
                size = faceSize,
                style = Stroke(width = 6f)
            )

            frameResult.eyeRegionNormalized?.let { eyeBox ->
                val (eyeOrigin, eyeSize) = mapBox(eyeBox)
                drawRect(
                    color = Color.Cyan,
                    topLeft = eyeOrigin,
                    size = eyeSize,
                    style = Stroke(width = 4f)
                )
            }
        }
    }
}
