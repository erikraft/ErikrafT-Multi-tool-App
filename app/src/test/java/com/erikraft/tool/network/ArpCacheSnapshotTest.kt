package com.erikraft.tool.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArpCacheSnapshotTest {
    @Test
    fun parsesOnlyCompleteEntries() {
        val table = """
            IP address       HW type     Flags       HW address            Mask     Device
            192.168.1.1      0x1         0x2         aa:bb:cc:dd:ee:01     *        eth0
            192.168.1.20     0x1         0x0         00:00:00:00:00:00     *        eth0
            192.168.1.21     0x1         0x2         invalid               *        eth0
        """.trimIndent()
        val entries = parseArpCache(table)
        assertEquals(1, entries.size)
        assertEquals("192.168.1.1", entries.single().address)
        assertEquals("aa:bb:cc:dd:ee:01", entries.single().hardwareAddress)
    }

    @Test
    fun filtersByInterfaceAndDeduplicatesAddresses() {
        val table = """
            header
            192.168.1.1 0x1 0x2 aa:bb:cc:dd:ee:01 * eth0
            192.168.1.1 0x1 0x2 aa:bb:cc:dd:ee:02 * wlan0
            192.168.1.1 0x1 0x2 aa:bb:cc:dd:ee:03 * eth0
        """.trimIndent()
        val entries = parseArpCache(table, "eth0")
        assertEquals(1, entries.size)
        assertEquals("eth0", entries.single().interfaceName)
    }

    @Test
    fun unavailableProcfsReturnsEmptySnapshot() {
        assertTrue(readArpCacheSnapshot(readText = { error("permission denied") }).isEmpty())
    }
}
