package com.erikraft.tool.vault

/** Flipper-style capture categories, each mapped to a directory and file extension. */
enum class CaptureCategory(
    val key: String,
    val directory: String,
    val extension: String,
    val displayName: String,
) {
    INFRARED("infrared", "infrared", "ir", "Infrared"),
    SUB_GHZ("subghz", "subghz", "sub", "Sub-GHz"),
    NFC("nfc", "nfc", "nfc", "NFC"),
    RFID("rfid", "rfid", "rfid", "125 kHz RFID"),
    IBUTTON("ibutton", "ibutton", "ibtn", "iButton"),
    BAD_USB("badusb", "badusb", "txt", "Bad USB");

    companion object {
        fun fromExtension(extension: String): CaptureCategory? =
            entries.firstOrNull { it.extension.equals(extension, ignoreCase = true) }

        fun fromKey(key: String): CaptureCategory? =
            entries.firstOrNull { it.key == key }
    }
}

data class CaptureField(val key: String, val value: String)

data class FlipperCapture(
    val category: CaptureCategory,
    val fileName: String,
    val title: String,
    val fields: List<CaptureField>,
    val warnings: List<String>,
    val raw: String,
) {
    /** Best-effort one-line summary drawn from the protocol-ish fields. */
    val subtitle: String
        get() = fields.firstOrNull { it.key.equals("type", true) && it.value.isNotBlank() }?.value
            ?: fields.firstOrNull { it.key.equals("Protocol", true) && it.value.isNotBlank() }?.value
            ?: fields.firstOrNull { it.key.equals("Key type", true) && it.value.isNotBlank() }?.value
            ?: fields.firstOrNull { it.key.equals("Device type", true) && it.value.isNotBlank() }?.value
            ?: fields.firstOrNull { it.key.equals("Frequency", true) && it.value.isNotBlank() }?.value
            ?: category.displayName
}

/**
 * Parser/serializer for the plain-text Flipper capture formats. These files are a flat list of
 * `key: value` lines with `#` comments; `.ir` files can hold several buttons but the vault only
 * needs the first `name`, the fields and the exact source text.
 */
object FlipperFormat {
    private const val MAX_WARNINGS = 20

    fun parse(category: CaptureCategory, fileName: String, text: String): FlipperCapture {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        if (category == CaptureCategory.BAD_USB) {
            val title = normalized.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("REM ", ignoreCase = true) }
                ?.substring(4)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: fileName.substringBeforeLast('.')
            return FlipperCapture(category, fileName, title, emptyList(), emptyList(), normalized)
        }

        val fields = ArrayList<CaptureField>()
        val warnings = ArrayList<String>()
        for (line in normalized.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val separator = trimmed.indexOf(':')
            if (separator <= 0) {
                if (warnings.size < MAX_WARNINGS) warnings += "Ignored line: $trimmed"
                continue
            }
            val key = trimmed.substring(0, separator).trim()
            val value = trimmed.substring(separator + 1).trim()
            if (key.isNotEmpty()) fields += CaptureField(key, value)
        }

        val title = fields.firstOrNull { it.key.equals("name", true) && it.value.isNotBlank() }?.value
            ?: fileName.substringBeforeLast('.')
        return FlipperCapture(category, fileName, title, fields, warnings, normalized)
    }

    fun serialize(capture: FlipperCapture): String {
        if (capture.category == CaptureCategory.BAD_USB) return capture.raw
        if (capture.raw.isNotBlank() && capture.fields.isEmpty()) return capture.raw
        return capture.fields.joinToString("\n") { "${it.key}: ${it.value}" }
    }

    /**
     * Restricts a user/asset name to a safe file name with the category's extension.
     *
     * The deterministic suffix is derived from the original name without its extension, so two
     * names that become identical after sanitising/truncating stay distinct, while importing the
     * same stem twice keeps producing the same file name (a stable overwrite instead of a growing
     * pile of duplicates).
     */
    fun sanitizeFileName(fileName: String, extension: String): String {
        val original = fileName.substringBeforeLast('.', fileName).ifBlank { "capture" }
        val cleaned = original
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.', ' ')
            .ifBlank { "capture" }
        val ext = extension.lowercase()
        val suffix = "-" + sha256Hex(original).take(8)
        val budget = (MAX_FILE_NAME - suffix.length - ext.length - 1).coerceAtLeast(1)
        return "${cleaned.take(budget)}$suffix.$ext"
    }

    private fun sha256Hex(value: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private const val MAX_FILE_NAME = 80
}
