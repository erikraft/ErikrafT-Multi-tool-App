package com.erikraft.tool.lab

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class NfcCardKind {
    TRANSIT,
    EMV,
}

data class NfcCard(
    val id: Long,
    val label: String,
    val kind: NfcCardKind,
    val uid: String,
    val atqa: String,
    val sak: String,
    val sectorBlocks: List<String> = emptyList(),
    val transitSystem: String = "",
    val transitSerial: String = "",
    val balanceCents: Int = 0,
    val pan: String = "",
    val expiry: String = "",
    val holder: String = "",
    val serviceCode: String = "201",
    val aid: String = "A0000000031010",
    val appLabel: String = "VISA CREDIT",
    val atc: Int = 1,
    val notes: String = "",
    /** Recorded ISO 7816 exchanges in `APDU:<command>=<response>` form, replayed by HCE. */
    val apduTranscript: List<String> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
) {
    val balanceLabel: String
        get() = String.format(java.util.Locale.US, "R$ %.2f", balanceCents / 100.0)

    /**
     * EMV track-2 equivalent (PAN 'D' expiry service-code, then discretionary filler) for
     * cards captured without a magnetic stripe. Blank when no PAN is stored, so callers
     * can fall back to a placeholder.
     */
    val track2: String
        get() = if (pan.isBlank()) {
            ""
        } else {
            pan + "D" + expiry.ifBlank { "2912" } + serviceCode.ifBlank { "201" } + "0000000000"
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("kind", kind.name)
        put("uid", uid)
        put("atqa", atqa)
        put("sak", sak)
        put("sectorBlocks", JSONArray(sectorBlocks))
        put("transitSystem", transitSystem)
        put("transitSerial", transitSerial)
        put("balanceCents", balanceCents)
        put("pan", pan)
        put("expiry", expiry)
        put("holder", holder)
        put("serviceCode", serviceCode)
        put("aid", aid)
        put("appLabel", appLabel)
        put("atc", atc)
        put("notes", notes)
        put("apduTranscript", JSONArray(apduTranscript))
        put("createdAtMillis", createdAtMillis)
    }

    companion object {
        fun fromJson(json: JSONObject): NfcCard {
            val blocks = ArrayList<String>()
            val array = json.optJSONArray("sectorBlocks")
            if (array != null) {
                for (index in 0 until array.length()) {
                    val block = array.optString(index)
                    if (block.isNotBlank()) blocks += block
                }
            }
            val transcript = ArrayList<String>()
            val apduArray = json.optJSONArray("apduTranscript")
            if (apduArray != null) {
                for (index in 0 until apduArray.length()) {
                    val line = apduArray.optString(index)
                    if (line.isNotBlank()) transcript += line
                }
            }
            return NfcCard(
                id = json.optLong("id", System.currentTimeMillis()),
                label = json.optString("label", "Cartão"),
                kind = runCatching { NfcCardKind.valueOf(json.optString("kind", "TRANSIT")) }
                    .getOrDefault(NfcCardKind.TRANSIT),
                uid = json.optString("uid"),
                atqa = json.optString("atqa"),
                sak = json.optString("sak"),
                sectorBlocks = blocks,
                transitSystem = json.optString("transitSystem"),
                transitSerial = json.optString("transitSerial"),
                balanceCents = json.optInt("balanceCents"),
                pan = json.optString("pan"),
                expiry = json.optString("expiry"),
                holder = json.optString("holder"),
                serviceCode = json.optString("serviceCode", "201"),
                aid = json.optString("aid", "A0000000031010"),
                appLabel = json.optString("appLabel", "VISA CREDIT"),
                atc = json.optInt("atc", 1),
                notes = json.optString("notes"),
                apduTranscript = transcript,
                createdAtMillis = json.optLong("createdAtMillis", System.currentTimeMillis()),
            )
        }
    }
}

object CardLabStore {
    private const val PREFS = "nfc_card_lab"
    private const val KEY_CARDS = "cards"
    private const val KEY_ACTIVE = "active_card_id"

    @Volatile
    private var cached: List<NfcCard>? = null

    @Volatile
    private var cachedActive: NfcCard? = null

    @Synchronized
    fun load(context: Context): List<NfcCard> {
        cached?.let { return it }
        val raw = prefs(context).getString(KEY_CARDS, null)
        val cards = if (raw == null) {
            seed().also { save(context, it) }
        } else {
            runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        add(NfcCard.fromJson(item))
                    }
                }
            }.getOrDefault(seed())
        }
        cached = cards
        return cards
    }

    @Synchronized
    fun save(context: Context, cards: List<NfcCard>) {
        val array = JSONArray()
        cards.forEach { array.put(it.toJson()) }
        prefs(context).edit().putString(KEY_CARDS, array.toString()).apply()
        cached = cards
        val activeId = prefs(context).getLong(KEY_ACTIVE, -1L)
        cachedActive = cards.firstOrNull { it.id == activeId }
    }

    fun upsert(context: Context, card: NfcCard) {
        val current = load(context)
        val next = if (current.any { it.id == card.id }) {
            current.map { if (it.id == card.id) card else it }
        } else {
            listOf(card) + current
        }
        save(context, next)
    }

    fun delete(context: Context, id: Long) {
        val next = load(context).filterNot { it.id == id }
        save(context, next)
        if (activeId(context) == id) clearActive(context)
    }

    fun clearAll(context: Context) {
        save(context, emptyList())
        clearActive(context)
    }

    fun setActive(context: Context, card: NfcCard?) {
        if (card == null) {
            clearActive(context)
        } else {
            prefs(context).edit().putLong(KEY_ACTIVE, card.id).apply()
            cachedActive = card
        }
    }

    fun clearActive(context: Context) {
        prefs(context).edit().remove(KEY_ACTIVE).apply()
        cachedActive = null
    }

    fun active(context: Context): NfcCard? {
        cachedActive?.let { return it }
        val id = activeId(context) ?: return null
        return load(context).firstOrNull { it.id == id }.also { cachedActive = it }
    }

    fun activeId(context: Context): Long? {
        val value = prefs(context).getLong(KEY_ACTIVE, -1L)
        return if (value > 0) value else null
    }

    /**
     * The HCE service runs in the same app process. This entry point avoids a
     * disk read on every APDU while still respecting the persisted selection.
     */
    fun activeForService(context: Context): NfcCard? = active(context)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun seed(): List<NfcCard> {
        val now = System.currentTimeMillis()
        return listOf(
            NfcCard(
                id = 1L,
                label = "Bilhete Único - estudo",
                kind = NfcCardKind.TRANSIT,
                uid = "A1B2C3D4",
                atqa = "0400",
                sak = "08",
                sectorBlocks = listOf(
                    "00000000000000000000000000000000",
                    "A1B2C3D40804006263646566676869",
                    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
                    "00000000000000000000000000000000",
                ),
                transitSystem = "SPTrans / Bilhete Único (MIFARE Classic 1K)",
                transitSerial = "00048213",
                balanceCents = 1250,
                notes = "Cartão sintético de laboratório. Nenhum saldo real.",
                createdAtMillis = now,
            ),
            NfcCard(
                id = 2L,
                label = "MetroCard - estudo",
                kind = NfcCardKind.TRANSIT,
                uid = "5A6B7C8D",
                atqa = "0400",
                sak = "08",
                sectorBlocks = listOf(
                    "5A6B7C8D080400006263646566676869",
                    "00000000000000000000000000000000",
                    "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF",
                    "00000000000000000000000000000000",
                ),
                transitSystem = "MTA MetroCard (MIFARE Classic 1K)",
                transitSerial = "00077120",
                balanceCents = 2750,
                notes = "Dump sintético de MetroCard para o leitor de transporte.",
                createdAtMillis = now,
            ),
            NfcCard(
                id = 3L,
                label = "Visa test card - EMV",
                kind = NfcCardKind.EMV,
                uid = "04DEADBEEF1234",
                atqa = "0344",
                sak = "20",
                pan = "4111111111111111",
                expiry = "2912",
                holder = "OPERADOR PESQUISA",
                serviceCode = "201",
                aid = "A0000000031010",
                appLabel = "VISA CREDIT",
                atc = 1,
                notes = "PAN de teste público da Visa. Não emite cobrança.",
                createdAtMillis = now,
            ),
        )
    }
}
