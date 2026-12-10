package com.erikraft.tool.nfc

import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.nfc.tech.NfcA
import com.erikraft.tool.nfc.db.NfcScanEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

object NfcTagAnalyzer {
    suspend fun analyzeIntent(intent: Intent): NfcScanEntity? = withContext(Dispatchers.IO) {
        val action = intent.action ?: return@withContext null
        if (
            action != NfcAdapter.ACTION_TAG_DISCOVERED &&
                action != NfcAdapter.ACTION_TECH_DISCOVERED &&
                action != NfcAdapter.ACTION_NDEF_DISCOVERED
        ) {
            return@withContext null
        }

        val tag: Tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG) ?: return@withContext null
        val uidHex = tag.id?.toHexString(sep = " ")?.uppercase(Locale.US).orEmpty()
        val techSimple = tag.techList.orEmpty().map { it.substringAfterLast('.') }
        val techListCsv = techSimple.joinToString(", ")

        var writable: Boolean? = null
        var maxSizeBytes: Int? = null
        var ndefRecordType: String? = null
        var ndefContent: String? = null
        var ndefHex: String? = null

        val ndef = Ndef.get(tag)
        if(ndef != null) {
            try {
                ndef.connect()
                writable = runCatching { ndef.isWritable }.getOrNull()
                maxSizeBytes = runCatching { ndef.maxSize }.getOrNull()
                val msg = runCatching { ndef.ndefMessage ?: ndef.cachedNdefMessage }.getOrNull()
                if(msg != null) {
                    val summary = summarizeNdef(msg)
                    ndefRecordType = summary.recordType
                    ndefContent = summary.content
                    ndefHex = summary.rawHex
                }
            } catch (_: Exception) {

            } finally {
                runCatching { ndef.close() }
            }
        }

        val ntag = detectNtag21x(tag)
        val isReadOnly = writable?.not()
        val emv = detectEmvFull(tag)

        val (type, emvDetected, emvInfo) = if(emv != null) {
            Triple("EMV Contactless", true, emv)
        } else if(ndefRecordType != null) {
            Triple("NDEF", false, null)
        } else if(techSimple.contains("IsoDep")) {
            Triple("NFC Type 4 Tag", false, null)
        } else {
            Triple("�����", false, null)
        }

        val (passwordSupported, passwordEnabled) = if(ntag != null) {
            val config = readNtagConfig(tag, ntag.configStartPage, ntag.lastUserPage)
            true to config?.passwordProtectionEnabled
        } else {
            null to null
        }

        val verdict = buildString {
            if(ntag != null) {
                append("NTAG: ${ntag.name}")
            } else {
                append("��� �����: ����������")
            }

            if(isReadOnly == true) append(" � Read-only")
            if(passwordSupported == true) {
                when(passwordEnabled) {
                    true -> append(" � Password: ��������")
                    false -> append(" � Password: ���������")
                    null -> append(" � Password: ����������")
                }
            }
            if(emvDetected) append(" � EMV")
        }

        NfcScanEntity(
            scannedAtMillis = System.currentTimeMillis(),
            uidHex = uidHex.ifBlank { "�" },
            type = type,
            techListCsv = techListCsv.ifBlank { "�" },
            writable = writable,
            maxSizeBytes = maxSizeBytes,
            ndefRecordType = ndefRecordType,
            ndefContent = ndefContent,
            ndefHex = ndefHex,
            ntagType = ntag?.name,
            isReadOnly = isReadOnly,
            passwordProtectionSupported = passwordSupported,
            passwordProtectionEnabled = passwordEnabled,
            analysisVerdict = verdict,
            emvDetected = emvDetected,
            emvInfo = emvInfo,
        )
    }

    private data class NtagInfo(
        val name: String,
        val configStartPage: Int,
        val lastUserPage: Int,
    )

    private data class NtagConfig(
        val passwordProtectionEnabled: Boolean?,
    )

    private fun detectNtag21x(tag: Tag): NtagInfo? {
        val nfcA = NfcA.get(tag) ?: return null
        return try {
            nfcA.connect()
            val resp = nfcA.transceive(byteArrayOf(0x60.toByte()))
            if(resp.size < 7) return null
            val storage = resp[6].toInt() and 0xFF
            when(storage) {
                0x0F -> NtagInfo(name = "NTAG213", configStartPage = 0x29, lastUserPage = 0x27)
                0x11 -> NtagInfo(name = "NTAG215", configStartPage = 0x83, lastUserPage = 0x81)
                0x13 -> NtagInfo(name = "NTAG216", configStartPage = 0xE3, lastUserPage = 0xE1)
                else -> null
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { nfcA.close() }
        }
    }

    private fun readNtagConfig(tag: Tag, configStartPage: Int, lastUserPage: Int): NtagConfig? {
        val nfcA = NfcA.get(tag) ?: return null
        return try {
            nfcA.connect()
            val resp = nfcA.transceive(byteArrayOf(0x30.toByte(), configStartPage.toByte()))
            if(resp.size < 4) return null
            val auth0 = resp[3].toInt() and 0xFF
            val enabled = when {
                auth0 == 0xFF -> false
                auth0 <= lastUserPage -> true
                else -> false
            }
            NtagConfig(passwordProtectionEnabled = enabled)
        } catch (_: Exception) {
            NtagConfig(passwordProtectionEnabled = null)
        } finally {
            runCatching { nfcA.close() }
        }
    }

    private fun detectEmv(tag: Tag): String? {
        val isoDep = IsoDep.get(tag) ?: return null
        return try {
            isoDep.connect()
            isoDep.timeout = 5_000
            val ppse = byteArrayOf(
                0x00.toByte(), 0xA4.toByte(), 0x04.toByte(), 0x00.toByte(),
                0x0E.toByte(),
                0x32.toByte(), 0x50.toByte(), 0x41.toByte(), 0x59.toByte(), 0x2E.toByte(), 0x53.toByte(), 0x59.toByte(),
                0x53.toByte(), 0x2E.toByte(), 0x44.toByte(), 0x44.toByte(), 0x46.toByte(), 0x30.toByte(), 0x31.toByte(),
                0x00.toByte(),
            )
            val resp = isoDep.transceive(ppse)
            if(resp.size < 2) return null
            val sw1 = resp[resp.size - 2].toInt() and 0xFF
            val sw2 = resp[resp.size - 1].toInt() and 0xFF
            if(sw1 == 0x90 && sw2 == 0x00) {
                val body = resp.copyOf(resp.size - 2)
                val aids = extractTlvValues(body, 0x4F).map { it.toHexString(sep = "").uppercase(Locale.US) }
                val appLabels = extractTlvValues(body, 0x50)
                    .mapNotNull { decodePrintable(it) }
                    .distinct()
                val paymentSystem = detectPaymentSystem(aids, appLabels)

                return buildString {
                    appendLine("���: EMV Contactless")
                    appendLine("��������: ISO 14443-4")
                    appendLine("��������� APDU: ��")
                    appendLine("��������� �������: ${paymentSystem ?: "�� ����������"}")
                    appendLine("���������� �� �����: ${aids.size}")
                    appendLine("AID: ${if(aids.isNotEmpty()) aids.joinToString(", ") else "�"}")
                    append("PPSE: 2PAY.SYS.DDF01")
                    if(appLabels.isNotEmpty()) {
                        appendLine()
                        append("����� ����������: ${appLabels.joinToString(", ")}")
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { isoDep.close() }
        }
    }

    /**
     * Full contactless read: PPSE → SELECT AID → GPO → READ RECORD for the first application,
     * then a best-effort MIFARE Classic dump with the well-known transport keys. Every exchange
     * is recorded in `APDU:<cmd>=<rsp>` form so [com.erikraft.tool.lab.CardApduEngine] can replay
     * the real card answers through HCE.
     */
    private fun detectEmvFull(tag: Tag): String? {
        val isoDep = IsoDep.get(tag) ?: return null
        val transcript = mutableListOf<String>()
        var atqa = ""
        var sak = ""
        runCatching {
            val nfcA = NfcA.get(tag)
            if (nfcA != null) {
                nfcA.connect()
                atqa = bytesToHex(nfcA.atqa)
                sak = bytesToHex(byteArrayOf(nfcA.sak.toByte()))
                nfcA.close()
            }
        }
        fun send(command: ByteArray): ByteArray {
            val response = runCatching { isoDep.transceive(command) }.getOrElse { ByteArray(0) }
            if (response.isNotEmpty()) transcript += "APDU:${bytesToHex(command)}=${bytesToHex(response)}"
            return response
        }
        fun ok(response: ByteArray): Boolean =
            response.size >= 2 && (response[response.size - 2].toInt() and 0xFF) == 0x90 &&
                (response[response.size - 1].toInt() and 0xFF) == 0x00
        fun body(response: ByteArray): ByteArray =
            if (response.size >= 2) response.copyOf(response.size - 2) else ByteArray(0)

        return try {
            isoDep.connect()
            isoDep.timeout = 6_000
            val ppseResponse = send(hexToBytes("00A404000E325041592E5359532E444446303100"))
            if (!ok(ppseResponse)) {
                isoDep.close()
                return null
            }
            val ppseBody = body(ppseResponse)
            val aids = extractTlvValues(ppseBody, 0x4F)
                .map { bytesToHex(it) }
                .distinct()
                .take(4)
            val labels = extractTlvValues(ppseBody, 0x50).mapNotNull { decodePrintable(it) }.distinct()
            val paymentSystem = detectPaymentSystem(aids, labels)

            val panCandidates = mutableListOf<String>()
            val expiries = mutableListOf<String>()
            val holders = mutableListOf<String>()
            val appLabels = mutableListOf<String>()
            var usedAid = aids.firstOrNull().orEmpty()
            val recordBodies = mutableListOf<ByteArray>()

            aids.forEach { aid ->
                if (usedAid.isNotEmpty() && aid != usedAid) return@forEach
                val selectCommand = hexToBytes("00A40400" + String.format(Locale.US, "%02X", aid.length / 2) + aid + "00")
                val selectResponse = send(selectCommand)
                if (!ok(selectResponse)) return@forEach
                usedAid = aid
                val fci = body(selectResponse)
                appLabels += extractTlvValues(fci, 0x50).mapNotNull { decodePrintable(it) }
                extractTlvValues(fci, 0x84).firstOrNull()?.let { panCandidates += bytesToHex(it) }

                val gpoResponse = send(hexToBytes("80A8000002830000"))
                if (!ok(gpoResponse)) return@forEach
                recordBodies += body(gpoResponse)

                for (sfi in 1..4) {
                    for (record in 1..5) {
                        val p2 = ((sfi shl 3) or 0x04).toByte()
                        val command = byteArrayOf(0x00, 0xB2.toByte(), record.toByte(), p2, 0x00)
                        val response = send(command)
                        if (!ok(response)) break
                        recordBodies += body(response)
                    }
                }
            }

            recordBodies.forEach { data ->
                extractTlvValues(data, 0x5A).forEach { panCandidates += bcdDigits(it) }
                extractTlvValues(data, 0x57).forEach { track ->
                    val digits = bcdDigits(track)
                    val separator = digits.indexOf('D')
                    if (separator > 0) panCandidates += digits.substring(0, separator)
                    if (separator > 0 && digits.length >= separator + 5) {
                        expiries += digits.substring(separator + 1, separator + 5)
                    }
                }
                extractTlvValues(data, 0x5F24).forEach { expiries += bcdDigits(it) }
                extractTlvValues(data, 0x5F20).forEach { holders += decodePrintable(it).orEmpty() }
                extractTlvValues(data, 0x50).forEach { decodePrintable(it)?.let(appLabels::add) }
            }

            val pan = panCandidates.firstOrNull { it.length in 13..19 && it.all(Char::isDigit) }.orEmpty()
            val expiry = expiries.firstOrNull { it.length >= 4 }?.take(4).orEmpty()
            val holder = holders.firstOrNull { it.isNotBlank() }.orEmpty()

            val mifareDump = dumpMifareClassic(tag)
            mifareDump.blocks.forEach { transcript += it.second }

            buildString {
                appendLine("EMV Contactless")
                appendLine("BANDEIRA: ${paymentSystem ?: labels.firstOrNull() ?: "Desconhecida"}")
                appendLine("AID: ${usedAid.ifBlank { aids.firstOrNull().orEmpty() }}")
                if (pan.isNotBlank()) appendLine("PAN: $pan")
                if (expiry.isNotBlank()) appendLine("VALIDADE: $expiry")
                if (holder.isNotBlank()) appendLine("TITULAR: $holder")
                if (atqa.isNotBlank()) appendLine("ATQA: $atqa")
                if (sak.isNotBlank()) appendLine("SAK: $sak")
                mifareDump.blocks.forEach { (hex, _) -> appendLine("BLOCK: $hex") }
                if (appLabels.isNotEmpty()) appendLine("Aplicativos: ${appLabels.distinct().joinToString(", ")}")
                appendLine("Intercâmbios APDU gravados: ${transcript.count { it.startsWith("APDU:") }}")
                transcript.filter { it.startsWith("APDU:") }.forEach { appendLine(it) }
                append("PPSE: 2PAY.SYS.DDF01")
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { isoDep.close() }
        }
    }

    private data class MifareDump(val blocks: List<Pair<String, String>>)

    private fun dumpMifareClassic(tag: Tag): MifareDump {
        val classic = runCatching { android.nfc.tech.MifareClassic.get(tag) }.getOrNull() ?: return MifareDump(emptyList())
        val found = mutableListOf<Pair<String, String>>()
        return try {
            classic.connect()
            classic.timeout = 2_000
            val defaultKeys = listOf(
                android.nfc.tech.MifareClassic.KEY_DEFAULT,
                android.nfc.tech.MifareClassic.KEY_MIFARE_APPLICATION_DIRECTORY,
                android.nfc.tech.MifareClassic.KEY_NFC_FORUM,
            )
            for (sector in 0 until classic.sectorCount) {
                val authenticated = defaultKeys.any { key ->
                    runCatching { classic.authenticateSectorWithKeyA(sector, key) }.getOrDefault(false) ||
                        runCatching { classic.authenticateSectorWithKeyB(sector, key) }.getOrDefault(false)
                }
                if (!authenticated) continue
                val first = classic.sectorToBlock(sector)
                val count = classic.getBlockCountInSector(sector)
                for (index in 0 until count) {
                    val block = first + index
                    runCatching { classic.readBlock(block) }.getOrNull()?.let { data ->
                        found += bytesToHex(data) to "BLOCK:$block=${bytesToHex(data)}"
                    }
                }
            }
            MifareDump(found)
        } catch (_: Exception) {
            MifareDump(found)
        } finally {
            runCatching { classic.close() }
        }
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }

    private fun bcdDigits(bytes: ByteArray): String = buildString {
        bytes.forEach { byte ->
            val high = (byte.toInt() shr 4) and 0x0F
            val low = byte.toInt() and 0x0F
            append(if (high <= 9) high.toString() else "F")
            append(if (low <= 9) low.toString() else "F")
        }
    }.trimEnd('F')

    private fun detectPaymentSystem(aids: List<String>, appLabels: List<String>): String? {
        val aidUpper = aids.map { it.uppercase(Locale.US) }
        if(aidUpper.any { it.startsWith("A000000003") }) return "Visa"
        if(aidUpper.any { it.startsWith("A000000004") }) return "Mastercard"
        if(aidUpper.any { it.startsWith("A000000025") }) return "American Express"
        if(aidUpper.any { it.startsWith("A000000065") }) return "JCB"
        if(aidUpper.any { it.startsWith("A000000333") }) return "UnionPay"
        if(aidUpper.any { it.startsWith("A000000658") }) return "���"
        if(aidUpper.any { it.startsWith("A000000524") }) return "RuPay"
        if(aidUpper.any { it.startsWith("A000000152") }) return "Discover"

        val labelText = appLabels.joinToString(" ").uppercase(Locale.US)
        return when {
            "VISA" in labelText -> "Visa"
            "MASTERCARD" in labelText || "MAESTRO" in labelText -> "Mastercard"
            "AMEX" in labelText || "AMERICAN EXPRESS" in labelText -> "American Express"
            "JCB" in labelText -> "JCB"
            "UNIONPAY" in labelText -> "UnionPay"
            "MIR" in labelText || "���" in labelText -> "���"
            "RUPAY" in labelText -> "RuPay"
            "DISCOVER" in labelText -> "Discover"
            else -> null
        }
    }

    private fun extractTlvValues(data: ByteArray, targetTag: Int): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        collectTlvValues(data, targetTag, out)
        return out
    }

    private fun collectTlvValues(data: ByteArray, targetTag: Int, out: MutableList<ByteArray>) {
        var i = 0
        while(i < data.size) {
            val tagStart = i
            if(i >= data.size) break
            var first = data[i].toInt() and 0xFF
            i++

            if((first and 0x1F) == 0x1F) {
                while(i < data.size) {
                    val next = data[i].toInt() and 0xFF
                    i++
                    if((next and 0x80) == 0) break
                }
            }
            val tagEnd = i
            val tagBytes = data.copyOfRange(tagStart, tagEnd)
            val tagInt = tagBytes.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
            val isConstructed = (first and 0x20) != 0

            if(i >= data.size) break
            val lenFirst = data[i].toInt() and 0xFF
            i++

            val length = when {
                lenFirst < 0x80 -> lenFirst
                lenFirst == 0x80 -> break
                else -> {
                    val count = lenFirst and 0x7F
                    if(count == 0 || i + count > data.size) break
                    var l = 0
                    repeat(count) {
                        l = (l shl 8) or (data[i].toInt() and 0xFF)
                        i++
                    }
                    l
                }
            }
            if(length < 0 || i + length > data.size) break
            val value = data.copyOfRange(i, i + length)
            i += length

            if(tagInt == targetTag) out += value
            if(isConstructed) collectTlvValues(value, targetTag, out)
        }
    }

    private fun decodePrintable(bytes: ByteArray): String? {
        if(bytes.isEmpty()) return null
        val raw = bytes.toString(Charsets.UTF_8).trim()
        if(raw.isBlank()) return null
        if(raw.any { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' }) return null
        return raw
    }
}
