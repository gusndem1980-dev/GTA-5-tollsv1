package com.gusndem.gta5tools.radio.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Interface for encoding 48 kHz mono 16-bit PCM frames (960 samples = 20 ms)
 * into raw Opus packets.
 */
interface OpusChannelEncoder : AutoCloseable {
    fun encode(pcmFrame: ShortArray): ByteArray

    /**
     * Encodes an entire block window of [nFrames] frames (960 samples each, zero-padded tail).
     * Implementations backed by MediaCodec override this for pipelined async I/O.
     */
    suspend fun encodeWindow(
        win: ShortArray,
        winLen: Int,
        nFrames: Int,
        onProgress: suspend (frame: Int, totalFrames: Int) -> Unit
    ): List<ByteArray> {
        val frameBuf = ShortArray(AwcEngine.FRAME)
        val packets = ArrayList<ByteArray>(nFrames)
        for (f in 0 until nFrames) {
            val fStart = f * AwcEngine.FRAME
            val copyLen = min(AwcEngine.FRAME, winLen - fStart)
            if (copyLen < AwcEngine.FRAME) frameBuf.fill(0)
            if (copyLen > 0) System.arraycopy(win, fStart, frameBuf, 0, copyLen)
            packets.add(encode(frameBuf))
            if (f % 100 == 99) onProgress(f, nFrames)
        }
        onProgress(nFrames, nFrames)
        return packets
    }
}

fun interface OpusEncoderFactory {
    fun create(bitrate: Int): OpusChannelEncoder
}

/**
 * AWC (ADAT) Opus music builder and parser.
 * Faithful Kotlin port of awc.js:
 *  - streamformat codec 13 (Opus), 48 kHz, 960,000-sample blocks (20 s)
 *  - per-channel FOP1 streams, persistent encoder per channel,
 *    48,000-sample pre-roll for blocks >= 1, c1 = 312 / 48,312
 *  - 2048-page block layout, data chunk RSXXTEA-encrypted per blockSize
 *  - markers chunk (0xBD) scaled to new song timeline or rebuilt for mixes
 */
object AwcEngine {
    val KEY: ByteArray = byteArrayOf(
        0x1a, 0xd3.toByte(), 0x43, 0xf8.toByte(),
        0x07, 0xc3.toByte(), 0xe9.toByte(), 0x8a.toByte(),
        0x24, 0x29, 0x95.toByte(), 0x67,
        0xf4.toByte(), 0x2e, 0x09, 0xf2.toByte()
    )

    const val ADAT_MAGIC: Int = 0x54414441
    const val RATE: Int = 48000
    const val BLOCK_SAMPLES: Int = 960000
    const val PREROLL: Int = 48000
    const val LOOKAHEAD: Int = 312
    const val FRAME: Int = 960
    const val CODEC_OPUS: Int = 13
    val TRACKID: UInt = 0xA6D93246u
    const val DEFAULT_BITRATE: Int = 64000

    private val SORT_ORDER = mapOf(
        0x48 to 0, 0xFA to 0, 0x36 to 0,
        0xA3 to 1,
        0xBD to 2, 0x5C to 2,
        0x55 to 3, 0x68 to 3
    )

    private val ALIGN = mapOf(
        0x55 to 16, 0x68 to 16,
        0xBD to 4, 0xA3 to 4
    )

    private fun alignUp(n: Int, a: Int): Int = ((n + a - 1) / a) * a

    data class AwcChunkRef(val type: Int, val size: Int, val offset: Int)

    data class AwcStream(val id: Int, val chunkCount: Int, val chunks: MutableList<AwcChunkRef>)

    data class ChannelFormat(
        val id: Int,
        val samples: Long,
        val headroom: Short,
        val sampleRate: Int,
        val codec: Int
    )

    data class StreamFormat(
        val blockCount: Int,
        val blockSize: Int,
        val channelCount: Int,
        val channels: List<ChannelFormat>
    )

    data class AwcInfo(
        val version: Int,
        val flags: Int,
        val streamCount: Int,
        val dataOffset: Int,
        val chunkIndices: List<Int>?,
        val streams: List<AwcStream>,
        val streamFormat: StreamFormat?,
        val seektable: List<Long>?
    )

    data class SlotIdentity(
        val flags: Int,
        val chanIds: List<Int>,
        val headrooms: List<Short>,
        val samples: Long,
        val markers: ByteArray?,
        val info: AwcInfo
    )

    data class MarkerEntry(val hash: UInt, val value: UInt, val offset: UInt, val extra: UInt)

    data class DataChunkResult(
        val encData: ByteArray,
        val blockSize: Int,
        val blockCount: Int,
        val seektable: LongArray
    )

    fun parseAwc(data: ByteArray): AwcInfo {
        require(data.size >= 16) { "AWC too small" }
        val dv = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val magic = dv.getInt(0)
        require(magic == ADAT_MAGIC) { "Not an AWC (ADAT) file" }
        val version = dv.getShort(4).toInt() and 0xFFFF
        val flags = dv.getShort(6).toInt() and 0xFFFF
        val streamCount = dv.getInt(8)
        val dataOffset = dv.getInt(12)
        var pos = 16
        var chunkIndices: List<Int>? = null
        if ((flags and 0x0001) != 0) {
            val list = ArrayList<Int>(streamCount)
            for (i in 0 until streamCount) {
                list.add(dv.getShort(pos + 2 * i).toInt() and 0xFFFF)
            }
            chunkIndices = list
            pos += 2 * streamCount
        }
        val streams = ArrayList<AwcStream>(streamCount)
        for (i in 0 until streamCount) {
            val v = dv.getInt(pos)
            pos += 4
            streams.add(
                AwcStream(
                    id = v and 0x1FFFFFFF,
                    chunkCount = v ushr 29,
                    chunks = ArrayList()
                )
            )
        }
        for (i in 0 until streamCount) {
            for (j in 0 until streams[i].chunkCount) {
                val q = dv.getLong(pos).toULong()
                pos += 8
                streams[i].chunks.add(
                    AwcChunkRef(
                        type = (q shr 56).toInt(),
                        size = ((q shr 28) and 0xFFFFFFFuL).toInt(),
                        offset = (q and 0xFFFFFFFuL).toInt()
                    )
                )
            }
        }
        var sf: StreamFormat? = null
        var seektable: List<Long>? = null
        for (s in streams) {
            if (s.id != 0) continue
            for (ch in s.chunks) {
                if (ch.type == 0x48 && ch.offset + 12 <= data.size) {
                    val bc = dv.getInt(ch.offset)
                    val bs = dv.getInt(ch.offset + 4)
                    val cc = dv.getInt(ch.offset + 8)
                    val chans = ArrayList<ChannelFormat>(cc)
                    var p = ch.offset + 12
                    for (c in 0 until cc) {
                        if (p + 16 > data.size) break
                        chans.add(
                            ChannelFormat(
                                id = dv.getInt(p),
                                samples = dv.getInt(p + 4).toLong() and 0xFFFFFFFFL,
                                headroom = dv.getShort(p + 8),
                                sampleRate = dv.getShort(p + 10).toInt() and 0xFFFF,
                                codec = data[p + 12].toInt() and 0xFF
                            )
                        )
                        p += 16
                    }
                    sf = StreamFormat(bc, bs, cc, chans)
                } else if (ch.type == 0xA3 && ch.offset + ch.size <= data.size) {
                    val n = ch.size / 4
                    val list = ArrayList<Long>(n)
                    for (t in 0 until n) {
                        list.add(dv.getInt(ch.offset + 4 * t).toLong() and 0xFFFFFFFFL)
                    }
                    seektable = list
                }
            }
        }
        return AwcInfo(version, flags, streamCount, dataOffset, chunkIndices, streams, sf, seektable)
    }

    fun slotIdentity(headBytes: ByteArray, fullAwc: ByteArray?): SlotIdentity {
        val info = parseAwc(headBytes)
        val sf = info.streamFormat ?: throw IllegalArgumentException("AWC missing streamformat")
        val chanIds = sf.channels.map { it.id }
        val headrooms = sf.channels.map { it.headroom }
        var markers: ByteArray? = null
        for (s in info.streams) {
            for (ch in s.chunks) {
                if (ch.type == 0xBD) {
                    if (chanIds.isNotEmpty() && s.id != chanIds[0]) continue
                    val src = if (ch.offset + ch.size <= headBytes.size) headBytes else fullAwc
                    checkNotNull(src) { "Markers chunk out of range" }
                    markers = src.copyOfRange(ch.offset, ch.offset + ch.size)
                }
            }
        }
        val samples = if (sf.channels.isNotEmpty()) sf.channels[0].samples else 0L
        return SlotIdentity(info.flags, chanIds, headrooms, samples, markers, info)
    }

    fun parseMarkers(bytes: ByteArray): List<MarkerEntry> {
        val dv = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ArrayList<MarkerEntry>(bytes.size / 16)
        var i = 0
        while (i + 16 <= bytes.size) {
            out.add(
                MarkerEntry(
                    hash = dv.getInt(i).toUInt(),
                    value = dv.getInt(i + 4).toUInt(),
                    offset = dv.getInt(i + 8).toUInt(),
                    extra = dv.getInt(i + 12).toUInt()
                )
            )
            i += 16
        }
        return out
    }

    fun scaleMarkers(bytes: ByteArray, k: Double, maxOff: Long? = null): ByteArray {
        val out = bytes.copyOf()
        val dv = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        var i = 0
        while (i + 16 <= bytes.size) {
            val off = dv.getInt(i + 8).toLong() and 0xFFFFFFFFL
            var scaled = floor(off.toDouble() * k + 0.5).toLong()
            if (maxOff != null && scaled > maxOff) scaled = maxOff
            dv.putInt(i + 8, scaled.toInt())
            i += 16
        }
        return out
    }

    fun buildMixMarkers(
        origBytes: ByteArray,
        values: LongArray,
        step: Long,
        boundaries: List<Long>,
        newTotal: Long,
        origTotal: Long
    ): ByteArray {
        val ents = parseMarkers(origBytes)
        val k = newTotal.toDouble() / origTotal.toDouble()
        val out = ArrayList<MarkerEntry>(ents.size + boundaries.size)
        for (e in ents) {
            if (e.hash == TRACKID) continue
            var off = floor(e.offset.toDouble() * k + 0.5).toLong()
            if (off > newTotal - 1L) off = max(0L, newTotal - 1L)
            out.add(MarkerEntry(e.hash, e.value, off.toUInt(), e.extra))
        }
        boundaries.forEachIndexed { i, bOff ->
            val v = if (i < values.size) {
                values[i]
            } else {
                (values.last() + step * (i - values.size + 1)) and 0xFFFFFFFFL
            }
            out.add(MarkerEntry(TRACKID, v.toUInt(), bOff.toUInt(), 0u))
        }
        // Kotlin sortedBy is guaranteed stable (TimSort)
        val sorted = out.sortedBy { it.offset }
        val bytes = ByteArray(sorted.size * 16)
        val dv = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        sorted.forEachIndexed { i, e ->
            val p = i * 16
            dv.putInt(p, e.hash.toInt())
            dv.putInt(p + 4, e.value.toInt())
            dv.putInt(p + 8, e.offset.toInt())
            dv.putInt(p + 12, e.extra.toInt())
        }
        return bytes
    }

    /**
     * Returns the number of PCM samples (at [sampleRate], default 48 kHz) encoded
     * in a raw RFC 6716 Opus packet, or -1 if the packet header is invalid or
     * carries a container/config signature (e.g. OpusHead / AOPUSHDR).
     */
    fun opusPacketNbSamples(packet: ByteArray, sampleRate: Int = RATE): Int {
        if (packet.isEmpty() || packet.size > 65535) return -1
        if (isOpusHeaderPacket(packet)) return -1
        val toc = packet[0].toInt() and 0xFF
        val cfg = (toc ushr 3) and 0x1F
        val frameSize = when {
            cfg < 12 -> {
                // SILK-only: 10, 20, 40, 60 ms
                when (cfg and 3) {
                    0 -> sampleRate / 100
                    1 -> sampleRate / 50
                    2 -> sampleRate / 25
                    else -> (sampleRate * 3) / 50
                }
            }
            cfg < 16 -> {
                // Hybrid: 10, 20 ms
                if ((cfg and 1) == 0) sampleRate / 100 else sampleRate / 50
            }
            else -> {
                // CELT-only: 2.5, 5, 10, 20 ms
                when (cfg and 3) {
                    0 -> sampleRate / 400
                    1 -> sampleRate / 200
                    2 -> sampleRate / 100
                    else -> sampleRate / 50
                }
            }
        }
        val frameCount = when (toc and 3) {
            0 -> 1
            1, 2 -> 2
            else -> {
                if (packet.size < 2) return -1
                val m = packet[1].toInt() and 0x3F
                if (m <= 0 || m > 48) return -1
                m
            }
        }
        val total = frameCount * frameSize
        return if (total > 0) total else -1
    }

    fun opusPacketIsMono(packet: ByteArray): Boolean =
        packet.isNotEmpty() && ((packet[0].toInt() and 0x04) == 0)

    fun isOpusHeaderPacket(packet: ByteArray): Boolean {
        if (packet.size < 8) return false
        val isOpusHead = packet[0] == 'O'.code.toByte() &&
            packet[1] == 'p'.code.toByte() &&
            packet[2] == 'u'.code.toByte() &&
            packet[3] == 's'.code.toByte() &&
            packet[4] == 'H'.code.toByte() &&
            packet[5] == 'e'.code.toByte() &&
            packet[6] == 'a'.code.toByte() &&
            packet[7] == 'd'.code.toByte()
        if (isOpusHead) return true
        return packet[0] == 'A'.code.toByte() &&
            packet[1] == 'O'.code.toByte() &&
            packet[2] == 'P'.code.toByte() &&
            packet[3] == 'U'.code.toByte() &&
            packet[4] == 'S'.code.toByte()
    }

    private fun packFop1(blockSamples: Int, c1: Int, packets: List<ByteArray>): ByteArray {
        require(blockSamples > 0) { "FOP1 blockSamples must be positive: $blockSamples" }
        require(c1 >= 0) { "FOP1 c1 must be non-negative: $c1" }
        require(packets.isNotEmpty()) { "FOP1 packet list must not be empty" }
        var size = 16
        var decodedSamples = 0L
        for (p in packets) {
            require(p.isNotEmpty() && p.size <= 65535) { "Invalid Opus packet size: ${p.size}" }
            val nb = opusPacketNbSamples(p, RATE)
            require(nb > 0) { "Invalid Opus packet in FOP1 payload (len=${p.size})" }
            require(opusPacketIsMono(p)) { "Expected mono Opus packet in FOP1 channel stream" }
            decodedSamples += nb
            size += 2 + p.size
        }
        require(decodedSamples >= c1.toLong() + blockSamples.toLong()) {
            "FOP1 decoded samples ($decodedSamples) < playback range (${c1.toLong() + blockSamples.toLong()})"
        }
        val stream = ByteArray(size)
        val dv = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        stream[0] = 0x46 // 'F'
        stream[1] = 0x4F // 'O'
        stream[2] = 0x50 // 'P'
        stream[3] = 0x31 // '1'
        dv.putInt(4, blockSamples)
        dv.putInt(8, c1)
        dv.putInt(12, packets.size)
        var pos = 16
        for (p in packets) {
            dv.putShort(pos, p.size.toShort())
            pos += 2
            System.arraycopy(p, 0, stream, pos, p.size)
            pos += p.size
        }
        return stream
    }

    suspend fun encodeChannelBlocks(
        factory: OpusEncoderFactory,
        samples: ShortArray,
        bitrate: Int,
        onProgress: suspend (block: Int, frame: Int, totalFrames: Int) -> Unit
    ): List<ByteArray> {
        val total = samples.size
        val blockCount = ceil(total.toDouble() / BLOCK_SAMPLES.toDouble()).toInt()
        val streams = ArrayList<ByteArray>(blockCount)
        factory.create(bitrate).use { enc ->
            for (b in 0 until blockCount) {
                val start = b * BLOCK_SAMPLES
                val blockSamples = min(BLOCK_SAMPLES, total - start)
                val lo: Int
                val c1: Int
                if (b == 0) {
                    lo = 0
                    c1 = LOOKAHEAD
                } else {
                    lo = start - PREROLL
                    c1 = PREROLL + LOOKAHEAD
                }
                val hi = start + blockSamples + LOOKAHEAD
                val winLen = hi - lo
                val win = ShortArray(winLen)
                val s0 = max(lo, 0)
                val s1 = min(hi, total)
                if (s1 > s0) {
                    System.arraycopy(samples, s0, win, s0 - lo, s1 - s0)
                }
                val nFrames = ceil(winLen.toDouble() / FRAME.toDouble()).toInt()
                val packets = enc.encodeWindow(win, winLen, nFrames) { f, nf ->
                    onProgress(b, f, nf)
                }
                streams.add(packFop1(blockSamples, c1, packets))
                onProgress(b, nFrames, nFrames)
            }
        }
        return streams
    }

    fun assembleDataChunk(perChanStreams: List<List<ByteArray>>, totalSamples: Int): DataChunkResult {
        val blockCount = ceil(totalSamples.toDouble() / BLOCK_SAMPLES.toDouble()).toInt()
        var blockSize = 0
        data class BlockMeta(val bsHere: Int, val streams: List<ByteArray>)
        val perBlock = ArrayList<BlockMeta>(blockCount)
        for (b in 0 until blockCount) {
            val bsHere = min(BLOCK_SAMPLES, totalSamples - b * BLOCK_SAMPLES)
            val streams = perChanStreams.map { it[b] }
            val content = 2048 + streams.sumOf { alignUp(it.size, 2048) }
            if (content > blockSize) blockSize = content
            perBlock.add(BlockMeta(bsHere, streams))
        }
        val plain = ByteArray(blockCount * blockSize)
        val dv = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN)
        perBlock.forEachIndexed { bi, blk ->
            val base = bi * blockSize
            blk.streams.forEachIndexed { ci, s ->
                val o = base + ci * 24
                dv.putInt(o, -1)
                dv.putInt(o + 4, ceil(s.size.toDouble() / 2048.0).toInt())
                dv.putInt(o + 8, 0)
                dv.putInt(o + 12, blk.bsHere)
                dv.putInt(o + 16, 0)
                dv.putInt(o + 20, s.size)
            }
            var pos = base + 2048
            for (s in blk.streams) {
                System.arraycopy(s, 0, plain, pos, s.size)
                pos += alignUp(s.size, 2048)
            }
        }
        var off = 0
        while (off < plain.size) {
            val slice = plain.copyOfRange(off, off + blockSize)
            val enc = Rsxxtea.encrypt(slice, KEY)
            System.arraycopy(enc, 0, plain, off, blockSize)
            off += blockSize
        }
        val seektable = LongArray(blockCount) { i -> i.toLong() * BLOCK_SAMPLES.toLong() }
        return DataChunkResult(plain, blockSize, blockCount, seektable)
    }

    suspend fun buildDataChunk(
        factory: OpusEncoderFactory,
        chanPcms: List<ShortArray>,
        bitrate: Int,
        onProgress: suspend (channel: Int, block: Int, frame: Int, totalFrames: Int) -> Unit
    ): DataChunkResult {
        val total = chanPcms[0].size
        val perChan = coroutineScope {
            chanPcms.mapIndexed { c, pcm ->
                async {
                    encodeChannelBlocks(factory, pcm, bitrate) { b, f, nf ->
                        onProgress(c, b, f, nf)
                    }
                }
            }.awaitAll()
        }
        return assembleDataChunk(perChan, total)
    }

    /**
     * Rolling-window streaming encoder for a single channel of a DJ mix.
     */
    class ChannelFeeder(factory: OpusEncoderFactory, bitrate: Int) : AutoCloseable {
        private val enc = factory.create(bitrate)
        private val chunks = ArrayDeque<ShortArray>()
        private var base: Long = 0L
        private var fed: Long = 0L
        private var nextBlock: Int = 0
        private val streams = ArrayList<ByteArray>()
        private var closed = false

        fun total(): Long = fed

        private fun dropBefore(g: Long) {
            while (chunks.isNotEmpty() && g >= base + chunks.first().size) {
                base += chunks.first().size
                chunks.removeFirst()
            }
            if (chunks.isNotEmpty() && g > base) {
                val first = chunks.removeFirst()
                val trim = (g - base).toInt()
                chunks.addFirst(first.copyOfRange(trim, first.size))
                base = g
            }
        }

        private fun window(lo: Long, hi: Long): ShortArray {
            val win = ShortArray((hi - lo).toInt())
            var off = base
            for (c in chunks) {
                val cEnd = off + c.size
                if (cEnd > lo && off < hi) {
                    val s0 = max(lo, off)
                    val s1 = min(hi, cEnd)
                    System.arraycopy(c, (s0 - off).toInt(), win, (s0 - lo).toInt(), (s1 - s0).toInt())
                }
                off = cEnd
            }
            return win
        }

        private suspend fun emit(isFinal: Boolean, onYield: suspend () -> Unit) {
            while (true) {
                val b = nextBlock
                val start = b.toLong() * BLOCK_SAMPLES.toLong()
                val blockSamples: Long
                if (!isFinal) {
                    if (start + BLOCK_SAMPLES + LOOKAHEAD > fed) break
                    blockSamples = BLOCK_SAMPLES.toLong()
                } else {
                    if (start >= fed) break
                    blockSamples = min(BLOCK_SAMPLES.toLong(), fed - start)
                }
                val lo: Long
                val c1: Int
                if (b == 0) {
                    lo = 0L
                    c1 = LOOKAHEAD
                } else {
                    lo = start - PREROLL
                    c1 = PREROLL + LOOKAHEAD
                }
                val hi = start + blockSamples + LOOKAHEAD
                val win = window(lo, hi)
                val nFrames = ceil(win.size.toDouble() / FRAME.toDouble()).toInt()
                val packets = enc.encodeWindow(win, win.size, nFrames) { _, _ ->
                    onYield()
                }
                streams.add(packFop1(blockSamples.toInt(), c1, packets))
                nextBlock++
                dropBefore(max(0L, nextBlock.toLong() * BLOCK_SAMPLES - PREROLL))
                onYield()
            }
        }

        suspend fun feed(pcm: ShortArray, onYield: suspend () -> Unit) {
            if (pcm.isNotEmpty()) {
                chunks.addLast(pcm)
                fed += pcm.size
            }
            emit(false, onYield)
        }

        suspend fun finish(onYield: suspend () -> Unit): List<ByteArray> {
            emit(true, onYield)
            close()
            return streams
        }

        override fun close() {
            if (!closed) {
                closed = true
                enc.close()
            }
        }
    }

    class MixBuilder(factory: OpusEncoderFactory, bitrate: Int) : AutoCloseable {
        private val fl = ChannelFeeder(factory, bitrate)
        private val fr = ChannelFeeder(factory, bitrate)

        fun total(): Long = fl.total()

        suspend fun addPcm(left: ShortArray, right: ShortArray, onYield: suspend () -> Unit) {
            require(left.size == right.size) { "Unbalanced stereo PCM channels" }
            fl.feed(left, onYield)
            fr.feed(right, onYield)
        }

        suspend fun finish(onYield: suspend () -> Unit): DataChunkResult {
            val sl = fl.finish(onYield)
            val sr = fr.finish(onYield)
            return assembleDataChunk(listOf(sl, sr), fl.total().toInt())
        }

        override fun close() {
            fl.close()
            fr.close()
        }
    }

    data class AssembleOptions(
        val encData: ByteArray,
        val blockSize: Int,
        val blockCount: Int,
        val seektable: LongArray,
        val totalSamples: Long,
        val chanIds: List<Int>,
        val headrooms: List<Short>,
        val markers: ByteArray?,
        val flags: Int
    )

    fun assembleAwc(o: AssembleOptions): ByteArray {
        val total = o.totalSamples
        val sf = ByteArray(12 + 16 * o.chanIds.size)
        val dv = ByteBuffer.wrap(sf).order(ByteOrder.LITTLE_ENDIAN)
        dv.putInt(0, o.blockCount)
        dv.putInt(4, o.blockSize)
        dv.putInt(8, o.chanIds.size)
        o.chanIds.forEachIndexed { i, cid ->
            val p = 12 + 16 * i
            dv.putInt(p, cid)
            dv.putInt(p + 4, total.toInt())
            dv.putShort(p + 8, o.headrooms[i])
            dv.putShort(p + 10, RATE.toShort())
            sf[p + 12] = CODEC_OPUS.toByte()
            sf[p + 13] = 0
            dv.putShort(p + 14, 0)
        }

        val seek = ByteArray(4 * o.seektable.size)
        val sdv = ByteBuffer.wrap(seek).order(ByteOrder.LITTLE_ENDIAN)
        o.seektable.forEachIndexed { i, v -> sdv.putInt(4 * i, v.toInt()) }

        val chanSorted = o.chanIds.sorted()
        val streamIds = ArrayList<Int>(1 + chanSorted.size).apply {
            add(0)
            addAll(chanSorted)
        }

        data class RawChunk(val type: Int, val data: ByteArray)
        val perStream = ArrayList<List<RawChunk>>(streamIds.size)
        perStream.add(listOf(RawChunk(0x48, sf), RawChunk(0x55, o.encData), RawChunk(0xA3, seek)))
        for (sid in chanSorted) {
            if (o.markers != null && o.chanIds.isNotEmpty() && sid == o.chanIds[0]) {
                perStream.add(listOf(RawChunk(0xBD, o.markers)))
            } else {
                perStream.add(emptyList())
            }
        }

        val streamCount = streamIds.size
        val hasIndices = (o.flags and 0x0001) != 0
        val chunkIndices = IntArray(streamCount)
        var acc = 0
        perStream.forEachIndexed { i, list ->
            chunkIndices[i] = acc
            acc += list.size
        }
        val totalChunks = acc
        val dataOffset = 16 + 4 * streamCount + 8 * totalChunks + if (hasIndices) 2 * streamCount else 0

        data class PhysItem(val si: Int, val ci: Int, val type: Int, val data: ByteArray)
        val phys = ArrayList<PhysItem>(totalChunks)
        perStream.forEachIndexed { si, list ->
            list.forEachIndexed { ci, ch ->
                phys.add(PhysItem(si, ci, ch.type, ch.data))
            }
        }
        phys.sortBy { SORT_ORDER[it.type] ?: 99 }

        data class Placement(val type: Int, val size: Int, val off: Int)
        val placements = HashMap<String, Placement>()
        var pos = dataOffset
        for (p in phys) {
            val al = ALIGN[p.type] ?: 0
            if (al > 0) pos += (al - (pos % al)) % al
            placements["${p.si}:${p.ci}"] = Placement(p.type, p.data.size, pos)
            pos += p.data.size
        }

        val out = ByteArray(pos)
        val odv = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        odv.putInt(0, ADAT_MAGIC)
        odv.putShort(4, 1)
        odv.putShort(6, o.flags.toShort())
        odv.putInt(8, streamCount)
        odv.putInt(12, dataOffset)
        var hp = 16
        if (hasIndices) {
            for (v in chunkIndices) {
                odv.putShort(hp, v.toShort())
                hp += 2
            }
        }
        streamIds.forEachIndexed { i, sid ->
            odv.putInt(hp, (perStream[i].size shl 29) or (sid and 0x1FFFFFFF))
            hp += 4
        }
        perStream.forEachIndexed { si, list ->
            list.forEachIndexed { ci, _ ->
                val inf = placements["$si:$ci"]!!
                val desc = (inf.type.toULong() shl 56) or
                    (inf.size.toULong() shl 28) or
                    inf.off.toULong()
                odv.putLong(hp, desc.toLong())
                hp += 8
            }
        }
        check(hp == dataOffset) { "AWC header size mismatch: $hp != $dataOffset" }
        for (p in phys) {
            val inf = placements["${p.si}:${p.ci}"]!!
            System.arraycopy(p.data, 0, out, inf.off, p.data.size)
        }
        return out
    }
}
