package com.gusndem.gta5tools.radio.core

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class StereoPcm(val left: ShortArray, val right: ShortArray)

data class AudioMeta(val durationMs: Long, val sampleRate: Int, val channels: Int)

/**
 * Native Android audio decoder using MediaExtractor + MediaCodec.
 * Decodes MP3/M4A/AAC/OGG/FLAC/WAV into stereo 16-bit PCM resampled to 48,000 Hz.
 */
object AudioDecoder {
    private const val TIMEOUT_US = 10_000L

    fun readMetadata(context: Context, uri: Uri): AudioMeta {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val sr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 48000
            AudioMeta(dur, sr, 2)
        } catch (_: Exception) {
            AudioMeta(0L, 48000, 2)
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }
    }

    fun decodeToStereo48k(
        context: Context,
        uri: Uri,
        isCancelled: () -> Boolean = { false }
    ): StereoPcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            require(trackIndex >= 0 && inputFormat != null) { "No audio track found" }
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            extractor.selectTrack(trackIndex)

            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                AwcEngine.RATE
            }
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            var isFloatPcm = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                isFloatPcm = inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val leftChunks = ArrayList<ShortArray>()
            val rightChunks = ArrayList<ShortArray>()
            var totalFrames = 0

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (isCancelled()) throw InterruptedException("Cancelled")

                var progressed = false

                // Feed input buffers eagerly while available
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(0L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                            progressed = true
                        }
                    }
                }

                // Drain all currently ready output buffers
                while (!outputDone) {
                    val outIdx = codec.dequeueOutputBuffer(info, if (progressed) 0L else IDLE_TIMEOUT_US)
                    when {
                        outIdx >= 0 -> {
                            progressed = true
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && info.offset >= 0 &&
                                info.offset + info.size <= outBuf.capacity()
                            ) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)

                                val ch = max(1, channelCount)
                                if (isFloatPcm) {
                                    val fBuf = outBuf.asFloatBuffer()
                                    val frames = fBuf.remaining() / ch
                                    if (frames > 0) {
                                        val l = ShortArray(frames)
                                        val r = ShortArray(frames)
                                        for (i in 0 until frames) {
                                            val lv = fBuf.get(i * ch).coerceIn(-1f, 1f)
                                            val rv = if (ch > 1) fBuf.get(i * ch + 1).coerceIn(-1f, 1f) else lv
                                            l[i] = (lv * 32767f).toInt().toShort()
                                            r[i] = (rv * 32767f).toInt().toShort()
                                        }
                                        leftChunks.add(l)
                                        rightChunks.add(r)
                                        totalFrames += frames
                                    }
                                } else {
                                    val sBuf = outBuf.asShortBuffer()
                                    val frames = sBuf.remaining() / ch
                                    if (frames > 0) {
                                        val l = ShortArray(frames)
                                        val r = ShortArray(frames)
                                        if (ch == 1) {
                                            sBuf.get(l, 0, frames)
                                            System.arraycopy(l, 0, r, 0, frames)
                                        } else {
                                            for (i in 0 until frames) {
                                                val base = i * ch
                                                l[i] = sBuf.get(base)
                                                r[i] = sBuf.get(base + 1)
                                            }
                                        }
                                        leftChunks.add(l)
                                        rightChunks.add(r)
                                        totalFrames += frames
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }

                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            progressed = true
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                                outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            ) {
                                isFloatPcm = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                            }
                        }

                        else -> break
                    }
                }
            }

            if (totalFrames == 0) {
                return StereoPcm(ShortArray(0), ShortArray(0))
            }

            if (sampleRate == AwcEngine.RATE || sampleRate <= 0) {
                val left = flattenAndClear(leftChunks, totalFrames)
                val right = flattenAndClear(rightChunks, totalFrames)
                return StereoPcm(left, right)
            }

            val outLen = ((totalFrames.toLong() * AwcEngine.RATE.toLong()) / sampleRate.toLong()).toInt()
            return resampleStereoAndClear(leftChunks, rightChunks, totalFrames, outLen, isCancelled)
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private const val IDLE_TIMEOUT_US = 2_000L

    private fun flattenAndClear(chunks: MutableList<ShortArray>, totalFrames: Int): ShortArray {
        val out = ShortArray(totalFrames)
        var pos = 0
        for (i in chunks.indices) {
            val c = chunks[i]
            System.arraycopy(c, 0, out, pos, c.size)
            pos += c.size
        }
        chunks.clear()
        return out
    }

    /**
     * Resamples directly from decoded chunk arrays into a single destination ShortArray
     * without allocating an intermediate full-length raw buffer, then frees the chunks.
     */
    private fun resampleStereoAndClear(
        leftChunks: MutableList<ShortArray>,
        rightChunks: MutableList<ShortArray>,
        totalFrames: Int,
        outLen: Int,
        isCancelled: () -> Boolean
    ): StereoPcm {
        if (totalFrames <= 0 || outLen <= 0 || leftChunks.isEmpty()) {
            leftChunks.clear()
            rightChunks.clear()
            return StereoPcm(ShortArray(0), ShortArray(0))
        }
        if (totalFrames == outLen) {
            return StereoPcm(flattenAndClear(leftChunks, totalFrames), flattenAndClear(rightChunks, totalFrames))
        }
        val left = ShortArray(outLen)
        val right = ShortArray(outLen)
        val lastIn = totalFrames - 1
        val ratio = totalFrames.toDouble() / outLen.toDouble()
        var ci = 0
        var cStart = 0
        var l = leftChunks[0]
        var r = rightChunks[0]
        var cEnd = l.size
        for (i in 0 until outLen) {
            if ((i and 0x3FFF) == 0 && isCancelled()) throw InterruptedException("Cancelled")
            val srcPos = i * ratio
            val idx = floor(srcPos).toInt().coerceIn(0, lastIn)
            while (idx >= cEnd && ci < leftChunks.lastIndex) {
                cStart = cEnd
                ci++
                l = leftChunks[ci]
                r = rightChunks[ci]
                cEnd += l.size
            }
            val local = idx - cStart
            val l0 = l[local].toInt()
            val r0 = r[local].toInt()
            val l1: Int
            val r1: Int
            if (idx >= lastIn) {
                l1 = l0
                r1 = r0
            } else if (local + 1 < l.size) {
                l1 = l[local + 1].toInt()
                r1 = r[local + 1].toInt()
            } else if (ci + 1 < leftChunks.size) {
                l1 = leftChunks[ci + 1][0].toInt()
                r1 = rightChunks[ci + 1][0].toInt()
            } else {
                l1 = l0
                r1 = r0
            }
            val frac = srcPos - idx
            left[i] = (l0 + (l1 - l0) * frac).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            right[i] = (r0 + (r1 - r0) * frac).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        leftChunks.clear()
        rightChunks.clear()
        return StereoPcm(left, right)
    }
}
