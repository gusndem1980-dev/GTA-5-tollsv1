package com.gusndem.gta5tools.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.BatchEntryInfo
import com.gusndem.gta5tools.rpfeditor.CacheCleanup
import com.gusndem.gta5tools.rpfeditor.ClothingFilter
import com.gusndem.gta5tools.rpfeditor.PreviewVerdict
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import com.gusndem.gta5tools.rpfeditor.RpfCrypto
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import com.gusndem.gta5tools.rpfeditor.TexCodec
import com.gusndem.gta5tools.rpfeditor.YddConvert
import com.gusndem.gta5tools.rpfeditor.YtdConvert
import com.gusndem.gta5tools.rpfeditor.YtdFile
import com.gusndem.gta5tools.rpfeditor.YtdPreviewClassify
import com.gusndem.gta5tools.rpfeditor.planBatchMatch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors

internal class RpfEditorController(private val appContext: Context) {
    val contentResolver = appContext.contentResolver
    val cacheDir: File = appContext.cacheDir
    val filesDir: File = appContext.filesDir
    private val prefs = appContext.getSharedPreferences("rpf_editor", Context.MODE_PRIVATE)
    val worker = Executors.newSingleThreadExecutor()
    val previewExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    // Preferences & global UI state (synced with dashboard AppPrefs)
    var isEnglish by mutableStateOf(com.gusndem.gta5tools.AppPrefs.isEnglish(appContext))
    var darkTheme by mutableStateOf(com.gusndem.gta5tools.AppPrefs.isDarkTheme(appContext))
    var autoRebuildEnabled by mutableStateOf(prefs.getBoolean("auto_rebuild", true))
    var pcConvertEnabled by mutableStateOf(false) // default OFF on launch
    var yddConvertEnabled by mutableStateOf(false) // default OFF on launch
    var aesKeyLoaded by mutableStateOf(false)
    var cacheBytes by mutableStateOf(0L)

    var activeTab by mutableStateOf(MainTab.RPF)
    var progress by mutableStateOf<ProgressState?>(null)
    var activeDialog by mutableStateOf<AppDialog?>(null)
    var statusMessage by mutableStateOf("")

    // Archive & navigation state
    var selectedUri by mutableStateOf<Uri?>(null)
    var archiveDisplayName by mutableStateOf("")
    var archive by mutableStateOf<Rpf7Archive?>(null)
    var currentArchiveFile by mutableStateOf<File?>(null)
    var currentFolderPath by mutableStateOf("")
    var searchQuery by mutableStateOf("")
    var clothingFilter by mutableStateOf(ClothingFilter.ALL)
    var visibleEntryLimit by mutableIntStateOf(200)
    var versionTick by mutableIntStateOf(0)

    val archiveStack = mutableStateListOf<ArchiveLevel>()
    val stagedReplacements = mutableStateMapOf<String, File>()
    val stagedAdditions = mutableStateMapOf<String, File>()
    val stagedDeletions = mutableStateListOf<String>()
    val stagedNewFolders = mutableStateListOf<String>()
    val stagedRenames = mutableStateMapOf<String, String>()

    // Pending SAF callback targets
    var pendingExtractEntry: Rpf7Entry? = null
    var pendingReplaceEntry: Rpf7Entry? = null
    var pendingAddFolder: String = ""
    var pendingAddRename: Boolean = false
    var pendingExportYtdFile: File? = null
    var pendingTextureReplaceIndex: Int = -1
    var pendingTextureExtractIndex: Int = -1
    var pendingTextureExtractAsPng: Boolean = false
    var pendingYtdExportConvert: Boolean = false
    var pendingYtdBatchExportPng: Boolean = true
    var pendingDlcSaveTree: Boolean = false

    // Multi-select state (RPF & YTD)
    var rpfSelectionMode by mutableStateOf(false)
    val selectedRpfPaths = mutableStateListOf<String>()
    var ytdSelectionMode by mutableStateOf(false)
    val selectedYtdIndices = mutableStateListOf<Int>()

    // Auto-rebuild state
    var autoRebuildRunning by mutableStateOf(false)
    private var autoRebuildQueued = false
    private val autoRebuildConsentedUris = mutableSetOf<String>()
    private var hasShownAutoConsentThisArchive = false

    // Tool states (used by RpfEditorTools.kt)
    var xmlEditor by mutableStateOf<XmlEditorState?>(null)
    var ytdEditor by mutableStateOf<YtdEditorState?>(null)
    var modelViewer by mutableStateOf<ModelViewerState?>(null)
    // SAF source documents are never valid embedded-texture export destinations.
    var modelInputUris: Set<Uri> = emptySet()
    var modelArchiveSource: EmbeddedArchiveSource? = null
    var embeddedBackupRevision by mutableIntStateOf(0)
    var modelYtdReturn by mutableStateOf<ModelYtdReturnTarget?>(null)

    // Convert Ped → DLC state
    val convertFiles = mutableStateMapOf<String, File>()
    val convertOriginalNames = mutableStateMapOf<String, String>()
    var convertPedName by mutableStateOf("")
    var convertFemale by mutableStateOf(true)

    // 3D Editor state
    val editor3dParts = mutableStateListOf<Editor3dPart>()
    var editor3dSubtitle by mutableStateOf("")
    var editor3dSearchQuery by mutableStateOf("")

    // Inline YTD thumbnail previews for file lists
    val ytdRowPreviews = mutableStateMapOf<String, Bitmap?>()
    private val ytdPreviewPending = mutableSetOf<String>()
    private val ytdPreviewLock = Any()
    private var previewGeneration = 0L
    private val maxRowPreviews = 256

    fun ytdPreviewKey(entry: Rpf7Entry): String {
        val staged = stagedReplacements[entry.displayPath]
        val stamp = if (staged != null) "s_${staged.length()}_${staged.lastModified()}" else "e_${entry.storedSize}"
        return "${archiveStack.size}_${archiveDisplayName}_${entry.index}_$stamp"
    }

    fun clearYtdRowPreviews() {
        synchronized(ytdPreviewLock) { previewGeneration++; ytdPreviewPending.clear() }
        // Compose may still hold the bitmap until the next frame; let GC reclaim it.
        ytdRowPreviews.clear()
    }

    fun requestYtdRowPreview(entry: Rpf7Entry) {
        if (entry.encrypted || !entry.name.endsWith(".ytd", ignoreCase = true)) return
        val staged = stagedReplacements[entry.displayPath]
        val size = staged?.length() ?: entry.displaySize
        if (size <= 0L || size > 32L * 1024 * 1024) return
        val key = ytdPreviewKey(entry)
        if (key in ytdRowPreviews) return
        val generation = synchronized(ytdPreviewLock) {
            if (ytdPreviewPending.size >= 64 || !ytdPreviewPending.add(key)) return
            previewGeneration
        }
        val nestedSource = currentArchiveFile
        val topUri = selectedUri
        previewExecutor.execute {
            var bmp: Bitmap? = null
            try {
                if (synchronized(ytdPreviewLock) { generation != previewGeneration }) return@execute
                val bytes = if (staged != null && staged.isFile) {
                    staged.readBytes()
                } else {
                    val temp = File(cacheDir, "ytd_prev_${System.nanoTime()}.bin")
                    try {
                        FileOutputStream(temp).use { out ->
                            val src = nestedSource?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
                                ?: topUri?.let { contentResolver.openFileDescriptor(it, "r") }
                                ?: throw IllegalStateException("No source")
                            src.use { pfd -> Rpf7Archive.extractEntry(pfd, entry, out) }
                        }
                        require(temp.length() <= 32L * 1024 * 1024) { "Preview exceeds size limit" }
                        temp.readBytes()
                    } finally {
                        temp.delete()
                    }
                }
                val doc = YtdFile.parse(bytes)
                val tex = doc.textures.firstOrNull { it.width > 0 && it.height > 0 }
                if (tex != null) {
                    val (tw, th, px) = TexCodec.decodeThumbnail(
                        tex.format, tex.width, tex.height, tex.levels, tex.dataSlice(), 96
                    )
                    bmp = Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
                }
            } catch (_: Throwable) {
                bmp = null
            } finally {
                val finalBmp = bmp
                onUi {
                    val valid = synchronized(ytdPreviewLock) {
                        if (generation != previewGeneration) false else { ytdPreviewPending.remove(key); true }
                    }
                    if (valid) {
                        if (ytdRowPreviews.size >= maxRowPreviews) ytdRowPreviews.keys.firstOrNull()?.let { ytdRowPreviews.remove(it) }
                        ytdRowPreviews[key] = finalBmp
                    } else finalBmp?.recycle()
                }
            }
        }
    }

    init {
        loadAesKey()
        refreshCacheSize()
        statusMessage = tr(isEnglish, "Pilih file .rpf untuk mulai.", "Open an .rpf file to begin.")
    }

    fun onUi(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    fun toast(id: String, en: String = id) {
        val msg = tr(isEnglish, id, en)
        onUi {
            Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun toastRaw(msg: String) {
        onUi { Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show() }
    }

    fun setLanguage(english: Boolean) {
        isEnglish = english
        com.gusndem.gta5tools.AppPrefs.setEnglish(appContext, english)
        prefs.edit().putBoolean("lang_en", english).apply()
    }

    fun setThemeDark(dark: Boolean) {
        darkTheme = dark
        com.gusndem.gta5tools.AppPrefs.setDarkTheme(appContext, dark)
        prefs.edit().putBoolean("dark_theme", dark).apply()
    }

    fun setAutoRebuild(enabled: Boolean) {
        autoRebuildEnabled = enabled
        prefs.edit().putBoolean("auto_rebuild", enabled).apply()
        if (enabled && hasStagedChanges()) {
            maybeAutoSave()
        }
    }

    fun setPcConvert(enabled: Boolean) {
        pcConvertEnabled = enabled
    }

    fun setYddConvert(enabled: Boolean) {
        yddConvertEnabled = enabled
    }

    private fun aesKeyFile(): File = File(filesDir, "rpf-aes-key.bin")

    fun loadAesKey() {
        val f = aesKeyFile()
        if (f.isFile) {
            try {
                val parsed = RpfCrypto.parseKeyFile(f.readBytes())
                RpfCrypto.aesKey = parsed
                aesKeyLoaded = parsed != null
            } catch (_: Throwable) {
                RpfCrypto.aesKey = null
                aesKeyLoaded = false
            }
        } else {
            RpfCrypto.aesKey = null
            aesKeyLoaded = false
        }
    }

    fun importAesKey(uri: Uri) {
        worker.execute {
            try {
                val bytes = (contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("File kunci tidak dapat dibuka.")).use {
                    AppHelpers.readCapped(it, 64 * 1024)
                }
                val parsed = RpfCrypto.parseKeyFile(bytes)
                    ?: throw IllegalArgumentException("Kunci AES harus 32 byte biner atau 64 karakter hex.")
                aesKeyFile().writeBytes(parsed)
                RpfCrypto.aesKey = parsed
                onUi {
                    aesKeyLoaded = true
                    toast("Kunci AES berhasil diimpor.", "AES key imported.")
                }
            } catch (e: Throwable) {
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal impor kunci AES", "AES key import failed"), e))
            }
        }
    }

    fun removeAesKey() {
        aesKeyFile().delete()
        RpfCrypto.aesKey = null
        aesKeyLoaded = false
        toast("Kunci AES dihapus.", "AES key removed.")
    }

    fun refreshCacheSize() {
        worker.execute {
            val bytes = try {
                cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            } catch (_: Throwable) { 0L }
            onUi { cacheBytes = bytes }
        }
    }

    fun activeCacheFiles(): Set<String> {
        val set = mutableSetOf<String>()
        currentArchiveFile?.absolutePath?.let(set::add)
        stagedReplacements.values.forEach { set.add(it.absolutePath) }
        stagedAdditions.values.forEach { set.add(it.absolutePath) }
        convertFiles.values.forEach { set.add(it.absolutePath) }
        archiveStack.forEach { lvl ->
            lvl.sourceFile?.absolutePath?.let(set::add)
            lvl.stagedReplacements.values.forEach { set.add(it.absolutePath) }
            lvl.stagedAdditions.values.forEach { set.add(it.absolutePath) }
        }
        return set
    }

    fun cleanupStaleCache(
        keepPaths: Set<String> = activeCacheFiles(),
        keepNewestRecovery: Boolean = true
    ) {
        val files = cacheDir.listFiles() ?: return
        val entries = files.filter { it.isFile }.map {
            CacheCleanup.Entry(it.absolutePath, it.name, it.length(), it.lastModified())
        }
        val protectedPaths = keepPaths + files.filter { it.name.startsWith("rpf-recovery-") }.map { it.absolutePath }
        val toDelete = CacheCleanup.plan(entries, protectedPaths, System.currentTimeMillis(), keepNewestRecovery)
        for (p in toDelete) {
            try { File(p).delete() } catch (_: Throwable) {}
        }
        refreshCacheSize()
    }

    fun clearCacheManually() {
        if (autoRebuildRunning || progress != null) {
            toast("Tunggu proses selesai.", "Wait for the current operation to finish.")
            return
        }
        worker.execute {
            cleanupStaleCache(activeCacheFiles(), keepNewestRecovery = false)
            onUi { toast("Cache sementara dibersihkan.", "Temporary cache cleared.") }
        }
    }

    fun hasStagedChanges(): Boolean =
        stagedReplacements.isNotEmpty() || stagedAdditions.isNotEmpty() ||
            stagedDeletions.isNotEmpty() || stagedNewFolders.isNotEmpty() ||
            stagedRenames.isNotEmpty()

    fun anyStagedChangesInChain(): Boolean =
        hasStagedChanges() || archiveStack.any {
            it.stagedReplacements.isNotEmpty() || it.stagedAdditions.isNotEmpty() ||
                it.stagedDeletions.isNotEmpty() || it.stagedNewFolders.isNotEmpty() ||
                it.stagedRenames.isNotEmpty()
        }

    fun stagedChangeCount(): Int =
        stagedReplacements.size + stagedAdditions.size + stagedDeletions.size +
            stagedNewFolders.size + stagedRenames.size

    fun blockedByAutoRebuild(): Boolean {
        if (autoRebuildRunning) {
            toast("Sedang menyimpan otomatis, tunggu sebentar.", "Auto-saving in progress, please wait.")
            return true
        }
        return false
    }

    fun queryName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        } catch (_: Throwable) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        }
    }

    fun querySize(uri: Uri): Long {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
        } catch (_: Throwable) { -1L }
    }

    fun copyUriToCache(uri: Uri, displayName: String, prefix: String = "staged_"): File {
        val safe = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "file.bin" }
        val file = File(cacheDir, "${prefix}${System.nanoTime()}_$safe")
        val input = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("File tidak dapat dibaca.")
        input.use { src ->
            FileOutputStream(file).buffered(256 * 1024).use { dst ->
                src.copyTo(dst, 256 * 1024)
            }
        }
        return file
    }

    private fun clearCurrentStaging(deleteFiles: Boolean = true) {
        if (deleteFiles) {
            stagedReplacements.values.forEach { it.delete() }
            stagedAdditions.values.forEach { it.delete() }
        }
        stagedReplacements.clear()
        stagedAdditions.clear()
        stagedDeletions.clear()
        stagedNewFolders.clear()
        stagedRenames.clear()
    }

    private fun clearStack(deleteFiles: Boolean = true) {
        if (deleteFiles) {
            archiveStack.forEach { lvl ->
                lvl.sourceFile?.delete()
                lvl.stagedReplacements.values.forEach { it.delete() }
                lvl.stagedAdditions.values.forEach { it.delete() }
            }
        }
        archiveStack.clear()
    }

    fun inspectArchive(uri: Uri, openFor3D: Boolean = false) {
        if (blockedByAutoRebuild()) return
        val name = queryName(uri)
        val size = querySize(uri)
        progress = ProgressState(tr(isEnglish, "Membuka arsip…", "Opening archive…"), name)
        worker.execute {
            try {
                val parsed = contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    val len = if (size > 0) size else Os.fstat(pfd.fileDescriptor).st_size
                    Rpf7Archive.parse(pfd, len)
                } ?: throw IllegalStateException("Tidak dapat membuka file.")
                onUi {
                    progress = null
                    clearStack(true)
                    clearCurrentStaging(true)
                    clearRpfSelection()
                    clearYtdRowPreviews()
                    currentArchiveFile?.delete()
                    currentArchiveFile = null
                    selectedUri = uri
                    editor3dSearchQuery = ""
                    archiveDisplayName = name
                    archive = parsed
                    currentFolderPath = ""
                    searchQuery = ""
                    clothingFilter = ClothingFilter.ALL
                    visibleEntryLimit = 200
                    hasShownAutoConsentThisArchive = false
                    versionTick++
                    statusMessage = "${parsed.entries.size} entry • ${parsed.encryptionName}"
                    if (openFor3D) {
                        activeTab = MainTab.EDITOR_3D
                        autoDescendToVehiclesOrRefresh()
                    } else {
                        refreshEditor3dList()
                    }
                }
            } catch (e: Throwable) {
                onUi {
                    progress = null
                    val msg = AppHelpers.describeError(tr(isEnglish, "Gagal membuka arsip", "Failed to open archive"), e)
                    statusMessage = msg
                    toastRaw(msg)
                }
            }
        }
    }

    fun currentFolderRows(): List<EntryRow> {
        val parsed = archive ?: return emptyList()
        val folder = currentFolderPath
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val q = searchQuery.trim().lowercase(Locale.US)
        val rows = mutableListOf<EntryRow>()
        val seenDirs = mutableSetOf<String>()

        if (q.isNotEmpty()) {
            // Search across entire archive level
            for (e in parsed.entries) {
                if (e.displayPath.isEmpty()) continue
                val shown = stagedRenames[e.displayPath] ?: e.name
                if (shown.lowercase(Locale.US).contains(q) &&
                    clothingFilter.matches(shown, e.kind == RpfEntryKind.DIRECTORY)
                ) {
                    rows.add(EntryRow.Existing(e))
                }
            }
            for ((path, file) in stagedAdditions) {
                val nm = path.substringAfterLast('/')
                if (nm.lowercase(Locale.US).contains(q) && clothingFilter.matches(nm, false)) {
                    rows.add(EntryRow.AddedFile(path, file))
                }
            }
            for (path in stagedNewFolders) {
                val nm = path.substringAfterLast('/')
                if (nm.lowercase(Locale.US).contains(q) && clothingFilter.matches(nm, true)) {
                    rows.add(EntryRow.AddedFolder(path))
                }
            }
        } else {
            // Current folder direct children
            for (e in parsed.entries) {
                val dp = e.displayPath
                if (dp.isEmpty()) continue
                val parent = dp.substringBeforeLast('/', "")
                if (parent == folder) {
                    val shown = stagedRenames[dp] ?: e.name
                    if (clothingFilter.matches(shown, e.kind == RpfEntryKind.DIRECTORY)) {
                        rows.add(EntryRow.Existing(e))
                        if (e.kind == RpfEntryKind.DIRECTORY) seenDirs.add(dp.lowercase(Locale.US))
                    }
                }
            }
            for ((path, file) in stagedAdditions) {
                val parent = path.substringBeforeLast('/', "")
                if (parent == folder) {
                    val nm = path.substringAfterLast('/')
                    if (clothingFilter.matches(nm, false)) rows.add(EntryRow.AddedFile(path, file))
                } else if (path.startsWith(prefix)) {
                    val rest = path.removePrefix(prefix)
                    if ('/' in rest) {
                        val subDir = prefix + rest.substringBefore('/')
                        if (seenDirs.add(subDir.lowercase(Locale.US)) &&
                            clothingFilter.matches(subDir.substringAfterLast('/'), true)
                        ) {
                            rows.add(EntryRow.AddedFolder(subDir))
                        }
                    }
                }
            }
            for (path in stagedNewFolders) {
                val parent = path.substringBeforeLast('/', "")
                if (parent == folder && seenDirs.add(path.lowercase(Locale.US))) {
                    val nm = path.substringAfterLast('/')
                    if (clothingFilter.matches(nm, true)) rows.add(EntryRow.AddedFolder(path))
                }
            }
        }

        return rows.sortedWith(compareBy<EntryRow> {
            when (it) {
                is EntryRow.Existing -> if (it.entry.kind == RpfEntryKind.DIRECTORY) 0 else 1
                is EntryRow.AddedFolder -> 0
                is EntryRow.AddedFile -> 1
            }
        }.thenBy {
            when (it) {
                is EntryRow.Existing -> (stagedRenames[it.entry.displayPath] ?: it.entry.name).lowercase(Locale.US)
                is EntryRow.AddedFolder -> it.path.substringAfterLast('/').lowercase(Locale.US)
                is EntryRow.AddedFile -> it.path.substringAfterLast('/').lowercase(Locale.US)
            }
        })
    }

    fun isEntryDeleted(path: String): Boolean =
        stagedDeletions.any { path == it || path.startsWith("$it/") }

    fun toggleDelete(path: String) {
        if (blockedByAutoRebuild()) return
        if (path in stagedDeletions) {
            stagedDeletions.remove(path)
        } else {
            stagedDeletions.add(path)
            stagedReplacements.remove(path)?.delete()
        }
        versionTick++
        maybeAutoSave()
    }

    fun clearRpfSelection() {
        selectedRpfPaths.clear()
        rpfSelectionMode = false
    }

    fun toggleRpfSelection(path: String) {
        if (path in selectedRpfPaths) {
            selectedRpfPaths.remove(path)
            if (selectedRpfPaths.isEmpty()) rpfSelectionMode = false
        } else {
            selectedRpfPaths.add(path)
            rpfSelectionMode = true
        }
    }

    fun selectAllRpfRows(rows: List<EntryRow>) {
        val paths = rows.map {
            when (it) {
                is EntryRow.Existing -> it.entry.displayPath
                is EntryRow.AddedFile -> it.path
                is EntryRow.AddedFolder -> it.path
            }
        }
        if (paths.isEmpty()) return
        selectedRpfPaths.clear()
        selectedRpfPaths.addAll(paths)
        rpfSelectionMode = true
    }

    fun clearYtdSelection() {
        selectedYtdIndices.clear()
        ytdSelectionMode = false
    }

    fun toggleYtdSelection(index: Int) {
        if (index in selectedYtdIndices) {
            selectedYtdIndices.remove(index)
            if (selectedYtdIndices.isEmpty()) ytdSelectionMode = false
        } else {
            selectedYtdIndices.add(index)
            ytdSelectionMode = true
        }
    }

    fun selectAllYtdIndices(indices: List<Int>) {
        if (indices.isEmpty()) return
        selectedYtdIndices.clear()
        selectedYtdIndices.addAll(indices)
        ytdSelectionMode = true
    }

    fun deleteSelectedRpfEntries() {
        if (blockedByAutoRebuild()) return
        val targets = selectedRpfPaths.toList()
        if (targets.isEmpty()) return
        val parsed = archive
        val existingSet = parsed?.entries?.map { it.displayPath }?.toSet() ?: emptySet()
        var modified = 0
        for (p in targets) {
            when {
                p in stagedAdditions -> {
                    stagedAdditions.remove(p)?.delete()
                    modified++
                }
                p in stagedNewFolders -> {
                    stagedNewFolders.removeAll { it == p || it.startsWith("$p/") }
                    val drop = stagedAdditions.keys.filter { it.startsWith("$p/") }
                    drop.forEach { stagedAdditions.remove(it)?.delete() }
                    modified++
                }
                p in existingSet -> {
                    if (p in stagedDeletions) {
                        stagedDeletions.remove(p)
                    } else {
                        stagedDeletions.add(p)
                        stagedReplacements.remove(p)?.delete()
                    }
                    modified++
                }
            }
        }
        clearRpfSelection()
        if (modified > 0) {
            versionTick++
            toast("$modified item diperbarui.", "$modified items updated.")
            maybeAutoSave()
        }
    }

    fun extractSelectedRpfToTree(treeUri: Uri) {
        val parsed = archive ?: return
        val targets = selectedRpfPaths.toList()
        if (targets.isEmpty()) return
        val existingMap = parsed.entries.associateBy { it.displayPath }
        val fileItems = mutableListOf<Pair<String, Rpf7Entry?>>()
        for (p in targets) {
            val e = existingMap[p]
            if (e != null && e.kind != RpfEntryKind.DIRECTORY) {
                fileItems.add(p to e)
            } else if (p in stagedAdditions) {
                fileItems.add(p to null)
            }
        }
        if (fileItems.isEmpty()) {
            toast("Tidak ada file yang bisa diekstrak (hanya folder).", "No files to extract (folders only).")
            return
        }
        progress = ProgressState(tr(isEnglish, "Mengekstrak file…", "Extracting files…"), "", 0, fileItems.size)
        worker.execute {
            var okCount = 0
            var failCount = 0
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
            val usedNames = mutableSetOf<String>()
            for ((idx, pair) in fileItems.withIndex()) {
                val (path, entry) = pair
                val rawName = entry?.name ?: path.substringAfterLast('/')
                var outName = AppHelpers.cleanFileName(rawName).ifBlank { "file_$idx.bin" }
                if (!usedNames.add(outName.lowercase(Locale.US))) {
                    val stem = outName.substringBeforeLast('.')
                    val ext = outName.substringAfterLast('.', "")
                    outName = if (ext.isNotEmpty() && ext != outName) "${stem}_$idx.$ext" else "${outName}_$idx"
                    usedNames.add(outName.lowercase(Locale.US))
                }
                onUi { progress = ProgressState(tr(isEnglish, "Mengekstrak file…", "Extracting files…"), outName, idx + 1, fileItems.size) }
                try {
                    val docUri = DocumentsContract.createDocument(contentResolver, rootUri, "application/octet-stream", outName)
                        ?: throw IllegalStateException("Gagal membuat $outName")
                    val out = contentResolver.openOutputStream(docUri, "wt")
                        ?: throw IllegalStateException("Tidak dapat menulis $outName")
                    out.use { dst ->
                        if (entry != null) {
                            val staged = stagedReplacements[entry.displayPath]
                            if (staged != null && staged.isFile) {
                                staged.inputStream().buffered(256 * 1024).use { it.copyTo(dst, 256 * 1024) }
                            } else if (currentArchiveFile != null) {
                                ParcelFileDescriptor.open(currentArchiveFile!!, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                                    Rpf7Archive.extractEntry(pfd, entry, dst)
                                }
                            } else if (selectedUri != null) {
                                (contentResolver.openFileDescriptor(selectedUri!!, "r")
                                    ?: throw IllegalStateException("Arsip tidak tersedia.")).use { pfd ->
                                    Rpf7Archive.extractEntry(pfd, entry, dst)
                                }
                            } else throw IllegalStateException("Sumber arsip tidak tersedia.")
                        } else {
                            val f = stagedAdditions[path] ?: throw IllegalStateException("File staged hilang.")
                            f.inputStream().buffered(256 * 1024).use { it.copyTo(dst, 256 * 1024) }
                        }
                    }
                    okCount++
                } catch (_: Throwable) {
                    failCount++
                }
            }
            onUi {
                progress = null
                clearRpfSelection()
                if (failCount == 0) toast("$okCount file diekstrak.", "$okCount files extracted.")
                else toast("$okCount diekstrak, $failCount gagal.", "$okCount extracted, $failCount failed.")
            }
        }
    }

    fun removeStagedAddition(path: String) {
        if (blockedByAutoRebuild()) return
        stagedAdditions.remove(path)?.delete()
        versionTick++
        maybeAutoSave()
    }

    fun removeStagedFolder(path: String) {
        if (blockedByAutoRebuild()) return
        stagedNewFolders.removeAll { it == path || it.startsWith("$path/") }
        val toDrop = stagedAdditions.keys.filter { it.startsWith("$path/") }
        toDrop.forEach { stagedAdditions.remove(it)?.delete() }
        versionTick++
        maybeAutoSave()
    }

    fun createFolder(rawName: String) {
        if (blockedByAutoRebuild()) return
        val name = AppHelpers.validateNewFolderName(rawName)
        if (name == null) {
            toast("Nama folder tidak valid.", "Invalid folder name.")
            return
        }
        val path = if (currentFolderPath.isEmpty()) name else "$currentFolderPath/$name"
        if (path !in stagedNewFolders) stagedNewFolders.add(path)
        versionTick++
        toast("Folder dibuat: $path", "Folder created: $path")
        maybeAutoSave()
    }

    fun renameEntry(entry: Rpf7Entry, rawNewName: String) {
        if (blockedByAutoRebuild()) return
        val cleaned = AppHelpers.cleanFileName(rawNewName)
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") {
            toast("Nama baru tidak valid.", "Invalid name.")
            return
        }
        if (cleaned == entry.name) stagedRenames.remove(entry.displayPath)
        else stagedRenames[entry.displayPath] = cleaned
        versionTick++
        maybeAutoSave()
    }

    fun discardStagedChanges() {
        if (blockedByAutoRebuild()) return
        clearCurrentStaging(true)
        versionTick++
        toast("Perubahan sementara dibatalkan.", "Staged changes discarded.")
        refreshCacheSize()
    }

    fun extractEntryBytes(entry: Rpf7Entry): ByteArray {
        val nestedSource = currentArchiveFile
        val topUri = selectedUri
        val temp = File(cacheDir, "extract_${System.nanoTime()}.bin")
        try {
            FileOutputStream(temp).use { out ->
                if (nestedSource != null) {
                    ParcelFileDescriptor.open(nestedSource, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        Rpf7Archive.extractEntry(pfd, entry, out)
                    }
                } else if (topUri != null) {
                    (contentResolver.openFileDescriptor(topUri, "r")
                        ?: throw IllegalStateException("Sumber arsip tidak dapat dibuka.")).use { pfd ->
                        Rpf7Archive.extractEntry(pfd, entry, out)
                    }
                } else throw IllegalStateException("Sumber arsip tidak tersedia.")
            }
            return temp.readBytes()
        } finally {
            temp.delete()
        }
    }

    fun extractEntryToUri(entry: Rpf7Entry, destination: Uri) {
        progress = ProgressState(tr(isEnglish, "Mengekstrak…", "Extracting…"), entry.name)
        worker.execute {
            try {
                val staged = stagedReplacements[entry.displayPath]
                val out = contentResolver.openOutputStream(destination, "wt")
                    ?: throw IllegalStateException("File tujuan tidak dapat dibuat.")
                out.use { dst ->
                    if (staged != null && staged.isFile) {
                        staged.inputStream().buffered(256 * 1024).use { it.copyTo(dst, 256 * 1024) }
                    } else if (currentArchiveFile != null) {
                        ParcelFileDescriptor.open(currentArchiveFile!!, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            Rpf7Archive.extractEntry(pfd, entry, dst)
                        }
                    } else if (selectedUri != null) {
                        (contentResolver.openFileDescriptor(selectedUri!!, "r")
                            ?: throw IllegalStateException("Arsip tidak dapat dibuka.")).use { pfd ->
                            Rpf7Archive.extractEntry(pfd, entry, dst)
                        }
                    } else throw IllegalStateException("Sumber arsip tidak tersedia.")
                }
                onUi {
                    progress = null
                    toast("Berhasil diekstrak: ${entry.name}", "Extracted: ${entry.name}")
                }
            } catch (e: Throwable) {
                onUi {
                    progress = null
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Ekstrak gagal", "Extract failed"), e))
                }
            }
        }
    }

    fun forceAsIsFor(name: String): Boolean = when {
        name.endsWith(".ydd", ignoreCase = true) -> !yddConvertEnabled
        name.endsWith(".ytd", ignoreCase = true) -> !pcConvertEnabled
        else -> true
    }

    fun previewFor(
        file: File, originalName: String, targetPath: String, targetEntry: Rpf7Entry?
    ): ReplacePreview {
        val isYtd = originalName.endsWith(".ytd", true) || targetPath.endsWith(".ytd", true)
        val isYdd = originalName.endsWith(".ydd", true) || targetPath.endsWith(".ydd", true)
        if (isYdd) {
            var targetBrief = tr(isEnglish, "file baru", "new file")
            var targetBytes: ByteArray? = null
            if (targetEntry != null) {
                targetBrief = try {
                    targetBytes = extractEntryBytes(targetEntry)
                    val info = YddConvert.inspect(targetBytes!!)
                    when {
                        info == null -> tr(isEnglish, "tidak terbaca", "unreadable")
                        info.isPc -> ".ydd PC"
                        else -> ".ydd Android"
                    }
                } catch (_: Throwable) { tr(isEnglish, "tidak terbaca", "unreadable") }
            }
            if (file.length() > 256L * 1024 * 1024) {
                return ReplacePreview("$originalName\n.ydd > 256 MB → $targetBrief", PreviewVerdict.CANNOT_CONVERT, PreviewKind.YDD)
            }
            val incomingBytes = try { file.readBytes() } catch (_: Throwable) { null }
            val info = incomingBytes?.let { try { YddConvert.inspect(it) } catch (_: Throwable) { null } }
            return when {
                info == null -> ReplacePreview("$originalName\n.ydd tidak terbaca → $targetBrief", PreviewVerdict.CANNOT_CONVERT, PreviewKind.YDD)
                info.isPc && incomingBytes != null && YddConvert.isFullPed(incomingBytes, targetBytes) ->
                    ReplacePreview("$originalName\n.ydd PC (ped utuh) → $targetBrief", PreviewVerdict.PED_AS_IS, PreviewKind.YDD)
                info.isPc && incomingBytes != null && YddConvert.isNativePcPropAsIs(incomingBytes, targetBytes) ->
                    ReplacePreview("$originalName\n.ydd PC (prop asli) → $targetBrief", PreviewVerdict.PROP_AS_IS, PreviewKind.YDD)
                info.isPc -> ReplacePreview(
                    "$originalName\n.ydd PC → $targetBrief",
                    if (yddConvertEnabled) PreviewVerdict.MUST_CONVERT else PreviewVerdict.MUST_CONVERT_SWITCH_OFF,
                    PreviewKind.YDD
                )
                else -> ReplacePreview("$originalName\n.ydd Android → $targetBrief", PreviewVerdict.ALREADY_ANDROID, PreviewKind.YDD)
            }
        }
        if (!isYtd) return ReplacePreview(originalName, PreviewVerdict.NOT_YTD, PreviewKind.OTHER)
        var targetBrief = tr(isEnglish, "file baru", "new file")
        if (targetEntry != null) {
            targetBrief = if (targetEntry.storedSize > 256L * 1024 * 1024) "> 256 MB"
            else try { AppHelpers.textureBrief(YtdFile.summarize(extractEntryBytes(targetEntry))) }
            catch (_: Throwable) { tr(isEnglish, "tidak terbaca", "unreadable") }
        }
        if (file.length() > 256L * 1024 * 1024) {
            return ReplacePreview("$originalName\n.ytd > 256 MB → $targetBrief", PreviewVerdict.CANNOT_CONVERT)
        }
        val infos = try { YtdFile.summarize(file.readBytes()) } catch (_: Throwable) {
            return ReplacePreview("$originalName\n.ytd tidak terbaca → $targetBrief", PreviewVerdict.CANNOT_CONVERT)
        }
        val verdict = YtdPreviewClassify.classifyInfos(
            isYtd = true, fileBytes = file.length(), textures = infos,
            switchOn = pcConvertEnabled, hasOriginalTarget = targetEntry != null
        )
        return ReplacePreview("$originalName\n${AppHelpers.textureBrief(infos)} → $targetBrief", verdict)
    }

    fun convertIfNeeded(file: File, entry: Rpf7Entry?, convertYtd: Boolean = pcConvertEnabled, onTextureProgress: ((Int, Int) -> Unit)? = null): ConvertOutcome {
        val isYddFile = file.name.endsWith(".ydd", true) || entry?.name?.endsWith(".ydd", true) == true
        if (isYddFile) {
            if (!yddConvertEnabled) return ConvertOutcome(file, false)
            if (file.length() > 256L * 1024 * 1024) {
                throw IllegalStateException("File .ydd di atas 256 MB belum bisa dikonversi.")
            }
            val incomingBytes = file.readBytes()
            if (!YddConvert.isPcYdd(incomingBytes)) {
                if (YddConvert.inspect(incomingBytes) == null) {
                    throw IllegalStateException("File .ydd masuk tidak dapat dibaca.")
                }
                return ConvertOutcome(file, false)
            }
            val originalBytes = if (entry != null && entry.kind == RpfEntryKind.RESOURCE &&
                entry.storedSize <= 256L * 1024 * 1024
            ) {
                try { extractEntryBytes(entry) } catch (_: Throwable) { null }
            } else null
            if (YddConvert.isFullPed(incomingBytes, originalBytes)) {
                return ConvertOutcome(file, false, fullPedAsIs = true)
            }
            if (YddConvert.isNativePcPropAsIs(incomingBytes, originalBytes)) {
                return ConvertOutcome(file, false, nativePropAsIs = true)
            }
            val result = YddConvert.convertIfNeeded(incomingBytes, originalBytes)
                ?: return ConvertOutcome(file, false)
            val converted = File(cacheDir, "staged_${System.nanoTime()}_converted_${AppHelpers.cleanFileName(file.name)}")
            converted.writeBytes(result)
            file.delete()
            return ConvertOutcome(converted, true)
        }
        if (!convertYtd) return ConvertOutcome(file, false)
        if (entry == null || entry.kind != RpfEntryKind.RESOURCE) return ConvertOutcome(file, false)
        if (!entry.name.endsWith(".ytd", true)) return ConvertOutcome(file, false)
        val cap = 256L * 1024 * 1024
        if (file.length() > cap || entry.storedSize > cap) return ConvertOutcome(file, false)
        val incomingBytes = try { file.readBytes() } catch (_: Throwable) { return ConvertOutcome(file, false) }
        val incomingInfos = YtdFile.summarize(incomingBytes)
        if (!incomingInfos.any { YtdConvert.needsConvertTexture(it) }) return ConvertOutcome(file, false)
        val originalBytes = extractEntryBytes(entry)
        YtdFile.summarize(originalBytes)
        val result = YtdConvert.convertIfNeeded(incomingBytes, originalBytes, onTextureProgress) ?: return ConvertOutcome(file, false)
        val converted = File(cacheDir, "staged_${System.nanoTime()}_converted_${AppHelpers.cleanFileName(file.name)}")
        converted.writeBytes(result.bytes)
        file.delete()
        return ConvertOutcome(converted, true)
    }

    fun handlePickedSingleReplace(uri: Uri, entry: Rpf7Entry) {
        if (blockedByAutoRebuild()) return
        val name = AppHelpers.cleanFileName(queryName(uri))
        progress = ProgressState(tr(isEnglish, "Memeriksa file…", "Inspecting file…"), name)
        worker.execute {
            try {
                val staged = copyUriToCache(uri, name)
                val preview = previewFor(staged, name, entry.displayPath, entry)
                onUi {
                    progress = null
                    activeDialog = AppDialog.SingleReplacePreview(staged, entry, preview)
                }
            } catch (e: Throwable) {
                onUi {
                    progress = null
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal membaca file", "Failed to read file"), e))
                }
            }
        }
    }

    fun proceedSingleReplace(file: File, entry: Rpf7Entry, convertYtd: Boolean = pcConvertEnabled) {
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val cancel: () -> Unit = {
            cancelled.set(true)
            progress = ProgressState(tr(isEnglish, "Menunggu proses aman berhenti…", "Waiting for safe stop…"), entry.name)
        }
        progress = ProgressState(tr(isEnglish, "Memproses file 1/1…", "Processing file 1/1…"), entry.name,
            cancelLabel = tr(isEnglish, "Batal", "Cancel"), onCancel = cancel)
        worker.execute {
            try {
                val outcome = convertIfNeeded(file, entry, convertYtd) { done, total ->
                    onUi {
                        if (!cancelled.get()) progress = ProgressState(
                            tr(isEnglish, "Konversi tekstur $done/$total", "Converting textures $done/$total"),
                            entry.name, done, total, tr(isEnglish, "Batal", "Cancel"), cancel
                        )
                    }
                }
                onUi {
                    progress = null
                    if (cancelled.get()) {
                        outcome.file.delete()
                        toast("Replace dibatalkan.", "Replace cancelled.")
                        return@onUi
                    }
                    stagedDeletions.remove(entry.displayPath)
                    stagedReplacements[entry.displayPath]?.delete()
                    stagedReplacements[entry.displayPath] = outcome.file
                    versionTick++
                    when {
                        outcome.converted -> toast("Replace disiapkan (dikonversi PC→Android).", "Replace staged (converted PC→Android).")
                        outcome.fullPedAsIs -> toast("Replace disiapkan (ped utuh apa adanya).", "Replace staged (full ped as-is).")
                        outcome.nativePropAsIs -> toast("Replace disiapkan (prop asli apa adanya).", "Replace staged (native prop as-is).")
                        else -> toast("Replace disiapkan: ${entry.name}", "Replace staged: ${entry.name}")
                    }
                    maybeAutoSave()
                }
            } catch (e: Throwable) {
                file.delete()
                onUi {
                    progress = null
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Replace gagal", "Replace failed"), e))
                }
            }
        }
    }

    fun handlePickedAdditions(uris: List<Uri>, folder: String, forceRename: Boolean) {
        if (uris.isEmpty() || blockedByAutoRebuild()) return
        progress = ProgressState(tr(isEnglish, "Menyiapkan file…", "Preparing files…"), "", 0, uris.size)
        worker.execute {
            val candidates = mutableListOf<AddCandidate>()
            val rejected = mutableListOf<String>()
            for ((idx, uri) in uris.withIndex()) {
                val name = AppHelpers.cleanFileName(queryName(uri))
                onUi { progress = ProgressState(tr(isEnglish, "Menyiapkan file…", "Preparing files…"), name, idx + 1, uris.size) }
                try {
                    val staged = copyUriToCache(uri, name)
                    val target = AppHelpers.automaticAddPath(folder, name)
                    val preview = previewFor(staged, name, target, null)
                    candidates.add(AddCandidate(staged, name, target, forceRename, preview))
                } catch (e: Throwable) {
                    rejected.add(AppHelpers.describeError(name, e))
                }
            }
            onUi {
                progress = null
                if (candidates.isEmpty()) {
                    toastRaw(rejected.firstOrNull() ?: tr(isEnglish, "Tidak ada file valid.", "No valid files."))
                } else if (forceRename && candidates.size == 1) {
                    activeDialog = AppDialog.AddConfirm(candidates[0], rejected)
                } else {
                    applyAddCandidates(candidates, rejected)
                }
            }
        }
    }

    fun applyAddCandidates(candidates: List<AddCandidate>, priorRejected: List<String> = emptyList()) {
        val added = mutableListOf<String>()
        val skipped = priorRejected.toMutableList()
        for (c in candidates) {
            val norm = AppHelpers.normalizeAddPath(c.targetPath)
            if (norm == null) {
                c.file.delete()
                skipped.add("${c.originalName}: path tidak valid")
                continue
            }
            stagedAdditions[norm]?.delete()
            stagedAdditions[norm] = c.file
            added.add(norm)
        }
        versionTick++
        if (added.isNotEmpty() || skipped.isNotEmpty()) {
            toastRaw(
                tr(isEnglish, "${added.size} ditambah", "${added.size} added") +
                    if (skipped.isNotEmpty()) tr(isEnglish, ", ${skipped.size} dilewati", ", ${skipped.size} skipped") else ""
            )
            if (added.isNotEmpty()) maybeAutoSave()
        }
    }

    fun handlePickedBatch(uris: List<Uri>, folder: String) {
        val parsed = archive ?: return
        if (uris.isEmpty() || blockedByAutoRebuild()) return
        progress = ProgressState(tr(isEnglish, "Mencocokkan file batch…", "Matching batch files…"), "", 0, uris.size)
        worker.execute {
            val entryInfos = parsed.entries.filter { it.displayPath.isNotEmpty() }.map {
                BatchEntryInfo(it.name, it.displayPath, it.kind == RpfEntryKind.DIRECTORY, it.encrypted, isEntryDeleted(it.displayPath))
            }
            val stagedPaths = stagedAdditions.keys.toList()
            val plan = mutableListOf<BatchPlanItem>()
            val skipped = mutableListOf<String>()
            for ((idx, uri) in uris.withIndex()) {
                val name = AppHelpers.cleanFileName(queryName(uri))
                onUi { progress = ProgressState(tr(isEnglish, "Mencocokkan file batch…", "Matching batch files…"), name, idx + 1, uris.size) }
                try {
                    val decision = planBatchMatch(name, folder, entryInfos, stagedPaths, forceAsIsFor(name))
                    if (decision.action == "SKIP" || decision.targetPath == null) {
                        skipped.add(decision.reason ?: "$name dilewati")
                        continue
                    }
                    val staged = copyUriToCache(uri, name)
                    plan.add(
                        BatchPlanItem(
                            file = staged,
                            originalName = name,
                            action = decision.action,
                            targetPath = decision.targetPath,
                            targetPaths = decision.targetPaths,
                            reason = decision.reason
                        )
                    )
                } catch (e: Throwable) {
                    skipped.add(AppHelpers.describeError(name, e))
                }
            }
            onUi {
                progress = null
                if (plan.isEmpty()) {
                    activeDialog = AppDialog.InfoMessage(
                        tr(isEnglish, "Batch", "Batch"),
                        skipped.joinToString("\n").ifBlank { tr(isEnglish, "Tidak ada file cocok.", "No matching files.") }
                    )
                } else {
                    activeDialog = AppDialog.BatchConfirm(plan, skipped)
                }
            }
        }
    }

    fun applyBatchPlan(items: List<BatchPlanItem>, initialSkipped: List<String>, convertYtd: Boolean = pcConvertEnabled) {
        val parsed = archive ?: return
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val cancel: () -> Unit = {
            cancelled.set(true)
            progress = ProgressState(tr(isEnglish, "Berhenti setelah file aktif…", "Stopping after current file…"))
        }
        progress = ProgressState(tr(isEnglish, "Menerapkan batch…", "Applying batch…"), "", 0, items.size,
            tr(isEnglish, "Batal", "Cancel"), cancel)
        worker.execute {
            val converted = mutableListOf<String>()
            val fullPed = mutableListOf<String>()
            val nativeProp = mutableListOf<String>()
            val failed = mutableListOf<String>()
            val skipped = initialSkipped.toMutableList()
            var processed = 0
            for ((idx, item) in items.withIndex()) {
                if (cancelled.get()) { item.file.delete(); continue }
                onUi {
                    val percent = (idx.toLong() * 100 / items.size).toInt()
                    if (!cancelled.get()) progress = ProgressState(
                        tr(isEnglish, "Memproses file ${idx + 1}/${items.size} • $percent%", "Processing file ${idx + 1}/${items.size} • $percent%"),
                        item.originalName, idx, items.size, tr(isEnglish, "Batal", "Cancel"), cancel
                    )
                }
                try {
                    when (item.action) {
                        "REPLACE" -> {
                            for (tp in item.targetPaths) {
                                val targetEntry = parsed.entries.firstOrNull { it.displayPath == tp }
                                val srcCopy = if (item.targetPaths.size > 1) {
                                    File(cacheDir, "staged_${System.nanoTime()}_${AppHelpers.cleanFileName(item.originalName)}").also {
                                        item.file.copyTo(it, overwrite = true)
                                    }
                                } else item.file
                                val outcome = try {
                                    convertIfNeeded(srcCopy, targetEntry, convertYtd) { done, total ->
                                        onUi {
                                            if (!cancelled.get()) progress = ProgressState(
                                                tr(isEnglish, "Memproses file ${idx + 1}/${items.size} • ${idx.toLong() * 100 / items.size}%", "Processing file ${idx + 1}/${items.size} • ${idx.toLong() * 100 / items.size}%"),
                                                item.originalName + "\n" + tr(isEnglish, "Tekstur $done/$total", "Textures $done/$total"),
                                                idx, items.size, tr(isEnglish, "Batal", "Cancel"), cancel
                                            )
                                        }
                                    }
                                } catch (e: Throwable) {
                                    if (srcCopy != item.file) srcCopy.delete()
                                    throw e
                                }
                                onUi {
                                    stagedDeletions.remove(tp)
                                    stagedReplacements[tp]?.delete()
                                    stagedReplacements[tp] = outcome.file
                                }
                                if (outcome.converted) converted.add(tp)
                                if (outcome.fullPedAsIs) fullPed.add(tp)
                                if (outcome.nativePropAsIs) nativeProp.add(tp)
                            }
                            if (item.targetPaths.size > 1) item.file.delete()
                        }
                        "REPLACE_STAGED", "ADD" -> {
                            onUi {
                                stagedAdditions[item.targetPath]?.delete()
                                stagedAdditions[item.targetPath] = item.file
                            }
                        }
                        else -> item.file.delete()
                    }
                } catch (e: Throwable) {
                    item.file.delete()
                    failed.add(AppHelpers.describeError(item.originalName, e))
                }
                processed++
            }
            onUi {
                progress = null
                versionTick++
                if (cancelled.get()) {
                    toast("Batch dihentikan: $processed/${items.size}. Hasil dipertahankan sebagai staged; simpan manual.", "Batch stopped: $processed/${items.size}. Results kept staged; save manually.")
                    return@onUi
                }
                val res = ImportResult(converted, fullPed, nativeProp, skipped, failed)
                if (converted.isNotEmpty() || fullPed.isNotEmpty() || nativeProp.isNotEmpty() || skipped.isNotEmpty() || failed.isNotEmpty()) {
                    activeDialog = AppDialog.ImportResultDialog(
                        res,
                        tr(isEnglish, "${items.size} file diproses.", "${items.size} files processed.")
                    )
                } else {
                    toast("Batch selesai: ${items.size} file.", "Batch complete: ${items.size} files.")
                }
                maybeAutoSave()
            }
        }
    }

    fun handlePickedFolderTree(treeUri: Uri, destFolder: String) {
        val parsed = archive ?: return
        if (blockedByAutoRebuild()) return
        progress = ProgressState(tr(isEnglish, "Memindai folder…", "Scanning folder…"))
        worker.execute {
            try {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val rootName = queryDocName(treeUri, rootDocId).ifBlank { "folder" }
                val folders = mutableListOf<String>()
                val items = mutableListOf<FolderImportItem>()
                val skipped = mutableListOf<String>()
                val existingMap = parsed.entries.associateBy { it.displayPath.lowercase(Locale.US) }

                fun walk(docId: String, relPath: String) {
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                    contentResolver.query(
                        childrenUri,
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE
                        ), null, null, null
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val cid = c.getString(0)
                            val cname = AppHelpers.cleanFileName(c.getString(1) ?: continue)
                            val mime = c.getString(2)
                            val childRel = if (relPath.isEmpty()) cname else "$relPath/$cname"
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                val targetDir = if (destFolder.isEmpty()) childRel else "$destFolder/$childRel"
                                folders.add(targetDir)
                                walk(cid, childRel)
                            } else {
                                val targetPath = if (destFolder.isEmpty()) childRel else "$destFolder/$childRel"
                                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cid)
                                try {
                                    val staged = copyUriToCache(childUri, cname)
                                    val existing = existingMap[targetPath.lowercase(Locale.US)]
                                    if (existing != null) {
                                        if (existing.kind == RpfEntryKind.DIRECTORY) {
                                            staged.delete()
                                            skipped.add("$targetPath (sudah ada sebagai folder)")
                                        } else {
                                            items.add(FolderImportItem(staged, existing.displayPath, cname, "REPLACE", targetEntry = existing))
                                        }
                                    } else {
                                        items.add(FolderImportItem(staged, targetPath, cname, "ADD"))
                                    }
                                } catch (e: Throwable) {
                                    skipped.add(AppHelpers.describeError(childRel, e))
                                }
                            }
                        }
                    }
                }
                val topDir = if (destFolder.isEmpty()) rootName else "$destFolder/$rootName"
                folders.add(topDir)
                walk(rootDocId, rootName)
                onUi {
                    progress = null
                    activeDialog = AppDialog.FolderImportConfirm(
                        FolderImportPlan(rootName, destFolder, items, folders, skipped)
                    )
                }
            } catch (e: Throwable) {
                onUi {
                    progress = null
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal memindai folder", "Folder scan failed"), e))
                }
            }
        }
    }

    private fun queryDocName(treeUri: Uri, docId: String): String {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return try {
            contentResolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else ""
            } ?: ""
        } catch (_: Throwable) { "" }
    }

    fun applyFolderImportPlan(plan: FolderImportPlan) {
        progress = ProgressState(tr(isEnglish, "Mengimpor folder…", "Importing folder…"), plan.rootFolderName, 0, plan.items.size)
        worker.execute {
            val converted = mutableListOf<String>()
            val failed = mutableListOf<String>()
            for ((idx, item) in plan.items.withIndex()) {
                onUi { progress = ProgressState(tr(isEnglish, "Mengimpor folder…", "Importing folder…"), item.originalName, idx + 1, plan.items.size) }
                try {
                    if (item.action == "REPLACE" && item.targetEntry != null) {
                        val outcome = convertIfNeeded(item.file, item.targetEntry)
                        onUi {
                            stagedDeletions.remove(item.targetPath)
                            stagedReplacements[item.targetPath]?.delete()
                            stagedReplacements[item.targetPath] = outcome.file
                        }
                        if (outcome.converted) converted.add(item.targetPath)
                    } else {
                        onUi {
                            stagedAdditions[item.targetPath]?.delete()
                            stagedAdditions[item.targetPath] = item.file
                        }
                    }
                } catch (e: Throwable) {
                    item.file.delete()
                    failed.add(AppHelpers.describeError(item.originalName, e))
                }
            }
            onUi {
                plan.folders.forEach { if (it !in stagedNewFolders) stagedNewFolders.add(it) }
                progress = null
                versionTick++
                toast("Folder diimpor: ${plan.items.size} file.", "Folder imported: ${plan.items.size} files.")
                if (converted.isNotEmpty() || failed.isNotEmpty() || plan.skipped.isNotEmpty()) {
                    activeDialog = AppDialog.ImportResultDialog(
                        ImportResult(converted = converted, skipped = plan.skipped, failed = failed),
                        tr(isEnglish, "Import folder selesai.", "Folder import complete.")
                    )
                }
                maybeAutoSave()
            }
        }
    }

    // ---------- NESTED ARCHIVE NAVIGATION ----------

    fun openNestedArchive(entry: Rpf7Entry) {
        if (blockedByAutoRebuild()) return
        val parentArchive = archive ?: return
        progress = ProgressState(tr(isEnglish, "Membuka arsip dalam…", "Opening nested archive…"), entry.name)
        worker.execute {
            val temp = File(cacheDir, "nested_${System.nanoTime()}_${AppHelpers.cleanFileName(entry.name)}")
            try {
                val staged = stagedReplacements[entry.displayPath]
                if (staged != null && staged.isFile) {
                    staged.copyTo(temp, overwrite = true)
                } else {
                    FileOutputStream(temp).use { out ->
                        val src = currentArchiveFile?.let {
                            ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
                        } ?: selectedUri?.let { contentResolver.openFileDescriptor(it, "r") }
                            ?: throw IllegalStateException("Sumber arsip tidak tersedia.")
                        src.use { pfd -> Rpf7Archive.extractBinary(pfd, entry, out) }
                    }
                }
                val parsed = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    Rpf7Archive.parse(pfd, temp.length())
                }
                onUi {
                    progress = null
                    val level = ArchiveLevel(
                        name = archiveDisplayName,
                        archive = parentArchive,
                        sourceFile = currentArchiveFile,
                        parentEntry = entry,
                        stagedReplacements = LinkedHashMap(stagedReplacements),
                        stagedAdditions = LinkedHashMap(stagedAdditions),
                        stagedDeletions = LinkedHashSet(stagedDeletions),
                        stagedNewFolders = LinkedHashSet(stagedNewFolders),
                        stagedRenames = LinkedHashMap(stagedRenames),
                        currentFolderPath = currentFolderPath,
                        hasBeenSaved = false
                    )
                    archiveStack.add(level)
                    editor3dSearchQuery = ""
                    clearCurrentStaging(false)
                    clearRpfSelection()
                    clearYtdRowPreviews()
                    currentArchiveFile = temp
                    archiveDisplayName = entry.name
                    archive = parsed
                    currentFolderPath = ""
                    searchQuery = ""
                    clothingFilter = ClothingFilter.ALL
                    visibleEntryLimit = 200
                    versionTick++
                    refreshEditor3dList()
                }
            } catch (e: Throwable) {
                temp.delete()
                onUi {
                    progress = null
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal membuka RPF", "Failed to open RPF"), e))
                }
            }
        }
    }

    fun navigateToParent() {
        if (blockedByAutoRebuild()) return
        if (archiveStack.isEmpty()) return
        if (hasStagedChanges()) {
            saveChangesToParent(thenPop = true)
        } else {
            popArchiveLevel(null)
        }
    }

    private fun popArchiveLevel(rebuiltNested: File?) {
        if (archiveStack.isEmpty()) return
        val parent = archiveStack.removeAt(archiveStack.lastIndex)
        editor3dSearchQuery = ""
        val oldNestedFile = currentArchiveFile
        clearCurrentStaging(true)
        clearRpfSelection()
        clearYtdRowPreviews()
        stagedReplacements.putAll(parent.stagedReplacements)
        stagedAdditions.putAll(parent.stagedAdditions)
        stagedDeletions.addAll(parent.stagedDeletions)
        stagedNewFolders.addAll(parent.stagedNewFolders)
        stagedRenames.putAll(parent.stagedRenames)
        if (rebuiltNested != null && parent.parentEntry != null) {
            stagedDeletions.remove(parent.parentEntry.displayPath)
            stagedReplacements[parent.parentEntry.displayPath]?.delete()
            stagedReplacements[parent.parentEntry.displayPath] = rebuiltNested
        }
        oldNestedFile?.delete()
        currentArchiveFile = parent.sourceFile
        archiveDisplayName = parent.name
        archive = parent.archive
        currentFolderPath = parent.currentFolderPath
        searchQuery = ""
        clothingFilter = ClothingFilter.ALL
        visibleEntryLimit = 200
        versionTick++
        refreshEditor3dList()
        if (rebuiltNested != null) maybeAutoSave()
    }

    // ---------- SAVE & AUTO-REBUILD ----------

    fun requestSave() {
        if (blockedByAutoRebuild()) return
        if (!hasStagedChanges()) {
            toast("Tidak ada perubahan untuk disimpan.", "No changes to save.")
            return
        }
        activeDialog = AppDialog.ConfirmSave
    }

    fun saveChanges() {
        if (currentArchiveFile != null) saveChangesToParent(thenPop = false)
        else saveChangesInPlace()
    }

    private fun saveChangesToParent(thenPop: Boolean) {
        val nestedFile = currentArchiveFile ?: return
        val parsed = archive ?: return
        val parentEntry = archiveStack.lastOrNull()?.parentEntry ?: return
        val rep = LinkedHashMap(stagedReplacements)
        val add = LinkedHashMap(stagedAdditions)
        val del = LinkedHashSet(stagedDeletions)
        val nf = LinkedHashSet(stagedNewFolders)
        val ren = LinkedHashMap(stagedRenames)
        progress = ProgressState(tr(isEnglish, "Menyimpan arsip dalam…", "Saving nested archive…"), archiveDisplayName)
        worker.execute {
            val temp = File(cacheDir, "nested_rebuilt_${System.nanoTime()}.rpf")
            try {
                val res = ParcelFileDescriptor.open(nestedFile, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
                    ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                        Rpf7Writer.rebuild(src, parsed, dst, rep, add, del, nf, ren)
                    }
                }
                val reparsed = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use {
                    Rpf7Archive.parse(it, res.outputBytes)
                }
                onUi {
                    progress = null
                    if (thenPop) {
                        popArchiveLevel(temp)
                    } else {
                        clearCurrentStaging(true)
                        currentArchiveFile?.delete()
                        currentArchiveFile = temp
                        archive = reparsed
                        val parent = archiveStack.lastOrNull()
                        if (parent != null) {
                            parent.stagedReplacements[parentEntry.displayPath]?.delete()
                            val copy = File(cacheDir, "staged_${System.nanoTime()}_${AppHelpers.cleanFileName(parentEntry.name)}")
                            temp.copyTo(copy, overwrite = true)
                            parent.stagedReplacements[parentEntry.displayPath] = copy
                        }
                        versionTick++
                        toast("Disimpan ke arsip induk.", "Saved to parent archive.")
                        maybeAutoSave()
                    }
                }
            } catch (e: Throwable) {
                temp.delete()
                onUi {
                    progress = null
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal menyimpan arsip dalam", "Nested save failed"), e))
                }
            }
        }
    }

    private fun writeRebuildToOriginalVerified(uri: Uri, temp: File, expectedSize: Long): Rpf7Archive {
        // Pre-verify temp archive header and structure BEFORE overwriting the original file
        require(com.gusndem.gta5tools.SafeUriWriter.verifyRpf7FileHeader(temp, expectedSize)) {
            "File hasil rebuild tidak valid atau terpotong sebelum ditulis. File asli tidak disentuh."
        }
        ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            Rpf7Archive.parse(pfd, expectedSize)
        }

        // Write with explicit ftruncate(0) + pwrite + ftruncate(expectedSize) + fsync + exact size check
        com.gusndem.gta5tools.SafeUriWriter.writeFileInPlaceVerified(
            resolver = contentResolver,
            targetUri = uri,
            sourceFile = temp,
            expectedSize = expectedSize
        )

        // Strictly re-parse and verify exact file size (never silently accept mismatched/2x size)
        var lastSeenSize = -1L
        var parseError: Throwable? = null
        repeat(4) { attempt ->
            try {
                val parsed = contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    lastSeenSize = try { Os.fstat(pfd.fileDescriptor).st_size } catch (_: Throwable) { pfd.statSize }
                    if (lastSeenSize > 0L && lastSeenSize != expectedSize) {
                        throw IllegalStateException("Ukuran tidak cocok ($lastSeenSize vs $expectedSize byte)")
                    }
                    Rpf7Archive.parse(pfd, expectedSize)
                }
                if (parsed != null && lastSeenSize == expectedSize) return parsed
            } catch (e: Throwable) {
                parseError = e
            }
            if (attempt < 3) Thread.sleep(200)
        }
        throw IllegalStateException(
            "Verifikasi gagal ($lastSeenSize vs $expectedSize byte): ${parseError?.message}. Hasil utuh tersimpan di cache: ${temp.name}"
        )
    }

    private fun saveChangesInPlace() {
        val sourceUri = selectedUri ?: return toast("Sumber arsip tidak tersedia.", "Archive source unavailable.")
        val parsed = archive ?: return toast("Buka arsip terlebih dahulu.", "Open an archive first.")
        val rep = LinkedHashMap(stagedReplacements)
        val add = LinkedHashMap(stagedAdditions)
        val del = LinkedHashSet(stagedDeletions)
        val nf = LinkedHashSet(stagedNewFolders)
        val ren = LinkedHashMap(stagedRenames)
        val stagedFiles = (rep.values + add.values).distinct()
        val activeSnapshot = activeCacheFiles()
        progress = ProgressState(tr(isEnglish, "Menyimpan perubahan…", "Saving changes…"), archiveDisplayName)
        worker.execute {
            val temp = File(cacheDir, "rpf_inplace_${System.nanoTime()}.tmp")
            var writeStarted = false
            var succeeded = false
            try {
                val res = (contentResolver.openFileDescriptor(sourceUri, "r")
                    ?: throw IllegalStateException("Arsip tidak dapat dibaca.")).use { src ->
                    ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                        Rpf7Writer.rebuild(src, parsed, dst, rep, add, del, nf, ren)
                    }
                }
                writeStarted = true
                val reparsed = writeRebuildToOriginalVerified(sourceUri, temp, res.outputBytes)
                writeStarted = false
                succeeded = true
                stagedFiles.forEach { it.delete() }
                cleanupStaleCache(activeSnapshot - stagedFiles.map { it.absolutePath }.toSet(), keepNewestRecovery = false)
                onUi {
                    progress = null
                    clearCurrentStaging(false)
                    archive = reparsed
                    versionTick++
                    statusMessage = "${res.entryCount} entry • ${AppHelpers.formatSize(res.outputBytes)}"
                    toast("Tersimpan.", "Saved.")
                }
            } catch (e: Throwable) {
                onUi {
                    progress = null
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Simpan gagal", "Save failed"), e))
                }
            } finally {
                if (!succeeded && !writeStarted) temp.delete()
                else if (succeeded) temp.delete()
                refreshCacheSize()
            }
        }
    }

    fun maybeAutoSave() {
        if (!autoRebuildEnabled || !anyStagedChangesInChain()) return
        val topUri = selectedUri ?: return
        if (autoRebuildRunning) {
            autoRebuildQueued = true
            return
        }
        val key = topUri.toString()
        if (key !in autoRebuildConsentedUris) {
            if (!hasShownAutoConsentThisArchive) {
                hasShownAutoConsentThisArchive = true
                activeDialog = AppDialog.ConfirmAutoRebuild
            }
            return
        }
        startAutoRebuild()
    }

    fun confirmAutoRebuildConsent(accepted: Boolean) {
        val topUri = selectedUri ?: return
        if (accepted) {
            autoRebuildConsentedUris.add(topUri.toString())
            startAutoRebuild()
        } else {
            autoRebuildEnabled = false
            prefs.edit().putBoolean("auto_rebuild", false).apply()
        }
    }

    private fun startAutoRebuild() {
        val topUri = selectedUri ?: return
        if (autoRebuildRunning || !anyStagedChangesInChain()) return
        autoRebuildRunning = true
        autoRebuildQueued = false
        data class Snap(
            val archive: Rpf7Archive,
            val sourceFile: File?,
            val parentEntry: Rpf7Entry?,
            val rep: LinkedHashMap<String, File>,
            val add: LinkedHashMap<String, File>,
            val del: LinkedHashSet<String>,
            val nf: LinkedHashSet<String>,
            val ren: LinkedHashMap<String, String>
        )
        val snaps = mutableListOf<Snap>()
        for (lvl in archiveStack) {
            snaps.add(
                Snap(
                    lvl.archive, lvl.sourceFile, lvl.parentEntry,
                    LinkedHashMap(lvl.stagedReplacements), LinkedHashMap(lvl.stagedAdditions),
                    LinkedHashSet(lvl.stagedDeletions), LinkedHashSet(lvl.stagedNewFolders),
                    LinkedHashMap(lvl.stagedRenames)
                )
            )
        }
        val curArch = archive ?: run { autoRebuildRunning = false; return }
        snaps.add(
            Snap(
                curArch, currentArchiveFile, null,
                LinkedHashMap(stagedReplacements), LinkedHashMap(stagedAdditions),
                LinkedHashSet(stagedDeletions), LinkedHashSet(stagedNewFolders),
                LinkedHashMap(stagedRenames)
            )
        )
        progress = ProgressState(tr(isEnglish, "Simpan otomatis…", "Auto-saving…"), archiveDisplayName)
        worker.execute {
            val temps = mutableListOf<File>()
            try {
                var childRebuilt: File? = null
                val rebuiltArchives = arrayOfNulls<Rpf7Archive>(snaps.size)
                val rebuiltFiles = arrayOfNulls<File>(snaps.size)
                for (i in snaps.indices.reversed()) {
                    val s = snaps[i]
                    val rep = LinkedHashMap(s.rep)
                    val del = LinkedHashSet(s.del)
                    if (childRebuilt != null && s.parentEntry != null) {
                        del.remove(s.parentEntry.displayPath)
                        rep[s.parentEntry.displayPath] = childRebuilt
                    }
                    val outFile = File(cacheDir, if (i == 0) "auto_rebuilt_final_${System.nanoTime()}.tmp" else "auto_rebuild_level_${i}_${System.nanoTime()}.rpf")
                    temps.add(outFile)
                    val srcPfd = s.sourceFile?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
                        ?: contentResolver.openFileDescriptor(topUri, "r")
                        ?: throw IllegalStateException("Arsip sumber tidak dapat dibuka.")
                    val res = srcPfd.use { src ->
                        ParcelFileDescriptor.open(outFile, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                            Rpf7Writer.rebuild(src, s.archive, dst, rep, s.add, del, s.nf, s.ren)
                        }
                    }
                    val reparsed = ParcelFileDescriptor.open(outFile, ParcelFileDescriptor.MODE_READ_ONLY).use {
                        Rpf7Archive.parse(it, res.outputBytes)
                    }
                    rebuiltArchives[i] = reparsed
                    rebuiltFiles[i] = outFile
                    childRebuilt = outFile
                }
                val finalFile = rebuiltFiles[0]!!
                val verifiedTop = writeRebuildToOriginalVerified(topUri, finalFile, finalFile.length())
                rebuiltArchives[0] = verifiedTop
                onUi {
                    progress = null
                    autoRebuildRunning = false
                    snaps.forEach { s ->
                        s.rep.values.forEach { it.delete() }
                        s.add.values.forEach { it.delete() }
                    }
                    for (i in archiveStack.indices) {
                        val lvl = archiveStack[i]
                        if (i > 0) lvl.sourceFile?.delete()
                        val newFile = if (i == 0) null else rebuiltFiles[i]
                        archiveStack[i] = lvl.copy(
                            archive = rebuiltArchives[i]!!,
                            sourceFile = newFile,
                            stagedReplacements = LinkedHashMap(),
                            stagedAdditions = LinkedHashMap(),
                            stagedDeletions = LinkedHashSet(),
                            stagedNewFolders = LinkedHashSet(),
                            stagedRenames = LinkedHashMap()
                        )
                    }
                    val lastIdx = snaps.lastIndex
                    if (lastIdx > 0) {
                        currentArchiveFile?.delete()
                        currentArchiveFile = rebuiltFiles[lastIdx]
                    }
                    finalFile.delete()
                    clearCurrentStaging(false)
                    archive = rebuiltArchives[lastIdx]
                    versionTick++
                    toast("Tersimpan otomatis.", "Auto-saved.")
                    if (autoRebuildQueued) maybeAutoSave()
                }
            } catch (e: Throwable) {
                temps.dropLast(1).forEach { it.delete() }
                onUi {
                    progress = null
                    autoRebuildRunning = false
                    modelYtdReturn = modelYtdReturn?.copy(rebuildFailed = true)
                    toastRaw(AppHelpers.describeError(tr(isEnglish, "Simpan otomatis gagal", "Auto-save failed"), e))
                }
            } finally {
                refreshCacheSize()
            }
        }
    }
}
