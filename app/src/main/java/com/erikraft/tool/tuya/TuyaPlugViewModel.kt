package com.erikraft.tool.tuya

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives the Tuya plug screen. Every Python call runs on [Dispatchers.IO] so the
 * Chaquopy interpreter never blocks the UI thread; results update the repository
 * state that the Compose screen observes.
 */
class TuyaPlugViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val idGenerator = AtomicLong(System.currentTimeMillis())

    val state: StateFlow<TuyaState>
        get() {
            TuyaPlugRepository.init(app)
            return TuyaPlugRepository.state
        }

    init {
        TuyaPlugRepository.init(app)
        TuyaPythonBridge.ensureStarted(app)
        TuyaScheduler.reschedule(app)
        refreshStatus()
    }

    fun saveConfig(deviceId: String, ip: String, localKey: String, version: String, port: Int) {
        TuyaPlugRepository.updateConfig(
            app,
            TuyaDeviceConfig(
                deviceId = deviceId.trim(),
                ip = ip.trim(),
                localKey = localKey.trim(),
                version = version,
                port = port.coerceIn(1, 65535),
            ),
        )
        refreshStatus()
    }

    fun refreshStatus() {
        TuyaPlugRepository.updateRuntime(app, busy = true, message = "Reading status…", error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { TuyaPlugRepository.readStatus(app) }
            applyResult(result, null)
        }
    }

    fun setPower(on: Boolean) {
        TuyaPlugRepository.updateRuntime(
            app,
            busy = true,
            message = if (on) "Turning on…" else "Turning off…",
            error = null,
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { TuyaPlugRepository.applyPower(app, on) }
            applyResult(result, on)
        }
    }

    fun toggle() = setPower(!state.value.isOn)

    fun setTimer(seconds: Int) {
        TuyaPlugRepository.updateRuntime(app, busy = true, message = "Setting timer…", error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { TuyaPlugRepository.setTimer(app, seconds) }
            applyResult(result, null)
        }
    }

    fun addSchedule(hour: Int, minute: Int, days: Set<Int>, turnOn: Boolean) {
        if (days.isEmpty()) return
        TuyaPlugRepository.upsertSchedule(
            app,
            TuyaSchedule(
                id = idGenerator.incrementAndGet(),
                hour = hour,
                minute = minute,
                days = days,
                turnOn = turnOn,
            ),
        )
    }

    fun updateSchedule(schedule: TuyaSchedule) = TuyaPlugRepository.upsertSchedule(app, schedule)

    fun deleteSchedule(id: Long) = TuyaPlugRepository.deleteSchedule(app, id)

    fun setScheduleEnabled(id: Long, enabled: Boolean) =
        TuyaPlugRepository.setScheduleEnabled(app, id, enabled)

    private fun applyResult(result: TuyaPythonBridge.Response, requested: Boolean?) {
        val power = if (result.ok) (requested ?: parsePower(result.dps)) else null
        TuyaPlugRepository.updateRuntime(
            app,
            isOn = power,
            powerKnown = if (result.ok) power != null else null,
            busy = false,
            message = if (result.ok) {
                if (power != null) (if (power) "Plug is on" else "Plug is off") else "Updated"
            } else {
                result.error ?: "Request failed"
            },
            error = result.error,
            dps = if (result.dps.isEmpty()) null else result.dps,
        )
    }

    private fun parsePower(dps: Map<String, Any?>): Boolean? = when (val value = dps["1"]) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> value.equals("true", ignoreCase = true) || value == "1"
        else -> null
    }
}
