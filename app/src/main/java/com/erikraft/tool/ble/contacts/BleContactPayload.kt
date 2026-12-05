package com.erikraft.tool.ble.contacts

/** Manually entered contact for a future receiver-accepted BLE transfer. */
internal data class BleContact(
    val displayName: String,
    val phoneNumber: String? = null,
    val emailAddress: String? = null,
    val websiteUrl: String? = null,
)

/**
 * Encodes a bounded vCard. This codec does not scan, advertise, or transmit contact data.
 * A transport must obtain explicit receiver consent before sending the resulting bytes.
 */
internal object BleContactPayload {
    const val MAX_PAYLOAD_BYTES = 4_096

    fun encode(contact: BleContact): ByteArray {
        val name = normalizeField(contact.displayName, MAX_NAME_LENGTH)
            ?: throw IllegalArgumentException("A valid contact name is required")
        val phone = contact.phoneNumber?.let { normalizeOptionalField(it, MAX_PHONE_LENGTH) }
        val email = contact.emailAddress?.let { normalizeOptionalField(it, MAX_EMAIL_LENGTH) }
        val website = contact.websiteUrl?.let { normalizeOptionalField(it, MAX_WEBSITE_LENGTH) }
        require(phone != null || email != null) {
            "At least one phone number or email address is required"
        }
        require(email == null || EMAIL_PATTERN.matches(email)) { "Invalid email address" }
        require(website == null || isValidWebsite(website)) { "Website must be an absolute HTTP(S) URL" }
        require(phone == null || PHONE_PATTERN.matches(phone)) { "Invalid phone number" }

        val vCard = buildString {
            append("BEGIN:VCARD\r\n")
            append("VERSION:3.0\r\n")
            append("FN:${escapeVCard(name)}\r\n")
            phone?.let { append("TEL;TYPE=CELL:${escapeVCard(it)}\r\n") }
            email?.let { append("EMAIL:${escapeVCard(it)}\r\n") }
            website?.let { append("URL:${escapeVCard(it)}\r\n") }
            append("END:VCARD\r\n")
        }
        val bytes = vCard.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_PAYLOAD_BYTES) { "Contact payload is too large" }
        return bytes
    }

    private fun normalizeField(value: String, maxLength: Int): String? {
        val normalized = value.trim()
        if (normalized.isEmpty() || normalized.length > maxLength) return null
        if (normalized.any { it.isISOControl() }) return null
        return normalized
    }

    private fun normalizeOptionalField(value: String, maxLength: Int): String? {
        if (value.isBlank()) return null
        return normalizeField(value, maxLength)
            ?: throw IllegalArgumentException("Invalid contact field")
    }

    private fun escapeVCard(value: String): String = value
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")

    private const val MAX_NAME_LENGTH = 80
    private const val MAX_PHONE_LENGTH = 32
    private const val MAX_EMAIL_LENGTH = 254
    private const val MAX_WEBSITE_LENGTH = 2_048

    private fun isValidWebsite(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)
    private val PHONE_PATTERN = Regex("^\\+?[0-9(). -]{3,32}$")
    private val EMAIL_PATTERN = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
}
