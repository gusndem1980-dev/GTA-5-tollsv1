package com.gusndem.gta5tools.radio.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gusndem.gta5tools.radio.core.AppLang
import com.gusndem.gta5tools.radio.core.AppStrings
import com.gusndem.gta5tools.radio.core.AudioDecoder
import com.gusndem.gta5tools.radio.core.AudioPreviewPlayer
import com.gusndem.gta5tools.radio.core.AwcEngine
import com.gusndem.gta5tools.radio.core.BackupHelper
import com.gusndem.gta5tools.radio.core.BuildProgress
import com.gusndem.gta5tools.radio.core.InspectedRpf
import com.gusndem.gta5tools.radio.core.MediaCodecOpusEncoder
import com.gusndem.gta5tools.radio.core.NgCipher
import com.gusndem.gta5tools.radio.core.RadioPipeline
import com.gusndem.gta5tools.radio.core.RpfEngine
import com.gusndem.gta5tools.radio.core.SongInput
import com.gusndem.gta5tools.radio.core.StationData
import com.gusndem.gta5tools.radio.core.ValidatedStation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

enum class MainTab { STUDIO, TOOLS, STATIONS, SETTINGS }

data class FuzzyRadioUiState(
    val activeTab: MainTab = MainTab.STUDIO,
    val lang: AppLang = AppLang.ID,
    val darkTheme: Boolean = true,
    val bitrate: Int = AwcEngine.DEFAULT_BITRATE,
    val opusAvailable: Boolean = false,
    val opusEncoderName: String? = null,
    val ngAssets: Map<String, Boolean> = emptyMap(),
    val ngReady: Boolean = false,

    // Studio state
    val stationUri: Uri? = null,
    val stationName: String? = null,
    val stationSize: Long = 0L,
    val isValidating: Boolean = false,
    val validatedStation: ValidatedStation? = null,
    val songs: List<SongInput> = emptyList(),
    val isProcessing: Boolean = false,
    val progress: BuildProgress = BuildProgress(0f, ""),
    val outputReady: Boolean = false,
    val outputSize: Long = 0L,
    val outputSaved: Boolean = false,
    val directSaveSucceeded: Boolean = false,
    val autoBackup: Boolean = true,
    val lastBackupLocation: String? = null,
    val studioError: String? = null,
    val studioNotice: String? = null,

    // Tools state (MP3 -> AWC & RPF Inspector)
    val converterAudio: SongInput? = null,
    val converterTemplateName: String? = null,
    val converterTemplateSize: Long = 0L,
    val isConverting: Boolean = false,
    val convertProgress: BuildProgress = BuildProgress(0f, ""),
    val convertedReady: Boolean = false,
    val convertedSize: Long = 0L,
    val convertedSuggestedName: String = "custom_track.awc",
    val isInspecting: Boolean = false,
    val inspectedRpf: InspectedRpf? = null,
    val toolsError: String? = null,
    val toolsNotice: String? = null,

    // Stations directory state
    val stationQuery: String = "",
    val stationFilter: String = "ALL",
    val selectedStation: StationData.StationSummary? = null,

    // Settings feedback
    val settingsMessage: String? = null,
    val settingsError: String? = null
) {
    val maxSongs: Int
        get() = validatedStation?.slots ?: 42

    val keepScreenOn: Boolean
        get() = isProcessing || isConverting
}

class FuzzyRadioViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("fuzzy_radio_prefs", Context.MODE_PRIVATE)
    private val workDir = File(application.cacheDir, "fuzzy_work").apply { mkdirs() }
    private val tempBuildDir = File(workDir, "build_tmp")
    private val ngDir = File(application.filesDir, "ng").apply { mkdirs() }

    private val stationWorkFile = File(workDir, "station.rpf")
    private val outputRpfFile = File(workDir, "output.rpf")
    private val inspectRpfFile = File(workDir, "inspect.rpf")
    private val convertedAwcFile = File(workDir, "converted.awc")
    private var converterTemplateBytes: ByteArray? = null

    val previewPlayer = AudioPreviewPlayer(application)

    private val _uiState = MutableStateFlow(FuzzyRadioUiState())
    val uiState: StateFlow<FuzzyRadioUiState> = _uiState.asStateFlow()

    private var activeBuildJob: Job? = null
    private var activeConvertJob: Job? = null
    @Volatile
    @Volatile private var cancelBuildFlag = false
    @Volatile
    @Volatile private var cancelConvertFlag = false

    init {
        val lang = if (com.gusndem.gta5tools.AppPrefs.isEnglish(application)) AppLang.EN else AppLang.ID
        AppStrings.currentLang = lang

        val dark = com.gusndem.gta5tools.AppPrefs.isDarkTheme(application)
        val bitrate = prefs.getInt("opus_bitrate", AwcEngine.DEFAULT_BITRATE)
        val autoBackup = prefs.getBoolean("auto_backup", true)
        val opusName = MediaCodecOpusEncoder.findEncoderName()
        val opusOk = MediaCodecOpusEncoder.isAvailable()
        val ngLoaded = NgCipher.tryLoadFromDir(ngDir)
        val ngStatus = NgCipher.assetStatus(ngDir)

        _uiState.update {
            it.copy(
                lang = lang,
                darkTheme = dark,
                bitrate = bitrate,
                autoBackup = autoBackup,
                opusAvailable = opusOk,
                opusEncoderName = opusName,
                ngAssets = ngStatus,
                ngReady = ngLoaded
            )
        }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setLanguage(lang: AppLang) {
        AppStrings.currentLang = lang
        com.gusndem.gta5tools.AppPrefs.setEnglish(getApplication(), lang == AppLang.EN)
        prefs.edit().putString("ui_lang", lang.code).apply()
        _uiState.update { it.copy(lang = lang) }
    }

    fun setDarkTheme(dark: Boolean) {
        com.gusndem.gta5tools.AppPrefs.setDarkTheme(getApplication(), dark)
        prefs.edit().putBoolean("dark_theme", dark).apply()
        _uiState.update { it.copy(darkTheme = dark) }
    }

    fun setBitrate(bitrate: Int) {
        prefs.edit().putInt("opus_bitrate", bitrate).apply()
        _uiState.update { it.copy(bitrate = bitrate) }
    }

    fun setAutoBackup(enabled: Boolean) {
        prefs.edit().putBoolean("auto_backup", enabled).apply()
        _uiState.update { it.copy(autoBackup = enabled) }
    }

    fun clearStudioMessages() {
        _uiState.update { it.copy(studioError = null, studioNotice = null) }
    }

    fun clearToolsMessages() {
        _uiState.update { it.copy(toolsError = null, toolsNotice = null) }
    }

    fun clearSettingsMessages() {
        _uiState.update { it.copy(settingsMessage = null, settingsError = null) }
    }

    fun updateStationQuery(q: String) {
        _uiState.update { it.copy(stationQuery = q) }
    }

    fun updateStationFilter(filter: String) {
        _uiState.update { it.copy(stationFilter = filter) }
    }

    fun openStationDetail(station: StationData.StationSummary?) {
        _uiState.update { it.copy(selectedStation = station) }
    }

    fun onStationPicked(uri: Uri) {
        val ctx = getApplication<Application>()
        try {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Throwable) {
            // Non-persistable provider; write attempt still runs during active session
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isValidating = true,
                    validatedStation = null,
                    outputReady = false,
                    outputSaved = false,
                    directSaveSucceeded = false,
                    lastBackupLocation = null,
                    studioError = null,
                    studioNotice = null
                )
            }
            try {
                val info = withContext(Dispatchers.IO) {
                    val meta = FormatUtils.queryUriInfo(ctx, uri, "station.rpf")
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(stationWorkFile).use { output ->
                            input.copyTo(output, bufferSize = 256 * 1024)
                        }
                    } ?: throw Exception(AppStrings.errStationUnreadable())
                    meta.copy(sizeBytes = stationWorkFile.length())
                }
                val validated = withContext(Dispatchers.Default) {
                    RadioPipeline.validateStation(
                        stationFile = stationWorkFile,
                        stationName = info.name,
                        isCancelled = { false },
                        onProgress = { p ->
                            _uiState.update { it.copy(progress = p) }
                        }
                    )
                }
                _uiState.update { cur ->
                    val trimmed: List<SongInput>
                    val notice: String?
                    if (cur.songs.size > validated.slots) {
                        val extra = cur.songs.size - validated.slots
                        trimmed = cur.songs.take(validated.slots)
                        notice = if (validated.kind == StationData.StationKind.DISCRETE) {
                            AppStrings.errTrimSlots(validated.slots, extra)
                        } else {
                            AppStrings.errTrimMix(extra)
                        }
                    } else {
                        trimmed = cur.songs
                        notice = null
                    }
                    val syncedSongs = assignFreeSlots(trimmed, validated.slotNames)
                    cur.copy(
                        stationUri = uri,
                        stationName = info.name,
                        stationSize = info.sizeBytes,
                        validatedStation = validated,
                        songs = syncedSongs,
                        isValidating = false,
                        studioError = notice
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        stationUri = null,
                        stationName = null,
                        stationSize = 0L,
                        validatedStation = null,
                        isValidating = false,
                        studioError = e.message ?: AppStrings.refUnknown()
                    )
                }
            }
        }
    }

    private fun assignFreeSlots(songs: List<SongInput>, slotNames: List<String>): List<SongInput> {
        if (slotNames.isEmpty()) return songs.map { it.copy(targetSlotName = null) }
        val validSet = slotNames.toSet()
        val used = HashSet<String>()
        val intermediate = songs.map { song ->
            val t = song.targetSlotName
            if (t != null && t in validSet && used.add(t)) {
                song
            } else {
                song.copy(targetSlotName = null)
            }
        }
        var cursor = 0
        return intermediate.map { song ->
            if (song.targetSlotName != null) {
                song
            } else {
                while (cursor < slotNames.size && slotNames[cursor] in used) cursor++
                val chosen = if (cursor < slotNames.size) {
                    slotNames[cursor].also {
                        used.add(it)
                        cursor++
                    }
                } else null
                song.copy(targetSlotName = chosen)
            }
        }
    }

    fun setSongTargetSlot(songId: String, newSlotName: String) {
        _uiState.update { cur ->
            val idx = cur.songs.indexOfFirst { it.id == songId }
            if (idx < 0) return@update cur
            val list = cur.songs.toMutableList()
            val current = list[idx]
            val oldSlot = current.targetSlotName
            if (oldSlot == newSlotName) return@update cur
            // If another song already targets newSlotName, swap their slots cleanly
            val conflictIdx = list.indexOfFirst { it.id != songId && it.targetSlotName == newSlotName }
            list[idx] = current.copy(targetSlotName = newSlotName)
            if (conflictIdx >= 0) {
                list[conflictIdx] = list[conflictIdx].copy(targetSlotName = oldSlot)
            }
            cur.copy(songs = list, outputReady = false, outputSaved = false)
        }
    }

    fun onSongsPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val currentMax = _uiState.value.maxSongs
            val existingCount = _uiState.value.songs.size
            val room = (currentMax - existingCount).coerceAtLeast(0)
            val toAddUris = uris.take(room)
            val skipped = uris.size - toAddUris.size

            val added = withContext(Dispatchers.IO) {
                toAddUris.map { uri ->
                    val info = FormatUtils.queryUriInfo(ctx, uri, "track.mp3")
                    val meta = AudioDecoder.readMetadata(ctx, uri)
                    SongInput(
                        id = UUID.randomUUID().toString(),
                        uri = uri,
                        name = info.name,
                        sizeBytes = info.sizeBytes,
                        durationMs = meta.durationMs
                    )
                }
            }

            _uiState.update { cur ->
                val slotNames = cur.validatedStation?.slotNames.orEmpty()
                val synced = assignFreeSlots(cur.songs + added, slotNames)
                cur.copy(
                    songs = synced,
                    outputReady = false,
                    outputSaved = false,
                    studioError = if (skipped > 0) AppStrings.errTooManySongs(currentMax, skipped) else null
                )
            }
        }
    }

    fun moveSongUp(index: Int) {
        if (index <= 0) return
        _uiState.update { cur ->
            val list = cur.songs.toMutableList()
            val item = list.removeAt(index)
            list.add(index - 1, item)
            cur.copy(songs = list, outputReady = false)
        }
    }

    fun moveSongDown(index: Int) {
        _uiState.update { cur ->
            if (index >= cur.songs.lastIndex) return@update cur
            val list = cur.songs.toMutableList()
            val item = list.removeAt(index)
            list.add(index + 1, item)
            cur.copy(songs = list, outputReady = false)
        }
    }

    fun removeSong(index: Int) {
        _uiState.update { cur ->
            if (index !in cur.songs.indices) return@update cur
            val removed = cur.songs[index]
            if (previewPlayer.playingUri.value == removed.uri.toString()) {
                previewPlayer.stop()
            }
            val list = cur.songs.toMutableList().apply { removeAt(index) }
            cur.copy(songs = list, outputReady = false)
        }
    }

    fun startBuild() {
        val state = _uiState.value
        if (state.isProcessing || state.validatedStation == null || state.songs.isEmpty()) return
        if (!state.opusAvailable) {
            _uiState.update { it.copy(studioError = AppStrings.errNoOpusEncoder()) }
            return
        }
        previewPlayer.stop()
        cancelBuildFlag = false
        tempBuildDir.deleteRecursively()
        tempBuildDir.mkdirs()

        _uiState.update {
            it.copy(
                isProcessing = true,
                outputReady = false,
                outputSaved = false,
                lastBackupLocation = null,
                studioError = null,
                studioNotice = null,
                progress = BuildProgress(0f, AppStrings.progressStart())
            )
        }

        val ctx = getApplication<Application>()
        activeBuildJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.Default) {
                    RadioPipeline.buildRadio(
                        context = ctx,
                        stationFile = stationWorkFile,
                        stationName = state.stationName,
                        songs = state.songs,
                        opusFactory = MediaCodecOpusEncoder.factory,
                        bitrate = state.bitrate,
                        outFile = outputRpfFile,
                        tempDir = tempBuildDir,
                        isCancelled = { cancelBuildFlag },
                        onProgress = { p ->
                            _uiState.update { it.copy(progress = p) }
                        }
                    )
                }
                if (cancelBuildFlag) throw RadioPipeline.CancelledException()
                var backupLocation: String? = null
                var backupNotice: String? = null
                if (state.autoBackup) {
                    try {
                        val backup = withContext(Dispatchers.IO) {
                            BackupHelper.backupStationFile(ctx, stationWorkFile, state.stationName)
                        }
                        backupLocation = backup.locationLabel
                        backupNotice = AppStrings.autoBackupSaved(backup.locationLabel)
                    } catch (e: Exception) {
                        backupNotice = AppStrings.autoBackupFailed(e.message ?: "unknown")
                    }
                }
                if (cancelBuildFlag) throw RadioPipeline.CancelledException()
                val size = outputRpfFile.length()
                require(com.gusndem.gta5tools.SafeUriWriter.verifyRpf7FileHeader(outputRpfFile, size)) { "Invalid rebuilt RPF7" }
                // Validate RPF7 magic/size BEFORE overwriting the original station file
                var directOk = false
                var directErr: String? = null
                val targetUri = state.stationUri
                if (state.autoBackup && backupLocation == null) {
                    directErr = "Automatic backup failed; original was not overwritten"
                } else if (targetUri != null) {
                    try {
                        withContext(Dispatchers.IO) {
                            if (cancelBuildFlag) throw RadioPipeline.CancelledException()
                            com.gusndem.gta5tools.SafeUriWriter.writeFileInPlaceVerified(
                                resolver = ctx.contentResolver,
                                targetUri = targetUri,
                                sourceFile = outputRpfFile,
                                expectedSize = size
                            )
                            // Refresh local working copy so state stays consistent with updated file
                            FileInputStream(outputRpfFile).use { input ->
                                FileOutputStream(stationWorkFile).use { output ->
                                    input.copyTo(output, bufferSize = 256 * 1024)
                                }
                            }
                        }
                        directOk = true
                    } catch (e: RadioPipeline.CancelledException) {
                        throw e
                    } catch (e: Exception) {
                        directErr = e.message ?: "write rejected"
                    }
                } else if (targetUri == null) {
                    directErr = "URI asli tidak tersedia"
                } else {
                    directErr = "Header RPF7 tidak valid"
                }

                val finalNotice = if (directOk) {
                    val savedMsg = AppStrings.directSavedOk(state.stationName ?: "station.rpf")
                    if (backupNotice != null) "$savedMsg\n$backupNotice" else savedMsg
                } else {
                    backupNotice
                }
                val finalErr = if (!directOk) {
                    AppStrings.directSaveFallbackNotice(directErr ?: "unknown")
                } else {
                    null
                }
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        outputReady = true,
                        outputSaved = directOk,
                        directSaveSucceeded = directOk,
                        outputSize = size,
                        stationSize = if (directOk) size else it.stationSize,
                        lastBackupLocation = backupLocation,
                        studioNotice = finalNotice,
                        studioError = finalErr,
                        progress = BuildProgress(1f, AppStrings.progressDone())
                    )
                }
            } catch (_: RadioPipeline.CancelledException) {
                outputRpfFile.delete()
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progress = BuildProgress(0f, AppStrings.processCancelled())
                    )
                }
            } catch (_: OutOfMemoryError) {
                System.gc()
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        studioError = AppStrings.errOutOfMemory()
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: ""
                val friendly = if (msg.contains("ENOSPC", true) || msg.contains("space", true)) {
                    AppStrings.errStorageFull()
                } else {
                    msg.ifBlank { AppStrings.refUnknown() }
                }
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        studioError = friendly
                    )
                }
            } finally {
                tempBuildDir.deleteRecursively()
            }
        }
    }

    fun cancelBuild() {
        cancelBuildFlag = true
    }

    fun saveOutputRpf(destUri: Uri) {
        val state = _uiState.value
        if (state.isProcessing || !state.outputReady) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    require(com.gusndem.gta5tools.SafeUriWriter.verifyRpf7FileHeader(outputRpfFile, state.outputSize)) { "Invalid rebuilt RPF7" }
                    com.gusndem.gta5tools.SafeUriWriter.writeFileInPlaceVerified(
                        resolver = ctx.contentResolver,
                        targetUri = destUri,
                        sourceFile = outputRpfFile,
                        expectedSize = state.outputSize
                    )
                }
                _uiState.update {
                    it.copy(
                        outputSaved = true,
                        studioNotice = AppStrings.savedOk(),
                        studioError = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(studioError = e.message ?: AppStrings.errSaveFailed())
                }
            }
        }
    }

    // ---- Tools tab: MP3 -> AWC Converter ----

    fun onConverterAudioPicked(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val song = withContext(Dispatchers.IO) {
                val info = FormatUtils.queryUriInfo(ctx, uri, "track.mp3")
                val meta = AudioDecoder.readMetadata(ctx, uri)
                SongInput(
                    id = UUID.randomUUID().toString(),
                    uri = uri,
                    name = info.name,
                    sizeBytes = info.sizeBytes,
                    durationMs = meta.durationMs
                )
            }
            val suggested = song.name.substringBeforeLast('.').ifBlank { "custom_track" }
                .replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".awc"
            _uiState.update {
                it.copy(
                    converterAudio = song,
                    convertedReady = false,
                    convertedSuggestedName = suggested,
                    toolsError = null,
                    toolsNotice = null
                )
            }
        }
    }

    fun onConverterTemplatePicked(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val pair = withContext(Dispatchers.IO) {
                    val info = FormatUtils.queryUriInfo(ctx, uri, "template.awc")
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw Exception("Failed to read template")
                    // Validate AWC header
                    AwcEngine.slotIdentity(bytes, bytes)
                    info to bytes
                }
                converterTemplateBytes = pair.second
                _uiState.update {
                    it.copy(
                        converterTemplateName = pair.first.name,
                        converterTemplateSize = pair.second.size.toLong(),
                        convertedReady = false,
                        toolsError = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(toolsError = e.message ?: "Invalid AWC template")
                }
            }
        }
    }

    fun clearConverterTemplate() {
        converterTemplateBytes = null
        _uiState.update {
            it.copy(converterTemplateName = null, converterTemplateSize = 0L, convertedReady = false)
        }
    }

    fun startConvertToAwc() {
        val state = _uiState.value
        val audio = state.converterAudio ?: return
        if (state.isConverting) return
        if (!state.opusAvailable) {
            _uiState.update { it.copy(toolsError = AppStrings.errNoOpusEncoder()) }
            return
        }
        cancelConvertFlag = false
        _uiState.update {
            it.copy(
                isConverting = true,
                convertedReady = false,
                convertProgress = BuildProgress(0f, AppStrings.convertingLabel()),
                toolsError = null,
                toolsNotice = null
            )
        }
        val ctx = getApplication<Application>()
        activeConvertJob = viewModelScope.launch {
            try {
                val size = withContext(Dispatchers.Default) {
                    RadioPipeline.convertSingleToAwc(
                        context = ctx,
                        audioUri = audio.uri,
                        audioName = audio.name,
                        templateAwcBytes = converterTemplateBytes,
                        opusFactory = MediaCodecOpusEncoder.factory,
                        bitrate = state.bitrate,
                        outFile = convertedAwcFile,
                        isCancelled = { cancelConvertFlag },
                        onProgress = { p -> _uiState.update { it.copy(convertProgress = p) } }
                    )
                }
                _uiState.update {
                    it.copy(
                        isConverting = false,
                        convertedReady = true,
                        convertedSize = size,
                        toolsNotice = AppStrings.convertSuccess()
                    )
                }
            } catch (_: RadioPipeline.CancelledException) {
                _uiState.update {
                    it.copy(isConverting = false, convertProgress = BuildProgress(0f, AppStrings.processCancelled()))
                }
            } catch (_: OutOfMemoryError) {
                System.gc()
                _uiState.update {
                    it.copy(isConverting = false, toolsError = AppStrings.errOutOfMemory())
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isConverting = false, toolsError = e.message ?: AppStrings.refUnknown())
                }
            }
        }
    }

    fun cancelConvert() {
        cancelConvertFlag = true
    }

    fun saveConvertedAwc(destUri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                        FileInputStream(convertedAwcFile).use { input ->
                            input.copyTo(out, bufferSize = 256 * 1024)
                        }
                        out.flush()
                    } ?: throw Exception(AppStrings.errSaveFailed())
                }
                _uiState.update { it.copy(toolsNotice = AppStrings.savedOk(), toolsError = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(toolsError = e.message ?: AppStrings.errSaveFailed()) }
            }
        }
    }

    // ---- Tools tab: RPF Inspector ----

    fun onInspectRpfPicked(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update { it.copy(isInspecting = true, toolsError = null, toolsNotice = null) }
            try {
                val inspected = withContext(Dispatchers.IO) {
                    val info = FormatUtils.queryUriInfo(ctx, uri, "archive.rpf")
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(inspectRpfFile).use { out ->
                            input.copyTo(out, bufferSize = 256 * 1024)
                        }
                    } ?: throw Exception(AppStrings.errStationUnreadable())
                    RadioPipeline.inspectRpf(inspectRpfFile, info.name)
                }
                _uiState.update { it.copy(isInspecting = false, inspectedRpf = inspected) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isInspecting = false, toolsError = e.message ?: AppStrings.refUnknown())
                }
            }
        }
    }

    fun extractInspectedEntry(entry: RpfEngine.RpfEntry, destUri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                        RadioPipeline.extractEntry(inspectRpfFile, entry, out)
                    } ?: throw Exception(AppStrings.errSaveFailed())
                }
                _uiState.update { it.copy(toolsNotice = "${AppStrings.savedOk()} (${entry.name})") }
            } catch (e: Exception) {
                _uiState.update { it.copy(toolsError = e.message ?: AppStrings.errSaveFailed()) }
            }
        }
    }

    // ---- Settings tab: NG Key Assets ----

    fun importNgAsset(expectedName: String, expectedSize: Int, uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw Exception("Failed to read file")
                    if (bytes.size != expectedSize) {
                        throw Exception("$expectedName must be $expectedSize bytes (got ${bytes.size})")
                    }
                    File(ngDir, expectedName).writeBytes(bytes)
                }
                val loaded = NgCipher.tryLoadFromDir(ngDir)
                _uiState.update {
                    it.copy(
                        ngAssets = NgCipher.assetStatus(ngDir),
                        ngReady = loaded,
                        settingsMessage = "$expectedName — ${AppStrings.loaded()}",
                        settingsError = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(settingsError = e.message ?: "Import failed", settingsMessage = null)
                }
            }
        }
    }

    fun clearNgAssets() {
        ngDir.listFiles()?.forEach { it.delete() }
        NgCipher.clear()
        _uiState.update {
            it.copy(
                ngAssets = NgCipher.assetStatus(ngDir),
                ngReady = false,
                settingsMessage = null,
                settingsError = null
            )
        }
    }

    override fun onCleared() {
        cancelBuildFlag = true
        cancelConvertFlag = true
        super.onCleared()
        previewPlayer.stop()
        activeBuildJob?.cancel()
        activeConvertJob?.cancel()
    }
}
