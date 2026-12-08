package com.erikraft.tool

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Adaptive tuning for the BLE spam advertisers.
 *
 * Some phones reject advertising starts while the controller is still tearing down the
 * previous advertise (ADVERTISE_FAILED_ALREADY_STARTED / TOO_MANY_ADVERTISERS), which shows
 * up as "spam works, but takes a while to start". This watches the AdvertiseCallback result
 * and widens [Helper.delay] only while starts keep failing, then relaxes back toward the
 * interval the user selected once advertising is stable again.
 *
 * The selected interval is the floor: backoff never shortens the interval, and relaxation
 * never goes below the user's choice. Disabling auto-tuning pins the interval to it.
 */
object BleSpamTuner {
    @Volatile
    var enabled: Boolean = true
        private set

    /** Supported interval range — matches the BLE spam slider ([BleSpamRuntime.setBleDelay]). */
    private const val MIN_DELAY = 10
    private const val MAX_DELAY = 1000
    private const val FAILURES_BEFORE_BACKOFF = 3
    private const val SUCCESSES_BEFORE_RELAX = 60

    private var baseDelay = 20
    private var consecutiveFailures = 0
    private var consecutiveSuccesses = 0

    private val _effectiveDelay = MutableStateFlow(20)

    /** Observable effective interval so the UI recomposes when backoff changes it. */
    val effectiveDelay: StateFlow<Int> = _effectiveDelay.asStateFlow()

    @Synchronized
    fun configure(base: Int, autoTune: Boolean) {
        enabled = autoTune
        baseDelay = base.coerceIn(MIN_DELAY, MAX_DELAY)
        consecutiveFailures = 0
        consecutiveSuccesses = 0
        if (!autoTune) Helper.delay = baseDelay
        if (Helper.delay < baseDelay) Helper.delay = baseDelay
        publish()
    }

    /** Keeps the tuner's floor in sync with the interval the user just selected. */
    @Synchronized
    fun setUserDelay(delay: Int) {
        baseDelay = delay.coerceIn(MIN_DELAY, MAX_DELAY)
        consecutiveFailures = 0
        consecutiveSuccesses = 0
        if (!enabled) Helper.delay = baseDelay
        if (Helper.delay < baseDelay) Helper.delay = baseDelay
        publish()
    }

    @Synchronized
    fun reset() {
        consecutiveFailures = 0
        consecutiveSuccesses = 0
    }

    @Synchronized
    fun onStartSuccess() {
        if (!enabled) {
            publish()
            return
        }
        consecutiveFailures = 0
        consecutiveSuccesses++
        if (consecutiveSuccesses >= SUCCESSES_BEFORE_RELAX && Helper.delay > baseDelay) {
            consecutiveSuccesses = 0
            Helper.delay = (Helper.delay - step()).coerceAtLeast(baseDelay)
            Helper.log("BleSpamTuner: relaxando delay para ${Helper.delay}ms")
        }
        publish()
    }

    @Synchronized
    fun onStartFailure(errorCode: Int) {
        if (!enabled) {
            publish()
            return
        }
        consecutiveSuccesses = 0
        consecutiveFailures++
        if (consecutiveFailures >= FAILURES_BEFORE_BACKOFF) {
            consecutiveFailures = 0
            // Backoff only ever widens the interval; it never shortens it.
            val next = (Helper.delay + step()).coerceAtMost(MAX_DELAY)
            if (next != Helper.delay) {
                Helper.delay = next
                Helper.log("BleSpamTuner: aumentando delay para ${Helper.delay}ms (código=$errorCode)")
            }
        }
        publish()
    }

    fun statusLine(): String = statusLine(_effectiveDelay.value)

    fun statusLine(delay: Int): String =
        if (!enabled) "Ajuste automático desligado (delay fixo ${baseDelay}ms)"
        else "Ajuste automático ativo — delay atual ${delay}ms"

    private fun step(): Int = (Helper.delay / 2).coerceAtLeast(5)

    private fun publish() {
        _effectiveDelay.value = Helper.delay
    }
}
