package com.gusndem.gta5tools.oiv

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OivFastLayoutTest {
    private fun u24(b: ByteBuffer): Long {
        var value = 0L
        repeat(3) { value = value or ((b.get().toLong() and 255) shl (8 * it)) }
        return value
    }

    @Test fun binarySlotKeepsNameAndStoresRawNewOffset() {
        val b = ByteBuffer.wrap(OivFastLayout.slot(0x1234, 4096, 1234, null)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x1234, b.short.toInt())
        assertEquals(0L, u24(b))
        assertEquals(8L, u24(b))
        assertEquals(1234, b.int)
        assertEquals(0, b.int)
    }

    @Test fun resourceSlotEncodesFlagAndSize() {
        val b = ByteBuffer.wrap(OivFastLayout.slot(7, 8192, 123, 0x10000000L to 0x20000000L)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(7, b.short.toInt())
        assertEquals(123L, u24(b))
        assertEquals(0x800010L, u24(b))
        assertEquals(0x10000000, b.int)
        assertEquals(0x20000000, b.int)
    }

    @Test fun refusesOverflowAndUnsupportedLargeResource() {
        assertEquals(1024L, OivFastLayout.align(513, 512))
        assertEquals(65536L, OivFastLayout.align(1, 65536))
        for (run in listOf<() -> Unit>(
            { OivFastLayout.slot(0, 513, 10, null) },
            { OivFastLayout.slot(0, OivFastLayout.MAX_END, 1, null) },
            { OivFastLayout.slot(0, 512, OivFastLayout.MAX_RESOURCE, 0L to 0L) }
        )) {
            try { run(); fail("Invalid fast layout accepted") }
            catch (_: IllegalArgumentException) { }
        }
    }
}
