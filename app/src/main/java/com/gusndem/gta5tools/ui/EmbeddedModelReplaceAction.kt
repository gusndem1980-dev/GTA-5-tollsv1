package com.gusndem.gta5tools.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.EmbeddedDdsPayload
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

private data class PendingModelReplacement(val dds: Uri, val payload: EmbeddedDdsPayload)

@Composable
internal fun EmbeddedModelReplaceAction(
    state: ModelViewerState, textureIndex: Int, controller: RpfEditorController, en: Boolean,
    enabled: Boolean, onBusy: (Boolean) -> Unit, onMessage: (String?) -> Unit
) {
    val kind = state.fileKind
    val extension = kind.name.lowercase(java.util.Locale.ROOT)
    val patch = remember(state.model, textureIndex, kind) {
        state.model.embeddedTextures.modelPatch(textureIndex, kind)
    }
    if (patch == null) {
        Text(tr(en, "Replace hanya tersedia untuk layout DXT 2D yang lolos validasi.",
            "Replacement is available only for a validated 2D DXT layout."), style = MaterialTheme.typography.bodySmall)
        return
    }

    var pending by remember(state.model, textureIndex) { mutableStateOf<PendingModelReplacement?>(null) }
    var direct by remember(state.model, textureIndex) { mutableStateOf(false) }
    var confirmDirect by remember(state.model, textureIndex) { mutableStateOf(false) }
    val active = remember(state.model, textureIndex) { booleanArrayOf(true) }
    DisposableEffect(state.model, textureIndex) {
        active[0] = true
        onDispose { active[0] = false; pending = null }
    }

    fun finish(message: String?) {
        if (active[0]) {
            onBusy(false)
            onMessage(message)
        }
        if (message != null) controller.toastRaw(message)
    }

    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { dest ->
        val selected = pending
        pending = null
        if (selected == null || dest == null) {
            finish(null)
        } else if (!active[0] || controller.modelViewer?.model !== state.model ||
            dest == selected.dds || dest in controller.modelInputUris || dest == controller.selectedUri) {
            finish(tr(en, "Tujuan harus file ${kind.name} baru.", "Destination must be a new ${kind.name} file."))
        } else {
            controller.worker.execute {
                var temp: File? = null
                val result = try {
                    // No source write. Verify the generated resource before opening the SAF destination.
                    val generated = File.createTempFile("embedded_copy_", ".$extension", controller.cacheDir)
                    temp = generated
                    generated.outputStream().buffered(64 * 1024).use { patch.write(selected.payload, it) }
                    generated.inputStream().buffered(64 * 1024).use { patch.verify(selected.payload, it) }
                    val expected = generated.inputStream().use { digest(it) }
                    val out = controller.contentResolver.openOutputStream(dest, "wt")
                        ?: error("Cannot create destination.")
                    out.use { dst -> generated.inputStream().use { it.copyTo(dst, 64 * 1024) } }
                    val actual = controller.contentResolver.openInputStream(dest)?.use { digest(it) }
                        ?: error("Cannot verify destination.")
                    require(expected.contentEquals(actual)) { "Destination checksum mismatch." }
                    tr(en, "${kind.name} baru tersimpan dan terverifikasi.", "New ${kind.name} saved and verified.")
                } catch (e: Exception) {
                    AppHelpers.describeError(tr(en, "Simpan ${kind.name} gagal", "Save ${kind.name} failed"), e)
                } catch (_: OutOfMemoryError) {
                    tr(en, "Memori tidak cukup. Simpan ${kind.name} gagal.", "Not enough memory. Save ${kind.name} failed.")
                } finally {
                    temp?.delete()
                }
                controller.onUi { finish(result) }
            }
        }
    }

    val ddsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || !active[0] || controller.modelViewer?.model !== state.model) {
            finish(null)
        } else {
            controller.worker.execute {
                try {
                    val payload = controller.contentResolver.openInputStream(uri)?.use { patch.readDdsForReplacement(it) }
                        ?: error("Cannot open DDS.")
                    controller.onUi {
                        if (!active[0] || controller.modelViewer?.model !== state.model) {
                            finish(null)
                        } else {
                            pending = PendingModelReplacement(uri, payload)
                            if (direct) {
                                confirmDirect = true
                                return@onUi
                            }
                            val base = state.title.substringBeforeLast('.')
                                .replace(Regex("[^A-Za-z0-9_.+-]"), "_").trim('.').take(90)
                                .ifEmpty { "model" }
                            try {
                                savePicker.launch("${base}_edited.$extension")
                            } catch (e: Exception) {
                                pending = null
                                finish(AppHelpers.describeError(tr(en, "Gagal membuka pemilih file", "Cannot open file picker"), e))
                            }
                        }
                    }
                } catch (e: Exception) {
                    controller.onUi { finish(AppHelpers.describeError(tr(en, "DDS ditolak", "DDS rejected"), e)) }
                } catch (_: OutOfMemoryError) {
                    controller.onUi { finish(tr(en, "Memori tidak cukup.", "Not enough memory.")) }
                }
            }
        }
    }

    fun chooseDds(toArchive: Boolean) {
        direct = toArchive
        onMessage(null)
        onBusy(true)
        try {
            ddsPicker.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            finish(AppHelpers.describeError(tr(en, "Gagal membuka pemilih DDS", "Cannot open DDS picker"), e))
        }
    }

    OutlinedButton(onClick = { chooseDds(false) }, enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("embedded_replace_${extension}_dds")) {
        Text(tr(en, "Replace DDS · Simpan ${kind.name} baru", "Replace DDS · Save new ${kind.name}"))
    }
    if (state.entry != null) {
        val canDirect = controller.canApplyEmbedded(state)
        OutlinedButton(onClick = { chooseDds(true) }, enabled = enabled && canDirect,
            modifier = Modifier.fillMaxWidth().testTag("embedded_replace_rpf")) {
            Text(tr(en, "Replace DDS · Simpan ke RPF", "Replace DDS · Save to RPF"))
        }
        if (!canDirect && enabled) Text(tr(en, "Selesaikan staging/backup aktif atau buka ulang model untuk simpan langsung.",
            "Resolve staging/active backup or reopen model to save directly."), style = MaterialTheme.typography.bodySmall)
    }
    if (confirmDirect) AlertDialog(
        onDismissRequest = { confirmDirect = false; pending = null; finish(null) },
        title = { Text(tr(en, "Simpan ke RPF?", "Save to RPF?")) },
        text = { Text(tr(en,
            "Tutup game. Arsip induk akan dibackup penuh, lalu RPF direbuild. Butuh ruang tambahan. Hanya satu backup aktif; restore atau hapus backup sebelum edit berikutnya.",
            "Close the game. A full root archive backup will be retained before rebuilding. Extra space required. One active backup; restore or delete it before the next edit.")) },
        confirmButton = { TextButton(onClick = {
            confirmDirect = false
            val selected = pending
            pending = null
            if (selected == null) finish(null)
            else controller.applyEmbeddedArchive(state, patch, selected.payload, ::finish)
        }) { Text(tr(en, "Simpan dengan backup", "Save with backup")) } },
        dismissButton = { TextButton(onClick = { confirmDirect = false; pending = null; finish(null) }) {
            Text(tr(en, "Batal", "Cancel"))
        } }
    )
    Text(if (patch.supportsResize) tr(en,
        "Resize aman aktif untuk tekstur ini. Format DXT harus sama dan data baru harus muat pada ruang graphics yang tervalidasi.",
        "Safe resize is available for this texture. Keep the DXT format and fit the validated graphics capacity.")
        else tr(en,
        "Perubahan resolusi tidak aman untuk layout ini. DDS harus sama resolusi, format, mipmap, dan panjang data.",
        "Resolution changes are not safe for this layout. DDS must match the original resolution, format, mipmaps and data length."),
        style = MaterialTheme.typography.bodySmall)
}

private fun digest(input: InputStream): ByteArray {
    val md = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        if (n == 0) {
            val one = input.read()
            if (one < 0) break
            md.update(one.toByte())
        } else md.update(buffer, 0, n)
    }
    return md.digest()
}
