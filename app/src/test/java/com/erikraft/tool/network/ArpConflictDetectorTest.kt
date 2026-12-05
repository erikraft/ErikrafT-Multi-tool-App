package com.erikraft.tool.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArpConflictDetectorTest {
    @Test
    fun ignoresAddressesWithASingleHardwareAddress() {
        val conflicts = detectArpConflicts(
            listOf(
                entry("192.168.1.1", "aa:bb:cc:dd:ee:01", "eth0"),
                entry("192.168.1.2", "aa:bb:cc:dd:ee:02", "eth0"),
            ),
        )
        assertTrue(conflicts.isEmpty())
    }

    @Test
    fun reportsAddressSeenWithTwoHardwareAddresses() {
        val conflicts = detectArpConflicts(
            listOf(
                entry("192.168.1.1", "aa:bb:cc:dd:ee:01", "eth0"),
                entry("192.168.1.1", "aa:bb:cc:dd:ee:99", "eth0"),
            ),
        )
        assertEquals(1, conflicts.size)
        assertEquals("192.168.1.1", conflicts.single().address)
        assertEquals("eth0", conflicts.single().interfaceName)
        assertEquals(
            listOf("aa:bb:cc:dd:ee:01", "aa:bb:cc:dd:ee:99"),
            conflicts.single().hardwareAddresses,
        )
    }

    @Test
    fun treatsTheSameAddressOnDifferentInterfacesAsSeparateNetworks() {
        val conflicts = detectArpConflicts(
            listOf(
                entry("192.168.1.1", "aa:bb:cc:dd:ee:01", "eth0"),
                entry("192.168.1.1", "aa:bb:cc:dd:ee:02", "wlan0"),
            ),
        )
        assertTrue(conflicts.isEmpty())
    }

    @Test
    fun sortingIsStableForExports() {
        val conflicts = detectArpConflicts(
            listOf(
                entry("192.168.1.9", "aa:bb:cc:dd:ee:01", "eth0"),
                entry("192.168.1.9", "aa:bb:cc:dd:ee:02", "eth0"),
                entry("192.168.1.3", "aa:bb:cc:dd:ee:03", "eth0"),
                entry("192.168.1.3", "aa:bb:cc:dd:ee:04", "eth0"),
            ),
        )
        assertEquals(listOf("192.168.1.3", "192.168.1.9"), conflicts.map { it.address })
    }

    @Test
    fun formattedReportIsBoundedAndReadable() {
        val conflicts = (1..12).map { index ->
            ArpConflict(
                address = "192.168.1.$index",
                interfaceName = "eth0",
                hardwareAddresses = listOf("aa:bb:cc:dd:ee:01", "aa:bb:cc:dd:ee:02"),
            )
        }
        val report = formatArpConflicts(conflicts, maxEntries = 3)
        assertEquals(3, report.lines().size)
        assertTrue(report.startsWith("192.168.1.1 (eth0)"))
    }

    private fun entry(address: String, mac: String, device: String) =
        ArpCacheEntry(address = address, hardwareAddress = mac, interfaceName = device, flags = 0x2)
}
