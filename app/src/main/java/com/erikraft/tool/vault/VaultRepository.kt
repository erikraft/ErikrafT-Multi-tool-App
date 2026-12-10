package com.erikraft.tool.vault

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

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

    fun save(category: CaptureCategory, fileName: String, text: String): FlipperCapture {
        val safeName = FlipperFormat.sanitizeFileName(fileName, category.extension)
        File(categoryDir(category), safeName).writeText(text)
        return FlipperFormat.parse(category, safeName, text)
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
        save(category, name, text)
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
            save(category, fileName.ifBlank { fallbackName }, text)
        } finally {
            connection.disconnect()
        }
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
        while (pending.isNotEmpty() && imported < MAX_BUNDLED_IMPORTS) {
            val path = pending.removeLast()
            val children = runCatching { assets.list(path) }.getOrNull() ?: continue
            for (child in children) {
                if (imported >= MAX_BUNDLED_IMPORTS) break
                val childPath = "$path/$child"
                if (child.endsWith(".ir", ignoreCase = true)) {
                    val text = runCatching {
                        assets.open(childPath).bufferedReader().use { it.readText() }
                    }.getOrNull() ?: continue
                    val name = childPath.removePrefix("Flipper-IRDB-main/").replace('/', '_')
                    runCatching { save(CaptureCategory.INFRARED, name, text) }
                    imported++
                    onProgress(imported)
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