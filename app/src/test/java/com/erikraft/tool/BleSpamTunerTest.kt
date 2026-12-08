package com.erikraft.tool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression coverage for the reviewed BLE spam tuning invariants:
 *
 *  - the interval the user selects is the floor,
 *  - failure backoff never shortens the current interval,
 *  - relaxation never drops [Helper.delay] below the selected interval,
 *  - disabling auto-tuning preserves the selected interval,
 *  - the interval is clamped to the supported 10..1000 ms range.
 *
 * Only the code paths that do not touch android.util.Log are exercised, so this runs as a
 * plain JVM unit test.
 */
class BleSpamTunerTest {

    @Test
    fun disablingAutoTunePreservesSelectedInterval() {
        BleSpamTuner.configure(400, false)
        assertEquals(400, Helper.delay)
        assertEquals(400, BleSpamTuner.effectiveDelay.value)

        // With auto-tuning off, start failures must not move the interval.
        repeat(5) { BleSpamTuner.onStartFailure(-2) }
        assertEquals(400, Helper.delay)
    }

    @Test
    fun selectedIntervalIsTheFloorForRelaxation() {
        BleSpamTuner.configure(20, true)
        BleSpamTuner.setUserDelay(700)
        assertTrue(Helper.delay >= 700)
        assertEquals(Helper.delay, BleSpamTuner.effectiveDelay.value)

        // Relaxation may only move toward the floor, never below it.
        repeat(200) { BleSpamTuner.onStartSuccess() }
        assertTrue(Helper.delay >= 700)
    }

    @Test
    fun failedStartsDoNotShortenTheInterval() {
        BleSpamTuner.configure(120, true)
        BleSpamTuner.setUserDelay(120)
        repeat(2) { BleSpamTuner.onStartFailure(-2) }
        assertTrue(Helper.delay >= 120)
    }

    @Test
    fun intervalIsClampedToTheSupportedRange() {
        BleSpamTuner.configure(5, false)
        assertEquals(10, Helper.delay)

        BleSpamTuner.configure(5000, false)
        assertEquals(1000, Helper.delay)

        BleSpamTuner.configure(20, true)
        BleSpamTuner.setUserDelay(5000)
        assertTrue(Helper.delay in 10..1000)
    }
}
