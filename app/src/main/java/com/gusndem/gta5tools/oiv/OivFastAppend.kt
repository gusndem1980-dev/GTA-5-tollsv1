package com.gusndem.gta5tools.oiv

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

internal class FastUnsupported(message: String) : IllegalArgumentException(message)

/**
 * V1: existing, unencrypted top-level entries only. Append new data, never overwrite old
 * payloads. Journal original and replacement TOC records before any archive mutation.
 * Does not hash or copy unrelated archive payloads (the reason this path is fast).
 */
internal class OivFastAppend(private val resolver: ContentResolver, private val home: File) {
    private val undo = OivUndo(home)
    private val stage get() = File(home, "fast-payloads")
    private fun rows(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
    private fun slots(row: JSONObject) = rows(row.getJSONArray("slots")).sortedBy { it.getLong("slot") }
    private fun requireFast(ok: Boolean, reason: String) { if (!ok) throw FastUnsupported(reason) }
    private fun hex(a: ByteArray) = a.joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun unhex(s: String): ByteArray {
        require(s.matches(Regex("[0-9a-f]{32}"))) { "Invalid journal TOC slot" }
        return ByteArray(16) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
    private fun sha() = MessageDigest.getInstance("SHA-256")
    private fun length(pfd: ParcelFileDescriptor) = Os.fstat(pfd.fileDescriptor).st_size
    private fun open(uri: Uri): ParcelFileDescriptor =
        resolver.openFileDescriptor(uri, "rw") ?: error("Cannot open seekable RPF")
    private fun read(pfd: ParcelFileDescriptor, offset: Long, count: Int): ByteArray {
        val data = ByteArray(count)
        val b = ByteBuffer.wrap(data)
        var pos = offset
        while (b.hasRemaining()) {
            val n = Os.pread(pfd.fileDescriptor, b, pos)
            require(n > 0) { "Short read at $pos" }
            pos += n
        }
        return data
    }
    private fun write(pfd: ParcelFileDescriptor, offset: Long, data: ByteArray, count: Int = data.size) {
        val b = ByteBuffer.wrap(data, 0, count)
        var pos = offset
        while (b.hasRemaining()) {
            val n = Os.pwrite(pfd.fileDescriptor, b, pos)
            require(n > 0) { "Short write at $pos" }
            pos += n
        }
    }
    private fun updateRange(md: MessageDigest, pfd: ParcelFileDescriptor, start: Long, size: Long) {
        require(start >= 0 && size >= 0 && start <= length(pfd) && size <= length(pfd) - start)
        var pos = start
        val end = start + size
        val buffer = ByteArray(minOf(512 * 1024L, maxOf(1L, size)).toInt())
        while (pos < end) {
            val b = ByteBuffer.wrap(buffer, 0, minOf(buffer.size.toLong(), end - pos).toInt())
            val n = Os.pread(pfd.fileDescriptor, b, pos)
            require(n > 0) { "Short hash read" }
            md.update(buffer, 0, n)
            pos += n
        }
    }
    private fun hashRange(pfd: ParcelFileDescriptor, start: Long, size: Long): String =
        sha().let { updateRange(it, pfd, start, size); hex(it.digest()) }
    private fun hashFile(file: File): String {
        val md = sha()
        file.inputStream().use { input ->
            val b = ByteArray(512 * 1024)
            while (true) {
                val n = input.read(b)
                if (n < 0) break
                if (n > 0) md.update(b, 0, n)
            }
        }
        return hex(md.digest())
    }
    private fun payload(row: JSONObject): File {
        val name = row.getString("payload")
        require(name.matches(Regex("payload-[0-9]+\\.bin"))) { "Invalid fast payload filename" }
        return File(stage, name)
    }

    /** Hash immutable metadata, normalizing changed slots to the journaled originals. */
    private fun metadataHash(pfd: ParcelFileDescriptor, row: JSONObject): String {
        val end = row.getLong("metadataLength")
        var pos = 0L
        val md = sha()
        for (s in slots(row)) {
            val start = s.getLong("slot")
            require(start >= pos && start >= 16 && start % 16 == 0L && start + 16 <= end)
            updateRange(md, pfd, pos, start - pos)
            md.update(unhex(s.getString("old")))
            pos = start + 16
        }
        updateRange(md, pfd, pos, end - pos)
        return hex(md.digest())
    }

    private fun replacementFlags(file: File, entry: Rpf7Entry): Pair<Long, Long>? {
        val size = file.length()
        requireFast(size > 0, "Empty replacement")
        val head = ByteArray(minOf(16L, size).toInt())
        FileInputStream(file).use { input ->
            var done = 0
            while (done < head.size) {
                val n = input.read(head, done, head.size - done)
                require(n > 0)
                done += n
            }
        }
        val b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val isResource = head.size >= 4 && b.int == 0x37435352
        requireFast(isResource == (entry.kind == RpfEntryKind.RESOURCE), "Resource/binary mismatch")
        if (!isResource) return null
        requireFast(size in 16L until OivFastLayout.MAX_RESOURCE, "Large RSC7 resource needs rebuild")
        val version = b.int.toLong() and 0xFFFFFFFFL
        val sys = b.int.toLong() and 0xFFFFFFFFL
        val gfx = b.int.toLong() and 0xFFFFFFFFL
        requireFast(sys ushr 28 != 9L && gfx ushr 28 != 9L &&
            version == (((sys ushr 28) shl 4) or (gfx ushr 28)), "Resource header requires safe rebuild")
        return sys to gfx
    }

    /** Prepare one target. Only writes backups/staged payloads to private storage. */
    fun prepare(path: String, uri: Uri, actions: List<OivPackage.Action>,
                payloads: Map<OivPackage.Action, File>, select: (List<Rpf7Entry>, String) -> Rpf7Entry?): JSONObject {
        open(uri).use { pfd ->
            val originalLength = length(pfd)
            requireFast(originalLength in 16L..OivFastLayout.MAX_END, "Archive exceeds fast append limits")
            Os.lseek(pfd.fileDescriptor, 0, OsConstants.SEEK_SET)
            val archive = Rpf7Archive.parse(pfd, originalLength)
            val plan = undo.node()
            val records = JSONArray()
            val used = mutableSetOf<Int>()
            var cursor = originalLength
            for (action in actions) {
                requireFast(action.archives.size == 1, "Nested RPF needs rebuild")
                val entry = select(archive.entries, action.target) ?: throw FastUnsupported("New file needs rebuild")
                requireFast(entry.kind != RpfEntryKind.DIRECTORY && !entry.encrypted && entry.index > 0 &&
                    !entry.displayPath.endsWith(".rpf", true), "Unsupported fast target")
                require(used.add(entry.index)) { "Duplicate fast destination: ${entry.displayPath}" }
                val file = payloads.getValue(action)
                val flags = replacementFlags(file, entry)
                val start = OivFastLayout.align(cursor, Rpf7Writer.preservedAlignment(entry.dataOffset))
                requireFast(start <= OivFastLayout.MAX_END && file.length() <= OivFastLayout.MAX_END - start,
                    "Fast append would exceed RPF7 limit")
                val end = OivFastLayout.align(start + file.length(), 512)
                requireFast(end <= OivFastLayout.MAX_END, "Fast append would exceed RPF7 limit")
                val slot = 16L + entry.index.toLong() * 16
                val oldSize = if (entry.kind == RpfEntryKind.BINARY && entry.storedSize == 0L)
                    entry.uncompressedSize else entry.storedSize
                undo.capture(plan, pfd, entry, originalLength)
                records.put(JSONObject().put("path", entry.displayPath).put("slot", slot)
                    .put("old", hex(read(pfd, slot, 16)))
                    .put("new", hex(OivFastLayout.slot(entry.nameOffset, start, file.length(), flags)))
                    .put("oldOffset", entry.dataOffset).put("oldSize", oldSize)
                    .put("oldHash", hashRange(pfd, entry.dataOffset, oldSize))
                    .put("offset", start).put("size", file.length()).put("payload", file.name)
                    .put("sha256", hashFile(file)))
                cursor = end
            }
            require(records.length() > 0)
            val row = JSONObject().put("path", path).put("uri", uri.toString())
                .put("originalLength", originalLength).put("newLength", cursor)
                .put("metadataLength", 16L + archive.entryCount * 16 + archive.nameTableLength)
                .put("slots", records).put("undo", plan)
            row.put("metadataHash", metadataHash(pfd, row))
            row.put("tailHash", expectedTailHash(row))
            val exports = mutableListOf<OivBackupExport.Entry>()
            undo.exportEntries(plan, path, exports)
            return row
        }
    }

    private fun expectedTailHash(row: JSONObject): String {
        val md = sha()
        val zeros = ByteArray(64 * 1024)
        var cursor = row.getLong("originalLength")
        fun pad(end: Long) {
            require(end >= cursor)
            while (cursor < end) {
                val n = minOf(zeros.size.toLong(), end - cursor).toInt()
                md.update(zeros, 0, n); cursor += n
            }
        }
        for (s in slots(row).sortedBy { it.getLong("offset") }) {
            pad(s.getLong("offset"))
            val source = payload(s)
            require(source.length() == s.getLong("size"))
            source.inputStream().use { input ->
                val b = ByteArray(512 * 1024)
                while (true) {
                    val n = input.read(b)
                    if (n < 0) break
                    if (n > 0) { md.update(b, 0, n); cursor += n }
                }
            }
            require(cursor == s.getLong("offset") + s.getLong("size"))
        }
        pad(row.getLong("newLength"))
        return hex(md.digest())
    }

    /** Verify every byte of any partial append against staged payloads and zero gaps. */
    private fun verifyPartialTail(pfd: ParcelFileDescriptor, row: JSONObject) {
        val limit = length(pfd)
        var cursor = row.getLong("originalLength")
        fun zeros(end: Long) {
            while (cursor < minOf(end, limit)) {
                val n = minOf(64 * 1024L, minOf(end, limit) - cursor).toInt()
                require(read(pfd, cursor, n).all { it == 0.toByte() }) { "Unexpected appended padding" }
                cursor += n
            }
        }
        for (s in slots(row).sortedBy { it.getLong("offset") }) {
            if (cursor >= limit) return
            zeros(s.getLong("offset"))
            if (cursor >= limit) return
            val file = payload(s)
            require(file.isFile && file.length() == s.getLong("size") &&
                hashFile(file) == s.getString("sha256")) { "Recovery payload missing or changed" }
            val end = minOf(limit, s.getLong("offset") + s.getLong("size"))
            FileInputStream(file).use { input ->
                while (cursor < end) {
                    val n = minOf(64 * 1024L, end - cursor).toInt()
                    val b = ByteArray(n)
                    var got = 0
                    while (got < n) {
                        val k = input.read(b, got, n - got); require(k > 0); got += k
                    }
                    require(b.contentEquals(read(pfd, cursor, n))) { "Unexpected partial append" }
                    cursor += n
                }
            }
        }
        zeros(limit)
        require(cursor == limit)
    }

    private fun verify(pfd: ParcelFileDescriptor, row: JSONObject, phase: String) {
        val original = row.getLong("originalLength")
        val end = row.getLong("newLength")
        val current = length(pfd)
        require(original in 16L..OivFastLayout.MAX_END && end > original && end <= OivFastLayout.MAX_END)
        require(when (phase) {
            "pending" -> current in original..end
            "installed" -> current == end
            "before" -> current == original
            else -> current == original || current == end
        }) {
            "RPF length changed outside fast transaction"
        }
        require(metadataHash(pfd, row) == row.getString("metadataHash")) { "RPF metadata changed outside fast transaction" }
        for (s in slots(row)) {
            val old = unhex(s.getString("old"))
            val new = unhex(s.getString("new"))
            val actual = read(pfd, s.getLong("slot"), 16)
            val allowed = when {
                current == original || phase == "before" -> actual.contentEquals(old)
                phase == "active" || phase == "installed" -> actual.contentEquals(new)
                else -> actual.indices.all { actual[it] == old[it] || actual[it] == new[it] }
            }
            require(allowed) { "Unexpected TOC record: ${s.getString("path")}" }
            val oldOffset = s.getLong("oldOffset")
            val oldSize = s.getLong("oldSize")
            require(oldOffset in 0L..original && oldSize in 0L..(original - oldOffset))
            require(hashRange(pfd, oldOffset, oldSize) == s.getString("oldHash")) {
                "Original payload changed: ${s.getString("path")}"
            }
        }
        if (phase == "before") require(current == original)
        if (current == end) require(hashRange(pfd, original, end - original) == row.getString("tailHash")) {
            "Appended data changed outside fast transaction"
        } else if (current > original) verifyPartialTail(pfd, row)
    }

    fun preflight(row: JSONObject, phase: String) {
        open(Uri.parse(row.getString("uri"))).use { verify(it, row, phase) }
    }

    /** Journal is already durable. Append and sync before changing any TOC slot. */
    fun apply(row: JSONObject) {
        open(Uri.parse(row.getString("uri"))).use { pfd ->
            verify(pfd, row, "before")
            val buffer = ByteArray(512 * 1024)
            for (s in slots(row).sortedBy { it.getLong("offset") }) {
                val source = payload(s)
                require(source.length() == s.getLong("size") && hashFile(source) == s.getString("sha256"))
                var position = s.getLong("offset")
                FileInputStream(source).use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n > 0) { write(pfd, position, buffer, n); position += n }
                    }
                }
                require(position == s.getLong("offset") + s.getLong("size"))
            }
            Os.ftruncate(pfd.fileDescriptor, row.getLong("newLength"))
            Os.fsync(pfd.fileDescriptor)
            require(hashRange(pfd, row.getLong("originalLength"),
                row.getLong("newLength") - row.getLong("originalLength")) == row.getString("tailHash"))
            for (s in slots(row)) write(pfd, s.getLong("slot"), unhex(s.getString("new")))
            Os.fsync(pfd.fileDescriptor)
            verify(pfd, row, "installed")
            Rpf7Archive.parse(pfd, length(pfd))
        }
    }

    /** Restore metadata before trimming append, preserving every original payload. */
    fun restore(row: JSONObject, phase: String) {
        open(Uri.parse(row.getString("uri"))).use { pfd ->
            verify(pfd, row, phase)
            if (length(pfd) != row.getLong("originalLength")) {
                for (s in slots(row)) write(pfd, s.getLong("slot"), unhex(s.getString("old")))
                Os.fsync(pfd.fileDescriptor)
                Os.ftruncate(pfd.fileDescriptor, row.getLong("originalLength"))
                Os.fsync(pfd.fileDescriptor)
            }
            verify(pfd, row, "before")
            Rpf7Archive.parse(pfd, length(pfd))
        }
    }
}
