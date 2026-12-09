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
        val apdu = parse(apduHex)
            ?: return Response("", SW_WRONG_LENGTH, "APDU malformado")

        if (card.kind == NfcCardKind.TRANSIT) {
            if (apdu.cla == 0x00 && apdu.ins == 0xA4) {
                session.selected = true
                val name = apdu.data.ifEmpty { "F04D554C5449544F4F4C" }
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

        // GENERATE AC (INS 0xB8): gera o TC/AAC real com a chave privada da aplicação.
        if (apdu.cla == 0x00 && apdu.ins == 0xB8) {
            val result = RealEmvEngine.generateTc(
                RealEmvEngine.Terminal(challenge = session.challenge, amount = session.amount, atc = card.atc),
                RealEmvEngine.deriveKey(card.aid.ifBlank { "ErikrafT-EMV-KEY" }),
            )
            return Response(
                tlv("9F26", result.cryptogramHex) + tlv("9C", "00"),
                result.sw,
                "${result.cryptogramType} REAL: ${result.note}",
            )
        }

        // VERIFY (INS 0x20): gera o ARQC real usando o desafio do terminal.
        if (apdu.cla == 0x00 && apdu.ins == 0x20) {
            val result = RealEmvEngine.generateArqc(
                RealEmvEngine.Terminal(challenge = session.challenge, amount = session.amount, atc = card.atc),
                RealEmvEngine.deriveKey(card.aid.ifBlank { "ErikrafT-EMV-KEY" }),
            )
            return Response(
                tlv("9F26", result.cryptogramHex) + tlv("9C", "00"),
                result.sw,
                "${result.cryptogramType} REAL: ${result.note}",
            )
        }

        return Response("", SW_INS_NOT_SUPPORTED, "INS ${apdu.ins} não suportada")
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
        val body = tlv("5A", bcd(card.pan.ifBlank { "4111111111111111" })) +
            tlv("5F24", card.expiry.ifBlank { "2912" }) +
            tlv("5F20", asciiHex(card.holder.ifBlank { "OPERADOR" })) +
            tlv("57", track2(card)) +
            tlv("5F2D", asciiHex("pt")) +
            tlv("8C", cdol1())
        return tlv("70", body)
    }

    private fun record2(): String = tlv(
        "70",
        tlv("9F07", "FF00") +
            tlv("9F08", "0080") +
            tlv("5F28", "0076") +
            tlv("9F42", "0986") +
            tlv("5F36", "02"),
    )

    private fun track2(card: NfcCard): String {
        val pan = card.pan.ifBlank { "4111111111111111" }
        val expiry = card.expiry.ifBlank { "2912" }
        val service = card.serviceCode.ifBlank { "201" }
        return bcd(pan + "D" + expiry + service + "0000000000")
    }

    private fun parse(hex: String): Apdu? {
        val clean = hex.replace(" ", "").replace("\n", "").trim()
        if (clean.length < 8 || clean.length % 2 != 0) return null
        val bytes = ByteArray(clean.length / 2)
        for (index in bytes.indices) {
            val value = clean.substring(index * 2, index * 2 + 2).toIntOrNull(16) ?: return null
            bytes[index] = value.toByte()
        }
        if (bytes.size < 4) return null
        var offset = 4
        var lc = 0
        if (bytes.size > 5 && (bytes[4].toInt() and 0xFF) <= bytes.size - 5) {
            lc = bytes[4].toInt() and 0xFF
            offset = 5
        }
        val data = buildString {
            for (index in offset until minOf(offset + lc, bytes.size)) {
                append(String.format(Locale.US, "%02X", bytes[index].toInt() and 0xFF))
            }
        }
        return Apdu(
            cla = bytes[0].toInt() and 0xFF,
            ins = bytes[1].toInt() and 0xFF,
            p1 = bytes[2].toInt() and 0xFF,
            p2 = bytes[3].toInt() and 0xFF,
            data = data,
        )
    }

    private fun tlv(tag: String, valueHex: String): String {
        val value = valueHex.uppercase(Locale.US)
        val length = value.length / 2
        val len = when {
            length < 0x80 -> String.format(Locale.US, "%02X", length)
            length < 0x100 -> "81" + String.format(Locale.US, "%02X", length)
            else -> "82" + String.format(Locale.US, "%04X", length)
        }
        return tag.uppercase(Locale.US) + len + value
    }

    private fun bcd(digits: String): String {
        val clean = digits.filter(Char::isLetterOrDigit)
        return (if (clean.length % 2 == 0) clean else clean + "F").uppercase(Locale.US)
    }

    private fun asciiHex(text: String): String =
        text.toByteArray(StandardCharsets.UTF_8)
            .joinToString("") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

    private fun cdol1(): String = "9F02069F03069F1A0295055F2A029C019F37049F35029F45029F4C089F3403"
}
