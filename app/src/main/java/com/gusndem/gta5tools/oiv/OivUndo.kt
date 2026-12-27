package com.gusndem.gta5tools.oiv

import android.os.ParcelFileDescriptor
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Inverse change tree. The retained payloads are extracted original entries, never OIV inputs. */
internal class OivUndo(private val home: File) {
    private var next = 0

    fun node(): JSONObject = JSONObject()
        .put("replacements", JSONArray()).put("deletions", JSONArray()).put("children", JSONArray())

    private fun safePath(path: String): String {
        require(OivPackage.path(path) == path) { "Unsafe backup path: $path" }
        return path
    }

    private fun rows(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }
    private fun strings(a: JSONArray): Set<String> = (0 until a.length()).map { safePath(a.getString(it)) }.toSet()
    private fun sha(md: MessageDigest): String = md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun hash(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(512 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) md.update(buffer, 0, n)
            }
        }
        return sha(md)
    }
    private fun entryHash(pfd: ParcelFileDescriptor, entry: Rpf7Entry, length: Long): String {
        val md = MessageDigest.getInstance("SHA-256")
        val sink = object : OutputStream() {
            override fun write(b: Int) { md.update(b.toByte()) }
            override fun write(b: ByteArray, off: Int, len: Int) { md.update(b, off, len) }
        }
        Rpf7Archive.extractEntry(pfd, entry, sink, length)
        return sha(md)
    }
    private fun file(row: JSONObject): File {
        val name = row.getString("file")
        require(name.matches(Regex("entry-[0-9]+\\.bin"))) { "Invalid entry backup name" }
        return File(home, name)
    }

    fun capture(node: JSONObject, pfd: ParcelFileDescriptor, entry: Rpf7Entry, length: Long) {
        require(entry.kind != RpfEntryKind.DIRECTORY && !entry.encrypted)
        val path = safePath(entry.displayPath)
        val backup = File(home, "entry-${next++}.bin")
        check(!backup.exists()) { "Backup filename already exists" }
        FileOutputStream(backup).use { out ->
            Rpf7Archive.extractEntry(pfd, entry, out, length)
            out.fd.sync()
        }
        node.getJSONArray("replacements").put(JSONObject()
            .put("path", path).put("file", backup.name).put("sha256", hash(backup))
            .put("kind", entry.kind.name).put("size", backup.length())
            .put("systemFlags", entry.systemFlags).put("graphicsFlags", entry.graphicsFlags))
    }

    fun child(parent: JSONObject, path: String): JSONObject {
        val undo = node()
        parent.getJSONArray("children").put(JSONObject().put("path", safePath(path)).put("undo", undo))
        return undo
    }

    /** Record files AND auto-created directories; never delete a pre-existing directory. */
    fun added(node: JSONObject, before: Rpf7Archive, after: Rpf7Archive, expectedFiles: Set<String>) {
        val original = before.entries.filter { it.index != 0 }.associateBy { it.displayPath }
        val installed = after.entries.filter { it.index != 0 }.associateBy { it.displayPath }
        require(original.size == before.entries.size - 1 && installed.size == after.entries.size - 1)
        require(original.all { (path, entry) -> installed[path]?.kind == entry.kind }) {
            "Install changed unexpected archive paths"
        }
        val extra = installed.keys - original.keys
        val newFiles = extra.filter { installed.getValue(it).kind != RpfEntryKind.DIRECTORY }.toSet()
        require(newFiles == expectedFiles) { "Install created unexpected files" }
        for (path in extra.sorted()) {
            if (installed.getValue(path).kind == RpfEntryKind.DIRECTORY) {
                require(newFiles.any { it.startsWith("$path/") }) { "Unexpected added directory: $path" }
            }
            node.getJSONArray("deletions").put(safePath(path))
        }
    }

    private fun exact(archive: Rpf7Archive, path: String): Rpf7Entry {
        val matches = archive.entries.filter { it.index != 0 && it.displayPath.equals(path, true) }
        require(matches.size == 1 && matches.single().displayPath == path) { "Missing or ambiguous restore path: $path" }
        return matches.single()
    }

    private fun verifyOriginal(pfd: ParcelFileDescriptor, entry: Rpf7Entry, length: Long, row: JSONObject) {
        require(!entry.encrypted && entry.kind.name == row.getString("kind") &&
            entry.systemFlags == row.getLong("systemFlags") && entry.graphicsFlags == row.getLong("graphicsFlags") &&
            entryHash(pfd, entry, length) == row.getString("sha256")) {
            "Restored entry content or flags differ: ${entry.displayPath}"
        }
    }

    /**
     * Rebuild an installed copy, recursively applying inverse changes.
     * No SAF target writes. Also verifies restored payloads and nested RPFs after rebuild.
     */
    fun rebuild(source: File, output: File, plan: JSONObject, work: File) {
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
            val archive = Rpf7Archive.parse(src, source.length())
            val originals = rows(plan.getJSONArray("replacements"))
            val children = rows(plan.getJSONArray("children"))
            val deletions = strings(plan.getJSONArray("deletions"))
            val replacements = linkedMapOf<String, File>()
            val nestedOutputs = mutableListOf<File>()
            try {
                for (row in originals) {
                    val path = safePath(row.getString("path"))
                    val current = exact(archive, path)
                    val backup = file(row)
                    require(!current.encrypted && current.kind.name == row.getString("kind") &&
                        backup.isFile && backup.length() == row.getLong("size") &&
                        hash(backup) == row.getString("sha256")) { "Invalid original backup: $path" }
                    require(replacements.put(path, backup) == null) { "Duplicate restore path: $path" }
                }
                for (path in deletions) exact(archive, path)
                for (row in children) {
                    val path = safePath(row.getString("path"))
                    val entry = exact(archive, path)
                    require(entry.kind == RpfEntryKind.BINARY && !entry.encrypted)
                    val inner = File.createTempFile("undo-inner-", ".rpf", work)
                    val result = File.createTempFile("undo-result-", ".rpf", work)
                    nestedOutputs.add(result)
                    try {
                        FileOutputStream(inner).use { Rpf7Archive.extractEntry(src, entry, it, source.length()) }
                        rebuild(inner, result, row.getJSONObject("undo"), work)
                        require(replacements.put(path, result) == null) { "Duplicate nested restore path: $path" }
                    } finally { inner.delete() }
                }
                require(replacements.keys.none { path -> deletions.any { path == it || path.startsWith("$it/") } })
                val expectedPaths = archive.entries.filter { it.index != 0 }.filterNot { entry ->
                    deletions.any { entry.displayPath == it || entry.displayPath.startsWith("$it/") }
                }.associate { it.displayPath to it.kind }
                ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                    Rpf7Writer.rebuild(src, archive, dst, replacements, emptyMap(), deletions)
                }
                ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY).use { dst ->
                    val restored = Rpf7Archive.parse(dst, output.length())
                    require(restored.encryptionTag == archive.encryptionTag &&
                        restored.entries.filter { it.index != 0 }.associate { it.displayPath to it.kind } == expectedPaths) {
                        "Restored archive path set differs"
                    }
                    for (row in originals) {
                        verifyOriginal(dst, exact(restored, row.getString("path")), output.length(), row)
                    }
                    for (row in children) {
                        val path = row.getString("path")
                        val entry = exact(restored, path)
                        require(entryHash(dst, entry, output.length()) == hash(replacements.getValue(path))) {
                            "Restored nested archive differs: $path"
                        }
                    }
                }
            } finally { nestedOutputs.forEach { it.delete() } }
        }
    }

    /** Use actual resolved paths inside each archive. Manifest maps every exported payload and deletion. */
    fun exportEntries(plan: JSONObject, prefix: String, result: MutableList<OivBackupExport.Entry>) {
        safePath(prefix)
        for (row in rows(plan.getJSONArray("replacements"))) {
            val path = safePath("$prefix/${row.getString("path")}")
            row.put("zip_path", "originals/$path")
            result.add(OivBackupExport.Entry(path, file(row), row.getString("sha256")))
        }
        for (row in rows(plan.getJSONArray("children"))) {
            exportEntries(row.getJSONObject("undo"), safePath("$prefix/${row.getString("path")}"), result)
        }
    }
}
