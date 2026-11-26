package com.spectacare.app.domain

import kotlin.math.max

/**
 * Pure Kotlin decision rules for SpectaCare reminders, cooldowns, and missed-streak tracking.
 * Keeping this independent of Android Context makes it fast and reliable to unit-test on the JVM.
 */
object ReminderPolicy {

    const val MIN_WORKMANAGER_INTERVAL_MINUTES = 15

    fun sanitizeIntervalMinutes(minutes: Int): Int {
        // Android WorkManager enforces a minimum 15-minute repeat interval for periodic tasks.
        return max(minutes, MIN_WORKMANAGER_INTERVAL_MINUTES)
    }

    fun sanitizeCooldownMinutes(minutes: Int): Int {
        return minutes.coerceIn(1, 120)
    }

    fun sanitizeMissedThreshold(threshold: Int): Int {
        return threshold.coerceIn(1, 10)
    }

    /**
     * Returns true when a reminder notification is allowed to fire.
     * Test triggers bypass the cooldown window so the user can verify notifications immediately.
     */
    fun shouldTriggerReminder(
        nowMillis: Long,
        lastReminderMillis: Long,
        cooldownMinutes: Int,
        remindersEnabled: Boolean,
        isTestTrigger: Boolean
    ): Boolean {
        if (isTestTrigger) return true
        if (!remindersEnabled) return false
        if (lastReminderMillis <= 0L) return true

        val elapsedMillis = nowMillis - lastReminderMillis
        if (elapsedMillis < 0L) return true

        val cooldownMillis = sanitizeCooldownMinutes(cooldownMinutes) * 60_000L
        return elapsedMillis >= cooldownMillis
    }

    /**
     * Computes the updated consecutive missed-reminder counter.
     * Confirming spectacles are worn resets the streak to 0.
     */
    fun nextMissedStreak(currentStreak: Int, confirmedWearing: Boolean): Int {
        return if (confirmedWearing) 0 else (currentStreak + 1)
    }

    /**
     * Determines whether the family alert threshold has been reached (used in Phase 4 FCM).
     */
    fun hasReachedFamilyAlertThreshold(
        consecutiveMissed: Int,
        familyAlertEnabled: Boolean,
        threshold: Int
    ): Boolean {
        if (!familyAlertEnabled) return false
        return consecutiveMissed >= sanitizeMissedThreshold(threshold)
    }

    fun parseMonitoredPackages(csv: String): Set<String> {
        return csv.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun togglePackageInCsv(csv: String, packageName: String): String {
        val trimmed = packageName.trim()
        if (trimmed.isEmpty()) return csv
        val current = parseMonitoredPackages(csv).toMutableSet()
        if (!current.add(trimmed)) {
            current.remove(trimmed)
        }
        return current.sorted().joinToString(",")
    }
}
