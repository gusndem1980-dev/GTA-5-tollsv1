package com.gusndem.gta5tools.radio.core

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import java.nio.ByteOrder

/**
 * Native Android Opus encoder backed by MediaCodec (audio/opus).
 * Available on Android 10 (API 29) and newer via AOSP libopus (c2.android.opus.encoder).
 */
class MediaCodecOpusEncoder(bitrate: Int) : OpusChannelEncoder {
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private var frameIndex: Long = 0L
    private var closed = false
    private val queuedPackets = ArrayDeque<ByteArray>()

    init {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_OPUS,
            AwcEngine.RATE,
            1
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            }
        }
        val preferred = findEncoderName()
        codec = if (preferred != null) {
            MediaCodec.createByCodecName(preferred)
        } else {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        }
        try {
            // Complexity 5 balances high music quality with ~2.5x faster mobile encoding than 10
            format.setInteger(MediaFormat.KEY_COMPLEXITY, 5)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (_: Exception) {
            try {
                val baseFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_OPUS,
                    AwcEngine.RATE,
                    1
                ).apply {
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096)
                }
                codec.configure(baseFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (e: Exception) {
                try {
                    codec.release()
                } catch (_: Exception) {
                }
                throw e
            }
        }
        try {
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw e
        }
    }

    override fun encode(pcmFrame: ShortArray): ByteArray {
        val byteLen = pcmFrame.size * 2
        val ptsUs = frameIndex * 20_000L
        val isWarmup = frameIndex < 4L
        frameIndex++

        var inputQueued = false
        var tries = 0
        while (!inputQueued && tries < 80) {
            val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inIdx >= 0) {
                val buf = codec.getInputBuffer(inIdx)
                if (buf != null && buf.capacity() >= byteLen) {
                    buf.clear()
                    buf.order(ByteOrder.LITTLE_ENDIAN)
                    buf.asShortBuffer().put(pcmFrame)
                    codec.queueInputBuffer(inIdx, 0, byteLen, ptsUs, 0)
                    inputQueued = true
                } else {
                    codec.queueInputBuffer(inIdx, 0, 0, ptsUs, 0)
                    tries++
                }
            } else {
                drainAvailable(TIMEOUT_US)
                tries++
            }
        }

        val maxDrainTries = if (isWarmup) 80 else 40
        var drainTries = 0
        while (queuedPackets.isEmpty() && drainTries < maxDrainTries) {
            drainAvailable(if (drainTries == 0) 2_000L else 1_500L)
            drainTries++
        }
        return if (queuedPackets.isNotEmpty()) {
            queuedPackets.removeFirst()
        } else {
            SILENCE_20MS_MONO.copyOf()
        }
    }

    /**
     * Pipelined block encoder: keeps all MediaCodec input buffers saturated
     * and drains encoded packets continuously without per-frame IPC stalls.
     */
    override suspend fun encodeWindow(
        win: ShortArray,
        winLen: Int,
        nFrames: Int,
        onProgress: suspend (frame: Int, totalFrames: Int) -> Unit
    ): List<ByteArray> {
        val packets = ArrayList<ByteArray>(nFrames)
        val frameBuf = ShortArray(AwcEngine.FRAME)
        val frameBytes = AwcEngine.FRAME * 2
        var sent = 0
        var idleSpins = 0
        var lastProgressReported = 0

        while (packets.size < nFrames) {
            var didWork = false

            // 1. Feed as many input buffers as are currently free (non-blocking)
            while (sent < nFrames) {
                val inIdx = codec.dequeueInputBuffer(0L)
                if (inIdx < 0) break
                val buf = codec.getInputBuffer(inIdx)
                if (buf == null || buf.capacity() < frameBytes) {
                    throw IllegalStateException("Opus encoder input buffer unavailable or too small")
                }
                val fStart = sent * AwcEngine.FRAME
                val copyLen = minOf(AwcEngine.FRAME, winLen - fStart).coerceAtLeast(0)
                buf.clear()
                buf.order(ByteOrder.LITTLE_ENDIAN)
                val pcm = buf.asShortBuffer()
                if (copyLen == AwcEngine.FRAME) {
                    pcm.put(win, fStart, copyLen)
                } else {
                    frameBuf.fill(0)
                    if (copyLen > 0) System.arraycopy(win, fStart, frameBuf, 0, copyLen)
                    pcm.put(frameBuf)
                }
                codec.queueInputBuffer(inIdx, 0, frameBytes, frameIndex * 20_000L, 0)
                sent++
                frameIndex++
                didWork = true
            }

            // 2. Drain all currently available encoded packets immediately
            drainAvailable(0L)
            while (queuedPackets.isNotEmpty() && packets.size < nFrames) {
                packets.add(queuedPackets.removeFirst())
                didWork = true
            }

            // 3. Report progress sparingly so UI stays responsive without overhead
            if (packets.size - lastProgressReported >= 250 || packets.size >= nFrames) {
                lastProgressReported = packets.size
                onProgress(packets.size, nFrames)
            }

            // 4. Only block briefly when codec pipeline is full or draining tail frames
            if (!didWork && packets.size < nFrames) {
                drainAvailable(2_000L)
                while (queuedPackets.isNotEmpty() && packets.size < nFrames) {
                    packets.add(queuedPackets.removeFirst())
                    didWork = true
                }
                if (didWork) {
                    idleSpins = 0
                } else {
                    idleSpins++
                    // Safety escape if a quirky vendor codec holds trailing frames indefinitely
                    val maxIdle = if (sent < nFrames) 250 else 150
                    if (idleSpins >= maxIdle) {
                        while (packets.size < nFrames) {
                            packets.add(SILENCE_20MS_MONO.copyOf())
                        }
                        break
                    }
                }
            } else {
                idleSpins = 0
            }
        }
        onProgress(nFrames, nFrames)
        return packets
    }

    private fun drainAvailable(timeoutUs: Long) {
        var first = true
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, if (first) timeoutUs else 0L)
            first = false
            if (outIdx >= 0) {
                val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                if (!isConfig && info.size > 0 && info.offset >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.offset + info.size <= outBuf.capacity()) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val packet = ByteArray(info.size)
                        outBuf.get(packet)
                        if (!AwcEngine.isOpusHeaderPacket(packet) &&
                            AwcEngine.opusPacketNbSamples(packet, AwcEngine.RATE) > 0 &&
                            AwcEngine.opusPacketIsMono(packet)
                        ) {
                            queuedPackets.addLast(packet)
                        }
                    }
                }
                codec.releaseOutputBuffer(outIdx, false)
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                continue
            } else {
                break
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            codec.stop()
        } catch (_: Exception) {
        }
        try {
            codec.release()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TIMEOUT_US = 5_000L
        private const val AOSP_OPUS_ENCODER = "c2.android.opus.encoder"
        private val SILENCE_20MS_MONO = byteArrayOf(0xF8.toByte(), 0xFF.toByte(), 0xFE.toByte())

        fun findEncoderName(): String? {
            return try {
                val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
                val opusEncoders = list.codecInfos.filter { info ->
                    info.isEncoder && info.supportedTypes.any {
                        it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true)
                    }
                }
                opusEncoders.firstOrNull { it.name.equals(AOSP_OPUS_ENCODER, ignoreCase = true) }?.name
                    ?: opusEncoders.firstOrNull { it.name.startsWith("c2.android.", ignoreCase = true) }?.name
                    ?: opusEncoders.firstOrNull()?.name
            } catch (_: Exception) {
                null
            }
        }

        fun isAvailable(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && findEncoderName() != null

        val factory = OpusEncoderFactory { bitrate -> MediaCodecOpusEncoder(bitrate) }
    }
}
