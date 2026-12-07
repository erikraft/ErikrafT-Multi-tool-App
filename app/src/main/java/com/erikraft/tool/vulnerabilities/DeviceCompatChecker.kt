package com.erikraft.tool.vulnerabilities

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Build
import androidx.core.content.ContextCompat

/** Result of a runtime compatibility probe. */
data class CompatStatus(
    val supported: Boolean,
    val title: String,
    val reason: String,
)

/**
 * Runtime capability checks shared by the Vulnerabilities screen. Every check is defensive:
 * missing hardware, disabled radios and API windows all resolve to an "Indisponível" state
 * instead of throwing.
 */
object DeviceCompatChecker {

    fun nfc(context: Context): CompatStatus {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull()
        return when {
            adapter == null -> CompatStatus(false, "NFC", "Este aparelho não possui hardware NFC.")
            !adapter.isEnabled -> CompatStatus(false, "NFC", "O NFC está desligado nas configurações.")
            else -> CompatStatus(true, "NFC", "Hardware NFC detectado e ativo.")
        }
    }

    @SuppressLint("MissingPermission")
    fun bluetooth(context: Context): CompatStatus {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = runCatching { manager?.adapter }.getOrNull()
        if (adapter == null) {
            return CompatStatus(false, "Bluetooth", "Este aparelho não possui Bluetooth.")
        }
        val enabled = runCatching { adapter.isEnabled }.getOrDefault(false)
        return if (enabled) {
            CompatStatus(true, "Bluetooth", "Bluetooth ativo e pronto para emparelhamento.")
        } else {
            CompatStatus(false, "Bluetooth", "O Bluetooth está desligado.")
        }
    }

    fun wifiDirect(context: Context): CompatStatus {
        val hasWifiDirect = context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)
        val hasWifi = context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)
        return when {
            hasWifiDirect -> CompatStatus(true, "Wi-Fi Direct", "Wi-Fi Direct disponível para transferência direta.")
            hasWifi -> CompatStatus(false, "Wi-Fi Direct", "Wi-Fi presente, mas sem suporte a Wi-Fi Direct.")
            else -> CompatStatus(false, "Wi-Fi Direct", "Este aparelho não possui Wi-Fi.")
        }
    }

    /** Android Beam was removed in Android 10 (API 29). */
    fun androidBeam(context: Context): CompatStatus {
        val nfc = nfc(context)
        return when {
            Build.VERSION.SDK_INT > Build.VERSION_CODES.P ->
                CompatStatus(false, "Android Beam", "Android Beam foi removido no Android 10 (API 29).")
            !nfc.supported -> CompatStatus(false, "Android Beam", nfc.reason)
            else -> CompatStatus(true, "Android Beam", "Beam disponível (NFC + Android 9 ou anterior).")
        }
    }

    /**
     * Quick Share lineage: Nearby Share (GMS) on API 29+ or Samsung Quick Share. The probe is
     * intentionally generous because OEM builds rename components; the send action will report
     * exactly which target accepted the payload in the live log.
     */
    fun quickShare(context: Context): CompatStatus {
        val bluetooth = bluetooth(context)
        val wifiDirect = wifiDirect(context)
        val hasGms = runCatching {
            context.packageManager.getPackageInfo("com.google.android.gms", 0)
        }.isSuccess
        val hasSamsungQuickShare = runCatching {
            context.packageManager.getPackageInfo("com.samsung.android.app.sharelive", 0)
        }.isSuccess
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O ->
                CompatStatus(false, "Quick Share", "Requer Android 8.0 (API 26) ou superior.")
            !bluetooth.supported ->
                CompatStatus(false, "Quick Share", "Bluetooth precisa estar ativo para negociar a transferência.")
            !wifiDirect.supported ->
                CompatStatus(false, "Quick Share", "Quick Share precisa de Wi-Fi Direct.")
            !hasGms && !hasSamsungQuickShare ->
                CompatStatus(false, "Quick Share", "Nem Google Nearby Share nem Samsung Quick Share foram encontrados.")
            else -> CompatStatus(
                true,
                "Quick Share",
                buildString {
                    append("Canal de transferência disponível")
                    if (hasGms) append(" · Google Nearby")
                    if (hasSamsungQuickShare) append(" · Samsung Quick Share")
                },
            )
        }
    }

    fun canReadNearbyDevices(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    fun canScanNearbyDevices(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED
}
