package com.spectacare.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.spectacare.app.ui.theme.SuccessGreen
import com.spectacare.app.ui.theme.WarningAmber

@Composable
fun PrivacyGuideScreen(
    hasNotificationPermission: Boolean,
    hasCameraPermission: Boolean,
    hasUsageAccessPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Privacy-First Guarantees", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "• No secret camera activation: CameraX opens only during an explicit, user-initiated check screen.\n" +
                        "• 100% on-device AI: Face & spectacle detection runs locally with ML Kit + TensorFlow Lite.\n" +
                        "• Zero image storage or upload: Camera frames are processed in memory and recycled immediately.\n" +
                        "• Local database only: Reminder history is stored in Room on your phone with cloud backup disabled.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Permissions Checklist", style = MaterialTheme.typography.titleMedium)

                PermissionChecklistRow(
                    title = "Notifications (POST_NOTIFICATIONS)",
                    grantedText = "Granted",
                    missingText = "Required on Android 13+",
                    isGranted = hasNotificationPermission,
                    actionLabel = "Grant",
                    onAction = onRequestNotificationPermission
                )

                HorizontalDivider()

                PermissionChecklistRow(
                    title = "Front Camera (CAMERA)",
                    grantedText = "Granted (user-initiated checks only)",
                    missingText = "Needed for AI Spectacle Check tab",
                    isGranted = hasCameraPermission,
                    actionLabel = "Grant",
                    onAction = onRequestCameraPermission
                )

                HorizontalDivider()

                PermissionChecklistRow(
                    title = "Usage Access (Optional)",
                    grantedText = "Granted",
                    missingText = "Optional: checks selected app launches",
                    isGranted = hasUsageAccessPermission,
                    actionLabel = "Settings",
                    onAction = onOpenUsageAccessSettings
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Why Android Restrictions Matter", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Android blocks background apps from silently opening the camera or accessing internal Screen Attention feeds. SpectaCare respects these rules by using WorkManager for periodic notifications and opening the camera only when you tap to check.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermissionChecklistRow(
    title: String,
    grantedText: String,
    missingText: String,
    isGranted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = if (isGranted) grantedText else missingText,
                style = MaterialTheme.typography.labelMedium,
                color = if (isGranted) SuccessGreen else WarningAmber
            )
        }
        if (isGranted) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Granted",
                tint = SuccessGreen
            )
        } else {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
