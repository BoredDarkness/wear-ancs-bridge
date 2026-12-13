package io.github.boreddarkness.wearancs.protocol

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationSourceEventTest {

    @Test
    fun `parses incoming call added event`() {
        // EventID=Added, Flags=Important|Positive|Negative, Category=IncomingCall, Count=1, UID=0x0000002A
        val packet = bytes(0x00, 0x1A, 0x01, 0x01, 0x2A, 0x00, 0x00, 0x00)

        val event = assertNotNull(NotificationSourceEvent.parse(packet))

        assertEquals(EventId.ADDED, event.eventId)
        assertEquals(CategoryId.INCOMING_CALL, event.category)
        assertEquals(1, event.categoryCount)
        assertEquals(42L, event.notificationUid)
        assertTrue(event.isImportant)
        assertTrue(event.hasPositiveAction)
        assertTrue(event.hasNegativeAction)
        assertFalse(event.isSilent)
        assertFalse(event.isPreExisting)
    }

    @Test
    fun `reads UID as unsigned little-endian`() {
        val packet = bytes(0x02, 0x00, 0x04, 0x00, 0xFF, 0xFF, 0xFF, 0xFF)

        val event = assertNotNull(NotificationSourceEvent.parse(packet))

        assertEquals(EventId.REMOVED, event.eventId)
        assertEquals(0xFFFF_FFFFL, event.notificationUid)
    }

    @Test
    fun `decodes every flag bit independently`() {
        val packet = bytes(0x01, 0x05, 0x06, 0x03, 0x01, 0x02, 0x03, 0x04) // Silent | PreExisting

        val event = assertNotNull(NotificationSourceEvent.parse(packet))

        assertEquals(EventId.MODIFIED, event.eventId)
        assertEquals(CategoryId.EMAIL, event.category)
        assertEquals(0x04030201L, event.notificationUid)
        assertTrue(event.isSilent)
        assertTrue(event.isPreExisting)
        assertFalse(event.isImportant)
        assertFalse(event.hasPositiveAction)
        assertFalse(event.hasNegativeAction)
    }

    @Test
    fun `unknown category falls back to OTHER`() {
        val packet = bytes(0x00, 0x00, 0x63, 0x01, 0x01, 0x00, 0x00, 0x00)

        assertEquals(CategoryId.OTHER, NotificationSourceEvent.parse(packet)?.category)
    }

    @Test
    fun `returns null for short packet`() {
        assertNull(NotificationSourceEvent.parse(bytes(0x00, 0x00, 0x01)))
        assertNull(NotificationSourceEvent.parse(ByteArray(0)))
    }

    @Test
    fun `returns null for unknown event id`() {
        assertNull(NotificationSourceEvent.parse(bytes(0x07, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00)))
    }

    @Test
    fun `ignores trailing bytes`() {
        val packet = bytes(0x00, 0x00, 0x04, 0x01, 0x10, 0x00, 0x00, 0x00, 0xAB, 0xCD)

        assertEquals(16L, NotificationSourceEvent.parse(packet)?.notificationUid)
    }
}
