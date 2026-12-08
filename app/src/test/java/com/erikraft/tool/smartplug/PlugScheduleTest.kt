package com.erikraft.tool.smartplug

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure scheduling/validation checks, no Android runtime required. */
class PlugScheduleTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun triggerLaterTodayUsesTheSameDay() {
        val schedule = PlugSchedule(
            id = 1,
            hour = 8,
            minute = 0,
            days = setOf(1),
            turnOn = true,
        )
        val mondayMorning = ZonedDateTime.of(2026, 12, 7, 7, 0, 0, 0, zone)

        val trigger = nextTrigger(schedule, mondayMorning)

        assertEquals(ZonedDateTime.of(2026, 12, 7, 8, 0, 0, 0, zone), trigger)
    }

    @Test
    fun triggerAfterTodayWrapsToTheNextWeek() {
        val schedule = PlugSchedule(
            id = 2,
            hour = 8,
            minute = 0,
            days = setOf(1),
            turnOn = false,
        )
        val mondayEvening = ZonedDateTime.of(2026, 12, 7, 9, 30, 0, 0, zone)

        val trigger = nextTrigger(schedule, mondayEvening)

        assertEquals(ZonedDateTime.of(2026, 12, 14, 8, 0, 0, 0, zone), trigger)
    }

    @Test
    fun scheduleWithoutDaysNeverTriggers() {
        val schedule = PlugSchedule(
            id = 3,
            hour = 8,
            minute = 0,
            days = emptySet(),
            turnOn = true,
        )

        assertNull(nextTrigger(schedule, ZonedDateTime.of(2026, 12, 7, 7, 0, 0, 0, zone)))
    }

    @Test
    fun validationRejectsIncompleteConfiguration() {
        val empty = PlugConnection()
        assertTrue(empty.validationError() != null)
        assertTrue(!empty.isComplete)
    }

    @Test
    fun validationAcceptsACompleteConfiguration() {
        val connection = PlugConnection(
            deviceId = "bf1234567890abcdef",
            ip = "192.168.1.50",
            localKey = "0123456789abcdef",
            port = 6668,
            dp = 1,
        )

        assertNull(connection.validationError())
        assertTrue(connection.isComplete)
    }

    @Test
    fun validationRejectsShortKeyAndBadIp() {
        val connection = PlugConnection(
            deviceId = "id",
            ip = "999.1.1.1",
            localKey = "short",
        )

        assertTrue(connection.validationError() != null)
    }
}
