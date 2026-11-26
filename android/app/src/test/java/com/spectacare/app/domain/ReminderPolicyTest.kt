package com.spectacare.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPolicyTest {

    @Test
    fun `test trigger bypasses cooldown and disabled state`() {
        val result = ReminderPolicy.shouldTriggerReminder(
            nowMillis = 1_000_000L,
            lastReminderMillis = 999_000L,
            cooldownMinutes = 30,
            remindersEnabled = false,
            isTestTrigger = true
        )
        assertTrue(result)
    }

    @Test
    fun `scheduled reminder respects cooldown window`() {
        val tenMinutesMillis = 10 * 60_000L
        val now = 2_000_000L
        val fiveMinutesAgo = now - (5 * 60_000L)

        assertFalse(
            ReminderPolicy.shouldTriggerReminder(
                nowMillis = now,
                lastReminderMillis = fiveMinutesAgo,
                cooldownMinutes = 10,
                remindersEnabled = true,
                isTestTrigger = false
            )
        )

        assertTrue(
            ReminderPolicy.shouldTriggerReminder(
                nowMillis = now,
                lastReminderMillis = now - tenMinutesMillis,
                cooldownMinutes = 10,
                remindersEnabled = true,
                isTestTrigger = false
            )
        )
    }

    @Test
    fun `confirming spectacles resets missed streak`() {
        assertEquals(3, ReminderPolicy.nextMissedStreak(2, confirmedWearing = false))
        assertEquals(0, ReminderPolicy.nextMissedStreak(3, confirmedWearing = true))
    }

    @Test
    fun `workmanager interval cannot go below 15 minutes`() {
        assertEquals(15, ReminderPolicy.sanitizeIntervalMinutes(5))
        assertEquals(30, ReminderPolicy.sanitizeIntervalMinutes(30))
    }

    @Test
    fun `family alert triggers only when enabled and threshold met`() {
        assertFalse(
            ReminderPolicy.hasReachedFamilyAlertThreshold(
                consecutiveMissed = 5,
                familyAlertEnabled = false,
                threshold = 3
            )
        )
        assertTrue(
            ReminderPolicy.hasReachedFamilyAlertThreshold(
                consecutiveMissed = 3,
                familyAlertEnabled = true,
                threshold = 3
            )
        )
    }

    @Test
    fun `monitored package csv parses and toggles cleanly`() {
        val added = ReminderPolicy.togglePackageInCsv("", "com.google.android.youtube")
        assertEquals("com.google.android.youtube", added)

        val addedTwo = ReminderPolicy.togglePackageInCsv(added, "com.whatsapp")
        assertEquals(setOf("com.google.android.youtube", "com.whatsapp"), ReminderPolicy.parseMonitoredPackages(addedTwo))

        val removed = ReminderPolicy.togglePackageInCsv(addedTwo, "com.google.android.youtube")
        assertEquals("com.whatsapp", removed)
    }
}
