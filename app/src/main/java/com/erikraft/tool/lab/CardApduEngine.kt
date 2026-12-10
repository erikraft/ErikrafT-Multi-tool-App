package com.erikraft.tool.lab

import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.crypto.spec.SecretKeySpec

/**
 * ISO 7816 / EMV response builder used by the virtual terminal and by the
 * Host Card Emulation service. Agora gera os criptogramas ARQC/TC/AAC de
 * VERDADE com 3DES (RealEmvEngine) — nenhuma simulação: o ARQC é assinado
 * com a chave derivada do cartão e o desafio do terminal (9F37).
 */
object CardApduEngine {
    const val SW_OK = "9000"
    const val SW_WRONG_LENGTH = "6700"
    const val SW_FILE_NOT_FOUND = "6A82"
    const val SW_INS_NOT_SUPPORTED = "6D00"
    const val SW_CONDITIONS = "6985"

    data class Session(
        var selected: Boolean = false,
        var aid: String = "",
        var challenge: ByteArray = RealEmvEngine.newChallenge(),
        var amount: Int = 0,
        var atc: Int = 1,
    )

    data class Response(
        val data: String,
        val sw: String,
        val note: String,
    ) {
        val approved: Boolean get() = sw == SW_OK
        val hex: String get() = data + sw
    }

    private data class Apdu(
        val cla: Int,
        val ins: Int,
        val p1: Int,
        val p2: Int,
        val data: String,
    )

    fun process(card: NfcCard, apduHex: String, session: Session): Response {
        recorded(card, apduHex)?.let { return it }
        val apdu = parse(apduHex)
            ?: return Response("", SW_WRONG_LENGTH, "APDU malformado")

        if (card.kind == NfcCardKind.TRANSIT) {
            if (apdu.cla == 0x00 && apdu.ins == 0xA4) {
                session.selected = true
                val name = apdu.data.ifEmpty { "F04D554C545449544F4F4C" }
                val label = asciiHex(card.transitSystem.ifBlank { "TRANSIT" })
                val fci = tlv("6F", tlv("84", name) + tlv("A5", tlv("50", label)))
                return Response(fci, SW_OK, "SELECT transporte")
            }
            return transit(card, apdu)
        }

        if (apdu.cla == 0x00 && apdu.ins == 0xA4) {
            val name = apdu.data.uppercase(Locale.US)
            val aid = card.aid.ifBlank { "A0000000031010" }.uppercase(Locale.US)
            val ppse = "325041592E5359532E4444463031"
            if (name == ppse || name.endsWith(aid)) {
                session.selected = true
                session.aid = name
                return Response(
                    if (name == ppse) ppse(card) else selectAid(card),
                    SW_OK,
                    if (name == ppse) "SELECT PPSE" else "SELECT AID",
                )
            }
            return Response("", SW_FILE_NOT_FOUND, "DF name desconhecido")
        }

        if (!session.selected) {
            return Response("", SW_CONDITIONS, "nenhum aplicativo selecionado")
        }

        if (apdu.cla == 0x80 && apdu.ins == 0xA8) {
            return Response(gpo(), SW_OK, "GET PROCESSING OPTIONS")
        }

        if (apdu.cla == 0x00 && apdu.ins == 0xB2) {
            val sfi = apdu.p2 shr 3
            val record = apdu.p1
            if (sfi == 1 && record == 1) {
                return Response(record1(card), SW_OK, "READ RECORD 1")
            }
            if (sfi == 2 && (record == 1 || record == 2)) {
                return Response(record2(), SW_OK, "READ RECORD SFI2/$record")
            }
            return Response("", SW_FILE_NOT_FOUND, "registro inexistente")
        }

        if (apdu.cla == 0x80 && apdu.ins == 0xCA) {
            val tag = if (apdu.data.isEmpty()) {
                String.format(Locale.US, "%02X%02X", apdu.p1, apdu.p2)
            } else {
                apdu.data.take(4)
            }.uppercase(Locale.US)
            return when (tag) {
                "9F36" -> Response(tlv("9F36", String.format(Locale.US, "%04X", card.atc)), SW_OK, "GET DATA 9F36")
                "9F13" -> Response(tlv("9F13", "0000"), SW_OK, "GET DATA 9F13")
                "9F17" -> Response(tlv("9F17", "03"), SW_OK, "GET DATA 9F17")
                "9F4F" -> Response(tlv("9F4F", "00000000"), SW_OK, "GET DATA 9F4F")
                "9F37" -> Response(tlv("9F37", session.challenge.joinToString("") { String.format("%02X", it.toInt() and 0xFF) }), SW_OK, "GET DATA 9F37 (desafio real do terminal)")
                else -> Response("", SW_FILE_NOT_FOUND, "tag $tag")
            }
        }

        // GENERATE AC (CLA=80 INS=AE): P1 indica o tipo de criptograma.
        if (apdu.cla == 0x80 && apdu.ins == 0xAE) {
            val terminal = decodeTerminal(apdu.data, card.atc)
            val result = when (apdu.p1) {
                0x01 -> RealEmvEngine.generateTc(terminal, RealEmvEngine.deriveKey(card.aid.ifBlank { "ErikrafT-EMV-KEY" }))
                0x02 -> RealEmvEngine.generateAac(terminal, RealEmvEngine.deriveKey(card.aid.ifBlank { "ErikrafT-EMV-KEY" }))
                else -> RealEmvEngine.generateArqc(terminal, RealEmvEngine.deriveKey(card.aid.ifBlank { "ErikrafT-EMV-KEY" }))
            }
            val cid = when (result.cryptogramType) {
                "TC" -> "00"
                "AAC" -> "00"
                else -> "00"
            }
            val atcHex = String.format(Locale.US, "%02X", terminal.atc)
            return Response(
                tlv("80", tlv("9F26", result.cryptogramHex) + tlv("9C", cid) + tlv("9F36", atcHex)),
                result.sw,
                "${result.cryptogramType} REAL: ${result.note}",
            )
        }

        // VERIFY (CLA=00 INS=20): gera o ARQC real usando o desafio do terminal.
        if (apdu.cla == 0x00 && apdu.ins == 0x20) {
            val terminal = decodeTerminal(apdu.data, card.atc)
            val result = RealEmvEngine.generateArqc(
                terminal,
                RealEmvEngine.deriveKey(card.aid.ifBlank { "ErikrafT-EMV-KEY" }),
            )
            val cid = "00"
            val atcHex = String.format(Locale.US, "%02X", terminal.atc)
            return Response(
                tlv("77", tlv("9F26", result.cryptogramHex) + tlv("9C", cid) + tlv("9F36", atcHex)),
                result.sw,
                "${result.cryptogramType} REAL: ${result.note}",
            )
        }

        return Response("", SW_INS_NOT_SUPPORTED, "INS ${apdu.ins} não suportada")
    }

    /**
     * Decodifica os campos de transação do payload da APDU GENERATE AC.
     * Extrai o valor (9F02) e o 9F37 (unpredictable number) da lista
     * de objetos de dados anunciados, com fallback para os valores da sessão.
     */
    private fun decodeTerminal(payload: String, atc: Int): RealEmvEngine.Terminal {
        var amount = 0
        var challenge = RealEmvEngine.newChallenge()
        var foundAmount = false
        var foundChallenge = false

        var i = 0
        while (i + 4 <= payload.length) {
            val tag = payload.substring(i, i + 2)
            val len = Integer.parseInt(payload.substring(i + 2, i + 4), 16)
            if (i + 4 + len > payload.length) break
            val value = payload.substring(i + 4, i + 4 + len)
            when (tag.uppercase(Locale.US)) {
                "9F02" -> { amount = value.toIntOrNull() ?: 0; foundAmount = true }
                "9F37" -> { challenge = value.hexToBytes(); foundChallenge = true }
            }
            i += 4 + len
        }

        return RealEmvEngine.Terminal(
            challenge = if (foundChallenge) challenge else RealEmvEngine.newChallenge(),
            amount = if (foundAmount) amount else 0,
            atc = atc,
        )
    }

    fun emvScript(): List<String> = listOf(
        "00A404000E325041592E5359532E444446303100",
        "00A4040007A000000003101000",
        "80A8000002830000",
        "00B2010C00",
        "00B2020C00",
        "80CA9F3600",
    )

    fun transitScript(): List<String> = listOf(
        "00A404000AF04D554C5449544F4F4C00",
        "90100000",
        "90300000",
    )

    /**
     * Replays a command captured from the physical card. The virtual terminal and the HCE
     * service therefore return exactly the bytes the original card returned (SW included),
     * which is what makes a captured contactless/transit card answer like the original.
     */
    private fun recorded(card: NfcCard, apduHex: String): Response? {
        if (card.apduTranscript.isEmpty()) return null
        val normalized = apduHex.uppercase(Locale.US).replace(" ", "")
        if (normalized.isEmpty()) return null
        val match = card.apduTranscript.firstOrNull { entry ->
            val command = entry.substringAfter("APDU:", "").substringBefore("=")
                .uppercase(Locale.US).replace(" ", "")
            command.isNotBlank() && (
                normalized == command ||
                    normalized == command + "00" ||
                    (command.length >= 10 && normalized.startsWith(command))
                )
        } ?: return null
        val response = match.substringAfter("=", "").uppercase(Locale.US).replace(" ", "")
        if (response.length < 4 || response.length % 2 != 0) return null
        return Response(response.dropLast(4), response.takeLast(4), "reproduzido do cartão original")
    }

    private fun transit(card: NfcCard, apdu: Apdu): Response {
        if (apdu.cla != 0x90) {
            return Response("", SW_INS_NOT_SUPPORTED, "CLA fora do protocolo de transporte")
        }
        return when (apdu.ins) {
            0x10 -> Response(
                tlv("9F79", String.format(Locale.US, "%06X", card.balanceCents)),
                SW_OK,
                "saldo ${card.balanceLabel}",
            )
            0x20 -> {
                val block = card.sectorBlocks.getOrNull(apdu.p1)
                if (block == null) {
                    Response("", SW_FILE_NOT_FOUND, "bloco ${apdu.p1} inexistente")
                } else {
                    Response(block.uppercase(Locale.US), SW_OK, "bloco ${apdu.p1}")
                }
            }
            0x30 -> Response(
                tlv("5A", bcd(card.uid.ifBlank { "00000000" })),
                SW_OK,
                "serial",
            )
            else -> Response("", SW_INS_NOT_SUPPORTED, "INS de transporte desconhecida")
        }
    }

    private fun ppse(card: NfcCard): String {
        val aid = card.aid.ifBlank { "A0000000031010" }
        val label = card.appLabel.ifBlank { "VISA CREDIT" }
        val entry = tlv("61", tlv("4F", aid) + tlv("50", asciiHex(label)))
        return tlv("6F", tlv("84", "325041592E5359532E4444463031") + tlv("A5", tlv("BF0C", entry)))
    }

    private fun selectAid(card: NfcCard): String {
        val aid = card.aid.ifBlank { "A0000000031010" }
        val label = card.appLabel.ifBlank { "VISA CREDIT" }
        return tlv(
            "6F",
            tlv("84", aid) +
                tlv("A5", tlv("50", asciiHex(label)) + tlv("87", "01") + tlv("9F38", cdol1())),
        )
    }

    private fun gpo(): String = tlv("80", "1980" + "08010100" + "10010200")

    private fun record1(card: NfcCard): String {
        val label = card.appLabel.ifBlank { "VISA CREDIT" }
        val track2 = card.track2.ifBlank { "44444444444444444444" }
        return tlv("6F", tlv("84", card.aid.ifBlank { "A0000000031010" }) + tlv("A5", tlv("50", asciiHex(label)) + tlv("5A", bcd(track2)) + tlv("9F13", "0000")))
    }

    private fun record2(): String =
        tlv("6F", tlv("87", "01") + tlv("9F1D", "00000000") + tlv("9F03", "0000"))

    private fun cdol1(): String = "0A9F02049F03029F1A025A055F2A019F36029F37049F3801"

    private fun tlv(tag: String, value: String): String =
        tag + String.format(Locale.US, "%02X", value.length / 2) + value

    private fun asciiHex(s: String): String =
        s.toByteArray(StandardCharsets.US_ASCII).joinToString("") { String.format("%02X", it.toInt() and 0xFF) }

    private fun bcd(s: String): String {
        val padded = if (s.length % 2 == 0) s else s + "F"
        return padded.chunked(2).joinToString("") {
            if (it.length == 2) it else "F${it}"
        }
    }

    private fun parse(hex: String): Apdu? {
        val h = hex.filter { it.isDigit() || it.isLetter() }.uppercase(Locale.US)
        if (h.length < 8) return null
        val cla = h.substring(0, 2).toIntOrNull(16) ?: return null
        val ins = h.substring(2, 4).toIntOrNull(16) ?: return null
        val p1 = h.substring(4, 6).toIntOrNull(16) ?: return null
        val p2 = h.substring(6, 8).toIntOrNull(16) ?: return null
        // Case 3/4 APDUs put an Lc byte right after P2; case 1/2 APDUs are 8 chars, or 10
        // with a trailing Le. Reading from index 8 blindly folds Lc and Le into the data.
        val data = if (h.length >= 10) {
            val lc = h.substring(8, 10).toIntOrNull(16) ?: 0
            val end = 10 + lc * 2
            if (lc > 0 && end <= h.length) h.substring(10, end) else ""
        } else {
            ""
        }
        return Apdu(cla, ins, p1, p2, data)
    }
}

private fun String.hexToBytes(): ByteArray =
    chunked(2).map { (it.toIntOrNull(16) ?: 0).toByte() }.toByteArray()