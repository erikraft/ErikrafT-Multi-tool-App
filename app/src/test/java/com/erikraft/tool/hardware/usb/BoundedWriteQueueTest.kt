package com.erikraft.tool.hardware.usb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedWriteQueueTest {
    @Test
    fun admitsWritesOnlyWhileAggregatePendingBytesFit() {
        val queue = BoundedWriteQueue(capacityBytes = 4)

        assertTrue(queue.offer(byteArrayOf(1, 2)))
        assertTrue(queue.offer(byteArrayOf(3, 4)))
        assertEquals(4, queue.pendingByteCount)
        assertFalse(queue.offer(byteArrayOf(5)))
    }

    @Test
    fun keepsInFlightBytesReservedUntilWriteCompletes() {
        val queue = BoundedWriteQueue(capacityBytes = 4)
        val payload = byteArrayOf(1, 2, 3)

        assertTrue(queue.offer(payload))
        assertArrayEquals(payload, checkNotNull(queue.take()))
        assertEquals(3, queue.pendingByteCount)
        assertFalse(queue.offer(byteArrayOf(4, 5)))

        queue.complete(3)

        assertTrue(queue.offer(byteArrayOf(4, 5, 6, 7)))
        assertEquals(4, queue.pendingByteCount)
    }

    @Test
    fun closedQueueRejectsWritesAndDiscardsQueuedPayloads() {
        val queue = BoundedWriteQueue(capacityBytes = 4)
        assertTrue(queue.offer(byteArrayOf(1, 2)))

        queue.close()

        assertFalse(queue.offer(byteArrayOf(3)))
        assertNull(queue.take())
        assertEquals(0, queue.pendingByteCount)
    }
}
