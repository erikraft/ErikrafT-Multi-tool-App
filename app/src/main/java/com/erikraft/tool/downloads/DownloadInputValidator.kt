package com.erikraft.tool.downloads

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object DownloadInputValidator {
    private const val MAX_HTTP_URL_LENGTH = 4_096
    private const val MAX_MAGNET_LENGTH = 8_192
    const val MAX_TORRENT_FILE_BYTES = 16L * 1024 * 1024

    fun httpUrl(value: String): String {
        val input = value.trim()
        require(input.length in 1..MAX_HTTP_URL_LENGTH) {
            "URL vazia ou acima de 4.096 caracteres."
        }
        val uri = URI(input)
        val scheme = uri.scheme?.lowercase()
        require(scheme == "http" || scheme == "https") {
            "Somente URLs HTTP e HTTPS são aceitas."
        }
        require(!uri.isOpaque && !uri.host.isNullOrBlank()) {
            "A URL precisa conter um host válido."
        }
        require(uri.rawUserInfo == null) {
            "URLs com credenciais embutidas não são aceitas."
        }
        require(uri.port == -1 || uri.port in 1..65_535) {
            "A porta da URL está fora do intervalo válido."
        }
        return input
    }

    fun magnetUri(value: String): String {
        val input = value.trim()
        require(input.length in 1..MAX_MAGNET_LENGTH) {
            "Magnet URI vazia ou acima de 8.192 caracteres."
        }
        val uri = URI(input)
        require(uri.scheme.equals("magnet", ignoreCase = true)) {
            "Use uma URI magnet válida."
        }
        val query = input.substringAfter('?', missingDelimiterValue = "")
        require(query.isNotBlank()) { "Magnet URI sem parâmetros." }
        val topics = query.split('&').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val key = URLDecoder.decode(part.substring(0, separator), StandardCharsets.UTF_8.name())
            if (!key.equals("xt", ignoreCase = true)) return@mapNotNull null
            URLDecoder.decode(part.substring(separator + 1), StandardCharsets.UTF_8.name())
        }
        val validTopic = topics.any { topic ->
            val lower = topic.lowercase()
            when {
                lower.startsWith("urn:btih:") -> {
                    val hash = lower.removePrefix("urn:btih:")
                    hash.matches(Regex("[0-9a-f]{40}")) ||
                        hash.matches(Regex("[a-z2-7]{32}"))
                }
                lower.startsWith("urn:btmh:1220") ->
                    lower.removePrefix("urn:btmh:1220").matches(Regex("[0-9a-f]{64}"))
                else -> false
            }
        }
        require(validTopic) {
            "Magnet precisa ter xt=urn:btih ou xt=urn:btmh com hash válido."
        }
        return input
    }

    fun requireTorrentFileSize(bytes: Long) {
        require(bytes in 1..MAX_TORRENT_FILE_BYTES) {
            "Arquivo .torrent vazio ou maior que 16 MB."
        }
    }
}
