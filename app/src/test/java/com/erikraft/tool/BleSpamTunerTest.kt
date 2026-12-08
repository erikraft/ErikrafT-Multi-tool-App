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
 * Every test seeds [Helper.delay] and the tuner explicitly so the result does not depend on
 * execution order. `android.util.Log` is stubbed to return defaults for unit tests (see
 * `testOptions` in app/build.gradle.kts), so the relaxation and backoff branches can log
 * without a mocked Android runtime.
 */
class BleSpamTunerTest {

    @Test
    fun disablingAutoTunePreservesSelectedInterval() {
        Helper.delay = 400
        BleSpamTuner.configure(400, false)
        assertEquals(400, Helper.delay)
        assertEquals(400, BleSpamTuner.effectiveDelay.value)

        // With auto-tuning off, start failures must not move the interval.
        repeat(5) { BleSpamTuner.onStartFailure(-2) }
        assertEquals(400, Helper.delay)
    }

    @Test
    fun selectedIntervalIsTheFloorForRelaxation() {
        // Start above the floor so relaxation has room to move and takes the logging path.
        Helper.delay = 1000
        BleSpamTuner.configure(20, true)
        BleSpamTuner.setUserDelay(700)
        assertEquals(1000, Helper.delay)

        // Relaxation may only move toward the floor, never below it.
        repeat(200) { BleSpamTuner.onStartSuccess() }
        assertEquals(700, Helper.delay)
    }

    @Test
    fun failedStartsDoNotShortenTheInterval() {
        // Three failures are needed to trigger backoff; start above the 120 floor so a
        // shortening change would be visible.
        Helper.delay = 700
        BleSpamTuner.configure(120, true)
        BleSpamTuner.setUserDelay(120)
        val before = Helper.delay
        assertEquals(700, before)

        repeat(3) { BleSpamTuner.onStartFailure(-2) }
        assertTrue(Helper.delay >= before)
    }

    @Test
    fun intervalIsClampedToTheSupportedRange() {
        Helper.delay = 20
        BleSpamTuner.configure(5, false)
        assertEquals(10, Helper.delay)

        BleSpamTuner.configure(5000, false)
        assertEquals(1000, Helper.delay)

        BleSpamTuner.configure(20, true)
        BleSpamTuner.setUserDelay(5000)
        assertTrue(Helper.delay in 10..1000)
    }
}
