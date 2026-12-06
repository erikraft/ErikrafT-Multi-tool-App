package com.erikraft.tool.network.ethdos

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class EthernetFramesTest {
    private val sourceMac = EthernetFrames.mac("02:00:00:00:00:01")
    private val sourceIp = EthernetFrames.ipv4("192.168.1.10")

    @Test
    fun `mac parser accepts colon dash and bare forms`() {
        val expected = byteArrayOf(0x02, 0x11, 0x22, 0x33, 0x44, 0x55)
        assertArrayEquals(expected, EthernetFrames.mac("02:11:22:33:44:55"))
        assertArrayEquals(expected, EthernetFrames.mac("02-11-22-33-44-55"))
        assertArrayEquals(expected, EthernetFrames.mac("021122334455"))
    }

    @Test
    fun `mac parser rejects bad input`() {
        assertThrows(IllegalArgumentException::class.java) { EthernetFrames.mac("02:11:22:33:44") }
        assertThrows(IllegalArgumentException::class.java) { EthernetFrames.mac("zz:11:22:33:44:55") }
    }

    @Test
    fun `ipv4 parser and formatter round trip`() {
        val value = EthernetFrames.ipv4("10.20.30.40")
        assertEquals("10.20.30.40", EthernetFrames.ipv4ToString(value))
        assertThrows(IllegalArgumentException::class.java) { EthernetFrames.ipv4("10.20.30.256") }
        assertThrows(IllegalArgumentException::class.java) { EthernetFrames.ipv4("10.20.30") }
    }

    @Test
    fun `arp request has correct fields and minimum size`() {
        val frame = EthernetFrames.arpRequest(sourceMac, sourceIp, EthernetFrames.ipv4("192.168.1.1"))
        assertTrue(frame.size >= EthernetFrames.MIN_FRAME_BYTES)
        assertArrayEquals(EthernetFrames.mac(EthernetFrames.BROADCAST_MAC), frame.copyOfRange(0, 6))
        assertArrayEquals(sourceMac, frame.copyOfRange(6, 12))
        assertEquals(0x0806, u16(frame, 12))
        assertEquals(1, u16(frame, 14))
        assertEquals(0x0800, u16(frame, 16))
        assertEquals(6, frame[18].toInt())
        assertEquals(4, frame[19].toInt())
        assertEquals(1, u16(frame, 20))
        assertArrayEquals(sourceMac, frame.copyOfRange(22, 28))
        assertEquals(EthernetFrames.ipv4("192.168.1.10"), u32(frame, 28))
        assertEquals(EthernetFrames.ipv4("192.168.1.1"), u32(frame, 38))
    }

    @Test
    fun `dhcp discover carries the client mac and discover option`() {
        val clientMac = EthernetFrames.mac("0a:0b:0c:0d:0e:0f")
        val frame = EthernetFrames.dhcpDiscover(clientMac, 0x11223344, "android-1")
        assertTrue(frame.size >= 300)
        assertArrayEquals(EthernetFrames.mac(EthernetFrames.BROADCAST_MAC), frame.copyOfRange(0, 6))
        assertArrayEquals(clientMac, frame.copyOfRange(6, 12))
        val ipOffset = 14
        assertEquals(0x45, frame[ipOffset].toInt() and 0xFF)
        assertEquals(17, frame[ipOffset + 9].toInt() and 0xFF)
        val udpOffset = ipOffset + 20
        assertEquals(68, u16(frame, udpOffset))
        assertEquals(67, u16(frame, udpOffset + 2))
        val bootp = udpOffset + 8
        assertEquals(1, frame[bootp].toInt())
        assertEquals(1, frame[bootp + 1].toInt())
        assertEquals(6, frame[bootp + 2].toInt())
        assertEquals(0x11223344, u32(frame, bootp + 4))
        assertEquals(0x8000, u16(frame, bootp + 10))
        assertArrayEquals(clientMac, frame.copyOfRange(bootp + 28, bootp + 34))
        assertEquals(0x63825363.toInt(), u32(frame, bootp + 236))
        assertEquals(53, frame[bootp + 240].toInt() and 0xFF)
        assertEquals(1, frame[bootp + 242].toInt() and 0xFF)
    }

    @Test
    fun `ipv4 header checksum validates to zero`() {
        val payload = ByteArray(20) { it.toByte() }
        val packet = EthernetFrames.ipv4Packet(
            sourceIp = sourceIp,
            destinationIp = EthernetFrames.ipv4("8.8.8.8"),
            protocol = 17,
            ttl = 64,
            payload = payload,
        )
        assertEquals(0, EthernetFrames.internetChecksum(packet, 0, 20))
        assertEquals(20 + payload.size, u16(packet, 2))
        assertEquals(64, packet[8].toInt())
        assertEquals(17, packet[9].toInt())
    }

    @Test
    fun `ethernet frames are padded to sixty bytes`() {
        val frame = EthernetFrames.ethernetFrame(
            EthernetFrames.mac("ff:ff:ff:ff:ff:ff"),
            sourceMac,
            EthernetFrames.ETHERTYPE_IPV4,
            ByteArray(10),
        )
        assertEquals(EthernetFrames.MIN_FRAME_BYTES, frame.size)
    }

    @Test
    fun `vlan double tag writes both identifiers`() {
        val frame = EthernetFrames.doubleTaggedFrame(
            destinationMac = EthernetFrames.mac(EthernetFrames.BROADCAST_MAC),
            sourceMac = sourceMac,
            outerVlan = 10,
            innerVlan = 20,
            payload = ByteArray(64),
        )
        assertEquals(0x8100, u16(frame, 12))
        assertEquals(10, u16(frame, 14) and 0x0FFF)
        assertEquals(0x8100, u16(frame, 16))
        assertEquals(20, u16(frame, 18) and 0x0FFF)
    }

    @Test
    fun `stp frame uses the bridge multicast destination`() {
        val frame = EthernetFrames.stpConfigurationBpdu(Random(1), rootPriority = 0)
        assertArrayEquals(EthernetFrames.mac(EthernetFrames.STP_MULTICAST_MAC), frame.copyOfRange(0, 6))
        assertTrue(frame.size >= EthernetFrames.MIN_FRAME_BYTES)
        assertEquals(0, u16(frame, 22)) // root priority inside the BPDU after the LLC header
    }

    @Test
    fun `lldp frame starts with the chassis tlv`() {
        val frame = EthernetFrames.lldpFrame(sourceMac, "uplink-1")
        assertArrayEquals(EthernetFrames.mac(EthernetFrames.LLDP_MULTICAST_MAC), frame.copyOfRange(0, 6))
        assertEquals(0x88CC, u16(frame, 12))
        assertEquals(0x02, frame[14].toInt() and 0xFF)
        assertEquals(0x07, frame[15].toInt() and 0xFF)
        assertEquals(4, frame[16].toInt() and 0xFF)
    }

    @Test
    fun `random mac never sets the multicast bit`() {
        val random = Random(7)
        repeat(200) {
            val mac = EthernetFrames.randomLocallyAdministeredMac(random)
            assertEquals(0x02, mac[0].toInt() and 0x02)
            assertEquals(0, mac[0].toInt() and 0x01)
        }
    }

    @Test
    fun `random ip stays inside the requested subnet`() {
        val random = Random(9)
        val network = EthernetFrames.ipv4("192.168.10.0")
        repeat(200) {
            val value = EthernetFrames.randomIpv4InSubnet(random, network, 24)
            assertEquals("192.168.10", EthernetFrames.ipv4ToString(value).substringBeforeLast('.'))
        }
        val wide = EthernetFrames.randomIpv4InSubnet(Random(3), network, 16)
        assertTrue(EthernetFrames.ipv4ToString(wide).startsWith("192.168."))
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun u32(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
}
