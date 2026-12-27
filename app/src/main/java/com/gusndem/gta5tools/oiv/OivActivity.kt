package com.gusndem.gta5tools.oiv

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gusndem.gta5tools.AppPrefs
import com.gusndem.gta5tools.ui.theme.RpfEditorTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class OivActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = ViewModelProvider(this)[OivViewModel::class.java]
        setContent {
            RpfEditorTheme(darkTheme = AppPrefs.isDarkTheme(this)) {
                OivScreen(model, AppPrefs.isEnglish(this)) { finish() }
            }
        }
    }
}

class OivViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val installer = OivInstaller(resolver, File(application.filesDir, "oiv-backup"))
    private var selected: File? = null
    var pack by mutableStateOf<OivPackage?>(null)
        private set
    var tree by mutableStateOf<Uri?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var hasBackup by mutableStateOf(installer.hasBackup)
        private set

    var modifiedOnly by mutableStateOf(false)
        private set
    var hasModifiedBackup by mutableStateOf(installer.hasModifiedBackup)
        private set
    var hasFastBackup by mutableStateOf(installer.hasFastBackup)
        private set
    var hasNestedFastBackup by mutableStateOf(installer.hasNestedFastBackup)
        private set
    var fastInstall by mutableStateOf(false)
        private set

    fun chooseBackupMode(modified: Boolean) {
        if (!busy && !hasBackup) {
            fastInstall = false
            modifiedOnly = modified
        }
    }

    fun chooseFastInstall() {
        if (!busy && !hasBackup) {
            fastInstall = true
            modifiedOnly = true
        }
    }

    fun selectPackage(uri: Uri) {
        if (busy) return
        pack = null
        selected?.delete()
        selected = null
        runTask {
            val file = File.createTempFile("oiv-", ".zip", getApplication<Application>().cacheDir)
            try {
                val input = resolver.openInputStream(uri) ?: error("Cannot open package")
                input.use { src -> file.outputStream().use { OivPackage.copyBounded(src, it, OivPackage.MAX_PAYLOAD) } }
                val parsed = OivPackage.read(file)
                withContext(Dispatchers.Main) {
                    selected = file
                    pack = parsed
                }
                "${parsed.actions.size} archive operation(s), ${parsed.unsupported.size} unsupported"
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }
    }

    fun selectFolder(uri: Uri) {
        if (busy) return
        try {
            resolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            tree = uri
            status = ""
        } catch (e: Exception) {
            status = "Cannot persist folder access: ${e.message}"
        }
    }

    fun install() {
        val file = selected ?: return
        val folder = tree ?: return
        if (busy || hasBackup || pack?.unsupported?.isNotEmpty() != false) return
        val mode = modifiedOnly
        val fast = fastInstall
        runTask {
            val start = android.os.SystemClock.elapsedRealtime()
            val count = if (fast) installer.installFast(file, folder, ::progress)
                else installer.install(file, folder, mode, ::progress)
            val seconds = (android.os.SystemClock.elapsedRealtime() - start) / 1000.0
            val duration = String.format(java.util.Locale.US, "%.2f s", seconds)
            when {
                installer.hasNestedFastBackup -> "Fast nested install: $count operation(s) in $duration. Parent RPF not rebuilt."
                installer.hasFastBackup -> "Fast install: $count operation(s) in $duration. Original files backed up."
                fast -> "Safe rebuild fallback: $count operation(s) in $duration. Modified-files backup retained."
                mode -> "Installed $count operation(s) in $duration. Modified-files backup retained."
                else -> "Installed $count operation(s) in $duration. Full archive backup retained."
            }
        }
    }

    fun restore() {
        if (busy || !hasBackup) return
        runTask {
            val modified = installer.hasModifiedBackup
            val fast = installer.hasFastBackup
            val start = android.os.SystemClock.elapsedRealtime()
            installer.restore(::progress)
            val duration = String.format(java.util.Locale.US, "%.2f s", (android.os.SystemClock.elapsedRealtime() - start) / 1000.0)
            if (fast) "Fast restore verified in $duration. Original TOC and length restored."
            else if (modified) "Original entries restored and verified in rebuilt archives."
            else "Original RPF archives restored and verified."
        }
    }

    fun exportBackup(uri: Uri) {
        if (busy || !hasBackup) return
        runTask {
            val modified = installer.hasModifiedBackup
            val count = installer.exportBackup(uri, ::progress)
            val kind = if (modified) "original file(s) and restore manifest" else "original RPF(s)"
            "Exported $count $kind. ZIP verified. Internal backup retained."
        }
    }

    private fun progress(message: String) {
        // State updates occur on Main; actual archive work never runs on Main.
        viewModelScope.launch(Dispatchers.Main) { if (busy) status = message }
    }

    private fun runTask(job: suspend () -> String) {
        if (busy) return
        busy = true
        status = ""
        viewModelScope.launch {
            try {
                status = withContext(Dispatchers.IO) { job() }
            } catch (e: Exception) {
                status = "Error: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                hasBackup = installer.hasBackup
                hasModifiedBackup = installer.hasModifiedBackup
                hasFastBackup = installer.hasFastBackup
                hasNestedFastBackup = installer.hasNestedFastBackup
                busy = false
            }
        }
    }

    override fun onCleared() {
        if (!busy) selected?.delete()
        super.onCleared()
    }
}

@Composable
private fun OivScreen(model: OivViewModel, english: Boolean, back: () -> Unit) {
    fun tr(id: String, en: String) = if (english) en else id
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let(model::selectPackage)
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let(model::selectFolder)
    }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let(model::exportBackup)
    }
    var confirm by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    val pack = model.pack

    BackHandler(enabled = model.busy) { }
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 16.dp)
        ) {
            item {
                TextButton(onClick = back, enabled = !model.busy) { Text(tr("Kembali", "Back")) }
                Text("OIV Installer", style = MaterialTheme.typography.headlineMedium)
                Text(tr("Eksperimental • RPF7 OPEN/NONE • Backup otomatis",
                        "Experimental • RPF7 OPEN/NONE • Automatic backup"))
            }
            item {
                Button(onClick = { open.launch(arrayOf("*/*")) }, enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth()) { Text(tr("Pilih paket OIV", "Choose OIV package")) }
                OutlinedButton(onClick = { folder.launch(null) }, enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth()) { Text(tr("Pilih folder game (root)", "Choose game root folder")) }
                Text(model.tree?.lastPathSegment ?: tr("Folder game belum dipilih", "No game folder selected"))
            }
            if (pack != null) {
                item {
                    Text(pack.title, style = MaterialTheme.typography.titleLarge)
                    Text(tr("${pack.actions.size} operasi arsip • ${pack.unsupported.size} tidak didukung",
                            "${pack.actions.size} archive operations • ${pack.unsupported.size} unsupported"))
                    Text(tr("Preview tujuan paket, bukan hasil validasi folder game.",
                            "Package destination preview; game paths are validated during staging."))
                }
                items(pack.actions) { action ->
                    Text(if (action.add) "ADD / REPLACE" else "REPLACE", style = MaterialTheme.typography.labelSmall)
                    Text(action.destination(), style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                }
                items(pack.unsupported) { unsupported ->
                    Text(unsupported, color = MaterialTheme.colorScheme.error)
                }
                item {
                    if (!model.hasBackup) {
                        Text(tr("Mode backup", "Backup mode"), style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selected = !model.modifiedOnly && !model.fastInstall, onClick = { model.chooseBackupMode(false) }, enabled = !model.busy)
                            Column {
                                Text(tr("Arsip penuh (disarankan)", "Full archive (recommended)"))
                                Text(tr("Restore RPF identik dengan original.", "Byte-identical original RPF restore."), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selected = model.modifiedOnly && !model.fastInstall, onClick = { model.chooseBackupMode(true) }, enabled = !model.busy)
                            Column {
                                Text(tr("Hanya file yang dimodifikasi", "Modified files only"))
                                Text(tr("Lebih hemat penyimpanan permanen; restore melalui rebuild.",
                                    "Less retained storage; restore by rebuilding."), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selected = model.fastInstall, onClick = model::chooseFastInstall, enabled = !model.busy)
                            Column {
                                Text(tr("Fast Install (eksperimental)", "Fast Install (experimental)"))
                                Text(tr("Append langsung atau rebuild nested saja. Fallback aman bila tidak kompatibel.",
                                    "Direct append or nested-only rebuild. Safe fallback if incompatible."),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Button(onClick = { confirm = true },
                        enabled = !model.busy && !model.hasBackup && model.tree != null &&
                                pack.actions.isNotEmpty() && pack.unsupported.isEmpty(),
                        modifier = Modifier.fillMaxWidth()) { Text(tr("Install dengan backup", "Install with backup")) }
                    if (pack.unsupported.isNotEmpty()) Text(tr("Instalasi diblokir agar paket tidak terpasang sebagian.",
                        "Installation blocked to avoid a partial package."), color = MaterialTheme.colorScheme.error)
                }
            }
            if (model.hasBackup) item {
                Text(tr("Backup instalasi terakhir tersedia. Restore diperlukan sebelum memasang OIV lain.",
                    "Last installation backup available. Restore it before installing another OIV."))
                Text(when {
                    model.hasNestedFastBackup -> "Mode: Fast Nested"
                    model.hasFastBackup -> "Mode: Fast Append"
                    model.hasModifiedBackup -> tr("Mode: file yang dimodifikasi", "Mode: modified files")
                    else -> tr("Mode: arsip penuh", "Mode: full archive")
                })
                OutlinedButton(onClick = {
                    val mode = if (model.hasFastBackup) "fast" else if (model.hasModifiedBackup) "modified" else "full"
                    exportBackup.launch("OIV-$mode-backup-${System.currentTimeMillis()}.zip")
                },
                    enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Ekspor backup original (ZIP)", "Export original backup (ZIP)"))
                }
                Text(if (model.hasModifiedBackup) tr("ZIP berisi file original, daftar perubahan, dan checksum; pemulihan manual.",
                    "ZIP contains original files, change manifest and checksums; manual recovery.")
                    else tr("ZIP berisi RPF asli dan checksum; untuk pemulihan manual.",
                    "ZIP contains original RPFs and checksums for manual recovery."),
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { confirmRestore = true }, enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(when {
                        model.hasFastBackup -> "Fast Restore"
                        model.hasModifiedBackup -> tr("Restore file original", "Restore original files")
                        else -> tr("Restore RPF original", "Restore original RPF")
                    })
                }
            }
            if (model.busy) item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(tr("Jangan tutup aplikasi atau jalankan game.", "Do not close the app or launch the game."))
            }
            if (model.status.isNotEmpty()) item { Text(model.status) }
            item {
                Text(tr("Tutup game saat instalasi/restore. Butuh ruang untuk backup dan hasil rebuild. Tekstur PC tidak dikonversi otomatis; gunakan aset kompatibel Android.",
                    "Close the game during install/restore. Backup and rebuild need free storage. PC textures are not converted automatically; use Android-compatible assets."),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(tr("Konfirmasi instalasi", "Confirm installation")) },
        text = { Text(if (model.fastInstall) tr(
            "Mode cepat menambah data ke akhir RPF induk. Untuk target nested, hanya nested RPF yang direbuild. RPF induk dapat membesar sebesar hasil nested. Jika tidak kompatibel, gunakan rebuild file-only otomatis. Tutup game dan jangan edit arsip dengan tool lain.",
            "Fast mode appends data to the parent RPF. For nested targets, only affected nested archives are rebuilt; the parent can grow by the rebuilt child size. Incompatible packages use automatic file-only rebuild. Close the game and do not edit the archive with another tool.")
        else if (model.modifiedOnly) tr(
            "Mode ringan tetap memerlukan ruang sementara untuk RPF penuh dan pengujian restore. Setelah berhasil, hanya file original yang diubah dan daftar penambahan disimpan. Restore mungkin tidak identik secara biner. Tutup game.",
            "File-only mode still needs temporary space for full archives and restore testing. After success, only modified originals and additions metadata remain. Restore may not be byte-identical. Close the game.")
        else tr("RPF asli pada folder terpilih akan diubah setelah semua hasil rebuild dan backup disiapkan. Pastikan game tertutup.",
            "Original archives in the selected folder will be changed only after all rebuilds and backups are staged. Ensure the game is closed.")) },
        confirmButton = { TextButton(onClick = { confirm = false; model.install() }) { Text("Install") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Batal", "Cancel")) } })
    if (confirmRestore) AlertDialog(onDismissRequest = { confirmRestore = false },
        title = { Text(tr("Restore backup?", "Restore backup?")) },
        text = { Text(tr("Perubahan setelah instalasi akan diperiksa; arsip yang berbeda tidak ditimpa. Tutup game terlebih dahulu.",
                         "Later changes are checked; modified archives will not be overwritten. Close the game first.")) },
        confirmButton = { TextButton(onClick = { confirmRestore = false; model.restore() }) { Text("Restore") } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(tr("Batal", "Cancel")) } })
}
