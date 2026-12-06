package com.erikraft.tool.crypto

/**
 * Input for a self-signed identity. The defaults produce a 2048-bit RSA certificate valid
 * for one year, which is the common case for local development servers.
 */
data class CertificateRequest(
    val commonName: String,
    val organization: String = "",
    val organizationalUnit: String = "",
    val country: String = "BR",
    val validityDays: Int = 365,
    val keySize: Int = 2048,
) {
    companion object {
        const val MIN_VALIDITY_DAYS = 1
        const val MAX_VALIDITY_DAYS = 3650
        const val MIN_KEY_SIZE = 2048
        const val MAX_KEY_SIZE = 4096
    }

    fun validationErrors(): List<String> {
        val errors = mutableListOf<String>()
        if (commonName.isBlank()) {
            errors += "Common name is required."
        } else if (commonName.length > 64) {
            errors += "Common name must be 64 characters or fewer."
        } else if (commonName.any { it.isISOControl() }) {
            errors += "Common name contains control characters."
        }
        if (organization.length > 64) errors += "Organization must be 64 characters or fewer."
        if (organizationalUnit.length > 64) {
            errors += "Organizational unit must be 64 characters or fewer."
        }
        if (country.isNotBlank()) {
            if (country.length != 2) {
                errors += "Country must be a two-letter code."
            } else if (!country.all { it in 'A'..'Z' || it in 'a'..'z' }) {
                errors += "Country must contain letters only."
            }
        }
        if (validityDays !in MIN_VALIDITY_DAYS..MAX_VALIDITY_DAYS) {
            errors += "Validity must be between $MIN_VALIDITY_DAYS and $MAX_VALIDITY_DAYS days."
        }
        if (keySize !in MIN_KEY_SIZE..MAX_KEY_SIZE || keySize % 512 != 0) {
            errors += "Key size must be between $MIN_KEY_SIZE and $MAX_KEY_SIZE bits."
        }
        return errors
    }
}
