package com.erikraft.tool.hardware.bridge

import java.nio.charset.StandardCharsets
import java.util.Locale

enum class HardwareBridgeTarget { ARDUINO, FLIPPER_ZERO, FLIPPER_ONE }

/**
 * Strict command allowlist for supported USB serial hardware.
 *
 * Flipper One runs a full Linux userland and exposes a USB gadget serial console. Only
 * read-only, side-effect-free inspection commands are permitted here: the bridge must never
 * become a generic shell for the connected device.
 */
internal object HardwareBridgeProtocol {
    private val arduinoCommands = setOf("LED_ON", "LED_OFF", "READ_SENSOR", "GET_STATUS")
    private val flipperCommands = mapOf(
        "HELP" to "help",
        "DEVICE_INFO" to "device_info",
        "POWER INFO" to "power info",
        "STORAGE INFO" to "storage info"
    )
    private val flipperOneCommands = mapOf(
        "UNAME" to "uname -a",
        "IP_ADDR" to "ip -brief addr",
        "DISK" to "df -h",
        "UPTIME" to "uptime",
        "UPTIME_INFO" to "uptime -p"
    )

    fun encodeCommand(target: HardwareBridgeTarget, input: String): ByteArray {
        require(input.length in 1..64) { "Command must contain 1–64 characters." }
        require(input.none { it.isISOControl() }) { "Control characters are not allowed." }
        val normalized = input.trim().uppercase(Locale.ROOT)
        require(normalized.isNotEmpty()) { "Command cannot be empty." }
        val command = when (target) {
            HardwareBridgeTarget.ARDUINO -> {
                require(normalized in arduinoCommands) { "Unsupported Arduino command." }
                normalized
            }
            HardwareBridgeTarget.FLIPPER_ZERO ->
                flipperCommands[normalized]
                    ?: throw IllegalArgumentException("Unsupported Flipper read-only command.")
            HardwareBridgeTarget.FLIPPER_ONE ->
                flipperOneCommands[normalized]
                    ?: throw IllegalArgumentException("Unsupported Flipper One read-only command.")
        }
        return (command + "\r\n").toByteArray(StandardCharsets.US_ASCII)
    }
}
