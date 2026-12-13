package io.github.boreddarkness.wearancs.protocol

/** Builds a ByteArray from ints, e.g. `bytes(0x00, 0xFF)`. */
fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

/** Encodes an ANCS attribute tuple: id(1) length(2, LE) UTF-8 value. */
fun tuple(id: Int, value: String): ByteArray {
    val encoded = value.encodeToByteArray()
    return bytes(id, encoded.size and 0xFF, encoded.size ushr 8) + encoded
}

/** Splits [data] into chunks of [size] bytes, imitating BLE MTU fragmentation. */
fun ByteArray.chunked(size: Int): List<ByteArray> =
    (indices step size).map { copyOfRange(it, minOf(it + size, this.size)) }
