package com.gusndem.gta5tools.rpfeditor

/** Read-only metadata. A valid byte range is not a guarantee of correct decoding or safe writing. */
internal data class EmbeddedTextureInfo(
    val name: String, val width: Int, val height: Int, val depth: Int,
    val levels: Int, val formatLabel: String, val formatCode: Int,
    val status: EmbeddedPayloadStatus, val payloadBytes: Long?,
    val graphicsOffset: Int? = null
)

internal enum class EmbeddedPayloadStatus { IN_RANGE, UNKNOWN_FORMAT, INVALID_PAYLOAD }

internal data class EmbeddedTextureScan(
    val textures: List<EmbeddedTextureInfo> = emptyList(),
    val incomplete: Boolean = false,
    private val graphicsBacking: ByteArray? = null,
    private val patchSource: EmbeddedPatchSource? = null
) {
    /** Only the exact checked range of the chosen embedded object; never an external YTD. */
    fun payload(index: Int): EmbeddedTextureData? {
        val backing = graphicsBacking ?: return null
        val info = textures.getOrNull(index) ?: return null
        if (info.status != EmbeddedPayloadStatus.IN_RANGE) return null
        val offset = info.graphicsOffset ?: return null
        val length = info.payloadBytes ?: return null
        val format = TexFormat.fromCode(info.formatCode) ?: return null
        if (offset < 0 || length <= 0 || length > backing.size.toLong() - offset ||
            info.levels !in 1..TexFormat.fullMipCount(info.width, info.height)) return null
        if (length != format.chainSize(info.width, info.height, info.levels)) return null
        return EmbeddedTextureData(info, format, Rsc7.Slice(backing, offset, length.toInt()))
    }

    /** Same-layout copy-out of one unambiguous DXT payload. */
    fun modelPatch(index: Int, expectedKind: ModelFileKind): EmbeddedModelPatch? {
        val source = patchSource ?: return null
        if (incomplete || source.kind != expectedKind) return null
        val chosen = payload(index) ?: return null
        if (!EmbeddedModelPatch.supports(chosen)) return null
        val start = chosen.bytes.offset.toLong()
        val end = start + chosen.bytes.size
        for (otherIndex in textures.indices) {
            if (otherIndex == index) continue
            val other = payload(otherIndex) ?: return null
            val otherStart = other.bytes.offset.toLong()
            val otherEnd = otherStart + other.bytes.size
            if (start < otherEnd && otherStart < end) return null
        }
        if (source.protectedGraphics.any { start < it.end && it.start < end }) return null
        return EmbeddedModelPatch(source.parts, source.kind, chosen)
    }

    // Preserve the existing YFT test/API contract.
    fun yftPatch(index: Int): EmbeddedModelPatch? = modelPatch(index, ModelFileKind.YFT)
}

internal data class EmbeddedPatchSource(
    val parts: Rsc7.Parts, val kind: ModelFileKind, val protectedGraphics: List<ModelGraphicsRange>
)

internal data class EmbeddedTextureData(
    val info: EmbeddedTextureInfo, val format: TexFormat, val bytes: Rsc7.Slice
)

/** Inspect only texture dictionary entries, never shader-name placeholders or external YTDs.
 *  Reuses the already-inflated segments; optional bounded graphics backing for the viewer. */
internal object EmbeddedTextureInspector {
    private const val MAX_DICTIONARY_ENTRIES = 512
    private const val MAX_VISITED_ENTRIES = 2048
    private const val MAX_NAME_BYTES = 512

    const val MAX_RETAINED_GRAPHICS = 64 * 1024 * 1024
    private const val MAX_PATCH_SYSTEM = 16 * 1024 * 1024

    fun scan(parts: Rsc7.Parts, drawableOffsets: List<Int>,
             retainPayloads: Boolean = false, modelKind: ModelFileKind? = null): EmbeddedTextureScan {
        val sys = parts.system
        val r = BinReader(sys)
        val found = mutableListOf<EmbeddedTextureInfo>()
        val dictionaries = mutableSetOf<Int>()
        val textures = mutableSetOf<Int>()
        var incomplete = false
        var visited = 0
        fun finish(partial: Boolean): EmbeddedTextureScan {
            val backing = parts.graphics.takeIf { retainPayloads &&
                it.size <= MAX_RETAINED_GRAPHICS && found.any { info -> info.status == EmbeddedPayloadStatus.IN_RANGE } }
            // RSC7 v165 alone cannot distinguish a drawable from a drawable dictionary.
            val kind = modelKind ?: ModelFileKind.YFT.takeIf { parts.version == it.resourceVersion }
            val canRetain = backing != null && !partial && kind != null &&
                parts.version == kind.resourceVersion && parts.system.size <= MAX_PATCH_SYSTEM &&
                Rsc7.sizeFromFlags(parts.systemFlags) == parts.system.size.toLong() &&
                Rsc7.sizeFromFlags(parts.graphicsFlags) == parts.graphics.size.toLong() &&
                found.any { info -> info.status == EmbeddedPayloadStatus.IN_RANGE &&
                    info.formatCode in setOf(TexFormat.DXT1.code, TexFormat.DXT3.code, TexFormat.DXT5.code) }
            val protected = if (canRetain && kind != null) {
                if (kind == ModelFileKind.YFT) emptyList()
                else ModelGraphicsGuard.inspect(parts, kind, drawableOffsets)
            } else null
            val source = if (protected != null && kind != null)
                EmbeddedPatchSource(parts, kind, protected) else null
            return EmbeddedTextureScan(found.toList(), partial, backing, source)
        }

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
                if (++visited > MAX_VISITED_ENTRIES) return finish(true)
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
                    code, status, expected.takeIf { status == EmbeddedPayloadStatus.IN_RANGE },
                    gfxOff.toInt().takeIf { status == EmbeddedPayloadStatus.IN_RANGE }))
            }
        }
        return finish(incomplete)
    }
}
