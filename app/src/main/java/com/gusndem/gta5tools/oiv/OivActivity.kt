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
import androidx.compose.foundation.lazy.itemsIndexed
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

internal class OivViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val installer = OivStackInstaller(resolver, File(application.filesDir, "oiv-stack"),
        File(application.filesDir, "oiv-backup"), application.cacheDir)
    private val initialStack = runCatching { installer.items() }
    private var selected: File? = null
    var pack by mutableStateOf<OivPackage?>(null)
        private set
    var inspection by mutableStateOf<OivConflictPolicy.Inspection?>(null)
        private set
    var tree by mutableStateOf<Uri?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf(initialStack.exceptionOrNull()?.let {
        "Cannot read OIV stack: ${it.message}; keep app data and restart"
    } ?: "")
        private set
    var installedPackages by mutableStateOf(initialStack.getOrDefault(emptyList()))
        private set
    var stackReadable by mutableStateOf(initialStack.isSuccess)
        private set
    val canInstall: Boolean get() = stackReadable && installedPackages.all { it.active }
    var modifiedOnly by mutableStateOf(false)
        private set
    var fastInstall by mutableStateOf(false)
        private set
    private var pendingExportId: String? = null

    fun chooseBackupMode(modified: Boolean) {
        if (!busy && canInstall) {
            fastInstall = false
            modifiedOnly = modified
        }
    }

    fun chooseFastInstall() {
        if (!busy && canInstall) {
            fastInstall = true
            modifiedOnly = true
        }
    }

    fun selectPackage(uri: Uri) {
        if (busy) return
        pack = null
        inspection = null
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
            installer.validateRoot(uri)
            resolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            tree = uri
            inspection = null
            status = ""
        } catch (e: Exception) {
            status = "Cannot select game folder: ${e.message}"
        }
    }

    fun checkTargets() {
        val file = selected ?: return
        val folder = tree ?: return
        if (busy || !canInstall || pack?.unsupported?.isNotEmpty() != false ||
            pack?.actions?.isEmpty() != false) return
        inspection = null
        runTask {
            val start = android.os.SystemClock.elapsedRealtime()
            val result = installer.inspect(file, folder, ::progress)
            val duration = String.format(java.util.Locale.US, "%.2f s",
                (android.os.SystemClock.elapsedRealtime() - start) / 1000.0)
            withContext(Dispatchers.Main) { inspection = result }
            "Target check: ${result.rows.size} operation(s) in $duration. No game writes."
        }
    }

    fun install() {
        val file = selected ?: return
        val folder = tree ?: return
        val approved = inspection ?: return
        if (busy || !canInstall || approved.blocked || pack?.unsupported?.isNotEmpty() != false) return
        inspection = null
        val mode = modifiedOnly
        val fast = fastInstall
        runTask {
            val start = android.os.SystemClock.elapsedRealtime()
            val result = installer.install(file, folder, fast, mode, approved, ::progress)
            val duration = String.format(java.util.Locale.US, "%.2f s",
                (android.os.SystemClock.elapsedRealtime() - start) / 1000.0)
            val count = result.count
            val message = when (result.mode) {
                "fast-nested" -> "Fast nested install: $count operation(s) in $duration. Parent RPF not rebuilt."
                "fast" -> "Fast install: $count operation(s) in $duration. Original files backed up."
                "modified" -> "Installed $count operation(s) in $duration. Modified-files backup retained."
                else -> "Installed $count operation(s) in $duration. Full archive backup retained."
            }
            val notes = buildList {
                if (fast && result.mode !in setOf("fast", "fast-nested")) add("Safe rebuild fallback.")
                if (result.overlaps > 0) add("Shared RPF: ${result.overlaps}. Restore latest first.")
                if (result.possibleConflicts > 0) add("Possible matching targets: ${result.possibleConflicts}. Latest mod takes precedence.")
                if (result.forcedFull) add("Full backup required to preserve earlier mods.")
            }
            withContext(Dispatchers.Main) {
                selected?.delete()
                selected = null
                pack = null
            }
            (listOf(message) + notes).joinToString(" ")
        }
    }

    fun restore(id: String) {
        if (busy || !stackReadable || installedPackages.lastOrNull()?.id != id ||
            installedPackages.lastOrNull()?.readable != true) return
        inspection = null
        runTask {
            val start = android.os.SystemClock.elapsedRealtime()
            val restored = installer.restoreLatest(id, ::progress)
            val duration = String.format(java.util.Locale.US, "%.2f s",
                (android.os.SystemClock.elapsedRealtime() - start) / 1000.0)
            val fast = restored.mode in setOf("fast", "fast-nested")
            val label = if (fast) "Fast restore" else "Restore"
            "$label verified in $duration: ${restored.title}. Previous state recovered."
        }
    }

    fun prepareExport(id: String): String {
        pendingExportId = id
        return "OIV-backup-${System.currentTimeMillis()}.zip"
    }

    fun exportBackup(uri: Uri?) {
        val id = pendingExportId
        pendingExportId = null
        if (busy || !stackReadable || uri == null || id == null) return
        runTask {
            val count = installer.export(id, uri, ::progress)
            "Exported $count original backup file(s). ZIP verified. Internal backup retained."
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
                try {
                    installedPackages = withContext(Dispatchers.IO) { installer.items() }
                    if (inspection?.stackIds != installedPackages.map { it.id }) inspection = null
                    stackReadable = true
                } catch (e: Exception) {
                    inspection = null
                    stackReadable = false
                    status = "Cannot refresh OIV stack: ${e.message}; restart app before continuing"
                } finally {
                    busy = false
                }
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
        model.exportBackup(it)
    }
    var confirm by remember { mutableStateOf(false) }
    var restoreId by remember { mutableStateOf<String?>(null) }
    val pack = model.pack
    val inspection = model.inspection
    val ready = !model.busy && model.canInstall && model.tree != null &&
        pack != null && pack.actions.isNotEmpty() && pack.unsupported.isEmpty()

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
            if (model.busy) item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(tr("Jangan tutup aplikasi atau jalankan game.", "Do not close the app or launch the game."))
            }
            if (model.status.isNotEmpty()) item { Text(model.status) }
            if (pack != null) {
                item {
                    Text(pack.title, style = MaterialTheme.typography.titleLarge)
                    Text(tr("${pack.actions.size} operasi arsip • ${pack.unsupported.size} tidak didukung",
                            "${pack.actions.size} archive operations • ${pack.unsupported.size} unsupported"))
                    OutlinedButton(onClick = model::checkTargets, enabled = ready,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(if (inspection == null) tr("Periksa target & konflik", "Check targets & conflicts")
                        else tr("Periksa ulang", "Check again"))
                    }
                    if (inspection == null) Text(tr("Pemeriksaan target tidak mengubah RPF.",
                        "Target check does not modify RPFs."))
                    else {
                        Text("ADD: ${inspection.addCount} • REPLACE: ${inspection.replaceCount} • CONFLICT: ${inspection.conflictCount}")
                        if (inspection.blocked) Text(tr("Ada target tidak valid. Instalasi diblokir.",
                            "Invalid targets found. Installation blocked."), color = MaterialTheme.colorScheme.error)
                        if (inspection.sharedArchives > 0) Text(tr(
                            "${inspection.sharedArchives} RPF dipakai bersama. Fallback dapat memerlukan backup arsip penuh.",
                            "${inspection.sharedArchives} shared RPF(s). Fallback may require full backup."),
                            color = MaterialTheme.colorScheme.tertiary)
                        if (inspection.unknownMods.isNotEmpty()) Text(tr(
                            "Riwayat target tidak tersedia: ${inspection.unknownMods.joinToString()}. Konflik tidak bisa dipastikan.",
                            "Target history unavailable: ${inspection.unknownMods.joinToString()}. Conflicts cannot be ruled out."),
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                itemsIndexed(pack.actions) { index, action ->
                    val row = inspection?.rows?.getOrNull(index)
                    val label = row?.target?.kind?.name ?: if (action.add) "ADD / REPLACE" else "REPLACE"
                    val conflict = row?.matches?.isNotEmpty() == true
                    val blocked = row?.target?.kind == OivConflictPolicy.Kind.BLOCKED
                    Text(if (conflict) "$label • CONFLICT" else label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (conflict || blocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    Text(action.destination(), style = MaterialTheme.typography.bodySmall)
                    row?.target?.issue?.let { Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                    row?.matches?.forEach { match ->
                        Text(if (match.exact) tr("Konflik: ${match.title}", "Conflict: ${match.title}")
                            else tr("Kemungkinan konflik (V3): ${match.title}", "Possible conflict (V3): ${match.title}"),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
                items(pack.unsupported) { unsupported ->
                    Text(unsupported, color = MaterialTheme.colorScheme.error)
                }
                item {
                    if (model.canInstall) {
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
                        enabled = ready && inspection != null && !inspection.blocked,
                        modifier = Modifier.fillMaxWidth()) { Text(tr("Install dengan backup", "Install with backup")) }
                    if (pack.unsupported.isNotEmpty()) Text(tr("Instalasi diblokir agar paket tidak terpasang sebagian.",
                        "Installation blocked to avoid a partial package."), color = MaterialTheme.colorScheme.error)
                }
            }
            if (model.installedPackages.isNotEmpty()) {
                item {
                    HorizontalDivider()
                    Text(tr("Paket terpasang (${model.installedPackages.size})",
                            "Installed packages (${model.installedPackages.size})"),
                        style = MaterialTheme.typography.titleLarge)
                    Text(tr("Backup terpisah per paket. Restore mulai dari paket terbaru. Target sama mengikuti mod terbaru.",
                        "Separate backup per package. Restore newest first. Latest mod wins for matching targets."))
                    if (!model.canInstall) Text(tr("Selesaikan pemulihan backup yang tertunda sebelum instal OIV lain.",
                        "Recover the pending backup before installing another OIV."),
                        color = MaterialTheme.colorScheme.error)
                }
                items(model.installedPackages.asReversed(), key = { it.id }) { installed ->
                    val latest = installed.id == model.installedPackages.lastOrNull()?.id
                    val mode = when (installed.mode) {
                        "fast-nested" -> "Fast Nested"
                        "fast" -> "Fast Append"
                        "modified" -> tr("File yang dimodifikasi", "Modified files")
                        "full" -> tr("Arsip penuh", "Full archive")
                        else -> tr("Tidak diketahui", "Unknown")
                    }
                    Text(installed.title, style = MaterialTheme.typography.titleMedium)
                    Text("Mode: $mode")
                    if (installed.actionCount > 0) Text(tr("${installed.actionCount} operasi • ${installed.archivePaths.size} RPF",
                        "${installed.actionCount} operations • ${installed.archivePaths.size} RPFs"),
                        style = MaterialTheme.typography.bodySmall)
                    if (!installed.active) Text(tr("Pemulihan diperlukan", "Recovery required"),
                        color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { exportBackup.launch(model.prepareExport(installed.id)) },
                        enabled = !model.busy && model.stackReadable && installed.readable,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Ekspor backup (ZIP)", "Export backup (ZIP)"))
                    }
                    Text(tr("ZIP berisi data sebelum paket ini dipasang; pemulihan manual.",
                        "ZIP contains data before this package was installed; manual recovery."),
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { restoreId = installed.id },
                        enabled = !model.busy && model.stackReadable && latest && installed.readable,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(if (installed.mode in setOf("fast", "fast-nested")) "Fast Restore" else "Restore")
                    }
                    if (!latest) Text(tr("Restore paket yang lebih baru dahulu.", "Restore newer packages first."),
                        style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                }
            }
            item {
                Text(tr("Tutup game saat instalasi/restore. Butuh ruang untuk backup dan hasil rebuild. Tekstur PC tidak dikonversi otomatis; gunakan aset kompatibel Android.",
                    "Close the game during install/restore. Backup and rebuild need free storage. PC textures are not converted automatically; use Android-compatible assets."),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirm && inspection != null && !inspection.blocked) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(tr("Konfirmasi instalasi", "Confirm installation")) },
        text = {
            val warning = buildString {
                if (inspection.conflictCount > 0) append(tr(
                    "${inspection.conflictCount} target konflik atau berpotensi konflik. Pada file yang sama, mod terbaru akan berlaku. Restore terbaru untuk kembali ke mod sebelumnya.\n\n",
                    "${inspection.conflictCount} targets conflict or may conflict with installed mods. Latest mod wins on matching files. Restore newest to return to the previous layer.\n\n"))
                if (inspection.unknownMods.isNotEmpty()) append(tr(
                    "Riwayat sebagian mod lama tidak lengkap. Konflik tambahan mungkin ada.\n\n",
                    "Some older mods lack target history. Additional conflicts may exist.\n\n"))
            }
            Text(warning + if (model.fastInstall) tr(
            "Mode cepat menambah data ke akhir RPF induk. Untuk target nested, hanya nested RPF yang direbuild. RPF induk dapat membesar sebesar hasil nested. Jika tidak kompatibel, fallback ke rebuild aman. Jika RPF dipakai mod lain, fallback memakai backup arsip penuh. Tutup game dan jangan edit arsip dengan tool lain.",
            "Fast mode appends data to the parent RPF. For nested targets, only affected nested archives are rebuilt; the parent can grow by the rebuilt child size. Incompatible packages use safe rebuild. Shared RPFs require full archive backup on fallback. Close the game and do not edit the archive with another tool.")
        else if (model.modifiedOnly) tr(
            "Mode ringan tetap memerlukan ruang sementara untuk RPF penuh dan pengujian restore. Setelah berhasil, hanya file original yang diubah dan daftar penambahan disimpan. Restore mungkin tidak identik secara biner. Jika RPF dipakai paket lain, backup arsip penuh diwajibkan. Tutup game.",
            "File-only mode still needs temporary space for full archives and restore testing. After success, only modified originals and additions metadata remain. Restore may not be byte-identical. Shared RPFs require full archive backup. Close the game.")
        else tr("RPF asli pada folder terpilih akan diubah setelah semua hasil rebuild dan backup disiapkan. Pastikan game tertutup.",
            "Original archives in the selected folder will be changed only after all rebuilds and backups are staged. Ensure the game is closed.")) },
        confirmButton = { TextButton(onClick = { confirm = false; model.install() }) {
            Text(if (inspection.conflictCount > 0 || inspection.unknownMods.isNotEmpty())
                tr("Tetap install", "Install anyway") else "Install")
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Batal", "Cancel")) } })
    restoreId?.let { id ->
        val title = model.installedPackages.firstOrNull { it.id == id }?.title ?: id
        AlertDialog(onDismissRequest = { restoreId = null },
            title = { Text("Restore: $title?") },
            text = { Text(tr("Kembalikan kondisi sebelum paket ini dipasang. Paket lama tetap terpasang. Perubahan eksternal dapat memblokir restore. Tutup game.",
                "Return to the state before this package was installed. Earlier packages remain installed. External changes may block restore. Close the game.")) },
            confirmButton = { TextButton(onClick = { restoreId = null; model.restore(id) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { restoreId = null }) { Text(tr("Batal", "Cancel")) } })
    }
}
