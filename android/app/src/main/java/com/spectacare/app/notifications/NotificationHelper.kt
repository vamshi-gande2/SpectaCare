package com.spectacare.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.spectacare.app.MainActivity
import com.spectacare.app.R

/**
 * Manages the Android NotificationChannel and builds actionable spectacle reminder notifications.
 */
object NotificationHelper {

    const val CHANNEL_ID = "spectacare_reminders"
    const val FAMILY_CHANNEL_ID = "spectacare_family_alerts"
    const val REMINDER_NOTIFICATION_ID = 1001
    const val FAMILY_NOTIFICATION_ID = 1002

    const val ACTION_MARK_WEARING = "com.spectacare.app.ACTION_MARK_WEARING"
    const val ACTION_SNOOZE_10M = "com.spectacare.app.ACTION_SNOOZE_10M"

    fun createNotificationChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notification_channel_description)
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }

        if (manager.getNotificationChannel(FAMILY_CHANNEL_ID) == null) {
            val familyChannel = NotificationChannel(
                FAMILY_CHANNEL_ID,
                context.getString(R.string.family_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.family_channel_description)
                enableVibration(true)
            }
            manager.createNotificationChannel(familyChannel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Displays the spectacle reminder notification if permission is granted.
     * Returns true when posted, false when blocked by missing runtime permission.
     */
    fun showSpectacleReminder(
        context: Context,
        soundEnabled: Boolean,
        isTestTrigger: Boolean
    ): Boolean {
        createNotificationChannel(context)
        if (!hasNotificationPermission(context)) {
            return false
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val wearingIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ACTION_MARK_WEARING
        }
        val wearingPendingIntent = PendingIntent.getBroadcast(
            context,
            1,
            wearingIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ACTION_SNOOZE_10M
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            2,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isTestTrigger) {
            "SpectaCare Test Reminder"
        } else {
            "Time to check your spectacles"
        }

        val body = "Are you wearing your spectacles while using your phone? Tap to open SpectaCare."

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_spectacles)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setSilent(!soundEnabled)
            .setContentIntent(openAppPendingIntent)
            .addAction(0, "Wearing Them", wearingPendingIntent)
            .addAction(0, "Snooze 10m", snoozePendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(REMINDER_NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun dismissReminderNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(REMINDER_NOTIFICATION_ID)
    }

    fun showFamilyAlertNotification(
        context: Context,
        title: String,
        body: String
    ): Boolean {
        createNotificationChannel(context)
        if (!hasNotificationPermission(context)) return false

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            10,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, FAMILY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_spectacles)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(FAMILY_NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
