package com.erikraft.tool.network

/**
 * A single IPv4 address that resolved to more than one hardware address on the same
 * interface during one snapshot. This is a *passive* observation of the kernel ARP cache;
 * it can be caused by a legitimate MAC change (failover, adapter swap) as well as by
 * ARP spoofing. It is never proof of an attack and never triggers remediation.
 */
internal data class ArpConflict(
    val address: String,
    val interfaceName: String,
    val hardwareAddresses: List<String>,
)

/**
 * Groups complete ARP-cache entries by (interface, IPv4 address) and reports the ones that
 * map to more than one distinct MAC. Ordering is deterministic so the result can be compared
 * across snapshots and exported verbatim.
 */
internal fun detectArpConflicts(entries: List<ArpCacheEntry>): List<ArpConflict> =
    entries
        .groupBy { it.interfaceName to it.address }
        .mapNotNull { (key, group) ->
            val addresses = group.map { it.hardwareAddress }.distinct().sorted()
            if (addresses.size < 2) return@mapNotNull null
            ArpConflict(
                address = key.second,
                interfaceName = key.first,
                hardwareAddresses = addresses,
            )
        }
        .sortedWith(compareBy({ it.interfaceName }, { it.address }))

/**
 * Renders a bounded, human-readable report. [maxEntries] keeps the UI predictable even on a
 * large neighbour table; the full list is still available to callers that need it.
 */
internal fun formatArpConflicts(conflicts: List<ArpConflict>, maxEntries: Int = 8): String {
    if (conflicts.isEmpty()) return ""
    return conflicts
        .take(maxEntries)
        .joinToString(separator = "\n") { conflict ->
            "${conflict.address} (${conflict.interfaceName}) → " +
                conflict.hardwareAddresses.joinToString(", ")
        }
}
