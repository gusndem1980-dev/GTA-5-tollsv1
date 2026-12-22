package com.gusndem.gta5tools.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFolderUpload
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.ClothingFilter
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import com.gusndem.gta5tools.ui.theme.ErrorColor
import com.gusndem.gta5tools.ui.theme.SuccessColor
import com.gusndem.gta5tools.ui.theme.WarningColor
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RpfBrowserScreen(
    controller: RpfEditorController,
    onOpenRpf: () -> Unit,
    onOpenStandaloneYtd: () -> Unit,
    onAddFiles: (rename: Boolean) -> Unit,
    onBatchFiles: () -> Unit,
    onImportFolder: () -> Unit,
    onExtractSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    val en = controller.isEnglish
    val parsed = controller.archive

    if (parsed == null) {
        EmptyArchiveView(
            en = en,
            statusMessage = controller.statusMessage,
            onOpenRpf = onOpenRpf,
            onOpenStandaloneYtd = onOpenStandaloneYtd,
            modifier = modifier
        )
        return
    }

    val tick = controller.versionTick
    val folder = controller.currentFolderPath
    val query = controller.searchQuery
    val filter = controller.clothingFilter
    val allRows = remember(parsed, tick, folder, query, filter) {
        controller.currentFolderRows()
    }
    val shownRows = remember(allRows, controller.visibleEntryLimit) {
        allRows.take(controller.visibleEntryLimit)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Simple archive summary strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = controller.archiveDisplayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${parsed.entries.size} entry • ${parsed.encryptionName}" +
                                if (controller.stagedChangeCount() > 0) {
                                    " • ${controller.stagedChangeCount()} " + tr(en, "perubahan", "changes")
                                } else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (controller.hasStagedChanges()) {
                        FilledTonalButton(
                            onClick = { controller.requestSave() },
                            modifier = Modifier.testTag("save_archive_button"),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(en, "Simpan", "Save"))
                        }
                    } else {
                        TextButton(
                            onClick = onOpenRpf,
                            modifier = Modifier.testTag("change_rpf_button")
                        ) {
                            Text(tr(en, "Ganti", "Open"))
                        }
                    }
                }

                // Compact quick actions row OR contextual multi-select bar
                Spacer(Modifier.height(8.dp))
                if (controller.rpfSelectionMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("rpf_selection_bar")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { controller.clearRpfSelection() },
                                modifier = Modifier.testTag("rpf_selection_close")
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = tr(en, "Batal pilih", "Cancel selection"),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "${controller.selectedRpfPaths.size} " + tr(en, "dipilih", "selected"),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { controller.selectAllRpfRows(allRows) },
                                modifier = Modifier.testTag("rpf_select_all")
                            ) {
                                Icon(
                                    Icons.Rounded.SelectAll,
                                    contentDescription = tr(en, "Pilih semua", "Select all"),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(
                                onClick = onExtractSelected,
                                modifier = Modifier.testTag("rpf_extract_selected")
                            ) {
                                Icon(
                                    Icons.Rounded.Download,
                                    contentDescription = tr(en, "Ekstrak terpilih", "Extract selected"),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(
                                onClick = { controller.deleteSelectedRpfEntries() },
                                modifier = Modifier.testTag("rpf_delete_selected")
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = tr(en, "Hapus terpilih", "Delete selected"),
                                    tint = ErrorColor
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickActionChip(
                            label = tr(en, "Pilih", "Select"),
                            icon = Icons.Rounded.Checklist,
                            tag = "action_select_mode",
                            onClick = { controller.rpfSelectionMode = true }
                        )
                        QuickActionChip(
                            label = tr(en, "Tambah", "Add"),
                            icon = Icons.Rounded.Add,
                            tag = "action_add_file",
                            onClick = { onAddFiles(false) }
                        )
                        QuickActionChip(
                            label = "Batch",
                            icon = Icons.Rounded.UploadFile,
                            tag = "action_batch",
                            onClick = onBatchFiles
                        )
                        QuickActionChip(
                            label = tr(en, "Import Folder", "Import Folder"),
                            icon = Icons.Rounded.DriveFolderUpload,
                            tag = "action_import_folder",
                            onClick = onImportFolder
                        )
                        QuickActionChip(
                            label = tr(en, "Folder Baru", "New Folder"),
                            icon = Icons.Rounded.CreateNewFolder,
                            tag = "action_new_folder",
                            onClick = { controller.activeDialog = AppDialog.CreateFolder }
                        )
                        QuickActionChip(
                            label = tr(en, "Buka YTD", "Open YTD"),
                            icon = Icons.Rounded.Image,
                            tag = "action_open_ytd",
                            onClick = onOpenStandaloneYtd
                        )
                        if (controller.hasStagedChanges()) {
                            QuickActionChip(
                                label = tr(en, "Buang", "Discard"),
                                icon = Icons.Rounded.Close,
                                tag = "action_discard",
                                onClick = { controller.activeDialog = AppDialog.ConfirmDiscard }
                            )
                        }
                    }
                }

                // Breadcrumbs
                if (controller.archiveStack.isNotEmpty() || folder.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (controller.archiveStack.isNotEmpty()) {
                            Text(
                                text = "← " + controller.archiveStack.last().name,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { controller.navigateToParent() }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                            Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            text = tr(en, "Akar", "Root"),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (folder.isEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    controller.clearRpfSelection()
                                    controller.currentFolderPath = ""
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                        if (folder.isNotEmpty()) {
                            val parts = folder.split('/')
                            parts.forEachIndexed { idx, seg ->
                                Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val target = parts.take(idx + 1).joinToString("/")
                                val isLast = idx == parts.lastIndex
                                Text(
                                    text = seg,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isLast) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (!isLast) {
                                                controller.clearRpfSelection()
                                                controller.currentFolderPath = target
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Search + filter row
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { controller.searchQuery = it },
                        modifier = Modifier.weight(1f).testTag("search_input"),
                        placeholder = {
                            Text(
                                tr(en, "Cari file…", "Search files…"),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { controller.searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = tr(en, "Hapus cari", "Clear search"))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodyMedium
                    )
                    IconButton(
                        onClick = { controller.activeDialog = AppDialog.ClothingFilterDialog },
                        modifier = Modifier.testTag("filter_button")
                    ) {
                        Icon(
                            Icons.Rounded.FilterList,
                            contentDescription = tr(en, "Filter jenis", "Filter type"),
                            tint = if (filter != ClothingFilter.ALL) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (filter != ClothingFilter.ALL) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tr(en, "Filter: ", "Filter: ") + filter.label(en),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Entry list
        if (allRows.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = if (query.isNotEmpty() || filter != ClothingFilter.ALL)
                        tr(en, "Tidak ada file yang cocok.", "No matching files.")
                    else tr(en, "Folder ini kosong.", "This folder is empty."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("entries_list"),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(
                    items = shownRows,
                    key = {
                        when (it) {
                            is EntryRow.Existing -> "ex_${it.entry.index}_${it.entry.displayPath}"
                            is EntryRow.AddedFile -> "af_${it.path}"
                            is EntryRow.AddedFolder -> "ad_${it.path}"
                        }
                    }
                ) { row ->
                    when (row) {
                        is EntryRow.Existing -> {
                            val selected = row.entry.displayPath in controller.selectedRpfPaths
                            ExistingEntryRow(
                                entry = row.entry,
                                controller = controller,
                                en = en,
                                selectionMode = controller.rpfSelectionMode,
                                selected = selected,
                                onTap = {
                                    if (controller.rpfSelectionMode) {
                                        controller.toggleRpfSelection(row.entry.displayPath)
                                    } else if (row.entry.kind == RpfEntryKind.DIRECTORY) {
                                        controller.currentFolderPath = row.entry.displayPath
                                        controller.searchQuery = ""
                                    } else if (row.entry.name.endsWith(".rpf", true)) {
                                        controller.openNestedArchive(row.entry)
                                    } else if (row.entry.name.endsWith(".ytd", true) && !row.entry.encrypted) {
                                        controller.openYtdEditor(row.entry, null)
                                    } else {
                                        controller.activeDialog = AppDialog.EntryActions(row.entry)
                                    }
                                },
                                onLongPress = { controller.toggleRpfSelection(row.entry.displayPath) },
                                onMenu = { controller.activeDialog = AppDialog.EntryActions(row.entry) }
                            )
                        }
                        is EntryRow.AddedFolder -> {
                            val selected = row.path in controller.selectedRpfPaths
                            StagedFolderRow(
                                path = row.path,
                                en = en,
                                selectionMode = controller.rpfSelectionMode,
                                selected = selected,
                                onTap = {
                                    if (controller.rpfSelectionMode) {
                                        controller.toggleRpfSelection(row.path)
                                    } else {
                                        controller.currentFolderPath = row.path
                                        controller.searchQuery = ""
                                    }
                                },
                                onLongPress = { controller.toggleRpfSelection(row.path) },
                                onMenu = { controller.activeDialog = AppDialog.StagedFolderActions(row.path) }
                            )
                        }
                        is EntryRow.AddedFile -> {
                            val selected = row.path in controller.selectedRpfPaths
                            StagedFileRow(
                                path = row.path,
                                sizeBytes = row.file.length(),
                                en = en,
                                selectionMode = controller.rpfSelectionMode,
                                selected = selected,
                                onTap = {
                                    if (controller.rpfSelectionMode) {
                                        controller.toggleRpfSelection(row.path)
                                    } else {
                                        val nm = row.path.substringAfterLast('/')
                                        when {
                                            nm.endsWith(".ytd", true) -> controller.openYtdEditor(null, row.path)
                                            AppHelpers.isXmlName(nm) -> controller.openXmlEditor(null, row.path)
                                            else -> controller.removeStagedAddition(row.path)
                                        }
                                    }
                                },
                                onLongPress = { controller.toggleRpfSelection(row.path) },
                                onRemove = { controller.removeStagedAddition(row.path) }
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 64.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }
                if (allRows.size > shownRows.size) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            OutlinedButton(onClick = { controller.visibleEntryLimit += 200 }) {
                                Text(
                                    tr(
                                        en,
                                        "Tampilkan lebih banyak (${allRows.size - shownRows.size})",
                                        "Show more (${allRows.size - shownRows.size})"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyArchiveView(
    en: Boolean,
    statusMessage: String,
    onOpenRpf: () -> Unit,
    onOpenStandaloneYtd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.FolderZip,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "RPF Editor",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onOpenRpf,
                modifier = Modifier.fillMaxWidth(0.75f).testTag("open_rpf_button"),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr(en, "Buka File RPF", "Open RPF File"))
            }
            OutlinedButton(
                onClick = onOpenStandaloneYtd,
                modifier = Modifier.fillMaxWidth(0.75f).testTag("open_ytd_standalone_button"),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr(en, "Buka File YTD", "Open YTD File"))
            }
        }
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = false,
        onClick = onClick,
        modifier = Modifier.testTag(tag),
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExistingEntryRow(
    entry: Rpf7Entry,
    controller: RpfEditorController,
    en: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onMenu: () -> Unit
) {
    val renamed = controller.stagedRenames[entry.displayPath]
    val shownName = renamed ?: entry.name
    val isDeleted = controller.isEntryDeleted(entry.displayPath)
    val isReplaced = entry.displayPath in controller.stagedReplacements
    val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.US)
    val icon = when {
        entry.kind == RpfEntryKind.DIRECTORY -> Icons.Rounded.Folder
        ext == "rpf" -> Icons.Rounded.FolderZip
        ext == "ytd" -> Icons.Rounded.Image
        ext == "yft" || ext == "ydd" -> Icons.Rounded.ViewInAr
        else -> Icons.Rounded.Description
    }
    val typeLabel = AppHelpers.entryTypeLabel(entry.name, entry.kind)

    val isYtd = ext == "ytd" && !entry.encrypted
    val stagedFile = controller.stagedReplacements[entry.displayPath]
    val effectiveSize = stagedFile?.length() ?: entry.displaySize
    val previewKey = if (isYtd) controller.ytdPreviewKey(entry) else null
    val previewBitmap = if (previewKey != null) controller.ytdRowPreviews[previewKey] else null
    if (isYtd && previewKey != null) {
        LaunchedEffect(previewKey) {
            controller.requestYtdRowPreview(entry)
        }
    }

    val rowBg = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    else androidx.compose.ui.graphics.Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = if (selectionMode) 4.dp else 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onTap() }
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (previewBitmap != null && !previewBitmap.isRecycled) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = shownName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (entry.kind == RpfEntryKind.DIRECTORY || ext == "rpf")
                        MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = shownName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isDeleted) ErrorColor else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (entry.encrypted) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = tr(en, "Terenkripsi", "Encrypted"),
                        modifier = Modifier.size(14.dp),
                        tint = WarningColor
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val meta = if (entry.kind == RpfEntryKind.DIRECTORY) {
                    "${entry.childCount} item"
                } else {
                    "$typeLabel • ${AppHelpers.formatSize(effectiveSize)}"
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isDeleted) StatusTag(tr(en, "HAPUS", "DELETE"), ErrorColor)
                else if (isReplaced) StatusTag(tr(en, "DIGANTI", "REPLACED"), SuccessColor)
                else if (renamed != null) StatusTag(tr(en, "DIUBAH", "RENAMED"), WarningColor)
            }
        }
        if (!selectionMode) {
            IconButton(onClick = onMenu) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = tr(en, "Opsi file", "File options"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StagedFolderRow(
    path: String,
    en: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onMenu: () -> Unit
) {
    val rowBg = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    else androidx.compose.ui.graphics.Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = if (selectionMode) 4.dp else 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(checked = selected, onCheckedChange = { onTap() })
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(path.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            StatusTag(tr(en, "FOLDER BARU", "NEW FOLDER"), SuccessColor)
        }
        if (!selectionMode) {
            IconButton(onClick = onMenu) {
                Icon(Icons.Rounded.MoreVert, contentDescription = tr(en, "Opsi folder", "Folder options"))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StagedFileRow(
    path: String,
    sizeBytes: Long,
    en: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onRemove: () -> Unit
) {
    val rowBg = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    else androidx.compose.ui.graphics.Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = if (selectionMode) 4.dp else 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(checked = selected, onCheckedChange = { onTap() })
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(path.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(AppHelpers.formatSize(sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StatusTag(tr(en, "BARU", "NEW"), SuccessColor)
            }
        }
        if (!selectionMode) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Close, contentDescription = tr(en, "Hapus file baru", "Remove new file"))
            }
        }
    }
}

@Composable
private fun StatusTag(label: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
