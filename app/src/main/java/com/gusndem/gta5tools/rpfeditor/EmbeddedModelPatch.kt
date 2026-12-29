package com.gusndem.gta5tools.rpfeditor

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

internal data class EmbeddedDdsPayload(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val levels: Int
)

/**
 * Verified embedded texture replacement. Resolution changes never relocate
 * graphics resources: they are allowed only when the selected payload is the
 * final referenced graphics allocation and the remaining segment is proven
 * zero padding.
 */
internal class EmbeddedModelPatch(
    private val parts: Rsc7.Parts,
    private val kind: ModelFileKind,
    private val target: EmbeddedTextureData,
    private val resizeCapacity: Int? = null
) {
    companion object {
        fun supports(data: EmbeddedTextureData): Boolean =
            data.info.status == EmbeddedPayloadStatus.IN_RANGE &&
                data.format in setOf(TexFormat.DXT1, TexFormat.DXT3, TexFormat.DXT5) &&
                data.info.formatCode == data.format.code &&
                data.info.depth in 0..1 &&
                data.info.levels in 1..TexFormat.fullMipCount(data.info.width, data.info.height)
    }

    val supportsResize: Boolean get() = resizeCapacity != null

    init {
        require(parts.version == kind.resourceVersion && supports(target))
        require(Rsc7.sizeFromFlags(parts.systemFlags) == parts.system.size.toLong() &&
            Rsc7.sizeFromFlags(parts.graphicsFlags) == parts.graphics.size.toLong())
        require(target.bytes.bytes === parts.graphics && target.bytes.offset >= 0 &&
            target.bytes.size > 0 && target.bytes.size <= parts.graphics.size - target.bytes.offset)
        require(target.bytes.size.toLong() ==
            target.format.chainSize(target.info.width, target.info.height, target.info.levels))
        if (resizeCapacity != null) {
            require(resizeCapacity >= target.bytes.size &&
                resizeCapacity <= parts.graphics.size - target.bytes.offset)
            val systemOffset = target.info.systemOffset
                ?: error("Texture metadata location is unavailable.")
            require(systemOffset >= 0 && systemOffset <= parts.system.size - 0x78)
            require(target.info.stride == target.format.stride(target.info.width)) {
                "Original texture stride is not recognized; resize disabled."
            }
        }
    }

    /** Legacy exact-layout reader retained for existing callers and tests. */
    fun readDds(input: InputStream): ByteArray =
        readDdsInternal(input, allowResize = false).bytes

    /** Read an exact-layout DDS or a safely bounded resolution/mipmap replacement. */
    fun readDdsForReplacement(input: InputStream): EmbeddedDdsPayload =
        readDdsInternal(input, allowResize = true)

    private fun readDdsInternal(input: InputStream, allowResize: Boolean): EmbeddedDdsPayload {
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
            r.u32(84) == target.info.formatCode) {
            "DDS format must exactly match the source DXT format."
        }
        val width = r.u32(16)
        val height = r.u32(12)
        require(width in 1..8192 && height in 1..8192) {
            "DDS resolution is outside the supported range."
        }
        val levels = if (flags and 0x20000 != 0) r.u32(28) else 1
        require(levels in 1..TexFormat.fullMipCount(width, height)) { "Invalid DDS mip count." }
        require(flags and 0x800000 == 0 && r.u32(24) in 0..1 &&
            r.u32(112) == 0 && r.u32(116) == 0 && r.u32(120) == 0) {
            "Only ordinary 2D DDS is supported (no cube, volume or arrays)."
        }

        val changedLayout = width != target.info.width ||
            height != target.info.height || levels != target.info.levels
        require(!changedLayout || (allowResize && resizeCapacity != null)) {
            "DDS resolution and mip count must match the original for this resource layout."
        }
        val payloadSize = target.format.chainSize(width, height, levels)
        val limit = if (changedLayout) resizeCapacity!!.toLong() else target.bytes.size.toLong()
        require(payloadSize in 1..limit && payloadSize <= Int.MAX_VALUE) {
            "DDS payload exceeds the validated graphics capacity."
        }
        val bytes = ByteArray(payloadSize.toInt())
        d.readFully(bytes)
        require(d.read() == -1) { "DDS contains extra bytes; payload layout does not match." }
        return EmbeddedDdsPayload(bytes, width, height, levels)
    }

    private fun header(): ByteArray = ByteArray(16).also {
        val w = BinWriter(it)
        w.u32(0, Rsc7.MAGIC)
        w.u32(4, parts.version)
        w.u32(8, parts.systemFlags)
        w.u32(12, parts.graphicsFlags)
    }

    private fun expectedSegments(payload: EmbeddedDdsPayload): List<Rsc7.LayoutSegment> {
        require(payload.width in 1..8192 && payload.height in 1..8192)
        require(payload.levels in 1..TexFormat.fullMipCount(payload.width, payload.height))
        require(target.format.chainSize(payload.width, payload.height, payload.levels) ==
            payload.bytes.size.toLong()) { "DDS payload length does not match its metadata." }

        val changedLayout = payload.width != target.info.width ||
            payload.height != target.info.height || payload.levels != target.info.levels
        val start = target.bytes.offset
        val system = if (changedLayout) {
            val capacity = resizeCapacity ?: error(
                "Resolution changes are not safe for this resource layout."
            )
            require(payload.bytes.size <= capacity) {
                "DDS payload exceeds the validated graphics capacity."
            }
            val systemOffset = target.info.systemOffset
                ?: error("Texture metadata location is unavailable.")
            require(systemOffset >= 0 && systemOffset <= parts.system.size - 0x78)
            val stride = target.format.stride(payload.width)
            require(stride in 1..0xFFFF) { "DDS stride is outside the resource field range." }
            parts.system.copyOf().also {
                val w = BinWriter(it)
                w.u16(systemOffset + 0x50, payload.width)
                w.u16(systemOffset + 0x52, payload.height)
                w.u16(systemOffset + 0x56, stride)
                w.u8(systemOffset + 0x5D, payload.levels)
            }
        } else {
            require(payload.bytes.size == target.bytes.size) { "Texture data length mismatch." }
            parts.system
        }

        val graphicsSegments = if (changedLayout) {
            val remaining = parts.graphics.size - start - payload.bytes.size
            require(remaining >= 0) { "DDS payload exceeds the graphics segment." }
            buildList {
                if (start > 0) add(Rsc7.LayoutSegment(Rsc7.Slice(parts.graphics, 0, start), start))
                add(Rsc7.LayoutSegment(Rsc7.Slice(payload.bytes), payload.bytes.size))
                if (remaining > 0) add(Rsc7.LayoutSegment(null, remaining))
            }
        } else {
            val end = start + target.bytes.size
            buildList {
                add(Rsc7.LayoutSegment(Rsc7.Slice(parts.graphics, 0, start), start))
                add(Rsc7.LayoutSegment(Rsc7.Slice(payload.bytes), payload.bytes.size))
                if (end < parts.graphics.size) {
                    add(Rsc7.LayoutSegment(
                        Rsc7.Slice(parts.graphics, end, parts.graphics.size - end),
                        parts.graphics.size - end
                    ))
                }
            }
        }
        return listOf(Rsc7.LayoutSegment(Rsc7.Slice(system), system.size)) + graphicsSegments
    }

    fun write(newBytes: ByteArray, output: OutputStream) =
        write(EmbeddedDdsPayload(newBytes, target.info.width, target.info.height, target.info.levels), output)

    fun write(payload: EmbeddedDdsPayload, output: OutputStream) {
        val segments = expectedSegments(payload)
        output.write(header())
        Rsc7.deflateInto(segments, output)
    }

    /** Legacy exact-layout verifier retained for existing callers and tests. */
    fun verify(newBytes: ByteArray, input: InputStream) =
        verify(EmbeddedDdsPayload(newBytes, target.info.width, target.info.height, target.info.levels), input)

    /** Verify metadata, the full system segment and every graphics byte, including zero padding. */
    fun verify(payload: EmbeddedDdsPayload, input: InputStream) {
        val segments = expectedSegments(payload)
        val d = DataInputStream(input)
        val actualHeader = ByteArray(16)
        d.readFully(actualHeader)
        require(actualHeader.contentEquals(header())) { "Patched RSC7 header mismatch." }
        val inflater = Inflater(true)
        try {
            val decoded = DataInputStream(InflaterInputStream(d, inflater, 64 * 1024))
            val buffer = ByteArray(64 * 1024)
            for (segment in segments) {
                var at = 0
                while (at < segment.size) {
                    val n = minOf(buffer.size, segment.size - at)
                    decoded.readFully(buffer, 0, n)
                    val slice = segment.slice
                    if (slice == null) {
                        for (j in 0 until n) require(buffer[j] == 0.toByte()) {
                            "Patched RSC7 padding verification failed."
                        }
                    } else {
                        for (j in 0 until n) require(
                            buffer[j] == slice.bytes[slice.offset + at + j]
                        ) { "Patched RSC7 content verification failed." }
                    }
                    at += n
                }
            }
            require(decoded.read() == -1 && inflater.finished()) {
                "Patched RSC7 decompressed length mismatch."
            }
        } finally {
            inflater.end()
        }
    }
}
