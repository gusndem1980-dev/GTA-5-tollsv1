package com.gusndem.gta5tools

import android.content.ContentResolver
import android.net.Uri
import android.system.Os
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Safe SAF in-place writer that prevents trailing bytes, file corruption,
 * and 2x file size bloating across Android document providers that ignore
 * OutputStream "wt" truncation.
 */
object SafeUriWriter {

    data class WriteResult(val bytesWritten: Long, val finalSize: Long)

    /**
     * Writes [sourceFile] directly into [targetUri], explicitly truncating to 0
     * before writing, using position-based pwrite or stream flush, truncating to
     * exact [expectedSize], calling fsync, and verifying final size.
     */
    fun writeFileInPlaceVerified(
        resolver: ContentResolver,
        targetUri: Uri,
        sourceFile: File,
        expectedSize: Long = sourceFile.length()
    ): WriteResult {
        require(sourceFile.isFile && sourceFile.length() == expectedSize && expectedSize > 0L) {
            "File hasil tidak valid atau terpotong (${sourceFile.length()} / $expectedSize byte)."
        }

        // Strategy 1: openFileDescriptor("rwt") or ("rw") with explicit Os.ftruncate + Os.pwrite + Os.fsync
        var writtenBytes = -1L
        val fdModes = listOf("rwt", "rw")
        var fdError: Throwable? = null

        for (mode in fdModes) {
            try {
                val pfd = resolver.openFileDescriptor(targetUri, mode) ?: continue
                pfd.use { descriptor ->
                    val fd = descriptor.fileDescriptor
                    try {
                        Os.ftruncate(fd, 0L)
                    } catch (_: Throwable) {
                        // Some virtual providers reject ftruncate(0); fall through to overwrite + final truncate
                    }

                    FileInputStream(sourceFile).use { input ->
                        val buf = ByteArray(512 * 1024)
                        var offset = 0L
                        var usedStreamFallback = false

                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n == 0) continue

                            if (!usedStreamFallback) {
                                try {
                                    var remaining = n
                                    var bufOff = 0
                                    while (remaining > 0) {
                                        val bb = ByteBuffer.wrap(buf, bufOff, remaining)
                                        val wrote = Os.pwrite(fd, bb, offset)
                                        if (wrote <= 0) {
                                            throw IllegalStateException("pwrite mengembalikan $wrote byte")
                                        }
                                        bufOff += wrote
                                        remaining -= wrote
                                        offset += wrote.toLong()
                                    }
                                } catch (_: Throwable) {
                                    // Provider descriptor might not support pwrite (pipe/non-seekable); fallback cleanly
                                    if (offset > 0L) {
                                        throw IllegalStateException(
                                            "Penulisan langsung terputus pada $offset / $expectedSize byte. File cadangan tetap aman di cache: ${sourceFile.name}"
                                        )
                                    }
                                    usedStreamFallback = true
                                }
                            }
                            if (usedStreamFallback) {
                                break
                            }
                        }

                        if (!usedStreamFallback) {
                            try {
                                Os.ftruncate(fd, offset)
                            } catch (_: Throwable) {
                                // Ignore if provider rejects trailing ftruncate
                            }
                            try {
                                Os.fsync(fd)
                            } catch (_: Throwable) {
                                // Ignore if provider does not support fsync
                            }
                            writtenBytes = offset
                        }
                    }
                }
                if (writtenBytes >= 0L) break
            } catch (e: Throwable) {
                fdError = e
                // If partial write started inside pwrite loop, abort immediately to avoid double-writing
                if (e.message?.contains("terputus") == true) throw e
            }
        }

        // Strategy 2: fallback to ContentResolver openOutputStream("wt") if ParcelFileDescriptor was unsupported
        if (writtenBytes < 0L) {
            val outStream = resolver.openOutputStream(targetUri, "wt")
                ?: resolver.openOutputStream(targetUri, "w")
                ?: throw IllegalStateException(
                    "File asli tidak dapat ditulis (read-only atau akses ditolak). ${fdError?.message.orEmpty()}"
                )
            var total = 0L
            outStream.use { dst ->
                FileInputStream(sourceFile).use { src ->
                    val buf = ByteArray(512 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        dst.write(buf, 0, n)
                        total += n
                    }
                }
                dst.flush()
                if (dst is FileOutputStream) {
                    try {
                        dst.channel.truncate(total)
                    } catch (_: Throwable) {
                    }
                    try {
                        dst.fd.sync()
                    } catch (_: Throwable) {
                    }
                }
            }
            writtenBytes = total
        }

        if (writtenBytes != expectedSize) {
            throw IllegalStateException(
                "Penulisan tidak lengkap ($writtenBytes / $expectedSize byte). Hasil utuh tersimpan sementara: ${sourceFile.name}"
            )
        }

        // Verify actual reported file size matches expectedSize (detects non-truncating providers / 2x size bug!)
        var finalSize = -1L
        repeat(4) { attempt ->
            try {
                resolver.openFileDescriptor(targetUri, "r")?.use { pfd ->
                    finalSize = try {
                        Os.fstat(pfd.fileDescriptor).st_size
                    } catch (_: Throwable) {
                        pfd.statSize
                    }
                }
                if (finalSize == expectedSize) return WriteResult(writtenBytes, finalSize)
            } catch (_: Throwable) {
            }
            if (attempt < 3) Thread.sleep(150)
        }

        if (finalSize > 0L && finalSize != expectedSize) {
            throw IllegalStateException(
                "Ukuran file asli tidak sesuai setelah disimpan ($finalSize vs $expectedSize byte) — penyedia penyimpanan mungkin tidak mendukung truncate. Gunakan 'Simpan Sebagai' atau lokasi penyimpanan internal."
            )
        }

        return WriteResult(writtenBytes, if (finalSize > 0L) finalSize else writtenBytes)
    }

    /**
     * Checks that a file begins with the 4-byte RPF7 magic ("RPF7" LE = 0x52504637)
     * and matches expected minimum size before overwriting an original archive.
     */
    fun verifyRpf7FileHeader(file: File, expectedSize: Long): Boolean {
        if (!file.isFile || file.length() != expectedSize || expectedSize < 16L) return false
        val magic = ByteArray(4)
        FileInputStream(file).use { input ->
            if (input.read(magic) != 4) return false
        }
        return magic[0] == 0x37.toByte() &&
            magic[1] == 0x46.toByte() &&
            magic[2] == 0x50.toByte() &&
            magic[3] == 0x52.toByte()
    }

    /**
     * Checks that a file begins with the 4-byte RSC7 magic ("RSC7" LE = 0x37435352).
     */
    fun verifyRsc7FileHeader(file: File): Boolean {
        if (!file.isFile || file.length() < 16L) return false
        val magic = ByteArray(4)
        FileInputStream(file).use { input ->
            if (input.read(magic) != 4) return false
        }
        return magic[0] == 0x52.toByte() &&
            magic[1] == 0x53.toByte() &&
            magic[2] == 0x43.toByte() &&
            magic[3] == 0x37.toByte()
    }
}
