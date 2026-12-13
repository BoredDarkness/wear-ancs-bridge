package io.github.boreddarkness.wearancs.protocol

/** All multi-byte ANCS fields are little-endian. */
internal fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

internal fun ByteArray.u16le(index: Int): Int = u8(index) or (u8(index + 1) shl 8)

internal fun ByteArray.u32le(index: Int): Long =
    (u8(index).toLong()) or
        (u8(index + 1).toLong() shl 8) or
        (u8(index + 2).toLong() shl 16) or
        (u8(index + 3).toLong() shl 24)

internal fun MutableList<Byte>.putU8(value: Int) {
    add((value and 0xFF).toByte())
}

internal fun MutableList<Byte>.putU16le(value: Int) {
    putU8(value)
    putU8(value ushr 8)
}

internal fun MutableList<Byte>.putU32le(value: Long) {
    require(value in 0..0xFFFF_FFFFL) { "uint32 out of range: $value" }
    for (shift in 0 until 32 step 8) putU8((value ushr shift).toInt())
}
