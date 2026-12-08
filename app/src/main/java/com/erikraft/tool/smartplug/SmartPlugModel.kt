package com.erikraft.tool.smartplug

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.erikraft.tool.AppLocale
import com.erikraft.tool.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicBoolean

private const val PREFS = "smart_plug_prefs"
private const val KEY_STATE = "state_json"
private const val TAG = "SmartPlug"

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
    val powerKnown: Boolean = false,
    val lastChangedAt: Long = 0L,
    val lastSource: String = "manual",
    val schedules: List<PlugSchedule> = emptyList(),
    val connection: PlugConnection = PlugConnection(),
    val busy: Boolean = false,
    val message: String = "",
    val error: String? = null,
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
    private val commandInFlight = AtomicBoolean(false)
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

    fun updateConnection(context: Context, connection: PlugConnection) {
        synchronized(lock) {
            init(context)
            persist(
                _state.value.copy(
                    connection = connection,
                    busy = false,
                    message = AppLocale.getString(context, R.string.smart_plug_connection_saved),
                    error = null,
                    powerKnown = false,
                ),
            )
        }
        SmartPlugScheduler.reschedule(appContext)
    }

    fun updateRuntime(
        context: Context,
        isOn: Boolean? = null,
        powerKnown: Boolean? = null,
        busy: Boolean? = null,
        message: String? = null,
        error: String? = null,
    ) {
        synchronized(lock) {
            init(context)
            val current = _state.value
            persist(
                current.copy(
                    isOn = isOn ?: current.isOn,
                    powerKnown = powerKnown ?: current.powerKnown,
                    busy = busy ?: current.busy,
                    message = message ?: current.message,
                    error = error,
                ),
            )
        }
    }

    /**
     * Sends the relay command to the plug over the local Tuya protocol. Callers must be on a
     * background dispatcher; this blocks on a TCP round-trip.
     */
    fun setPower(context: Context, on: Boolean, source: String): PlugCommandResult {
        init(context)
        if (!commandInFlight.compareAndSet(false, true)) {
            return PlugCommandResult(false, error = AppLocale.getString(context, R.string.smart_plug_busy))
        }
        return try {
            val connection = _state.value.connection
            val validation = connection.validationError()
            if (validation != null) {
                updateRuntime(context, busy = false, message = AppLocale.getString(context, R.string.smart_plug_configure), error = validation)
                return PlugCommandResult(false, error = validation)
            }
            updateRuntime(context, busy = true, message = AppLocale.getString(context, if (on) R.string.smart_plug_connecting else R.string.smart_plug_disconnecting), error = null)
            val result = TuyaLocalClient.setPower(context, connection, on)
            if (result.ok) {
                recordPower(context, result.isOn ?: on, source)
            } else {
                updateRuntime(context, busy = false, message = AppLocale.getString(context, R.string.smart_plug_command_failed), error = result.error)
            }
            result
        } finally {
            commandInFlight.set(false)
        }
    }

    fun refreshStatus(context: Context): PlugCommandResult {
        init(context)
        if (!commandInFlight.compareAndSet(false, true)) {
            return PlugCommandResult(false, error = AppLocale.getString(context, R.string.smart_plug_busy))
        }
        return try {
            val connection = _state.value.connection
            val validation = connection.validationError()
            if (validation != null) {
                updateRuntime(context, busy = false, message = AppLocale.getString(context, R.string.smart_plug_configure), error = validation)
                return PlugCommandResult(false, error = validation)
            }
            updateRuntime(context, busy = true, message = AppLocale.getString(context, R.string.smart_plug_reading), error = null)
            val result = TuyaLocalClient.readStatus(context, connection)
            if (result.ok) {
                val power = result.isOn
                updateRuntime(
                    context,
                    isOn = power,
                    powerKnown = power != null,
                    busy = false,
                    message = when (power) {
                        true -> AppLocale.getString(context, R.string.smart_plug_power_on)
                        false -> AppLocale.getString(context, R.string.smart_plug_power_off)
                        null -> AppLocale.getString(context, R.string.smart_plug_status_no_power, connection.dp)
                    },
                    error = null,
                )
            } else {
                updateRuntime(context, busy = false, message = AppLocale.getString(context, R.string.smart_plug_no_response), error = result.error)
            }
            result
        } finally {
            commandInFlight.set(false)
        }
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

    internal fun schedules(context: Context): List<PlugSchedule> {
        init(context)
        return _state.value.schedules
    }

    private fun recordPower(context: Context, on: Boolean, source: String) {
        val next = synchronized(lock) {
            init(context)
            val updated = _state.value.copy(
                isOn = on,
                powerKnown = true,
                lastChangedAt = System.currentTimeMillis(),
                lastSource = source,
                busy = false,
                message = AppLocale.getString(context, if (source == "schedule") R.string.smart_plug_schedule_applied else R.string.smart_plug_command_applied),
                error = null,
            )
            persist(updated)
            updated
        }
        NotificationHelper.notifyStateChanged(appContext, next)
    }

    private fun persist(value: SmartPlugState) {
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val json = JSONObject()
            .put("isOn", value.isOn)
            .put("powerKnown", value.powerKnown)
            .put("lastChangedAt", value.lastChangedAt)
            .put("lastSource", value.lastSource)
            .put(
                "connection",
                JSONObject()
                    .put("deviceId", value.connection.deviceId)
                    .put("ip", value.connection.ip)
                    .put("localKey", value.connection.localKey)
                    .put("version", value.connection.version)
                    .put("port", value.connection.port)
                    .put("dp", value.connection.dp),
            )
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
            val connectionJson = json.optJSONObject("connection") ?: JSONObject()
            SmartPlugState(
                isOn = json.optBoolean("isOn", false),
                powerKnown = json.optBoolean("powerKnown", false),
                lastChangedAt = json.optLong("lastChangedAt", 0L),
                lastSource = json.optString("lastSource", "manual"),
                schedules = schedules,
                connection = PlugConnection(
                    deviceId = connectionJson.optString("deviceId"),
                    ip = connectionJson.optString("ip"),
                    localKey = connectionJson.optString("localKey"),
                    version = connectionJson.optString("version", "3.3"),
                    port = connectionJson.optInt("port", 6668),
                    dp = connectionJson.optInt("dp", 1),
                ),
            )
        }.getOrElse { SmartPlugState() }
    }
}

/** Fires when the AlarmManager schedule for a plug event expires. */
class SmartPlugAlarmReceiver : BroadcastReceiver() {    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getLongExtra(EXTRA_SCHEDULE_ID, -1L)
        val turnOn = intent.getBooleanExtra(EXTRA_TURN_ON, false)
        val pendingResult = goAsync()
        Thread {
            try {
                SmartPlugRepository.init(context)
                val schedule = SmartPlugRepository.schedules(context).firstOrNull { it.id == scheduleId }
                if (schedule != null && schedule.enabled) {
                    val result = SmartPlugRepository.setPower(context, turnOn, "schedule")
                    if (!result.ok) {
                        Log.w(TAG, "Scheduled power change failed: ${result.error}")
                    }
                }
            } catch (error: Throwable) {
                Log.w(TAG, "Scheduled power change crashed: ${error.message}")
            } finally {
                runCatching { SmartPlugScheduler.reschedule(context) }
                pendingResult.finish()
            }
        }.start()
    }

    companion object {
        const val EXTRA_SCHEDULE_ID = "schedule_id"
        const val EXTRA_TURN_ON = "turn_on"
    }
}

/** Re-arms weekly alarms after a reboot or app update; AlarmManager forgets them otherwise. */
class SmartPlugBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                SmartPlugRepository.init(context)
                SmartPlugScheduler.reschedule(context)
            }
        }
    }
}

object SmartPlugScheduler {
    private const val KEY_SCHEDULED_IDS = "scheduled_alarm_ids"

    fun reschedule(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        SmartPlugRepository.init(app)
        val schedules = SmartPlugRepository.state.value.schedules
        val now = ZonedDateTime.now()
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        // Cancel alarms registered by the previous run first. This includes schedules that were
        // deleted or disabled, which no longer appear in [schedules].
        prefs.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .forEach { id ->
                pendingIntent(app, id, null, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                    ?.let {
                        alarmManager.cancel(it)
                        it.cancel()
                    }
            }

        val armed = mutableSetOf<String>()
        schedules.filter { it.enabled }.forEach { schedule ->
            val trigger = nextTrigger(schedule, now) ?: return@forEach
            val pending = pendingIntent(
                app,
                schedule.id,
                schedule.turnOn,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ) ?: return@forEach
            val scheduled = runCatching {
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
            }.onFailure { Log.w(TAG, "Could not schedule plug event", it) }.isSuccess
            if (scheduled) armed += schedule.id.toString()
        }
        prefs.edit().putStringSet(KEY_SCHEDULED_IDS, armed).apply()
    }

    private fun pendingIntent(
        app: Context,
        scheduleId: Long,
        turnOn: Boolean?,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(app, SmartPlugAlarmReceiver::class.java).apply {
            data = Uri.parse("erikraft://smartplug/schedule/$scheduleId")
            if (turnOn != null) {
                putExtra(SmartPlugAlarmReceiver.EXTRA_SCHEDULE_ID, scheduleId)
                putExtra(SmartPlugAlarmReceiver.EXTRA_TURN_ON, turnOn)
            }
        }
        return PendingIntent.getBroadcast(
            app,
            requestCode(scheduleId),
            intent,
            flags,
        )
    }

    private fun requestCode(scheduleId: Long): Int =
        (scheduleId and 0x7FFFFFFF).toInt()
}
