package com.spectacare.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyAlertPolicyTest {

    @Test
    fun `sanitizeTopicName normalizes pair codes for FCM topics`() {
        assertEquals("spectacare_family_vamshi-01", FamilyAlertPolicy.sanitizeTopicName("  Vamshi 01! "))
        assertEquals("", FamilyAlertPolicy.sanitizeTopicName("   "))
    }

    @Test
    fun `shouldDispatchFamilyAlert enforces threshold, contact, and 60-min cooldown`() {
        val now = 10_000_000L
        assertFalse(
            FamilyAlertPolicy.shouldDispatchFamilyAlert(
                consecutiveMissed = 2,
                familyAlertEnabled = true,
                threshold = 3,
                pairCodeOrContact = "mom-home",
                lastFamilyAlertMillis = 0L,
                nowMillis = now
            )
        )
        assertFalse(
            FamilyAlertPolicy.shouldDispatchFamilyAlert(
                consecutiveMissed = 3,
                familyAlertEnabled = true,
                threshold = 3,
                pairCodeOrContact = "mom-home",
                lastFamilyAlertMillis = now - (15 * 60_000L),
                nowMillis = now
            )
        )
        assertTrue(
            FamilyAlertPolicy.shouldDispatchFamilyAlert(
                consecutiveMissed = 3,
                familyAlertEnabled = true,
                threshold = 3,
                pairCodeOrContact = "mom-home",
                lastFamilyAlertMillis = now - (61 * 60_000L),
                nowMillis = now
            )
        )
    }

    @Test
    fun `buildAlertJsonPayload escapes quotes cleanly`() {
        val json = FamilyAlertPolicy.buildAlertJsonPayload(
            topic = "spectacare_family_home",
            memberName = "Alex \"A\"",
            consecutiveMissed = 3,
            timestampMillis = 12345L
        )
        assertTrue(json.contains("\"topic\":\"spectacare_family_home\""))
        assertTrue(json.contains("Alex \\\"A\\\""))
        assertTrue(json.contains("\"consecutiveMissed\":3"))
    }
}
