package com.erikraft.tool.vulnerabilities

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * One payload for both transfer probes. A file taken from the document picker is copied into
 * the app cache so [androidx.core.content.FileProvider] can hand a stable, readable URI to
 * Beam and to the Quick Share targets; text-only payloads stay in memory.
 */
data class SharePayload(
    val text: String = "",
    val file: File? = null,
    val mimeType: String = "text/plain",
    val displayName: String? = null,
) {
    val sizeBytes: Long
        get() = file?.length() ?: text.toByteArray(Charsets.UTF_8).size.toLong()

    val hasFile: Boolean
        get() = file != null

    fun label(): String = file?.let {
        "${displayName ?: it.name} · ${formatBytes(it.length())} · $mimeType"
    } ?: "texto · ${formatBytes(sizeBytes)}"
}

object ShareFileFactory {
    /** A single payload larger than this cannot be copied to the cache without risking OOM. */
    const val MAX_FILE_BYTES = 256L * 1024 * 1024

    fun prepare(context: Context, uri: Uri): Result<SharePayload> = runCatching {
        val resolver = context.contentResolver
        val name = queryString(resolver, uri, OpenableColumns.DISPLAY_NAME)
            ?.let(::sanitizeFileName)
            ?.takeIf { it.isNotBlank() }
            ?: "arquivo.bin"
        val declaredSize = queryLong(resolver, uri, OpenableColumns.SIZE)
        if (declaredSize > MAX_FILE_BYTES) {
            throw IllegalArgumentException("Arquivo acima do limite de ${formatBytes(MAX_FILE_BYTES)}.")
        }
        val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: guessMimeType(name)
        val directory = File(context.cacheDir, "share").apply { mkdirs() }
        val target = File(directory, name)
        val input = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Não foi possível abrir o arquivo escolhido.")
        input.use { source ->
            target.outputStream().use { sink -> copyBounded(source, sink, MAX_FILE_BYTES) }
        }
        SharePayload(file = target, mimeType = mimeType, displayName = name)
    }

    fun sanitizeFileName(raw: String): String {
        val base = File(raw.replace('\\', '/')).name
        val cleaned = base.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(96)
        return cleaned.ifBlank { "arquivo.bin" }
    }

    fun guessMimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "apk", "apks", "xapk" -> "application/vnd.android.package-archive"
        "pdf" -> "application/pdf"
        "txt", "log", "md", "csv" -> "text/plain"
        "json" -> "application/json"
        "zip" -> "application/zip"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "mp3" -> "audio/mpeg"
        "html", "htm" -> "text/html"
        else -> "application/octet-stream"
    }

    private fun copyBounded(
        source: java.io.InputStream,
        sink: java.io.OutputStream,
        limit: Long,
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = source.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) {
                throw IllegalArgumentException("Arquivo acima do limite de ${formatBytes(limit)}.")
            }
            sink.write(buffer, 0, read)
        }
        return total
    }

    private fun queryString(resolver: ContentResolver, uri: Uri, column: String): String? =
        runCatching {
            resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()

    private fun queryLong(resolver: ContentResolver, uri: Uri, column: String): Long =
        runCatching {
            resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            } ?: -1L
        }.getOrDefault(-1L)
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes.toDouble() / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(java.util.Locale.US, "%.1f %s", value, units[index])
}
