package com.erikraft.tool.smartplug

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZonedDateTime

private const val PREFS = "smart_plug_prefs"
private const val KEY_STATE = "state_json"

/** A single weekly schedule for the smart plug. Days use ISO values: 1 = Monday … 7 = Sunday. */
data class PlugSchedule(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val days: Set<Int>,
    val turnOn: Boolean,
    val enabled: Boolean = true,
) {
    val timeLabel: String
        get() = "%02d:%02d".format(hour, minute)

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("hour", hour)
        .put("minute", minute)
        .put("days", JSONArray(days.sorted()))
        .put("turnOn", turnOn)
        .put("enabled", enabled)

    companion object {
        fun fromJson(json: JSONObject): PlugSchedule {
            val daysJson = json.optJSONArray("days") ?: JSONArray()
            val days = buildSet {
                for (i in 0 until daysJson.length()) add(daysJson.optInt(i))
            }
            return PlugSchedule(
                id = json.optLong("id", System.nanoTime()),
                hour = json.optInt("hour", 8).coerceIn(0, 23),
                minute = json.optInt("minute", 0).coerceIn(0, 59),
                days = days.filter { it in 1..7 }.toSet(),
                turnOn = json.optBoolean("turnOn", true),
                enabled = json.optBoolean("enabled", true),
            )
        }
    }
}

data class SmartPlugState(
    val isOn: Boolean = false,
    val lastChangedAt: Long = 0L,
    val lastSource: String = "manual",
    val schedules: List<PlugSchedule> = emptyList(),
) {
    val nextSchedule: PlugSchedule?
        get() = schedules
            .filter { it.enabled && it.days.isNotEmpty() }
            .mapNotNull { schedule -> nextTrigger(schedule, ZonedDateTime.now())?.let { schedule to it } }
            .minByOrNull { it.second }
            ?.first

    val activeSchedules: Int
        get() = schedules.count { it.enabled }
}

fun nextTrigger(schedule: PlugSchedule, now: ZonedDateTime): ZonedDateTime? {
    if (schedule.days.isEmpty()) return null
    val time = LocalTime.of(schedule.hour, schedule.minute)
    for (offset in 0..7) {
        val date = now.toLocalDate().plusDays(offset.toLong())
        if (date.dayOfWeek.value !in schedule.days) continue
        val candidate = ZonedDateTime.of(date, time, now.zone)
        if (candidate.isAfter(now)) return candidate
    }
    return null
}

object SmartPlugRepository {
    private val lock = Any()
    private var initialized = false
    private lateinit var appContext: Context
    private val _state = MutableStateFlow(SmartPlugState())
    val state: StateFlow<SmartPlugState> = _state.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            appContext = context.applicationContext
            initialized = true
            _state.value = load(appContext)
        }
    }

    fun setPower(context: Context, on: Boolean, source: String) {
        synchronized(lock) {
            init(context)
            val current = _state.value
            if (current.isOn == on) return
            val next = current.copy(
                isOn = on,
                lastChangedAt = System.currentTimeMillis(),
                lastSource = source,
            )
            persist(next)
            NotificationHelper.notifyStateChanged(appContext, next)
        }
    }

    fun toggle(context: Context) {
        setPower(context, !_state.value.isOn, "manual")
    }

    fun upsertSchedule(context: Context, schedule: PlugSchedule) {
        synchronized(lock) {
            init(context)
            val schedules = _state.value.schedules.toMutableList()
            val index = schedules.indexOfFirst { it.id == schedule.id }
            if (index >= 0) schedules[index] = schedule else schedules.add(schedule)
            persist(_state.value.copy(schedules = schedules.sortedBy { it.hour * 60 + it.minute }))
        }
        SmartPlugScheduler.reschedule(appContext)
    }

    fun deleteSchedule(context: Context, id: Long) {
        synchronized(lock) {
            init(context)
            persist(_state.value.copy(schedules = _state.value.schedules.filterNot { it.id == id }))
        }
        SmartPlugScheduler.reschedule(appContext)
    }

    fun setScheduleEnabled(context: Context, id: Long, enabled: Boolean) {
        synchronized(lock) {
            init(context)
            persist(
                _state.value.copy(
                    schedules = _state.value.schedules.map {
                        if (it.id == id) it.copy(enabled = enabled) else it
                    },
                ),
            )
        }
        SmartPlugScheduler.reschedule(appContext)
    }

    fun refresh(context: Context) {
        synchronized(lock) {
            init(context)
            _state.value = load(appContext)
        }
    }

    private fun persist(value: SmartPlugState) {
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = JSONObject()
            .put("isOn", value.isOn)
            .put("lastChangedAt", value.lastChangedAt)
            .put("lastSource", value.lastSource)
            .put(
                "schedules",
                JSONArray().apply { value.schedules.forEach { put(it.toJson()) } },
            )
        prefs.edit().putString(KEY_STATE, json.toString()).apply()
        _state.value = value
    }

    private fun load(context: Context): SmartPlugState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_STATE, null) ?: return SmartPlugState()
        return runCatching {
            val json = JSONObject(raw)
            val array = json.optJSONArray("schedules") ?: JSONArray()
            val schedules = buildList {
                for (i in 0 until array.length()) {
                    runCatching { PlugSchedule.fromJson(array.getJSONObject(i)) }
                        .getOrNull()
                        ?.let(::add)
                }
            }.sortedBy { it.hour * 60 + it.minute }
            SmartPlugState(
                isOn = json.optBoolean("isOn", false),
                lastChangedAt = json.optLong("lastChangedAt", 0L),
                lastSource = json.optString("lastSource", "manual"),
                schedules = schedules,
            )
        }.getOrElse { SmartPlugState() }
    }
}

/** Fires when the AlarmManager schedule for a plug event expires. */
class SmartPlugAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getLongExtra(EXTRA_SCHEDULE_ID, -1L)
        val turnOn = intent.getBooleanExtra(EXTRA_TURN_ON, false)
        SmartPlugRepository.init(context)
        val schedule = SmartPlugRepository.state.value.schedules.firstOrNull { it.id == scheduleId }
        if (schedule != null && schedule.enabled) {
            SmartPlugRepository.setPower(context, turnOn, "schedule")
        }
        SmartPlugScheduler.reschedule(context)
    }

    companion object {
        const val EXTRA_SCHEDULE_ID = "schedule_id"
        const val EXTRA_TURN_ON = "turn_on"
    }
}

object SmartPlugScheduler {
    private const val TAG = "SmartPlugScheduler"

    fun reschedule(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        SmartPlugRepository.init(app)
        val schedules = SmartPlugRepository.state.value.schedules.filter { it.enabled }
        val now = ZonedDateTime.now()

        schedules.forEach { schedule ->
            val trigger = nextTrigger(schedule, now) ?: return@forEach
            val intent = Intent(app, SmartPlugAlarmReceiver::class.java).apply {
                putExtra(SmartPlugAlarmReceiver.EXTRA_SCHEDULE_ID, schedule.id)
                putExtra(SmartPlugAlarmReceiver.EXTRA_TURN_ON, schedule.turnOn)
            }
            val pending = PendingIntent.getBroadcast(
                app,
                requestCode(schedule),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            runCatching {
                val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    alarmManager.canScheduleExactAlarms()
                if (exactAllowed) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        trigger.toInstant().toEpochMilli(),
                        pending,
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        trigger.toInstant().toEpochMilli(),
                        pending,
                    )
                }
            }.onFailure { Log.w(TAG, "Could not schedule plug event", it) }
        }
    }

    private fun requestCode(schedule: PlugSchedule): Int =
        ((schedule.id xor (schedule.hour * 60L + schedule.minute)) and 0x7FFFFFFF).toInt()
}
