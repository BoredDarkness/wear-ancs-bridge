package io.github.boreddarkness.wearancs.protocol

/**
 * One 8-byte packet received from the Notification Source characteristic.
 *
 * Layout: EventID(1) EventFlags(1) CategoryID(1) CategoryCount(1) NotificationUID(4, LE)
 */
data class NotificationSourceEvent(
    val eventId: EventId,
    val flags: Int,
    val category: CategoryId,
    val categoryCount: Int,
    val notificationUid: Long,
) {
    val isSilent get() = flags and EventFlags.SILENT != 0
    val isImportant get() = flags and EventFlags.IMPORTANT != 0
    val isPreExisting get() = flags and EventFlags.PRE_EXISTING != 0
    val hasPositiveAction get() = flags and EventFlags.POSITIVE_ACTION != 0
    val hasNegativeAction get() = flags and EventFlags.NEGATIVE_ACTION != 0

    companion object {
        const val SIZE = 8

        /**
         * Parses a packet. Returns `null` for packets that are too short or carry an
         * unknown EventID, so a single bad packet never crashes the connection.
         * Extra trailing bytes are ignored for forward compatibility.
         */
        fun parse(bytes: ByteArray): NotificationSourceEvent? {
            if (bytes.size < SIZE) return null
            val eventId = EventId.from(bytes.u8(0)) ?: return null
            return NotificationSourceEvent(
                eventId = eventId,
                flags = bytes.u8(1),
                category = CategoryId.from(bytes.u8(2)),
                categoryCount = bytes.u8(3),
                notificationUid = bytes.u32le(4),
            )
        }
    }
}
