package com.gusndem.gta5tools.rpfeditor

import kotlin.math.max
import kotlin.math.min

/**
 * Full 2D ASTC LDR decoder (block sizes 4x4..12x12, 1..4 partitions,
 * single & dual plane, all 16 CEM modes including void-extent).
 * HDR CEM modes (2, 3, 7, 11, 14, 15) and HDR void-extent are safely
 * tone-clamped to LDR 8-bit ARGB so preview never fails.
 */
internal object AstcDecoder {

    private data class InfillTable(val indices: Array<IntArray>, val weights: Array<IntArray>)

    private val infillCache = mutableMapOf<Int, InfillTable>()

    private val weightTables: Array<IntArray> = Array(12) { idx ->
        val r = Astc.RANGES[idx]
        IntArray(r.levels) { k ->
            Astc.unquantizeWeight(
                r,
                if (r.trits || r.quints) k ushr r.bits else 0,
                k and ((1 shl r.bits) - 1)
            )
        }
    }

    private val colorTables: Array<IntArray> = Array(Astc.RANGES.size) { idx ->
        val r = Astc.RANGES[idx]
        IntArray(r.levels) { k ->
            if (idx < 4) {
                val mask = (1 shl r.bits) - 1
                val m = k and mask
                val tq = if (r.trits || r.quints) k ushr r.bits else 0
                if (!r.trits && !r.quints) {
                    var out = 0
                    var have = 0
                    while (have < 8) {
                        out = (out shl r.bits) or m
                        have += r.bits
                    }
                    out ushr (have - 8)
                } else if (r.trits) {
                    intArrayOf(0, 127, 255)[tq.coerceIn(0, 2)]
                } else {
                    intArrayOf(0, 64, 127, 191, 255)[tq.coerceIn(0, 4)]
                }
            } else {
                Astc.unquantizeColor(
                    r,
                    if (r.trits || r.quints) k ushr r.bits else 0,
                    k and ((1 shl r.bits) - 1)
                )
            }
        }
    }

    private fun getInfillTable(bw: Int, bh: Int, gw: Int, gh: Int): InfillTable {
        val key = ((bw and 0xF) shl 12) or ((bh and 0xF) shl 8) or ((gw and 0xF) shl 4) or (gh and 0xF)
        synchronized(infillCache) {
            infillCache[key]?.let { return it }
        }
        val ds = if (bw > 1) (1024 + bw / 2) / (bw - 1) else 0
        val dt = if (bh > 1) (1024 + bh / 2) / (bh - 1) else 0
        val indices = Array(bw * bh) { IntArray(4) }
        val weights = Array(bw * bh) { IntArray(4) }
        for (y in 0 until bh) {
            for (x in 0 until bw) {
                val gs = (ds * x * (gw - 1) + 32) ushr 6
                val gt = (dt * y * (gh - 1) + 32) ushr 6
                val js = gs ushr 4
                val fs = gs and 0xF
                val jt = gt ushr 4
                val ft = gt and 0xF
                fun idx(gx: Int, gy: Int): Int =
                    if (gx >= gw || gy >= gh) -1 else gy * gw + gx
                val w11 = (fs * ft + 8) ushr 4
                val i = y * bw + x
                indices[i] = intArrayOf(
                    idx(js, jt), idx(js + 1, jt), idx(js, jt + 1), idx(js + 1, jt + 1)
                )
                weights[i] = intArrayOf(
                    16 - fs - ft + w11, fs - w11, ft - w11, w11
                )
            }
        }
        val table = InfillTable(indices, weights)
        synchronized(infillCache) { infillCache[key] = table }
        return table
    }

    private fun getBit(data: ByteArray, offset: Int, pos: Int): Int {
        if (pos !in 0..127) return 0
        return (data[offset + (pos ushr 3)].toInt() ushr (pos and 7)) and 1
    }

    private fun getBits(data: ByteArray, offset: Int, start: Int, count: Int): Int {
        var v = 0
        for (i in 0 until count) {
            v = v or (getBit(data, offset, start + i) shl i)
        }
        return v
    }

    private fun bitTransferSigned(a: Int, b: Int): Pair<Int, Int> {
        var bb = b ushr 1
        bb = bb or (a and 0x80)
        var aa = (a ushr 1) and 0x3F
        if ((aa and 0x20) != 0) aa -= 0x40
        return aa to bb
    }

    private fun blueContract(r: Int, g: Int, b: Int, a: Int): IntArray =
        intArrayOf(((r + b) shr 1).coerceIn(0, 255), ((g + b) shr 1).coerceIn(0, 255), b.coerceIn(0, 255), a.coerceIn(0, 255))

    private fun clampEndpoint(c: IntArray): IntArray {
        c[0] = c[0].coerceIn(0, 255)
        c[1] = c[1].coerceIn(0, 255)
        c[2] = c[2].coerceIn(0, 255)
        c[3] = c[3].coerceIn(0, 255)
        return c
    }

    private fun halfToByte(h: Int): Int {
        val sign = (h ushr 15) and 1
        if (sign != 0) return 0
        val exp = (h ushr 10) and 0x1F
        val mant = h and 0x3FF
        val f = when {
            exp == 0 -> mant / 1024f * (1f / 16384f)
            exp == 31 -> if (mant == 0) 1f else 0f
            else -> {
                val e = exp - 15
                val scale = if (e >= 0) (1 shl e).toFloat() else 1f / (1 shl (-e)).toFloat()
                (1f + mant / 1024f) * scale
            }
        }
        return (f.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    private fun hash52(inp: Int): Int {
        var p = inp.toLong() and 0xFFFFFFFFL
        p = p xor (p ushr 15)
        p = (p - (p shl 17)) and 0xFFFFFFFFL
        p = (p + (p shl 7)) and 0xFFFFFFFFL
        p = (p + (p shl 4)) and 0xFFFFFFFFL
        p = p xor (p ushr 5)
        p = (p + (p shl 16)) and 0xFFFFFFFFL
        p = p xor (p ushr 7)
        p = p xor (p ushr 3)
        p = p xor (p shl 6)
        p = p xor (p ushr 17)
        return (p and 0xFFFFFFFFL).toInt()
    }

    private fun selectPartition(seedIn: Int, xIn: Int, yIn: Int, partitionCount: Int, smallBlock: Boolean): Int {
        var x = xIn
        var y = yIn
        if (smallBlock) {
            x = x shl 1
            y = y shl 1
        }
        var seed = seedIn + (partitionCount - 1) * 1024
        val rnum = hash52(seed)
        var seed1 = rnum and 0xF
        var seed2 = (rnum ushr 4) and 0xF
        var seed3 = (rnum ushr 8) and 0xF
        var seed4 = (rnum ushr 12) and 0xF
        var seed5 = (rnum ushr 16) and 0xF
        var seed6 = (rnum ushr 20) and 0xF
        var seed7 = (rnum ushr 24) and 0xF
        var seed8 = (rnum ushr 28) and 0xF

        seed1 = seed1 * seed1
        seed2 = seed2 * seed2
        seed3 = seed3 * seed3
        seed4 = seed4 * seed4
        seed5 = seed5 * seed5
        seed6 = seed6 * seed6
        seed7 = seed7 * seed7
        seed8 = seed8 * seed8

        val sh1: Int
        val sh2: Int
        if ((seed and 1) != 0) {
            sh1 = if ((seed and 2) != 0) 4 else 5
            sh2 = if (partitionCount == 3) 6 else 5
        } else {
            sh1 = if (partitionCount == 3) 6 else 5
            sh2 = if ((seed and 2) != 0) 4 else 5
        }
        val sh3 = if ((seed and 0x10) != 0) sh1 else sh2

        seed1 = seed1 ushr sh1
        seed2 = seed2 ushr sh2
        seed3 = seed3 ushr sh1
        seed4 = seed4 ushr sh2
        seed5 = seed5 ushr sh1
        seed6 = seed6 ushr sh2
        seed7 = seed7 ushr sh1
        seed8 = seed8 ushr sh3

        var a = (seed1 * x + seed2 * y + (rnum ushr 14)) and 0x3F
        var b = (seed3 * x + seed4 * y + (rnum ushr 10)) and 0x3F
        var c = if (partitionCount >= 3) (seed5 * x + seed6 * y + (rnum ushr 6)) and 0x3F else 0
        var d = if (partitionCount >= 4) (seed7 * x + seed8 * y + (rnum ushr 2)) and 0x3F else 0

        if (a >= b && a >= c && a >= d) return 0
        if (b >= c && b >= d) return 1
        if (c >= d) return 2
        return 3
    }

    private fun decodeEndpoints(cem: Int, v: IntArray, off: Int): Pair<IntArray, IntArray> {
        return when (cem) {
            // 0: Luminance Direct
            0 -> {
                val l0 = v[off].coerceIn(0, 255)
                val l1 = v[off + 1].coerceIn(0, 255)
                intArrayOf(l0, l0, l0, 255) to intArrayOf(l1, l1, l1, 255)
            }
            // 1: Luminance Base+Offset
            1 -> {
                val v0 = v[off]
                val v1 = v[off + 1]
                val l0 = (v0 ushr 2) or (v1 and 0xC0)
                val l1 = (l0 + (v1 and 0x3F)).coerceIn(0, 255)
                intArrayOf(l0, l0, l0, 255) to intArrayOf(l1, l1, l1, 255)
            }
            // 2, 3: HDR Luminance (clamp to LDR approximation)
            2 -> {
                val y0 = v[off]
                val y1 = v[off + 1]
                val l0 = y0.coerceIn(0, 255)
                val l1 = max(y0, y1).coerceIn(0, 255)
                intArrayOf(l0, l0, l0, 255) to intArrayOf(l1, l1, l1, 255)
            }
            3 -> {
                val y0 = v[off]
                val y1 = v[off + 1]
                val l0 = y0.coerceIn(0, 255)
                val l1 = (y0 + (y1 and 0x3F)).coerceIn(0, 255)
                intArrayOf(l0, l0, l0, 255) to intArrayOf(l1, l1, l1, 255)
            }
            // 4: Luminance+Alpha Direct
            4 -> {
                val l0 = v[off].coerceIn(0, 255)
                val l1 = v[off + 1].coerceIn(0, 255)
                val a0 = v[off + 2].coerceIn(0, 255)
                val a1 = v[off + 3].coerceIn(0, 255)
                intArrayOf(l0, l0, l0, a0) to intArrayOf(l1, l1, l1, a1)
            }
            // 5: Luminance+Alpha Base+Offset
            5 -> {
                val (dl, bl) = bitTransferSigned(v[off + 1], v[off])
                val (da, ba) = bitTransferSigned(v[off + 3], v[off + 2])
                val l0 = bl.coerceIn(0, 255)
                val l1 = (bl + dl).coerceIn(0, 255)
                val a0 = ba.coerceIn(0, 255)
                val a1 = (ba + da).coerceIn(0, 255)
                intArrayOf(l0, l0, l0, a0) to intArrayOf(l1, l1, l1, a1)
            }
            // 6: RGB Base+Scale
            6 -> {
                val r = v[off]
                val g = v[off + 1]
                val b = v[off + 2]
                val s = v[off + 3]
                intArrayOf((r * s) ushr 8, (g * s) ushr 8, (b * s) ushr 8, 255) to
                    intArrayOf(r, g, b, 255)
            }
            // 7: HDR RGB Base+Scale (approximate to LDR)
            7 -> {
                val r = v[off]
                val g = v[off + 1]
                val b = v[off + 2]
                val s = v[off + 3]
                intArrayOf((r * s) ushr 8, (g * s) ushr 8, (b * s) ushr 8, 255) to
                    intArrayOf(r, g, b, 255)
            }
            // 8: RGB Direct
            8 -> {
                val s0 = v[off] + v[off + 2] + v[off + 4]
                val s1 = v[off + 1] + v[off + 3] + v[off + 5]
                if (s1 >= s0) {
                    intArrayOf(v[off], v[off + 2], v[off + 4], 255) to
                        intArrayOf(v[off + 1], v[off + 3], v[off + 5], 255)
                } else {
                    blueContract(v[off + 1], v[off + 3], v[off + 5], 255) to
                        blueContract(v[off], v[off + 2], v[off + 4], 255)
                }
            }
            // 9: RGB Base+Offset
            9 -> {
                val (d0, b0) = bitTransferSigned(v[off + 1], v[off])
                val (d1, b1) = bitTransferSigned(v[off + 3], v[off + 2])
                val (d2, b2) = bitTransferSigned(v[off + 5], v[off + 4])
                if (d0 + d1 + d2 >= 0) {
                    clampEndpoint(intArrayOf(b0, b1, b2, 255)) to
                        clampEndpoint(intArrayOf(b0 + d0, b1 + d1, b2 + d2, 255))
                } else {
                    blueContract(b0 + d0, b1 + d1, b2 + d2, 255) to
                        blueContract(b0, b1, b2, 255)
                }
            }
            // 10: RGB Base+Scale+Two Alphas
            10 -> {
                val r = v[off]
                val g = v[off + 1]
                val b = v[off + 2]
                val s = v[off + 3]
                val a0 = v[off + 4].coerceIn(0, 255)
                val a1 = v[off + 5].coerceIn(0, 255)
                intArrayOf((r * s) ushr 8, (g * s) ushr 8, (b * s) ushr 8, a0) to
                    intArrayOf(r, g, b, a1)
            }
            // 11: HDR RGB Direct (approximate)
            11 -> {
                val s0 = v[off] + v[off + 2] + v[off + 4]
                val s1 = v[off + 1] + v[off + 3] + v[off + 5]
                if (s1 >= s0) {
                    intArrayOf(v[off], v[off + 2], v[off + 4], 255) to
                        intArrayOf(v[off + 1], v[off + 3], v[off + 5], 255)
                } else {
                    blueContract(v[off + 1], v[off + 3], v[off + 5], 255) to
                        blueContract(v[off], v[off + 2], v[off + 4], 255)
                }
            }
            // 12: RGBA Direct
            12 -> {
                val s0 = v[off] + v[off + 2] + v[off + 4]
                val s1 = v[off + 1] + v[off + 3] + v[off + 5]
                if (s1 >= s0) {
                    intArrayOf(v[off], v[off + 2], v[off + 4], v[off + 6]) to
                        intArrayOf(v[off + 1], v[off + 3], v[off + 5], v[off + 7])
                } else {
                    blueContract(v[off + 1], v[off + 3], v[off + 5], v[off + 7]) to
                        blueContract(v[off], v[off + 2], v[off + 4], v[off + 6])
                }
            }
            // 13: RGBA Base+Offset
            13 -> {
                val (d0, b0) = bitTransferSigned(v[off + 1], v[off])
                val (d1, b1) = bitTransferSigned(v[off + 3], v[off + 2])
                val (d2, b2) = bitTransferSigned(v[off + 5], v[off + 4])
                val (d3, b3) = bitTransferSigned(v[off + 7], v[off + 6])
                if (d0 + d1 + d2 >= 0) {
                    clampEndpoint(intArrayOf(b0, b1, b2, b3)) to
                        clampEndpoint(intArrayOf(b0 + d0, b1 + d1, b2 + d2, b3 + d3))
                } else {
                    blueContract(b0 + d0, b1 + d1, b2 + d2, b3 + d3) to
                        blueContract(b0, b1, b2, b3)
                }
            }
            // 14: HDR RGB + LDR Alpha (approximate)
            14 -> {
                intArrayOf(v[off], v[off + 2], v[off + 4], v[off + 6]) to
                    intArrayOf(v[off + 1], v[off + 3], v[off + 5], v[off + 7])
            }
            // 15: HDR RGB + HDR Alpha (approximate)
            else -> {
                intArrayOf(v[off], v[off + 2], v[off + 4], v[off + 6]) to
                    intArrayOf(v[off + 1], v[off + 3], v[off + 5], v[off + 7])
            }
        }
    }

    private fun errorColor(bw: Int, bh: Int): IntArray = IntArray(bw * bh) { 0xFFFF00FF.toInt() }

    /**
     * Decode a single 16-byte ASTC block into [out] (length >= bw * bh).
     */
    fun decodeBlockInto(
        bw: Int,
        bh: Int,
        data: ByteArray,
        offset: Int,
        out: IntArray
    ) {
        if (offset < 0 || offset + 16 > data.size) {
            out.fill(0, 0, min(out.size, bw * bh))
            return
        }
        val mode = getBits(data, offset, 0, 11)
        // Void-extent block
        if ((mode and 0x1FF) == 0x1FC) {
            val isHdr = (mode and 0x200) != 0
            val r = if (isHdr) halfToByte(getBits(data, offset, 64, 16)) else getBits(data, offset, 64, 16) ushr 8
            val g = if (isHdr) halfToByte(getBits(data, offset, 80, 16)) else getBits(data, offset, 80, 16) ushr 8
            val b = if (isHdr) halfToByte(getBits(data, offset, 96, 16)) else getBits(data, offset, 96, 16) ushr 8
            val a = if (isHdr) halfToByte(getBits(data, offset, 112, 16)) else getBits(data, offset, 112, 16) ushr 8
            val px = (a shl 24) or (r shl 16) or (g shl 8) or b
            for (i in 0 until bw * bh) out[i] = px
            return
        }

        val dec = Astc.decodeBlockMode(mode) ?: run {
            out.fill(0xFF000000.toInt(), 0, bw * bh)
            return
        }
        val gw = dec[0]
        val gh = dec[1]
        val dualPlane = dec[2] != 0
        val wrange = dec[3]
        if (gw > bw || gh > bh || gw < 1 || gh < 1) {
            out.fill(0xFF000000.toInt(), 0, bw * bh)
            return
        }

        val partCount = getBits(data, offset, 11, 2) + 1
        if (dualPlane && partCount == 4) {
            out.fill(0xFF000000.toInt(), 0, bw * bh)
            return
        }

        val numWeightsPerPlane = gw * gh
        val totalWeightCount = if (dualPlane) numWeightsPerPlane * 2 else numWeightsPerPlane
        if (totalWeightCount > 64) {
            out.fill(0xFF000000.toInt(), 0, bw * bh)
            return
        }
        val weightRangeObj = Astc.RANGES[wrange]
        val weightBits = Astc.iseBits(weightRangeObj, totalWeightCount)
        if (weightBits !in 24..96) {
            out.fill(0xFF000000.toInt(), 0, bw * bh)
            return
        }

        val ccs: Int
        val colorConfigEnd: Int
        if (dualPlane) {
            ccs = getBits(data, offset, 128 - weightBits - 2, 2)
            colorConfigEnd = 128 - weightBits - 2
        } else {
            ccs = -1
            colorConfigEnd = 128 - weightBits
        }

        val partSeed: Int
        val colorDataStart: Int
        val extraCemBits: Int
        val cems = IntArray(partCount)
        if (partCount == 1) {
            partSeed = 0
            cems[0] = getBits(data, offset, 13, 4)
            colorDataStart = 17
            extraCemBits = 0
        } else {
            partSeed = getBits(data, offset, 13, 10)
            val cemEncoded = getBits(data, offset, 23, 6)
            val selector = cemEncoded and 3
            colorDataStart = 29
            if (selector == 0) {
                val singleCem = cemEncoded ushr 2
                for (p in 0 until partCount) cems[p] = singleCem
                extraCemBits = 0
            } else {
                val base = selector - 1
                extraCemBits = 3 * partCount - 4
                val lowBits = cemEncoded ushr 2 // 4 bits from [28:25]
                val highStart = colorConfigEnd - extraCemBits
                if (highStart < colorDataStart) {
                    out.fill(0xFF000000.toInt(), 0, bw * bh)
                    return
                }
                val highBits = getBits(data, offset, highStart, extraCemBits)
                val cemStream = lowBits or (highBits shl 4)
                for (p in 0 until partCount) {
                    val classBit = (cemStream ushr p) and 1
                    val lowPair = (cemStream ushr (partCount + 2 * p)) and 3
                    cems[p] = ((base + classBit) shl 2) or lowPair
                }
            }
        }

        val colorDataEnd = colorConfigEnd - extraCemBits
        val availColorBits = colorDataEnd - colorDataStart
        if (availColorBits <= 0) {
            out.fill(0xFF000000.toInt(), 0, bw * bh)
            return
        }

        var numColorValues = 0
        for (p in 0 until partCount) {
            numColorValues += ((cems[p] ushr 2) + 1) * 2
        }

        var crange = -1
        for (r in 20 downTo 0) {
            if (Astc.iseBits(Astc.RANGES[r], numColorValues) <= availColorBits) {
                crange = r
                break
            }
        }
        if (crange < 0) {
            out.fill(0xFF000000.toInt(), 0, bw * bh)
            return
        }

        val rawColors = Astc.unpackIse(Astc.RANGES[crange], numColorValues) { pos ->
            getBit(data, offset, colorDataStart + pos)
        }
        val cTable = colorTables[crange]
        val colorVals = IntArray(numColorValues) { idx ->
            val raw = rawColors[idx]
            if (raw in cTable.indices) cTable[raw] else 0
        }

        val e0 = Array(partCount) { IntArray(4) }
        val e1 = Array(partCount) { IntArray(4) }
        var cvOff = 0
        for (p in 0 until partCount) {
            val count = ((cems[p] ushr 2) + 1) * 2
            val pair = decodeEndpoints(cems[p], colorVals, cvOff)
            e0[p] = pair.first
            e1[p] = pair.second
            cvOff += count
        }

        val rawWeights = Astc.unpackIse(weightRangeObj, totalWeightCount) { pos ->
            getBit(data, offset, 127 - pos)
        }
        val wTable = weightTables[wrange]
        val gridP0 = IntArray(numWeightsPerPlane)
        val gridP1 = if (dualPlane) IntArray(numWeightsPerPlane) else null
        if (dualPlane) {
            for (i in 0 until numWeightsPerPlane) {
                val r0 = rawWeights[i * 2]
                val r1 = rawWeights[i * 2 + 1]
                gridP0[i] = if (r0 in wTable.indices) wTable[r0] else 0
                gridP1!![i] = if (r1 in wTable.indices) wTable[r1] else 0
            }
        } else {
            for (i in 0 until numWeightsPerPlane) {
                val r0 = rawWeights[i]
                gridP0[i] = if (r0 in wTable.indices) wTable[r0] else 0
            }
        }

        val infill = getInfillTable(bw, bh, gw, gh)
        val smallBlock = bw * bh < 31
        val texelCount = bw * bh
        for (i in 0 until texelCount) {
            val x = i % bw
            val y = i / bw
            val part = if (partCount == 1) 0 else selectPartition(partSeed, x, y, partCount, smallBlock)
            val idxArr = infill.indices[i]
            val wtArr = infill.weights[i]
            var acc0 = 8
            var acc1 = 8
            for (k in 0 until 4) {
                val gi = idxArr[k]
                if (gi >= 0) {
                    val wk = wtArr[k]
                    acc0 += gridP0[gi] * wk
                    if (gridP1 != null) acc1 += gridP1[gi] * wk
                }
            }
            val w0 = (acc0 ushr 4).coerceIn(0, 64)
            val w1 = if (gridP1 != null) (acc1 ushr 4).coerceIn(0, 64) else w0
            val p0 = e0[part]
            val p1 = e1[part]

            val rW = if (ccs == 0) w1 else w0
            val gW = if (ccs == 1) w1 else w0
            val bW = if (ccs == 2) w1 else w0
            val aW = if (ccs == 3) w1 else w0

            val r = (((p0[0] * 257) * (64 - rW) + (p1[0] * 257) * rW + 32) ushr 6).let { ((it * 255 + 32767) / 65535).coerceIn(0, 255) }
            val g = (((p0[1] * 257) * (64 - gW) + (p1[1] * 257) * gW + 32) ushr 6).let { ((it * 255 + 32767) / 65535).coerceIn(0, 255) }
            val b = (((p0[2] * 257) * (64 - bW) + (p1[2] * 257) * bW + 32) ushr 6).let { ((it * 255 + 32767) / 65535).coerceIn(0, 255) }
            val a = (((p0[3] * 257) * (64 - aW) + (p1[3] * 257) * aW + 32) ushr 6).let { ((it * 255 + 32767) / 65535).coerceIn(0, 255) }
            out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    fun decodeBlock(format: TexFormat, data: ByteArray, offset: Int): IntArray {
        val out = IntArray(format.blockWidth * format.blockHeight)
        decodeBlockInto(format.blockWidth, format.blockHeight, data, offset, out)
        return out
    }

    fun decodeLevel(
        bw: Int,
        bh: Int,
        width: Int,
        height: Int,
        data: ByteArray,
        dataOffset: Int
    ): IntArray {
        val blocksX = (width + bw - 1) / bw
        val blocksY = (height + bh - 1) / bh
        val out = IntArray(width * height)
        val blockBuf = IntArray(bw * bh)
        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val blockOff = dataOffset + (by * blocksX + bx) * 16
                decodeBlockInto(bw, bh, data, blockOff, blockBuf)
                val maxY = min(bh, height - by * bh)
                val maxX = min(bw, width - bx * bw)
                for (y in 0 until maxY) {
                    val dstRow = (by * bh + y) * width + bx * bw
                    val srcRow = y * bw
                    for (x in 0 until maxX) {
                        out[dstRow + x] = blockBuf[srcRow + x]
                    }
                }
            }
        }
        return out
    }
}
