package com.gusndem.gta5tools.rpfeditor

/** Read-only metadata. A valid byte range is not a guarantee of correct decoding or safe writing. */
internal data class EmbeddedTextureInfo(
    val name: String, val width: Int, val height: Int, val depth: Int,
    val levels: Int, val formatLabel: String, val formatCode: Int,
    val status: EmbeddedPayloadStatus, val payloadBytes: Long?
)

internal enum class EmbeddedPayloadStatus { IN_RANGE, UNKNOWN_FORMAT, INVALID_PAYLOAD }

internal data class EmbeddedTextureScan(
    val textures: List<EmbeddedTextureInfo> = emptyList(),
    val incomplete: Boolean = false
)

/** Inspect only texture dictionary entries, never shader-name placeholders or external YTDs.
 *  Reuses the already-inflated system/graphics segments; retains metadata only. */
internal object EmbeddedTextureInspector {
    private const val MAX_DICTIONARY_ENTRIES = 512
    private const val MAX_VISITED_ENTRIES = 2048
    private const val MAX_NAME_BYTES = 512

    fun scan(parts: Rsc7.Parts, drawableOffsets: List<Int>): EmbeddedTextureScan {
        val sys = parts.system
        val r = BinReader(sys)
        val found = mutableListOf<EmbeddedTextureInfo>()
        val dictionaries = mutableSetOf<Int>()
        val textures = mutableSetOf<Int>()
        var incomplete = false
        var visited = 0

        fun inSystem(off: Int, length: Int): Boolean =
            off >= 0 && length >= 0 && off <= sys.size - length

        fun offset(ptr: Long, length: Int): Int? {
            if (ptr < Rsc7.SYSTEM_BASE) return null
            val off = ptr - Rsc7.SYSTEM_BASE
            if (off > Int.MAX_VALUE) return null
            return off.toInt().takeIf { inSystem(it, length) }
        }

        fun name(ptr: Long): String? {
            val off = offset(ptr, 1) ?: return null
            val limit = off + minOf(MAX_NAME_BYTES + 1, sys.size - off)
            var end = off
            while (end < limit && sys[end] != 0.toByte()) end++
            if (end == limit || end == off) return null
            return String(sys, off, end - off, Charsets.UTF_8)
                .takeIf { it.isNotBlank() && it.none { ch -> ch.isISOControl() || ch == '\uFFFD' } }
        }

        for (dr in drawableOffsets) {
            if (!inSystem(dr, 0x18)) { incomplete = true; continue }
            val sgPtr = r.u64(dr + 0x10)
            if (sgPtr == 0L) continue
            val sg = offset(sgPtr, 0x10)
            if (sg == null) { incomplete = true; continue }
            val dictPtr = r.u64(sg + 0x08)
            if (dictPtr == 0L) continue
            val dict = offset(dictPtr, 0x3A)
            if (dict == null) { incomplete = true; continue }
            if (!dictionaries.add(dict)) continue
            val count = r.u16(dict + 0x38)
            if (count == 0) continue
            if (count > MAX_DICTIONARY_ENTRIES) { incomplete = true; continue }
            val arr = offset(r.u64(dict + 0x30), count * 8)
            if (arr == null) { incomplete = true; continue }
            for (i in 0 until count) {
                if (++visited > MAX_VISITED_ENTRIES) return EmbeddedTextureScan(found.toList(), true)
                val tp = r.u64(arr + i * 8)
                val t = offset(tp, 0x78)
                if (t == null) { incomplete = true; continue }
                if (!textures.add(t)) continue
                val label = name(r.u64(t + 0x28))
                if (label == null) { incomplete = true; continue }
                val w = r.u16(t + 0x50)
                val h = r.u16(t + 0x52)
                val depth = r.u16(t + 0x54)
                val code = r.u32(t + 0x58)
                val levels = r.u8(t + 0x5D)
                val format = TexFormat.fromCode(code)
                val dataPtr = r.u64(t + 0x70)
                val gfxOff = if (dataPtr >= Rsc7.GRAPHICS_BASE) dataPtr - Rsc7.GRAPHICS_BASE else -1L
                // Limit to the established 2D layout; do not guess an unknown
                // format, depth, mip count, or graphics range.
                val expected = if (format != null && w in 1..8192 && h in 1..8192 &&
                    depth in 0..1 && levels in 1..16)
                    format.chainSize(w, h, levels) else null
                val hasLocation = gfxOff in 0 until parts.graphics.size.toLong()
                val status = when {
                    !hasLocation || w !in 1..8192 || h !in 1..8192 ||
                        depth !in 0..1 || levels !in 1..16 -> EmbeddedPayloadStatus.INVALID_PAYLOAD
                    format == null -> EmbeddedPayloadStatus.UNKNOWN_FORMAT
                    expected == null || expected <= 0 ||
                        expected > parts.graphics.size.toLong() - gfxOff -> EmbeddedPayloadStatus.INVALID_PAYLOAD
                    else -> EmbeddedPayloadStatus.IN_RANGE
                }
                found.add(EmbeddedTextureInfo(label, w, h, depth, levels,
                    format?.label ?: "0x" + Integer.toHexString(code).uppercase(java.util.Locale.ROOT),
                    code, status, expected.takeIf { status == EmbeddedPayloadStatus.IN_RANGE }))
            }
        }
        return EmbeddedTextureScan(found.toList(), incomplete)
    }
}
