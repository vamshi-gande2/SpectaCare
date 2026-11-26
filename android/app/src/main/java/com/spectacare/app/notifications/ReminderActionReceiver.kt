package com.spectacare.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.spectacare.app.SpectaCareApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles quick-action buttons directly from the reminder notification shade.
 */
class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SpectaCareApp
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    NotificationHelper.ACTION_MARK_WEARING -> {
                        app.repository.recordConfirmedWearing("Confirmed via notification action")
                        NotificationHelper.dismissReminderNotification(context)
                    }

                    NotificationHelper.ACTION_SNOOZE_10M -> {
                        app.repository.scheduleSnoozeReminder(delayMinutes = 10L)
                        app.repository.recordSnoozed(minutes = 10L)
                        NotificationHelper.dismissReminderNotification(context)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
