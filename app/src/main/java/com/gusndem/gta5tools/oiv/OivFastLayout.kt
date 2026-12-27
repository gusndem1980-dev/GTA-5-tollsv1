package com.gusndem.gta5tools.oiv

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** RPF7 top-level append layout; pure format calculations, no file writes. */
internal object OivFastLayout {
    const val MAX_END = 0x7FFFFFL * 512L
    const val MAX_RESOURCE = 0xFFFFFFL
    fun align(value: Long, alignment: Long): Long {
        require(value >= 0 && alignment in 512L..65536L && (alignment and (alignment - 1)) == 0L)
        return (value + alignment - 1) and (alignment - 1).inv()
    }
    fun slot(nameOffset: Long, offset: Long, length: Long, flags: Pair<Long, Long>?): ByteArray {
        require(nameOffset in 0L..0xFFFFL && offset in 0L..MAX_END && offset % 512 == 0L)
        require(length in 1L..0xFFFFFFFFL && length <= MAX_END - offset)
        if (flags != null) require(length in 16L until MAX_RESOURCE &&
            flags.first in 0L..0xFFFFFFFFL && flags.second in 0L..0xFFFFFFFFL)
        val b = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(nameOffset.toShort())
        fun u24(n: Long) { repeat(3) { b.put((n shr (8 * it)).toByte()) } }
        u24(if (flags == null) 0 else length)
        u24((offset / 512L) or (if (flags != null) 0x800000L else 0L))
        b.putInt((flags?.first ?: length).toInt())
        b.putInt((flags?.second ?: 0L).toInt())
        return b.array()
    }
}
