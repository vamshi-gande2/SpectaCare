package com.spectacare.app.notifications

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.spectacare.app.data.local.UserSettingsEntity
import com.spectacare.app.domain.FamilyAlertPolicy
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

sealed class FamilyAlertDispatchResult {
    data object NotTriggered : FamilyAlertDispatchResult()
    data class DispatchedViaRelay(val topic: String) : FamilyAlertDispatchResult()
    data class RelayFailed(val reason: String) : FamilyAlertDispatchResult()
    data class LocalThresholdReached(val topic: String) : FamilyAlertDispatchResult()
}

/**
 * Coordinates Phase 4 optional family notifications via Firebase Cloud Messaging topics
 * and an optional free relay endpoint (e.g. Firebase Cloud Function on Spark plan).
 * Never sends images or camera metadata.
 */
object FamilyAlertDispatcher {

    fun isFirebaseConfigured(context: Context): Boolean {
        return try {
            FirebaseApp.getApps(context).isNotEmpty()
        } catch (_: Throwable) {
            false
        }
    }

    fun syncCompanionSubscription(
        context: Context,
        companionEnabled: Boolean,
        pairCodeOrContact: String
    ): String {
        val topic = FamilyAlertPolicy.sanitizeTopicName(pairCodeOrContact)
        if (topic.isEmpty()) return "Enter a pair code first."
        if (!isFirebaseConfigured(context)) {
            return "Saved locally. Add google-services.json to enable live FCM topic subscription ($topic)."
        }

        val messaging = FirebaseMessaging.getInstance()
        if (companionEnabled) {
            messaging.subscribeToTopic(topic)
            return "Subscribed to FCM family topic: $topic"
        } else {
            messaging.unsubscribeFromTopic(topic)
            return "Unsubscribed from FCM topic: $topic"
        }
    }

    fun dispatchAlert(
        context: Context,
        settings: UserSettingsEntity,
        forceTest: Boolean = false
    ): FamilyAlertDispatchResult {
        val now = System.currentTimeMillis()
        val topic = FamilyAlertPolicy.sanitizeTopicName(settings.familyContactInfo)
        if (topic.isEmpty()) {
            return FamilyAlertDispatchResult.NotTriggered
        }

        if (!forceTest && !FamilyAlertPolicy.shouldDispatchFamilyAlert(
                consecutiveMissed = settings.consecutiveMissed,
                familyAlertEnabled = settings.familyAlertEnabled,
                threshold = settings.missedThreshold,
                pairCodeOrContact = settings.familyContactInfo,
                lastFamilyAlertMillis = settings.lastFamilyAlertTimestampMillis,
                nowMillis = now
            )
        ) {
            return FamilyAlertDispatchResult.NotTriggered
        }

        val relayUrl = settings.familyRelayUrl.trim()
        if (!FamilyAlertPolicy.isValidRelayUrl(relayUrl)) {
            NotificationHelper.showFamilyAlertNotification(
                context = context,
                title = "SpectaCare Family Alert Triggered",
                body = "${settings.familyMemberName.ifBlank { "Family member" }} alert threshold reached (${settings.consecutiveMissed} missed). Topic: $topic (local mode)."
            )
            return FamilyAlertDispatchResult.LocalThresholdReached(topic)
        }

        val payload = FamilyAlertPolicy.buildAlertJsonPayload(
            topic = topic,
            memberName = settings.familyMemberName,
            consecutiveMissed = settings.consecutiveMissed.coerceAtLeast(1),
            timestampMillis = now
        )

        return try {
            val connection = (URL(relayUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
            }
            val code = connection.responseCode
            connection.disconnect()
            if (code in 200..299) {
                FamilyAlertDispatchResult.DispatchedViaRelay(topic)
            } else {
                FamilyAlertDispatchResult.RelayFailed("HTTP $code from relay")
            }
        } catch (t: Throwable) {
            FamilyAlertDispatchResult.RelayFailed(t.localizedMessage ?: "Network error")
        }
    }
}
