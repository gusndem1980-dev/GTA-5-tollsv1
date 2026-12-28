package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class EmbeddedTextureExportTest {
    private fun data(f: TexFormat, w: Int, h: Int, levels: Int, raw: ByteArray): EmbeddedTextureData {
        val backing = ByteArray(raw.size + 21) { 99 }
        raw.copyInto(backing, 11)
        val meta = EmbeddedTextureInfo("test", w, h, 1, levels, f.label, f.code,
            EmbeddedPayloadStatus.IN_RANGE, raw.size.toLong(), 11)
        return EmbeddedTextureData(meta, f, Rsc7.Slice(backing, 11, raw.size))
    }

    @Test fun ddsStreamKeepsOriginalMipChainAndExcludesAdjacentBytes() {
        val raw = ByteArray(TexFormat.DXT5.chainSize(8, 8, 3).toInt()) { (it * 17).toByte() }
        val tex = data(TexFormat.DXT5, 8, 8, 3, raw)
        val out = ByteArrayOutputStream()
        EmbeddedTextureExport.writeDds(tex, out)
        val decoded = Dds.parse(out.toByteArray())
        assertEquals(TexFormat.DXT5, decoded.format)
        assertEquals(8, decoded.width); assertEquals(8, decoded.height)
        assertEquals(3, decoded.levels)
        assertArrayEquals(raw, decoded.data)

        val adapter = YtdTexture("test", 8, 8, 1, TexFormat.DXT5, 3, raw, ByteArray(0))
        assertArrayEquals(Dds.write(adapter), out.toByteArray())
    }

    @Test fun fullPngPreservesUnpremultipliedRgbaAndRowOrder() {
        // A8R8G8B8 stored BGRA, including alpha zero with nonzero RGB.
        val raw = byteArrayOf(11, 22, 33, 0, 44, 55, 66, 127,
            1, 2, 3, -1, 4, 5, 6, 32)
        val tex = data(TexFormat.A8R8G8B8, 2, 2, 1, raw)
        assertPngMatchesDecoder(tex)
        val (_, _, preview) = EmbeddedTextureExport.preview(tex)
        assertArrayEquals(TexCodec.decodeMip0(tex.format, 2, 2, raw), preview)
    }

    @Test fun dxtPngHandlesMultipleBlockRowsAndPartialEdges() {
        val w = 7; val h = 9
        val f = TexFormat.DXT5
        val raw = ByteArray(f.chainSize(w, h, 2).toInt())
        val writer = BinWriter(raw)
        val blocks = ((w + 3) / 4) * ((h + 3) / 4)
        for (block in 0 until blocks) {
            val off = block * 16
            writer.u8(off, 255 - block * 20)
            writer.u8(off + 1, 0)
            writer.u16(off + 8, if (block % 2 == 0) 0xF800 else 0x07E0)
            writer.u16(off + 10, 0)
        }
        assertPngMatchesDecoder(data(f, w, h, 2, raw))
    }

    @Test fun pngMultipleIdatChunksAndPreviewCap() {
        val raw = ByteArray(257 * 257 * 4)
        java.util.Random(17).nextBytes(raw)
        assertPngMatchesDecoder(data(TexFormat.A8R8G8B8, 257, 257, 1, raw))
        val f = TexFormat.DXT1
        val levels = TexFormat.fullMipCount(4096, 4096)
        val tex = data(f, 4096, 4096, levels,
            ByteArray(f.chainSize(4096, 4096, levels).toInt()))
        val (w, h, pixels) = EmbeddedTextureExport.preview(tex)
        assertEquals(1024, w); assertEquals(1024, h)
        assertEquals(1024 * 1024, pixels.size)
    }

    @Test fun unsupportedFormatsAndPngSizeAreGated() {
        val bc7 = data(TexFormat.BC7, 4, 4, 1, ByteArray(16))
        assertFalse(EmbeddedTextureExport.canPreview(bc7))
        assertFalse(EmbeddedTextureExport.canPng(bc7))
        assertTrue(EmbeddedTextureExport.canDds(bc7))
        val oversized = data(TexFormat.DXT1, 8192, 4096, 1, ByteArray(8))
        assertFalse(EmbeddedTextureExport.canPng(oversized))
    }

    private fun assertPngMatchesDecoder(tex: EmbeddedTextureData) {
        val original = tex.bytes.bytes.copyOf()
        val out = ByteArrayOutputStream()
        EmbeddedTextureExport.writePng(tex, out)
        val image = ImageIO.read(ByteArrayInputStream(out.toByteArray()))
        val w = tex.info.width; val h = tex.info.height
        assertEquals(w, image.width); assertEquals(h, image.height)
        assertArrayEquals(TexCodec.decodeMip0(tex.format, w, h, tex.bytes),
            image.getRGB(0, 0, w, h, null, 0, w))
        assertArrayEquals(original, tex.bytes.bytes)
    }
}
