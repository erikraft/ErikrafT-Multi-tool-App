package com.erikraft.tool.whatsapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import java.util.concurrent.ConcurrentHashMap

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
    val notificationKey: String? = null,
    /** A deletion event we could not tie to a captured message. */
    val uncertain: Boolean = false,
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

    /**
     * Notification text is only treated as a deletion notice when it matches a known
     * localized marker exactly; a message that merely contains the phrase is preserved.
     */
    private val deletionMarkers = setOf(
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
    fun record(context: Context, packageName: String, sender: String, text: String, postTime: Long, notificationKey: String? = null) {
        if (text.isBlank()) return
        init(context)
        val normalized = text.trim()
        val current = _messages.value
        val duplicate = current.any {
            it.packageName == packageName && it.sender == sender && it.text == normalized && it.postTime == postTime
        }
        if (duplicate) return
        append(
            context,
            ArchivedMessage(
                id = System.nanoTime(),
                packageName = packageName,
                sender = sender,
                text = normalized,
                postTime = postTime,
                notificationKey = notificationKey,
            ),
        )
    }

    @Synchronized
    fun recordMedia(context: Context, packageName: String, file: File) {
        init(context)
        append(
            context,
            ArchivedMessage(
                id = System.nanoTime(),
                packageName = packageName,
                sender = packageName.substringAfterLast('.'),
                text = file.name,
                postTime = System.currentTimeMillis(),
                mediaPath = file.absolutePath,
                kind = "media",
            ),
        )
    }

    /**
     * Called when a notification carries a deletion notice. The notice shares the chat's
     * notification key with the original message, so key identity (or sender as fallback)
     * selects the specific record; an unmatched notice becomes an explicitly uncertain event
     * instead of deleting unrelated recent records.
     */
    @Synchronized
    fun recordDeletion(context: Context, packageName: String, sender: String, notificationKey: String?, notice: String) {
        init(context)
        val current = _messages.value
        val target = when {
            notificationKey != null -> current.firstOrNull {
                it.packageName == packageName && it.notificationKey == notificationKey && it.kind == "text"
            }
            else -> null
        } ?: current.firstOrNull { it.packageName == packageName && it.sender == sender && it.kind == "text" }

        if (target != null) {
            _messages.value = current.map { if (it.id == target.id) it.copy(deleted = true) else it }
            persist(context)
        } else {
            append(
                context,
                ArchivedMessage(
                    id = System.nanoTime(),
                    packageName = packageName,
                    sender = sender,
                    text = notice.trim(),
                    postTime = System.currentTimeMillis(),
                    deleted = true,
                    kind = "deletion",
                    notificationKey = notificationKey,
                    uncertain = true,
                ),
            )
        }
    }

    @Synchronized
    fun markRemoved(context: Context, packageName: String, sender: String, notificationKey: String?) {
        init(context)
        val current = _messages.value
        val target = if (notificationKey != null) {
            current.firstOrNull { it.packageName == packageName && it.notificationKey == notificationKey }
        } else {
            current.firstOrNull { it.packageName == packageName && it.sender == sender }
        } ?: return
        _messages.value = current.map { if (it.id == target.id) it.copy(removed = true) else it }
        persist(context)
    }

    @Synchronized
    fun clear(context: Context) {
        deleteOwnedMedia(context, _messages.value)
        _messages.value = emptyList()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private fun append(context: Context, entry: ArchivedMessage) {
        val combined = listOf(entry) + _messages.value
        val dropped = combined.drop(LIMIT)
        if (dropped.isNotEmpty()) deleteOwnedMedia(context, dropped)
        _messages.value = combined.take(LIMIT)
        persist(context)
    }

    /** Deletes only files this archive created under filesDir/wa_media. */
    private fun deleteOwnedMedia(context: Context, entries: List<ArchivedMessage>) {
        val mediaRoot = File(context.filesDir, "wa_media").absolutePath + File.separator
        entries.forEach { entry ->
            val path = entry.mediaPath ?: return@forEach
            if (!path.startsWith(mediaRoot)) return@forEach
            runCatching { File(path).delete() }
        }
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
                            notificationKey = json.optString("notificationKey").takeIf { it.isNotBlank() },
                            uncertain = json.optBoolean("uncertain"),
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
                    .put("kind", entry.kind)
                    .put("notificationKey", entry.notificationKey ?: "")
                    .put("uncertain", entry.uncertain),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }

    fun isDeletionNotice(text: String): Boolean =
        text.trim().lowercase(Locale.ROOT) in deletionMarkers
}

fun whatsAppPackages(): Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b")

/** WhatsApp Business stores media under "WhatsApp Business"; personal WhatsApp under "WhatsApp". */
internal fun mediaFolder(packageName: String): String =
    if (packageName == "com.whatsapp.w4b") "WhatsApp Business" else "WhatsApp"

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
        val sender = title.ifBlank { notification.packageName }
        if (WhatsAppArchive.isDeletionNotice(text)) {
            WhatsAppArchive.recordDeletion(
                context = applicationContext,
                packageName = notification.packageName,
                sender = sender,
                notificationKey = notification.key,
                notice = text,
            )
            return
        }
        WhatsAppArchive.record(
            context = applicationContext,
            packageName = notification.packageName,
            sender = sender,
            text = text,
            postTime = notification.postTime,
            notificationKey = notification.key,
        )
    }

    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) {
        val notification = sbn ?: return
        if (notification.packageName !in whatsAppPackages()) return
        val title = notification.notification.extras
            .getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        WhatsAppArchive.markRemoved(applicationContext, notification.packageName, title, notification.key)
    }
}

/**
 * Watches the WhatsApp media tree. Directories are registered recursively so media
 * folders and voice-note week subfolders created after startup are observed; completed
 * files are copied into app-private storage on CLOSE_WRITE/MOVED_TO, best-effort and
 * bounded by [MAX_FILE_BYTES] and [allowedExtensions].
 */
class WhatsAppMediaWatcherService : Service() {
    private val observers = ConcurrentHashMap<String, FileObserver>()
    private val watchLock = Any()
    private var acceptingWatches = false
    private val reconcileHandler = Handler(Looper.getMainLooper())
    private val reconcile = object : Runnable {
        override fun run() {
            startObservers()
            reconcileHandler.postDelayed(this, RECONCILE_MS)
        }
    }

    private val mediaMarkers = listOf(
        "WhatsApp Images",
        "WhatsApp Video",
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
        _running.value = true
        synchronized(watchLock) { acceptingWatches = true }
        startForegroundWithNotification()
        startObservers()
        reconcileHandler.postDelayed(reconcile, RECONCILE_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onTimeout(startId: Int, fgsType: Int) {
        _running.value = false
        stopSelf(startId)
    }

    override fun onDestroy() {
        reconcileHandler.removeCallbacks(reconcile)
        synchronized(watchLock) {
            acceptingWatches = false
            observers.values.forEach { runCatching { it.stopWatching() } }
            observers.clear()
        }
        _running.value = false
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
        whatsAppPackages().forEach { pkg ->
            val appDir = File(root, "Android/media/$pkg")
            if (appDir.isDirectory) watchDirectory(appDir)
            val waDir = File(appDir, mediaFolder(pkg))
            if (waDir.isDirectory) watchDirectory(waDir)
            val mediaRoot = File(waDir, "Media")
            if (!mediaRoot.isDirectory) return@forEach
            watchDirectory(mediaRoot)
            // Register every existing top-level category before any child directory, so
            // descendants cannot consume watch slots the categories need.
            val categories = mediaMarkers.map { File(mediaRoot, it) }.filter { it.isDirectory }
            categories.forEach { watchDirectory(it) }
            categories.forEach { dir ->
                dir.listFiles { file -> file.isDirectory }?.forEach { watchDirectory(it) }
            }
        }
    }

    private fun watchDirectory(dir: File) {
        val path = dir.absolutePath
        synchronized(watchLock) {
            if (!acceptingWatches) return
            val existing = observers[path]
            if (existing != null) {
                if (dir.isDirectory) return
                runCatching { existing.stopWatching() }
                observers.remove(path)
            }
            if (!dir.isDirectory) return
            if (observers.size >= MAX_WATCHERS) return
            val observer = object : FileObserver(
                path,
                CLOSE_WRITE or MOVED_TO or CREATE or DELETE or MOVED_FROM,
            ) {
                override fun onEvent(event: Int, name: String?) {
                    if (name.isNullOrBlank()) return
                    val child = File(dir, name)
                    if (event and (CREATE or MOVED_TO) != 0 && child.isDirectory) {
                        watchDirectory(child)
                        return
                    }
                    if (event and (CLOSE_WRITE or MOVED_TO) != 0 && child.isFile) {
                        maybeArchive(child)
                        return
                    }
                    if (event and (DELETE or MOVED_FROM) != 0) {
                        retireWatch(child.absolutePath)
                    }
                }
            }
            runCatching {
                observer.startWatching()
                observers[path] = observer
            }
        }
    }

    private fun retireWatch(path: String) {
        synchronized(watchLock) {
            observers.remove(path)?.let { runCatching { it.stopWatching() } }
        }
    }

    private fun maybeArchive(file: File) {
        if (file.extension.lowercase(Locale.ROOT) !in allowedExtensions) return
        if (file.length() > MAX_FILE_BYTES) return
        if (!isArchiveable(file)) return
        copyIntoArchive(file)
    }

    private fun isArchiveable(file: File): Boolean {
        val path = file.absolutePath
        return mediaMarkers.any { path.contains("/$it/") }
    }

    private fun copyIntoArchive(source: File) {
        val marker = mediaMarkers.firstOrNull { source.absolutePath.contains("/$it/") } ?: return
        val pkg = whatsAppPackages().firstOrNull { source.absolutePath.contains("/$it/") } ?: "com.whatsapp"
        val folder = File(applicationContext.filesDir, "wa_media/$marker")
        if (!folder.exists() && !folder.mkdirs()) return
        // uniqueDestination never returns an existing path, so a failed copy only ever
        // deletes a file this capture created.
        val target = uniqueDestination(folder, source.name)
        runCatching {
            source.copyTo(target, overwrite = false)
            WhatsAppArchive.recordMedia(applicationContext, pkg, target)
        }.onFailure {
            target.delete()
        }
    }

    private fun uniqueDestination(folder: File, name: String): File {
        val stamp = System.currentTimeMillis()
        var candidate = File(folder, "${stamp}_$name")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(folder, "${stamp}_${suffix}_$name")
            suffix++
        }
        return candidate
    }

    companion object {
        private const val CHANNEL_ID = "wa_media_watch"
        private const val NOTIFICATION_ID = 4117
        private const val MAX_FILE_BYTES = 100L * 1024 * 1024
        private const val MAX_WATCHERS = 64
        private const val RECONCILE_MS = 60_000L
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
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
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        openAppDetailsSettings(context)
        return
    }
    val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
        .setData(Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(appIntent) }.isSuccess) return
    val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(fallback) }
        .onFailure { openAppDetailsSettings(context) }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
