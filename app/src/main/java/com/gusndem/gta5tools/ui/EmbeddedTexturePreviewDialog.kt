package com.gusndem.gta5tools.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.EmbeddedTextureData
import com.gusndem.gta5tools.rpfeditor.EmbeddedTextureExport
import kotlin.math.roundToInt

/** One texture at a time: no thumbnails or pixel buffers retained by the inventory. */
@Composable
internal fun EmbeddedTexturePreviewDialog(
    state: ModelViewerState,
    data: EmbeddedTextureData,
    textureIndex: Int,
    controller: RpfEditorController,
    en: Boolean,
    onClose: () -> Unit
) {
    val t = data.info
    val canPreview = EmbeddedTextureExport.canPreview(data)
    val canPng = EmbeddedTextureExport.canPng(data)
    val canDds = EmbeddedTextureExport.canDds(data)
    // Key on the stable metadata rather than the newly constructed Slice wrapper.
    var bitmap by remember(state.model, t) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(state.model, t) { mutableStateOf(canPreview) }
    var previewFailed by remember(state.model, t) { mutableStateOf(false) }
    var exporting by remember(state.model, t) { mutableStateOf(false) }
    var message by remember(state.model, t) { mutableStateOf<String?>(null) }
    DisposableEffect(state.model, t) {
        var disposed = false
        if (canPreview) {
            controller.previewExecutor.execute {
                val result = try {
                    val (w, h, pixels) = EmbeddedTextureExport.preview(data)
                    Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
                } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
                controller.onUi {
                    if (disposed) result?.recycle() else {
                        bitmap = result
                        loading = false
                        previewFailed = result == null
                    }
                }
            }
        }
        onDispose {
            disposed = true
            bitmap?.recycle()
        }
    }

    fun finishExport(uri: Uri?, png: Boolean) {
        if (uri == null) { exporting = false; return }
        if (controller.modelViewer?.model !== state.model || uri in controller.modelInputUris ||
            uri == controller.selectedUri) {
            exporting = false
            message = tr(en, "Tujuan tidak valid. Pilih file baru.", "Invalid destination. Choose a new file.")
            return
        }
        if (png && !canPng || !png && !canDds) {
            exporting = false
            return
        }
        controller.worker.execute {
            val result = try {
                val out = controller.contentResolver.openOutputStream(uri, "wt")
                    ?: error("Cannot create destination file.")
                out.use {
                    if (png) EmbeddedTextureExport.writePng(data, it)
                    else EmbeddedTextureExport.writeDds(data, it)
                }
                tr(en, "Ekspor berhasil.", "Export complete.")
            } catch (e: Exception) {
                AppHelpers.describeError(tr(en, "Ekspor gagal", "Export failed"), e)
            } catch (_: OutOfMemoryError) {
                tr(en, "Memori tidak cukup. Ekspor gagal.", "Not enough memory. Export failed.")
            }
            controller.onUi {
                exporting = false
                message = result
                controller.toastRaw(result)
            }
        }
    }

    val pngPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        finishExport(it, true)
    }
    val ddsPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        finishExport(it, false)
    }
    fun launch(png: Boolean) {
        if (exporting) return
        val name = t.name.replace(Regex("[^A-Za-z0-9_.+-]"), "_").trim('.').take(100).ifEmpty { "texture" }
        message = null
        exporting = true
        try {
            if (png) pngPicker.launch("$name.png") else ddsPicker.launch("$name.dds")
        } catch (e: Exception) {
            exporting = false
            message = AppHelpers.describeError(tr(en, "Gagal membuka pemilih file", "Cannot open file picker"), e)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!exporting) onClose() },
        title = { Text(t.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${t.width} × ${t.height} · ${t.formatLabel} · ${t.levels} mip",
                    style = MaterialTheme.typography.bodyMedium)
                val bmp = bitmap
                when {
                    bmp != null && !bmp.isRecycled -> {
                        TextureZoomPreview(bmp, t.name, en)
                        Text(tr(en, "Preview ${bmp.width} × ${bmp.height} · PNG resolusi asli, DDS semua mip.",
                            "Preview ${bmp.width} × ${bmp.height} · PNG original resolution, DDS all mips."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    loading -> Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    previewFailed -> Text(tr(en, "Tekstur gagal didecode.", "Texture decode failed."))
                    else -> Text(tr(en, "Format belum mendukung preview/PNG.", "Format does not support preview/PNG."))
                }
                if (canPreview && !canPng) Text(tr(en, "PNG dibatasi hingga 16,8 juta piksel.",
                    "PNG limited to 16.8 million pixels."), style = MaterialTheme.typography.bodySmall)
                if (state.fileKind == com.gusndem.gta5tools.rpfeditor.ModelFileKind.YFT) {
                    EmbeddedYftReplaceAction(state, textureIndex, controller, en,
                        enabled = !exporting, onBusy = { exporting = it }, onMessage = { message = it })
                }
                if (exporting) Text(tr(en, "Memproses file…", "Processing file…"),
                    style = MaterialTheme.typography.bodySmall)
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { launch(true) }, enabled = canPng && !exporting,
                    modifier = Modifier.testTag("embedded_export_png")) { Text("PNG") }
                TextButton(onClick = { launch(false) }, enabled = canDds && !exporting,
                    modifier = Modifier.testTag("embedded_export_dds")) { Text("DDS") }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, enabled = !exporting) { Text(tr(en, "Kembali", "Back")) }
        }
    )
}

@Composable
private fun TextureZoomPreview(bitmap: Bitmap, name: String, en: Boolean) {
    var zoom by remember(bitmap) { mutableStateOf(1f) }
    var translation by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var viewport by remember(bitmap) { mutableStateOf(IntSize.Zero) }
    fun applyZoom(next: Float, pan: Offset = Offset.Zero) {
        zoom = next.coerceIn(1f, 4f)
        val x = viewport.width * (zoom - 1f) / 2f
        val y = viewport.height * (zoom - 1f) / 2f
        translation = Offset((translation.x + pan.x).coerceIn(-x, x),
            (translation.y + pan.y).coerceIn(-y, y))
    }
    val transform = rememberTransformableState { zoomChange, pan, _ ->
        applyZoom(zoom * zoomChange, pan)
    }
    Column {
        Box(Modifier.fillMaxWidth().height(220.dp).clipToBounds()
            .onSizeChanged { viewport = it; applyZoom(zoom) }
            .background(Color(0xFFD4D4D4)).transformable(transform)
            .testTag("embedded_texture_preview"), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val cell = 12.dp.toPx()
                val columns = (size.width / cell).toInt() + 1
                val rows = (size.height / cell).toInt() + 1
                for (y in 0 until rows) for (x in 0 until columns) {
                    if ((x + y) % 2 == 0) drawRect(Color(0xFF909090),
                        topLeft = Offset(x * cell, y * cell), size = Size(cell, cell))
                }
            }
            Image(bitmap.asImageBitmap(), contentDescription = name,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom; scaleY = zoom
                    translationX = translation.x; translationY = translation.y
                }, contentScale = ContentScale.Fit)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { applyZoom(zoom / 1.5f) }, enabled = zoom > 1f) { Text("−") }
            Text("${(zoom * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { applyZoom(zoom * 1.5f) }, enabled = zoom < 4f) { Text("+") }
            TextButton(onClick = { zoom = 1f; translation = Offset.Zero }) {
                Text(tr(en, "Reset", "Reset"))
            }
        }
    }
}
