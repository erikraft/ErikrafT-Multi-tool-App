package com.erikraft.tool.smartplug

import android.content.Context
import android.util.Log
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONObject

/**
 * Connection settings for one Tuya-compatible plug on the local network.
 *
 * The local key is the 16-character secret shown by the Tuya developer portal for the device;
 * it never leaves the phone. [dp] is the data-point that carries the relay state (1 on most
 * plugs, occasionally 2 or 3 on multi-gang hardware).
 */
data class PlugConnection(
    val deviceId: String = "",
    val ip: String = "",
    val localKey: String = "",
    val version: String = "3.3",
    val port: Int = 6668,
    val dp: Int = 1,
) {
    val isComplete: Boolean
        get() = validationError() == null

    fun validationError(): String? {
        if (deviceId.isBlank()) return "Informe o device ID da tomada."
        if (!IPV4.matches(ip.trim())) return "Informe um IPv4 válido, por exemplo 192.168.1.50."
        if (localKey.length != 16) return "A local key precisa ter exatamente 16 caracteres."
        if (port !in 1..65535) return "A porta precisa estar entre 1 e 65535."
        if (dp !in 1..255) return "O data point precisa estar entre 1 e 255."
        if (version !in SUPPORTED_VERSIONS) return "Versão de protocolo não suportada."
        return null
    }

    companion object {
        val SUPPORTED_VERSIONS = listOf("3.1", "3.3")
        private val IPV4 = Regex("^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$")
    }
}

data class PlugCommandResult(
    val ok: Boolean,
    val isOn: Boolean? = null,
    val dps: Map<String, Any?> = emptyMap(),
    val error: String? = null,
)

/**
 * Chaquopy boundary over `app/src/main/python/tuya_local.py`.
 *
 * Every call returns a value: network and protocol failures become [PlugCommandResult.ok] =
 * false with the Python exception text, never an exception crossing into the UI coroutine.
 */
object TuyaLocalClient {
    private const val TAG = "TuyaLocal"
    private val startLock = Any()

    fun ensureStarted(context: Context) {
        synchronized(startLock) {
            runCatching {
                if (!Python.isStarted()) {
                    Python.start(AndroidPlatform(context.applicationContext))
                }
            }.onFailure { Log.w(TAG, "Python runtime unavailable: ${it.message}") }
        }
    }

    fun readStatus(context: Context, connection: PlugConnection): PlugCommandResult {
        val validation = connection.validationError()
        if (validation != null) return PlugCommandResult(false, error = validation)
        return request(context, connection, "status")
            .let { result ->
                if (result.ok) result.copy(isOn = parsePower(result.dps, connection.dp)) else result
            }
    }

    fun setPower(context: Context, connection: PlugConnection, on: Boolean): PlugCommandResult {
        val validation = connection.validationError()
        if (validation != null) return PlugCommandResult(false, error = validation)
        val command = request(context, connection, if (on) "on" else "off")
        if (!command.ok) return command
        // The device echoes the new state after the control frame; fall back to the request
        // value when a firmware returns an empty payload.
        return command.copy(isOn = parsePower(command.dps, connection.dp) ?: on)
    }

    private fun request(
        context: Context,
        connection: PlugConnection,
        action: String,
    ): PlugCommandResult = runCatching {
        ensureStarted(context)
        if (!Python.isStarted()) {
            return PlugCommandResult(false, error = "Runtime Python indisponível neste APK.")
        }
        val module = Python.getInstance().getModule("tuya_local")
        val payload = JSONObject()
            .put("action", action)
            .put(
                "device",
                JSONObject()
                    .put("id", connection.deviceId.trim())
                    .put("ip", connection.ip.trim())
                    .put("key", connection.localKey)
                    .put("version", connection.version)
                    .put("port", connection.port)
                    .put("dp", connection.dp),
            )
        val raw = module.callAttr("handle", payload.toString()).toString()
        val json = JSONObject(raw)
        if (json.optBoolean("ok")) {
            PlugCommandResult(
                ok = true,
                dps = json.optJSONObject("dps")?.toMap() ?: emptyMap(),
            )
        } else {
            PlugCommandResult(false, error = json.optString("error").ifBlank { "A tomada não respondeu." })
        }
    }.getOrElse { error ->
        PlugCommandResult(false, error = error.message ?: error.javaClass.simpleName)
    }

    fun parsePower(dps: Map<String, Any?>, dp: Int): Boolean? = when (val value = dps[dp.toString()]) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> when (value.lowercase()) {
            "true", "1", "on" -> true
            "false", "0", "off" -> false
            else -> null
        }
        else -> null
    }

    private fun JSONObject?.toMap(): Map<String, Any?> {
        if (this == null) return emptyMap()
        val result = LinkedHashMap<String, Any?>()
        for (key in keys()) result[key] = get(key)
        return result
    }
}
