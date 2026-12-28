package com.gusndem.gta5tools

import android.content.ContentResolver
import android.net.Uri
import android.system.Os
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Strict, bounded-memory SAF writer. Never falls back to an append stream. */
object SafeUriWriter {
    data class WriteResult(val bytesWritten: Long, val finalSize: Long)

    private fun digest(input: InputStream): Pair<Long, ByteArray> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(512 * 1024)
        var total = 0L
        input.use {
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                if (n == 0) continue
                md.update(buf, 0, n)
                total += n
            }
        }
        return total to md.digest()
    }

    private fun verify(resolver: ContentResolver, uri: Uri, expected: Pair<Long, ByteArray>) {
        val actual = digest(resolver.openInputStream(uri) ?: error("Cannot read target"))
        check(actual.first == expected.first && actual.second.contentEquals(expected.second)) {
            "Target size or SHA-256 mismatch"
        }
    }

    private fun writeStrict(resolver: ContentResolver, uri: Uri, source: File) {
        val pfd = resolver.openFileDescriptor(uri, "rw") ?: error("Target is not writable")
        pfd.use {
            val fd = it.fileDescriptor
            // Reject providers without seek/truncate support before changing length.
            val originalSize = Os.fstat(fd).st_size
            Os.lseek(fd, 0L, android.system.OsConstants.SEEK_SET)
            Os.ftruncate(fd, originalSize)
            FileInputStream(source).use { input ->
                val buf = ByteArray(512 * 1024)
                var offset = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    var pos = 0
                    while (pos < n) {
                        val wrote = Os.pwrite(fd, ByteBuffer.wrap(buf, pos, n - pos), offset)
                        check(wrote > 0) { "Incomplete write" }
                        pos += wrote
                        offset += wrote.toLong()
                    }
                }
                check(offset == source.length()) { "Source changed during write" }
                Os.ftruncate(fd, offset)
                Os.fsync(fd)
                check(Os.fstat(fd).st_size == offset) { "Target length mismatch" }
            }
        }
    }

    @Synchronized
    fun writeFileInPlaceVerified(
        resolver: ContentResolver,
        targetUri: Uri,
        sourceFile: File,
        expectedSize: Long = sourceFile.length(),
        retainedOriginal: File? = null,
        expectedOriginalSha256: ByteArray? = null
    ): WriteResult {
        require(sourceFile.isFile && sourceFile.length() == expectedSize && expectedSize > 0L)
        val expected = digest(FileInputStream(sourceFile))
        check(expected.first == expectedSize)
        val originalSize = resolver.openFileDescriptor(targetUri, "r")?.use { it.statSize } ?: -1L
        val available = sourceFile.absoluteFile.parentFile?.usableSpace ?: 0L
        if (retainedOriginal == null && originalSize > 0L && available > 0L) {
            require(available >= originalSize) { "Insufficient storage for verified recovery backup" }
        }
        val backup = retainedOriginal ?: File.createTempFile("rpf-recovery-", ".bak", sourceFile.absoluteFile.parentFile)
        require(backup.isFile && backup.canonicalFile != sourceFile.canonicalFile)
        var preserveBackup = false
        try {
            if (retainedOriginal == null) {
                val input = resolver.openInputStream(targetUri) ?: error("Cannot back up original")
                input.use { src ->
                    FileOutputStream(backup).use { out ->
                        src.copyTo(out, 512 * 1024)
                        out.fd.sync()
                    }
                }
            }
            val original = digest(FileInputStream(backup))
            require(expectedOriginalSha256 == null || original.second.contentEquals(expectedOriginalSha256)) {
                "Source changed since backup/preview; write blocked."
            }
            verify(resolver, targetUri, original)
            preserveBackup = true
            try {
                writeStrict(resolver, targetUri, sourceFile)
                verify(resolver, targetUri, expected)
                preserveBackup = false
                return WriteResult(expectedSize, expectedSize)
            } catch (failure: Exception) {
                try {
                    // Avoid touching an unchanged target if preflight failed.
                    val unchanged = runCatching { verify(resolver, targetUri, original) }.isSuccess
                    if (!unchanged) {
                        writeStrict(resolver, targetUri, backup)
                        verify(resolver, targetUri, original)
                    }
                    preserveBackup = false
                } catch (recovery: Exception) {
                    failure.addSuppressed(recovery)
                    throw IllegalStateException("Write and recovery failed. Original backup: ${backup.absolutePath}", failure)
                }
                throw IllegalStateException("Write failed; original verified intact. Use Save As.", failure)
            }
        } finally {
            if (retainedOriginal == null && !preserveBackup) backup.delete()
        }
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
