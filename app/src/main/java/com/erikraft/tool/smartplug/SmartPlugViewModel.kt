package com.erikraft.tool.smartplug

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Drives the Smart Plug screen. Every command performs a real TCP round-trip to the plug over
 * the Tuya local protocol, so the work runs on [Dispatchers.IO] and the busy/error state comes
 * from the repository instead of being faked locally.
 */
class SmartPlugViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val idGenerator = AtomicLong(System.currentTimeMillis())

    val state: StateFlow<SmartPlugState>
        get() {
            SmartPlugRepository.init(app)
            return SmartPlugRepository.state
        }

    init {
        SmartPlugRepository.init(app)
        SmartPlugScheduler.reschedule(app)
        refreshStatus()
    }

    fun togglePower() {
        val next = !state.value.isOn
        setPower(next)
    }

    fun setPower(on: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                SmartPlugRepository.setPower(app, on, "manual")
            }
        }
    }

    fun refreshStatus() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                SmartPlugRepository.refreshStatus(app)
            }
        }
    }

    fun saveConnection(connection: PlugConnection) {
        SmartPlugRepository.updateConnection(app, connection)
    }

    fun addSchedule(hour: Int, minute: Int, days: Set<Int>, turnOn: Boolean) {
        if (days.isEmpty()) return
        SmartPlugRepository.upsertSchedule(
            app,
            PlugSchedule(
                id = idGenerator.incrementAndGet(),
                hour = hour,
                minute = minute,
                days = days,
                turnOn = turnOn,
            ),
        )
    }

    fun updateSchedule(schedule: PlugSchedule) = SmartPlugRepository.upsertSchedule(app, schedule)

    fun deleteSchedule(id: Long) = SmartPlugRepository.deleteSchedule(app, id)

    fun setScheduleEnabled(id: Long, enabled: Boolean) =
        SmartPlugRepository.setScheduleEnabled(app, id, enabled)

    fun refresh() = SmartPlugRepository.refresh(app)
}
