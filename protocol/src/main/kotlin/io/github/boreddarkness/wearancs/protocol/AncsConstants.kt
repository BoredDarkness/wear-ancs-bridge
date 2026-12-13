package io.github.boreddarkness.wearancs.protocol

/**
 * Constants from the Apple Notification Center Service (ANCS) specification.
 *
 * UUIDs are kept as strings so this module stays free of Android dependencies.
 */
object AncsUuids {
    const val SERVICE = "7905F431-B5CE-4E99-A40F-4B1E122D00D0"
    const val NOTIFICATION_SOURCE = "9FBF120D-6301-42D9-8C58-25E699A21DBD"
    const val CONTROL_POINT = "69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9"
    const val DATA_SOURCE = "22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB"
}

enum class EventId(val code: Int) {
    ADDED(0),
    MODIFIED(1),
    REMOVED(2);

    companion object {
        fun from(code: Int): EventId? = entries.firstOrNull { it.code == code }
    }
}

enum class CategoryId(val code: Int) {
    OTHER(0),
    INCOMING_CALL(1),
    MISSED_CALL(2),
    VOICEMAIL(3),
    SOCIAL(4),
    SCHEDULE(5),
    EMAIL(6),
    NEWS(7),
    HEALTH_AND_FITNESS(8),
    BUSINESS_AND_FINANCE(9),
    LOCATION(10),
    ENTERTAINMENT(11);

    companion object {
        /** Unknown (future) categories fall back to [OTHER], as the spec recommends. */
        fun from(code: Int): CategoryId = entries.firstOrNull { it.code == code } ?: OTHER
    }
}

/** Bit mask values of the EventFlags field. */
object EventFlags {
    const val SILENT = 1 shl 0
    const val IMPORTANT = 1 shl 1
    const val PRE_EXISTING = 1 shl 2
    const val POSITIVE_ACTION = 1 shl 3
    const val NEGATIVE_ACTION = 1 shl 4
}

enum class CommandId(val code: Int) {
    GET_NOTIFICATION_ATTRIBUTES(0),
    GET_APP_ATTRIBUTES(1),
    PERFORM_NOTIFICATION_ACTION(2),
}

enum class NotificationAttributeId(val code: Int, val hasMaxLength: Boolean) {
    APP_IDENTIFIER(0, false),
    TITLE(1, true),
    SUBTITLE(2, true),
    MESSAGE(3, true),
    MESSAGE_SIZE(4, false),
    DATE(5, false),
    POSITIVE_ACTION_LABEL(6, false),
    NEGATIVE_ACTION_LABEL(7, false);

    companion object {
        fun from(code: Int): NotificationAttributeId? = entries.firstOrNull { it.code == code }
    }
}

enum class AppAttributeId(val code: Int) {
    DISPLAY_NAME(0);

    companion object {
        fun from(code: Int): AppAttributeId? = entries.firstOrNull { it.code == code }
    }
}

enum class ActionId(val code: Int) {
    POSITIVE(0),
    NEGATIVE(1),
}

/** ATT error codes the iPhone returns when a Control Point write is rejected. */
enum class AncsError(val code: Int) {
    UNKNOWN_COMMAND(0xA0),
    INVALID_COMMAND(0xA1),
    INVALID_PARAMETER(0xA2),
    ACTION_FAILED(0xA3);

    companion object {
        fun from(code: Int): AncsError? = entries.firstOrNull { it.code == code }
    }
}
