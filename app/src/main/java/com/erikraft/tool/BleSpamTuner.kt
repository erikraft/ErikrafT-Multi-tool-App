package com.erikraft.tool

/**
 * Adaptive tuning for the BLE spam advertisers.
 *
 * Some phones reject advertising starts while the controller is still tearing down the
 * previous advertise (ADVERTISE_FAILED_ALREADY_STARTED / TOO_MANY_ADVERTISERS), which shows
 * up as "spam works, but takes a while to start". This watches the AdvertiseCallback result
 * and widens [Helper.delay] only while starts keep failing, then relaxes back toward the
 * user's configured interval once advertising is stable again.
 */
object BleSpamTuner {
    @Volatile
    var enabled: Boolean = true

    private const val MIN_DELAY = 8
    private const val MAX_DELAY = 400
    private const val FAILURES_BEFORE_BACKOFF = 3
    private const val SUCCESSES_BEFORE_RELAX = 60

    private var baseDelay = 20
    private var consecutiveFailures = 0
    private var consecutiveSuccesses = 0

    @Synchronized
    fun configure(base: Int, autoTune: Boolean) {
        enabled = autoTune
        baseDelay = base.coerceIn(MIN_DELAY, MAX_DELAY)
        consecutiveFailures = 0
        consecutiveSuccesses = 0
        if (!autoTune) Helper.delay = baseDelay
    }

    @Synchronized
    fun reset() {
        consecutiveFailures = 0
        consecutiveSuccesses = 0
    }

    @Synchronized
    fun onStartSuccess() {
        if (!enabled) return
        consecutiveFailures = 0
        consecutiveSuccesses++
        if (consecutiveSuccesses >= SUCCESSES_BEFORE_RELAX && Helper.delay > baseDelay) {
            consecutiveSuccesses = 0
            Helper.delay = (Helper.delay - step()).coerceAtLeast(baseDelay)
            Helper.log("BleSpamTuner: relaxando delay para ${Helper.delay}ms")
        }
    }

    @Synchronized
    fun onStartFailure(errorCode: Int) {
        if (!enabled) return
        consecutiveSuccesses = 0
        consecutiveFailures++
        if (consecutiveFailures >= FAILURES_BEFORE_BACKOFF) {
            consecutiveFailures = 0
            val next = (Helper.delay + step()).coerceAtMost(MAX_DELAY)
            if (next != Helper.delay) {
                Helper.delay = next
                Helper.log("BleSpamTuner: aumentando delay para ${next}ms (código=$errorCode)")
            }
        }
    }

    @Synchronized
    fun statusLine(): String =
        if (!enabled) "Ajuste automático desligado (delay fixo ${baseDelay}ms)"
        else "Ajuste automático ativo — delay atual ${Helper.delay}ms"

    private fun step(): Int = (Helper.delay / 2).coerceAtLeast(5)
}
