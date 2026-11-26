package com.spectacare.app

import android.app.Application
import com.spectacare.app.data.local.SpectaCareDatabase
import com.spectacare.app.data.repository.SpectaCareRepository
import com.spectacare.app.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entry point that initializes the local Room database,
 * notification channel, and reminder schedule.
 */
class SpectaCareApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: SpectaCareDatabase by lazy {
        SpectaCareDatabase.getInstance(this)
    }

    val repository: SpectaCareRepository by lazy {
        SpectaCareRepository(
            context = this,
            settingsDao = database.userSettingsDao(),
            logDao = database.reminderLogDao()
        )
    }

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createNotificationChannel(this)
        appScope.launch {
            repository.syncScheduleWithSavedSettings()
        }
    }
}
