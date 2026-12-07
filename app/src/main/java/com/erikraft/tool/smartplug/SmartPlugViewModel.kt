package com.erikraft.tool.smartplug

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong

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
    }

    fun togglePower() = SmartPlugRepository.toggle(app)

    fun setPower(on: Boolean) = SmartPlugRepository.setPower(app, on, "manual")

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
