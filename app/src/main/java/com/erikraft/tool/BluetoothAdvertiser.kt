package com.erikraft.tool

import android.bluetooth.BluetoothDevice
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.os.Build
import android.util.Log
import com.erikraft.tool.plugin.PluginBluetoothHooks
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Wraps the platform advertiser with the reliability fixes BLE spam needs on slower
 * controllers: all starts/stops are serialized through one lock (concurrent spammers used
 * to clobber each other with ADVERTISE_FAILED_ALREADY_STARTED), a stuck advertiser is
 * reclaimed before the next start, and start failures feed [BleSpamTuner] so the rotation
 * interval widens automatically only while the hardware is struggling.
 *
 * Each start uses its own [AdvertiseCallback] carrying an attempt id, so a callback that
 * fires late from a superseded attempt can never clear the active state of a newer one.
 */
class BluetoothAdvertiser {

    private val bluetoothAdapter = BluetoothHelper.bluetoothAdapter
    private val advertiser get() = try { bluetoothAdapter?.bluetoothLeAdvertiser } catch (_: SecurityException) { null }

    @Volatile private var legacyCallbackActive = false
    @Volatile private var extendedCallbackActive = false
    @Volatile var lastStartFailed = false
        private set
    @Volatile var lastErrorCode = -1
        private set

    private val legacyAttempt = AtomicInteger(0)
    private val extendedAttempt = AtomicInteger(0)
    @Volatile private var lastStartedLegacyCallback: AdvertiseCallback? = null
    private var extCallback: AdvertisingSetCallback? = null

    /**
     * Starts advertising [advertiseData]. Returns true when a start was submitted to the
     * controller. Kept source-compatible with previous callers (the return value is optional).
     */
    fun advertise(
        advertiseData: AdvertiseData,
        scanResponse: AdvertiseData? = null,
        forceLegacy: Boolean = false,
        connectable: Boolean = false
    ): Boolean {
        val pluginDecision = PluginBluetoothHooks.interceptAdvertising(
            advertiseData,
            scanResponse,
            JSONObject().put("source", "ble_spam"),
        )
        if (pluginDecision.skipNative) return false
        val effectiveData = pluginDecision.advertiseData
        val effectiveScanResponse = pluginDecision.scanResponse

        synchronized(LOCK) {
            // Clear any half-finished previous start so ALREADY_STARTED cannot be raised.
            stopExtendedQuiet()
            stopLegacyQuiet()
            if (!forceLegacy && Helper.canUseExtendedAdvertising() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                return advertiseExtended(effectiveData, connectable)
            }
            return advertiseLegacy(effectiveData, effectiveScanResponse, connectable)
        }
    }

    private fun advertiseLegacy(advertiseData: AdvertiseData, scanResponse: AdvertiseData?, connectable: Boolean): Boolean {
        val adv = advertiser ?: run {
            Helper.log("BluetoothLeAdvertiser is null")
            BleSpamTuner.onStartFailure(-1)
            return false
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(connectable)
            .setTimeout(0)
            .build()

        val attempt = legacyAttempt.incrementAndGet()
        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                if (legacyAttempt.get() != attempt) return // superseded attempt
                lastStartFailed = false
                lastErrorCode = -1
                legacyCallbackActive = true
                BleSpamTuner.onStartSuccess()
            }

            override fun onStartFailure(errorCode: Int) {
                if (legacyAttempt.get() != attempt) return // superseded attempt
                lastStartFailed = true
                lastErrorCode = errorCode
                legacyCallbackActive = false
                Helper.log("Advertising failed: $errorCode")
                BleSpamTuner.onStartFailure(errorCode)
                if (errorCode == AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED) {
                    // The controller is still holding a previous advertiser. Reclaim it here,
                    // separately from stopLegacyQuiet (this attempt already cleared its flag).
                    reclaimStuckAdvertiser()
                }
            }
        }
        lastStartedLegacyCallback = callback

        return try {
            adv.startAdvertising(settings, advertiseData, scanResponse, callback)
            legacyCallbackActive = true
            BleSpamRuntime.trackSentPackets()
            true
        } catch (e: Exception) {
            Helper.log("startAdvertising error: ${e.message}")
            lastStartFailed = true
            legacyCallbackActive = false
            BleSpamTuner.onStartFailure(-2)
            false
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun advertiseExtended(advertiseData: AdvertiseData, connectable: Boolean): Boolean {
        val adv = advertiser ?: run {
            Helper.log("BluetoothLeAdvertiser is null (extended)")
            BleSpamTuner.onStartFailure(-1)
            return false
        }

        val params = AdvertisingSetParameters.Builder()
            .setLegacyMode(false)
            .setInterval(AdvertisingSetParameters.INTERVAL_MIN)
            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
            .setConnectable(connectable)
            .setScannable(false)
            .setPrimaryPhy(BluetoothDevice.PHY_LE_1M)
            .setSecondaryPhy(BluetoothDevice.PHY_LE_1M)
            .build()

        val attempt = extendedAttempt.incrementAndGet()
        val callback = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(
                advertisingSet: android.bluetooth.le.AdvertisingSet?,
                txPower: Int,
                status: Int
            ) {
                if (extendedAttempt.get() != attempt) return // superseded attempt
                if (status == ADVERTISE_SUCCESS) {
                    Helper.log("Extended advertising started (tx=$txPower dBm)")
                    extendedCallbackActive = true
                    lastStartFailed = false
                    lastErrorCode = -1
                    BleSpamTuner.onStartSuccess()
                } else {
                    Helper.log("Extended advertising failed: $status")
                    lastStartFailed = true
                    lastErrorCode = status
                    BleSpamTuner.onStartFailure(status)
                    if (status == AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE) {
                        Helper.log("Data too large for extended advertising - falling back to legacy")
                        Helper.hardwareExtendedBroken = true
                    }
                    extendedCallbackActive = false
                    synchronized(LOCK) { advertiseLegacy(advertiseData, null, connectable) }
                }
            }
        }
        extCallback = callback

        return try {
            adv.startAdvertisingSet(params, advertiseData, null, null, null, callback)
            extendedCallbackActive = true
            BleSpamRuntime.trackSentPackets()
            true
        } catch (e: Exception) {
            Helper.log("startAdvertisingSet error: ${e.message}")
            extendedCallbackActive = false
            BleSpamTuner.onStartFailure(-2)
            advertiseLegacy(advertiseData, null, connectable)
        }
    }

    fun stopAdvertising() {
        val pluginDecision = PluginBluetoothHooks.action("bluetooth.advertising.stop", JSONObject().put("source", "ble_spam"))
        if (pluginDecision.cancelled) return
        synchronized(LOCK) {
            if (pluginDecision.handled) {
                extCallback = null
                extendedCallbackActive = false
                legacyCallbackActive = false
                return
            }
            stopExtendedQuiet()
            stopLegacyQuiet()
        }
    }

    private fun stopExtendedQuiet() {
        val callback = extCallback
        try {
            if (callback != null) advertiser?.stopAdvertisingSet(callback)
        } catch (error: SecurityException) {
            Log.w("BLESpam", "Advertising permission revoked", error)
        } catch (error: IllegalStateException) {
            Log.w("BLESpam", "Advertising set not in a stoppable state", error)
        } finally {
            extCallback = null
            extendedCallbackActive = false
        }
        if (callback != null) Helper.log("Extended advertising stopped")
    }

    private fun stopLegacyQuiet() {
        if (!legacyCallbackActive) return
        try {
            lastStartedLegacyCallback?.let { advertiser?.stopAdvertising(it) }
        } catch (error: SecurityException) {
            Log.w("BLESpam", "Advertising permission revoked", error)
        } catch (error: IllegalStateException) {
            Log.w("BLESpam", "Advertiser not in a stoppable state", error)
        } finally {
            legacyCallbackActive = false
        }
    }

    /**
     * Stops the callback of a previous attempt that the controller still reports as active.
     * Kept separate from [stopLegacyQuiet] because that helper only runs when this instance
     * believes it owns the advertiser, and a stuck advertiser can outlive that belief.
     */
    private fun reclaimStuckAdvertiser() {
        val callback = lastStartedLegacyCallback ?: return
        try {
            advertiser?.stopAdvertising(callback)
        } catch (error: SecurityException) {
            Log.w("BLESpam", "Advertising permission revoked", error)
        } catch (error: IllegalStateException) {
            Log.w("BLESpam", "Could not reclaim stuck advertiser", error)
        }
    }

    companion object {
        // One lock for every advertiser instance: the controller has a single advertising engine.
        private val LOCK = Any()
    }
}
