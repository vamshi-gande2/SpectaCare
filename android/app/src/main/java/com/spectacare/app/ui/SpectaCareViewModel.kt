package com.spectacare.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.spectacare.app.data.local.ReminderLogEntity
import com.spectacare.app.data.local.UserSettingsEntity
import com.spectacare.app.data.repository.SpectaCareRepository
import com.spectacare.app.domain.ReminderPolicy
import com.spectacare.app.notifications.FamilyAlertDispatcher
import com.spectacare.app.notifications.NotificationHelper
import com.spectacare.app.usage.AppUsageMonitor
import com.spectacare.app.usage.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatusState(
    val hasNotificationPermission: Boolean = true,
    val hasCameraPermission: Boolean = false,
    val hasUsageAccessPermission: Boolean = false
)

data class SpectaCareUiState(
    val settings: UserSettingsEntity = UserSettingsEntity(),
    val recentLogs: List<ReminderLogEntity> = emptyList(),
    val permissions: PermissionStatusState = PermissionStatusState(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val statusBannerMessage: String? = null
) {
    val hasNotificationPermission: Boolean
        get() = permissions.hasNotificationPermission

    val hasCameraPermission: Boolean
        get() = permissions.hasCameraPermission

    val hasUsageAccessPermission: Boolean
        get() = permissions.hasUsageAccessPermission
}

class SpectaCareViewModel(
    private val appContext: Context,
    private val repository: SpectaCareRepository,
    initialPermissions: PermissionStatusState
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(initialPermissions)
    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val bannerMessageFlow = MutableStateFlow<String?>(null)

    init {
        loadInstalledApps()
    }

    val uiState: StateFlow<SpectaCareUiState> = combine(
        repository.settingsFlow,
        repository.recentLogsFlow,
        permissionsFlow,
        installedAppsFlow,
        bannerMessageFlow
    ) { settings, logs, permissions, apps, banner ->
        SpectaCareUiState(
            settings = settings,
            recentLogs = logs,
            permissions = permissions,
            installedApps = apps,
            statusBannerMessage = banner
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SpectaCareUiState(permissions = initialPermissions)
    )

    fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            installedAppsFlow.value = AppUsageMonitor.getInstalledLaunchableApps(appContext)
        }
    }

    fun updateNotificationPermission(granted: Boolean) {
        permissionsFlow.value = permissionsFlow.value.copy(hasNotificationPermission = granted)
    }

    fun updateCameraPermission(granted: Boolean) {
        permissionsFlow.value = permissionsFlow.value.copy(hasCameraPermission = granted)
    }

    fun refreshUsageAccessPermission() {
        permissionsFlow.value = permissionsFlow.value.copy(
            hasUsageAccessPermission = AppUsageMonitor.hasUsageStatsPermission(appContext)
        )
    }

    fun setRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(remindersEnabled = enabled) }
            bannerMessageFlow.value = if (enabled) {
                "Smart reminders enabled."
            } else {
                "Smart reminders paused."
            }
        }
    }

    fun setIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(intervalMinutes = minutes) }
            bannerMessageFlow.value = "Reminder interval updated to $minutes min."
        }
    }

    fun setCooldownMinutes(minutes: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(cooldownMinutes = minutes) }
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(soundEnabled = enabled) }
        }
    }

    fun setAppMonitorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(appMonitorEnabled = enabled) }
            bannerMessageFlow.value = if (enabled) {
                "Selected app monitoring enabled."
            } else {
                "Selected app monitoring paused."
            }
        }
    }

    fun toggleMonitoredApp(packageName: String) {
        viewModelScope.launch {
            repository.updateSettings { current ->
                current.copy(
                    monitoredAppPackagesCsv = ReminderPolicy.togglePackageInCsv(
                        current.monitoredAppPackagesCsv,
                        packageName
                    )
                )
            }
        }
    }

    fun updateFamilySettings(
        enabled: Boolean,
        memberName: String,
        contactInfo: String,
        threshold: Int,
        relayUrl: String,
        companionMode: Boolean
    ) {
        viewModelScope.launch {
            val trimmedContact = contactInfo.trim()
            repository.updateSettings {
                it.copy(
                    familyAlertEnabled = enabled,
                    familyMemberName = memberName.trim(),
                    familyContactInfo = trimmedContact,
                    missedThreshold = threshold,
                    familyRelayUrl = relayUrl.trim(),
                    familyCompanionMode = companionMode
                )
            }
            val subMsg = if (companionMode) {
                FamilyAlertDispatcher.syncCompanionSubscription(
                    context = appContext,
                    companionEnabled = true,
                    pairCodeOrContact = trimmedContact
                )
            } else {
                "Family alert settings saved."
            }
            bannerMessageFlow.value = subMsg
        }
    }

    fun triggerTestFamilyAlert() {
        viewModelScope.launch {
            val message = repository.triggerTestFamilyAlert()
            bannerMessageFlow.value = message
        }
    }

    fun triggerTestReminder() {
        if (!permissionsFlow.value.hasNotificationPermission) {
            bannerMessageFlow.value = "Please grant notification permission first."
            return
        }
        repository.triggerTestReminderNow()
        bannerMessageFlow.value = "Test reminder queued via WorkManager."
    }

    fun confirmWearingSpectacles(sourceNote: String = "Confirmed in SpectaCare app") {
        viewModelScope.launch {
            repository.recordConfirmedWearing(sourceNote)
            bannerMessageFlow.value = "Great! Missed reminder streak reset to 0."
        }
    }

    fun notifyNoSpectaclesDetected(reason: String) {
        viewModelScope.launch {
            val settings = repository.getOrCreateSettings()
            val posted = NotificationHelper.showSpectacleReminder(
                context = appContext,
                soundEnabled = settings.soundEnabled,
                isTestTrigger = false
            )
            repository.recordCheckMissed(reason)
            bannerMessageFlow.value = if (posted) {
                "Reminder notification posted — please wear your spectacles."
            } else {
                "Missed spectacle check logged (enable notification permission for alerts)."
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearLogs()
            bannerMessageFlow.value = "Reminder history cleared."
        }
    }

    fun dismissBanner() {
        bannerMessageFlow.value = null
    }

    class Factory(
        private val appContext: Context,
        private val repository: SpectaCareRepository,
        private val initialPermissions: PermissionStatusState
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SpectaCareViewModel(appContext, repository, initialPermissions) as T
        }
    }
}
