package com.gusndem.gta5tools.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.ui.theme.ErrorColor
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun YtdEditorScreen(
    state: YtdEditorState,
    controller: RpfEditorController,
    onAddTexture: () -> Unit,
    onReplaceTexture: (index: Int) -> Unit,
    onExtractTexture: (index: Int, asPng: Boolean) -> Unit,
    onExportSelectedTextures: (asPng: Boolean) -> Unit,
    onExportYtd: (convert: Boolean) -> Unit
) {
    val en = controller.isEnglish
    val linked = controller.modelYtdReturn
    val linkedBusy = linked != null && (controller.progress != null || controller.autoRebuildRunning)
    val filtered = remember(state.doc, state.docVersion, state.searchQuery, state.dirty, state.thumbs) {
        val q = state.searchQuery.trim().lowercase(Locale.US)
        state.doc.textures.mapIndexed { idx, tex -> idx to tex }.filter { (_, tex) ->
            q.isEmpty() || tex.name.lowercase(Locale.US).contains(q)
        }
    }
    val shown = remember(filtered, state.visibleLimit) { filtered.take(state.visibleLimit) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    BackHandler {
        if (controller.ytdSelectionMode) controller.clearYtdSelection()
        else controller.closeYtdEditor()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { controller.closeYtdEditor() }, enabled = !linkedBusy,
                        modifier = Modifier.testTag("close_ytd_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription =
                            if (linked != null) tr(en, "Kembali ke model 3D", "Return to 3D model") else tr(en, "Kembali", "Back"))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title + if (state.dirty) " •" else "",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${state.doc.textures.size} " + tr(en, "tekstur", "textures") + " • ${state.path}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.standaloneName == null || state.standaloneUri != null) {
                        IconButton(onClick = { controller.saveYtdEditor() },
                            enabled = !linkedBusy && linked?.rebuildFailed != true,
                            modifier = Modifier.testTag("save_ytd_button")) {
                            Icon(
                                Icons.Rounded.Save,
                                contentDescription = tr(en, "Simpan Langsung YTD", "Save YTD Directly"),
                                tint = if (state.dirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (linked != null) {
                    Text(
                        if (linked.rebuildFailed)
                            tr(en, "Auto-rebuild gagal. Muat ulang preview diblokir.", "Auto-rebuild failed. Preview reload blocked.")
                        else tr(en, "YTD pendamping • simpan lalu kembali ke 3D. Jika auto-rebuild mati, perubahan masih staging.",
                            "Companion YTD • save, then return to 3D. If auto-rebuild is off, edits remain staged."),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (linked.rebuildFailed) ErrorColor else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (controller.ytdSelectionMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .testTag("ytd_selection_bar")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { controller.clearYtdSelection() },
                                modifier = Modifier.testTag("ytd_selection_close")
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = tr(en, "Batal pilih", "Cancel selection"),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "${controller.selectedYtdIndices.size} " + tr(en, "dipilih", "selected"),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { controller.selectAllYtdIndices(filtered.map { it.first }) },
                                modifier = Modifier.testTag("ytd_select_all")
                            ) {
                                Icon(
                                    Icons.Rounded.SelectAll,
                                    contentDescription = tr(en, "Pilih semua", "Select all"),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            TextButton(
                                onClick = { onExportSelectedTextures(true) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("ytd_export_selected_png")
                            ) {
                                Text("PNG", color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            TextButton(
                                onClick = { onExportSelectedTextures(false) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("ytd_export_selected_dds")
                            ) {
                                Text("DDS", color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            IconButton(
                                onClick = { if (controller.selectedYtdIndices.isNotEmpty()) confirmBatchDelete = true },
                                modifier = Modifier.testTag("ytd_delete_selected")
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = { controller.ytdSelectionMode = true },
                            modifier = Modifier.testTag("ytd_select_mode_button"),
                            label = { Text(tr(en, "Pilih", "Select")) },
                            leadingIcon = { Icon(Icons.Rounded.Checklist, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = onAddTexture,
                            modifier = Modifier.testTag("add_texture_button"),
                            label = { Text(tr(en, "Tambah Tekstur", "Add Texture")) },
                            leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { onExportYtd(false) },
                            label = { Text("Export YTD") },
                            leadingIcon = { Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { onExportYtd(true) },
                            label = { Text(tr(en, "Konversi & Export", "Convert & Export")) },
                            leadingIcon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = { controller.ytdEditor = state.copy(searchQuery = it) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    placeholder = { Text(tr(en, "Cari tekstur…", "Search textures…")) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { controller.ytdEditor = state.copy(searchQuery = "") }) {
                                Icon(Icons.Rounded.Close, contentDescription = tr(en, "Hapus cari", "Clear search"))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.bodyMedium
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
            itemsIndexed(shown, key = { _, pair -> "${state.docVersion}_${pair.first}_${pair.second.name}" }) { _, (index, tex) ->
                val bmp = state.thumbs[index]
                val selected = index in controller.selectedYtdIndices
                LaunchedEffect(index, state.doc, state.docVersion) {
                    if (index !in state.thumbs) controller.ensureYtdThumb(index)
                }
                val rowBg = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else androidx.compose.ui.graphics.Color.Transparent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(rowBg)
                        .combinedClickable(
                            onClick = {
                                if (controller.ytdSelectionMode) controller.toggleYtdSelection(index)
                                else previewIndex = index
                            },
                            onLongClick = { controller.toggleYtdSelection(index) }
                        )
                        .padding(start = if (controller.ytdSelectionMode) 4.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (controller.ytdSelectionMode) {
                        Checkbox(
                            checked = selected,
                            onCheckedChange = { controller.toggleYtdSelection(index) }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = tex.name,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(Icons.Rounded.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tex.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${tex.width}×${tex.height} • ${tex.format.label} • ${AppHelpers.formatSize(tex.dataSize.toLong())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!controller.ytdSelectionMode) {
                        IconButton(onClick = { onExtractTexture(index, true) }) {
                            Icon(Icons.Rounded.Download, contentDescription = "PNG", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onReplaceTexture(index) }) {
                            Icon(Icons.Rounded.SwapHoriz, contentDescription = "Replace", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(start = 80.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            }
            if (filtered.size > shown.size) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        OutlinedButton(onClick = { controller.loadMoreYtdThumbs() }) {
                            Text(tr(en, "Tampilkan lebih banyak", "Show more"))
                        }
                    }
                }
            }
        }
    }

    val pIdx = previewIndex
    if (pIdx != null) {
        val tex = state.doc.textures.getOrNull(pIdx)
        if (tex != null) {
            var fullBmp by remember(pIdx, state.doc, state.docVersion) { mutableStateOf<Bitmap?>(null) }
            var loading by remember(pIdx, state.doc, state.docVersion) { mutableStateOf(true) }
            LaunchedEffect(pIdx, state.doc, state.docVersion) {
                loading = true
                controller.decodeYtdFullPreview(pIdx) { decoded ->
                    fullBmp = decoded
                    loading = false
                }
            }
            DisposableEffect(fullBmp) {
                val toDispose = fullBmp
                onDispose {
                    toDispose?.let { if (!it.isRecycled) it.recycle() }
                }
            }
            AlertDialog(
                onDismissRequest = { previewIndex = null },
                title = {
                    Text(
                        tex.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                fullBmp != null && !fullBmp!!.isRecycled -> Image(
                                    bitmap = fullBmp!!.asImageBitmap(),
                                    contentDescription = tex.name,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                                loading -> CircularProgressIndicator()
                                else -> Text(
                                    tr(en, "Pratinjau tidak tersedia untuk format ini.", "Preview unavailable for this format."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            "${tex.width}×${tex.height} • ${tex.format.label} • ${tex.levels} mip • ${AppHelpers.formatSize(tex.dataSize.toLong())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { onExtractTexture(pIdx, true) }) { Text("PNG") }
                        TextButton(onClick = { onExtractTexture(pIdx, false) }) { Text("DDS") }
                    }
                },
                confirmButton = {
                    Row {
                        TextButton(onClick = { previewIndex = null; onReplaceTexture(pIdx) }) {
                            Text("Replace")
                        }
                        TextButton(onClick = { previewIndex = null }) {
                            Text(tr(en, "Tutup", "Close"))
                        }
                    }
                }
            )
        }
    }

    if (confirmBatchDelete) {
        val count = controller.selectedYtdIndices.size
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text(tr(en, "Hapus $count tekstur?", "Delete $count textures?")) },
            text = {
                Text(
                    tr(
                        en,
                        "Tekstur terpilih akan dihapus dari ${state.title}. Perubahan berlaku setelah disimpan.",
                        "Selected textures will be removed from ${state.title}. Changes apply after saving."
                    )
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) { Text(tr(en, "Batal", "Cancel")) }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmBatchDelete = false
                    controller.deleteSelectedYtdTextures()
                }) {
                    Text(tr(en, "Hapus", "Delete"), color = ErrorColor)
                }
            }
        )
    }
}
