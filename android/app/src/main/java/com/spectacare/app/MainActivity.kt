package com.spectacare.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.spectacare.app.notifications.NotificationHelper
import com.spectacare.app.ui.PermissionStatusState
import com.spectacare.app.ui.SpectaCareViewModel
import com.spectacare.app.ui.screens.SpectaCareNavHost
import com.spectacare.app.ui.theme.SpectaCareTheme
import com.spectacare.app.usage.AppUsageMonitor

class MainActivity : ComponentActivity() {

    private val viewModel: SpectaCareViewModel by viewModels {
        val app = application as SpectaCareApp
        SpectaCareViewModel.Factory(
            appContext = applicationContext,
            repository = app.repository,
            initialPermissions = currentPermissions()
        )
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateNotificationPermission(granted)
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateCameraPermission(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        requestNotificationPermissionIfNeeded()

        setContent {
            SpectaCareTheme {
                SpectaCareNavHost(
                    viewModel = viewModel,
                    onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                    onRequestCameraPermission = ::requestCameraPermission,
                    onOpenUsageAccessSettings = ::openUsageAccessSettings
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.updateNotificationPermission(NotificationHelper.hasNotificationPermission(this))
        viewModel.updateCameraPermission(hasCameraPermission())
        viewModel.refreshUsageAccessPermission()
    }

    private fun currentPermissions(): PermissionStatusState {
        return PermissionStatusState(
            hasNotificationPermission = NotificationHelper.hasNotificationPermission(this),
            hasCameraPermission = hasCameraPermission(),
            hasUsageAccessPermission = AppUsageMonitor.hasUsageStatsPermission(this)
        )
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !NotificationHelper.hasNotificationPermission(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestCameraPermission() {
        if (!hasCameraPermission()) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            viewModel.updateCameraPermission(true)
        }
    }

    private fun openUsageAccessSettings() {
        startActivity(AppUsageMonitor.createUsageAccessSettingsIntent())
    }
}
