package com.erikraft.tool.vault

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * File-backed capture vault. Each category lives in its own directory under
 * `filesDir/vault`, so the store survives restarts and never needs a database.
 */
class VaultRepository(private val context: Context) {

    private val root: File
        get() = File(context.filesDir, "vault").apply { mkdirs() }

    fun categoryDir(category: CaptureCategory): File =
        File(root, category.directory).apply { mkdirs() }

    fun list(category: CaptureCategory): List<FlipperCapture> {
        val suffix = ".${category.extension}"
        return categoryDir(category)
            .listFiles { file -> file.isFile && file.name.endsWith(suffix, ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            ?.mapNotNull { file ->
                runCatching { FlipperFormat.parse(category, file.name, file.readText()) }.getOrNull()
            }
            ?: emptyList()
    }

    /**
     * Writes a capture atomically: the replacement goes to a temporary file, is closed, and only
     * then replaces the previous capture with a single rename. A failed write or move leaves the
     * old capture intact.
     */
    fun save(category: CaptureCategory, fileName: String, text: String): FlipperCapture {
        val safeName = FlipperFormat.sanitizeFileName(fileName, category.extension)
        val directory = categoryDir(category)
        val target = File(directory, safeName)
        val temporary = File(directory, ".$safeName.tmp")
        try {
            // writeText closes the stream before returning, so the rename below only sees a
            // complete file.
            temporary.writeText(text)
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (error: AtomicMoveNotSupportedException) {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            temporary.delete()
        }
        return FlipperFormat.parse(category, safeName, text)
    }

    fun export(
        category: CaptureCategory,
        fileName: String,
        output: java.io.OutputStream,
    ): Result<Unit> = runCatching {
        val file = File(categoryDir(category), fileName)
        require(file.isFile) { "Capture not found: $fileName" }
        file.inputStream().use { input -> input.copyTo(output) }
        output.flush()
    }

    fun delete(category: CaptureCategory, fileName: String): Boolean {
        val file = File(categoryDir(category), fileName)
        return file.isFile && file.delete()
    }

    fun importUri(category: CaptureCategory, uri: Uri): Result<FlipperCapture> = runCatching {
        val name = displayName(uri) ?: "import.${category.extension}"
        val text = context.contentResolver.openInputStream(uri)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("Could not read the selected file.")
        val detected = captureCategoryFor(name) ?: category
        save(detected, name, text)
    }

    fun importUrl(
        category: CaptureCategory,
        url: String,
        fileName: String = "",
    ): Result<FlipperCapture> = runCatching {
        require(url.startsWith("https://") || url.startsWith("http://")) {
            "Enter an http(s) URL."
        }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val fallbackName = url.substringBefore('?').substringAfterLast('/')
                .ifBlank { "import.${category.extension}" }
            val selected = fileName.ifBlank { fallbackName }
            val detected = captureCategoryFor(selected) ?: category
            save(detected, selected, text)
        } finally {
            connection.disconnect()
        }
    }

    private fun captureCategoryFor(fileName: String): CaptureCategory? {
        val extension = fileName.substringAfterLast('.', "")
        return CaptureCategory.fromExtension(extension)
    }

    /**
     * Copies every `.ir` file bundled under `assets/Flipper-IRDB-main` into the IR vault.
     * Bounded so a malformed or unexpectedly deep asset tree cannot spin forever.
     */
    fun importBundledIrLibrary(onProgress: (Int) -> Unit = {}): Int {
        val assets = context.assets
        val pending = ArrayDeque<String>()
        pending.add("Flipper-IRDB-main")
        var imported = 0
        var attempts = 0
        while (pending.isNotEmpty() && attempts < MAX_BUNDLED_IMPORTS) {
            val path = pending.removeLast()
            val children = runCatching { assets.list(path) }.getOrNull() ?: continue
            for (child in children) {
                if (attempts >= MAX_BUNDLED_IMPORTS) break
                val childPath = "$path/$child"
                if (child.endsWith(".ir", ignoreCase = true)) {
                    attempts++
                    val text = runCatching {
                        assets.open(childPath).bufferedReader().use { it.readText() }
                    }.getOrNull() ?: continue
                    val name = childPath.removePrefix("Flipper-IRDB-main/").replace('/', '_')
                    // Count only captures that actually reached disk; malformed assets and I/O
                    // failures are reported by the returned number instead of being hidden.
                    if (runCatching { save(CaptureCategory.INFRARED, name, text) }.isSuccess) {
                        imported++
                        onProgress(imported)
                    }
                } else if (runCatching { assets.list(childPath)?.isNotEmpty() == true }.getOrDefault(false)) {
                    pending.add(childPath)
                }
            }
        }
        return imported
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    companion object {
        const val MAX_BUNDLED_IMPORTS = 3000
    }
}