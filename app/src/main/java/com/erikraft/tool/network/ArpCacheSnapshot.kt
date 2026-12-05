package com.erikraft.tool.network

import java.io.File

/** A best-effort kernel ARP-cache entry; it is not proof that a host is online. */
internal data class ArpCacheEntry(
    val address: String,
    val hardwareAddress: String,
    val interfaceName: String,
    val flags: Int,
)

/** Returns an empty list when procfs is unavailable or access is denied. */
internal fun readArpCacheSnapshot(
    interfaceName: String? = null,
    readText: () -> String = { File("/proc/net/arp").readText() },
): List<ArpCacheEntry> {
    val contents = runCatching(readText).getOrNull() ?: return emptyList()
    return parseArpCache(contents, interfaceName)
}

internal fun parseArpCache(contents: String, interfaceName: String? = null): List<ArpCacheEntry> =
    contents.lineSequence().drop(1).mapNotNull { line ->
        val fields = line.trim().split(Regex("\\s+"))
        if (fields.size < 6) return@mapNotNull null
        val address = fields[0]
        val flags = parseHexFlag(fields[2]) ?: return@mapNotNull null
        val hardwareAddress = fields[3].lowercase()
        val device = fields[5]
        if (!isValidIpv4(address)) return@mapNotNull null
        if ((flags and COMPLETE_ENTRY_FLAG) == 0) return@mapNotNull null
        if (!MAC_PATTERN.matches(hardwareAddress)) return@mapNotNull null
        if (interfaceName != null && device != interfaceName) return@mapNotNull null
        ArpCacheEntry(address, hardwareAddress, device, flags)
    }.distinctBy { it.interfaceName to it.address }.toList()

private const val COMPLETE_ENTRY_FLAG = 0x2

/** procfs prints flags as `0x2`; Kotlin's radix parse does not accept the `0x` prefix. */
private fun parseHexFlag(value: String): Int? =
    value.trim().removePrefix("0x").removePrefix("0X").toIntOrNull(16)
private fun isValidIpv4(value: String): Boolean = value.split(".").let { octets ->
    octets.size == 4 && octets.all { part ->
        part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } &&
            part.toIntOrNull()?.let { it in 0..255 } == true
    }
}
private val MAC_PATTERN = Regex("^(?:[0-9a-f]{2}:){5}[0-9a-f]{2}$")
