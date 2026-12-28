package com.gusndem.gta5tools.oiv

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    private val gameDirectory = OivGameDirectory(application, installer::validateRoot)
    private var selected: File? = null
    var pack by mutableStateOf<OivPackage?>(null)
        private set
    var inspection by mutableStateOf<OivConflictPolicy.Inspection?>(null)
        private set
    var tree by mutableStateOf<Uri?>(null)
        private set
    var busy by mutableStateOf(true)
        private set
    var status by mutableStateOf("Loading OIV manager...")
        private set
    var installedPackages by mutableStateOf<List<OivStackInstaller.Item>>(emptyList())
        private set
    var history by mutableStateOf(OivManagerHistory.Snapshot())
        private set
    var permanentPackages by mutableStateOf<List<OivStackInstaller.PermanentItem>>(emptyList())
        private set
    var stackReadable by mutableStateOf(false)
        private set
    val canInstall: Boolean get() = stackReadable && installedPackages.all { it.active }
    val canRestoreAll: Boolean get() = stackReadable && installedPackages.isNotEmpty() &&
        installedPackages.all { it.active && it.readable }
    var modifiedOnly by mutableStateOf(false)
        private set
    var fastInstall by mutableStateOf(false)
        private set
    private var pendingExportId: String? = null
    private var reportingProgress = false

    init {
        viewModelScope.launch {
            try {
                refreshManager()
                if (stackReadable) {
                    status = ""
                    try {
                        tree = withContext(Dispatchers.IO) { gameDirectory.restore() }
                    } catch (e: Exception) {
                        tree = null
                        status = "Saved game folder unavailable: ${e.message}. Select the folder again; keep existing backups."
                    }
                }
            } finally { busy = false }
        }
    }

    private suspend fun refreshManager() {
        try {
            val snapshot = withContext(Dispatchers.IO) { installer.managerSnapshot() }
            installedPackages = snapshot.items
            history = snapshot.history
            permanentPackages = snapshot.permanent
            if (inspection?.stackIds != installedPackages.map { it.id }) inspection = null
            stackReadable = true
        } catch (e: Exception) {
            inspection = null
            stackReadable = false
            status = "Cannot refresh OIV stack: ${e.message}; keep app data and restart"
        }
    }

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
        if (busy || !stackReadable) return
        runTask {
            // Permission and stack checks precede storing the new URI. The old valid
            // selection remains unchanged if the picker result cannot be used.
            val chosen = gameDirectory.select(uri)
            withContext(Dispatchers.Main) {
                tree = chosen
                inspection = null
            }
            "Game folder saved. It will be reused automatically."
        }
    }

    /** If access is lost during a session, require a new folder selection before writing. */
    private suspend fun validateSelectedFolder(folder: Uri) {
        try { gameDirectory.validateAccess(folder) }
        catch (e: Exception) {
            withContext(Dispatchers.Main) {
                if (tree == folder) {
                    tree = null
                    inspection = null
                }
            }
            throw IllegalStateException("Game folder unavailable; select the same root again if mods are installed: ${e.message}", e)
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
            validateSelectedFolder(folder)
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
            validateSelectedFolder(folder)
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
                result.historyWarning?.let { add(it) }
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
            listOfNotNull("$label verified in $duration: ${restored.title}. Previous state recovered.",
                restored.historyWarning).joinToString(" ")
        }
    }

    fun restoreAll() {
        if (busy || !canRestoreAll) return
        val ids = installedPackages.map { it.id }
        inspection = null
        runTask {
            val start = android.os.SystemClock.elapsedRealtime()
            val result = installer.restoreAll(ids, ::progress)
            val duration = String.format(java.util.Locale.US, "%.2f s",
                (android.os.SystemClock.elapsedRealtime() - start) / 1000.0)
            val outcome = result.outcome
            val message = if (outcome.failedId == null)
                "Restore All verified: ${outcome.completed}/${outcome.total} packages in $duration."
            else "Restore All stopped: ${outcome.completed}/${outcome.total} completed in $duration. " +
                "Failed: ${result.failedTitle ?: outcome.failedId} — ${outcome.error}. " +
                "Older packages not attempted; keep remaining backups."
            (listOf(message) + result.historyWarnings).joinToString(" ")
        }
    }

    fun makePermanent(id: String) {
        if (busy || !canRestoreAll || !OivManagerPolicy.canMakePermanent(installedPackages.map { it.id }, id)) return
        inspection = null
        runTask {
            val result = installer.makePermanent(id, ::progress)
            permanentMessage(result)
        }
    }

    fun cleanupPermanent(id: String) {
        if (busy || !stackReadable || permanentPackages.none { it.id == id && it.cleanupPending }) return
        runTask { permanentMessage(installer.cleanupPermanent(id)) }
    }

    private fun permanentMessage(result: OivStackInstaller.PermanentResult): String {
        val size = result.releasedBytes?.let { Formatter.formatFileSize(getApplication<Application>(), it) }
            ?: "unknown"
        val state = if (result.cleanupPending) "Backup cleanup incomplete; retry remaining cleanup."
            else "Backup removed."
        return (listOf("Permanent: ${result.title}. $state Released backup bytes: $size. Game archive not modified.")
            + result.warnings).joinToString(" ")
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
        viewModelScope.launch(Dispatchers.Main) { if (busy && reportingProgress) status = message }
    }

    private fun runTask(job: suspend () -> String) {
        if (busy) return
        busy = true
        reportingProgress = true
        status = ""
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { job() }
                reportingProgress = false
                status = result
            } catch (e: Exception) {
                reportingProgress = false
                status = "Error: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                reportingProgress = false
                try { refreshManager() }
                finally { busy = false }
            }
        }
    }

    override fun onCleared() {
        if (!busy) selected?.delete()
        super.onCleared()
    }
}

private fun oivDate(time: Long, english: Boolean): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT,
        if (english) java.util.Locale.US else java.util.Locale.forLanguageTag("id-ID"))
        .format(java.util.Date(time))

@Composable
private fun OivScreen(model: OivViewModel, english: Boolean, back: () -> Unit) {
    fun tr(id: String, en: String) = if (english) en else id
    val context = LocalContext.current
    fun bytes(value: Long?) = value?.let { Formatter.formatFileSize(context, it) }
        ?: tr("Tidak diketahui", "Unknown")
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
    var confirmAll by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var permanentId by remember { mutableStateOf<String?>(null) }
    var cleanupId by remember { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableStateOf(0) }
    var showGuide by remember { mutableStateOf(false) }
    val pack = model.pack
    val inspection = model.inspection
    var allTargets by remember(pack) { mutableStateOf(false) }
    val targetIndices = remember(pack, inspection) {
        pack?.actions?.indices?.sortedBy { index ->
            val row = inspection?.rows?.getOrNull(index)
            when {
                row?.target?.kind == OivConflictPolicy.Kind.BLOCKED -> 0
                row?.matches?.isNotEmpty() == true -> 1
                else -> 2
            }
        }.orEmpty()
    }
    val ready = !model.busy && model.canInstall && model.tree != null &&
        pack != null && pack.actions.isNotEmpty() && pack.unsupported.isEmpty()

    BackHandler(enabled = model.busy) { }
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(onClick = back, enabled = !model.busy) { Text(tr("Kembali", "Back")) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showGuide = true }, enabled = !model.busy) {
                    Text(tr("Panduan", "Guide"))
                }
            }
            Text("OIV Installer", Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.headlineMedium)
            TabRow(selectedTabIndex = page) {
                Tab(selected = page == 0, onClick = { page = 0 }, enabled = !model.busy,
                    text = { Text(tr("Install OIV", "Install OIV")) })
                Tab(selected = page == 1, onClick = { page = 1 }, enabled = !model.busy,
                    text = { Text("Mod Manager (${model.installedPackages.size})") })
            }
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            key(page) {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 16.dp)
                ) {
                    if (model.busy) item {
                        Text(tr("Jangan tutup aplikasi atau jalankan game.", "Do not close the app or launch the game."))
                    }
                    if (model.status.isNotEmpty()) item { Text(model.status) }
                    if (page == 0) {
                        item {
                            Text(tr("RPF7 OPEN/NONE • Eksperimental", "RPF7 OPEN/NONE • Experimental"),
                                style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { open.launch(arrayOf("*/*")) }, enabled = !model.busy,
                                modifier = Modifier.fillMaxWidth()) { Text(tr("Pilih paket OIV", "Choose OIV package")) }
                            OutlinedButton(onClick = { folder.launch(model.tree) }, enabled = !model.busy && model.stackReadable,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (model.tree == null) tr("Pilih folder game (root)", "Choose game root folder")
                                    else tr("Ubah folder game (root)", "Change game root folder"))
                            }
                            Text(model.tree?.lastPathSegment ?: tr("Folder game belum dipilih", "No game folder selected"))
                            if (model.tree != null) Text(tr("Folder tersimpan otomatis", "Folder saved automatically"),
                                style = MaterialTheme.typography.bodySmall)
                            if (model.installedPackages.isNotEmpty()) Text(tr(
                                "Gunakan root yang sama sampai seluruh mod dipulihkan.",
                                "Use the same root until all mods are restored."),
                                style = MaterialTheme.typography.bodySmall)
                        }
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
                                    Text("ADD: ${inspection.addCount} • REPLACE: ${inspection.replaceCount} • CONFLICT: ${inspection.conflictCount} • BLOCKED: ${inspection.rows.count { it.target.kind == OivConflictPolicy.Kind.BLOCKED }}")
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
                            items(if (allTargets) targetIndices else targetIndices.take(6), key = { it }) { index ->
                                val action = pack.actions[index]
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
                            if (targetIndices.size > 6) item {
                                TextButton(onClick = { allTargets = !allTargets }) {
                                    Text(if (allTargets) tr("Ringkas daftar", "Collapse list")
                                        else tr("Lihat semua ${targetIndices.size} target", "View all ${targetIndices.size} targets"))
                                }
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
                    } else {
                        item {
                            Text(if (model.stackReadable)
                                tr("${model.installedPackages.size} paket terpasang", "${model.installedPackages.size} installed packages")
                                else if (model.busy) tr("Memuat daftar paket...", "Loading packages...")
                                else tr("Daftar paket tidak dapat dibaca", "Cannot read packages"))
                            val total = if (model.stackReadable) OivManagerPolicy.totalBytes(model.installedPackages.map { it.backupBytes }) else null
                            Text(tr("Total backup aktif: ${bytes(total)}", "Total active backup: ${bytes(total)}"))
                            val leftovers = model.permanentPackages.filter { it.cleanupPending }
                            if (leftovers.isNotEmpty()) Text(tr(
                                "Sisa backup permanen: ${bytes(OivManagerPolicy.totalBytes(leftovers.map { it.remainingBytes }))}",
                                "Remaining permanent backup: ${bytes(OivManagerPolicy.totalBytes(leftovers.map { it.remainingBytes }))}"),
                                color = MaterialTheme.colorScheme.error)
                            if (model.installedPackages.isNotEmpty()) {
                                Text(tr("Restore terbaru dahulu; permanen terlama dahulu. Ekspor ZIP sebelum menghapus backup. ZIP untuk pemulihan manual.",
                                    "Restore newest first; make oldest permanent first. Export ZIP before deleting backups. ZIP is for manual recovery."),
                                    style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick = { confirmAll = true },
                                    enabled = !model.busy && model.canRestoreAll,
                                    modifier = Modifier.fillMaxWidth()) { Text("Restore All") }
                                if (!model.canRestoreAll && model.stackReadable) Text(tr(
                                    "Pulihkan backup tertunda satu per satu sebelum Restore All.",
                                    "Recover pending backups individually before Restore All."),
                                    color = MaterialTheme.colorScheme.error)
                            }
                            OutlinedButton(onClick = { showHistory = true }, enabled = !model.busy && model.stackReadable,
                                modifier = Modifier.fillMaxWidth()) { Text(tr("Riwayat", "History")) }
                        }
                        if (model.installedPackages.isNotEmpty()) {
                            items(model.installedPackages.asReversed(), key = { it.id }) { installed ->
                                val latest = installed.id == model.installedPackages.lastOrNull()?.id
                                val oldest = installed.id == model.installedPackages.firstOrNull()?.id
                                val mode = when (installed.mode) {
                                    "fast-nested" -> "Fast Nested"
                                    "fast" -> "Fast Append"
                                    "modified" -> tr("File yang dimodifikasi", "Modified files")
                                    "full" -> tr("Arsip penuh", "Full archive")
                                    else -> tr("Tidak diketahui", "Unknown")
                                }
                                Text(installed.title, style = MaterialTheme.typography.titleMedium)
                                Text("Mode: $mode")
                                Text(tr("Backup: ${bytes(installed.backupBytes)}", "Backup: ${bytes(installed.backupBytes)}"))
                                Text(installed.installedAt?.let { tr("Dipasang: ${oivDate(it, english)}",
                                    "Installed: ${oivDate(it, english)}") } ?: tr("Tanggal instalasi tidak tercatat", "Install date not recorded"),
                                    style = MaterialTheme.typography.bodySmall)
                                if (installed.actionCount > 0) Text(tr("${installed.actionCount} operasi • ${installed.archivePaths.size} RPF",
                                    "${installed.actionCount} operations • ${installed.archivePaths.size} RPFs"),
                                    style = MaterialTheme.typography.bodySmall)
                                if (!installed.active) Text(tr("Pemulihan diperlukan", "Recovery required"),
                                    color = MaterialTheme.colorScheme.error)
                                if (installed.changes != null) {
                                    val added = installed.changes.count { it.kind == OivConflictPolicy.Kind.ADD }
                                    val replaced = installed.changes.count { it.kind == OivConflictPolicy.Kind.REPLACE }
                                    Text("ADD: $added • REPLACE: $replaced", style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = { detailId = installed.id }, enabled = !model.busy) {
                                    Text(tr("Detail file", "File details"))
                                }
                                OutlinedButton(onClick = { exportBackup.launch(model.prepareExport(installed.id)) },
                                    enabled = !model.busy && model.stackReadable && installed.readable,
                                    modifier = Modifier.fillMaxWidth()) {
                                    Text(tr("Ekspor backup (ZIP)", "Export backup (ZIP)"))
                                }
                                OutlinedButton(onClick = { restoreId = installed.id },
                                    enabled = !model.busy && model.stackReadable && latest && installed.readable,
                                    modifier = Modifier.fillMaxWidth()) {
                                    Text(if (installed.mode in setOf("fast", "fast-nested")) "Fast Restore" else "Restore")
                                }
                                OutlinedButton(onClick = { permanentId = installed.id },
                                    enabled = !model.busy && model.canRestoreAll && oldest,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.fillMaxWidth()) {
                                    Text(tr("Jadikan permanen", "Make permanent"))
                                }
                                HorizontalDivider()
                            }
                        }
                        if (model.permanentPackages.isNotEmpty()) {
                            item {
                                Text(tr("Riwayat permanen (${model.permanentPackages.size})",
                                    "Permanent history (${model.permanentPackages.size})"),
                                    style = MaterialTheme.typography.titleLarge)
                                Text(tr("Tidak bisa di-restore otomatis. Riwayat semua root; mod permanen tidak termasuk deteksi konflik backup aktif.",
                                    "No automatic restore. History across roots; permanent mods are not included in active-backup conflict detection."),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            items(model.permanentPackages, key = { "permanent-${it.id}" }) { permanent ->
                                Text(permanent.title, style = MaterialTheme.typography.titleMedium)
                                Text(tr("Permanen: ${oivDate(permanent.at, english)}", "Permanent: ${oivDate(permanent.at, english)}"),
                                    style = MaterialTheme.typography.bodySmall)
                                permanent.rootName?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                if (permanent.cleanupPending) {
                                    Text(tr("Sisa backup: ${bytes(permanent.remainingBytes)}",
                                        "Remaining backup: ${bytes(permanent.remainingBytes)}"),
                                        color = MaterialTheme.colorScheme.error)
                                    OutlinedButton(onClick = { cleanupId = permanent.id },
                                        enabled = !model.busy && model.stackReadable,
                                        modifier = Modifier.fillMaxWidth()) { Text(tr("Hapus sisa backup", "Delete remaining backup")) }
                                } else Text(tr("Backup dihapus · Tidak dapat restore", "Backup deleted · No restore"),
                                    style = MaterialTheme.typography.bodySmall)
                                HorizontalDivider()
                            }
                        }
                    }
                    item {
                        Text(tr("Tutup game saat instalasi dan restore.", "Close the game during install and restore."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (showGuide) AlertDialog(onDismissRequest = { showGuide = false },
        title = { Text(tr("Cara penggunaan", "How to use")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(tr("Install OIV", "Install OIV"), style = MaterialTheme.typography.titleMedium)
                    Text(tr(
                        "1. Tutup game dan editor lain. Pilih root game sekali.\n2. Pilih OIV, lalu periksa target.\n3. Pilih mode backup dan install.\nADD = file baru; REPLACE = file lama; CONFLICT = mod lain menyentuh target; BLOCKED = tidak dapat diinstall.",
                        "1. Close the game and other editors. Choose the game root once.\n2. Choose an OIV and check targets.\n3. Select backup mode and install.\nADD = new file; REPLACE = existing file; CONFLICT = another mod touches the target; BLOCKED = cannot install."))
                }
                item {
                    Text(tr("Mode backup", "Backup modes"), style = MaterialTheme.typography.titleMedium)
                    Text(tr(
                        "Arsip penuh: restore identik dengan backup.\nFile saja: backup lebih kecil, restore melalui rebuild dan layout RPF dapat berubah.\nFast: append atau rebuild nested; ukuran RPF bisa bertambah. Fallback aman bila tidak kompatibel. RPF bersama dapat membutuhkan backup penuh.",
                        "Full archive: byte-identical restore.\nFiles only: smaller backup, rebuild restore may change RPF layout.\nFast: append or nested rebuild; RPF can grow. Safe fallback if incompatible. Shared RPFs may require full backup."))
                }
                item {
                    Text("Mod Manager", style = MaterialTheme.typography.titleMedium)
                    Text(tr(
                        "Restore dari mod terbaru. Restore All hanya memulihkan backup aktif. Ekspor ZIP berisi data sebelum mod tersebut (bisa termasuk mod lama), untuk pemulihan manual. Jadikan permanen hanya dari mod terlama: backup dihapus, tidak bisa dibatalkan otomatis, tidak mengecilkan RPF, dan konflik dengan mod permanen tidak terlacak.",
                        "Restore newest first. Restore All recovers active backups only. Export ZIP contains pre-mod data (may include earlier mods), for manual recovery. Make oldest permanent first: deletes backup, cannot be automatically undone, does not shrink RPF, and permanent-mod conflicts are not tracked."))
                }
                item {
                    Text(tr("Penting", "Important"), style = MaterialTheme.typography.titleMedium)
                    Text(tr(
                        "Hanya RPF7 OPEN/NONE dan aset kompatibel Android. Siapkan ruang staging/backup. Jangan uninstall, hapus data, downgrade atau pindah perangkat saat backup aktif. Backup dan root OIV tidak ikut backup/migrasi otomatis Android. Simpan ZIP dan salinan RPF asli secara manual. Jika arsip berubah di luar aplikasi, restore dapat ditolak; pertahankan backup.",
                        "RPF7 OPEN/NONE and Android-compatible assets only. Allow free staging/backup space. Do not uninstall, clear data, downgrade or migrate devices with active backups. OIV backups and root are excluded from Android automatic backup/migration. Keep ZIPs and full original RPF copies manually. External archive changes can block restore; retain backups."))
                }
            }
        },
        confirmButton = { TextButton(onClick = { showGuide = false }) { Text(tr("Tutup", "Close")) } })
    if (confirm && inspection != null && !inspection.blocked) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(tr("Konfirmasi instalasi", "Confirm installation")) },
        text = {
            val warning = buildString {
                if (model.permanentPackages.isNotEmpty()) append(tr(
                    "Mod yang sudah permanen tidak tercakup dalam deteksi konflik antar-backup aktif.\n\n",
                    "Previously permanent mods are not covered by active-backup conflict detection.\n\n"))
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
    if (confirmAll && model.canRestoreAll) AlertDialog(
        onDismissRequest = { confirmAll = false },
        title = { Text(tr("Restore semua paket?", "Restore all packages?")) },
        text = { Text(tr(
            "Semua ${model.installedPackages.size} paket dengan backup aktif akan dipulihkan dari yang terbaru ke terlama. Mod permanen tidak ikut dipulihkan. Backup hanya dihapus setelah restore paket tersebut terverifikasi. Bila gagal, proses berhenti dan paket yang lebih lama tidak disentuh. Ekspor backup dahulu jika diperlukan. Tutup game.",
            "All ${model.installedPackages.size} packages with active backups will be restored newest to oldest. Permanent mods will not be restored. Each backup is removed only after that package is verified. On failure, the process stops and older packages are not attempted. Export backups first if needed. Close the game.")) },
        confirmButton = { TextButton(onClick = { confirmAll = false; model.restoreAll() }) { Text("Restore All") } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(tr("Batal", "Cancel")) } })
    detailId?.let { id ->
        val detail = model.installedPackages.firstOrNull { it.id == id }
        if (detail != null) AlertDialog(
            onDismissRequest = { detailId = null },
            title = { Text(detail.title) },
            text = {
                val changes = detail.changes
                if (changes == null) Text(tr(
                    "Daftar operasi tidak tercatat. Pemulihan mengikuti status backup.",
                    "Operation details were not recorded. Recovery follows backup status."))
                else LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(if (detail.active) tr("Target paket saat instalasi", "Package targets at install")
                        else tr("Target yang direncanakan; transaksi perlu dipulihkan", "Planned targets; transaction needs recovery"),
                        style = MaterialTheme.typography.bodySmall) }
                    items(changes) { change ->
                        Text(change.kind.name, style = MaterialTheme.typography.labelMedium)
                        Text(change.destination, style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detailId = null }) { Text(tr("Tutup", "Close")) } })
    }
    if (showHistory) AlertDialog(
        onDismissRequest = { showHistory = false },
        title = { Text(tr("Riwayat OIV", "OIV history")) },
        text = {
            val snapshot = model.history
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (snapshot.warning != null) item { Text(snapshot.warning, color = MaterialTheme.colorScheme.error) }
                if (snapshot.events.isEmpty()) item { Text(tr("Belum ada riwayat V5.", "No V5 history yet.")) }
                else {
                    item { Text(tr("Maksimum 100 operasi berhasil terakhir.", "Up to 100 most recent successful operations."),
                        style = MaterialTheme.typography.bodySmall) }
                    items(snapshot.events) { event ->
                        Text("${event.kind.name} • ${event.title}", style = MaterialTheme.typography.titleSmall)
                        Text("${oivDate(event.at, english)} • ${event.mode}", style = MaterialTheme.typography.bodySmall)
                        if (event.actionCount > 0) Text(tr("${event.actionCount} operasi", "${event.actionCount} operations"),
                            style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showHistory = false }) { Text(tr("Tutup", "Close")) } })

    permanentId?.let { id ->
        val candidate = model.installedPackages.firstOrNull { it.id == id }
        if (candidate != null) AlertDialog(
            onDismissRequest = { permanentId = null },
            title = { Text(tr("Jadikan permanen?", "Make permanent?")) },
            text = { Text(tr(
                "${candidate.title} tetap terpasang, tetapi data restore internal akan dihapus (backup saat ini: ${bytes(candidate.backupBytes)}). Hanya catatan riwayat kecil yang dipertahankan. Tindakan ini tidak dapat dibatalkan melalui aplikasi. Ekspor backup dahulu jika masih diperlukan. RPF game tidak diubah atau diperkecil. Mod yang lebih baru tetap dapat dipulihkan berurutan. Tutup game.",
                "${candidate.title} stays installed, but its internal restore backup will be deleted (current backup: ${bytes(candidate.backupBytes)}). Only a small historical record remains. This cannot be undone in the app. Export the backup first if needed. Game RPF is not modified or compacted. Newer packages can still be restored in order. Close the game.")) },
            confirmButton = { TextButton(onClick = { permanentId = null; model.makePermanent(id) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(tr("Jadikan permanen", "Make permanent"))
            } },
            dismissButton = { TextButton(onClick = { permanentId = null }) { Text(tr("Batal", "Cancel")) } })
    }
    cleanupId?.let { id ->
        AlertDialog(onDismissRequest = { cleanupId = null },
            title = { Text(tr("Hapus sisa backup?", "Delete remaining backup?")) },
            text = { Text(tr("Paket sudah permanen. Hapus hanya sisa file backup internal; tidak ada perubahan game.",
                "The package is already permanent. Delete only remaining private backup files; no game changes.")) },
            confirmButton = { TextButton(onClick = { cleanupId = null; model.cleanupPermanent(id) }) {
                Text(tr("Hapus", "Delete"))
            } },
            dismissButton = { TextButton(onClick = { cleanupId = null }) { Text(tr("Batal", "Cancel")) } })
    }

}
