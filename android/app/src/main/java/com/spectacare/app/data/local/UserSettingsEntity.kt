package com.spectacare.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persists user-configurable reminder, cooldown, notification, and family-alert preferences.
 * Stored as a single row (id = 1) in Room so preferences survive app restarts and reboots.
 */
@Entity(tableName = "user_settings")
data class UserSettingsEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val remindersEnabled: Boolean = true,
    val intervalMinutes: Int = 30,
    val cooldownMinutes: Int = 10,
    val soundEnabled: Boolean = true,
    val familyAlertEnabled: Boolean = false,
    val familyMemberName: String = "",
    val familyContactInfo: String = "",
    val missedThreshold: Int = 3,
    val consecutiveMissed: Int = 0,
    val lastReminderTimestampMillis: Long = 0L,
    val appMonitorEnabled: Boolean = false,
    val monitoredAppPackagesCsv: String = "",
    val familyRelayUrl: String = "",
    val lastFamilyAlertTimestampMillis: Long = 0L,
    val familyCompanionMode: Boolean = false
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
