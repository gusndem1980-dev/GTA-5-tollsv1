package com.gusndem.gta5tools.rpfeditor

internal data class ModelGraphicsRange(
    val start: Long,
    val end: Long,
    val pointerSlot: Int? = null
)

/**
 * Conservative write gate for the established YDR/YDD drawable layout. Inspect
 * the whole known dictionary/root and all four declared LOD pointers, not just
 * the renderer's chosen LOD. Invalid/unsupported geometry layout = read-only.
 */
internal object ModelGraphicsGuard {
    private const val MAX_VISITS = 8192

    fun inspect(parts: Rsc7.Parts, kind: ModelFileKind,
                drawableOffsets: List<Int>): List<ModelGraphicsRange>? {
        if (kind == ModelFileKind.YFT || parts.version != kind.resourceVersion) return null
        val sys = parts.system
        val r = BinReader(sys)
        val ranges = mutableListOf<ModelGraphicsRange>()
        val seenLods = mutableSetOf<Int>()
        val seenModels = mutableSetOf<Int>()
        val seenGeometries = mutableSetOf<Int>()
        var visits = 0

        fun valid(off: Int, size: Int) = off >= 0 && size >= 0 && off <= sys.size - size
        fun off(ptr: Long, size: Int): Int? {
            if (ptr < Rsc7.SYSTEM_BASE) return null
            val at = ptr - Rsc7.SYSTEM_BASE
            if (at > Int.MAX_VALUE) return null
            return at.toInt().takeIf { valid(it, size) }
        }

        fun record(ptr: Long, bytes: Long, pointerSlot: Int): Boolean {
            if (bytes <= 0) return false
            if (ptr >= Rsc7.GRAPHICS_BASE) {
                val start = ptr - Rsc7.GRAPHICS_BASE
                if (start >= parts.graphics.size || bytes > parts.graphics.size.toLong() - start) return false
                ranges.add(ModelGraphicsRange(start, start + bytes, pointerSlot))
                return true
            }
            if (ptr < Rsc7.SYSTEM_BASE) return false
            val at = ptr - Rsc7.SYSTEM_BASE
            return at < sys.size && bytes <= sys.size.toLong() - at
        }

        // Check the caller supplied every drawable rather than only one YDD member.
        if (kind == ModelFileKind.YDR) {
            if (drawableOffsets != listOf(0)) return null
        } else {
            if (!valid(0, 0x3A)) return null
            val count = r.u16(0x38)
            if (count !in 1..256 || drawableOffsets.size != count) return null
            val arr = off(r.u64(0x30), count * 8) ?: return null
            for (j in 0 until count)
                if (off(r.u64(arr + j * 8), 0x70) != drawableOffsets[j]) return null
        }

        for (dr in drawableOffsets.distinct()) {
            if (!valid(dr, 0x70)) return null
            for (lodIndex in 0..3) {
                val lp = r.u64(dr + 0x50 + lodIndex * 8)
                if (lp == 0L) continue
                val lod = off(lp, 0x0A) ?: return null
                if (!seenLods.add(lod)) continue
                val mc = r.u16(lod + 8)
                if (mc == 0) continue
                if (mc > 64) return null
                val ma = off(r.u64(lod), mc * 8) ?: return null
                for (mi in 0 until mc) {
                    if (++visits > MAX_VISITS) return null
                    val mp = r.u64(ma + 8 * mi)
                    if (mp == 0L) continue
                    val model = off(mp, 0x12) ?: return null
                    if (!seenModels.add(model)) continue
                    val gc = r.u16(model + 0x10)
                    if (gc == 0) continue
                    if (gc > 512) return null
                    val ga = off(r.u64(model + 8), gc * 8) ?: return null
                    for (gi in 0 until gc) {
                        if (++visits > MAX_VISITS) return null
                        val gp = r.u64(ga + 8 * gi)
                        if (gp == 0L) continue
                        val geom = off(gp, 0x72) ?: return null
                        if (!seenGeometries.add(geom)) continue
                        val ic = r.u32(geom + 0x58)
                        val stride = r.u16(geom + 0x70)
                        val vb = off(r.u64(geom + 0x18), 0x28) ?: return null
                        val vc = r.u16(geom + 0x60).toLong().let { if (it > 0) it else r.u64(vb + 0x18) }
                        if (vc !in 1..65535 || ic !in 1..3_000_000 || stride < 12) return null
                        val ib = off(r.u64(geom + 0x38), 0x18) ?: return null
                        if (!record(r.u64(vb + 0x20), vc * stride, vb + 0x20) ||
                            !record(r.u64(ib + 0x10), ic.toLong() * 2, ib + 0x10)) return null
                    }
                }
            }
        }
        return ranges.toList()
    }
}
