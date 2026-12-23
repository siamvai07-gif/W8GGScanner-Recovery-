package com.example.core

/**
 * Bounds-checked little-endian / big-endian binary reader.
 * Never throws unchecked index errors when callers verify [hasRemaining].
 */
class BinaryReader(
    private val data: ByteArray,
    private val littleEndian: Boolean = true
) {
    var position: Int = 0
        private set

    val size: Int get() = data.size
    val remaining: Int get() = (data.size - position).coerceAtLeast(0)

    fun hasRemaining(count: Int): Boolean = count >= 0 && position >= 0 && position <= data.size - count

    fun seek(offset: Int): Boolean {
        if (offset < 0 || offset > data.size) return false
        position = offset
        return true
    }

    fun skip(count: Int): Boolean = seek(position + count)

    fun readU8(): Int {
        require(hasRemaining(1)) { "Unexpected EOF at $position reading u8" }
        return data[position++].toInt() and 0xFF
    }

    fun readU16(): Int {
        require(hasRemaining(2)) { "Unexpected EOF at $position reading u16" }
        val b0 = data[position++].toInt() and 0xFF
        val b1 = data[position++].toInt() and 0xFF
        return if (littleEndian) (b1 shl 8) or b0 else (b0 shl 8) or b1
    }

    fun readI32(): Int {
        require(hasRemaining(4)) { "Unexpected EOF at $position reading i32" }
        val b0 = data[position++].toInt() and 0xFF
        val b1 = data[position++].toInt() and 0xFF
        val b2 = data[position++].toInt() and 0xFF
        val b3 = data[position++].toInt() and 0xFF
        return if (littleEndian) {
            (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
        } else {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }

    fun readU32(): Long = readI32().toLong() and 0xFFFFFFFFL

    fun readI64(): Long {
        val lo = readU32()
        val hi = readU32()
        return if (littleEndian) (hi shl 32) or lo else (lo shl 32) or hi
    }

    fun readBytes(count: Int): ByteArray {
        require(hasRemaining(count)) { "Unexpected EOF at $position reading $count bytes" }
        val out = data.copyOfRange(position, position + count)
        position += count
        return out
    }

    fun u16At(offset: Int): Int {
        val saved = position
        position = offset
        val v = readU16()
        position = saved
        return v
    }

    fun i32At(offset: Int): Int {
        val saved = position
        position = offset
        val v = readI32()
        position = saved
        return v
    }

    fun u32At(offset: Int): Long = i32At(offset).toLong() and 0xFFFFFFFFL

    fun u8At(offset: Int): Int {
        require(offset in data.indices) { "Offset $offset out of range (size=${data.size})" }
        return data[offset].toInt() and 0xFF
    }

    fun slice(offset: Int, length: Int): ByteArray {
        require(offset >= 0 && length >= 0 && offset <= data.size - length) {
            "Slice [$offset, +$length) out of bounds (${data.size})"
        }
        return data.copyOfRange(offset, offset + length)
    }

    fun readUleb128(): Int {
        var result = 0
        var shift = 0
        for (i in 0 until 5) {
            if (!hasRemaining(1)) return result
            val b = readU8()
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        return result
    }
}
