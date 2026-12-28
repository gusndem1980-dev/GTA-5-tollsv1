package com.gusndem.gta5tools.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.gusndem.gta5tools.rpfeditor.ModelGlView
import com.gusndem.gta5tools.rpfeditor.ModelFileKind
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry

@Composable
internal fun Editor3DScreen(
    controller: RpfEditorController,
    onOpenRpfFor3D: () -> Unit,
    onOpenLooseModel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val en = controller.isEnglish
    val parts = controller.editor3dParts

    if (controller.archive == null) {
        Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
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
                        Icons.Rounded.ViewInAr,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Text(tr(en, "3D Studio", "3D Studio"), style = MaterialTheme.typography.titleLarge)
                Text(
                    text = tr(en, "Buka RPF atau model YFT, YDD, dan YDR.", "Open an RPF or a YFT, YDD, or YDR model."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onOpenRpfFor3D,
                    modifier = Modifier.testTag("open_rpf_3d_button"),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr(en, "Buka RPF", "Open RPF"))
                }
                OutlinedButton(onClick = onOpenLooseModel,
                    modifier = Modifier.testTag("open_loose_model_button")) {
                    Icon(Icons.Rounded.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr(en, "Buka model lepas", "Open loose model"))
                }
                Text(tr(en, "Pilih satu model dan YTD pendamping (opsional). Hanya preview.",
                    "Choose one model and optional companion YTDs. Preview only."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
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
                        text = controller.editor3dSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (controller.archiveStack.isNotEmpty()) {
                    TextButton(onClick = { controller.navigateToParent() }) {
                        Text(tr(en, "Induk", "Parent"))
                    }
                } else {
                    TextButton(onClick = onOpenRpfFor3D) {
                        Text(tr(en, "Ganti", "Open"))
                    }
                }
            }
        }
        OutlinedButton(onClick = onOpenLooseModel,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("open_loose_model_button")) {
            Text(tr(en, "Buka model lepas", "Open loose model"))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (parts.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    tr(en, "Tidak ada file YFT, YDD, YDR, atau YTD di arsip ini.", "No YFT, YDD, YDR, or YTD files found here."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().testTag("editor3d_list")) {
                items(parts, key = { "${it.badge}_${it.label}_${it.entry?.index ?: 0}" }) { part ->
                    val icon = when (part.badge) {
                        "YTD" -> Icons.Rounded.Image
                        "RPF" -> Icons.Rounded.FolderZip
                        else -> Icons.Rounded.ViewInAr
                    }
                    val e = part.entry
                    val isYtd = part.badge == "YTD" && e != null && !e.encrypted
                    val previewKey = if (isYtd) controller.ytdPreviewKey(e!!) else null
                    val previewBitmap = if (previewKey != null) controller.ytdRowPreviews[previewKey] else null
                    if (isYtd && previewKey != null && e != null) {
                        LaunchedEffect(previewKey) {
                            controller.requestYtdRowPreview(e)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val entry = part.entry ?: return@clickable
                                when (part.action) {
                                    "VIEW" -> controller.openModelViewer(entry)
                                    "YTD" -> controller.openYtdEditor(entry, null)
                                    "OPEN" -> controller.openNestedArchive(entry)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                                    contentDescription = part.label,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(part.label, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${part.badge} • ${part.subtitle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 68.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ModelViewerOverlay(
    state: ModelViewerState,
    controller: RpfEditorController,
    onExtractModel: (Rpf7Entry) -> Unit,
    onReplaceModel: (Rpf7Entry) -> Unit,
    onEditPairYtd: (Rpf7Entry) -> Unit,
    onClose: () -> Unit
) {
    val en = controller.isEnglish
    val context = LocalContext.current
    val glView = remember { ModelGlView(context) }
    val archiveEntry = state.entry
    val previewOnly = archiveEntry == null || state.fileKind == ModelFileKind.YDR

    BackHandler(onBack = onClose)

    DisposableEffect(state.model) {
        glView.onResume()
        glView.showModel(state.model)
        onDispose {
            glView.clearModel()
            glView.onPause()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0B0E14))) {
        AndroidView(
            factory = { glView },
            modifier = Modifier.fillMaxSize()
        )

        // Minimal top overlay bar
        Surface(
            color = Color(0xCC11151D),
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("close_3d_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr(en, "Kembali", "Back"), tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = state.subtitle + " • " + tr(en, "Geser: putar, Cubit: zoom", "Drag: rotate, Pinch: zoom"),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Minimal bottom controls
        Surface(
            color = Color(0xCC11151D),
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.isPed && state.pedModelCount > 1) {
                        FilledTonalButton(
                            onClick = {
                                val next = (state.pedModelIndex + 1) % state.pedModelCount
                                controller.modelViewer = state.copy(pedModelIndex = next)
                                glView.setPedOutfit(next, state.pedTextureIndex)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Outfit ${state.pedModelIndex + 1}/${state.pedModelCount}")
                        }
                    } else if (state.fileKind == ModelFileKind.YFT && state.paintCombos.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                val next = (state.paintIndex + 1) % state.paintCombos.size
                                val c = state.paintCombos[next]
                                controller.modelViewer = state.copy(paintIndex = next)
                                glView.setPaintOverride(c[0], c[1])
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ColorLens, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(en, "Warna", "Color") + " ${state.paintIndex + 1}/${state.paintCombos.size}")
                        }
                    }
                    if (state.fileKind == ModelFileKind.YFT && state.liveryTextures.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                val next = (state.liveryIndex + 1) % (state.liveryTextures.size + 1)
                                controller.modelViewer = state.copy(liveryIndex = next)
                                glView.setLiveryOverride(if (next == 0) null else state.liveryTextures[next - 1])
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Livery ${if (state.liveryIndex == 0) "Off" else state.liveryIndex}")
                        }
                    }
                }
                if (state.model.missingTextures.isNotEmpty()) {
                    Text(tr(en, "${state.model.missingTextures.size} tekstur tidak tersedia",
                        "${state.model.missingTextures.size} textures unavailable"),
                        color = Color(0xFFFBBF24), style = MaterialTheme.typography.bodySmall)
                }
                if (previewOnly) Text(tr(en, "Mode preview • file asli tidak diubah",
                    "Preview mode • original files unchanged"),
                    color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodySmall)
                if (archiveEntry != null) Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = { onExtractModel(archiveEntry) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text(tr(en, "Ekstrak", "Extract"), color = Color.White)
                    }
                    if (!previewOnly) TextButton(onClick = { onReplaceModel(archiveEntry) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text("Replace", color = Color.White)
                    }
                    if (!previewOnly && state.pairEntry != null) {
                        TextButton(onClick = { onEditPairYtd(state.pairEntry) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                            Spacer(Modifier.width(4.dp))
                            Text("YTD", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}
