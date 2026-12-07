package com.erikraft.tool.sstv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

internal data class SstvHistoryEntry(
    val id: String,
    val createdAtMillis: Long,
    val action: String,
    val mode: String,
    val details: String,
)

internal object SstvHistoryStore {
    private const val MAX_ENTRIES = 500
    private const val MAX_TEXT_LENGTH = 160
    private const val MAX_FILE_BYTES = 256L * 1024L
    private const val FILE_NAME = "history.json"

    private fun historyFile(context: Context): File =
        File(File(context.filesDir, "sstv").apply { mkdirs() }, FILE_NAME)

    /** Non-throwing read for screen composition: an unreadable history shows as empty. */
    @Synchronized
    fun load(context: Context): List<SstvHistoryEntry> =
        runCatching { readHistory(context) }.getOrDefault(emptyList())

    @Synchronized
    fun add(context: Context, action: String, mode: String, details: String) {
        require(action == "Encode" || action == "Decode") { "Unsupported SSTV history action." }
        val safeMode = mode.trim().take(MAX_TEXT_LENGTH)
        val safeDetails = details.trim().take(MAX_TEXT_LENGTH)
        require(safeMode.isNotEmpty()) { "SSTV mode is required." }
        val next = (listOf(
            SstvHistoryEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), action, safeMode, safeDetails)
        ) + readHistory(context)).take(MAX_ENTRIES)
        save(context, next)
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        require(id.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "Invalid SSTV history id." }
        save(context, readHistory(context).filterNot { it.id == id })
    }

    @Synchronized
    fun clear(context: Context) {
        val file = historyFile(context)
        if (file.exists() && !file.delete()) throw IOException("Could not clear SSTV history.")
    }

    /**
     * Strict read used by mutations: only a missing history file returns an empty list.
     * An unreadable or oversized file is reported before parsing, so a mutation never
     * overwrites history it could not read, and the source file is left unchanged.
     */
    private fun readHistory(context: Context): List<SstvHistoryEntry> {
        val file = historyFile(context)
        if (!file.isFile) return emptyList()
        if (file.length() > MAX_FILE_BYTES) {
            throw IOException("SSTV history is larger than the supported limit.")
        }
        val raw = file.readText(Charsets.UTF_8)
        if (raw.length > MAX_FILE_BYTES) {
            throw IOException("SSTV history is larger than the supported limit.")
        }
        val array = JSONArray(raw)
        return buildList {
            for (index in 0 until minOf(array.length(), MAX_ENTRIES)) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf { it.matches(Regex("[A-Za-z0-9-]{1,64}")) } ?: continue
                val action = item.optString("action").takeIf { it == "Encode" || it == "Decode" } ?: continue
                val mode = item.optString("mode").take(MAX_TEXT_LENGTH)
                val details = item.optString("details").take(MAX_TEXT_LENGTH)
                add(SstvHistoryEntry(id, item.optLong("createdAtMillis").coerceAtLeast(0L), action, mode, details))
            }
        }.sortedByDescending { it.createdAtMillis }
    }

    private fun save(context: Context, entries: List<SstvHistoryEntry>) {
        val file = historyFile(context)
        val temporary = File(file.parentFile, "$FILE_NAME.tmp")
        val array = JSONArray()
        entries.take(MAX_ENTRIES).forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("createdAtMillis", entry.createdAtMillis)
                    .put("action", entry.action)
                    .put("mode", entry.mode.take(MAX_TEXT_LENGTH))
                    .put("details", entry.details.take(MAX_TEXT_LENGTH))
            )
        }
        temporary.writeText(array.toString(), Charsets.UTF_8)
        if (!temporary.renameTo(file)) {
            temporary.delete()
            throw IOException("Could not persist SSTV history.")
        }
    }
}
