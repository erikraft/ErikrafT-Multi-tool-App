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
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object ErikrafTBackupArchive {
    const val MIME_TYPE = "application/x-erikraft-backup"
    const val FILE_EXTENSION = ".erikraftbackup"

    private const val FORMAT_NAME = "erikraft-backup"
    private const val FORMAT_VERSION = 1
    private const val MANIFEST_ENTRY = "erikraft-backup.json"
    private const val MAX_ENTRIES = 20_000
    private const val MAX_MANIFEST_BYTES = 4L * 1024L * 1024L
    private const val MAX_FILE_BYTES = 512L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 2L * 1024L * 1024L * 1024L
    private val dataDirectories = listOf("files", "databases", "shared_prefs", "no_backup")

    data class BackupSummary(val fileCount: Int, val totalBytes: Long)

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

    fun createBackup(context: Context, destination: Uri): BackupSummary {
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

        val manifest = JSONObject()
            .put("format", FORMAT_NAME)
            .put("format_version", FORMAT_VERSION)
            .put("package_name", context.packageName)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("created_at_epoch_ms", System.currentTimeMillis())
            .put("files", manifestEntries)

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
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        return BackupSummary(files.size, totalBytes)
    }

    fun restoreBackup(context: Context, source: Uri): BackupSummary {
        val stagingRoot = File(context.cacheDir, "erikraft-restore-" + UUID.randomUUID())
        val stagedData = File(stagingRoot, "new")
        val previousData = File(stagingRoot, "previous")
        if (!stagedData.mkdirs() || !previousData.mkdirs()) {
            throw IOException("Could not create a private restore workspace.")
        }

        var preserveStaging = false
        try {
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

            try {
                val backedUpRoots = mutableListOf<String>()
                val installedRoots = mutableListOf<String>()
                try {
                    dataDirectories.forEach { name ->
                        val current = File(context.dataDir, name)
                        val staged = File(stagedData, name)
                        val previous = File(previousData, name)

                        if (current.exists()) {
                            if (!current.renameTo(previous)) {
                                throw IOException("Could not safely stage the current app data.")
                            }
                            backedUpRoots.add(name)
                        }
                        if (!staged.renameTo(current)) {
                            throw IOException("Could not install restored app data.")
                        }
                        installedRoots.add(name)
                    }
                } catch (failure: Exception) {
                    val rollbackErrors = mutableListOf<String>()
                    installedRoots.asReversed().forEach { name ->
                        val current = File(context.dataDir, name)
                        if (current.exists() && !current.deleteRecursively()) {
                            rollbackErrors.add("Could not remove partially restored " + name)
                        }
                    }
                    backedUpRoots.asReversed().forEach { name ->
                        val current = File(context.dataDir, name)
                        val previous = File(previousData, name)
                        if (previous.exists() && !previous.renameTo(current)) {
                            rollbackErrors.add("Could not restore previous " + name)
                        }
                    }
                    if (rollbackErrors.isNotEmpty()) {
                        preserveStaging = true
                        throw IOException(
                            "Restore failed and rollback was incomplete. Recovery data was retained in app cache: " +
                                rollbackErrors.joinToString("; "),
                            failure
                        )
                    }
                    throw failure
                }
            } catch (failure: Exception) {
                throw failure
            }

            return BackupSummary(extracted.size, totalBytes)
        } finally {
            if (!preserveStaging) stagingRoot.deleteRecursively()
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
        if (manifest.optString("format") != FORMAT_NAME ||
            manifest.optInt("format_version", -1) != FORMAT_VERSION ||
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
