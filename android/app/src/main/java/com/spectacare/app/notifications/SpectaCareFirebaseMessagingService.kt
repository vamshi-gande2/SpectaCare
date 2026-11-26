package com.spectacare.app.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives optional Firebase Cloud Messaging alerts on a paired family member's device.
 */
class SpectaCareFirebaseMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        val title = remoteMessage.notification?.title
            ?: remoteMessage.data["title"]
            ?: "SpectaCare Family Alert"
        val body = remoteMessage.notification?.body
            ?: remoteMessage.data["message"]
            ?: "A SpectaCare user missed consecutive spectacle reminders."

        NotificationHelper.showFamilyAlertNotification(
            context = applicationContext,
            title = title,
            body = body
        )
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // Topic-based family pairing does not require uploading device tokens to a server.
    }
}
