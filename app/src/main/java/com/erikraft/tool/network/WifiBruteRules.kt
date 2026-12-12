package com.erikraft.tool.network

/**
 * Result of trying a single WPA passphrase against a target network.
 *
 * The distinction between [WRONG] and [INCONCLUSIVE] matters: Android does not guarantee that
 * a registered [android.net.wifi.WifiNetworkSuggestion] is acted on, so "no connection" is not
 * proof of a wrong password. Only a supplicant attempt for the target proves it.
 */
internal enum class WifiPasswordVerdict {
    /** The target completed association/handshake: the password is correct. */
    SUCCESS,

    /** The radio actually tried the target and failed: wrong password (or WPA mode mismatch). */
    WRONG,

    /** The system never attempted the connection: the password was not validated either way. */
    INCONCLUSIVE,
}

/** Pure, device-free rules used by the Wi-Fi password tester (unit-tested). */
internal object WifiBruteRules {

    /** WPA/WPA2/WPA3 passphrases are 8..63 printable ASCII characters. */
    fun isValidPassphrase(value: String): Boolean =
        value.length in 8..63 && value.all { it.code in 0x20..0x7E }

    fun classify(
        connected: Boolean,
        sawCompleted: Boolean,
        sawAttempt: Boolean,
    ): WifiPasswordVerdict = when {
        connected || sawCompleted -> WifiPasswordVerdict.SUCCESS
        sawAttempt -> WifiPasswordVerdict.WRONG
        else -> WifiPasswordVerdict.INCONCLUSIVE
    }

    /**
     * Network ids saved for [ssid], parsed from the output of `cmd wifi list-networks`.
     * Lines look like: `Network Id: 12 SSID: MyNetwork ...`, with the SSID quoted when it
     * contains spaces. Matching is exact, so `HomeNet` never matches `HomeNetGuest`.
     */
    fun parseNetworkIds(listOutput: String, ssid: String): Set<Int> =
        listOutput.lineSequence()
            .mapNotNull { line ->
                val id = Regex("(?:Network\\s+)?Id:\\s*(\\d+)", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                val name = Regex("SSID:\\s*(?:\"([^\"]*)\"|(\\S+))", RegexOption.IGNORE_CASE)
                    .find(line)
                    ?.let { match -> match.groupValues[1].ifEmpty { match.groupValues[2] } }
                    ?: return@mapNotNull null
                id.takeIf { name == ssid }
            }
            .toSet()

    /** Quotes [value] for a POSIX shell (root commands are executed through `su -c`). */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
