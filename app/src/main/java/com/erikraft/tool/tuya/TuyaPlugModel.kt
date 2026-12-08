package com.erikraft.tool.tuya

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.erikraft.tool.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

private const val PREFS = "tuya_plug_prefs"
private const val KEY_STATE = "tuya_state_json"
private const val TAG = "TuyaPlug"
private const val NOTIFICATION_CHANNEL = "tuya_plug_status"

/** Connection settings for one Tuya plug. The local key never leaves the device. */
data class TuyaDeviceConfig(
    val deviceId: String = "",
    val ip: String = "",
    val localKey: String = "",
    val version: String = "3.3",
    val port: Int = 6668,
) {
    val isComplete: Boolean
        get() = deviceId.isNotBlank() && ip.isNotBlank() && localKey.length == 16
}

/** A weekly schedule executed by the app and applied through DP 1. */
data class TuyaSchedule(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val days: Set<Int>,
    val turnOn: Boolean,
    val enabled: Boolean = true,
) {
    val timeLabel: String
        get() = "%02d:%02d".format(hour, minute)
}

data class TuyaState(
    val config: TuyaDeviceConfig = TuyaDeviceConfig(),
    val schedules: List<TuyaSchedule> = emptyList(),
    val isOn: Boolean = false,
    val powerKnown: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
    val lastError: String? = null,
    val dps: Map<String, Any?> = emptyMap(),
)

fun nextTuyaTrigger(schedule: TuyaSchedule, now: ZonedDateTime): ZonedDateTime? {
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

/** Chaquopy boundary over app/src/main/python/tuya_local.py. Failures become values. */
object TuyaPythonBridge {
    data class Response(val ok: Boolean, val dps: Map<String, Any?>, val error: String?)

    private fun module(): PyObject? =
        runCatching { Python.getInstance().getModule("tuya_local") }.getOrNull()

    fun ensureStarted(context: Context) {
        runCatching {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context.applicationContext))
            }
        }.onFailure { Log.w(TAG, "Python runtime unavailable: ${it.message}") }
    }

    fun request(context: Context, request: JSONObject): Response = runCatching {
        ensureStarted(context)
        val mod = module() ?: return Response(false, emptyMap(), "Python runtime is unavailable.")
        val raw = mod.callAttr("handle", request.toString()).toString()
        val json = JSONObject(raw)
        if (json.optBoolean("ok")) {
            Response(true, json.optJSONObject("dps").toMap(), null)
        } else {
            Response(false, emptyMap(), json.optString("error").ifBlank { "Tuya request failed." })
        }
    }.getOrElse { Response(false, emptyMap(), it.message ?: it.javaClass.simpleName) }

    fun deviceJson(config: TuyaDeviceConfig): JSONObject = JSONObject()
        .put("id", config.deviceId)
        .put("ip", config.ip)
        .put("key", config.localKey)
        .put("version", config.version)
        .put("port", config.port)

    private fun JSONObject?.toMap(): Map<String, Any?> {
        if (this == null) return emptyMap()
        val result = LinkedHashMap<String, Any?>()
        for (key in keys()) result[key] = get(key)
        return result
    }
}

object TuyaPlugRepository {
    private val lock = Any()
    private var initialized = false
    private lateinit var appContext: Context
    private val _state = MutableStateFlow(TuyaState())
    val state: StateFlow<TuyaState> = _state.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            appContext = context.applicationContext
            initialized = true
            _state.value = load()
        }
    }

    fun updateConfig(context: Context, config: TuyaDeviceConfig) {
        synchronized(lock) {
            init(context)
            _state.value = _state.value.copy(config = config)
            persist()
        }
        TuyaScheduler.reschedule(appContext)
    }

    fun updateRuntime(
        context: Context,
        isOn: Boolean? = null,
        powerKnown: Boolean? = null,
        busy: Boolean? = null,
        message: String? = null,
        error: String? = null,
        dps: Map<String, Any?>? = null,
    ) {
        synchronized(lock) {
            init(context)
            val current = _state.value
            _state.value = current.copy(
                isOn = isOn ?: current.isOn,
                powerKnown = powerKnown ?: current.powerKnown,
                busy = busy ?: current.busy,
                message = message ?: current.message,
                lastError = error,
                dps = dps ?: current.dps,
            )
        }
    }

    fun upsertSchedule(context: Context, schedule: TuyaSchedule) {
        synchronized(lock) {
            init(context)
            val list = _state.value.schedules.toMutableList()
            val index = list.indexOfFirst { it.id == schedule.id }
            if (index >= 0) list[index] = schedule else list.add(schedule)
            _state.value = _state.value.copy(schedules = list.sortedBy { it.hour * 60 + it.minute })
            persist()
        }
        TuyaScheduler.reschedule(appContext)
    }

    fun deleteSchedule(context: Context, id: Long) {
        synchronized(lock) {
            init(context)
            _state.value = _state.value.copy(schedules = _state.value.schedules.filterNot { it.id == id })
            persist()
        }
        TuyaScheduler.reschedule(appContext)
    }

    fun setScheduleEnabled(context: Context, id: Long, enabled: Boolean) {
        synchronized(lock) {
            init(context)
            _state.value = _state.value.copy(
                schedules = _state.value.schedules.map { if (it.id == id) it.copy(enabled = enabled) else it },
            )
            persist()
        }
        TuyaScheduler.reschedule(appContext)
    }

    fun applyPower(context: Context, on: Boolean, dp: Int = 1): TuyaPythonBridge.Response {
        init(context)
        val config = _state.value.config
        if (!config.isComplete) {
            return TuyaPythonBridge.Response(false, emptyMap(), "Configure the device ID, IP and local key first.")
        }
        val request = JSONObject()
            .put("action", if (on) "on" else "off")
            .put("device", TuyaPythonBridge.deviceJson(config).put("dp", dp))
        return TuyaPythonBridge.request(context, request)
    }

    fun readStatus(context: Context): TuyaPythonBridge.Response {
        init(context)
        val config = _state.value.config
        if (!config.isComplete) {
            return TuyaPythonBridge.Response(false, emptyMap(), "Configure the device ID, IP and local key first.")
        }
        val request = JSONObject()
            .put("action", "status")
            .put("device", TuyaPythonBridge.deviceJson(config))
        return TuyaPythonBridge.request(context, request)
    }

    fun setTimer(context: Context, seconds: Int, dp: Int = 9): TuyaPythonBridge.Response {
        init(context)
        val config = _state.value.config
        if (!config.isComplete) {
            return TuyaPythonBridge.Response(false, emptyMap(), "Configure the device ID, IP and local key first.")
        }
        val request = JSONObject()
            .put("action", "timer")
            .put("seconds", seconds)
            .put("device", TuyaPythonBridge.deviceJson(config).put("dp", dp))
        return TuyaPythonBridge.request(context, request)
    }

    internal fun config(context: Context): TuyaDeviceConfig {
        init(context)
        return _state.value.config
    }

    internal fun schedules(context: Context): List<TuyaSchedule> {
        init(context)
        return _state.value.schedules
    }

    private fun persist() {
        val value = _state.value
        val json = JSONObject()
            .put(
                "config",
                JSONObject()
                    .put("deviceId", value.config.deviceId)
                    .put("ip", value.config.ip)
                    .put("localKey", value.config.localKey)
                    .put("version", value.config.version)
                    .put("port", value.config.port),
            )
            .put(
                "schedules",
                JSONArray().apply {
                    value.schedules.forEach { schedule ->
                        put(
                            JSONObject()
                                .put("id", schedule.id)
                                .put("hour", schedule.hour)
                                .put("minute", schedule.minute)
                                .put("days", JSONArray(schedule.days.sorted()))
                                .put("turnOn", schedule.turnOn)
                                .put("enabled", schedule.enabled),
                        )
                    }
                },
            )
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_STATE, json.toString())
            .apply()
    }

    private fun load(): TuyaState {
        val raw = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_STATE, null)
            ?: return TuyaState()
        return runCatching {
            val json = JSONObject(raw)
            val configJson = json.optJSONObject("config") ?: JSONObject()
            val schedulesJson = json.optJSONArray("schedules") ?: JSONArray()
            val schedules = buildList {
                for (i in 0 until schedulesJson.length()) {
                    val item = schedulesJson.optJSONObject(i) ?: continue
                    val daysJson = item.optJSONArray("days") ?: JSONArray()
                    val days = buildSet { for (j in 0 until daysJson.length()) add(daysJson.optInt(j)) }
                    add(
                        TuyaSchedule(
                            id = item.optLong("id", System.nanoTime()),
                            hour = item.optInt("hour", 8).coerceIn(0, 23),
                            minute = item.optInt("minute", 0).coerceIn(0, 59),
                            days = days.filter { it in 1..7 }.toSet(),
                            turnOn = item.optBoolean("turnOn", true),
                            enabled = item.optBoolean("enabled", true),
                        ),
                    )
                }
            }.sortedBy { it.hour * 60 + it.minute }
            TuyaState(
                config = TuyaDeviceConfig(
                    deviceId = configJson.optString("deviceId"),
                    ip = configJson.optString("ip"),
                    localKey = configJson.optString("localKey"),
                    version = configJson.optString("version", "3.3"),
                    port = configJson.optInt("port", 6668),
                ),
                schedules = schedules,
            )
        }.getOrElse { TuyaState() }
    }
}

/** Fires a scheduled on/off through the Python bridge, then notifies. */
class TuyaAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getLongExtra(EXTRA_SCHEDULE_ID, -1L)
        val turnOn = intent.getBooleanExtra(EXTRA_TURN_ON, false)
        val pendingResult = goAsync()
        Thread {
            try {
                val schedule = TuyaPlugRepository.schedules(context).firstOrNull { it.id == scheduleId }
                if (schedule != null && schedule.enabled) {
                    val result = TuyaPlugRepository.applyPower(context, turnOn)
                    TuyaPlugRepository.updateRuntime(
                        context,
                        isOn = if (result.ok) turnOn else null,
                        powerKnown = if (result.ok) true else null,
                        message = if (result.ok) "Schedule ${schedule.timeLabel} applied" else (result.error ?: "Schedule failed"),
                        error = result.error,
                    )
                    notify(context, turnOn, result.ok, result.error)
                }
            } catch (error: Throwable) {
                Log.w(TAG, "Scheduled Tuya action failed: ${error.message}")
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    private fun notify(context: Context, on: Boolean, ok: Boolean, error: String?) {
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                manager.getNotificationChannel(NOTIFICATION_CHANNEL) == null
            ) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        NOTIFICATION_CHANNEL,
                        context.getString(R.string.tuya_notification_channel),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ),
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val text = if (ok) {
                context.getString(if (on) R.string.tuya_notification_on else R.string.tuya_notification_off)
            } else {
                error ?: context.getString(R.string.tuya_notification_failed)
            }
            val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.tuya_notification_title))
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val EXTRA_SCHEDULE_ID = "tuya_schedule_id"
        const val EXTRA_TURN_ON = "tuya_turn_on"
        private const val NOTIFICATION_ID = 7420
    }
}

object TuyaScheduler {
    fun reschedule(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        TuyaPlugRepository.init(app)
        val now = ZonedDateTime.now()
        TuyaPlugRepository.schedules(app).forEach { schedule ->
            val pending = pendingIntent(app, schedule.id, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pending != null) {
                alarmManager.cancel(pending)
                pending.cancel()
            }
            if (!schedule.enabled) return@forEach
            val trigger = nextTuyaTrigger(schedule, now) ?: return@forEach
            val intent = alarmIntent(app, schedule.id).apply {
                putExtra(TuyaAlarmReceiver.EXTRA_SCHEDULE_ID, schedule.id)
                putExtra(TuyaAlarmReceiver.EXTRA_TURN_ON, schedule.turnOn)
            }
            val fire = PendingIntent.getBroadcast(
                app,
                requestCode(schedule.id),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            runCatching {
                val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
                val at = trigger.toInstant().toEpochMilli()
                if (exactAllowed) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
                }
            }.onFailure { Log.w(TAG, "Could not schedule Tuya action", it) }
        }
    }

    private fun alarmIntent(app: Context, scheduleId: Long): Intent =
        Intent(app, TuyaAlarmReceiver::class.java).apply {
            data = Uri.parse("erikraft://tuya/schedule/$scheduleId")
        }

    private fun pendingIntent(app: Context, scheduleId: Long, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(app, requestCode(scheduleId), alarmIntent(app, scheduleId), flags)

    private fun requestCode(scheduleId: Long): Int = (scheduleId and 0x7FFFFFFF).toInt()
}
