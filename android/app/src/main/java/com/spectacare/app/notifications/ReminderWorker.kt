package com.spectacare.app.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.spectacare.app.SpectaCareApp
import com.spectacare.app.domain.ReminderPolicy
import com.spectacare.app.usage.AppUsageMonitor

/**
 * Background worker executed by WorkManager to evaluate cooldown policy and post reminders.
 */
class ReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as SpectaCareApp
        val repository = app.repository
        val settings = repository.getOrCreateSettings()

        val isTestTrigger = inputData.getBoolean(KEY_IS_TEST_TRIGGER, false)
        var reason = inputData.getString(KEY_TRIGGER_REASON) ?: "Scheduled reminder"

        val shouldFire = ReminderPolicy.shouldTriggerReminder(
            nowMillis = System.currentTimeMillis(),
            lastReminderMillis = settings.lastReminderTimestampMillis,
            cooldownMinutes = settings.cooldownMinutes,
            remindersEnabled = settings.remindersEnabled,
            isTestTrigger = isTestTrigger
        )

        if (!shouldFire) {
            return Result.success()
        }

        if (!isTestTrigger && settings.appMonitorEnabled) {
            val monitored = ReminderPolicy.parseMonitoredPackages(settings.monitoredAppPackagesCsv)
            val lookbackMillis = ReminderPolicy.sanitizeIntervalMinutes(settings.intervalMinutes) * 60_000L
            val recentApp = AppUsageMonitor.findRecentlyOpenedMonitoredApp(
                context = applicationContext,
                monitoredPackages = monitored,
                lookbackMillis = lookbackMillis
            )
            if (recentApp != null) {
                reason = "Monitored app used ($recentApp)"
            }
        }

        val posted = NotificationHelper.showSpectacleReminder(
            context = applicationContext,
            soundEnabled = settings.soundEnabled,
            isTestTrigger = isTestTrigger
        )

        if (posted) {
            repository.recordReminderSent(isTestTrigger = isTestTrigger, reason = reason)
        }

        return Result.success()
    }

    companion object {
        const val KEY_IS_TEST_TRIGGER = "is_test_trigger"
        const val KEY_TRIGGER_REASON = "trigger_reason"
    }
}
