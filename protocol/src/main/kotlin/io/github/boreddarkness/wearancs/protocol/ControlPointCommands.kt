package io.github.boreddarkness.wearancs.protocol

/** A requested notification attribute, with a max length for Title/Subtitle/Message. */
data class AttributeRequest(
    val id: NotificationAttributeId,
    val maxLength: Int = DEFAULT_MAX_LENGTH,
) {
    init {
        require(maxLength in 1..0xFFFF) { "maxLength must fit in uint16, was $maxLength" }
    }

    companion object {
        const val DEFAULT_MAX_LENGTH = 256
    }
}

/** Builders for packets written to the Control Point characteristic. */
object ControlPointCommands {

    fun getNotificationAttributes(uid: Long, attributes: List<AttributeRequest>): ByteArray {
        require(attributes.isNotEmpty()) { "At least one attribute must be requested" }
        val out = mutableListOf<Byte>()
        out.putU8(CommandId.GET_NOTIFICATION_ATTRIBUTES.code)
        out.putU32le(uid)
        for (attr in attributes) {
            out.putU8(attr.id.code)
            if (attr.id.hasMaxLength) out.putU16le(attr.maxLength)
        }
        return out.toByteArray()
    }

    fun getAppAttributes(appIdentifier: String, attributes: List<AppAttributeId>): ByteArray {
        require(appIdentifier.isNotEmpty()) { "App identifier must not be empty" }
        require(attributes.isNotEmpty()) { "At least one attribute must be requested" }
        val out = mutableListOf<Byte>()
        out.putU8(CommandId.GET_APP_ATTRIBUTES.code)
        appIdentifier.encodeToByteArray().forEach { out.add(it) }
        out.putU8(0) // NULL terminator
        attributes.forEach { out.putU8(it.code) }
        return out.toByteArray()
    }

    fun performNotificationAction(uid: Long, action: ActionId): ByteArray {
        val out = mutableListOf<Byte>()
        out.putU8(CommandId.PERFORM_NOTIFICATION_ACTION.code)
        out.putU32le(uid)
        out.putU8(action.code)
        return out.toByteArray()
    }
}
