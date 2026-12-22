package com.gusndem.gta5tools

import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.Astc
import com.gusndem.gta5tools.rpfeditor.AstcDecoder
import com.gusndem.gta5tools.rpfeditor.Rsc7
import com.gusndem.gta5tools.rpfeditor.TexCodec
import com.gusndem.gta5tools.rpfeditor.TexFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AstcDecoderTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun canDecodeAstcFormats() {
        assertTrue(TexCodec.canDecode(TexFormat.ASTC_4x4))
        assertTrue(TexCodec.canDecode(TexFormat.ASTC_5x5))
        assertTrue(TexCodec.canDecode(TexFormat.ASTC_6x6))
        assertTrue(TexCodec.canDecode(TexFormat.ASTC_8x8))
        val an55 = TexFormat.fromCode('A'.code or ('N'.code shl 8) or ('5'.code shl 16) or ('5'.code shl 24))!!
        assertTrue(TexCodec.canDecode(an55))
    }

    @Test
    fun roundTripAstc6x6MatchesReferenceDecoder() {
        val w = 90
        val h = 90
        val src = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            argb(255, (x * 255) / w, (y * 255) / h, ((x + y) * 127) / w)
        }
        val encoded = Astc.encodeLevel(TexFormat.ASTC_6x6, w, h, src)
        val ref = Astc.decodeLevel(TexFormat.ASTC_6x6, w, h, encoded)
        val got = TexCodec.decodeMip0(TexFormat.ASTC_6x6, w, h, encoded)
        assertEquals(ref.size, got.size)
        for (i in ref.indices) {
            val dr = abs(((ref[i] ushr 16) and 0xFF) - ((got[i] ushr 16) and 0xFF))
            val dg = abs(((ref[i] ushr 8) and 0xFF) - ((got[i] ushr 8) and 0xFF))
            val db = abs((ref[i] and 0xFF) - (got[i] and 0xFF))
            val da = abs(((ref[i] ushr 24) and 0xFF) - ((got[i] ushr 24) and 0xFF))
            assertTrue("pixel $i mismatch: r=$dr g=$dg b=$db a=$da", dr <= 1 && dg <= 1 && db <= 1 && da <= 1)
        }
        val (tw, th, thumb) = TexCodec.decodeThumbnail(TexFormat.ASTC_6x6, w, h, 1, Rsc7.Slice(encoded), 96)
        assertEquals(90, tw)
        assertEquals(90, th)
        assertEquals(90 * 90, thumb.size)
    }

    @Test
    fun decodeVoidExtentAndMixedBlocks() {
        val w = 12
        val h = 12
        val solid = IntArray(w * h) { argb(200, 10, 120, 230) }
        val encoded = Astc.encodeLevel(TexFormat.ASTC_6x6, w, h, solid)
        val got = AstcDecoder.decodeLevel(6, 6, w, h, encoded, 0)
        for (px in got) {
            assertEquals(200, (px ushr 24) and 0xFF)
            assertEquals(10, (px ushr 16) and 0xFF)
            assertEquals(120, (px ushr 8) and 0xFF)
            assertEquals(230, px and 0xFF)
        }
    }

    @Test
    fun datFilesAreEditablePlainText() {
        assertTrue(AppHelpers.isXmlName("visualsettings.dat"))
        assertTrue(AppHelpers.isPlainTextName("visualsettings.dat"))
        assertTrue(AppHelpers.isProbablyPlainText("sky.light.intensity 1.0\ncloud.speed 0.2\n"))
        assertFalse(AppHelpers.isProbablyPlainText("\u0000\u0001\u0002\u0003\u0004binary"))
    }
}
