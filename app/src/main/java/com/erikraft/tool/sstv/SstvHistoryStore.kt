package com.erikraft.tool.sstv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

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

    @Synchronized
    fun load(context: Context): List<SstvHistoryEntry> {
        val raw = prefs(context).getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(
                        SstvHistoryEntry(
                            id = item.optLong("id", index.toLong()),
                            kind = item.optString("kind"),
                            mode = item.optString("mode"),
                            bytes = item.optLong("bytes", 0L),
                            timestampMillis = item.optLong("timestampMillis", 0L),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun add(context: Context, kind: String, mode: String, bytes: Long): List<SstvHistoryEntry> {
        val entry = SstvHistoryEntry(
            id = System.currentTimeMillis() * 1_000L + (0..999).random(),
            kind = kind,
            mode = mode,
            bytes = bytes,
            timestampMillis = System.currentTimeMillis(),
        )
        val next = (listOf(entry) + load(context)).take(MAX_ENTRIES)
        save(context, next)
        return next
    }

    @Synchronized
    fun remove(context: Context, id: Long): List<SstvHistoryEntry> {
        val next = load(context).filterNot { it.id == id }
        save(context, next)
        return next
    }

    @Synchronized
    fun clear(context: Context): List<SstvHistoryEntry> {
        save(context, emptyList())
        return emptyList()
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
