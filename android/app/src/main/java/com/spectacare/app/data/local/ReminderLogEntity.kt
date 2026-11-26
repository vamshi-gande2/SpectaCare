package com.spectacare.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local audit log of reminder events and user responses.
 * No camera frames or personal images are ever stored.
 */
@Entity(tableName = "reminder_logs")
data class ReminderLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long,
    val status: String,
    val note: String
)

object ReminderStatus {
    const val SENT = "SENT"
    const val TEST_SENT = "TEST_SENT"
    const val CONFIRMED_WEARING = "CONFIRMED_WEARING"
    const val SNOOZED = "SNOOZED"
    const val MISSED = "MISSED"
    const val FAMILY_ALERT_SENT = "FAMILY_ALERT_SENT"
    const val FAMILY_ALERT_LOCAL = "FAMILY_ALERT_LOCAL"
}
