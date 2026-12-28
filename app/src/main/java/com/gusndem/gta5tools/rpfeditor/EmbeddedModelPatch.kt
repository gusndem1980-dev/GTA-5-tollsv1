package com.gusndem.gta5tools.rpfeditor

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** Bounded copy-out only. The original system and graphics arrays are never mutated. */
internal class EmbeddedModelPatch(
    private val parts: Rsc7.Parts,
    private val kind: ModelFileKind,
    private val target: EmbeddedTextureData
) {
    companion object {
        fun supports(data: EmbeddedTextureData): Boolean =
            data.info.status == EmbeddedPayloadStatus.IN_RANGE &&
                data.format in setOf(TexFormat.DXT1, TexFormat.DXT3, TexFormat.DXT5) &&
                data.info.formatCode == data.format.code &&
                data.info.depth in 0..1 &&
                data.info.levels in 1..TexFormat.fullMipCount(data.info.width, data.info.height)
    }

    init {
        require(parts.version == kind.resourceVersion && supports(target))
        require(Rsc7.sizeFromFlags(parts.systemFlags) == parts.system.size.toLong() &&
            Rsc7.sizeFromFlags(parts.graphicsFlags) == parts.graphics.size.toLong())
        require(target.bytes.bytes === parts.graphics && target.bytes.offset >= 0 &&
            target.bytes.size > 0 && target.bytes.size <= parts.graphics.size - target.bytes.offset)
        require(target.bytes.size.toLong() ==
            target.format.chainSize(target.info.width, target.info.height, target.info.levels))
    }

    /** Accept only a single ordinary 2D legacy DDS with the exact original layout. */
    fun readDds(input: InputStream): ByteArray {
        val d = DataInputStream(input)
        val header = ByteArray(128)
        d.readFully(header)
        val r = BinReader(header)
        require(r.u32(0) == 0x20534444 && r.u32(4) == 124 && r.u32(76) == 32) {
            "Invalid DDS header."
        }
        val flags = r.u32(8)
        val required = 0x1 or 0x2 or 0x4 or 0x1000
        require(flags and required == required && r.u32(80) == 4 &&
            r.u32(84) == target.info.formatCode) { "DDS format must exactly match the source DXT format." }
        require(r.u32(16) == target.info.width && r.u32(12) == target.info.height) {
            "DDS resolution must exactly match the original."
        }
        val mipCount = if (flags and 0x20000 != 0) r.u32(28) else 1
        require(mipCount == target.info.levels) { "DDS mip count must exactly match the original." }
        require(flags and 0x800000 == 0 && r.u32(24) in 0..1 &&
            r.u32(112) == 0 && r.u32(116) == 0 && r.u32(120) == 0) {
            "Only ordinary 2D DDS is supported (no cube, volume or arrays)."
        }
        val bytes = ByteArray(target.bytes.size)
        d.readFully(bytes)
        require(d.read() == -1) { "DDS contains extra bytes; payload layout does not match." }
        return bytes
    }

    private fun header(): ByteArray = ByteArray(16).also {
        val w = BinWriter(it)
        w.u32(0, Rsc7.MAGIC); w.u32(4, parts.version)
        w.u32(8, parts.systemFlags); w.u32(12, parts.graphicsFlags)
    }

    private fun slices(newBytes: ByteArray): List<Rsc7.Slice> {
        require(newBytes.size == target.bytes.size) { "Texture data length mismatch." }
        val start = target.bytes.offset
        val end = start + target.bytes.size
        return listOf(
            Rsc7.Slice(parts.system),
            Rsc7.Slice(parts.graphics, 0, start),
            Rsc7.Slice(newBytes),
            Rsc7.Slice(parts.graphics, end, parts.graphics.size - end)
        )
    }

    fun write(newBytes: ByteArray, output: OutputStream) {
        val ranges = slices(newBytes)
        output.write(header())
        Rsc7.deflateInto(ranges.map { Rsc7.LayoutSegment(it, it.size) }, output)
    }

    /** Verify original flags, exact system bytes and all graphics bytes outside the selected range.
     *  Streaming comparison avoids a second decompressed resource allocation. */
    fun verify(newBytes: ByteArray, input: InputStream) {
        val ranges = slices(newBytes)
        val d = DataInputStream(input)
        val actualHeader = ByteArray(16)
        d.readFully(actualHeader)
        require(actualHeader.contentEquals(header())) { "Patched RSC7 header mismatch." }
        val inflater = Inflater(true)
        try {
            val decoded = DataInputStream(InflaterInputStream(d, inflater, 64 * 1024))
            val buffer = ByteArray(64 * 1024)
            for (range in ranges) {
                var at = 0
                while (at < range.size) {
                    val n = minOf(buffer.size, range.size - at)
                    decoded.readFully(buffer, 0, n)
                    for (j in 0 until n) require(buffer[j] == range.bytes[range.offset + at + j]) {
                        "Patched RSC7 content verification failed."
                    }
                    at += n
                }
            }
            require(decoded.read() == -1 && inflater.finished()) { "Patched RSC7 decompressed length mismatch." }
        } finally {
            inflater.end()
        }
    }
}
