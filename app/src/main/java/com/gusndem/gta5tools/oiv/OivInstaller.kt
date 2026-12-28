package com.gusndem.gta5tools.oiv

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract as Docs
import com.gusndem.gta5tools.SafeUriWriter
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Stage all changes before committing any original. One active backup transaction at a time.
 * Does not depend on a particular game launcher or native overlay.
 */
class OivInstaller(private val resolver: ContentResolver, private val home: File) {
    private val journal = File(home, "transaction.json")
    val hasBackup: Boolean get() = journal.isFile
    private fun backupMode(): String = if (hasBackup) JSONObject(journal.readText()).optString("mode", "full") else ""
    val hasModifiedBackup: Boolean get() = runCatching { backupMode() in setOf("modified", "fast") }.getOrDefault(false)
    val hasFastBackup: Boolean get() = runCatching { backupMode() == "fast" }.getOrDefault(false)
    val hasNestedFastBackup: Boolean get() = runCatching {
        if (!hasFastBackup) false else {
            val targets = JSONObject(journal.readText()).getJSONArray("targets")
            (0 until targets.length()).any { i ->
                val slots = targets.getJSONObject(i).getJSONArray("slots")
                (0 until slots.length()).any { j -> slots.getJSONObject(j).optBoolean("nested", false) }
            }
        }
    }.getOrDefault(false)
    private data class Target(val path: String, val uri: Uri, val before: File, val after: File,
                              val beforeHash: String, val afterHash: String,
                              val undo: JSONObject? = null, val restoredHash: String? = null)

    private fun key(s: String) = s.lowercase(Locale.ROOT)
    private fun androidPath(s: String) = s.split('/').joinToString("/") {
        if (it.equals("x64", true)) "android" else it
    }

    internal fun selectEntry(entries: List<Rpf7Entry>, path: String): Rpf7Entry? {
        fun find(p: String): Rpf7Entry? {
            val matching = entries.filter { it.index != 0 && it.displayPath.equals(p, true) }
            require(matching.size <= 1) { "Ambiguous archive path: $p" }
            return matching.singleOrNull()
        }
        return find(path) ?: find(androidPath(path))
    }

    internal fun resolvedLeafPath(entries: List<Rpf7Entry>, action: OivPackage.Action,
                                  existing: Rpf7Entry?): String {
        var path = existing?.displayPath ?: action.target
        val parent = action.target.substringBeforeLast('/', "")
        if (existing == null && parent.isNotEmpty()) {
            val actualParent = selectEntry(entries, parent)
            if (actualParent != null) {
                require(actualParent.kind == RpfEntryKind.DIRECTORY) { "Parent not a directory: $parent" }
                path = actualParent.displayPath + "/" + action.target.substringAfterLast('/')
            } else if (parent.split('/').any { it.equals("x64", true) }) {
                error("Missing platform folder: $parent")
            }
        }
        return path
    }

    // Resolve every directory segment in the selected SAF tree. No basename fallback.
    private fun targetUri(tree: Uri, path: String): Uri {
        var id = Docs.getTreeDocumentId(tree)
        val segments = path.split('/')
        for ((index, segment) in segments.withIndex()) {
            val children = Docs.buildChildDocumentsUriUsingTree(tree, id)
            val rows = mutableListOf<Triple<String, String, String>>()
            resolver.query(children, arrayOf(Docs.Document.COLUMN_DOCUMENT_ID,
                Docs.Document.COLUMN_DISPLAY_NAME, Docs.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                while (c.moveToNext()) rows.add(Triple(c.getString(0), c.getString(1), c.getString(2)))
            } ?: error("Cannot read game folder")
            val exact = rows.filter { it.second.equals(segment, true) }
            val match = if (exact.isNotEmpty()) exact else if (segment.equals("x64", true))
                rows.filter { it.second.equals("android", true) } else emptyList()
            require(match.size == 1) { "Missing or ambiguous target: $path ($segment)" }
            val found = match.single()
            require((found.third == Docs.Document.MIME_TYPE_DIR) == (index < segments.lastIndex)) {
                "Unexpected file/folder type: $path"
            }
            id = found.first
        }
        return Docs.buildDocumentUriUsingTree(tree, id)
    }

    /** Stack coordinator resolves the exact SAF documents and verifies the latest owner. */
    internal fun resolveArchiveUris(pack: OivPackage, tree: Uri): Map<String, Uri> =
        pack.actions.map { it.archives.first() }.distinct().associateWith { targetUri(tree, it) }

    internal fun verifyInstalledTarget(row: JSONObject) {
        val state = JSONObject(journal.readText())
        if (state.optString("mode") == "fast") {
            require(state.optString("phase") == "active") { "Fast transaction needs recovery first" }
            OivFastAppend(resolver, home).preflight(row, "installed")
        } else {
            require(digest(Uri.parse(row.getString("uri"))) == row.getString("after")) {
                "Installed archive changed outside OIV Installer: ${row.getString("path")}"
            }
        }
    }

    private fun digest(input: InputStream): String = input.use {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(512 * 1024)
        while (true) {
            val n = it.read(buf)
            if (n == -1) break
            if (n > 0) md.update(buf, 0, n)
        }
        md.digest().joinToString("") { b -> "%02x".format(b.toInt() and 255) }
    }
    private fun digest(file: File) = digest(file.inputStream())
    private fun digest(uri: Uri) = digest(resolver.openInputStream(uri) ?: error("Cannot read target"))

    private fun copyOriginal(uri: Uri, dst: File) {
        val input = resolver.openInputStream(uri) ?: error("Cannot read archive $uri")
        input.use { src ->
            FileOutputStream(dst).use { out ->
                OivPackage.copyBounded(src, out, OivPackage.MAX_PAYLOAD)
                out.fd.sync()
            }
        }
        require(dst.length() >= 16 && digest(dst) == digest(uri)) { "Original backup verification failed" }
    }

    internal fun rebuild(source: File, output: File, actions: List<OivPackage.Action>, level: Int,
                        payloads: Map<OivPackage.Action, File>, work: File,
                        undoEngine: OivUndo? = null, undoPlan: JSONObject? = null) {
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
            val archive = Rpf7Archive.parse(src, source.length())
            val replacements = linkedMapOf<String, File>()
            val additions = linkedMapOf<String, File>()
            val used = mutableSetOf<String>()
            for (action in actions.filter { it.archives.size == level + 1 }) {
                val existing = selectEntry(archive.entries, action.target)
                val path = resolvedLeafPath(archive.entries, action, existing)
                require(used.add(key(path))) { "Conflicting destinations: $path" }
                val file = payloads.getValue(action)
                if (existing != null) {
                    require(existing.kind != RpfEntryKind.DIRECTORY && !existing.encrypted) {
                        "Unsupported encrypted or directory target: $path"
                    }
                    require((existing.kind == RpfEntryKind.RESOURCE) == SafeUriWriter.verifyRsc7FileHeader(file)) {
                        "Resource/binary type mismatch: $path"
                    }
                    if (undoPlan != null) undoEngine!!.capture(undoPlan, src, existing, source.length())
                    replacements[path] = file
                } else {
                    require(action.add) { "Replace target not found: ${action.destination()}" }
                    val ext = key(path.substringAfterLast('.', ""))
                    val resource = SafeUriWriter.verifyRsc7FileHeader(file)
                    require(!resource || ext in setOf("ydd", "ytd", "ymt", "yft")) {
                        "New resource type not yet supported by writer: $path"
                    }
                    additions[path] = file
                }
            }
            val nested = actions.filter { it.archives.size > level + 1 }
                .groupBy { action ->
                    val path = action.archives[level + 1]
                    val entry = selectEntry(archive.entries, path) ?: error("Nested RPF not found: $path")
                    require(entry.kind == RpfEntryKind.BINARY && !entry.encrypted) { "Unreadable nested RPF: $path" }
                    entry
                }
            for ((entry, items) in nested) {
                require(used.add(key(entry.displayPath))) { "Conflicting nested target: ${entry.displayPath}" }
                val inner = File.createTempFile("inner-", ".rpf", work)
                val result = File.createTempFile("rebuilt-", ".rpf", work)
                FileOutputStream(inner).use { Rpf7Archive.extractEntry(src, entry, it, source.length()) }
                val childPlan = undoPlan?.let { undoEngine!!.child(it, entry.displayPath) }
                rebuild(inner, result, items, level + 1, payloads, work, undoEngine, childPlan)
                replacements[entry.displayPath] = result
                inner.delete()
            }
            ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                Rpf7Writer.rebuild(src, archive, dst, replacements, additions, emptySet())
            }
            ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_ONLY).use { dst ->
                val checked = Rpf7Archive.parse(dst, output.length())
                if (undoPlan != null) undoEngine!!.added(undoPlan, archive, checked, additions.keys)
                for (path in replacements.keys + additions.keys) {
                    require(checked.entries.any { it.displayPath == path && it.kind != RpfEntryKind.DIRECTORY }) {
                        "Rebuild missing entry: $path"
                    }
                }
            }
        }
    }

    /** Atomic journal switch; pending lightweight installs retain a full rollback. */
    private fun writeJournal(state: JSONObject) {
        val tmp = File(home, "transaction.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(state.toString().toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        android.system.Os.rename(tmp.absolutePath, journal.absolutePath)
        // Open the app-private directory read-only; Android's public SDK does not expose O_DIRECTORY.
        val dir = android.system.Os.open(home.absolutePath, android.system.OsConstants.O_RDONLY, 0)
        try { android.system.Os.fsync(dir) } finally { android.system.Os.close(dir) }
        // The per-package backup directory itself must also survive a crash.
        home.parentFile?.let { parent ->
            val parentFd = android.system.Os.open(parent.absolutePath, android.system.OsConstants.O_RDONLY, 0)
            try { android.system.Os.fsync(parentFd) } finally { android.system.Os.close(parentFd) }
        }
    }

    fun install(packageFile: File, tree: Uri, onProgress: (String) -> Unit): Int =
        install(packageFile, tree, false, onProgress)

    /**
     * Fast is opt-in. Fallback is allowed only before a durable fast journal exists;
     * after touching an archive, recovery must finish or leave the journal intact.
     */
    @Synchronized
    fun installFast(packageFile: File, tree: Uri, onProgress: (String) -> Unit,
                    fallbackModifiedOnly: Boolean = true): Int {
        require(!hasBackup) { "Restore the existing backup before another install." }
        val pack = OivPackage.read(packageFile)
        require(pack.actions.isNotEmpty() && pack.unsupported.isEmpty()) { "Package contains unsupported operations" }
        if (home.exists()) require(home.deleteRecursively()) { "Cannot clean previous staging" }
        require(home.mkdirs())
        val stage = File(home, "fast-payloads").apply { require(mkdirs()) }
        val fast = OivFastAppend(resolver, home)
        val array = JSONArray()
        val state = JSONObject().put("title", pack.title).put("mode", "fast")
            .put("phase", "pending").put("targets", array)
        try {
            ZipFile(packageFile).use { zip ->
                val payloads = pack.actions.withIndex().associate { (index, action) ->
                    action to File(stage, "payload-$index.bin").also {
                        OivPackage.extract(zip, action, it)
                        java.io.RandomAccessFile(it, "rw").use { staged -> staged.fd.sync() }
                    }
                }
                for ((uri, items) in pack.actions.groupBy { targetUri(tree, it.archives.first()) }) {
                    val path = items.first().archives.first()
                    onProgress("Fast planning: $path")
                    array.put(fast.prepare(path, uri, items, payloads,
                        nestedRebuild = { inner, result, actions, work, undo, plan ->
                            onProgress("Rebuilding nested RPF: ${actions.first().archives[1]}")
                            rebuild(inner, result, actions, 1, payloads, work, undo, plan)
                        },
                        select = ::selectEntry))
                }
            }
            val rows = (0 until array.length()).map { array.getJSONObject(it) }
            for (row in rows) fast.preflight(row, "before")
            val stageDir = android.system.Os.open(stage.absolutePath, android.system.OsConstants.O_RDONLY, 0)
            try { android.system.Os.fsync(stageDir) } finally { android.system.Os.close(stageDir) }
            writeJournal(state)
            for (row in rows) {
                onProgress("Fast appending: ${row.getString("path")}")
                fast.apply(row)
            }
            for (row in rows) fast.preflight(row, "installed")
            writeJournal(state.put("phase", "active"))
            // Only pending transactions need replacement payloads to verify an incomplete tail.
            stage.deleteRecursively()
            return pack.actions.size
        } catch (unsupported: FastUnsupported) {
            if (hasBackup) throw unsupported
            require(home.deleteRecursively()) { "Cannot clean fast staging" }
            val fallback = if (fallbackModifiedOnly) "file-only" else "full archive"
            onProgress("Fast unavailable (${unsupported.message}); using safe $fallback rebuild")
            return install(packageFile, tree, fallbackModifiedOnly, onProgress)
        } catch (failure: Exception) {
            if (hasBackup) {
                try { restore(onProgress) }
                catch (recovery: Exception) {
                    failure.addSuppressed(recovery)
                    throw IllegalStateException("Fast install interrupted; recovery journal retained: ${recovery.message}", failure)
                }
            } else home.deleteRecursively()
            throw failure
        }
    }

    /** No original writes until every archive is staged, parsed, and backed up. */
    @Synchronized
    fun install(packageFile: File, tree: Uri, modifiedOnly: Boolean, onProgress: (String) -> Unit): Int {
        require(!hasBackup) { "Restore the existing backup before another install." }
        val pack = OivPackage.read(packageFile)
        require(pack.actions.isNotEmpty() && pack.unsupported.isEmpty()) { "Package contains unsupported operations" }
        // A previous interrupted staging without journal never changed an original.
        if (home.exists()) require(home.deleteRecursively()) { "Cannot clean previous staging" }
        require(home.mkdirs()) { "Cannot create backup folder" }
        val work = File(home, "working").apply { mkdirs() }
        val targets = mutableListOf<Target>()
        val undoEngine = if (modifiedOnly) OivUndo(home) else null
        try {
            ZipFile(packageFile).use { zip ->
                val payloads = pack.actions.associateWith { action ->
                    File.createTempFile("payload-", ".bin", work).also { OivPackage.extract(zip, action, it) }
                }
                val groups = pack.actions.groupBy { action -> targetUri(tree, action.archives.first()) }
                for ((index, group) in groups.entries.withIndex()) {
                    val (uri, items) = group
                    val path = items.first().archives.first()
                    onProgress("Staging $path (${index + 1}/${groups.size})")
                    val before = File(home, "original-$index.rpf")
                    val after = File(home, "installed-$index.rpf")
                    copyOriginal(uri, before)
                    val undoPlan = undoEngine?.node()
                    rebuild(before, after, items, 0, payloads, work, undoEngine, undoPlan)
                    // Prove the inverse against the actual staged installation before any game write.
                    val restoredHash = if (undoPlan != null) {
                        onProgress("Testing file-only restore: $path")
                        val probe = File.createTempFile("undo-probe-", ".rpf", work)
                        try {
                            val exportEntries = mutableListOf<OivBackupExport.Entry>()
                            val engine = requireNotNull(undoEngine)
                            engine.exportEntries(undoPlan, path, exportEntries)
                            require(exportEntries.map { key(it.path) }.toSet().size == exportEntries.size) {
                                "Ambiguous exported backup paths"
                            }
                            engine.rebuild(after, probe, undoPlan, work)
                            digest(probe)
                        } finally { probe.delete() }
                    } else null
                    targets.add(Target(path, uri, before, after, digest(before), digest(after), undoPlan, restoredHash))
                }
            }
            // Recheck all original hashes before journaling and before each write.
            for (t in targets) require(digest(t.uri) == t.beforeHash) { "Target changed: ${t.path}" }
            val array = JSONArray()
            for (t in targets) array.put(JSONObject()
                .put("path", t.path).put("uri", t.uri.toString()).put("backup", t.before.name)
                .put("before", t.beforeHash).put("after", t.afterHash))
            val state = JSONObject().put("title", pack.title).put("mode", "full").put("targets", array)
            // Pending installs always use full-archive recovery, including after a process restart.
            writeJournal(state)
            for (t in targets) {
                require(digest(t.uri) == t.beforeHash) { "Target changed: ${t.path}" }
                onProgress("Installing ${t.path}")
                SafeUriWriter.writeFileInPlaceVerified(resolver, t.uri, t.after)
            }
            if (modifiedOnly) {
                for (t in targets) require(digest(t.uri) == t.afterHash) { "Target changed after install: ${t.path}" }
                // Publish the tested inverse atomically before deleting ANY full original backup.
                for (i in targets.indices) {
                    val target = targets[i]
                    array.getJSONObject(i).put("undo", requireNotNull(target.undo))
                        .put("restored", requireNotNull(target.restoredHash))
                }
                writeJournal(state.put("mode", "modified"))
                targets.forEach { it.before.delete() }
            }
            targets.forEach { it.after.delete() }
            return pack.actions.size
        } catch (failure: Exception) {
            if (hasBackup) {
                try { restore(onProgress) }
                catch (recovery: Exception) { failure.addSuppressed(recovery)
                    throw IllegalStateException("Install interrupted; backup retained at ${home.absolutePath}: ${recovery.message}", failure)
                }
            } else home.deleteRecursively()
            throw failure
        } finally {
            work.deleteRecursively()
        }
    }

    /** Export an independent ZIP to a newly created SAF document. Never consumes the backup. */
    @Synchronized
    fun exportBackup(destination: Uri, onProgress: (String) -> Unit): Int {
        require(hasBackup) { "No OIV backup to export" }
        val state = JSONObject(journal.readText())
        val arr = state.getJSONArray("targets")
        val rows = (0 until arr.length()).map { arr.getJSONObject(it) }
        require(rows.isNotEmpty()) { "No original backups" }
        val mode = state.optString("mode", "full")
        val modified = mode == "modified" || mode == "fast"
        val entries = mutableListOf<OivBackupExport.Entry>()
        val manifestRows = JSONArray()
        for (row in rows) {
            require(Uri.parse(row.getString("uri")) != destination) { "Choose a new backup ZIP, not a game archive" }
            val path = row.getString("path")
            if (modified) {
                val plan = row.getJSONObject("undo")
                OivUndo(home).exportEntries(plan, path, entries)
                val manifestRow = JSONObject().put("path", path).put("undo", plan)
                if (mode == "fast") {
                    manifestRow.put("originalLength", row.getLong("originalLength"))
                        .put("newLength", row.getLong("newLength")).put("metadataHash", row.getString("metadataHash"))
                        .put("tailHash", row.getString("tailHash"))
                    val records = JSONArray()
                    val source = row.getJSONArray("slots")
                    for (i in 0 until source.length()) {
                        val record = JSONObject(source.getJSONObject(i).toString())
                        record.remove("payload")
                        records.put(record)
                    }
                    manifestRow.put("slots", records)
                } else manifestRow.put("before", row.getString("before"))
                    .put("after", row.getString("after")).put("restored", row.getString("restored"))
                manifestRows.put(manifestRow)
            } else {
                val name = row.getString("backup")
                require(name.matches(Regex("original-[0-9]+\\.rpf"))) { "Invalid original backup name" }
                entries.add(OivBackupExport.Entry(path, File(home, name), row.getString("before")))
            }
        }
        try {
            val output = resolver.openOutputStream(destination, "wt") ?: error("Cannot create backup ZIP")
            val expected = if (modified) {
                val manifest = JSONObject().put("format", 1).put("mode", mode)
                    .put("targets", manifestRows)
                if (mode == "fast") manifest.put("phase", state.getString("phase"))
                OivBackupExport.writeModified(output, entries, manifest.toString()) { message -> onProgress(message) }
            } else OivBackupExport.write(output, entries) { message -> onProgress(message) }
            onProgress("Verifying exported ZIP (SHA-256)")
            require(digest(destination) == expected) { "Exported ZIP verification failed" }
            return entries.size
        } catch (failure: Exception) {
            throw IllegalStateException("Export failed; delete the incomplete ZIP and retry. Internal backup retained. ${failure.message}", failure)
        }
    }

    /**
     * Restore only from the exact known installed state. All inverse outputs must match
     * their pre-install test hashes before ANY target is written. Retries accept already
     * restored archives as well as untouched originals.
     */
    private fun restoreModified(rows: List<JSONObject>, onProgress: (String) -> Unit) {
        val work = File(home, "restore-working").apply { mkdirs() }
        val undo = OivUndo(home)
        val staged = mutableListOf<Triple<JSONObject, Uri, File>>()
        try {
            for ((index, row) in rows.withIndex()) {
                val uri = Uri.parse(row.getString("uri"))
                val current = digest(uri)
                val before = row.getString("before")
                val restored = row.getString("restored")
                if (current == before || current == restored) continue
                require(current == row.getString("after")) {
                    "Target changed by another tool: ${row.getString("path")}. Backup retained."
                }
                onProgress("Preparing file-only restore: ${row.getString("path")}")
                val source = File.createTempFile("undo-source-", ".rpf", work)
                // Keep the writer's emergency recovery files OUTSIDE the disposable work directory.
                val output = File(home, "restore-output-$index.rpf")
                try {
                    copyOriginal(uri, source)
                    require(digest(source) == row.getString("after")) { "Target changed during restore staging" }
                    undo.rebuild(source, output, row.getJSONObject("undo"), work)
                    require(digest(output) == restored) { "Inverse does not match the tested restore result" }
                    staged.add(Triple(row, uri, output))
                } finally { source.delete() }
            }
            // Check skipped and staged targets together before the first write.
            for (row in rows) {
                val current = digest(Uri.parse(row.getString("uri")))
                require(current == row.getString("before") || current == row.getString("after") ||
                    current == row.getString("restored")) { "Target changed during restore staging" }
            }
            for ((row, uri, output) in staged.asReversed()) {
                require(digest(uri) == row.getString("after")) { "Target changed during restore" }
                onProgress("Restoring modified entries: ${row.getString("path")}")
                SafeUriWriter.writeFileInPlaceVerified(resolver, uri, output)
                require(digest(uri) == row.getString("restored")) { "Restore verify failed" }
            }
            for (row in rows) {
                val current = digest(Uri.parse(row.getString("uri")))
                require(current == row.getString("before") || current == row.getString("restored")) {
                    "Target changed before restore completed; backup retained"
                }
            }
        } finally { work.deleteRecursively() }
    }

    /** Refuse to overwrite later edits. An interrupted install is also recoverable here. */
    @Synchronized
    fun restore(onProgress: (String) -> Unit) {
        require(hasBackup) { "No OIV backup to restore" }
        val state = JSONObject(journal.readText())
        val arr = state.getJSONArray("targets")
        val rows = (0 until arr.length()).map { arr.getJSONObject(it) }
        require(rows.isNotEmpty()) { "Invalid backup journal" }
        if (state.optString("mode") == "fast") {
            val fast = OivFastAppend(resolver, home)
            var phase = state.getString("phase")
            require(phase in setOf("pending", "active", "restoring"))
            for (row in rows) fast.preflight(row, phase)
            if (phase == "active") {
                writeJournal(state.put("phase", "restoring"))
                phase = "restoring"
            }
            for (row in rows.asReversed()) {
                onProgress("Fast restore: ${row.getString("path")}")
                fast.restore(row, phase)
            }
            for (row in rows) fast.preflight(row, "before")
            require(journal.delete()) { "Restore complete, but could not remove fast journal" }
            home.deleteRecursively()
            return
        }
        if (state.optString("mode") == "modified") {
            restoreModified(rows, onProgress)
            require(journal.delete()) { "Restore complete, but could not remove backup journal" }
            home.deleteRecursively()
            return
        }
        for (row in rows) {
            val file = File(home, row.getString("backup"))
            require(file.isFile && digest(file) == row.getString("before")) { "Backup verification failed" }
            val current = digest(Uri.parse(row.getString("uri")))
            require(current == row.getString("before") || current == row.getString("after")) {
                "Target changed by another tool: ${row.getString("path")}. Backup retained at ${home.absolutePath}"
            }
        }
        for (row in rows.asReversed()) {
            val uri = Uri.parse(row.getString("uri"))
            if (digest(uri) == row.getString("before")) continue
            require(digest(uri) == row.getString("after")) { "Target changed during restore" }
            onProgress("Restoring ${row.getString("path")}")
            SafeUriWriter.writeFileInPlaceVerified(resolver, uri, File(home, row.getString("backup")))
        }
        require(journal.delete()) { "Restore complete, but could not remove backup journal" }
        home.deleteRecursively()
    }
}
