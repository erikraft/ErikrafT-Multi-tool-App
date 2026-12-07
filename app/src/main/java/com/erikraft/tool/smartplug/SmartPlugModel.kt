package com.erikraft.tool.smartplug

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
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
    /** schedule id → epoch millis of the currently armed (undelivered) occurrence. */
    val pendingTriggers: Map<Long, Long> = emptyMap(),
) {
    val nextSchedule: PlugSchedule?
        get() = nextScheduleAt(ZonedDateTime.now())

    fun nextScheduleAt(now: ZonedDateTime): PlugSchedule? = schedules
        .filter { it.enabled && it.days.isNotEmpty() }
        .mapNotNull { schedule -> nextTrigger(schedule, now)?.let { schedule to it } }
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
            // Any edit invalidates the stored occurrence for that schedule so it is recomputed.
            val pending = _state.value.pendingTriggers - schedule.id
            persist(_state.value.copy(schedules = schedules.sortedBy { it.hour * 60 + it.minute }, pendingTriggers = pending))
        }
        SmartPlugScheduler.reschedule(appContext)
    }

    fun deleteSchedule(context: Context, id: Long) {
        synchronized(lock) {
            init(context)
            persist(
                _state.value.copy(
                    schedules = _state.value.schedules.filterNot { it.id == id },
                    pendingTriggers = _state.value.pendingTriggers - id,
                ),
            )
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
                    pendingTriggers = if (enabled) _state.value.pendingTriggers else _state.value.pendingTriggers - id,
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

    /** Stores the currently armed occurrence per schedule. */
    internal fun setPendingTriggers(context: Context, pending: Map<Long, Long>) {
        synchronized(lock) {
            init(context)
            if (_state.value.pendingTriggers == pending) return
            persist(_state.value.copy(pendingTriggers = pending))
        }
    }

    /** Marks one schedule's occurrence as delivered so the next call advances it. */
    internal fun clearPendingTrigger(context: Context, id: Long) {
        synchronized(lock) {
            init(context)
            if (id !in _state.value.pendingTriggers) return
            persist(_state.value.copy(pendingTriggers = _state.value.pendingTriggers - id))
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
            .put(
                "pendingTriggers",
                JSONObject().apply {
                    value.pendingTriggers.forEach { (id, trigger) -> put(id.toString(), trigger) }
                },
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
            val pendingJson = json.optJSONObject("pendingTriggers") ?: JSONObject()
            val pending = buildMap {
                pendingJson.keys().forEach { key ->
                    key.toLongOrNull()?.let { id -> put(id, pendingJson.optLong(key)) }
                }
            }
            SmartPlugState(
                isOn = json.optBoolean("isOn", false),
                lastChangedAt = json.optLong("lastChangedAt", 0L),
                lastSource = json.optString("lastSource", "manual"),
                schedules = schedules,
                pendingTriggers = pending,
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
        // The occurrence was delivered: advance before recomputing the next one.
        SmartPlugRepository.clearPendingTrigger(context, scheduleId)
        SmartPlugScheduler.reschedule(context)
    }

    companion object {
        const val EXTRA_SCHEDULE_ID = "schedule_id"
        const val EXTRA_TURN_ON = "turn_on"
    }
}

/** Rearms every saved schedule after a reboot; AlarmManager drops alarms across restarts. */
class SmartPlugBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        SmartPlugRepository.init(context)
        SmartPlugScheduler.reschedule(context)
    }
}

object SmartPlugScheduler {
    private const val TAG = "SmartPlugScheduler"

    /**
     * Recomputes and arms every enabled schedule. Idempotent: a stored, still-future occurrence
     * is preserved instead of being replaced, so saving another schedule or re-running recovery
     * never drops an undelivered event. When exact alarms are not permitted the Inexact fallback
     * keeps delivery working. Callers must trigger this independently of schedule edits — the
     * boot receiver and the Smart Plug screen resume both do, which is how a revoked
     * exact-alarm grant is recovered without relying on a revocation broadcast.
     */
    fun reschedule(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        SmartPlugRepository.init(app)
        val state = SmartPlugRepository.state.value
        val now = System.currentTimeMillis()

        val enabledIds = state.schedules.filter { it.enabled }.map { it.id }.toSet()
        (state.pendingTriggers.keys - enabledIds).forEach { id -> cancelAlarm(alarmManager, app, id) }
        state.schedules.filterNot { it.enabled }.forEach { schedule -> cancelAlarm(alarmManager, app, schedule.id) }

        val pending = state.pendingTriggers.toMutableMap()
        state.schedules.filter { it.enabled }.forEach { schedule ->
            val stored = pending[schedule.id]
            val trigger = if (stored != null && stored > now) {
                stored
            } else {
                nextTrigger(schedule, ZonedDateTime.now())?.toInstant()?.toEpochMilli()
            }
            if (trigger == null) {
                pending.remove(schedule.id)
            } else {
                armAlarm(alarmManager, app, schedule, trigger)
                pending[schedule.id] = trigger
            }
        }
        SmartPlugRepository.setPendingTriggers(app, pending)
    }

    private fun armAlarm(alarmManager: AlarmManager, app: Context, schedule: PlugSchedule, triggerMillis: Long) {
        val intent = alarmIntent(app, schedule.id).apply {
            putExtra(SmartPlugAlarmReceiver.EXTRA_SCHEDULE_ID, schedule.id)
            putExtra(SmartPlugAlarmReceiver.EXTRA_TURN_ON, schedule.turnOn)
        }
        val pending = PendingIntent.getBroadcast(
            app,
            requestCode(schedule.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (exactAllowed) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
            }
        }.onFailure { Log.w(TAG, "Could not schedule plug event", it) }
    }

    private fun cancelAlarm(alarmManager: AlarmManager, app: Context, scheduleId: Long) {
        val pending = PendingIntent.getBroadcast(
            app,
            requestCode(scheduleId),
            alarmIntent(app, scheduleId),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        runCatching { alarmManager.cancel(pending) }
        pending.cancel()
    }

    /** A stable identity: the data URI carries the schedule id so edits replace the same alarm. */
    private fun alarmIntent(app: Context, scheduleId: Long): Intent =
        Intent(app, SmartPlugAlarmReceiver::class.java).apply {
            data = Uri.parse("dolphy://smartplug/schedule/$scheduleId")
        }

    private fun requestCode(scheduleId: Long): Int = (scheduleId and 0x7FFFFFFF).toInt()
}
