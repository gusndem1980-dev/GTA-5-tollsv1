package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class EmbeddedDrawablePatchTest {
    private val format = TexFormat.DXT5
    private val len = format.chainSize(8, 8, 2).toInt()

    private fun resource() = Rsc7.Parts(165, 1 shl 24, 1 shl 26,
        ByteArray(4096), ByteArray(1024) { (it * 19).toByte() })

    private fun ptr(w: BinWriter, at: Int, target: Int) =
        w.u64(at, Rsc7.SYSTEM_BASE + target)

    private fun texture(p: Rsc7.Parts, drawable: Int, block: Int, gfxAt: Int, name: String) {
        val w = BinWriter(p.system)
        val sg = block
        val dict = block + 0x40
        val array = block + 0x90
        val t = block + 0x100
        val label = block + 0x190
        ptr(w, drawable + 0x10, sg)
        ptr(w, sg + 8, dict)
        ptr(w, dict + 0x30, array)
        w.u16(dict + 0x38, 1)
        ptr(w, array, t)
        ptr(w, t + 0x28, label)
        name.toByteArray().copyInto(p.system, label)
        w.u16(t + 0x50, 8); w.u16(t + 0x52, 8); w.u16(t + 0x54, 1)
        w.u32(t + 0x58, format.code); w.u8(t + 0x5D, 2)
        w.u64(t + 0x70, Rsc7.GRAPHICS_BASE + gfxAt)
    }

    /** Populates a non-primary LOD, to ensure the write guard is not limited to LOD0. */
    private fun geometry(p: Rsc7.Parts, drawable: Int, vertexGfxAt: Int) {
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
        w.u32(0x858, 6); w.u16(0x860, 4); w.u16(0x870, 12)
        w.u64(0x8A0, Rsc7.GRAPHICS_BASE + vertexGfxAt)
        w.u64(0x8C0, Rsc7.GRAPHICS_BASE + 700)
    }

    private fun ydd(p: Rsc7.Parts): List<Int> {
        val w = BinWriter(p.system)
        ptr(w, 0x30, 0x80)
        w.u16(0x38, 2)
        ptr(w, 0x80, 0x100)
        ptr(w, 0x88, 0x200)
        texture(p, 0x100, 0x300, 128, "first")
        texture(p, 0x200, 0x500, 256, "second")
        geometry(p, 0x200, 512)
        return listOf(0x100, 0x200)
    }

    @Test fun ydrRootCopyPreservesEverythingExceptChosenTexture() {
        val p = resource()
        texture(p, 0, 0x300, 128, "prop")
        geometry(p, 0, 512)
        val scan = EmbeddedTextureInspector.scan(p, listOf(0), true, ModelFileKind.YDR)
        assertNotNull(scan.modelPatch(0, ModelFileKind.YDR))
        assertNull(scan.modelPatch(0, ModelFileKind.YDD))
        assertNull(scan.yftPatch(0))
        assertNull(EmbeddedTextureInspector.scan(p, listOf(0), true).modelPatch(0, ModelFileKind.YDR))
        assertCopy(p, scan.modelPatch(0, ModelFileKind.YDR)!!, 128)
    }

    @Test fun yddCopySelectsExactMemberAndPreservesOtherDictionary() {
        val p = resource()
        val drawables = ydd(p)
        val scan = EmbeddedTextureInspector.scan(p, drawables, true, ModelFileKind.YDD)
        assertEquals(listOf("first", "second"), scan.textures.map { it.name })
        assertNotNull(scan.modelPatch(0, ModelFileKind.YDD))
        assertNull(scan.modelPatch(1, ModelFileKind.YDR))
        assertCopy(p, scan.modelPatch(1, ModelFileKind.YDD)!!, 256)
    }

    @Test fun incompleteYddInventoryAndGraphicsOverlapAreReadOnly() {
        val p = resource()
        val drawables = ydd(p)
        val partial = EmbeddedTextureInspector.scan(p, listOf(drawables.first()), true, ModelFileKind.YDD)
        assertNotNull(partial.payload(0))
        assertNull(partial.modelPatch(0, ModelFileKind.YDD))
        val w = BinWriter(p.system)
        w.u64(0x8A0, Rsc7.GRAPHICS_BASE + 256)
        val overlap = EmbeddedTextureInspector.scan(p, drawables, true, ModelFileKind.YDD)
        assertNotNull(overlap.modelPatch(0, ModelFileKind.YDD))
        assertNotNull(overlap.payload(1))
        assertNull(overlap.modelPatch(1, ModelFileKind.YDD))
        w.u64(0x8A0, Rsc7.GRAPHICS_BASE + 512)
        w.u64(0x260, Long.MAX_VALUE) // broken additional LOD pointer
        val bad = EmbeddedTextureInspector.scan(p, drawables, true, ModelFileKind.YDD)
        assertNotNull(bad.payload(0))
        assertNull(bad.modelPatch(0, ModelFileKind.YDD))
    }

    @Test fun overlappingIndexBufferInYdrBlocksPatchButNotExport() {
        val p = resource()
        texture(p, 0, 0x300, 128, "prop")
        geometry(p, 0, 512)
        BinWriter(p.system).u64(0x8C0, Rsc7.GRAPHICS_BASE + 140)
        val scan = EmbeddedTextureInspector.scan(p, listOf(0), true, ModelFileKind.YDR)
        assertNotNull(scan.payload(0))
        assertNull(scan.modelPatch(0, ModelFileKind.YDR))
    }

    private fun assertCopy(parts: Rsc7.Parts, patch: EmbeddedModelPatch, at: Int) {
        val originalSystem = parts.system.copyOf()
        val originalGraphics = parts.graphics.copyOf()
        val raw = ByteArray(len) { (it * 11).toByte() }
        val dds = Dds.write(YtdTexture("new", 8, 8, 1, format, 2, raw, ByteArray(0)))
        val imported = patch.readDds(ByteArrayInputStream(dds))
        val output = ByteArrayOutputStream()
        patch.write(imported, output)
        val actual = output.toByteArray()
        patch.verify(imported, ByteArrayInputStream(actual))
        val parsed = Rsc7.parse(actual)
        assertEquals(165, parsed.version)
        assertEquals(parts.systemFlags, parsed.systemFlags)
        assertEquals(parts.graphicsFlags, parsed.graphicsFlags)
        assertArrayEquals(originalSystem, parsed.system)
        assertArrayEquals(originalGraphics.copyOf().also { raw.copyInto(it, at) }, parsed.graphics)
        assertArrayEquals(originalSystem, parts.system)
        assertArrayEquals(originalGraphics, parts.graphics)
    }
}
