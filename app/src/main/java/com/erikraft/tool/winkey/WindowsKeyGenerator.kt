package com.erikraft.tool.winkey

import java.security.SecureRandom

/**
 * GERADOR DE CHAVES DE ATIVAÇÃO DO WINDOWS — "chuta" possibilidades.
 *
 * Formato fixo: 5 grupos de 5 caracteres separados por hífen (25 chars).
 * Cada char é alfanumérico (letra maiúscula A–Z ou dígito 0–9).
 *
 * Como o Windows não publica o algoritmo de validação (a chave é checada
 * contra o catálogo de licenciamento), este gerador "chuta" combinações
 * válidas de formato e aplica os prefixos conhecidos por edição, gerando
 * candidatas plausíveis para você testar.
 */
object WindowsKeyGenerator {

    /** Alfabeto completo de 36 símbolos (A–Z + 0–9). */
    private val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray()

    /** Prefixos típicos por edição (usados para direcionar o chute). */
    data class Edition(val name: String, val prefix: String, val hint: String)

    val EDITIONS = listOf(
        Edition("Windows 10 Home", "TX9XD", "Chave de mídia/instalação"),
        Edition("Windows 10 Pro", "W269N", "Chave de mídia/instalação"),
        Edition("Windows 11 Home", "VK7JG", "Chave de mídia/instalação"),
        Edition("Windows 11 Pro", "VK7JG", "Mesma da Home para instalar"),
        Edition("Windows 7", "33PXQ", "Chave de mídia/instalação"),
        Edition("Windows 8.1", "NCRM6", "Chave de mídia/instalação"),
        Edition("Retail (varejo)", "W", "Transferível entre PCs"),
        Edition("OEM", "H", "Vem com o hardware"),
        Edition("Volume / KMS", "N", "Licença massiva"),
    )

    data class CandidateKey(
        val key: String,
        val edition: String,
        val plausible: Boolean,
        val reason: String,
    )

    /**
     * Gera [count] chaves candidatas de verdade para a edição escolhida.
     * O prefixo é fixado conforme a edição e o resto é chutado aleatóriamente
     * no alfabeto de 36 símbolos — exatamente o formato do Windows.
     */
    fun generate(edition: String, count: Int, random: SecureRandom = SecureRandom()): List<CandidateKey> {
        val result = ArrayList<CandidateKey>(count)
        repeat(count) {
            val edition = EDITIONS.firstOrNull { it.name == edition }
                ?: EDITIONS[0]
            val key = buildKey(edition.prefix, random)
            val plausible = edition.prefix.isEmpty() || key.startsWith(edition.prefix)
            val reason = if (plausible) {
                "Prefixo ${edition.prefix} de ${edition.name}"
            } else {
                "Formato válido, prefixo livre"
            }
            result += CandidateKey(key, edition.name, plausible, reason)
        }
        return result
    }

    /** Gera UMA chave candidata com prefixo fixo (se houver) + resto chutado. */
    fun buildKey(prefix: String, random: SecureRandom): String {
        // 5 grupos de 5 = 25 slots. O prefixo ocupa os primeiros slots.
        val groups = arrayOfNulls<String>(5)
        val prefixChars = prefix.take(25).toCharArray()
        for (g in 0 until 5) {
            val group = CharArray(5)
            for (i in 0 until 5) {
                val slot = g * 5 + i
                group[i] = if (slot < prefixChars.size) {
                    prefixChars[slot]
                } else {
                    randomSymbol(random)
                }
            }
            groups[g] = String(group)
        }
        return groups.joinToString("-")
    }

    /** Valida se uma string está no formato XXXXX-XXXXX-XXXXX-XXXXX-XXXXX. */
    fun isValidFormat(key: String): Boolean =
        key.length == 29 && key[4] == '-' && key[10] == '-' && key[16] == '-' && key[22] == '-' &&
            key.filterNot { it == '-' }.all { it in 'A'..'Z' || it in '0'..'9' }

    private fun randomSymbol(random: SecureRandom): Char =
        ALPHABET[random.nextInt(ALPHABET.size)]
}