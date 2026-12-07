package com.erikraft.tool

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class RestoreProcessState(
    val isRunning: Boolean = false,
    val restartRequired: Boolean = false,
    val restoredFileCount: Int = 0,
)

internal object ErikrafTBackupArchive {
    const val MIME_TYPE = "application/x-erikraft-backup"
    const val FILE_EXTENSION = ".erikraftbackup"

    private const val FORMAT_NAME = "erikraft-backup"
    private const val FORMAT_VERSION = 2
    private const val LEGACY_FORMAT_VERSION = 1
    private const val MANIFEST_ENTRY = "erikraft-backup.json"
    private const val MAX_ENTRIES = 20_000
    private const val MAX_MANIFEST_BYTES = 4L * 1024L * 1024L
    private const val MAX_FILE_BYTES = 512L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 2L * 1024L * 1024L * 1024L
    private const val TRANSACTION_DIRECTORY = ".erikraft-restore-transaction"
    private const val JOURNAL_FILE = "journal.json"
    private const val JOURNAL_FORMAT = "erikraft-restore-transaction"
    private const val JOURNAL_VERSION = 1
    private val restoreStateLock = Any()
    private val _restoreProcessState = MutableStateFlow(RestoreProcessState())
    val restoreProcessState: StateFlow<RestoreProcessState> = _restoreProcessState.asStateFlow()
    /** Core app data restored by every backup format. */
    private val coreDataDirectories = listOf("files", "databases", "shared_prefs", "no_backup")

    /** Installed plugins live in an app-private directory outside files/. */
    private const val PLUGIN_DIRECTORY = "app_dolphy_plugins"

    private val dataDirectories = coreDataDirectories + PLUGIN_DIRECTORY

    data class BackupSummary(
        val fileCount: Int,
        val totalBytes: Long,
        val pluginCount: Int = 0,
    )

    private data class BackupFile(
        val file: File,
        val archivePath: String,
        val size: Long,
        val sha256: String
    )

    private data class ExtractedFile(val size: Long, val sha256: String)

    internal fun isSafeArchivePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/") || path.contains(92.toChar())) return false
        val segments = path.split("/")
        if (segments.size < 2 || segments.any { it.isBlank() || it == "." || it == ".." }) return false
        return segments.first() in dataDirectories
    }

    /** Data roots a manifest expects; legacy backups never contained the plugin directory. */
    private fun rootsForManifest(manifest: JSONObject): List<String> =
        if (manifest.optInt("format_version", -1) >= FORMAT_VERSION) dataDirectories
        else coreDataDirectories

    fun createBackup(context: Context, destination: Uri): BackupSummary {
        if (_restoreProcessState.value.isRunning || _restoreProcessState.value.restartRequired) {
            throw IOException("A restore is active or waiting for the app to restart.")
        }
        val files = collectFiles(context)
        val manifestEntries = JSONArray()
        var totalBytes = 0L

        files.forEach { item ->
            totalBytes += item.size
            if (totalBytes > MAX_TOTAL_BYTES) {
                throw IOException("The app data is larger than the supported backup limit.")
            }
            manifestEntries.put(
                JSONObject()
                    .put("path", item.archivePath)
                    .put("size", item.size)
                    .put("sha256", item.sha256)
            )
        }

        val pluginIds = linkedSetOf<String>()
        files.mapNotNullTo(pluginIds) { item ->
            val prefix = "$PLUGIN_DIRECTORY/sources/"
            if (!item.archivePath.startsWith(prefix)) return@mapNotNullTo null
            item.archivePath.removePrefix(prefix)
                .substringBeforeLast('.')
                .takeIf { it.isNotBlank() }
        }

        val manifest = JSONObject()
            .put("format", FORMAT_NAME)
            .put("format_version", FORMAT_VERSION)
            .put("package_name", context.packageName)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("created_at_epoch_ms", System.currentTimeMillis())
            .put("roots", JSONArray(dataDirectories))
            .put("plugins", JSONArray(pluginIds.toList()))
            .put("plugin_count", pluginIds.size)
            .put("files", manifestEntries)

        val manifestBytes = manifest.toString().toByteArray(Charsets.UTF_8)
        if (manifestBytes.size.toLong() > MAX_MANIFEST_BYTES) {
            throw IOException("The backup manifest is larger than the supported limit.")
        }

        val output = context.contentResolver.openOutputStream(destination, "w")
            ?: throw IOException("The selected destination cannot be written.")

        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            files.forEach { item ->
                zip.putNextEntry(ZipEntry(item.archivePath))
                val digest = MessageDigest.getInstance("SHA-256")
                var copiedBytes = 0L
                FileInputStream(item.file).use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copiedBytes += count
                        if (copiedBytes > MAX_FILE_BYTES || copiedBytes > item.size) {
                            throw IOException("A file changed while the backup was being created.")
                        }
                        digest.update(buffer, 0, count)
                        zip.write(buffer, 0, count)
                    }
                }
                if (copiedBytes != item.size || digest.toHex() != item.sha256) {
                    throw IOException("A file changed while the backup was being created.")
                }
                zip.closeEntry()
            }

            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(manifestBytes)
            zip.closeEntry()
        }

        return BackupSummary(files.size, totalBytes, pluginIds.size)
    }


    fun restoreBackup(context: Context, source: Uri): BackupSummary {
        synchronized(restoreStateLock) {
            if (_restoreProcessState.value.isRunning || _restoreProcessState.value.restartRequired) {
                throw IOException("Another restore is active or waiting for the app to restart.")
            }
            _restoreProcessState.value = RestoreProcessState(isRunning = true)
        }

        // Prepare the complete transaction in durable app-private storage. The current
        // process keeps using its existing SharedPreferences and Room owners; the root
        // swap is performed on the next startup before any owner can read or write them.
        val transactionRoot = File(context.dataDir, TRANSACTION_DIRECTORY)
        val journalFile = File(transactionRoot, JOURNAL_FILE)
        var stagedFileCount = 0
        try {
            if (journalFile.exists()) {
                throw IOException("A previous restore is waiting for the app to restart.")
            }
            if (transactionRoot.exists() && !transactionRoot.deleteRecursively()) {
                throw IOException("Could not clear an earlier restore workspace.")
            }

            val stagedData = File(transactionRoot, "new")
            val previousData = File(transactionRoot, "previous")
            if (!stagedData.mkdirs() || !previousData.mkdirs()) {
                throw IOException("Could not create a private restore workspace.")
            }
            dataDirectories.forEach { name ->
                if (!File(stagedData, name).mkdirs()) {
                    throw IOException("Could not prepare the restore workspace.")
                }
            }

            val extracted = linkedMapOf<String, ExtractedFile>()
            var manifest: JSONObject? = null
            var totalBytes = 0L
            var entryCount = 0

            val input = context.contentResolver.openInputStream(source)
                ?: throw IOException("The selected backup file cannot be read.")

            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) {
                        throw IOException("Directory entries are not supported in this backup.")
                    }
                    entryCount += 1
                    if (entryCount > MAX_ENTRIES + 1) {
                        throw IOException("The backup contains too many files.")
                    }

                    if (entry.name == MANIFEST_ENTRY) {
                        if (manifest != null) throw IOException("The backup manifest is duplicated.")
                        manifest = JSONObject(readEntry(zip, MAX_MANIFEST_BYTES).toString(Charsets.UTF_8))
                    } else {
                        if (!isSafeArchivePath(entry.name)) {
                            throw IOException("The backup contains an unsafe file path.")
                        }
                        if (extracted.containsKey(entry.name)) {
                            throw IOException("The backup contains duplicate file entries.")
                        }

                        val target = File(stagedData, entry.name)
                        val canonicalTarget = target.canonicalFile
                        val canonicalRoot = stagedData.canonicalFile
                        if (!canonicalTarget.path.startsWith(canonicalRoot.path + File.separator)) {
                            throw IOException("The backup contains an invalid file path.")
                        }
                        target.parentFile?.let { parent ->
                            if (!parent.exists() && !parent.mkdirs()) {
                                throw IOException("Could not prepare a backup file.")
                            }
                        }

                        val digest = MessageDigest.getInstance("SHA-256")
                        var entryBytes = 0L
                        BufferedOutputStream(FileOutputStream(target)).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                entryBytes += count
                                totalBytes += count
                                if (entryBytes > MAX_FILE_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                                    throw IOException("The backup exceeds the supported size limit.")
                                }
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                        }
                        extracted[entry.name] = ExtractedFile(entryBytes, digest.toHex())
                    }
                    zip.closeEntry()
                }
            }

            val backupManifest = manifest ?: throw IOException("This file is not an ErikrafT backup.")
            validateManifest(context, backupManifest, extracted, totalBytes)
            stagedFileCount = extracted.size

            val restoreRoots = rootsForManifest(backupManifest)
            val rootJournal = JSONArray()
            restoreRoots.forEach { name ->
                rootJournal.put(
                    JSONObject()
                        .put("name", name)
                        .put("had_current", File(context.dataDir, name).exists())
                )
            }
            val journal = JSONObject()
                .put("format", JOURNAL_FORMAT)
                .put("version", JOURNAL_VERSION)
                .put("roots", rootJournal)
            writeJournalAtomically(journalFile, journal.toString().toByteArray(Charsets.UTF_8))

            synchronized(restoreStateLock) {
                _restoreProcessState.value = RestoreProcessState(
                    restartRequired = true,
                    restoredFileCount = stagedFileCount,
                )
            }
            return BackupSummary(stagedFileCount, totalBytes)
        } finally {
            val pendingJournal = journalFile.isFile
            if (!pendingJournal && transactionRoot.exists()) {
                transactionRoot.deleteRecursively()
            }
            synchronized(restoreStateLock) {
                _restoreProcessState.value = if (pendingJournal) {
                    RestoreProcessState(restartRequired = true, restoredFileCount = stagedFileCount)
                } else {
                    RestoreProcessState()
                }
            }
        }
    }

    /**
     * Completes the committed restore before app components access preferences or databases.
     * The journal lists exactly the roots the backup format carries (four core roots, plus
     * the plugin directory for format 2). It is stored beside them, never in cacheDir, and
     * each rename is idempotent, so startup can resume after termination between any pair of
     * operations.
     */
    @Synchronized
    fun recoverPendingRestore(context: Context) {
        val transactionRoot = File(context.dataDir, TRANSACTION_DIRECTORY)
        val journalFile = File(transactionRoot, JOURNAL_FILE)
        if (!journalFile.isFile) {
            if (transactionRoot.exists() && !transactionRoot.deleteRecursively()) {
                throw IOException("Could not remove an incomplete restore workspace.")
            }
            return
        }

        val journal = try {
            JSONObject(journalFile.readText(Charsets.UTF_8))
        } catch (failure: Exception) {
            throw IOException("The pending restore journal is unreadable; app data was not opened.", failure)
        }
        if (journal.optString("format") != JOURNAL_FORMAT ||
            journal.optInt("version", -1) != JOURNAL_VERSION
        ) {
            throw IOException("The pending restore journal has an unsupported format.")
        }

        val roots = journal.optJSONArray("roots")
            ?: throw IOException("The pending restore journal is missing its root list.")
        if (roots.length() !in coreDataDirectories.size..dataDirectories.size) {
            throw IOException("The pending restore journal does not list all app data roots.")
        }
        val states = linkedMapOf<String, Boolean>()
        for (index in 0 until roots.length()) {
            val root = roots.optJSONObject(index)
                ?: throw IOException("The pending restore journal contains an invalid root.")
            val name = root.optString("name")
            if (name !in dataDirectories || !root.has("had_current")) {
                throw IOException("The pending restore journal contains an unknown root.")
            }
            val hadCurrent = try {
                root.getBoolean("had_current")
            } catch (failure: Exception) {
                throw IOException("The pending restore journal contains an invalid root state.", failure)
            }
            if (states.put(name, hadCurrent) != null) {
                throw IOException("The pending restore journal contains duplicate roots.")
            }
        }
        if (!states.keys.containsAll(coreDataDirectories)) {
            throw IOException("The pending restore journal is incomplete.")
        }

        val stagedData = File(transactionRoot, "new")
        val previousData = File(transactionRoot, "previous")
        states.forEach { (name, hadCurrent) ->
            completeStagedRoot(
                current = File(context.dataDir, name),
                staged = File(stagedData, name),
                previous = File(previousData, name),
                hadCurrent = hadCurrent,
            )
        }
        if (states.keys.any { !File(context.dataDir, it).isDirectory }) {
            throw IOException("The restore did not install all app data roots.")
        }

        // If cleanup is interrupted, a remaining journal is harmless: a later startup
        // recognizes the installed roots and retries cleanup.
        transactionRoot.deleteRecursively()
    }

    internal fun completeStagedRoot(
        current: File,
        staged: File,
        previous: File,
        hadCurrent: Boolean,
    ) {
        if (staged.exists()) {
            if (!staged.isDirectory) {
                throw IOException("A staged restore root is not a directory.")
            }
            if (current.exists()) {
                if (!hadCurrent || previous.exists()) {
                    throw IOException("The restore journal conflicts with the current app data.")
                }
                if (!current.renameTo(previous)) {
                    throw IOException("Could not preserve the previous app data before restore.")
                }
            } else if (hadCurrent && !previous.exists()) {
                throw IOException("The previous app data is missing; restore was stopped safely.")
            }

            if (!staged.renameTo(current)) {
                throw IOException("Could not install a restored app data directory.")
            }
        } else if (!current.isDirectory) {
            throw IOException("A restored app data directory is missing.")
        }
    }

    private fun writeJournalAtomically(journalFile: File, bytes: ByteArray) {
        val temporary = File(journalFile.parentFile, JOURNAL_FILE + ".tmp")
        if (temporary.exists() && !temporary.delete()) {
            throw IOException("Could not prepare the restore journal.")
        }
        FileOutputStream(temporary).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!temporary.renameTo(journalFile)) {
            temporary.delete()
            throw IOException("Could not persist the restore recovery journal.")
        }
    }

    private fun collectFiles(context: Context): List<BackupFile> {
        val result = mutableListOf<BackupFile>()
        var totalBytes = 0L

        dataDirectories.forEach { directoryName ->
            val root = File(context.dataDir, directoryName)
            if (!root.exists()) return@forEach
            if (!root.isDirectory) throw IOException("App data directory is not a directory.")

            val canonicalRoot = root.canonicalFile
            root.walkTopDown().filter { it.isFile }.forEach { file ->
                val canonicalFile = file.canonicalFile
                if (!canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                    throw IOException("App data contains a file outside its expected directory.")
                }
                val relativePath = file.relativeTo(root).invariantSeparatorsPath
                val archivePath = directoryName + "/" + relativePath
                if (!isSafeArchivePath(archivePath)) {
                    throw IOException("App data contains an unsupported file path.")
                }
                val size = file.length()
                if (size > MAX_FILE_BYTES) throw IOException("A file is larger than the supported backup limit.")
                totalBytes += size
                if (totalBytes > MAX_TOTAL_BYTES || result.size >= MAX_ENTRIES) {
                    throw IOException("The app data is larger than the supported backup limit.")
                }
                result.add(BackupFile(file, archivePath, size, file.sha256()))
            }
        }

        return result
    }

    private fun validateManifest(
        context: Context,
        manifest: JSONObject,
        extracted: Map<String, ExtractedFile>,
        totalBytes: Long
    ) {
        val formatVersion = manifest.optInt("format_version", -1)
        if (manifest.optString("format") != FORMAT_NAME ||
            formatVersion !in LEGACY_FORMAT_VERSION..FORMAT_VERSION ||
            manifest.optString("package_name") != context.packageName
        ) {
            throw IOException("This backup is incompatible with this app.")
        }

        val manifestFiles = manifest.optJSONArray("files")
            ?: throw IOException("The backup manifest is missing its file list.")
        if (manifestFiles.length() > MAX_ENTRIES || manifestFiles.length() != extracted.size) {
            throw IOException("The backup file list is incomplete.")
        }

        val expected = linkedMapOf<String, ExtractedFile>()
        for (index in 0 until manifestFiles.length()) {
            val item = manifestFiles.optJSONObject(index)
                ?: throw IOException("The backup manifest contains an invalid file record.")
            val path = item.optString("path")
            val size = item.optLong("size", -1L)
            val hash = item.optString("sha256")
            if (!isSafeArchivePath(path) || size < 0 || !hash.matches(Regex("[0-9a-fA-F]{64}"))) {
                throw IOException("The backup manifest contains an invalid file record.")
            }
            if (expected.put(path, ExtractedFile(size, hash.lowercase())) != null) {
                throw IOException("The backup manifest contains duplicate file records.")
            }
        }

        if (expected.keys != extracted.keys) throw IOException("The backup file list does not match its contents.")
        expected.forEach { (path, expectedFile) ->
            val actual = extracted[path] ?: throw IOException("A backup file is missing.")
            if (actual.size != expectedFile.size || actual.sha256 != expectedFile.sha256) {
                throw IOException("Backup integrity verification failed.")
            }
        }

        if (totalBytes > MAX_TOTAL_BYTES) throw IOException("The backup exceeds the supported size limit.")
    }

    private fun readEntry(zip: ZipInputStream, maxBytes: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) throw IOException("The backup manifest is too large.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(this).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.toHex()
    }

    private fun MessageDigest.toHex(): String = digest().joinToString("") {
        (it.toInt() and 0xff).toString(16).padStart(2, '0')
    }
}
