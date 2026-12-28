package com.gusndem.gta5tools.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.EmbeddedBackupRecord

@Composable
internal fun EmbeddedBackupAction(controller: RpfEditorController) {
    val en = controller.isEnglish
    val revision = controller.embeddedBackupRevision
    val exists = remember(revision) { controller.embeddedBackupDir().exists() }
    if (!exists) return
    val record = remember(revision) { controller.embeddedBackupRecord() }
    var show by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    val busy = controller.autoRebuildRunning || controller.progress != null
    val canRestore = record != null && controller.selectedUri?.toString() == record.source &&
        !controller.anyStagedChangesInChain() && !busy
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && !controller.autoRebuildRunning && controller.progress == null &&
            uri != controller.selectedUri && uri.toString() != record?.source) {
            controller.autoRebuildRunning = true
            controller.progress = ProgressState(tr(en, "Ekspor backup…", "Exporting backup…"), record?.name.orEmpty())
            controller.worker.execute {
                val message = try {
                    val file = controller.embeddedBackupFile()
                    val sha = EmbeddedBackupRecord.sha(file.inputStream())
                    require(record == null || sha == record.original) { "Backup checksum mismatch." }
                    val out = controller.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot create backup export.")
                    out.use { dst -> file.inputStream().use { it.copyTo(dst, 512 * 1024) } }
                    require(EmbeddedBackupRecord.sha(controller.contentResolver.openInputStream(uri)
                        ?: error("Cannot verify export.")) == sha) { "Export checksum mismatch." }
                    tr(en, "Backup original diekspor dan terverifikasi.", "Original backup exported and verified.")
                } catch (e: Throwable) {
                    AppHelpers.describeError(tr(en, "Ekspor backup gagal", "Backup export failed"), e)
                }
                controller.onUi {
                    controller.autoRebuildRunning = false
                    controller.progress = null
                    controller.toastRaw(message)
                }
            }
        }
    }
    OutlinedButton(onClick = { show = true }, enabled = !busy,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("embedded_rpf_backup")) {
        Text(tr(en, "Backup / Restore 3D", "3D Backup / Restore"))
    }
    if (show) AlertDialog(
        onDismissRequest = { if (!busy) show = false },
        title = { Text(tr(en, "Backup RPF original", "Original RPF backup")) },
        text = { Column {
            Text(record?.name ?: tr(en, "Metadata backup tidak terbaca.", "Backup metadata unreadable."))
            Text(AppHelpers.formatSize(controller.embeddedBackupFile().length()))
            if (!canRestore) Text(tr(en, "Untuk restore, buka RPF induk yang sama dan selesaikan staging. Jika RPF berubah, gunakan ekspor untuk pemulihan manual.",
                "To restore, open the same root RPF and resolve staged changes. If RPF changed, export for manual recovery."))
            TextButton(enabled = !busy && controller.embeddedBackupFile().isFile, onClick = {
                show = false
                export.launch("backup_${record?.name?.replace(Regex("[^A-Za-z0-9_.-]"), "_") ?: "original.rpf"}")
            }) { Text(tr(en, "Ekspor backup original", "Export original backup")) }
            TextButton(enabled = !busy, onClick = { show = false; confirm = "delete" }) {
                Text(tr(en, "Hapus backup (permanen)", "Delete backup (permanent)"))
            }
        } },
        confirmButton = { TextButton(enabled = canRestore, onClick = { show = false; confirm = "restore" }) {
            Text(tr(en, "Restore", "Restore"))
        } },
        dismissButton = { TextButton(onClick = { show = false }) { Text(tr(en, "Tutup", "Close")) } }
    )
    if (confirm.isNotEmpty()) AlertDialog(
        onDismissRequest = { confirm = "" },
        title = { Text(if (confirm == "restore") tr(en, "Restore RPF?", "Restore RPF?") else tr(en, "Hapus backup?", "Delete backup?")) },
        text = { Text(if (confirm == "restore")
            tr(en, "Tutup game. Restore mengembalikan seluruh arsip original. Ditolak jika RPF sudah berubah setelah install.",
                "Close the game. Restore returns the entire original archive. Blocked if RPF changed after install.")
            else tr(en, "Perubahan game tetap ada. Backup internal akan dihapus dan tidak dapat direstore otomatis.",
                "Game changes remain. Internal backup will be deleted and automatic restore will no longer be available.")) },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            val action = confirm
            confirm = ""
            if (action == "restore") controller.restoreEmbeddedArchive()
            else {
                val deleted = controller.embeddedBackupDir().deleteRecursively()
                controller.embeddedBackupRevision++
                if (deleted) controller.toast("Backup dihapus.", "Backup deleted.")
                else controller.toast("Gagal menghapus backup.", "Could not delete backup.")
            }
        }) { Text(tr(en, "Konfirmasi", "Confirm")) } },
        dismissButton = { TextButton(onClick = { confirm = "" }) { Text(tr(en, "Batal", "Cancel")) } }
    )
}
