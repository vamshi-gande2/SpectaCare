package com.spectacare.app.data.repository

import android.content.Context
import com.spectacare.app.data.local.ReminderLogDao
import com.spectacare.app.data.local.ReminderLogEntity
import com.spectacare.app.data.local.ReminderStatus
import com.spectacare.app.data.local.UserSettingsDao
import com.spectacare.app.data.local.UserSettingsEntity
import com.spectacare.app.domain.ReminderPolicy
import com.spectacare.app.notifications.FamilyAlertDispatchResult
import com.spectacare.app.notifications.FamilyAlertDispatcher
import com.spectacare.app.notifications.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Single source of truth coordinating Room persistence and WorkManager reminder scheduling.
 */
class SpectaCareRepository(
    private val context: Context,
    private val settingsDao: UserSettingsDao,
    private val logDao: ReminderLogDao
) {

    val settingsFlow: Flow<UserSettingsEntity> = settingsDao.observeSettings().map { saved ->
        saved ?: UserSettingsEntity()
    }

    val recentLogsFlow: Flow<List<ReminderLogEntity>> = logDao.observeRecentLogs(limit = 25)

    suspend fun getOrCreateSettings(): UserSettingsEntity {
        val existing = settingsDao.getSettingsOnce()
        if (existing != null) return existing
        val defaults = UserSettingsEntity()
        settingsDao.upsert(defaults)
        return defaults
    }

    suspend fun updateSettings(transform: (UserSettingsEntity) -> UserSettingsEntity) {
        val current = getOrCreateSettings()
        val updated = transform(current).let { candidate ->
            candidate.copy(
                intervalMinutes = ReminderPolicy.sanitizeIntervalMinutes(candidate.intervalMinutes),
                cooldownMinutes = ReminderPolicy.sanitizeCooldownMinutes(candidate.cooldownMinutes),
                missedThreshold = ReminderPolicy.sanitizeMissedThreshold(candidate.missedThreshold)
            )
        }
        settingsDao.upsert(updated)
        syncSchedule(updated)
    }

    suspend fun syncScheduleWithSavedSettings() {
        val settings = getOrCreateSettings()
        syncSchedule(settings)
    }

    private fun syncSchedule(settings: UserSettingsEntity) {
        if (settings.remindersEnabled) {
            ReminderScheduler.schedulePeriodic(context, settings.intervalMinutes)
        } else {
            ReminderScheduler.cancelPeriodic(context)
        }
    }

    fun triggerTestReminderNow() {
        ReminderScheduler.triggerImmediateTest(context)
    }

    fun scheduleSnoozeReminder(delayMinutes: Long = 10L) {
        ReminderScheduler.scheduleOneTimeSnooze(context, delayMinutes)
    }

    suspend fun recordReminderSent(isTestTrigger: Boolean, reason: String) {
        val now = System.currentTimeMillis()
        val current = getOrCreateSettings()
        val updatedMissed = if (isTestTrigger) {
            current.consecutiveMissed
        } else {
            ReminderPolicy.nextMissedStreak(current.consecutiveMissed, confirmedWearing = false)
        }
        val updatedSettings = current.copy(
            lastReminderTimestampMillis = now,
            consecutiveMissed = updatedMissed
        )
        settingsDao.upsert(updatedSettings)
        logDao.insert(
            ReminderLogEntity(
                timestampMillis = now,
                status = if (isTestTrigger) ReminderStatus.TEST_SENT else ReminderStatus.SENT,
                note = reason
            )
        )
        if (!isTestTrigger) {
            maybeDispatchFamilyAlert(updatedSettings, forceTest = false)
        }
    }

    suspend fun recordConfirmedWearing(sourceNote: String) {
        val now = System.currentTimeMillis()
        val current = getOrCreateSettings()
        settingsDao.upsert(
            current.copy(
                consecutiveMissed = ReminderPolicy.nextMissedStreak(
                    currentStreak = current.consecutiveMissed,
                    confirmedWearing = true
                )
            )
        )
        logDao.insert(
            ReminderLogEntity(
                timestampMillis = now,
                status = ReminderStatus.CONFIRMED_WEARING,
                note = sourceNote
            )
        )
    }

    suspend fun recordSnoozed(minutes: Long) {
        logDao.insert(
            ReminderLogEntity(
                timestampMillis = System.currentTimeMillis(),
                status = ReminderStatus.SNOOZED,
                note = "Snoozed for $minutes minutes"
            )
        )
    }

    suspend fun recordCheckMissed(reason: String) {
        val now = System.currentTimeMillis()
        val current = getOrCreateSettings()
        val updatedMissed = ReminderPolicy.nextMissedStreak(current.consecutiveMissed, confirmedWearing = false)
        val updatedSettings = current.copy(
            consecutiveMissed = updatedMissed,
            lastReminderTimestampMillis = now
        )
        settingsDao.upsert(updatedSettings)
        logDao.insert(
            ReminderLogEntity(
                timestampMillis = now,
                status = ReminderStatus.MISSED,
                note = reason
            )
        )
        maybeDispatchFamilyAlert(updatedSettings, forceTest = false)
    }

    suspend fun triggerTestFamilyAlert(): String {
        val current = getOrCreateSettings()
        return maybeDispatchFamilyAlert(current, forceTest = true)
    }

    private suspend fun maybeDispatchFamilyAlert(
        settings: UserSettingsEntity,
        forceTest: Boolean
    ): String {
        val result = withContext(Dispatchers.IO) {
            FamilyAlertDispatcher.dispatchAlert(context, settings, forceTest = forceTest)
        }
        val now = System.currentTimeMillis()
        return when (result) {
            FamilyAlertDispatchResult.NotTriggered -> "Threshold not reached or pair code missing."
            is FamilyAlertDispatchResult.DispatchedViaRelay -> {
                settingsDao.upsert(settings.copy(lastFamilyAlertTimestampMillis = now))
                logDao.insert(
                    ReminderLogEntity(
                        timestampMillis = now,
                        status = ReminderStatus.FAMILY_ALERT_SENT,
                        note = "Sent family alert to topic ${result.topic}"
                    )
                )
                "Family alert dispatched to ${result.topic}."
            }
            is FamilyAlertDispatchResult.LocalThresholdReached -> {
                settingsDao.upsert(settings.copy(lastFamilyAlertTimestampMillis = now))
                logDao.insert(
                    ReminderLogEntity(
                        timestampMillis = now,
                        status = ReminderStatus.FAMILY_ALERT_LOCAL,
                        note = "Local family alert triggered (${result.topic})"
                    )
                )
                "Family alert triggered locally for ${result.topic} (configure HTTPS FCM relay for remote push)."
            }
            is FamilyAlertDispatchResult.RelayFailed -> {
                logDao.insert(
                    ReminderLogEntity(
                        timestampMillis = now,
                        status = ReminderStatus.FAMILY_ALERT_LOCAL,
                        note = "Relay failed (${result.reason}); logged locally"
                    )
                )
                "Family alert relay error: ${result.reason}"
            }
        }
    }

    suspend fun clearLogs() {
        logDao.clearAll()
    }
}
