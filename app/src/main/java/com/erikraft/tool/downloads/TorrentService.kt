package com.erikraft.tool.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.libtorrent4j.AlertListener
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.StateUpdateAlert
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class TorrentDownloadItem(
    val id: String,
    val name: String,
    val progress: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val downloadRate: Int,
    val uploadRate: Int,
    val peers: Int,
    val finished: Boolean,
    val seeding: Boolean,
    val paused: Boolean,
)

object TorrentDownloads {
    private val mutableItems = MutableStateFlow<List<TorrentDownloadItem>>(emptyList())
    val items: StateFlow<List<TorrentDownloadItem>> = mutableItems
    internal fun replace(items: List<TorrentDownloadItem>) {
        mutableItems.value = items
    }
}

class TorrentService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val handles = ConcurrentHashMap<String, TorrentHandle>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val sourceKeysById = ConcurrentHashMap<String, String>()

    @Volatile
    private var session: SessionManager? = null

    private lateinit var downloadDirectory: File
    private var pollTask: Runnable? = null

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.ADD_TORRENT.swig(),
            AlertType.STATE_UPDATE.swig(),
            AlertType.TORRENT_FINISHED.swig(),
        )

        override fun alert(alert: Alert<*>) {
            when (alert.type()) {
                AlertType.ADD_TORRENT -> {
                    val addAlert = alert as AddTorrentAlert
                    val handle = addAlert.handle()
                    if (handle.isValid()) {
                        val id = runCatching { handle.infoHash().toHex() }
                            .getOrElse { handle.getName().hashCode().toString() }
                        handles[id] = handle
                        handle.resume()
                    }
                }

                AlertType.STATE_UPDATE -> {
                    val update = alert as StateUpdateAlert
                    val current = update.status().map { status ->
                        val id = runCatching { status.getInfoHashes().getBest().toHex() }
                            .getOrElse { status.name().hashCode().toString() }
                        TorrentDownloadItem(
                            id = id,
                            name = status.name().ifBlank { id },
                            progress = status.progress().coerceIn(0f, 1f),
                            downloadedBytes = status.totalWantedDone(),
                            totalBytes = status.totalWanted(),
                            downloadRate = status.downloadPayloadRate(),
                            uploadRate = status.uploadPayloadRate(),
                            peers = status.numPeers(),
                            finished = status.isFinished(),
                            seeding = status.isSeeding(),
                            paused = id in pausedIds,
                        )
                    }
                    if (current.isNotEmpty()) {
                        val merged = TorrentDownloads.items.value.associateBy { it.id }.toMutableMap()
                        current.forEach { merged[it.id] = it }
                        TorrentDownloads.replace(merged.values.sortedBy { it.name.lowercase() })
                        refreshNotification()
                    }
                }

                else -> Unit
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        downloadDirectory = File(
            getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir,
            "Torrents",
        ).apply { mkdirs() }
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        pollTask = object : Runnable {
            override fun run() {
                session?.postTorrentUpdates()
                handler.postDelayed(this, 1000)
            }
        }.also { handler.post(it) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val value = intent?.getStringExtra(EXTRA_VALUE)
        executor.execute {
            try {
                ensureSession()
                when (action) {
                    ACTION_ADD_MAGNET -> value?.let(::addMagnet)
                    ACTION_ADD_FILE -> value?.let { addTorrentFile(File(it)) }
                    ACTION_PAUSE -> value?.let { id ->
                        handles[id]?.pause()
                        pausedIds.add(id)
                    }
                    ACTION_RESUME -> value?.let { id ->
                        handles[id]?.resume()
                        pausedIds.remove(id)
                    }
                    ACTION_REMOVE -> value?.let(::removeTorrent)
                }
                session?.postTorrentUpdates()
            } catch (error: Exception) {
                val current = TorrentDownloads.items.value.toMutableList()
                current += TorrentDownloadItem(
                    id = "error-${System.currentTimeMillis()}",
                    name = (error.localizedMessage ?: error.javaClass.simpleName).take(120),
                    progress = 0f,
                    downloadedBytes = 0,
                    totalBytes = 0,
                    downloadRate = 0,
                    uploadRate = 0,
                    peers = 0,
                    finished = false,
                    seeding = false,
                    paused = false,
                )
                TorrentDownloads.replace(current.takeLast(30))
            }
        }
        return START_STICKY
    }

    private fun ensureSession() {
        if (session?.isRunning() == true) return
        val manager = SessionManager()
        manager.addListener(alertListener)
        manager.start()
        session = manager

        val savedItems = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet(KEY_ITEMS, emptySet())
            .orEmpty()
            .toList()
        savedItems.forEach { saved ->
            runCatching {
                when {
                    saved.startsWith("magnet|") -> addMagnet(saved.removePrefix("magnet|"), persist = false)
                    saved.startsWith("file|") -> addTorrentFile(File(saved.removePrefix("file|")), persist = false)
                }
            }
        }
    }

    private fun addMagnet(value: String, persist: Boolean = true) {
        val magnet = DownloadInputValidator.magnetUri(value)
        val uri = Uri.parse(magnet)
        val exactTopic = uri.getQueryParameters("xt").firstOrNull {
            it.startsWith("urn:btih:", true) || it.startsWith("urn:btmh:", true)
        } ?: throw IllegalArgumentException("Identificador BitTorrent ausente.")
        val sourceKey = "magnet|$magnet"
        val hashId = infoHashKey(exactTopic)
        if (hashId.isNotBlank()) sourceKeysById[hashId] = sourceKey

        session?.download(magnet, downloadDirectory, torrent_flags_t())
            ?: throw IllegalStateException("Motor BitTorrent não iniciado.")
        if (persist) persistItem(sourceKey)
    }

    private fun addTorrentFile(file: File, persist: Boolean = true) {
        DownloadInputValidator.requireTorrentFileSize(file.takeIf { it.isFile }?.length() ?: 0L)
        val info = TorrentInfo(file)
        require(info.isValid()) { "O arquivo selecionado não é um torrent válido." }
        val sourceKey = "file|${file.absolutePath}"
        sourceKeysById[info.infoHash().toHex()] = sourceKey

        session?.download(info, downloadDirectory)
            ?: throw IllegalStateException("Motor BitTorrent não iniciado.")
        if (persist) persistItem(sourceKey)
    }

    private fun removeTorrent(id: String) {
        handles.remove(id)?.let { handle -> session?.remove(handle) }
        pausedIds.remove(id)
        val sourceKey = sourceKeysById.remove(id)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val updated = prefs.getStringSet(KEY_ITEMS, emptySet()).orEmpty().toMutableSet()
        if (sourceKey != null) {
            updated.remove(sourceKey)
        } else {
            updated.removeAll { stored -> stored.contains(id, ignoreCase = true) }
        }
        prefs.edit().putStringSet(KEY_ITEMS, updated).apply()
        TorrentDownloads.replace(TorrentDownloads.items.value.filterNot { it.id == id })
        refreshNotification()
    }

    private fun persistItem(value: String) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val updated = prefs.getStringSet(KEY_ITEMS, emptySet()).orEmpty().toMutableSet()
        updated.add(value)
        prefs.edit().putStringSet(KEY_ITEMS, updated).apply()
    }

    private fun infoHashKey(topic: String): String {
        val lower = topic.lowercase()
        if (lower.startsWith("urn:btmh:")) return lower.removePrefix("urn:btmh:1220")
        val hash = lower.removePrefix("urn:btih:")
        if (hash.matches(Regex("[0-9a-f]{40}"))) return hash
        if (!hash.matches(Regex("[a-z2-7]{32}"))) return ""
        val alphabet = "abcdefghijklmnopqrstuvwxyz234567"
        var buffer = 0
        var bits = 0
        val bytes = ArrayList<Int>(20)
        for (character in hash) {
            val value = alphabet.indexOf(character)
            if (value < 0) return ""
            buffer = (buffer shl 5) or value
            bits += 5
            if (bits >= 8) {
                bits -= 8
                bytes += (buffer shr bits) and 0xff
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        return if (bytes.size == 20) bytes.joinToString("") { "%02x".format(it) } else ""
    }

    private fun refreshNotification() {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val active = TorrentDownloads.items.value.count { !it.finished }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("ErikrafT · Torrents")
            .setContentText(if (active == 0) "Motor BitTorrent ativo" else "$active transferência(s) ativa(s)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads BitTorrent",
                NotificationManager.IMPORTANCE_LOW,
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        pollTask?.let(handler::removeCallbacks)
        executor.execute {
            session?.apply {
                removeListener(alertListener)
                stop()
            }
            session = null
        }
        executor.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "erikraft_torrent_downloads"
        private const val NOTIFICATION_ID = 7321
        private const val PREFS = "torrent_download_queue"
        private const val KEY_ITEMS = "items"
        private const val EXTRA_VALUE = "value"

        const val ACTION_ADD_MAGNET = "com.erikraft.tool.downloads.ADD_MAGNET"
        const val ACTION_ADD_FILE = "com.erikraft.tool.downloads.ADD_FILE"
        const val ACTION_PAUSE = "com.erikraft.tool.downloads.PAUSE"
        const val ACTION_RESUME = "com.erikraft.tool.downloads.RESUME"
        const val ACTION_REMOVE = "com.erikraft.tool.downloads.REMOVE"

        private fun dispatch(context: Context, action: String, value: String) {
            val intent = Intent(context, TorrentService::class.java)
                .setAction(action)
                .putExtra(EXTRA_VALUE, value)
            ContextCompat.startForegroundService(context, intent)
        }

        fun addMagnet(context: Context, magnet: String) =
            dispatch(context, ACTION_ADD_MAGNET, magnet)

        fun addTorrentFile(context: Context, file: File) =
            dispatch(context, ACTION_ADD_FILE, file.absolutePath)

        fun pause(context: Context, id: String) = dispatch(context, ACTION_PAUSE, id)
        fun resume(context: Context, id: String) = dispatch(context, ACTION_RESUME, id)
        fun remove(context: Context, id: String) = dispatch(context, ACTION_REMOVE, id)
    }
}
