package io.github.boreddarkness.wearancs.protocol

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DataSourceAssemblerTest {

    private val uid = 7L
    private val ids = listOf(
        NotificationAttributeId.APP_IDENTIFIER,
        NotificationAttributeId.TITLE,
        NotificationAttributeId.MESSAGE,
    )

    private fun notificationResponse(
        uid: Long = this.uid,
        app: String = "com.apple.MobileSMS",
        title: String = "Анастасія",
        message: String = "Купи молоко 🥛",
    ): ByteArray =
        bytes(0x00, (uid and 0xFF).toInt(), ((uid shr 8) and 0xFF).toInt(), ((uid shr 16) and 0xFF).toInt(), ((uid shr 24) and 0xFF).toInt()) +
            tuple(0, app) + tuple(1, title) + tuple(3, message)

    private fun expectedNotification() = DataSourceResponse.NotificationAttributes(
        notificationUid = uid,
        attributes = mapOf(
            NotificationAttributeId.APP_IDENTIFIER to "com.apple.MobileSMS",
            NotificationAttributeId.TITLE to "Анастасія",
            NotificationAttributeId.MESSAGE to "Купи молоко 🥛",
        ),
    )

    @Test
    fun `parses response delivered in one packet`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))

        val result = assembler.onFragment(notificationResponse())

        assertEquals(listOf<DataSourceResponse>(expectedNotification()), result)
        assertEquals(0, assembler.pendingCount)
    }

    @Test
    fun `reassembles response split at every possible chunk size`() {
        val full = notificationResponse()
        // Chunk size 1 splits multi-byte UTF-8 characters and every header field.
        for (chunkSize in 1..full.size) {
            val assembler = DataSourceAssembler()
            assembler.expect(PendingRequest.NotificationAttributes(uid, ids))

            val results = full.chunked(chunkSize).flatMap { assembler.onFragment(it) }

            assertEquals(listOf<DataSourceResponse>(expectedNotification()), results, "chunk size $chunkSize")
        }
    }

    @Test
    fun `returns nothing until the last fragment arrives`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))
        val chunks = notificationResponse().chunked(20)

        chunks.dropLast(1).forEach { assertTrue(assembler.onFragment(it).isEmpty()) }
        assertEquals(1, assembler.onFragment(chunks.last()).size)
    }

    @Test
    fun `handles two responses arriving in one fragment`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))
        assembler.expect(PendingRequest.AppAttributes("com.apple.MobileSMS", listOf(AppAttributeId.DISPLAY_NAME)))

        val appResponse = bytes(0x01) + "com.apple.MobileSMS".encodeToByteArray() + bytes(0x00) + tuple(0, "Повідомлення")
        val results = assembler.onFragment(notificationResponse() + appResponse)

        assertEquals(
            listOf(
                expectedNotification(),
                DataSourceResponse.AppAttributes("com.apple.MobileSMS", mapOf(AppAttributeId.DISPLAY_NAME to "Повідомлення")),
            ),
            results,
        )
    }

    @Test
    fun `parses empty attribute values`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))

        val result = assembler.onFragment(notificationResponse(title = "", message = ""))

        val attrs = (result.single() as DataSourceResponse.NotificationAttributes).attributes
        assertEquals("", attrs[NotificationAttributeId.TITLE])
        assertEquals("", attrs[NotificationAttributeId.MESSAGE])
    }

    @Test
    fun `rejects response for a different notification and recovers`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))

        assertFailsWith<MalformedResponseException> { assembler.onFragment(notificationResponse(uid = 99)) }
        assertEquals(0, assembler.pendingCount)

        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))
        assertEquals(listOf<DataSourceResponse>(expectedNotification()), assembler.onFragment(notificationResponse()))
    }

    @Test
    fun `rejects wrong command id`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))

        assertFailsWith<MalformedResponseException> { assembler.onFragment(bytes(0x01, 0x00)) }
    }

    @Test
    fun `rejects attributes in unexpected order`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))
        val swapped = bytes(0x00, 0x07, 0x00, 0x00, 0x00) + tuple(1, "Title") + tuple(0, "app")

        assertFailsWith<MalformedResponseException> { assembler.onFragment(swapped) }
    }

    @Test
    fun `rejects data when nothing is pending`() {
        val assembler = DataSourceAssembler()

        assertFailsWith<MalformedResponseException> { assembler.onFragment(bytes(0x00, 0x01)) }
    }

    @Test
    fun `cancel removes a rejected request so the next response still matches`() {
        val assembler = DataSourceAssembler()
        val rejected = PendingRequest.NotificationAttributes(99, ids)
        assembler.expect(rejected)
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))

        assertTrue(assembler.cancel(rejected))
        assertEquals(false, assembler.cancel(rejected))

        assertEquals(listOf<DataSourceResponse>(expectedNotification()), assembler.onFragment(notificationResponse()))
    }

    @Test
    fun `reset discards partial data`() {
        val assembler = DataSourceAssembler()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))
        assembler.onFragment(notificationResponse().copyOfRange(0, 10))

        assembler.reset()
        assembler.expect(PendingRequest.NotificationAttributes(uid, ids))

        assertEquals(listOf<DataSourceResponse>(expectedNotification()), assembler.onFragment(notificationResponse()))
    }
}
