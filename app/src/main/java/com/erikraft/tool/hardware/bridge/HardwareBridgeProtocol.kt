package com.erikraft.tool.hardware.bridge

import java.nio.charset.StandardCharsets
import java.util.Locale

enum class HardwareBridgeTarget { ARDUINO, FLIPPER_ZERO }

/** Strict command allowlist for supported USB serial hardware. */
internal object HardwareBridgeProtocol {
    private val arduinoCommands = setOf("LED_ON", "LED_OFF", "READ_SENSOR", "GET_STATUS")
    private val flipperCommands = mapOf(
        "HELP" to "help",
        "DEVICE_INFO" to "device_info",
        "POWER INFO" to "power info",
        "STORAGE INFO" to "storage info"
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
        }
        return (command + "\r\n").toByteArray(StandardCharsets.US_ASCII)
    }
}
