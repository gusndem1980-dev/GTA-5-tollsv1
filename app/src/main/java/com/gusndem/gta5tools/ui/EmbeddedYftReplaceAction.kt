package com.gusndem.gta5tools.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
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
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

private data class PendingYftReplacement(val dds: Uri, val bytes: ByteArray)

@Composable
internal fun EmbeddedYftReplaceAction(
    state: ModelViewerState, textureIndex: Int, controller: RpfEditorController, en: Boolean,
    enabled: Boolean, onBusy: (Boolean) -> Unit, onMessage: (String?) -> Unit
) {
    val patch = remember(state.model, textureIndex) { state.model.embeddedTextures.yftPatch(textureIndex) }
    if (patch == null) {
        Text(tr(en, "Replace DDS belum tersedia untuk layout ini.",
            "DDS replacement is not available for this layout."), style = MaterialTheme.typography.bodySmall)
        return
    }

    var pending by remember(state.model, textureIndex) { mutableStateOf<PendingYftReplacement?>(null) }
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
            finish(tr(en, "Tujuan harus file YFT baru.", "Destination must be a new YFT file."))
        } else {
            controller.worker.execute {
                var temp: File? = null
                val result = try {
                    // No source write. Verify the generated resource before opening the SAF destination.
                    val generated = File.createTempFile("embedded_copy_", ".yft", controller.cacheDir)
                    temp = generated
                    generated.outputStream().buffered(64 * 1024).use { patch.write(selected.bytes, it) }
                    generated.inputStream().buffered(64 * 1024).use { patch.verify(selected.bytes, it) }
                    val expected = generated.inputStream().use { digest(it) }
                    val out = controller.contentResolver.openOutputStream(dest, "wt")
                        ?: error("Cannot create destination.")
                    out.use { dst -> generated.inputStream().use { it.copyTo(dst, 64 * 1024) } }
                    val actual = controller.contentResolver.openInputStream(dest)?.use { digest(it) }
                        ?: error("Cannot verify destination.")
                    require(expected.contentEquals(actual)) { "Destination checksum mismatch." }
                    tr(en, "YFT baru tersimpan dan terverifikasi.", "New YFT saved and verified.")
                } catch (e: Exception) {
                    AppHelpers.describeError(tr(en, "Simpan YFT gagal", "Save YFT failed"), e)
                } catch (_: OutOfMemoryError) {
                    tr(en, "Memori tidak cukup. Simpan YFT gagal.", "Not enough memory. Save YFT failed.")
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
                    val bytes = controller.contentResolver.openInputStream(uri)?.use { patch.readDds(it) }
                        ?: error("Cannot open DDS.")
                    controller.onUi {
                        if (!active[0] || controller.modelViewer?.model !== state.model) {
                            finish(null)
                        } else {
                            pending = PendingYftReplacement(uri, bytes)
                            val base = state.title.substringBeforeLast('.')
                                .replace(Regex("[^A-Za-z0-9_.+-]"), "_").trim('.').take(90)
                                .ifEmpty { "model" }
                            try {
                                savePicker.launch("${base}_edited.yft")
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

    OutlinedButton(onClick = {
        onMessage(null)
        onBusy(true)
        try {
            ddsPicker.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            finish(AppHelpers.describeError(tr(en, "Gagal membuka pemilih DDS", "Cannot open DDS picker"), e))
        }
    }, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("embedded_replace_yft_dds")) {
        Text(tr(en, "Replace DDS · Simpan YFT baru", "Replace DDS · Save new YFT"))
    }
    Text(tr(en, "DDS DXT harus sama resolusi, format, mipmap, dan panjang data. Model/RPF sumber tidak ditimpa.",
        "DXT DDS must match resolution, format, mipmaps and data length. Source model/RPF is not overwritten."),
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
