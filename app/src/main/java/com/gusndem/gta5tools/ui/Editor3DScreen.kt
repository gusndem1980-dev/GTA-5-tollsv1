package com.gusndem.gta5tools.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gusndem.gta5tools.rpfeditor.EmbeddedPayloadStatus
import com.gusndem.gta5tools.rpfeditor.ModelGlView
import com.gusndem.gta5tools.rpfeditor.ModelFileKind
import com.gusndem.gta5tools.rpfeditor.ModelInspection
import com.gusndem.gta5tools.rpfeditor.ModelInspectionRules
import com.gusndem.gta5tools.rpfeditor.ModelQuickSearch
import com.gusndem.gta5tools.rpfeditor.PreviewBackground
import com.gusndem.gta5tools.rpfeditor.PreviewCameraPreset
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
    val shown by remember(controller) {
        derivedStateOf {
            val query = controller.editor3dSearchQuery
            if (query.isBlank()) parts.toList()
            else parts.filter { ModelQuickSearch.matches(query, it.label, it.entry?.displayPath.orEmpty()) }
        }
    }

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
                EmbeddedBackupAction(controller)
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
        EmbeddedBackupAction(controller)
        OutlinedTextField(
            value = controller.editor3dSearchQuery,
            onValueChange = { controller.editor3dSearchQuery = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("editor3d_quick_search"),
            singleLine = true,
            placeholder = { Text(tr(en, "Cari nama file…", "Search file name…")) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (controller.editor3dSearchQuery.isNotBlank()) IconButton(
                    onClick = { controller.editor3dSearchQuery = "" },
                    modifier = Modifier.testTag("editor3d_search_clear")
                ) { Icon(Icons.Rounded.Close, contentDescription = tr(en, "Hapus pencarian", "Clear search")) }
            }
        )
        if (controller.editor3dSearchQuery.isNotBlank()) Text(
            tr(en, "${shown.size} dari ${parts.size} file", "${shown.size} of ${parts.size} files"),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (shown.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (controller.editor3dSearchQuery.isNotBlank()) tr(en,
                        "Tidak ada file yang cocok.", "No matching files.")
                    else tr(en, "Tidak ada file YFT, YDD, YDR, atau YTD di arsip ini.",
                        "No YFT, YDD, YDR, or YTD files found here."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().testTag("editor3d_list")) {
                items(shown, key = { "${it.badge}_${it.label}_${it.entry?.index ?: 0}" }) { part ->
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
    onEditPairYtd: (Rpf7Entry, String?) -> Unit,
    onClose: () -> Unit
) {
    val en = controller.isEnglish
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val glView = remember { ModelGlView(context) }
    val captureSession = remember(state.model) { AtomicBoolean(true) }
    val archiveEntry = state.entry
    val previewOnly = archiveEntry == null || state.fileKind == ModelFileKind.YDR
    var showInfo by remember(state.model) { mutableStateOf(false) }
    var showEmbedded by remember(state.model) { mutableStateOf(false) }
    var showParts by remember(state.model) { mutableStateOf(false) }
    var showView by remember(state.model) { mutableStateOf(false) }
    var showYtdChoices by remember(state.model) { mutableStateOf(false) }
    var autoRotate by remember(state.model) { mutableStateOf(false) }
    val latestAutoRotate by rememberUpdatedState(autoRotate)
    var photoPreview by remember(state.model) { mutableStateOf<Bitmap?>(null) }
    var photoCaptureBusy by remember(state.model) { mutableStateOf(false) }
    val companions = remember(state.entry, controller.archive, controller.versionTick) {
        if (archiveEntry == null) emptyList() else ModelYtdLink.companions(controller.archive?.entries.orEmpty(), archiveEntry)
            .filterNot { controller.isEntryDeleted(it.displayPath) }
    }
    var inspection by remember(state.model) { mutableStateOf(ModelInspection()) }
    fun applyInspection(next: ModelInspection) {
        inspection = ModelInspectionRules.normalize(state.model, state.pedModelIndex, next)
        glView.setInspection(inspection)
    }

    val photoName = remember(state.title) {
        val base = state.title.substringAfterLast('/').substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(48)
            .ifBlank { "model" }
        "${base}_preview.png"
    }
    val savePhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val bitmap = photoPreview
        if (uri != null && bitmap != null) {
            val saved = runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("Cannot open the selected output.")
                output.use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        "PNG encoding failed."
                    }
                }
            }
            if (saved.isSuccess) {
                photoPreview = null
                controller.toast("Preview PNG berhasil disimpan.", "Preview PNG saved.")
            } else {
                controller.toast("Gagal menyimpan PNG: ${saved.exceptionOrNull()?.message}",
                    "PNG save failed: ${saved.exceptionOrNull()?.message}")
            }
        }
    }

    fun capturePhoto() {
        if (photoCaptureBusy) return
        val width = glView.width
        val height = glView.height
        if (width <= 0 || height <= 0) {
            controller.toast("Preview belum siap diambil.", "Preview is not ready to capture.")
            return
        }
        if (width.toLong() * height.toLong() > 16_777_216L) {
            controller.toast("Resolusi layar melebihi batas foto 16 MP.",
                "Screen resolution exceeds the 16 MP photo limit.")
            return
        }
        val bitmap = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            controller.toast("Memori tidak cukup untuk mengambil foto.",
                "Not enough memory to capture the preview.")
            return
        }
        photoCaptureBusy = true
        glView.requestRender()
        try {
            PixelCopy.request(glView, bitmap, { result ->
                photoCaptureBusy = false
                if (!captureSession.get()) {
                    bitmap.recycle()
                } else if (result == PixelCopy.SUCCESS) {
                    photoPreview = bitmap
                } else {
                    bitmap.recycle()
                    controller.toast("Pengambilan foto gagal (kode $result).",
                        "Photo capture failed (code $result).")
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: RuntimeException) {
            photoCaptureBusy = false
            bitmap.recycle()
            controller.toast("Permukaan preview belum siap. Coba lagi.",
                "Preview surface is not ready. Try again.")
        }
    }

    BackHandler(onBack = onClose)

    if (showInfo) ModelInfoDialog(state, en, onEmbedded = { showInfo = false; showEmbedded = true },
        onClose = { showInfo = false })
    if (showEmbedded) EmbeddedTexturesDialog(state, controller, en) { showEmbedded = false; showInfo = true }
    if (showParts) ModelPartsDialog(state, en, inspection.selectedPart, onSelect = {
        applyInspection(inspection.copy(selectedPart = it, isolate = inspection.isolate && it != null))
        showParts = false
    }, onClose = { showParts = false })
    val selectedTexture = inspection.selectedPart?.let { state.model.geometries.getOrNull(it)?.textureName }
    if (showYtdChoices) AlertDialog(
        onDismissRequest = { showYtdChoices = false },
        title = { Text(tr(en, "YTD pendamping", "Companion YTD")) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text(tr(en, "Pilih dictionary eksternal di folder model ini. Tekstur tertanam tidak diedit.",
                    "Choose an external dictionary in this model's directory. Embedded textures are not edited."),
                    style = MaterialTheme.typography.bodySmall)
                for (pair in companions) {
                    TextButton(onClick = {
                        showYtdChoices = false
                        onEditPairYtd(pair, selectedTexture)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(pair.name)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showYtdChoices = false }) { Text(tr(en, "Batal", "Cancel")) } }
    )
    if (showView) ModelViewDialog(state, en, inspection, autoRotate,
        onChange = ::applyInspection,
        onAutoRotate = {
            autoRotate = it
            glView.setAutoRotate(it)
        },
        onCamera = { glView.setCameraPreset(it) }, onClose = { showView = false })
    photoPreview?.let { bitmap ->
        ModelPhotoPreviewDialog(bitmap, en,
            onSave = { savePhotoLauncher.launch(photoName) },
            onClose = { photoPreview = null })
    }

    DisposableEffect(state.model, lifecycleOwner) {
        captureSession.set(true)
        glView.showModel(state.model)
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    glView.onResume()
                    glView.setAutoRotate(latestAutoRotate)
                }
                Lifecycle.Event.ON_PAUSE -> glView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        glView.onWireframeUnavailable = {
            inspection = inspection.copy(wireframe = false)
            glView.setInspection(inspection)
            controller.toast("Wireframe tidak dapat dialokasikan.", "Unable to allocate wireframe.")
        }
        onDispose {
            captureSession.set(false)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            glView.onWireframeUnavailable = null
            glView.setAutoRotate(false)
            autoRotate = false
            photoPreview = null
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
                IconButton(
                    onClick = ::capturePhoto,
                    enabled = !photoCaptureBusy,
                    modifier = Modifier.testTag("model_photo_button")
                ) {
                    Icon(Icons.Rounded.PhotoCamera,
                        contentDescription = tr(en, "Ambil foto preview", "Capture preview photo"),
                        tint = Color.White)
                }
                TextButton(onClick = { showInfo = true }, modifier = Modifier.testTag("model_info_button")) {
                    Text("Info", color = Color.White)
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
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = { showParts = true }, modifier = Modifier.weight(1f).testTag("model_parts_button")) {
                        Text(inspection.selectedPart?.let {
                            tr(en, "Bagian", "Part") + " ${it + 1}"
                        } ?: tr(en, "Bagian", "Parts"), color = Color.White, maxLines = 1)
                    }
                    if (inspection.selectedPart != null) {
                        TextButton(onClick = { applyInspection(inspection.copy(isolate = !inspection.isolate)) },
                            modifier = Modifier.weight(1f).testTag("model_isolate_button")) {
                            Text(if (inspection.isolate) tr(en, "Semua", "Show all") else tr(en, "Isolasi", "Isolate"),
                                color = Color.White, maxLines = 1)
                        }
                    }
                    TextButton(onClick = { showView = true }, modifier = Modifier.weight(1f).testTag("model_view_button")) {
                        Text(tr(en, "Tampilan", "View"), color = Color.White)
                    }
                }
                if (inspection.wireframe) Text("Wireframe", color = Color(0xFF9BE8F0),
                    style = MaterialTheme.typography.bodySmall)
                if ((state.isPed && (state.pedModelCount > 1 || state.pedTextureCount > 1)) ||
                    (state.fileKind == ModelFileKind.YFT && (state.paintCombos.isNotEmpty() || state.liveryTextures.isNotEmpty()))) Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.isPed && state.pedModelCount > 1) {
                        FilledTonalButton(
                            onClick = {
                                val next = (state.pedModelIndex + 1) % state.pedModelCount
                                inspection = ModelInspectionRules.normalize(state.model, next, inspection)
                                glView.setInspection(inspection)
                                controller.modelViewer = state.copy(pedModelIndex = next)
                                glView.setPedOutfit(next, state.pedTextureIndex)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(tr(en, "Baju", "Outfit") + " ${state.pedModelIndex + 1}/${state.pedModelCount}")
                        }
                    }
                    if (state.isPed && state.pedTextureCount > 1) {
                        FilledTonalButton(
                            onClick = {
                                val next = (state.pedTextureIndex + 1) % state.pedTextureCount
                                controller.modelViewer = state.copy(pedTextureIndex = next)
                                glView.setPedOutfit(state.pedModelIndex, next)
                            },
                            modifier = Modifier.weight(1f).testTag("ped_texture_variant_button")
                        ) {
                            Text(tr(en, "Tekstur", "Style") + " ${state.pedTextureIndex + 1}/${state.pedTextureCount}")
                        }
                    }
                    if (state.fileKind == ModelFileKind.YFT && state.paintCombos.isNotEmpty()) {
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
                if (previewOnly) Text(
                    if (state.fileKind == ModelFileKind.YDR && companions.isNotEmpty())
                        tr(en, "Model read-only • YTD pendamping dapat diedit", "Read-only model • companion YTD editable")
                    else tr(en, "Mode preview • file asli tidak diubah", "Preview mode • original files unchanged"),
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
                    if (companions.isNotEmpty()) {
                        TextButton(onClick = {
                            if (companions.size == 1) onEditPairYtd(companions.single(), selectedTexture)
                            else showYtdChoices = true
                        }, modifier = Modifier.weight(1f).testTag("model_companion_ytd_button")) {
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

@Composable
private fun ModelInfoDialog(state: ModelViewerState, en: Boolean, onEmbedded: () -> Unit, onClose: () -> Unit) {
    val m = state.model
    fun mib(bytes: Long) = String.format(java.util.Locale.US, "%.2f MiB", bytes / (1024.0 * 1024.0))
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(en, "Informasi model", "Model information")) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(state.title, fontWeight = FontWeight.Medium)
                Text(tr(en, "Format", "Format") + ": ${state.fileKind.name}")
                Text(tr(en, "Sumber", "Source") + ": " +
                    if (state.entry == null) tr(en, "File lepas", "Loose file") else "RPF")
                Text(tr(en, "Bagian terlihat (awal)", "Visible parts (initial)") + ": ${m.visibleParts}")
                Text(tr(en, "Bagian dimuat", "Loaded parts") + ": ${m.geometries.size}")
                Text(tr(en, "Vertex preview", "Preview vertices") + ": ${m.previewVertexCount}")
                Text(tr(en, "Segitiga preview", "Preview triangles") + ": ${m.previewTriangleCount}")
                Text(tr(en, "Tekstur YTD terdeteksi", "Detected YTD textures") + ": ${m.ytdTextureCount}")
                Text(tr(en, "Tekstur hasil decode", "Decoded textures") + ": ${m.textures.size}")
                Text(tr(en, "Tekstur tertanam terdeteksi", "Detected embedded textures") +
                    ": ${m.embeddedTextures.textures.size}", modifier = Modifier.testTag("embedded_texture_count"))
                if (m.embeddedTextures.incomplete) Text(tr(en, "Pemeriksaan tekstur tertanam tidak lengkap.",
                    "Embedded texture inspection incomplete."), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onEmbedded, modifier = Modifier.testTag("embedded_textures_button")) {
                    Text(tr(en, "Lihat tekstur tertanam", "View embedded textures"))
                }
                if (state.fileKind == ModelFileKind.YDR && state.entry != null) {
                    Text(tr(en, "YTD tambahan diperiksa", "Additional YTDs checked") + ": ${m.sharedYtdScanned}")
                    Text(tr(en, "YTD tambahan cocok", "Matching additional YTDs") + ": ${m.sharedYtdMatched}")
                }
                HorizontalDivider()
                Text(tr(en, "Data geometri", "Geometry data") + ": ${mib(m.previewGeometryBytes)}")
                Text(tr(en, "Data piksel ARGB", "ARGB pixel data") + ": ${mib(m.previewTextureBytes)}")
                Text(tr(en, "Ukuran data preview, bukan total RAM/VRAM.", "Preview data size, not total RAM/VRAM."),
                    style = MaterialTheme.typography.bodySmall)
                Text(tr(en, "Hitungan mencakup varian yang dimuat dan geometri tambahan preview.",
                    "Counts include loaded variants and generated preview geometry."),
                    style = MaterialTheme.typography.bodySmall)
                if (m.missingTextures.isNotEmpty()) {
                    HorizontalDivider()
                    Text(tr(en, "Tekstur tidak tersedia", "Unavailable textures") + ": ${m.missingTextures.size}")
                    m.missingTextures.take(30).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (m.missingTextures.size > 30) Text("… +${m.missingTextures.size - 30}")
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } }
    )
}

@Composable
private fun EmbeddedTexturesDialog(state: ModelViewerState, controller: RpfEditorController, en: Boolean, onClose: () -> Unit) {
    val scan = state.model.embeddedTextures
    var selectedIndex by remember(scan) { mutableStateOf<Int?>(null) }
    val index = selectedIndex
    val selected = index?.let { scan.payload(it) }
    if (selected != null && index != null) {
        EmbeddedTexturePreviewDialog(state, selected, index, controller, en) { selectedIndex = null }
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(en, "Tekstur tertanam", "Embedded textures")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr(en, "Pilih tekstur untuk preview, ekspor atau simpan salinan model baru.",
                    "Select a texture to preview, export or save a new model copy."),
                    style = MaterialTheme.typography.bodySmall)
                if (state.fileKind == ModelFileKind.YFT) Text(
                    tr(en, "Drawable utama saja; fragment tambahan belum diperiksa.",
                        "Primary drawable only; additional fragments not inspected."),
                    style = MaterialTheme.typography.bodySmall)
                if (scan.incomplete) Text(tr(en, "Sebagian dictionary tidak dapat diperiksa.",
                    "Some dictionaries could not be inspected."), color = MaterialTheme.colorScheme.error)
                if (scan.textures.isEmpty()) Text(tr(en, "Tidak ada tekstur tertanam terdeteksi.",
                    "No embedded textures detected."))
                else LazyColumn(Modifier.heightIn(max = 350.dp).testTag("embedded_textures_list")) {
                    itemsIndexed(scan.textures) { index, t ->
                        val available = scan.payload(index) != null
                        Column(Modifier.fillMaxWidth()
                            .clickable(enabled = available) { selectedIndex = index }
                            .padding(vertical = 8.dp).testTag("embedded_texture_row_$index"),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(t.name, fontWeight = FontWeight.Medium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                            Text("${t.width} × ${t.height} · ${t.formatLabel} · ${t.levels} mip",
                                style = MaterialTheme.typography.bodySmall)
                            Text(when (t.status) {
                                EmbeddedPayloadStatus.IN_RANGE -> tr(en, "Rentang data valid", "Data range valid") +
                                    " · ${t.payloadBytes} B"
                                EmbeddedPayloadStatus.UNKNOWN_FORMAT -> tr(en, "Format belum dikenal", "Unknown format")
                                EmbeddedPayloadStatus.INVALID_PAYLOAD -> tr(en, "Layout atau rentang data tidak didukung",
                                    "Unsupported layout or data range")
                            }, style = MaterialTheme.typography.labelSmall,
                                color = if (t.status == EmbeddedPayloadStatus.IN_RANGE)
                                    MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                            if (available) Text(tr(en, "Preview / Ekspor", "Preview / Export"),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            else if (t.status == EmbeddedPayloadStatus.IN_RANGE) Text(
                                tr(en, "Data tidak tersedia untuk preview (batas memori/layout).",
                                    "Payload unavailable for preview (memory/layout limit)."),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr(en, "Kembali", "Back")) } }
    )
}

@Composable
private fun ModelPartsDialog(
    state: ModelViewerState, en: Boolean, selected: Int?,
    onSelect: (Int?) -> Unit, onClose: () -> Unit
) {
    val visible = remember(state.model, state.pedModelIndex) {
        ModelInspectionRules.visibleParts(state.model, state.pedModelIndex)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(en, "Bagian model", "Model parts")) },
        text = {
            Column {
                Text(tr(en, "Pilih geometri untuk menyorotnya. Nomor adalah indeks preview.",
                    "Select a geometry to highlight it. Numbers are preview indices."),
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { onSelect(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr(en, "Tampilkan semua · hapus seleksi", "Show all · clear selection"))
                }
                LazyColumn(Modifier.heightIn(max = 350.dp)) {
                    items(visible, key = { it }) { idx ->
                        val g = state.model.geometries[idx]
                        Column(
                            Modifier.fillMaxWidth()
                                .background(if (idx == selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .clickable { onSelect(idx) }
                                .padding(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            Text(tr(en, "Bagian", "Part") + " ${idx + 1}" +
                                (g.pedComponent?.let { " · $it" } ?: ""), fontWeight = FontWeight.Medium)
                            Text(g.textureName ?: tr(en, "Tanpa tekstur", "No texture"),
                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${g.vertices.size / 8} vertices · ${g.indices.size / 3} tris",
                                style = MaterialTheme.typography.labelSmall)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr(en, "Tutup", "Close")) } }
    )
}

@Composable
private fun ModelPhotoPreviewDialog(
    bitmap: Bitmap, en: Boolean, onSave: () -> Unit, onClose: () -> Unit
) {
    DisposableEffect(bitmap) {
        onDispose { if (!bitmap.isRecycled) bitmap.recycle() }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(en, "Foto preview", "Preview photo")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${bitmap.width} × ${bitmap.height} PNG",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = tr(en, "Hasil foto model 3D", "3D model photo preview"),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    contentScale = ContentScale.Fit
                )
                Text(tr(en, "Hanya area viewport 3D yang disimpan; kontrol aplikasi tidak ikut.",
                    "Only the 3D viewport is saved; app controls are excluded."),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, modifier = Modifier.testTag("save_model_photo_button")) {
                Text(tr(en, "Simpan PNG", "Save PNG"))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(tr(en, "Tutup", "Close")) }
        }
    )
}

@Composable
private fun ModelViewDialog(
    state: ModelViewerState, en: Boolean, options: ModelInspection, autoRotate: Boolean,
    onChange: (ModelInspection) -> Unit, onAutoRotate: (Boolean) -> Unit,
    onCamera: (PreviewCameraPreset) -> Unit, onClose: () -> Unit
) {
    val canWire = ModelInspectionRules.canWireframe(state.model, state.pedModelIndex, options)
    fun cameraName(p: PreviewCameraPreset) = when (p) {
        PreviewCameraPreset.DEFAULT -> tr(en, "Reset", "Reset")
        PreviewCameraPreset.FRONT -> tr(en, "Depan", "Front")
        PreviewCameraPreset.REAR -> tr(en, "Belakang", "Rear")
        PreviewCameraPreset.LEFT -> tr(en, "Kiri", "Left")
        PreviewCameraPreset.RIGHT -> tr(en, "Kanan", "Right")
        PreviewCameraPreset.TOP -> tr(en, "Atas", "Top")
    }
    fun bgName(b: PreviewBackground) = when (b) {
        PreviewBackground.DEFAULT -> tr(en, "Default", "Default")
        PreviewBackground.BLACK -> tr(en, "Hitam", "Black")
        PreviewBackground.GRAY -> tr(en, "Abu-abu", "Gray")
        PreviewBackground.WHITE -> tr(en, "Putih", "White")
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(en, "Tampilan 3D", "3D view")) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr(en, "Mode render", "Render mode"), fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!options.wireframe) FilledTonalButton(onClick = { onChange(options.copy(wireframe = false)) }, modifier = Modifier.weight(1f)) {
                        Text(tr(en, "Tekstur", "Textured"))
                    } else OutlinedButton(onClick = { onChange(options.copy(wireframe = false)) }, modifier = Modifier.weight(1f)) {
                        Text(tr(en, "Tekstur", "Textured"))
                    }
                    if (options.wireframe) FilledTonalButton(onClick = { onChange(options.copy(wireframe = false)) }, modifier = Modifier.weight(1f)) {
                        Text("Wireframe", maxLines = 1)
                    } else OutlinedButton(onClick = { onChange(options.copy(wireframe = true)) },
                        enabled = canWire, modifier = Modifier.weight(1f).testTag("wireframe_button")) {
                        Text("Wireframe", maxLines = 1)
                    }
                }
                if (!canWire) Text(tr(en, "Model terlalu besar untuk wireframe. Isolasi satu bagian dahulu.",
                    "Model exceeds the wireframe limit. Isolate one part first."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr(en, "Rotasi otomatis", "Auto rotate"), fontWeight = FontWeight.Medium)
                        Text(tr(en, "Aktif hanya selama preview dibuka.", "Runs only while the preview is open."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = autoRotate, onCheckedChange = onAutoRotate,
                        modifier = Modifier.testTag("model_auto_rotate_switch"))
                }
                HorizontalDivider()
                Text(tr(en, "Kamera", "Camera"), fontWeight = FontWeight.Medium)
                for (row in PreviewCameraPreset.values().toList().chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (preset in row) TextButton(onClick = { onCamera(preset); onClose() },
                            modifier = Modifier.weight(1f)) { Text(cameraName(preset), maxLines = 1) }
                    }
                }
                HorizontalDivider()
                Text(tr(en, "Latar", "Background"), fontWeight = FontWeight.Medium)
                for (row in PreviewBackground.values().toList().chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (bg in row) {
                            if (bg == options.background) FilledTonalButton(
                                onClick = { onChange(options.copy(background = bg)) }, modifier = Modifier.weight(1f)) {
                                Text(bgName(bg), maxLines = 1)
                            } else OutlinedButton(
                                onClick = { onChange(options.copy(background = bg)) }, modifier = Modifier.weight(1f)) {
                                Text(bgName(bg), maxLines = 1)
                            }
                        }
                    }
                }
                TextButton(onClick = {
                    onChange(ModelInspection())
                    onAutoRotate(false)
                    onCamera(PreviewCameraPreset.DEFAULT)
                    onClose()
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr(en, "Reset semua tampilan", "Reset entire view"))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr(en, "Selesai", "Done")) } }
    )
}
