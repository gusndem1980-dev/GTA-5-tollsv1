package com.gusndem.gta5tools.radio.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * NG cipher (GTA V RPF7 TOC encryption) — faithful Kotlin port of ng.js.
 *
 * Key materials are NOT bundled in source; users who want WorldWide FM
 * (RADIO_13_JAZZ.rpf) support can import the four binary assets into
 * app-internal storage via Settings:
 *   ng_keys.bin   (27,472 B)
 *   ng_tables.bin (278,528 B)
 *   ng_enc_a.bin  (49,152 B)
 *   ng_lut.bin    (256 B)
 */
object NgCipher {
    const val NG_MAGIC: Int = 0x0FEFFFFF

    const val FILE_KEYS = "ng_keys.bin"
    const val FILE_TABLES = "ng_tables.bin"
    const val FILE_ENC_A = "ng_enc_a.bin"
    const val FILE_LUT = "ng_lut.bin"

    const val SIZE_KEYS = 27472
    const val SIZE_TABLES = 278528
    const val SIZE_ENC_A = 49152
    const val SIZE_LUT = 256

    val EXPECTED_ASSETS = listOf(
        FILE_KEYS to SIZE_KEYS,
        FILE_TABLES to SIZE_TABLES,
        FILE_ENC_A to SIZE_ENC_A,
        FILE_LUT to SIZE_LUT
    )

    private class State(
        val keys: ByteArray,
        val tables: UIntArray,
        val encA: UIntArray,
        val lut: ByteArray
    ) {
        val keyCache = HashMap<Int, UIntArray>()

        fun keyU32(idx: Int): UIntArray = keyCache.getOrPut(idx) {
            val base = idx * 272
            val buf = ByteBuffer.wrap(keys).order(ByteOrder.LITTLE_ENDIAN)
            UIntArray(68) { i -> buf.getInt(base + i * 4).toUInt() }
        }

        fun keyBytes(idx: Int): ByteArray = keys.copyOfRange(idx * 272, idx * 272 + 272)
    }

    @Volatile
    private var state: State? = null

    private fun u32ArrayFromLE(bytes: ByteArray): UIntArray {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return UIntArray(bytes.size / 4) { i -> buf.getInt(i * 4).toUInt() }
    }

    fun init(keys: ByteArray, tables: ByteArray, encA: ByteArray, lut: ByteArray) {
        require(keys.size == SIZE_KEYS) { "ng_keys.bin must be $SIZE_KEYS bytes" }
        require(tables.size == SIZE_TABLES) { "ng_tables.bin must be $SIZE_TABLES bytes" }
        require(encA.size == SIZE_ENC_A) { "ng_enc_a.bin must be $SIZE_ENC_A bytes" }
        require(lut.size == SIZE_LUT) { "ng_lut.bin must be $SIZE_LUT bytes" }
        state = State(keys, u32ArrayFromLE(tables), u32ArrayFromLE(encA), lut)
    }

    fun tryLoadFromDir(dir: File): Boolean {
        return try {
            val k = File(dir, FILE_KEYS)
            val t = File(dir, FILE_TABLES)
            val e = File(dir, FILE_ENC_A)
            val l = File(dir, FILE_LUT)
            if (k.exists() && k.length() == SIZE_KEYS.toLong() &&
                t.exists() && t.length() == SIZE_TABLES.toLong() &&
                e.exists() && e.length() == SIZE_ENC_A.toLong() &&
                l.exists() && l.length() == SIZE_LUT.toLong()
            ) {
                init(k.readBytes(), t.readBytes(), e.readBytes(), l.readBytes())
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun assetStatus(dir: File): Map<String, Boolean> = EXPECTED_ASSETS.associate { (name, size) ->
        val f = File(dir, name)
        name to (f.exists() && f.length() == size.toLong())
    }

    fun ready(): Boolean = state != null

    fun clear() {
        state = null
    }

    fun gta5Hash(text: String): UInt {
        val st = checkNotNull(state) { "NG cipher not initialized" }
        var result = 0u
        for (ch in text) {
            val lutVal = st.lut[ch.code and 0xFF].toUInt() and 0xFFu
            val temp = 1025u * (lutVal + result)
            result = (temp shr 6) xor temp
        }
        val r9 = 9u * result
        return 32769u * ((r9 shr 11) xor r9)
    }

    fun keyIndex(name: String, length: Long): Int {
        val sum = gta5Hash(name).toLong() + length + 61L
        return (sum % 101L).toInt()
    }

    private fun tbl(st: State, round: Int, j: Int, b: Int): UInt =
        st.tables[(round * 16 + j) * 256 + (b and 0xFF)]

    private fun ea(st: State, slot: Int, w: Int, i: Int, b: Int): UInt =
        st.encA[((slot * 4 + w) * 4 + i) * 256 + (b and 0xFF)]

    private fun roundA(st: State, data: ByteArray, ku: UIntArray, subBase: Int, round: Int): ByteArray {
        val out = ByteArray(16)
        val dv = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (w in 0 until 4) {
            val o = w * 4
            val v = tbl(st, round, o, data[o].toInt()) xor
                tbl(st, round, o + 1, data[o + 1].toInt()) xor
                tbl(st, round, o + 2, data[o + 2].toInt()) xor
                tbl(st, round, o + 3, data[o + 3].toInt()) xor
                ku[subBase + w]
            dv.putInt(o, v.toInt())
        }
        return out
    }

    private fun roundB(st: State, data: ByteArray, ku: UIntArray, subBase: Int, round: Int): ByteArray {
        val out = ByteArray(16)
        val dv = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        val v0 = tbl(st, round, 0, data[0].toInt()) xor
            tbl(st, round, 7, data[7].toInt()) xor
            tbl(st, round, 10, data[10].toInt()) xor
            tbl(st, round, 13, data[13].toInt()) xor ku[subBase]
        val v1 = tbl(st, round, 1, data[1].toInt()) xor
            tbl(st, round, 4, data[4].toInt()) xor
            tbl(st, round, 11, data[11].toInt()) xor
            tbl(st, round, 14, data[14].toInt()) xor ku[subBase + 1]
        val v2 = tbl(st, round, 2, data[2].toInt()) xor
            tbl(st, round, 5, data[5].toInt()) xor
            tbl(st, round, 8, data[8].toInt()) xor
            tbl(st, round, 15, data[15].toInt()) xor ku[subBase + 2]
        val v3 = tbl(st, round, 3, data[3].toInt()) xor
            tbl(st, round, 6, data[6].toInt()) xor
            tbl(st, round, 9, data[9].toInt()) xor
            tbl(st, round, 12, data[12].toInt()) xor ku[subBase + 3]
        dv.putInt(0, v0.toInt())
        dv.putInt(4, v1.toInt())
        dv.putInt(8, v2.toInt())
        dv.putInt(12, v3.toInt())
        return out
    }

    private fun decryptBlock(st: State, block: ByteArray, ku: UIntArray): ByteArray {
        var buf = roundA(st, block, ku, 0, 0)
        buf = roundA(st, buf, ku, 4, 1)
        for (k in 2 until 16) {
            buf = roundB(st, buf, ku, 4 * k, k)
        }
        return roundA(st, buf, ku, 64, 16)
    }

    fun decrypt(data: ByteArray, idx: Int): ByteArray {
        val st = checkNotNull(state) { "NG cipher not initialized" }
        val ku = st.keyU32(idx)
        val out = ByteArray(data.size)
        val nb = data.size / 16
        for (b in 0 until nb) {
            val dec = decryptBlock(st, data.copyOfRange(b * 16, b * 16 + 16), ku)
            System.arraycopy(dec, 0, out, b * 16, 16)
        }
        if (nb * 16 < data.size) {
            System.arraycopy(data, nb * 16, out, nb * 16, data.size - nb * 16)
        }
        return out
    }

    private val GROUPS = arrayOf(
        intArrayOf(0, 7, 10, 13),
        intArrayOf(1, 4, 11, 14),
        intArrayOf(2, 5, 8, 15),
        intArrayOf(3, 6, 9, 12)
    )

    private fun roundASlot(round: Int): Int = when (round) {
        0 -> 0
        1 -> 1
        16 -> 2
        else -> error("Invalid RoundA index: $round")
    }

    private fun encRoundA(st: State, blocks: Array<ByteArray>, kb: ByteArray, subIdx: Int, round: Int) {
        val slot = roundASlot(round)
        val so = subIdx * 16
        val x = ByteArray(16)
        for (bi in blocks.indices) {
            val blk = blocks[bi]
            for (i in 0 until 16) x[i] = (blk[i].toInt() xor kb[so + i].toInt()).toByte()
            val out = ByteArray(16)
            val dv = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
            for (w in 0 until 4) {
                val o = w * 4
                val v = ea(st, slot, w, 0, x[o].toInt()) xor
                    ea(st, slot, w, 1, x[o + 1].toInt()) xor
                    ea(st, slot, w, 2, x[o + 2].toInt()) xor
                    ea(st, slot, w, 3, x[o + 3].toInt())
                dv.putInt(o, v.toInt())
            }
            blocks[bi] = out
        }
    }

    private const val HSIZE = 131072
    private const val HMASK = HSIZE - 1

    private class CdTable(
        val keys: UIntArray,
        val vals: IntArray,
        val used: BooleanArray
    ) {
        fun lookup(v: UInt): Int {
            var h = ((v * 2654435761u) shr 15).toInt() and HMASK
            while (used[h]) {
                if (keys[h] == v) return vals[h]
                h = (h + 1) and HMASK
            }
            return -1
        }
    }

    private fun buildCdTable(st: State, round: Int, tc: Int, td: Int): CdTable {
        val keys = UIntArray(HSIZE)
        val vals = IntArray(HSIZE)
        val used = BooleanArray(HSIZE)
        for (c in 0 until 256) {
            val tC = tbl(st, round, tc, c)
            for (d in 0 until 256) {
                val v = tC xor tbl(st, round, td, d)
                var h = ((v * 2654435761u) shr 15).toInt() and HMASK
                var dup = false
                while (used[h]) {
                    if (keys[h] == v) {
                        dup = true
                        break
                    }
                    h = (h + 1) and HMASK
                }
                if (!dup) {
                    used[h] = true
                    keys[h] = v
                    vals[h] = c * 256 + d
                }
            }
        }
        return CdTable(keys, vals, used)
    }

    private fun encRoundBGroup(
        st: State,
        blockCount: Int,
        ys: UIntArray,
        round: Int,
        grp: Int
    ): Array<ByteArray> {
        val idxs = GROUPS[grp]
        val ta = idxs[0]
        val tb = idxs[1]
        val tc = idxs[2]
        val td = idxs[3]
        val cdTab = buildCdTable(st, round, tc, td)
        val solved = arrayOfNulls<ByteArray>(blockCount)
        var remaining = blockCount
        for (a in 0 until 256) {
            if (remaining == 0) break
            val tA = tbl(st, round, ta, a)
            for (b in 0 until 256) {
                if (remaining == 0) break
                val abv = tA xor tbl(st, round, tb, b)
                for (bi in 0 until blockCount) {
                    if (solved[bi] != null) continue
                    val hit = cdTab.lookup(ys[bi] xor abv)
                    if (hit >= 0) {
                        solved[bi] = byteArrayOf(
                            a.toByte(),
                            b.toByte(),
                            (hit / 256).toByte(),
                            (hit % 256).toByte()
                        )
                        remaining--
                    }
                }
            }
        }
        check(remaining == 0) { "NG RoundB invert failed (round $round, group $grp)" }
        return Array(blockCount) { i -> solved[i]!! }
    }

    private fun encRoundB(st: State, blocks: Array<ByteArray>, kb: ByteArray, subIdx: Int, round: Int) {
        val so = subIdx * 16
        val xs = Array(blocks.size) { bi ->
            ByteArray(16) { i -> (blocks[bi][i].toInt() xor kb[so + i].toInt()).toByte() }
        }
        val outs = Array(blocks.size) { ByteArray(16) }
        for (grp in 0 until 4) {
            val pos = GROUPS[grp]
            val ys = UIntArray(blocks.size) { bi ->
                ByteBuffer.wrap(xs[bi]).order(ByteOrder.LITTLE_ENDIAN).getInt(grp * 4).toUInt()
            }
            val solved = encRoundBGroup(st, blocks.size, ys, round, grp)
            for (bi in blocks.indices) {
                outs[bi][pos[0]] = solved[bi][0]
                outs[bi][pos[1]] = solved[bi][1]
                outs[bi][pos[2]] = solved[bi][2]
                outs[bi][pos[3]] = solved[bi][3]
            }
        }
        for (j in blocks.indices) blocks[j] = outs[j]
    }

    fun encrypt(data: ByteArray, idx: Int): ByteArray {
        val st = checkNotNull(state) { "NG cipher not initialized" }
        val kb = st.keyBytes(idx)
        val out = ByteArray(data.size)
        val nb = data.size / 16
        if (nb == 0) {
            System.arraycopy(data, 0, out, 0, data.size)
            return out
        }
        val blocks = Array(nb) { b -> data.copyOfRange(b * 16, b * 16 + 16) }
        encRoundA(st, blocks, kb, 16, 16)
        for (k in 15 downTo 2) encRoundB(st, blocks, kb, k, k)
        encRoundA(st, blocks, kb, 1, 1)
        encRoundA(st, blocks, kb, 0, 0)
        for (j in 0 until nb) System.arraycopy(blocks[j], 0, out, j * 16, 16)
        if (nb * 16 < data.size) {
            System.arraycopy(data, nb * 16, out, nb * 16, data.size - nb * 16)
        }
        return out
    }
}
