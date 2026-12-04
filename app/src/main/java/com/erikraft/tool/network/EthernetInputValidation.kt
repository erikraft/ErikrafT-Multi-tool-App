package com.erikraft.tool.network

import java.net.IDN
import java.util.Locale

/**
 * Normalizes a DNS hostname or IPv4 literal before it is passed to Android's network APIs.
 * URLs, ports, whitespace, and other URI syntax are deliberately rejected.
 */
internal fun normalizeEthernetHost(value: String): String? {
    val trimmed = value.trim()
    if (trimmed.isEmpty() || trimmed.length > 254 || trimmed.any { it.isWhitespace() }) {
        return null
    }

    val withoutTrailingDot = trimmed.removeSuffix(".")
    if (withoutTrailingDot.isEmpty()) return null

    return try {
        val ascii = IDN.toASCII(withoutTrailingDot, IDN.USE_STD3_ASCII_RULES)
            .lowercase(Locale.ROOT)
        val labels = ascii.split('.')
        if (ascii.length > 253 || labels.any { it.isEmpty() || it.length > 63 }) {
            null
        } else {
            ascii
        }
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Accepts decimal TCP ports only; zero, overflow, signs, and non-ASCII digits are rejected. */
internal fun parseEthernetPort(value: String): Int? {
    if (value.isEmpty() || value.length > 5 || value.any { it !in '0'..'9' }) return null
    return value.toIntOrNull()?.takeIf { it in 1..65_535 }
}
