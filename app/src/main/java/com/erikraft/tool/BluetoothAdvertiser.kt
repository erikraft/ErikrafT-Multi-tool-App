package com.erikraft.tool

import android.Manifest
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

/**
 * Wraps the platform advertiser with the reliability fixes BLE spam needs on slower
 * controllers: all starts/stops are serialized through one lock (concurrent spammers used
 * to clobber each other with ADVERTISE_FAILED_ALREADY_STARTED), a stuck advertiser is
 * reclaimed before the next start, and start failures feed [BleSpamTuner] so the rotation
 * interval widens automatically only while the hardware is struggling.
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

    private var extCallback: AdvertisingSetCallback? = null

    private val advertiseCallback: AdvertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            lastStartFailed = false
            lastErrorCode = -1
            legacyCallbackActive = true
            BleSpamTuner.onStartSuccess()
        }

        override fun onStartFailure(errorCode: Int) {
            lastStartFailed = true
            lastErrorCode = errorCode
            legacyCallbackActive = false
            Helper.log("Advertising failed: $errorCode")
            BleSpamTuner.onStartFailure(errorCode)
            // A controller that reports ALREADY_STARTED is mid-teardown; reclaim it now so
            // the spammer's next advertise() call does not fail the same way.
            if (errorCode == AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED) {
                try {
                    advertiser?.stopAdvertising(advertiseCallback)
                } catch (error: SecurityException) {
                    Log.w("BLESpam", "Advertising permission revoked", error)
                }
            }
        }
    }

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
        return try {
            adv.startAdvertising(settings, advertiseData, scanResponse, advertiseCallback)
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

        extCallback = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(
                advertisingSet: android.bluetooth.le.AdvertisingSet?,
                txPower: Int,
                status: Int
            ) {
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

        return try {
            adv.startAdvertisingSet(params, advertiseData, null, null, null, extCallback)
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
        if (callback != null) {
            try {
                advertiser?.stopAdvertisingSet(callback)
            } catch (error: SecurityException) {
                Log.w("BLESpam", "Advertising permission revoked", error)
            }
            Helper.log("Extended advertising stopped")
        }
        extCallback = null
        extendedCallbackActive = false
    }

    private fun stopLegacyQuiet() {
        if (!legacyCallbackActive) return
        try {
            advertiser?.stopAdvertising(advertiseCallback)
        } catch (error: SecurityException) {
            Log.w("BLESpam", "Advertising permission revoked", error)
        }
        legacyCallbackActive = false
    }

    companion object {
        // One lock for every advertiser instance: the controller has a single advertising engine.
        private val LOCK = Any()
    }
}
