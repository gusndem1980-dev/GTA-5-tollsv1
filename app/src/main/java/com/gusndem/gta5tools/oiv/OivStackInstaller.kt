package com.gusndem.gta5tools.oiv

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract as Docs
import android.system.Os
import android.system.OsConstants
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

/**
 * One durable transaction per package. The only writable/restoreable layer is the newest.
 * Legacy backup is read in place as the oldest layer, never migrated or overwritten.
 */
internal class OivStackInstaller(
    private val resolver: ContentResolver,
    private val root: File,
    private val legacyHome: File,
    private val cacheDir: File
) {
    companion object {
        private val lock = Any()
        private val idPattern = Regex("txn-[0-9]{20}-[a-f0-9-]{36}")
    }

    data class Change(val kind: OivConflictPolicy.Kind, val destination: String)
    data class Item(val id: String, val title: String, val mode: String,
                    val active: Boolean, val readable: Boolean, val archivePaths: Set<String>,
                    val actionCount: Int, val installedAt: Long?, val backupBytes: Long?,
                    val changes: List<Change>?)
    data class InstallResult(val count: Int, val mode: String, val overlaps: Int,
                             val possibleConflicts: Int, val forcedFull: Boolean,
                             val historyWarning: String?)
    data class RestoreResult(val title: String, val mode: String, val historyWarning: String?)
    data class RestoreAllResult(val outcome: OivManagerPolicy.BatchOutcome, val failedTitle: String?,
                                val historyWarnings: List<String>)
    data class PermanentItem(val id: String, val title: String, val mode: String, val at: Long,
                             val rootName: String?, val cleanupPending: Boolean, val remainingBytes: Long?)
    data class PermanentResult(val title: String, val releasedBytes: Long?, val cleanupPending: Boolean,
                               val warnings: List<String>)
    data class ManagerSnapshot(val items: List<Item>, val history: OivManagerHistory.Snapshot,
                               val permanent: List<PermanentItem>)

    private val managerHistory = OivManagerHistory(root)

    private data class Record(val id: String, val dir: File?, val engine: OivInstaller,
                              val journal: JSONObject?, val meta: JSONObject?, val active: Boolean) {
        fun targets(): List<JSONObject> {
            val array = requireNotNull(journal) { "Unreadable OIV journal" }.getJSONArray("targets")
            require(array.length() > 0) { "Empty OIV journal" }
            return (0 until array.length()).map { array.getJSONObject(it) }
        }
        fun title(): String = journal?.optString("title")?.takeIf { it.isNotBlank() }
            ?: meta?.optString("title")?.takeIf { it.isNotBlank() } ?: id
        fun mode(): String = when {
            engine.hasNestedFastBackup -> "fast-nested"
            engine.hasFastBackup -> "fast"
            engine.hasModifiedBackup -> "modified"
            journal != null -> "full"
            else -> "unknown"
        }
    }

    private data class PermanentRecord(val id: String, val dir: File, val meta: JSONObject,
                                       val legacy: Boolean) {
        fun title(): String = meta.optString("title", id)
        fun mode(): String = meta.optString("mode", "unknown")
        fun remainingFiles(): List<File> = if (legacy) {
            requireNotNull(dir.listFiles()) { "Cannot read remaining backup files" }
                .filter { it.name != "entry.json" }
        } else listOf(File(dir, "backup")).filter { it.exists() }
    }

    private fun validPermanent(meta: JSONObject?): Boolean =
        meta != null && meta.optString("state") == "permanent" &&
            meta.optInt("permanentVersion") == 1 && meta.optLong("permanentAt", 0L) > 0L

    private fun readJson(file: File): JSONObject? =
        if (!file.isFile) null else runCatching { JSONObject(file.readText()) }.getOrNull()

    private fun validActive(journal: JSONObject?): Boolean =
        journal != null && runCatching {
            val targets = journal.getJSONArray("targets")
            targets.length() > 0 && when (journal.optString("mode", "full")) {
                "fast" -> journal.optString("phase") == "active"
                "full", "modified" -> true
                else -> false
            }
        }.getOrDefault(false)

    private fun directories(): List<File> =
        if (!root.exists()) emptyList() else requireNotNull(root.listFiles()) { "Cannot read OIV stack" }
            .filter { it.isDirectory && idPattern.matches(it.name) }.sortedBy { it.name }

    /** A missing journal after staging/restore is safe to ignore; an active missing journal is not. */
    private fun records(): List<Record> = buildList {
        val legacyJournal = File(legacyHome, "transaction.json")
        if (legacyJournal.isFile && !validPermanent(readJson(File(legacyHome, "entry.json")))) {
            val j = readJson(legacyJournal)
            // Old safe-mode installs have no durable completion marker. Recover them first.
            val active = validActive(j) && j?.optString("mode") == "fast"
            add(Record("legacy", null, OivInstaller(resolver, legacyHome), j, null, active))
        }
        for (dir in directories()) {
            val metaFile = File(dir, "entry.json")
            val home = File(dir, "backup")
            val journalFile = File(home, "transaction.json")
            val meta = readJson(metaFile)
            // Once an explicit permanent marker is durable this is no longer a restore layer,
            // even if the process stopped before cleaning its private backup payload.
            if (validPermanent(meta)) continue
            val j = readJson(journalFile)
            val phase = meta?.optString("state") ?: ""
            if (!journalFile.exists() && (phase == "installing" || phase == "restoring" ||
                    (!metaFile.exists() && !home.exists()))) continue
            val active = phase == "active" && validActive(j)
            add(Record(dir.name, dir, OivInstaller(resolver, home), j, meta, active))
        }
    }

    private fun item(record: Record): Item {
        val paths = runCatching { record.targets().map { it.getString("path") }.toSet() }
            .getOrDefault(emptySet())
        val changes = runCatching {
            val array = record.meta?.optJSONArray("changes") ?: return@runCatching null
            (0 until array.length()).map { i ->
                val change = array.getJSONObject(i)
                val kind = OivConflictPolicy.Kind.valueOf(change.getString("kind"))
                require(kind != OivConflictPolicy.Kind.BLOCKED)
                Change(kind, change.getString("destination"))
            }
        }.getOrNull()
        val bytes = runCatching { OivManagerPolicy.retainedBytes(record.dir ?: legacyHome) }.getOrNull()
        return Item(record.id, record.title(), record.mode(), record.active,
            record.journal != null && paths.isNotEmpty(), paths, record.meta?.optInt("actionCount", 0) ?: 0,
            record.meta?.optLong("installedAt", 0L)?.takeIf { it > 0 }, bytes, changes)
    }

    private fun permanentRecords(): List<PermanentRecord> = buildList {
        val legacy = readJson(File(legacyHome, "entry.json"))
        if (validPermanent(legacy)) add(PermanentRecord("legacy", legacyHome, requireNotNull(legacy), true))
        for (dir in directories()) {
            val meta = readJson(File(dir, "entry.json"))
            if (validPermanent(meta)) add(PermanentRecord(dir.name, dir, requireNotNull(meta), false))
        }
    }

    private fun remainingBytes(record: PermanentRecord): Long? = runCatching {
        OivManagerPolicy.totalBytes(record.remainingFiles().map(OivManagerPolicy::retainedBytes))
    }.getOrNull()

    private fun permanentItem(record: PermanentRecord): PermanentItem {
        val pending = runCatching { record.remainingFiles().isNotEmpty() }.getOrDefault(true)
        val rootName = record.meta.optString("root").takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it).lastPathSegment }.getOrNull() }
        return PermanentItem(record.id, record.title(), record.mode(), record.meta.getLong("permanentAt"),
            rootName, pending, remainingBytes(record))
    }

    fun managerSnapshot(): ManagerSnapshot = synchronized(lock) {
        ManagerSnapshot(records().map(::item), managerHistory.snapshot(),
            permanentRecords().map(::permanentItem).sortedByDescending { it.at })
    }

    private fun syncDirectory(dir: File) {
        val fd = Os.open(dir.absolutePath, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }

    private fun writeMeta(dir: File, meta: JSONObject) {
        val tmp = File(dir, "entry.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(meta.toString().toByteArray(Charsets.UTF_8)); out.fd.sync()
        }
        Os.rename(tmp.absolutePath, File(dir, "entry.json").absolutePath)
        syncDirectory(dir)
    }

    private fun treeKey(uri: Uri): String = "${uri.authority}\u0000${Docs.getTreeDocumentId(uri)}"
    private fun documentKey(uri: Uri): String = "${uri.authority}\u0000${Docs.getDocumentId(uri)}"
    private fun key(row: JSONObject): String = documentKey(Uri.parse(row.getString("uri")))

    private fun checkRoot(tree: Uri, entries: List<Record>) {
        val requested = treeKey(tree)
        for (entry in entries) {
            require(entry.journal != null) { "Unreadable backup journal; recover it before installing" }
            for (row in entry.targets()) {
                require(treeKey(Uri.parse(row.getString("uri"))) == requested) {
                    "Use the same game root as the installed OIV packages"
                }
            }
        }
    }

    fun validateRoot(tree: Uri) = synchronized(lock) { checkRoot(tree, records()) }

    private fun actionKey(action: OivPackage.Action, archive: Uri): String =
        OivConflictPolicy.key(documentKey(archive), action.archives.drop(1) + action.target, true)

    private fun history(entry: Record): OivConflictPolicy.History {
        fun keys(name: String): Set<String>? {
            val array = entry.meta?.optJSONArray(name) ?: return null
            return (0 until array.length()).map { array.getString(it) }.toSet().takeIf { it.isNotEmpty() }
        }
        return OivConflictPolicy.History(entry.id, entry.title(), entry.targets().map(::key).toSet(),
            keys("resolvedActionKeys"), keys("actionKeys"))
    }

    private fun inspectLocked(pack: OivPackage, resolved: Map<String, Uri>, prior: List<Record>,
                              onProgress: (String) -> Unit): OivConflictPolicy.Inspection {
        val scanEngine = OivInstaller(resolver, legacyHome)
        val scanner = OivTargetScanner(scanEngine, cacheDir)
        val targets = pack.actions.withIndex().groupBy { documentKey(resolved.getValue(it.value.archives.first())) }
            .flatMap { (archive, items) ->
                val path = items.first().value.archives.first()
                val uri = resolved.getValue(path)
                onProgress("Checking targets: $path")
                val pfd = resolver.openFileDescriptor(uri, "r") ?: error("Cannot read archive: $path")
                pfd.use { scanner.scan(it, Os.fstat(it.fileDescriptor).st_size, archive, items) }
            }.sortedBy { it.index }
        require(targets.size == pack.actions.size) { "Incomplete target inspection" }
        return OivConflictPolicy.inspect(targets, prior.map(::history))
    }

    /** Explicit, read-only inspection. No original writes and no backup transaction. */
    fun inspect(packageFile: File, tree: Uri, onProgress: (String) -> Unit): OivConflictPolicy.Inspection =
        synchronized(lock) {
            val prior = records()
            require(prior.all { it.active }) { "Recover the pending backup first" }
            checkRoot(tree, prior)
            val pack = OivPackage.read(packageFile)
            require(pack.actions.isNotEmpty() && pack.unsupported.isEmpty()) { "Package contains unsupported operations" }
            val resolved = OivInstaller(resolver, legacyHome).resolveArchiveUris(pack, tree)
            inspectLocked(pack, resolved, prior, onProgress)
        }

    private fun nextDirectory(): File {
        if (!root.exists()) {
            require(root.mkdirs())
            root.parentFile?.let(::syncDirectory)
        }
        val last = directories().lastOrNull()?.name?.removePrefix("txn-")?.substringBefore("-")?.toLong() ?: 0L
        require(last < Long.MAX_VALUE)
        val dir = File(root, String.format(Locale.ROOT, "txn-%020d-%s", last + 1L, UUID.randomUUID()))
        require(dir.mkdir()) { "Cannot create OIV backup directory" }
        syncDirectory(root)
        return dir
    }

    fun install(packageFile: File, tree: Uri, fast: Boolean, modifiedOnly: Boolean,
                approved: OivConflictPolicy.Inspection, onProgress: (String) -> Unit): InstallResult = synchronized(lock) {
        val prior = records()
        require(prior.all { it.active }) { "Recover the last pending/legacy backup before installing another OIV" }
        checkRoot(tree, prior)
        val pack = OivPackage.read(packageFile)
        require(pack.actions.isNotEmpty() && pack.unsupported.isEmpty()) { "Package contains unsupported operations" }
        val resolverEngine = OivInstaller(resolver, legacyHome)
        val resolved = resolverEngine.resolveArchiveUris(pack, tree)
        require(!approved.blocked && approved.stackIds == prior.map { it.id }) { "Check targets again before installing" }
        // Re-read target metadata under the stack lock before any journal or game write.
        val fresh = inspectLocked(pack, resolved, prior, onProgress)
        require(fresh == approved && !fresh.blocked) { "Targets changed; check again and reconfirm" }
        val incoming = resolved.values.map(::documentKey).toSet()
        val layers = prior.map { r -> OivStackPolicy.Layer(r.id, r.targets().map(::key).toSet()) }
        val owners = OivStackPolicy.latestOwners(layers)
        val overlap = OivStackPolicy.overlapping(incoming, layers)
        // Only latest owner of an overlapping document can describe its installed state.
        for (archive in overlap) {
            val owner = prior.single { it.id == owners.getValue(archive) }
            onProgress("Checking installed archive from ${owner.title()}")
            owner.engine.verifyInstalledTarget(owner.targets().single { key(it) == archive })
        }
        val actionKeys = pack.actions.map { actionKey(it, resolved.getValue(it.archives.first())) }.toSet()
        val conflicts = fresh.conflictCount
        val exactKeys = fresh.rows.map { requireNotNull(it.target.exactKey) }.toSet()
        if (overlap.isNotEmpty()) onProgress("Shared RPF: ${overlap.size}; latest mod takes precedence (LIFO restore)")
        val allowModified = OivStackPolicy.allowFileOnlyRestore(overlap)
        val forcedFull = modifiedOnly && !fast && !allowModified
        if (forcedFull) onProgress("Using full backup to preserve earlier mod's exact RPF state")
        val dir = nextDirectory()
        val changes = JSONArray()
        for (row in fresh.rows) changes.put(JSONObject().put("kind", row.target.kind.name)
            .put("destination", row.target.destination))
        val meta = JSONObject().put("title", pack.title).put("state", "installing")
            .put("root", tree.toString()).put("actionCount", pack.actions.size)
            .put("actionKeys", JSONArray(actionKeys.toList()))
            .put("resolvedActionKeys", JSONArray(exactKeys.toList()))
            .put("changes", changes)
        writeMeta(dir, meta)
        val engine = OivInstaller(resolver, File(dir, "backup"))
        try {
            val count = if (fast) engine.installFast(packageFile, tree, onProgress,
                fallbackModifiedOnly = allowModified)
            else engine.install(packageFile, tree, modifiedOnly && allowModified, onProgress)
            require(engine.hasBackup) { "Installer returned without a recovery journal" }
            val installedAt = System.currentTimeMillis()
            writeMeta(dir, meta.put("state", "active").put("installedAt", installedAt))
            val mode = when {
                engine.hasNestedFastBackup -> "fast-nested"
                engine.hasFastBackup -> "fast"
                engine.hasModifiedBackup -> "modified"
                else -> "full"
            }
            val warning = managerHistory.append(OivManagerHistory.Event(OivManagerHistory.Kind.INSTALL,
                pack.title, mode, installedAt, count))
            InstallResult(count, mode, overlap.size, conflicts,
                forcedFull || (fast && mode == "full" && !allowModified), warning)
        } catch (failure: Exception) {
            // No journal means the underlying engine never wrote or already rolled back.
            // With a journal preserve the whole package directory for explicit recovery.
            if (!engine.hasBackup) {
                dir.deleteRecursively()
                syncDirectory(root)
            }
            throw failure
        }
    }

    fun restoreLatest(id: String, onProgress: (String) -> Unit): RestoreResult = synchronized(lock) {
        val entry = records().lastOrNull() ?: error("No installed OIV")
        require(entry.id == id) { "Restore the latest package first" }
        require(entry.journal != null) { "Unreadable recovery journal; do not clear app data" }
        // Validate the journal targets before changing the transaction marker.
        entry.targets().forEach { it.getString("path") }
        val title = entry.title()
        val mode = entry.mode()
        val actionCount = entry.meta?.optInt("actionCount", 0) ?: 0
        if (entry.dir != null) {
            val meta = entry.meta ?: JSONObject().put("title", title)
            writeMeta(entry.dir, meta.put("state", "restoring"))
        }
        entry.engine.restore(onProgress)
        require(!entry.engine.hasBackup) { "Restore did not clear the package journal" }
        entry.dir?.let { dir ->
            dir.deleteRecursively()
            syncDirectory(root)
        }
        val warning = managerHistory.append(OivManagerHistory.Event(OivManagerHistory.Kind.RESTORE,
            title, mode, System.currentTimeMillis(), actionCount))
        RestoreResult(title, mode, warning)
    }

    /** No batch bypass: each layer uses the same verified single restore, newest first. */
    fun restoreAll(expectedIds: List<String>, onProgress: (String) -> Unit): RestoreAllResult = synchronized(lock) {
        val entries = records()
        require(entries.isNotEmpty() && entries.map { it.id } == expectedIds) {
            "Installed packages changed; review before Restore All"
        }
        require(entries.all { record ->
            record.active && record.journal != null &&
                runCatching { record.targets().all { it.getString("path").isNotBlank() } }.getOrDefault(false)
        }) {
            "Recover pending or unreadable backups individually before Restore All"
        }
        val names = entries.associate { it.id to it.title() }
        val warnings = linkedSetOf<String>()
        var step = 0
        val outcome = OivManagerPolicy.restoreNewestFirst(expectedIds) { id ->
            val prefix = "Restore All: ${++step}/${expectedIds.size} — ${names.getValue(id)}"
            onProgress(prefix)
            restoreLatest(id) { detail -> onProgress("$prefix • $detail") }
                .historyWarning?.let { warnings.add(it) }
        }
        RestoreAllResult(outcome, outcome.failedId?.let { names[it] }, warnings.toList())
    }

    private fun permanenceKey(row: JSONObject): String {
        val uri = Uri.parse(row.getString("uri"))
        // Archive engines also support local file URIs (e.g. private synthetic test archives).
        // Actual OIV installs still resolve SAF tree documents through the existing resolver.
        return if (uri.scheme == ContentResolver.SCHEME_FILE)
            "file\u0000" + File(requireNotNull(uri.path)).canonicalPath else documentKey(uri)
    }

    /** Remove only private backup files after a durable, explicit permanent marker exists. */
    private fun cleanPermanent(record: PermanentRecord, markerAlreadyDurable: Boolean): PermanentResult {
        val before = remainingBytes(record)
        val warnings = mutableListOf<String>()
        try {
            require(validPermanent(record.meta)) { "Missing permanent marker" }
            // On a retry, re-sync the marker before deleting any remaining backup files.
            if (!markerAlreadyDurable) writeMeta(record.dir, record.meta)
            for (file in record.remainingFiles()) {
                require(file.deleteRecursively()) { "Cannot remove remaining backup: ${file.name}" }
            }
            syncDirectory(record.dir)
        } catch (e: Exception) {
            warnings.add("Backup cleanup incomplete: ${e.message ?: e.javaClass.simpleName}")
        }
        val pending = runCatching { record.remainingFiles().isNotEmpty() }.getOrDefault(true)
        val after = remainingBytes(record)
        val released = if (before != null && after != null && before >= after) before - after else null
        return PermanentResult(record.title(), released, pending, warnings)
    }

    /** Commit only the oldest restorable layer. No original RPF writes, restore or rebuild. */
    fun makePermanent(id: String, onProgress: (String) -> Unit): PermanentResult = synchronized(lock) {
        val prior = records()
        require(OivManagerPolicy.canMakePermanent(prior.map { it.id }, id)) {
            "Make the oldest installed package permanent first"
        }
        require(prior.all { it.active && it.journal != null }) {
            "Recover pending or unreadable backups before making a package permanent"
        }
        val entry = prior.first()
        val affectedKeys = entry.targets().map(::permanenceKey).toSet()
        val owners = OivStackPolicy.latestOwners(prior.map { record ->
            OivStackPolicy.Layer(record.id, record.targets().map(::permanenceKey).toSet())
        })
        // Verify the newest known state for each involved archive before giving up
        // recovery data. An older layer's own installed hash is stale when covered.
        for (archive in affectedKeys) {
            val owner = prior.single { it.id == owners.getValue(archive) }
            onProgress("Verifying archive from ${owner.title()} before permanent commit")
            owner.engine.verifyInstalledTarget(owner.targets().single { permanenceKey(it) == archive })
        }
        val title = entry.title()
        val mode = entry.mode()
        val count = (entry.meta?.optInt("actionCount", 0) ?: 0).coerceAtLeast(0)
        val at = System.currentTimeMillis()
        val dir = entry.dir ?: legacyHome
        // Retain only a small informational record; no payload, restore data or active journal.
        val marker = JSONObject().put("state", "permanent").put("permanentVersion", 1)
            .put("title", title).put("mode", mode).put("permanentAt", at).put("actionCount", count)
        entry.meta?.optString("root")?.takeIf { it.isNotBlank() }?.let { marker.put("root", it) }
        writeMeta(dir, marker)
        val record = PermanentRecord(entry.id, dir, marker, entry.dir == null)
        val result = cleanPermanent(record, markerAlreadyDurable = true)
        val warning = managerHistory.append(OivManagerHistory.Event(OivManagerHistory.Kind.PERMANENT,
            title, mode, at, count))
        result.copy(warnings = result.warnings + listOfNotNull(warning))
    }

    /** Retry deleting already-discarded backup payloads. Never restores or writes game archives. */
    fun cleanupPermanent(id: String): PermanentResult = synchronized(lock) {
        val record = permanentRecords().singleOrNull { it.id == id } ?: error("Permanent record not found")
        cleanPermanent(record, markerAlreadyDurable = false)
    }

    fun export(id: String, uri: Uri, onProgress: (String) -> Unit): Int = synchronized(lock) {
        val entry = records().singleOrNull { it.id == id } ?: error("Backup no longer available")
        require(entry.journal != null) { "Unreadable backup journal" }
        entry.engine.exportBackup(uri, onProgress)
    }
}
