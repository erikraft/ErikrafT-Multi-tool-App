package com.erikraft.tool.whatsapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.erikraft.tool.MainActivity
import com.erikraft.tool.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

data class ArchivedMessage(
    val id: Long,
    val packageName: String,
    val sender: String,
    val text: String,
    val postTime: Long,
    val deleted: Boolean = false,
    val removed: Boolean = false,
    val mediaPath: String? = null,
    val kind: String = "text",
)

/**
 * Local archive fed by the notification listener and the media watcher. The store
 * is append-only and capped, so a long-running listener cannot grow without bound.
 */
object WhatsAppArchive {
    private const val PREFS = "whatsapp_archive"
    private const val KEY = "messages"
    private const val LIMIT = 500

    private val _messages = MutableStateFlow<List<ArchivedMessage>>(emptyList())
    val messages: StateFlow<List<ArchivedMessage>> = _messages.asStateFlow()

    private val deletionMarkers = listOf(
        "this message was deleted",
        "you deleted this message",
        "mensagem apagada",
        "você apagou esta mensagem",
        "esta mensagem foi apagada",
        "сообщение удалено",
        "вы удалили это сообщение",
    )

    @Synchronized
    fun init(context: Context) {
        if (_messages.value.isNotEmpty()) return
        _messages.value = read(context)
    }

    @Synchronized
    fun record(context: Context, packageName: String, sender: String, text: String, postTime: Long) {
        if (text.isBlank()) return
        init(context)
        val normalized = text.trim()
        if (deletionMarkers.any { normalized.lowercase(Locale.ROOT).contains(it) }) {
            markDeleted(context, packageName, sender)
            return
        }
        val current = _messages.value
        val duplicate = current.any {
            it.packageName == packageName && it.sender == sender && it.text == normalized && it.postTime == postTime
        }
        if (duplicate) return
        val entry = ArchivedMessage(
            id = System.nanoTime(),
            packageName = packageName,
            sender = sender,
            text = normalized,
            postTime = postTime,
        )
        _messages.value = (listOf(entry) + current).take(LIMIT)
        persist(context)
    }

    @Synchronized
    fun recordMedia(context: Context, packageName: String, file: File) {
        init(context)
        val entry = ArchivedMessage(
            id = System.nanoTime(),
            packageName = packageName,
            sender = packageName.substringAfterLast('.'),
            text = file.name,
            postTime = System.currentTimeMillis(),
            mediaPath = file.absolutePath,
            kind = "media",
        )
        _messages.value = (listOf(entry) + _messages.value).take(LIMIT)
        persist(context)
    }

    @Synchronized
    fun markDeleted(context: Context, packageName: String, sender: String) {
        init(context)
        val now = System.currentTimeMillis()
        _messages.value = _messages.value.map { entry ->
            if (entry.packageName == packageName && entry.sender == sender && now - entry.postTime < 24 * 60 * 60 * 1000L) {
                entry.copy(deleted = true)
            } else {
                entry
            }
        }
        persist(context)
    }

    @Synchronized
    fun markRemoved(context: Context, packageName: String, sender: String) {
        init(context)
        val newest = _messages.value.firstOrNull { it.packageName == packageName && it.sender == sender }
            ?: return
        _messages.value = _messages.value.map { entry ->
            if (entry.id == newest.id) entry.copy(removed = true) else entry
        }
        persist(context)
    }

    @Synchronized
    fun clear(context: Context) {
        _messages.value = emptyList()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private fun read(context: Context): List<ArchivedMessage> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val json = array.optJSONObject(index) ?: continue
                    add(
                        ArchivedMessage(
                            id = json.optLong("id"),
                            packageName = json.optString("packageName"),
                            sender = json.optString("sender"),
                            text = json.optString("text"),
                            postTime = json.optLong("postTime"),
                            deleted = json.optBoolean("deleted"),
                            removed = json.optBoolean("removed"),
                            mediaPath = json.optString("mediaPath").takeIf { it.isNotBlank() },
                            kind = json.optString("kind", "text"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(context: Context) {
        val array = JSONArray()
        _messages.value.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("packageName", entry.packageName)
                    .put("sender", entry.sender)
                    .put("text", entry.text)
                    .put("postTime", entry.postTime)
                    .put("deleted", entry.deleted)
                    .put("removed", entry.removed)
                    .put("mediaPath", entry.mediaPath ?: "")
                    .put("kind", entry.kind),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }
}

fun whatsAppPackages(): Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b")

class WhatsAppNotificationListener : android.service.notification.NotificationListenerService() {
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        val notification = sbn ?: return
        if (notification.packageName !in whatsAppPackages()) return
        val extras = notification.notification.extras
        val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = buildString {
            extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.let { append(it) }
            if (isEmpty()) {
                extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.let { append(it) }
            }
        }
        if (text.isBlank()) return
        WhatsAppArchive.record(
            context = applicationContext,
            packageName = notification.packageName,
            sender = title.ifBlank { notification.packageName },
            text = text,
            postTime = notification.postTime,
        )
    }

    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) {
        val notification = sbn ?: return
        if (notification.packageName !in whatsAppPackages()) return
        val title = notification.notification.extras
            .getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        WhatsAppArchive.markRemoved(applicationContext, notification.packageName, title)
    }
}

/**
 * Watches the WhatsApp media folders and copies each new file into app-private
 * storage before a "delete for me" can remove it from the public tree.
 */
class WhatsAppMediaWatcherService : Service() {
    private val observers = CopyOnWriteArrayList<FileObserver>()
    private val mediaMarkers = listOf(
        "WhatsApp Images",
        "WhatsApp Videos",
        "WhatsApp Voice Notes",
        "WhatsApp Audio",
        "WhatsApp Documents",
        "WhatsApp Animated Gifs",
        "WhatsApp Stickers",
    )
    private val allowedExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "mp4", "3gp", "mkv", "opus", "ogg", "m4a", "mp3", "pdf", "doc", "docx", "apk", "zip",
    )

    override fun onCreate() {
        super.onCreate()
        startForegroundWithNotification()
        startObservers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        observers.forEach { runCatching { it.stopWatching() } }
        observers.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundWithNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.archive_media_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_minimize)
            .setContentTitle(getString(R.string.archive_media_watching))
            .setContentText(getString(R.string.archive_media_watching_summary))
            .setOngoing(true)
            .setContentIntent(pending)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun startObservers() {
        val root = Environment.getExternalStorageDirectory()
        val candidates = buildList {
            whatsAppPackages().forEach { pkg ->
                mediaMarkers.forEach { marker ->
                    add(File(root, "Android/media/$pkg/WhatsApp/Media/$marker"))
                }
            }
        }
        candidates.filter { it.isDirectory }.forEach { dir ->
            val observer = object : FileObserver(dir.absolutePath, CLOSE_WRITE or MOVED_TO or CREATE) {
                override fun onEvent(event: Int, path: String?) {
                    if (path.isNullOrBlank()) return
                    val source = File(dir, path)
                    if (!source.isFile) return
                    if (source.extension.lowercase(Locale.ROOT) !in allowedExtensions) return
                    if (source.length() > MAX_FILE_BYTES) return
                    copyIntoArchive(dir, source)
                }
            }
            observer.startWatching()
            observers.add(observer)
        }
    }

    private fun copyIntoArchive(dir: File, source: File) {
        val folder = File(applicationContext.filesDir, "wa_media/${dir.name}")
        if (!folder.exists() && !folder.mkdirs()) return
        val target = File(folder, "${System.currentTimeMillis()}_${source.name}")
        runCatching {
            source.copyTo(target, overwrite = false)
            WhatsAppArchive.recordMedia(applicationContext, source.absolutePath.substringBefore("/WhatsApp/").substringAfter("/Android/media/"), target)
        }.onFailure {
            target.delete()
        }
    }

    companion object {
        private const val CHANNEL_ID = "wa_media_watch"
        private const val NOTIFICATION_ID = 4117
        private const val MAX_FILE_BYTES = 100L * 1024 * 1024
    }
}

fun openNotificationListenerSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

fun isNotificationListenerEnabled(context: Context): Boolean =
    androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

fun openAllFilesAccessSettings(context: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
        .setData(android.net.Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
