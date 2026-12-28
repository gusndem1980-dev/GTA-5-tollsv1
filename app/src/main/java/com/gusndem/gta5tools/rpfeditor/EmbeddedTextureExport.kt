package com.gusndem.gta5tools.rpfeditor

import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Read-only, independent of rendering. PNG writes original mip0, DDS retains the mip chain. */
internal object EmbeddedTextureExport {
    const val MAX_PREVIEW_DIMENSION = 1024
    const val MAX_PNG_PIXELS = 4096L * 4096

    fun canPreview(tex: EmbeddedTextureData): Boolean = TexCodec.canDecode(tex.format)

    fun canPng(tex: EmbeddedTextureData): Boolean =
        canPreview(tex) && tex.info.width.toLong() * tex.info.height <= MAX_PNG_PIXELS

    fun canDds(tex: EmbeddedTextureData): Boolean = tex.format.isBlock || tex.format in setOf(
        TexFormat.A8R8G8B8, TexFormat.X8R8G8B8, TexFormat.A8B8G8R8,
        TexFormat.A1R5G5B5, TexFormat.R5G6B5, TexFormat.A8, TexFormat.L8
    )

    fun preview(tex: EmbeddedTextureData): Triple<Int, Int, IntArray> {
        require(canPreview(tex)) { "Texture format does not support preview." }
        val t = tex.info
        return TexCodec.decodeThumbnail(tex.format, t.width, t.height, t.levels,
            tex.bytes, MAX_PREVIEW_DIMENSION)
    }

    fun writeDds(tex: EmbeddedTextureData, output: OutputStream) {
        require(canDds(tex)) { "Texture format does not support DDS export." }
        val t = tex.info
        require(t.levels in 1..TexFormat.fullMipCount(t.width, t.height) &&
            tex.bytes.size.toLong() == tex.format.chainSize(t.width, t.height, t.levels))
        val adapter = YtdTexture(t.name, t.width, t.height, 1, tex.format, t.levels,
            ByteArray(0), ByteArray(0), formatCode = t.formatCode,
            backing = tex.bytes.bytes, backingOffset = tex.bytes.offset, backingSize = tex.bytes.size)
        Dds.writeTo(adapter, output)
    }

    /**
     * PNG scanlines written in small compressed IDAT chunks. Decode a single block-row
     * (or one uncompressed row) at a time so a 4096² texture never needs a full ARGB array
     * or Android Bitmap. Straight RGBA preserves alpha and hidden RGB.
     */
    fun writePng(tex: EmbeddedTextureData, output: OutputStream) {
        require(canPng(tex)) { "PNG requires a supported format and at most 16,777,216 pixels." }
        val t = tex.info
        val w = t.width
        val h = t.height
        require(w in 1..8192 && h in 1..8192)
        val f = tex.format
        val mipBytes = f.levelSize(w, h)
        val data = tex.bytes
        require(mipBytes in 1..data.size.toLong())
        val out = DataOutputStream(output)
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = java.io.ByteArrayOutputStream(13)
        DataOutputStream(ihdr).apply {
            writeInt(w); writeInt(h); writeByte(8); writeByte(6)
            writeByte(0); writeByte(0); writeByte(0)
        }
        chunk(out, "IHDR", ihdr.toByteArray(), 13)
        val idat = IdatOutput(out)
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        try {
            val zip = DeflaterOutputStream(idat, deflater, 32 * 1024)
            val stripeHeight = if (f.isBlock) f.blockHeight else 1
            val row = ByteArray(1 + w * 4) // filter 0, RGBA
            var offset = 0L
            var y = 0
            while (y < h) {
                val rows = minOf(stripeHeight, h - y)
                val stripeBytes = f.levelSize(w, rows)
                require(stripeBytes > 0 && offset + stripeBytes <= mipBytes)
                val pixels = TexCodec.decodeMip0(f, w, rows, data.bytes, data.offset + offset.toInt())
                for (ry in 0 until rows) {
                    for (x in 0 until w) {
                        val c = pixels[ry * w + x]
                        val at = 1 + x * 4
                        row[at] = (c ushr 16).toByte()
                        row[at + 1] = (c ushr 8).toByte()
                        row[at + 2] = c.toByte()
                        row[at + 3] = (c ushr 24).toByte()
                    }
                    zip.write(row)
                }
                offset += stripeBytes
                y += rows
            }
            require(offset == mipBytes)
            zip.finish()
            idat.finish()
        } finally {
            deflater.end()
        }
        chunk(out, "IEND", ByteArray(0), 0)
        out.flush()
    }

    private fun chunk(out: DataOutputStream, name: String, bytes: ByteArray, count: Int) {
        val type = name.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        crc.update(type)
        crc.update(bytes, 0, count)
        out.writeInt(count)
        out.write(type)
        out.write(bytes, 0, count)
        out.writeInt(crc.value.toInt())
    }

    private class IdatOutput(private val out: DataOutputStream) : OutputStream() {
        private val buffer = ByteArray(64 * 1024)
        private var used = 0

        override fun write(b: Int) {
            buffer[used++] = b.toByte()
            if (used == buffer.size) finish()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var start = off
            var remaining = len
            while (remaining > 0) {
                val count = minOf(remaining, buffer.size - used)
                b.copyInto(buffer, used, start, start + count)
                used += count; start += count; remaining -= count
                if (used == buffer.size) finish()
            }
        }

        fun finish() {
            if (used != 0) {
                chunk(out, "IDAT", buffer, used)
                used = 0
            }
        }
    }
}
