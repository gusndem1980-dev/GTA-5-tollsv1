package com.gusndem.gta5tools.ui

import android.net.Uri
import android.os.ParcelFileDescriptor
import com.gusndem.gta5tools.SafeUriWriter
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.EmbeddedBackupRecord
import com.gusndem.gta5tools.rpfeditor.EmbeddedModelPatch
import com.gusndem.gta5tools.rpfeditor.EmbeddedDdsPayload
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.DigestOutputStream

internal data class EmbeddedArchiveSource(
    val uri: Uri, val paths: List<String>, val sha: ByteArray, val version: Int
)

internal fun RpfEditorController.embeddedBackupDir() = File(filesDir, "embedded_rpf_backup")
internal fun RpfEditorController.embeddedBackupFile() = File(embeddedBackupDir(), "original.rpf")
internal fun RpfEditorController.embeddedBackupRecord() =
    runCatching { EmbeddedBackupRecord.read(embeddedBackupDir()) }.getOrNull()

internal fun RpfEditorController.canApplyEmbedded(state: ModelViewerState): Boolean {
    val source = modelArchiveSource ?: return false
    return state.entry != null && modelViewer?.model === state.model &&
        selectedUri == source.uri && versionTick == source.version &&
        source.paths == archiveStack.mapNotNull { it.parentEntry?.displayPath } + state.entry.displayPath &&
        progress == null && !autoRebuildRunning && !anyStagedChangesInChain() &&
        !embeddedBackupDir().exists()
}

private fun parse(file: File): Rpf7Archive =
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { Rpf7Archive.parse(it, file.length()) }

private fun target(archive: Rpf7Archive, path: String, kind: RpfEntryKind): Rpf7Entry =
    archive.entries.singleOrNull { it.displayPath == path && it.kind == kind && !it.encrypted }
        ?: error("Missing, encrypted or ambiguous target: $path")

private fun extract(file: File, entry: Rpf7Entry, output: OutputStream) {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use {
        Rpf7Archive.extractEntry(it, entry, output, file.length())
    }
}

private fun entrySha(file: File, entry: Rpf7Entry): String {
    val md = MessageDigest.getInstance("SHA-256")
    val sink = object : OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }
    DigestOutputStream(sink, md).use { extract(file, entry, it) }
    return EmbeddedBackupRecord.hex(md.digest())
}

/** Re-read the exact path from a fresh root backup, never rebuild stale cached nested archives. */
internal fun RpfEditorController.applyEmbeddedArchive(
    state: ModelViewerState, patch: EmbeddedModelPatch, payload: EmbeddedDdsPayload, onFinished: (String) -> Unit
) {
    if (!canApplyEmbedded(state)) {
        onFinished(tr(isEnglish, "RPF berubah, ada staging atau backup aktif. Buka ulang model.",
            "RPF changed, staged changes or active backup. Reopen the model."))
        return
    }
    val source = modelArchiveSource ?: return
    val name = queryName(source.uri)
    val backupDir = embeddedBackupDir()
    val pending = File(filesDir, "embedded_rpf_pending")
    val work = File(cacheDir, "embedded_rpf_${System.nanoTime()}")
    autoRebuildRunning = true
    progress = ProgressState(tr(isEnglish, "Backup dan rebuild RPF…", "Backing up and rebuilding RPF…"), name)
    worker.execute {
        var published = false
        var success = false
        val message = try {
            require(!backupDir.exists()) { "Restore or delete existing backup first." }
            require(!pending.exists() || pending.deleteRecursively()) { "Cannot clear incomplete backup." }
            require(pending.mkdirs() && work.mkdirs()) { "Cannot create workspace." }
            val root = File(pending, "original.rpf")
            val input = contentResolver.openInputStream(source.uri) ?: error("Cannot read root RPF.")
            input.use { src -> FileOutputStream(root).use { out -> src.copyTo(out, 512 * 1024); out.fd.sync() } }
            val originalSha = EmbeddedBackupRecord.sha(root.inputStream())
            val levels = mutableListOf(root)
            val archives = mutableListOf(parse(root))
            for ((i, path) in source.paths.dropLast(1).withIndex()) {
                val child = File(work, "level_$i.rpf")
                val e = target(archives.last(), path, RpfEntryKind.BINARY)
                child.outputStream().use { extract(levels.last(), e, it) }
                levels.add(child)
                archives.add(parse(child))
            }
            val modelEntry = target(archives.last(), source.paths.last(), RpfEntryKind.RESOURCE)
            require(entrySha(levels.last(), modelEntry) == EmbeddedBackupRecord.hex(source.sha)) {
                "Source model changed. Reopen it before replacing."
            }
            var replacement = File(work, "replacement.rsc")
            replacement.outputStream().buffered(64 * 1024).use { patch.write(payload, it) }
            replacement.inputStream().buffered(64 * 1024).use { patch.verify(payload, it) }
            for (i in levels.indices.reversed()) {
                val path = source.paths[i]
                val output = File(work, "rebuilt_$i.rpf")
                ParcelFileDescriptor.open(levels[i], ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
                    ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_CREATE or
                        ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                        Rpf7Writer.rebuild(src, archives[i], dst, mapOf(path to replacement), emptyMap(), emptySet())
                    }
                }
                val rebuilt = parse(output)
                val targetKind = if (i == levels.lastIndex) RpfEntryKind.RESOURCE else RpfEntryKind.BINARY
                require(entrySha(output, target(rebuilt, path, targetKind)) ==
                    EmbeddedBackupRecord.sha(replacement.inputStream())) { "Rebuilt entry checksum mismatch: $path" }
                replacement = output
            }
            val installedSha = EmbeddedBackupRecord.sha(replacement.inputStream())
            EmbeddedBackupRecord(source.uri.toString(), name, originalSha, installedSha).write(pending)
            require(!backupDir.exists() && pending.renameTo(backupDir)) { "Cannot publish durable backup." }
            published = true
            SafeUriWriter.writeFileInPlaceVerified(contentResolver, source.uri, replacement,
                retainedOriginal = embeddedBackupFile(), expectedOriginalSha256 = EmbeddedBackupRecord.bytes(originalSha))
            success = true
            tr(isEnglish, "RPF tersimpan dan terverifikasi. Backup original tersedia.",
                "RPF saved and verified. Original backup available.")
        } catch (e: Throwable) {
            AppHelpers.describeError(tr(isEnglish, "Replace RPF gagal", "RPF replacement failed"), e)
        } finally {
            work.deleteRecursively()
            if (!published) pending.deleteRecursively()
        }
        onUi {
            autoRebuildRunning = false
            progress = null
            embeddedBackupRevision++
            onFinished(message)
            if (success || published) {
                modelViewer = null
                modelArchiveSource = null
                archive = null
                inspectArchive(source.uri, openFor3D = true)
            }
        }
    }
}

internal fun RpfEditorController.restoreEmbeddedArchive() {
    val record = embeddedBackupRecord() ?: return toast("Backup tidak valid.", "Invalid backup.")
    val uri = selectedUri ?: return
    if (uri.toString() != record.source || anyStagedChangesInChain() || progress != null || autoRebuildRunning) return
    autoRebuildRunning = true
    progress = ProgressState(tr(isEnglish, "Restore RPF…", "Restoring RPF…"), record.name)
    worker.execute {
        var restored = false
        val message = try {
            val backup = embeddedBackupFile()
            require(EmbeddedBackupRecord.sha(backup.inputStream()) == record.original) { "Backup checksum mismatch." }
            parse(backup)
            val current = EmbeddedBackupRecord.sha(contentResolver.openInputStream(uri) ?: error("Cannot read RPF."))
            require(record.allowsRestore(uri.toString(), current)) {
                "RPF has changed since install. Restore blocked; export backup for manual recovery."
            }
            if (current != record.original) {
                SafeUriWriter.writeFileInPlaceVerified(contentResolver, uri, backup,
                    expectedOriginalSha256 = EmbeddedBackupRecord.bytes(current))
            }
            restored = true
            if (embeddedBackupDir().deleteRecursively()) tr(isEnglish,
                "Restore RPF berhasil, checksum original cocok.", "RPF restored, original checksum matched.")
            else tr(isEnglish, "Restore berhasil, backup belum terhapus.", "Restore succeeded; backup not deleted.")
        } catch (e: Throwable) {
            AppHelpers.describeError(tr(isEnglish, "Restore gagal", "Restore failed"), e)
        }
        onUi {
            autoRebuildRunning = false
            progress = null
            embeddedBackupRevision++
            toastRaw(message)
            if (restored) {
                archive = null
                modelViewer = null
                modelArchiveSource = null
                inspectArchive(uri, openFor3D = true)
            }
        }
    }
}
