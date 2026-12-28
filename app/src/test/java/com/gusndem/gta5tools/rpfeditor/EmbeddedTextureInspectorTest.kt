package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test

class EmbeddedTextureInspectorTest {
    private fun fixture(): Rsc7.Parts = Rsc7.Parts(162, 1 shl 26, 1 shl 27, ByteArray(1024), ByteArray(512))
    private fun ptr(w: BinWriter, at: Int, target: Int) = w.u64(at, Rsc7.SYSTEM_BASE + target)
    private fun dictionary(p: Rsc7.Parts) {
        val w = BinWriter(p.system)
        ptr(w, 0x10, 0x80)
        ptr(w, 0x88, 0x100)
        ptr(w, 0x130, 0x180)
        w.u16(0x138, 1)
        ptr(w, 0x180, 0x200)
        ptr(w, 0x228, 0x2A0)
        "test_livery".toByteArray().copyInto(p.system, 0x2A0)
        w.u16(0x250, 8); w.u16(0x252, 8); w.u16(0x254, 1)
        w.u32(0x258, TexFormat.DXT5.code); w.u8(0x25D, 2)
        w.u64(0x270, Rsc7.GRAPHICS_BASE + 32)
    }

    @Test fun readsMetadataWithoutChangingResourceOrPixels() {
        val p = fixture()
        dictionary(p)
        val before = p.system.copyOf()
        val gfxBefore = p.graphics.copyOf()
        val result = EmbeddedTextureInspector.scan(p, listOf(0))
        assertFalse(result.incomplete)
        val t = result.textures.single()
        assertEquals("test_livery", t.name)
        assertEquals(8, t.width); assertEquals(8, t.height)
        assertEquals(2, t.levels); assertEquals("DXT5", t.formatLabel)
        assertEquals(EmbeddedPayloadStatus.IN_RANGE, t.status)
        assertEquals(80L, t.payloadBytes ?: -1L)
        assertArrayEquals(before, p.system)
        assertArrayEquals(gfxBefore, p.graphics)
    }

    @Test fun retainsOnlyExactPayloadWhenRequested() {
        val p = fixture()
        dictionary(p)
        p.graphics[32] = 42
        val metadata = EmbeddedTextureInspector.scan(p, listOf(0))
        assertNull(metadata.payload(0))
        val scan = EmbeddedTextureInspector.scan(p, listOf(0), retainPayloads = true)
        val payload = scan.payload(0)!!
        assertSame(p.graphics, payload.bytes.bytes)
        assertEquals(32, payload.bytes.offset)
        assertEquals(80, payload.bytes.size)
        assertEquals(42, payload.bytes.bytes[payload.bytes.offset].toInt())
        assertNull(scan.payload(-1))
        assertNull(scan.payload(1))
        BinWriter(p.system).u64(0x270, Rsc7.GRAPHICS_BASE + 500)
        assertNull(EmbeddedTextureInspector.scan(p, listOf(0), retainPayloads = true).payload(0))
    }

    @Test fun multipleDrawablesSharingDictionaryCountTextureOnlyOnce() {
        val p = fixture()
        dictionary(p)
        ptr(BinWriter(p.system), 0x50, 0x80)
        val result = EmbeddedTextureInspector.scan(p, listOf(0, 0x40))
        assertEquals(1, result.textures.size)
        assertFalse(result.incomplete)
    }

    @Test fun distinctTextureObjectsWithSameNameAreNotMerged() {
        val p = fixture()
        dictionary(p)
        val w = BinWriter(p.system)
        w.u16(0x138, 2)
        ptr(w, 0x188, 0x300)
        p.system.copyInto(p.system, 0x300, 0x200, 0x278)
        assertEquals(2, EmbeddedTextureInspector.scan(p, listOf(0)).textures.size)
    }

    @Test fun patchRequiresCompleteUnambiguousYftDictionary() {
        val p = fixture()
        dictionary(p)
        assertNotNull(EmbeddedTextureInspector.scan(p, listOf(0), true).yftPatch(0))
        assertNull(EmbeddedTextureInspector.scan(p, listOf(0), false).yftPatch(0))
        assertNull(EmbeddedTextureInspector.scan(p, listOf(0), true).yftPatch(1))
        val w = BinWriter(p.system)
        w.u16(0x138, 2)
        ptr(w, 0x188, 0x300)
        p.system.copyInto(p.system, 0x300, 0x200, 0x278)
        // Separate texture objects aliasing the same physical bytes cannot be replaced.
        assertNull(EmbeddedTextureInspector.scan(p, listOf(0), true).yftPatch(0))
        w.u64(0x370, Rsc7.GRAPHICS_BASE + 128)
        assertNotNull(EmbeddedTextureInspector.scan(p, listOf(0), true).yftPatch(0))
        w.u32(0x358, 0x12345678)
        assertNull(EmbeddedTextureInspector.scan(p, listOf(0), true).yftPatch(0))
        w.u64(0x188, Long.MAX_VALUE)
        assertNull(EmbeddedTextureInspector.scan(p, listOf(0), true).yftPatch(0))
    }

    @Test fun unknownFormatAndBadPayloadRemainVisibleWithoutClaimingValidRange() {
        val p = fixture()
        dictionary(p)
        val w = BinWriter(p.system)
        w.u32(0x258, 0x12345678)
        var t = EmbeddedTextureInspector.scan(p, listOf(0)).textures.single()
        assertEquals(EmbeddedPayloadStatus.UNKNOWN_FORMAT, t.status)
        assertNull(t.payloadBytes)
        w.u32(0x258, TexFormat.DXT5.code)
        w.u64(0x270, Rsc7.GRAPHICS_BASE + 500)
        t = EmbeddedTextureInspector.scan(p, listOf(0)).textures.single()
        assertEquals(EmbeddedPayloadStatus.INVALID_PAYLOAD, t.status)
        assertNull(t.payloadBytes)
    }

    @Test fun noDictionaryIsDistinctFromBrokenPointersOrUnterminatedNames() {
        val p = fixture()
        assertEquals(EmbeddedTextureScan(), EmbeddedTextureInspector.scan(p, listOf(0)))
        dictionary(p)
        val w = BinWriter(p.system)
        w.u64(0x180, Long.MAX_VALUE)
        assertTrue(EmbeddedTextureInspector.scan(p, listOf(0)).incomplete)
        ptr(w, 0x180, 0x200)
        ptr(w, 0x228, 0x3FF)
        p.system[0x3FF] = 65
        val result = EmbeddedTextureInspector.scan(p, listOf(0))
        assertTrue(result.incomplete)
        assertTrue(result.textures.isEmpty())
    }
}
