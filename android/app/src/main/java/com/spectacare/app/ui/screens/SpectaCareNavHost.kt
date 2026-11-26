package com.spectacare.app.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spectacare.app.ui.SpectaCareViewModel

private enum class SpectaCareTab(
    val label: String,
    val icon: ImageVector
) {
    HOME("Home", Icons.Rounded.Home),
    CHECK("AI Check", Icons.Rounded.CameraAlt),
    SETTINGS("Settings", Icons.Rounded.Settings),
    PRIVACY("Privacy", Icons.Rounded.Security)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpectaCareNavHost(
    viewModel: SpectaCareViewModel,
    onRequestNotificationPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(SpectaCareTab.HOME) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusBannerMessage) {
        val message = uiState.statusBannerMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissBanner()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SpectaCare") }
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
        bottomBar = {
            NavigationBar {
                SpectaCareTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = {
                            Icon(imageVector = tab.icon, contentDescription = tab.label)
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            SpectaCareTab.HOME -> HomeScreen(
                uiState = uiState,
                onToggleReminders = viewModel::setRemindersEnabled,
                onTriggerTestReminder = viewModel::triggerTestReminder,
                onConfirmWearing = { viewModel.confirmWearingSpectacles() },
                onOpenAiCheck = { selectedTab = SpectaCareTab.CHECK },
                onRequestNotificationPermission = onRequestNotificationPermission,
                onClearHistory = viewModel::clearHistory,
                modifier = Modifier.padding(innerPadding)
            )

            SpectaCareTab.CHECK -> SpectacleCheckScreen(
                hasCameraPermission = uiState.hasCameraPermission,
                onRequestCameraPermission = onRequestCameraPermission,
                onConfirmWearing = {
                    viewModel.confirmWearingSpectacles("Confirmed via AI camera check")
                },
                onSendMissingReminder = {
                    viewModel.notifyNoSpectaclesDetected("Spectacles not worn during check")
                },
                modifier = Modifier.padding(innerPadding)
            )

            SpectaCareTab.SETTINGS -> SettingsScreen(
                settings = uiState.settings,
                installedApps = uiState.installedApps,
                hasUsageAccessPermission = uiState.hasUsageAccessPermission,
                onIntervalSelected = viewModel::setIntervalMinutes,
                onCooldownSelected = viewModel::setCooldownMinutes,
                onSoundToggled = viewModel::setSoundEnabled,
                onAppMonitorToggled = viewModel::setAppMonitorEnabled,
                onToggleMonitoredApp = viewModel::toggleMonitoredApp,
                onOpenUsageAccessSettings = onOpenUsageAccessSettings,
                onSaveFamilySettings = viewModel::updateFamilySettings,
                onTestFamilyAlert = viewModel::triggerTestFamilyAlert,
                modifier = Modifier.padding(innerPadding)
            )

            SpectaCareTab.PRIVACY -> PrivacyGuideScreen(
                hasNotificationPermission = uiState.hasNotificationPermission,
                hasCameraPermission = uiState.hasCameraPermission,
                hasUsageAccessPermission = uiState.hasUsageAccessPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onRequestCameraPermission = onRequestCameraPermission,
                onOpenUsageAccessSettings = onOpenUsageAccessSettings,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}
