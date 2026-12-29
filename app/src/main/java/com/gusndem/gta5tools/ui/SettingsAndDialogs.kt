package com.gusndem.gta5tools.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.RpfEntrySortOrder
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import com.gusndem.gta5tools.ui.theme.ErrorColor

@Composable
internal fun AppDialogsHost(
    controller: RpfEditorController,
    onImportAesKey: () -> Unit,
    onExtractEntry: (Rpf7Entry) -> Unit,
    onReplaceEntry: (Rpf7Entry) -> Unit
) {
    val dialog = controller.activeDialog ?: return
    val en = controller.isEnglish
    val context = LocalContext.current
    val dismiss = { controller.activeDialog = null }

    when (dialog) {
        is AppDialog.Settings -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Pengaturan", "Settings")) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Language
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(tr(en, "Bahasa", "Language"), style = MaterialTheme.typography.bodyLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = !en, onClick = { controller.setLanguage(false) }, label = { Text("ID") })
                                FilterChip(selected = en, onClick = { controller.setLanguage(true) }, label = { Text("EN") })
                            }
                        }
                        // Theme
                        SwitchSettingRow(
                            title = tr(en, "Tema Gelap", "Dark Theme"),
                            subtitle = null,
                            checked = controller.darkTheme,
                            onCheckedChange = { controller.setThemeDark(it) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        // Auto Rebuild
                        SwitchSettingRow(
                            title = tr(en, "Simpan Otomatis", "Auto Rebuild"),
                            subtitle = tr(en, "Terapkan perubahan langsung ke arsip.", "Apply changes directly to the archive."),
                            checked = controller.autoRebuildEnabled,
                            onCheckedChange = { controller.setAutoRebuild(it) }
                        )
                        SwitchSettingRow(
                            title = tr(en, "Konversi .ytd PC → Android", "Convert .ytd PC → Android"),
                            subtitle = tr(en, "Aktif saat replace/edit tekstur PC.", "Convert PC textures when replacing/editing."),
                            checked = controller.pcConvertEnabled,
                            onCheckedChange = { controller.setPcConvert(it) }
                        )
                        SwitchSettingRow(
                            title = tr(en, "Konversi .ydd PC → Android", "Convert .ydd PC → Android"),
                            subtitle = tr(en, "Aktif saat replace model .ydd PC.", "Convert PC .ydd models when replacing."),
                            checked = controller.yddConvertEnabled,
                            onCheckedChange = { controller.setYddConvert(it) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        // AES Key
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tr(en, "Kunci AES", "AES Key"), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (controller.aesKeyLoaded) tr(en, "Terpasang", "Loaded")
                                    else tr(en, "Belum ada", "Not set"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                if (controller.aesKeyLoaded) {
                                    TextButton(onClick = { controller.removeAesKey() }) {
                                        Text(tr(en, "Hapus", "Remove"), color = ErrorColor)
                                    }
                                }
                                TextButton(onClick = { dismiss(); onImportAesKey() }) {
                                    Text(tr(en, "Impor", "Import"))
                                }
                            }
                        }
                        // Cache
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Cache", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    AppHelpers.formatSize(controller.cacheBytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { controller.clearCacheManually() }) {
                                Text(tr(en, "Bersihkan", "Clear"))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = dismiss) { Text(tr(en, "Tutup", "Close")) }
                }
            )
        }

        is AppDialog.SortOrderDialog -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Urutkan File", "Sort Files")) },
                text = {
                    Column(modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        RpfEntrySortOrder.entries.forEach { order ->
                            val selected = controller.entrySortOrder == order
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        controller.entrySortOrder = order
                                        dismiss()
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = order.label(en),
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = dismiss) { Text(tr(en, "Tutup", "Close")) } }
            )
        }

        is AppDialog.CreateFolder -> {
            var name by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Folder Baru", "New Folder")) },
                text = {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(tr(en, "Nama folder", "Folder name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                dismissButton = { TextButton(onClick = dismiss) { Text(tr(en, "Batal", "Cancel")) } },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.createFolder(name) }) {
                        Text(tr(en, "Buat", "Create"))
                    }
                }
            )
        }

        is AppDialog.ConfirmDiscard -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Buang perubahan?", "Discard changes?")) },
                text = { Text(tr(en, "Semua perubahan yang belum disimpan akan dibatalkan.", "All unsaved staged changes will be discarded.")) },
                dismissButton = { TextButton(onClick = dismiss) { Text(tr(en, "Batal", "Cancel")) } },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.discardStagedChanges() }) {
                        Text(tr(en, "Buang", "Discard"), color = ErrorColor)
                    }
                }
            )
        }

        is AppDialog.ConfirmSave -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Simpan perubahan?", "Save changes?")) },
                text = {
                    Text(
                        tr(
                            en,
                            "Perubahan akan ditulis langsung ke ${controller.archiveDisplayName} dan diverifikasi.",
                            "Changes will be written directly to ${controller.archiveDisplayName} and verified."
                        )
                    )
                },
                dismissButton = { TextButton(onClick = dismiss) { Text(tr(en, "Batal", "Cancel")) } },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.saveChanges() }) {
                        Text(tr(en, "Simpan", "Save"))
                    }
                }
            )
        }

        is AppDialog.ConfirmAutoRebuild -> {
            AlertDialog(
                onDismissRequest = { dismiss(); controller.confirmAutoRebuildConsent(false) },
                title = { Text(tr(en, "Aktifkan Simpan Otomatis?", "Enable Auto Rebuild?")) },
                text = {
                    Text(
                        tr(
                            en,
                            "Setiap edit/replace akan langsung menimpa file ${controller.archiveDisplayName} asli.",
                            "Every edit or replace will immediately update the original ${controller.archiveDisplayName}."
                        )
                    )
                },
                dismissButton = {
                    TextButton(onClick = { dismiss(); controller.confirmAutoRebuildConsent(false) }) {
                        Text(tr(en, "Nanti Saja", "Manual Only"))
                    }
                },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.confirmAutoRebuildConsent(true) }) {
                        Text(tr(en, "Aktifkan", "Enable"))
                    }
                }
            )
        }

        is AppDialog.EntryActions -> {
            val e = dialog.entry
            val isDir = e.kind == RpfEntryKind.DIRECTORY
            val isDeleted = controller.isEntryDeleted(e.displayPath)
            val isRpf = e.name.endsWith(".rpf", true)
            val isYtd = e.name.endsWith(".ytd", true)
            val isModel = e.kind == RpfEntryKind.RESOURCE &&
                (e.name.endsWith(".yft", true) || e.name.endsWith(".ydd", true) || e.name.endsWith(".ydr", true))
            val isXml = AppHelpers.isXmlName(e.name)
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(controller.stagedRenames[e.displayPath] ?: e.name, style = MaterialTheme.typography.titleMedium) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (isRpf) ActionRow(Icons.Rounded.FolderZip, tr(en, "Buka Arsip", "Open Archive")) { dismiss(); controller.openNestedArchive(e) }
                        if (isYtd) ActionRow(Icons.Rounded.Image, tr(en, "Edit Tekstur YTD", "Edit YTD Textures")) { dismiss(); controller.openYtdEditor(e, null) }
                        if (isModel) ActionRow(Icons.Rounded.ViewInAr, tr(en, "Lihat 3D", "View 3D Model")) { dismiss(); controller.openModelViewer(e) }
                        if (isXml) {
                            val editLabel = if (AppHelpers.isPlainTextName(e.name)) {
                                tr(en, "Edit Teks / .${e.name.substringAfterLast('.')}", "Edit Text / .${e.name.substringAfterLast('.')}")
                            } else {
                                tr(en, "Edit XML / Teks", "Edit XML / Text")
                            }
                            ActionRow(Icons.Rounded.Code, editLabel) { dismiss(); controller.openXmlEditor(e, null) }
                        }
                        if (!isDir) {
                            ActionRow(Icons.Rounded.Download, tr(en, "Ekstrak", "Extract")) { dismiss(); onExtractEntry(e) }
                            ActionRow(Icons.Rounded.SwapHoriz, "Replace") { dismiss(); onReplaceEntry(e) }
                        }
                        ActionRow(Icons.Rounded.DriveFileRenameOutline, tr(en, "Ubah Nama", "Rename")) {
                            controller.activeDialog = AppDialog.RenameEntry(e)
                        }
                        ActionRow(
                            if (isDeleted) Icons.Rounded.RestoreFromTrash else Icons.Rounded.Delete,
                            if (isDeleted) tr(en, "Batal Hapus", "Undo Delete") else tr(en, "Hapus", "Delete"),
                            tint = if (isDeleted) MaterialTheme.colorScheme.primary else ErrorColor
                        ) {
                            dismiss()
                            controller.toggleDelete(e.displayPath)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = dismiss) { Text(tr(en, "Tutup", "Close")) } }
            )
        }

        is AppDialog.StagedFolderActions -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(dialog.path.substringAfterLast('/')) },
                text = {
                    ActionRow(Icons.Rounded.Delete, tr(en, "Hapus Folder Baru", "Remove New Folder"), ErrorColor) {
                        dismiss()
                        controller.removeStagedFolder(dialog.path)
                    }
                },
                confirmButton = { TextButton(onClick = dismiss) { Text(tr(en, "Tutup", "Close")) } }
            )
        }

        is AppDialog.RenameEntry -> {
            var newName by remember(dialog.entry.displayPath) {
                mutableStateOf(controller.stagedRenames[dialog.entry.displayPath] ?: dialog.entry.name)
            }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Ubah Nama", "Rename")) },
                text = {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                dismissButton = { TextButton(onClick = dismiss) { Text(tr(en, "Batal", "Cancel")) } },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.renameEntry(dialog.entry, newName) }) {
                        Text(tr(en, "Simpan", "Save"))
                    }
                }
            )
        }

        is AppDialog.SingleReplacePreview -> {
            val kind = dialog.preview.kind
            var convertYtd by remember(dialog.file) { mutableStateOf(controller.pcConvertEnabled) }
            AlertDialog(
                onDismissRequest = { dialog.file.delete(); dismiss() },
                title = { Text(tr(en, "Konfirmasi Replace", "Confirm Replace")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(dialog.preview.head, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            dialog.preview.conclusion(en, convertYtd, controller.yddConvertEnabled),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (kind == PreviewKind.YTD || dialog.entry.name.endsWith(".ytd", true)) {
                            SwitchSettingRow(
                                title = tr(en, "Konversi .ytd PC → Android", "Convert .ytd PC → Android"),
                                subtitle = null,
                                checked = convertYtd,
                                onCheckedChange = { convertYtd = it }
                            )
                        } else if (kind == PreviewKind.YDD) {
                            SwitchSettingRow(
                                title = tr(en, "Konversi .ydd PC → Android", "Convert .ydd PC → Android"),
                                subtitle = null,
                                checked = controller.yddConvertEnabled,
                                onCheckedChange = { controller.setYddConvert(it) }
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dialog.file.delete(); dismiss() }) { Text(tr(en, "Batal", "Cancel")) }
                },
                confirmButton = {
                    TextButton(onClick = {
                        dismiss()
                        controller.proceedSingleReplace(dialog.file, dialog.entry, convertYtd)
                    }) {
                        Text(tr(en, "Lanjut", "Replace"))
                    }
                }
            )
        }

        is AppDialog.AddConfirm -> {
            var target by remember { mutableStateOf(dialog.candidate.targetPath) }
            AlertDialog(
                onDismissRequest = { dialog.candidate.file.delete(); dismiss() },
                title = { Text(tr(en, "Tambah File", "Add File")) },
                text = {
                    OutlinedTextField(
                        value = target,
                        onValueChange = { target = it },
                        label = { Text(tr(en, "Path tujuan", "Target path")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                dismissButton = {
                    TextButton(onClick = { dialog.candidate.file.delete(); dismiss() }) { Text(tr(en, "Batal", "Cancel")) }
                },
                confirmButton = {
                    TextButton(onClick = {
                        dismiss()
                        controller.applyAddCandidates(listOf(dialog.candidate.copy(targetPath = target)), dialog.priorRejected)
                    }) {
                        Text(tr(en, "Tambah", "Add"))
                    }
                }
            )
        }

        is AppDialog.BatchConfirm -> {
            var convertYtd by remember(dialog) { mutableStateOf(controller.pcConvertEnabled) }
            AlertDialog(
                onDismissRequest = { dialog.items.forEach { it.file.delete() }; dismiss() },
                title = { Text(tr(en, "Konfirmasi Batch (${dialog.items.size})", "Confirm Batch (${dialog.items.size})")) },
                text = {
                    Column(
                        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (dialog.items.any { it.originalName.endsWith(".ytd", true) }) {
                            SwitchSettingRow(
                                title = tr(en, "Konversi YTD PC → Android", "Convert YTD PC → Android"),
                                subtitle = tr(en, "Berlaku untuk replace YTD dalam batch ini", "Applies to YTD replacements in this batch"),
                                checked = convertYtd,
                                onCheckedChange = { convertYtd = it }
                            )
                        }
                        dialog.items.take(40).forEach {
                            Text("• ${it.action}: ${it.targetPath}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (dialog.items.size > 40) {
                            Text("… +${dialog.items.size - 40} lainnya", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (dialog.skipped.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(tr(en, "Dilewati (${dialog.skipped.size}):", "Skipped (${dialog.skipped.size}):"), style = MaterialTheme.typography.labelLarge, color = ErrorColor)
                            dialog.skipped.take(10).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dialog.items.forEach { it.file.delete() }; dismiss() }) { Text(tr(en, "Batal", "Cancel")) }
                },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.applyBatchPlan(dialog.items, dialog.skipped, convertYtd) }) {
                        Text(tr(en, "Terapkan", "Apply"))
                    }
                }
            )
        }

        is AppDialog.FolderImportConfirm -> {
            val plan = dialog.plan
            AlertDialog(
                onDismissRequest = { plan.items.forEach { it.file.delete() }; dismiss() },
                title = { Text(tr(en, "Import Folder", "Import Folder")) },
                text = {
                    Text(
                        tr(
                            en,
                            "Folder \"${plan.rootFolderName}\": ${plan.items.size} file, ${plan.folders.size} folder" +
                                if (plan.skipped.isNotEmpty()) ", ${plan.skipped.size} dilewati." else ".",
                            "Folder \"${plan.rootFolderName}\": ${plan.items.size} files, ${plan.folders.size} folders" +
                                if (plan.skipped.isNotEmpty()) ", ${plan.skipped.size} skipped." else "."
                        )
                    )
                },
                dismissButton = {
                    TextButton(onClick = { plan.items.forEach { it.file.delete() }; dismiss() }) { Text(tr(en, "Batal", "Cancel")) }
                },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.applyFolderImportPlan(plan) }) {
                        Text(tr(en, "Impor", "Import"))
                    }
                }
            )
        }

        is AppDialog.ImportResultDialog -> {
            val r = dialog.result
            val summary = buildString {
                if (r.converted.isNotEmpty()) append("${tr(en, "Dikonversi", "Converted")} (${r.converted.size})\n")
                if (r.fullPedAsIs.isNotEmpty()) append("${tr(en, "Ped apa adanya", "Ped as-is")} (${r.fullPedAsIs.size})\n")
                if (r.nativePropAsIs.isNotEmpty()) append("${tr(en, "Prop apa adanya", "Prop as-is")} (${r.nativePropAsIs.size})\n")
                if (r.skipped.isNotEmpty()) append("${tr(en, "Dilewati", "Skipped")} (${r.skipped.size}):\n${r.skipped.take(8).joinToString("\n") { "  • $it" }}\n")
                if (r.failed.isNotEmpty()) append("${tr(en, "Gagal", "Failed")} (${r.failed.size}):\n${r.failed.take(8).joinToString("\n") { "  • $it" }}\n")
                append("\n${dialog.footer}")
            }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Hasil Import", "Import Result")) },
                text = { Text(summary, modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
                confirmButton = { TextButton(onClick = dismiss) { Text(tr(en, "Tutup", "Close")) } }
            )
        }

        is AppDialog.ConvertResult -> {
            val line = "<Item>dlcpacks:/${dialog.name}/</Item>"
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "dlc.rpf Selesai", "dlc.rpf Created")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(dialog.whereText, style = MaterialTheme.typography.bodyMedium)
                        Text(tr(en, "Tambahkan baris ini ke dlclist.xml:", "Add this line to dlclist.xml:"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                            Text(line, modifier = Modifier.fillMaxWidth().padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("dlclist", line))
                        controller.toast("Disalin.", "Copied.")
                    }) { Text(tr(en, "Salin", "Copy")) }
                },
                confirmButton = { TextButton(onClick = dismiss) { Text(tr(en, "Tutup", "Close")) } }
            )
        }

        is AppDialog.AddTextureName -> {
            var texName by remember { mutableStateOf(dialog.suggested) }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Nama Tekstur", "Texture Name")) },
                text = {
                    OutlinedTextField(
                        value = texName,
                        onValueChange = { texName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                dismissButton = { TextButton(onClick = dismiss) { Text(tr(en, "Batal", "Cancel")) } },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.applyTextureAdd(texName, dialog.uri) }) {
                        Text(tr(en, "Tambah", "Add"))
                    }
                }
            )
        }

        is AppDialog.ConfirmCloseXml -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Tutup tanpa menyimpan?", "Close without saving?")) },
                text = { Text(tr(en, "Perubahan file belum disimpan.", "Unsaved changes will be lost.")) },
                dismissButton = { TextButton(onClick = dismiss) { Text(tr(en, "Batal", "Cancel")) } },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.closeXmlEditor(force = true) }) {
                        Text(tr(en, "Tutup", "Close"), color = ErrorColor)
                    }
                }
            )
        }

        is AppDialog.ConfirmCloseYtd -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(tr(en, "Tutup tanpa menyimpan?", "Close without saving?")) },
                text = { Text(tr(en, "Perubahan YTD belum disimpan.", "Unsaved YTD changes will be lost.")) },
                dismissButton = { TextButton(onClick = dismiss) { Text(tr(en, "Batal", "Cancel")) } },
                confirmButton = {
                    TextButton(onClick = { dismiss(); controller.closeYtdEditor(force = true) }) {
                        Text(tr(en, "Tutup", "Close"), color = ErrorColor)
                    }
                }
            )
        }

        is AppDialog.InfoMessage -> {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(dialog.title) },
                text = { Text(dialog.message, modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton(onClick = dismiss) { Text(tr(en, "Tutup", "Close")) } }
            )
        }
    }
}

@Composable
internal fun ProgressOverlayDialog(state: ProgressState) {
    val started = remember { android.os.SystemClock.elapsedRealtime() }
    var elapsed by remember { mutableStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            elapsed = (android.os.SystemClock.elapsedRealtime() - started) / 1000
            kotlinx.coroutines.delay(1000)
        }
    }
    Dialog(onDismissRequest = {}) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(strokeWidth = 3.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(state.title, style = MaterialTheme.typography.titleSmall)
                        if (state.detail.isNotEmpty()) {
                            Text(state.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                    }
                }
                Text("%02d:%02d".format(elapsed / 60, elapsed % 60), style = MaterialTheme.typography.bodySmall)
                state.onCancel?.let { cancel ->
                    TextButton(onClick = cancel) { Text(state.cancelLabel) }
                }
                if (state.total > 0) {
                    LinearProgressIndicator(
                        progress = { (state.current.toFloat() / state.total.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}
