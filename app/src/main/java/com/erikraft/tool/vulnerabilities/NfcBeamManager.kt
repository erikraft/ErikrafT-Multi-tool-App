package com.erikraft.tool.vulnerabilities

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.os.Build
import androidx.core.content.FileProvider
import java.nio.charset.StandardCharsets

/**
 * Android Beam (CVE-2019-2114) helper. Beam was removed from Android 10, so every entry point
 * is guarded by both the NFC adapter probe and the API window.
 *
 * Text payloads travel as a single NDEF MIME record. Files (including APKs) travel through
 * [NfcAdapter.setBeamPushUris], which hands the peer a Bluetooth transfer of the content URI,
 * so file size is not limited by the NDEF frame.
 */
object NfcBeamManager {

    fun isSupported(context: Context): Boolean =
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            runCatching { NfcAdapter.getDefaultAdapter(context)?.isEnabled == true }.getOrDefault(false)

    @Suppress("DEPRECATION")
    fun enableBeam(activity: Activity, payload: SharePayload, log: (String) -> Unit): Boolean {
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
            val file = payload.file
            if (file != null) {
                val uri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.provider",
                    file,
                )
                pushBeamUris(adapter, arrayOf(uri), activity)
                log("Beam armado com ${payload.displayName ?: file.name} (${formatBytes(file.length())}, ${payload.mimeType}).")
            } else {
                val record = NdefRecord.createMime(
                    payload.mimeType,
                    payload.text.toByteArray(StandardCharsets.UTF_8),
                )
                pushNdefMessage(adapter, NdefMessage(record), activity)
                log("Beam armado com ${payload.text.length} caracteres de texto.")
            }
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
            pushBeamUris(adapter, null, activity)
            log("Beam desarmado.")
        }.onFailure { error ->
            log("Falha ao desarmar Beam: ${error.localizedMessage ?: error.javaClass.simpleName}")
        }
    }

    /**
     * [NfcAdapter.setNdefPushMessage] is deprecated and absent from recent SDK stubs, so the
     * call is resolved reflectively. It only ever succeeds on Android 9 or earlier.
     */
    @Suppress("DEPRECATION")
    private fun pushNdefMessage(adapter: NfcAdapter, message: NdefMessage?, activity: Activity) {
        val method = NfcAdapter::class.java.getMethod(
            "setNdefPushMessage",
            NdefMessage::class.java,
            Activity::class.java,
            IntArray::class.java,
        )
        method.invoke(adapter, message, activity, intArrayOf())
    }

    /**
     * [NfcAdapter.setBeamPushUris] is likewise deprecated; files use this path because a large
     * APK cannot fit in one NDEF record. Passing null clears the file beam.
     */
    @Suppress("DEPRECATION")
    private fun pushBeamUris(adapter: NfcAdapter, uris: Array<Uri>?, activity: Activity) {
        val method = NfcAdapter::class.java.getMethod(
            "setBeamPushUris",
            Array<Uri>::class.java,
            Activity::class.java,
        )
        method.invoke(adapter, uris, activity)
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
