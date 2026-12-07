package com.erikraft.tool.vulnerabilities

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.os.Build
import java.nio.charset.StandardCharsets

/**
 * Android Beam (CVE-2019-2114) helper. Beam was removed from Android 10, so every entry point
 * is guarded by both the NFC adapter probe and the API window.
 */
object NfcBeamManager {

    fun isSupported(context: Context): Boolean =
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            runCatching { NfcAdapter.getDefaultAdapter(context)?.isEnabled == true }.getOrDefault(false)

    @Suppress("DEPRECATION")
    fun enableBeam(activity: Activity, payload: String, log: (String) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
            log("Beam indisponível: removido no Android 10+.")
            return false
        }
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull()
        if (adapter == null) {
            log("Beam indisponível: sem hardware NFC.")
            return false
        }
        if (!adapter.isEnabled) {
            log("Beam indisponível: NFC desligado.")
            return false
        }
        return runCatching {
            val record = NdefRecord.createMime(
                "text/plain",
                payload.toByteArray(StandardCharsets.UTF_8),
            )
            val message = NdefMessage(record)
            pushNdefMessage(adapter, message, activity)
            log("Beam armado com payload de ${payload.length} caracteres.")
            log("Aproxime o outro aparelho do ponto NFC para transferir.")
            true
        }.onFailure { error ->
            log("Falha ao armar Beam: ${error.localizedMessage ?: error.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun disableBeam(activity: Activity, log: (String) -> Unit) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching {
            pushNdefMessage(adapter, null, activity)
            log("Beam desarmado.")
        }.onFailure { error ->
            log("Falha ao desarmar Beam: ${error.localizedMessage ?: error.javaClass.simpleName}")
        }
    }

    /**
     * [NfcAdapter.setNdefPushMessage] is deprecated and absent from recent SDK stubs, so the
     * call is resolved reflectively. The platform signature takes a vararg of Activities
     * (`Activity[]`); it only ever succeeds on Android 9 or earlier.
     */
    @Suppress("DEPRECATION")
    private fun pushNdefMessage(adapter: NfcAdapter, message: NdefMessage?, activity: Activity) {
        val method = NfcAdapter::class.java.getMethod(
            "setNdefPushMessage",
            NdefMessage::class.java,
            Activity::class.java,
            Array<Activity>::class.java,
        )
        method.invoke(adapter, message, activity, emptyArray<Activity>())
    }
}

/** Walks the context chain until it finds the hosting Activity. */
fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
