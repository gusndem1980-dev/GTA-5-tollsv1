package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class EmbeddedYftPatchTest {
    private val f = TexFormat.DXT5
    private val parts = Rsc7.Parts(162, 1 shl 26, 1 shl 27,
        ByteArray(1024) { (it * 7).toByte() }, ByteArray(512) { (it * 3).toByte() })
    private val length = f.chainSize(8, 8, 2).toInt()
    private val offset = 64
    private val info = EmbeddedTextureInfo("generated", 8, 8, 1, 2, f.label, f.code,
        EmbeddedPayloadStatus.IN_RANGE, length.toLong(), offset)
    private val patch = EmbeddedModelPatch(parts, ModelFileKind.YFT, EmbeddedTextureData(info, f,
        Rsc7.Slice(parts.graphics, offset, length)))

    private fun dds(raw: ByteArray, format: TexFormat = f, width: Int = 8,
                    height: Int = 8, levels: Int = 2): ByteArray =
        Dds.write(YtdTexture("generated", width, height, 1, format, levels, raw, ByteArray(0)))

    @Test fun replacementPreservesHeaderSystemAndOtherGraphicsBytes() {
        val beforeSys = parts.system.copyOf()
        val beforeGfx = parts.graphics.copyOf()
        val raw = ByteArray(length) { (255 - it).toByte() }
        val imported = patch.readDds(ByteArrayInputStream(dds(raw)))
        assertArrayEquals(raw, imported)
        val output = ByteArrayOutputStream()
        patch.write(imported, output)
        val actual = output.toByteArray()
        patch.verify(imported, ByteArrayInputStream(actual))
        val parsed = Rsc7.parse(actual)
        assertEquals(162, parsed.version)
        assertEquals(parts.systemFlags, parsed.systemFlags)
        assertEquals(parts.graphicsFlags, parsed.graphicsFlags)
        assertArrayEquals(beforeSys, parsed.system)
        val expected = beforeGfx.copyOf().also { raw.copyInto(it, offset) }
        assertArrayEquals(expected, parsed.graphics)
        assertArrayEquals(beforeSys, parts.system)
        assertArrayEquals(beforeGfx, parts.graphics)
        reject { patch.verify(ByteArray(length), ByteArrayInputStream(actual)) }
        reject { patch.verify(imported, ByteArrayInputStream(actual.copyOf().also { it[4] = 1 })) }
    }

    @Test fun rejectsDifferentFormatDimensionsMipsAndNon2DOrWrongLength() {
        val raw = ByteArray(length)
        val good = dds(raw)
        reject { patch.readDds(ByteArrayInputStream(dds(raw, TexFormat.DXT3))) }
        reject { patch.readDds(ByteArrayInputStream(dds(raw, width = 4))) }
        reject { patch.readDds(ByteArrayInputStream(dds(raw, levels = 1))) }
        reject { patch.readDds(ByteArrayInputStream(good.copyOf(good.size - 1))) }
        reject { patch.readDds(ByteArrayInputStream(good + byteArrayOf(0))) }
        val cube = good.copyOf().also { BinWriter(it).u32(112, 0xFE00) }
        reject { patch.readDds(ByteArrayInputStream(cube)) }
        reject { patch.write(ByteArray(length - 1), ByteArrayOutputStream()) }
    }

    private fun reject(block: () -> Unit) {
        try { block(); fail("Expected invalid input to fail") }
        catch (_: Exception) { }
    }
}
