package io.github.boreddarkness.wearancs.protocol

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class ControlPointCommandsTest {

    @Test
    fun `get notification attributes adds max length only where required`() {
        val packet = ControlPointCommands.getNotificationAttributes(
            uid = 0x01020304,
            attributes = listOf(
                AttributeRequest(NotificationAttributeId.APP_IDENTIFIER),
                AttributeRequest(NotificationAttributeId.TITLE, maxLength = 64),
                AttributeRequest(NotificationAttributeId.MESSAGE, maxLength = 0x0200),
                AttributeRequest(NotificationAttributeId.DATE),
            ),
        )

        assertContentEquals(
            bytes(
                0x00, // CommandID
                0x04, 0x03, 0x02, 0x01, // UID, LE
                0x00, // AppIdentifier
                0x01, 0x40, 0x00, // Title, max 64
                0x03, 0x00, 0x02, // Message, max 512
                0x05, // Date
            ),
            packet,
        )
    }

    @Test
    fun `get app attributes null-terminates the identifier`() {
        val packet = ControlPointCommands.getAppAttributes("com.apple.MobileSMS", listOf(AppAttributeId.DISPLAY_NAME))

        val expected = bytes(0x01) + "com.apple.MobileSMS".encodeToByteArray() + bytes(0x00, 0x00)
        assertContentEquals(expected, packet)
    }

    @Test
    fun `perform notification action encodes uid and action`() {
        assertContentEquals(
            bytes(0x02, 0x2A, 0x00, 0x00, 0x00, 0x01),
            ControlPointCommands.performNotificationAction(42, ActionId.NEGATIVE),
        )
        assertContentEquals(
            bytes(0x02, 0xFF, 0xFF, 0xFF, 0xFF, 0x00),
            ControlPointCommands.performNotificationAction(0xFFFF_FFFFL, ActionId.POSITIVE),
        )
    }

    @Test
    fun `rejects invalid input`() {
        assertFailsWith<IllegalArgumentException> {
            ControlPointCommands.getNotificationAttributes(1, emptyList())
        }
        assertFailsWith<IllegalArgumentException> {
            ControlPointCommands.performNotificationAction(-1, ActionId.POSITIVE)
        }
        assertFailsWith<IllegalArgumentException> {
            ControlPointCommands.performNotificationAction(0x1_0000_0000L, ActionId.POSITIVE)
        }
        assertFailsWith<IllegalArgumentException> {
            AttributeRequest(NotificationAttributeId.TITLE, maxLength = 0x1_0000)
        }
        assertFailsWith<IllegalArgumentException> {
            ControlPointCommands.getAppAttributes("", listOf(AppAttributeId.DISPLAY_NAME))
        }
    }
}
