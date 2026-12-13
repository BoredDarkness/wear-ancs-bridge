package io.github.boreddarkness.wearancs.protocol

/** A fully reassembled response from the Data Source characteristic. */
sealed interface DataSourceResponse {
    data class NotificationAttributes(
        val notificationUid: Long,
        val attributes: Map<NotificationAttributeId, String>,
    ) : DataSourceResponse

    data class AppAttributes(
        val appIdentifier: String,
        val attributes: Map<AppAttributeId, String>,
    ) : DataSourceResponse
}

/** What the assembler expects to receive next, in the order commands were written. */
sealed interface PendingRequest {
    data class NotificationAttributes(
        val notificationUid: Long,
        val attributeIds: List<NotificationAttributeId>,
    ) : PendingRequest

    data class AppAttributes(
        val appIdentifier: String,
        val attributeIds: List<AppAttributeId>,
    ) : PendingRequest
}

class MalformedResponseException(message: String) : RuntimeException(message)

/**
 * Reassembles Data Source responses that the iPhone splits across several GATT
 * notifications.
 *
 * ANCS answers Control Point commands strictly in order, so every command that
 * expects a response is registered with [expect] right after it is written.
 * Each incoming fragment goes to [onFragment], which returns every response that
 * became complete (usually zero or one).
 *
 * On malformed data the assembler drops the current request and the buffer, then
 * throws [MalformedResponseException]; callers should log it and carry on.
 */
class DataSourceAssembler {

    private val pending = ArrayDeque<PendingRequest>()
    private var buffer = ByteArray(0)

    val pendingCount: Int get() = pending.size

    fun expect(request: PendingRequest) {
        pending.addLast(request)
    }

    /**
     * Removes a request that will never be answered, e.g. because the iPhone rejected
     * the Control Point write. Returns `false` if it was not pending.
     */
    fun cancel(request: PendingRequest): Boolean {
        val index = pending.indexOf(request)
        if (index < 0) return false
        pending.removeAt(index)
        // Bytes already buffered belong to the head request; drop them if we just removed it.
        if (index == 0) buffer = ByteArray(0)
        return true
    }

    fun reset() {
        pending.clear()
        buffer = ByteArray(0)
    }

    fun onFragment(fragment: ByteArray): List<DataSourceResponse> {
        buffer += fragment
        val completed = mutableListOf<DataSourceResponse>()
        while (true) {
            val request = pending.firstOrNull() ?: break
            val result = try {
                tryParse(request, buffer)
            } catch (e: MalformedResponseException) {
                pending.removeFirst()
                buffer = ByteArray(0)
                throw e
            } ?: break
            completed += result.response
            pending.removeFirst()
            buffer = buffer.copyOfRange(result.consumed, buffer.size)
        }
        if (pending.isEmpty() && buffer.isNotEmpty()) {
            val stray = buffer.size
            buffer = ByteArray(0)
            // Don't lose responses that did complete; only fail when the whole fragment was garbage.
            if (completed.isEmpty()) {
                throw MalformedResponseException("Received $stray unexpected byte(s) with no pending request")
            }
        }
        return completed
    }

    private class Parsed(val response: DataSourceResponse, val consumed: Int)

    /** Returns `null` while the response is still incomplete. */
    private fun tryParse(request: PendingRequest, data: ByteArray): Parsed? {
        if (data.isEmpty()) return null
        return when (request) {
            is PendingRequest.NotificationAttributes -> parseNotification(request, data)
            is PendingRequest.AppAttributes -> parseApp(request, data)
        }
    }

    private fun parseNotification(request: PendingRequest.NotificationAttributes, data: ByteArray): Parsed? {
        checkCommandId(data, CommandId.GET_NOTIFICATION_ATTRIBUTES)
        if (data.size < 5) return null
        val uid = data.u32le(1)
        if (uid != request.notificationUid) {
            throw MalformedResponseException("Expected UID ${request.notificationUid}, got $uid")
        }
        var offset = 5
        val values = linkedMapOf<NotificationAttributeId, String>()
        for (expectedId in request.attributeIds) {
            val tuple = readTuple(data, offset) ?: return null
            if (tuple.id != expectedId.code) {
                throw MalformedResponseException("Expected attribute ${expectedId.code}, got ${tuple.id}")
            }
            values[expectedId] = tuple.value
            offset = tuple.next
        }
        return Parsed(DataSourceResponse.NotificationAttributes(uid, values), offset)
    }

    private fun parseApp(request: PendingRequest.AppAttributes, data: ByteArray): Parsed? {
        checkCommandId(data, CommandId.GET_APP_ATTRIBUTES)
        val terminator = (1 until data.size).firstOrNull { data[it] == 0.toByte() } ?: return null
        val appId = data.copyOfRange(1, terminator).decodeToString()
        if (appId != request.appIdentifier) {
            throw MalformedResponseException("Expected app '${request.appIdentifier}', got '$appId'")
        }
        var offset = terminator + 1
        val values = linkedMapOf<AppAttributeId, String>()
        for (expectedId in request.attributeIds) {
            val tuple = readTuple(data, offset) ?: return null
            if (tuple.id != expectedId.code) {
                throw MalformedResponseException("Expected app attribute ${expectedId.code}, got ${tuple.id}")
            }
            values[expectedId] = tuple.value
            offset = tuple.next
        }
        return Parsed(DataSourceResponse.AppAttributes(appId, values), offset)
    }

    private fun checkCommandId(data: ByteArray, expected: CommandId) {
        val actual = data.u8(0)
        if (actual != expected.code) {
            throw MalformedResponseException("Expected command ${expected.code}, got $actual")
        }
    }

    private class Tuple(val id: Int, val value: String, val next: Int)

    /** Attribute tuple: AttributeID(1) Length(2, LE) Value(Length bytes of UTF-8). */
    private fun readTuple(data: ByteArray, offset: Int): Tuple? {
        if (data.size < offset + 3) return null
        val id = data.u8(offset)
        val length = data.u16le(offset + 1)
        val start = offset + 3
        val end = start + length
        if (data.size < end) return null
        return Tuple(id, data.copyOfRange(start, end).decodeToString(), end)
    }
}
