package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class EmbeddedModelResizeTest {
    private val format = TexFormat.DXT5

    private fun resource(version: Int = 165) = Rsc7.Parts(
        version, 1 shl 17, 1 shl 17, ByteArray(8192), ByteArray(8192)
    )

    private fun ptr(w: BinWriter, at: Int, target: Int) =
        w.u64(at, Rsc7.SYSTEM_BASE + target)

    private fun texture(p: Rsc7.Parts, drawable: Int, graphicsAt: Int = 128) {
        val w = BinWriter(p.system)
        val sg = 0x300
        val dict = 0x340
        val array = 0x390
        val t = 0x400
        val label = 0x490
        ptr(w, drawable + 0x10, sg)
        ptr(w, sg + 8, dict)
        ptr(w, dict + 0x30, array)
        w.u16(dict + 0x38, 1)
        ptr(w, array, t)
        ptr(w, t + 0x28, label)
        "resize_test".toByteArray().copyInto(p.system, label)
        w.u16(t + 0x50, 8)
        w.u16(t + 0x52, 8)
        w.u16(t + 0x54, 1)
        w.u16(t + 0x56, format.stride(8))
        w.u32(t + 0x58, format.code)
        w.u8(t + 0x5D, 2)
        w.u64(t + 0x70, Rsc7.GRAPHICS_BASE + graphicsAt)
    }

    private fun geometry(p: Rsc7.Parts, drawable: Int, vertexAt: Int, indexAt: Int) {
        val w = BinWriter(p.system)
        ptr(w, drawable + 0x58, 0x700)
        ptr(w, 0x700, 0x720)
        w.u16(0x708, 1)
        ptr(w, 0x720, 0x740)
        ptr(w, 0x748, 0x780)
        w.u16(0x750, 1)
        ptr(w, 0x780, 0x800)
        ptr(w, 0x818, 0x880)
        ptr(w, 0x838, 0x8B0)
        w.u32(0x858, 6)
        w.u16(0x860, 4)
        w.u16(0x870, 12)
        w.u64(0x8A0, Rsc7.GRAPHICS_BASE + vertexAt)
        w.u64(0x8C0, Rsc7.GRAPHICS_BASE + indexAt)
    }

    private fun ydrFixture(vertexAt: Int = 0, indexAt: Int = 64): Rsc7.Parts {
        val p = resource()
        texture(p, 0)
        geometry(p, 0, vertexAt, indexAt)
        return p
    }

    private fun yddFixture(): Pair<Rsc7.Parts, List<Int>> {
        val p = resource()
        val w = BinWriter(p.system)
        ptr(w, 0x30, 0x80)
        w.u16(0x38, 1)
        ptr(w, 0x80, 0x100)
        texture(p, 0x100)
        geometry(p, 0x100, 0, 64)
        return p to listOf(0x100)
    }

    private fun dds(width: Int, height: Int, levels: Int): ByteArray {
        val size = format.chainSize(width, height, levels).toInt()
        val raw = ByteArray(size) { (it * 13).toByte() }
        return Dds.write(YtdTexture("resize_test", width, height, 1, format, levels, raw, ByteArray(0)))
    }

    @Test fun resizeCapacityStopsAtRsc7PageBoundary() {
        val flags = 2 shl 17 // two 8 KiB pages, emitted largest-page first
        assertEquals(16_384L, Rsc7.sizeFromFlags(flags))
        assertEquals(8_192 - 128, Rsc7.pageCapacityAt(flags, 128))
        assertEquals(8_192, Rsc7.pageCapacityAt(flags, 8_192))
        assertNull(Rsc7.pageCapacityAt(flags, 16_384))
    }

    @Test fun ydrResizeUpdatesOnlyTextureMetadataAndProvenPadding() {
        val p = ydrFixture()
        val beforeSystem = p.system.copyOf()
        val beforeGraphics = p.graphics.copyOf()
        val scan = EmbeddedTextureInspector.scan(p, listOf(0), true, ModelFileKind.YDR)
        val patch = scan.modelPatch(0, ModelFileKind.YDR)!!
        assertTrue(patch.supportsResize)

        val payload = patch.readDdsForReplacement(ByteArrayInputStream(dds(16, 16, 3)))
        assertEquals(16, payload.width)
        assertEquals(16, payload.height)
        assertEquals(3, payload.levels)
        assertEquals(336, payload.bytes.size)

        val output = ByteArrayOutputStream()
        patch.write(payload, output)
        patch.verify(payload, ByteArrayInputStream(output.toByteArray()))
        val parsed = Rsc7.parse(output.toByteArray())

        val expectedSystem = beforeSystem.copyOf().also {
            val w = BinWriter(it)
            w.u16(0x450, 16)
            w.u16(0x452, 16)
            w.u16(0x456, format.stride(16))
            w.u8(0x45D, 3)
        }
        val expectedGraphics = beforeGraphics.copyOf().also {
            it.fill(0, 128, it.size)
            payload.bytes.copyInto(it, 128)
        }
        assertArrayEquals(expectedSystem, parsed.system)
        assertArrayEquals(expectedGraphics, parsed.graphics)
        assertArrayEquals(beforeSystem, p.system)
        assertArrayEquals(beforeGraphics, p.graphics)
    }

    @Test fun yddResizeUsesValidatedDrawableGeometryPointers() {
        val (p, drawables) = yddFixture()
        val scan = EmbeddedTextureInspector.scan(p, drawables, true, ModelFileKind.YDD)
        val patch = scan.modelPatch(0, ModelFileKind.YDD)
        assertNotNull(patch)
        assertTrue(patch!!.supportsResize)
        val payload = patch.readDdsForReplacement(ByteArrayInputStream(dds(16, 16, 3)))
        assertEquals(336, payload.bytes.size)
    }

    @Test fun resizeIsDisabledWhenTailIsUsedOrGeometryFollowsTexture() {
        val nonZeroTail = ydrFixture().also { it.graphics[300] = 1 }
        val first = EmbeddedTextureInspector.scan(nonZeroTail, listOf(0), true, ModelFileKind.YDR)
            .modelPatch(0, ModelFileKind.YDR)
        assertNotNull(first)
        assertFalse(first!!.supportsResize)

        val geometryAfter = ydrFixture(vertexAt = 512, indexAt = 700)
        val second = EmbeddedTextureInspector.scan(geometryAfter, listOf(0), true, ModelFileKind.YDR)
            .modelPatch(0, ModelFileKind.YDR)
        assertNotNull(second)
        assertFalse(second!!.supportsResize)
    }

    @Test fun unknownGraphicsPointerAndUnparsedYftGeometryDisableResize() {
        val unknown = ydrFixture().also {
            BinWriter(it.system).u64(0xA00, Rsc7.GRAPHICS_BASE + 900)
        }
        val ydrPatch = EmbeddedTextureInspector.scan(unknown, listOf(0), true, ModelFileKind.YDR)
            .modelPatch(0, ModelFileKind.YDR)
        assertNotNull(ydrPatch)
        assertFalse(ydrPatch!!.supportsResize)

        val yft = resource(162)
        texture(yft, 0)
        BinWriter(yft.system).u64(0xA00, Rsc7.GRAPHICS_BASE + 8)
        val yftPatch = EmbeddedTextureInspector.scan(yft, listOf(0), true, ModelFileKind.YFT)
            .modelPatch(0, ModelFileKind.YFT)
        assertNotNull(yftPatch)
        assertFalse(yftPatch!!.supportsResize)
    }

    @Test fun changedLayoutAndPayloadLargerThanCapacityAreRejectedWhenUnsafe() {
        val p = ydrFixture(vertexAt = 512, indexAt = 700)
        val patch = EmbeddedTextureInspector.scan(p, listOf(0), true, ModelFileKind.YDR)
            .modelPatch(0, ModelFileKind.YDR)!!
        try {
            patch.readDdsForReplacement(ByteArrayInputStream(dds(16, 16, 3)))
            fail("Unsafe resize must be rejected.")
        } catch (_: IllegalArgumentException) { }

        val safe = EmbeddedTextureInspector.scan(ydrFixture(), listOf(0), true, ModelFileKind.YDR)
            .modelPatch(0, ModelFileKind.YDR)!!
        try {
            safe.readDdsForReplacement(ByteArrayInputStream(dds(128, 128, 8)))
            fail("Payload beyond the existing graphics capacity must be rejected.")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun exactLayoutReplacementRemainsAvailableWithoutResize() {
        val p = ydrFixture(vertexAt = 512, indexAt = 700)
        val patch = EmbeddedTextureInspector.scan(p, listOf(0), true, ModelFileKind.YDR)
            .modelPatch(0, ModelFileKind.YDR)!!
        assertFalse(patch.supportsResize)
        val payload = patch.readDdsForReplacement(ByteArrayInputStream(dds(8, 8, 2)))
        assertEquals(8, payload.width)
        assertEquals(8, payload.height)
        assertEquals(2, payload.levels)
    }
}
