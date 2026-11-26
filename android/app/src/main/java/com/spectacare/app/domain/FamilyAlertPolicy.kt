package com.spectacare.app.domain

import java.util.Locale

/**
 * Pure Kotlin decision rules and payload builders for Phase 4 optional family alerts.
 */
object FamilyAlertPolicy {

    const val FAMILY_ALERT_COOLDOWN_MINUTES = 60

    fun sanitizeTopicName(pairCodeOrContact: String): String {
        val normalized = pairCodeOrContact
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9._~%-]+"), "-")
            .trim('-')
        return if (normalized.isEmpty()) {
            ""
        } else {
            "spectacare_family_$normalized"
        }
    }

    fun isValidRelayUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("https://", ignoreCase = true) && trimmed.length > 10
    }

    fun shouldDispatchFamilyAlert(
        consecutiveMissed: Int,
        familyAlertEnabled: Boolean,
        threshold: Int,
        pairCodeOrContact: String,
        lastFamilyAlertMillis: Long,
        nowMillis: Long,
        cooldownMinutes: Int = FAMILY_ALERT_COOLDOWN_MINUTES
    ): Boolean {
        if (!ReminderPolicy.hasReachedFamilyAlertThreshold(consecutiveMissed, familyAlertEnabled, threshold)) {
            return false
        }
        if (sanitizeTopicName(pairCodeOrContact).isEmpty()) {
            return false
        }
        if (lastFamilyAlertMillis <= 0L) return true
        val elapsed = nowMillis - lastFamilyAlertMillis
        if (elapsed < 0L) return true
        return elapsed >= cooldownMinutes * 60_000L
    }

    fun buildAlertJsonPayload(
        topic: String,
        memberName: String,
        consecutiveMissed: Int,
        timestampMillis: Long
    ): String {
        val safeName = escapeJson(memberName.ifBlank { "Family Member" })
        val safeTopic = escapeJson(topic)
        val safeMsg = escapeJson(
            "SpectaCare alert for $safeName: $consecutiveMissed consecutive spectacle reminders were missed."
        )
        return """
            {"topic":"$safeTopic","memberName":"$safeName","consecutiveMissed":$consecutiveMissed,"timestampMillis":$timestampMillis,"message":"$safeMsg"}
        """.trimIndent()
    }

    private fun escapeJson(input: String): String {
        return buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }
    }
}
