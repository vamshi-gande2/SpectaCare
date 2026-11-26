package com.spectacare.app.notifications

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.spectacare.app.domain.ReminderPolicy
import java.util.concurrent.TimeUnit

/**
 * Schedules and cancels WorkManager jobs for SpectaCare reminders.
 * WorkManager is Android's recommended API for deferrable/periodic work under Doze & battery limits.
 */
object ReminderScheduler {

    private const val PERIODIC_WORK_NAME = "spectacare_periodic_reminder"
    private const val TEST_WORK_NAME = "spectacare_test_reminder"
    private const val SNOOZE_WORK_NAME = "spectacare_snooze_reminder"

    fun schedulePeriodic(context: Context, intervalMinutes: Int) {
        val safeMinutes = ReminderPolicy.sanitizeIntervalMinutes(intervalMinutes).toLong()
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(safeMinutes, TimeUnit.MINUTES)
            .setInitialDelay(safeMinutes, TimeUnit.MINUTES)
            .setInputData(
                workDataOf(
                    ReminderWorker.KEY_IS_TEST_TRIGGER to false,
                    ReminderWorker.KEY_TRIGGER_REASON to "Scheduled $safeMinutes-minute reminder"
                )
            )
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelPeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    fun triggerImmediateTest(context: Context) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(
                workDataOf(
                    ReminderWorker.KEY_IS_TEST_TRIGGER to true,
                    ReminderWorker.KEY_TRIGGER_REASON to "Manual test reminder"
                )
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            TEST_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun scheduleOneTimeSnooze(context: Context, delayMinutes: Long = 10L) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setInputData(
                workDataOf(
                    ReminderWorker.KEY_IS_TEST_TRIGGER to false,
                    ReminderWorker.KEY_TRIGGER_REASON to "Snoozed reminder ($delayMinutes min)"
                )
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            SNOOZE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
