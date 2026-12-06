package com.erikraft.tool.network.ethdos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class EthernetDosEngineTest {
    private class CountingSink : FrameSink {
        val frames = mutableListOf<ByteArray>()
        var closed = false
        override val description = "test sink"

        override fun send(frame: ByteArray) {
            synchronized(frames) { frames += frame }
        }

        override fun close() {
            closed = true
        }
    }

    private fun config(
        mode: EthernetDosMode = EthernetDosMode.ARP_FLOOD,
        rate: Int = 500,
        duration: Int = 1,
    ) = EthernetDosConfig(
        mode = mode,
        iface = "eth0",
        sourceMac = "02:00:00:00:00:01",
        sourceIp = "192.168.1.10",
        prefixLength = 24,
        targetIp = "192.168.1.1",
        ratePerSecond = rate,
        durationSeconds = duration,
        payloadBytes = 120,
    )

    @Test
    fun `validation rejects a bad interface and zero rate`() {
        val errors = EthernetDosConfig(
            mode = EthernetDosMode.MAC_FLOOD,
            iface = "eth0; reboot",
            ratePerSecond = 0,
            durationSeconds = 1,
        ).validationErrors()
        assertTrue(errors.any { it.contains("Interface") })
        assertTrue(errors.any { it.contains("Rate") })
    }

    @Test
    fun `mac flood does not require an interface address`() {
        val errors = EthernetDosConfig(
            mode = EthernetDosMode.MAC_FLOOD,
            iface = "eth0",
            ratePerSecond = 100,
            durationSeconds = 1,
            payloadBytes = 120,
        ).validationErrors()
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `vlan hop rejects out of range tags`() {
        val errors = config(mode = EthernetDosMode.VLAN_HOP).copy(outerVlan = 0).validationErrors()
        assertTrue(errors.any { it.contains("VLAN") })
    }

    @Test
    fun `engine sends paced frames and closes the sink`() {
        val sink = CountingSink()
        var finished = false
        val engine = EthernetDosEngine(
            config = config(rate = 400, duration = 1),
            sink = sink,
            listener = { if (it.finished) finished = true },
            random = Random(1),
        )
        engine.start()
        val deadline = System.currentTimeMillis() + 4_000
        while (!finished && System.currentTimeMillis() < deadline) Thread.sleep(25)
        engine.stop()
        val sent = synchronized(sink.frames) { sink.frames.size }
        assertTrue("expected a bounded but non-empty run, sent=$sent", sent in 20..1_000)
        assertTrue(sink.closed)
        assertFalse(engine.isRunning())
    }

    @Test
    fun `every generated frame respects the length bounds`() {
        val sink = CountingSink()
        val engine = EthernetDosEngine(config(mode = EthernetDosMode.LLDP_FLOOD, rate = 800, duration = 1), sink, random = Random(2))
        engine.start()
        Thread.sleep(600)
        engine.stop()
        synchronized(sink.frames) {
            assertTrue(sink.frames.isNotEmpty())
            sink.frames.forEach { frame ->
                assertTrue("frame too short: ${frame.size}", frame.size >= EthernetFrames.MIN_FRAME_BYTES)
                assertTrue("frame too long: ${frame.size}", frame.size <= 9_100)
            }
        }
    }

    @Test
    fun `starting with an invalid config fails closed`() {
        val sink = CountingSink()
        val engine = EthernetDosEngine(config().copy(iface = ""), sink)
        assertThrows(IllegalStateException::class.java) { engine.start() }
        assertEquals(0, sink.frames.size)
    }

    @Test
    fun `stop is idempotent`() {
        val sink = CountingSink()
        val engine = EthernetDosEngine(config(rate = 50, duration = 5), sink, random = Random(3))
        engine.start()
        engine.stop()
        engine.stop()
        assertFalse(engine.isRunning())
    }
}
