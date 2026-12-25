package com.gusndem.gta5tools.radio.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * RPF7 (OPEN) archive parser and rebuild planner.
 * Faithful Kotlin port of rpf.js.
 *
 * Storage rule for replaced entries:
 * payload stored RAW, TOC size field = 0 ALWAYS, real length in uncompressedSize (unc).
 * Entry data aligned to 512-byte boundaries in entry order.
 */
object RpfEngine {
    const val OPEN_MAGIC: Int = 0x4E45504F
    const val RPF7_MAGIC_BYTES_0: Byte = 0x37 // '7'
    const val RPF7_MAGIC_BYTES_1: Byte = 0x46 // 'F'
    const val RPF7_MAGIC_BYTES_2: Byte = 0x50 // 'P'
    const val RPF7_MAGIC_BYTES_3: Byte = 0x52 // 'R'

    enum class EntryKind { DIR, BIN, RES }

    data class RpfEntry(
        val index: Int,
        val kind: EntryKind,
        val name: String,
        val size: Long = 0,
        val offset: Long = 0,
        val unc: Long = 0,
        val start: Int = 0,
        val count: Int = 0,
        val metadata: Long = 0
    ) {
        val storedLength: Long
            get() = if (size != 0L) size else unc
    }

    data class RpfArchive(
        val count: Int,
        val namesLen: Int,
        val entries: List<RpfEntry>
    )

    data class RebuildPlan(
        val toc: ByteArray,
        val offsets: Map<Int, Long>,
        val totalSize: Long,
        val namesBlobLen: Int
    )

    fun isRpf7Magic(head: ByteArray): Boolean {
        return head.size >= 4 &&
            head[0] == RPF7_MAGIC_BYTES_0 &&
            head[1] == RPF7_MAGIC_BYTES_1 &&
            head[2] == RPF7_MAGIC_BYTES_2 &&
            head[3] == RPF7_MAGIC_BYTES_3
    }

    fun align512(n: Long): Long = ((n + 511L) / 512L) * 512L

    fun parseRpf(tocBytes: ByteArray): RpfArchive {
        require(isRpf7Magic(tocBytes) && tocBytes.size >= 16) { "Not an RPF7 archive" }
        val dv = ByteBuffer.wrap(tocBytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = dv.getInt(4)
        val namesLen = dv.getInt(8)
        val enc = dv.getInt(12)
        require(enc == OPEN_MAGIC) { "RPF is not OPEN format" }
        require(count in 1..500_000 && namesLen in 1..64 * 1024 * 1024) { "Invalid RPF TOC dimensions" }
        val namesOff = 16 + count * 16
        require(tocBytes.size.toLong() >= namesOff.toLong() + namesLen) { "Truncated RPF TOC" }

        fun readName(relOff: Int): String {
            require(relOff in 0 until namesLen) { "Invalid RPF name offset" }
            val sb = StringBuilder()
            var p = namesOff + relOff
            val limit = namesOff + namesLen
            while (p < limit && tocBytes[p].toInt() != 0) {
                sb.append((tocBytes[p].toInt() and 0xFF).toChar())
                p++
            }
            require(p < limit) { "Unterminated RPF name" }
            return sb.toString()
        }

        val entries = ArrayList<RpfEntry>(count)
        for (i in 0 until count) {
            val p = 16 + i * 16
            if (dv.getInt(p + 4) == 0x7FFFFF00) {
                entries.add(
                    RpfEntry(
                        index = i,
                        kind = EntryKind.DIR,
                        name = readName(dv.getInt(p)),
                        start = dv.getInt(p + 8),
                        count = dv.getInt(p + 12)
                    )
                )
            } else {
                val size = (tocBytes[p + 2].toLong() and 0xFFL) or
                    ((tocBytes[p + 3].toLong() and 0xFFL) shl 8) or
                    ((tocBytes[p + 4].toLong() and 0xFFL) shl 16)
                val off24 = (tocBytes[p + 5].toLong() and 0xFFL) or
                    ((tocBytes[p + 6].toLong() and 0xFFL) shl 8) or
                    ((tocBytes[p + 7].toLong() and 0xFFL) shl 16)
                val isRes = (off24 and 0x800000L) != 0L
                val nameOff = dv.getShort(p).toInt() and 0xFFFF
                entries.add(
                    RpfEntry(
                        index = i,
                        kind = if (isRes) EntryKind.RES else EntryKind.BIN,
                        name = readName(nameOff),
                        size = size,
                        offset = (off24 and 0x7FFFFFL) * 512L,
                        unc = dv.getInt(p + 8).toLong() and 0xFFFFFFFFL,
                        metadata = dv.getInt(p + 12).toLong() and 0xFFFFFFFFL
                    )
                )
            }
        }
        return RpfArchive(count, namesLen, entries)
    }

    fun planRebuild(
        entries: List<RpfEntry>,
        lens: Map<Int, Long>,
        replaced: Set<String>
    ): RebuildPlan {
        require(entries.none { it.kind == EntryKind.RES }) { "Resource rebuild is not supported by Radio Studio" }
        require(entries.map { it.index } == entries.indices.toList()) { "Invalid RPF entry indices" }
        require(entries.filter { it.name in replaced }.all { it.kind == EntryKind.BIN && it.metadata == 0L }) { "Cannot replace encrypted or non-binary entry" }
        require(replaced.all { name -> entries.count { it.kind == EntryKind.BIN && it.name == name } == 1 }) { "Ambiguous replacement name" }
        val blob = ArrayList<Byte>(256)
        blob.add(0)
        val offs = HashMap<String, Int>()
        offs[""] = 0
        for (en in entries) {
            if (en.name.isNotEmpty() && !offs.containsKey(en.name)) {
                offs[en.name] = blob.size
                for (ch in en.name) {
                    blob.add((ch.code and 0xFF).toByte())
                }
                blob.add(0)
            }
        }
        val namesBlob = blob.toByteArray()
        val count = entries.size
        val tocEnd = 16 + count * 16 + namesBlob.size
        val offsets = HashMap<Int, Long>()
        var off = align512(tocEnd.toLong())
        for (en in entries) {
            if (en.kind == EntryKind.DIR) continue
            offsets[en.index] = off
            val len = lens[en.index] ?: en.storedLength
            require(len in 0L..0xFFFFFFFFL && off / 512L <= 0x7FFFFFL) { "RPF entry exceeds format limits" }
            off = align512(off + len)
        }
        val totalSize = off
        val toc = ByteArray(tocEnd)
        val dv = ByteBuffer.wrap(toc).order(ByteOrder.LITTLE_ENDIAN)
        toc[0] = RPF7_MAGIC_BYTES_0
        toc[1] = RPF7_MAGIC_BYTES_1
        toc[2] = RPF7_MAGIC_BYTES_2
        toc[3] = RPF7_MAGIC_BYTES_3
        dv.putInt(4, count)
        dv.putInt(8, namesBlob.size)
        dv.putInt(12, OPEN_MAGIC)
        for (en in entries) {
            val p = 16 + en.index * 16
            val nameOff = offs[en.name] ?: 0
            if (en.kind == EntryKind.DIR) {
                dv.putInt(p, nameOff)
                dv.putInt(p + 4, 0x7FFFFF00)
                dv.putInt(p + 8, en.start)
                dv.putInt(p + 12, en.count)
            } else {
                require(nameOff <= 0xFFFF) { "RPF name offset exceeds format limit" }
                dv.putShort(p, nameOff.toShort())
                val isReplaced = en.name in replaced
                val newLen = lens[en.index] ?: en.storedLength
                val size = if (isReplaced) 0L else en.size
                val unc = if (isReplaced) newLen else en.unc
                toc[p + 2] = (size and 0xFFL).toByte()
                toc[p + 3] = ((size shr 8) and 0xFFL).toByte()
                toc[p + 4] = ((size shr 16) and 0xFFL).toByte()
                val o512 = (offsets[en.index] ?: 0L) / 512L
                toc[p + 5] = (o512 and 0xFFL).toByte()
                toc[p + 6] = ((o512 shr 8) and 0xFFL).toByte()
                toc[p + 7] = ((o512 shr 16) and 0xFFL).toByte()
                dv.putInt(p + 8, unc.toInt())
                dv.putInt(p + 12, if (isReplaced) 0 else en.metadata.toInt())
            }
        }
        System.arraycopy(namesBlob, 0, toc, 16 + count * 16, namesBlob.size)
        return RebuildPlan(toc, offsets, totalSize, namesBlob.size)
    }
}
