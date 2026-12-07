package com.erikraft.tool.sstv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** One encode or decode operation kept in the on-device SSTV history. */
data class SstvHistoryEntry(
    val id: Long,
    val kind: String,
    val mode: String,
    val bytes: Long,
    val timestampMillis: Long,
)

/**
 * Bounded SSTV history stored in app-private preferences. Only operation metadata is kept;
 * the transmitted image and WAV stay in the user's own files. Entries can be removed one by
 * one or all at once.
 */
object SstvHistoryStore {
    private const val PREFS = "DolphySstvHistoryPrefs"
    private const val KEY_ENTRIES = "entries"
    private const val MAX_ENTRIES = 50
    private const val MAX_TEXT_LENGTH = 128
    private const val MAX_JSON_CHARS = 32 * 1024

    /** Safe read for screen composition: unreadable history is treated as empty. */
    @Synchronized
    fun load(context: Context): List<SstvHistoryEntry> =
        runCatching { readHistory(context) }.getOrDefault(emptyList())

    @Synchronized
    fun add(context: Context, kind: String, mode: String, bytes: Long): List<SstvHistoryEntry> {
        val entry = SstvHistoryEntry(
            id = System.currentTimeMillis() * 1_000L + (0..999).random(),
            kind = kind,
            mode = mode,
            bytes = bytes,
            timestampMillis = System.currentTimeMillis(),
        )
        val next = (listOf(entry) + readHistory(context)).take(MAX_ENTRIES)
        save(context, next)
        return next
    }

    @Synchronized
    fun remove(context: Context, id: Long): List<SstvHistoryEntry> {
        val next = readHistory(context).filterNot { it.id == id }
        save(context, next)
        return next
    }

    @Synchronized
    fun clear(context: Context): List<SstvHistoryEntry> {
        save(context, emptyList())
        return emptyList()
    }

    /**
     * Strict read used by mutations: only a missing entry returns an empty list, while a
     * corrupt or oversized history is reported so a mutation never overwrites it.
     */
    private fun readHistory(context: Context): List<SstvHistoryEntry> {
        val raw = prefs(context).getString(KEY_ENTRIES, null) ?: return emptyList()
        if (raw.length > MAX_JSON_CHARS) {
            throw IOException("The SSTV history is larger than the supported limit.")
        }
        val array = JSONArray(raw)
        if (array.length() > MAX_ENTRIES) {
            throw IOException("The SSTV history contains too many entries.")
        }
        val entries = ArrayList<SstvHistoryEntry>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
                ?: throw IOException("The SSTV history contains an invalid entry.")
            val kind = item.optString("kind")
            val mode = item.optString("mode")
            if (kind.length > MAX_TEXT_LENGTH || mode.length > MAX_TEXT_LENGTH) {
                throw IOException("The SSTV history contains an invalid entry.")
            }
            entries += SstvHistoryEntry(
                id = item.optLong("id", index.toLong()),
                kind = kind,
                mode = mode,
                bytes = item.optLong("bytes", 0L),
                timestampMillis = item.optLong("timestampMillis", 0L),
            )
        }
        return entries
    }

    private fun save(context: Context, entries: List<SstvHistoryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("kind", entry.kind)
                    .put("mode", entry.mode)
                    .put("bytes", entry.bytes)
                    .put("timestampMillis", entry.timestampMillis)
            )
        }
        prefs(context).edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
