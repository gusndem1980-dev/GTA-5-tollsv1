package com.gusndem.gta5tools.radio.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class SongInput(
    val id: String,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val targetSlotName: String? = null
)

data class ValidatedStation(
    val file: String,
    val friendly: String,
    val kind: StationData.StationKind,
    val slots: Int,
    val segments: Int = 0,
    val parts: Int = 1,
    val slotNames: List<String> = emptyList()
)

data class BuildProgress(
    val frac: Float,
    val label: String
)

data class InspectedAwcEntry(
    val entry: RpfEngine.RpfEntry,
    val codec: Int?,
    val sampleRate: Int?,
    val channels: Int?,
    val samples: Long?,
    val markerCount: Int?,
    val isCompressed: Boolean
)

data class InspectedRpf(
    val fileName: String,
    val fileSize: Long,
    val isOpen: Boolean,
    val isNg: Boolean,
    val totalEntries: Int,
    val entries: List<InspectedAwcEntry>
)

/**
 * Orchestrates GTA V radio station validation, full RPF7/AWC rebuilding
 * (discrete rotation, DJ mix streaming, and NG-encrypted WorldWide FM),
 * standalone MP3 -> AWC conversion, and RPF inspection/extraction.
 */
object RadioPipeline {
    private const val CHUNK = 1024 * 1024
    private const val MIX_MAX_SONGS = 40
    private val ZEROS = ByteArray(CHUNK)

    class CancelledException : Exception(AppStrings.cancelled())

    private fun readRange(raf: RandomAccessFile, offset: Long, len: Int): ByteArray {
        if (len <= 0) return ByteArray(0)
        val fileLen = raf.length()
        if (offset >= fileLen) return ByteArray(0)
        val actual = min(len.toLong(), fileLen - offset).toInt()
        val buf = ByteArray(actual)
        raf.seek(offset)
        var readTotal = 0
        while (readTotal < actual) {
            val r = raf.read(buf, readTotal, actual - readTotal)
            if (r <= 0) break
            readTotal += r
        }
        return if (readTotal == actual) buf else buf.copyOf(readTotal)
    }

    private fun checkedTocLength(count: Int, namesLen: Int, fileLength: Long): Int {
        require(count in 1..500_000 && namesLen in 1..64 * 1024 * 1024) { "Invalid RPF TOC dimensions" }
        val length = 16L + count * 16L + namesLen
        require(length <= fileLength) { "Truncated RPF TOC" }
        return length.toInt()
    }

    private fun validateBinaryRanges(entries: List<RpfEngine.RpfEntry>, tocLength: Int, fileLength: Long) {
        for (entry in entries) {
            if (entry.kind != RpfEngine.EntryKind.BIN) continue
            val length = entry.storedLength
            require(entry.offset <= fileLength && length <= fileLength - entry.offset &&
                (length == 0L || entry.offset >= RpfEngine.align512(tocLength.toLong()))) {
                "Invalid RPF payload range: ${entry.name}"
            }
        }
    }

    private fun readIdentity(raf: RandomAccessFile, entry: RpfEngine.RpfEntry): AwcEngine.SlotIdentity? {
        return try {
            val aLen = entry.storedLength
            val head = readRange(raf, entry.offset, min(aLen, 16384L).toInt())
            try {
                AwcEngine.slotIdentity(head, null)
            } catch (_: Exception) {
                val full = readRange(raf, entry.offset, aLen.toInt())
                AwcEngine.slotIdentity(full, full)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun inspectRpf(stationFile: File, displayName: String): InspectedRpf {
        RandomAccessFile(stationFile, "r").use { raf ->
            val fileSize = raf.length()
            val head = readRange(raf, 0L, 16)
            if (head.size < 16 || !RpfEngine.isRpf7Magic(head)) {
                throw StationRecognizer.unknownError()
            }
            val hv = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val count = hv.getInt(4)
            val namesLen = hv.getInt(8)
            val encField = hv.getInt(12)
            if (encField == NgCipher.NG_MAGIC) {
                return InspectedRpf(
                    fileName = displayName,
                    fileSize = fileSize,
                    isOpen = false,
                    isNg = true,
                    totalEntries = count,
                    entries = emptyList()
                )
            }
            if (encField != RpfEngine.OPEN_MAGIC) {
                throw StationRecognizer.encryptedError()
            }
            val tocLen = checkedTocLength(count, namesLen, raf.length())
            val tocBytes = readRange(raf, 0L, tocLen)
            val parsed = RpfEngine.parseRpf(tocBytes)
            validateBinaryRanges(parsed.entries, tocBytes.size, raf.length())
            val items = parsed.entries
                .filter { it.kind != RpfEngine.EntryKind.DIR }
                .map { entry ->
                    val ident = if (entry.name.endsWith(".awc", ignoreCase = true) && entry.kind != RpfEngine.EntryKind.RES) {
                        readIdentity(raf, entry)
                    } else null
                    val sf = ident?.info?.streamFormat
                    val firstCh = sf?.channels?.firstOrNull()
                    val markers = ident?.markers?.let { AwcEngine.parseMarkers(it).size }
                    InspectedAwcEntry(
                        entry = entry,
                        codec = firstCh?.codec,
                        sampleRate = firstCh?.sampleRate,
                        channels = sf?.channelCount,
                        samples = ident?.samples,
                        markerCount = markers,
                        isCompressed = entry.size != 0L && entry.size != entry.unc
                    )
                }
            return InspectedRpf(
                fileName = displayName,
                fileSize = fileSize,
                isOpen = true,
                isNg = false,
                totalEntries = parsed.count,
                entries = items
            )
        }
    }

    fun extractEntry(rpfFile: File, entry: RpfEngine.RpfEntry, outStream: OutputStream) {
        RandomAccessFile(rpfFile, "r").use { raf ->
            var done = 0L
            val total = entry.storedLength
            while (done < total) {
                val n = min(CHUNK.toLong(), total - done).toInt()
                val chunk = readRange(raf, entry.offset + done, n)
                if (chunk.isEmpty()) break
                outStream.write(chunk)
                done += chunk.size
            }
            outStream.flush()
        }
    }

    suspend fun validateStation(
        stationFile: File,
        stationName: String?,
        isCancelled: () -> Boolean,
        onProgress: (BuildProgress) -> Unit
    ): ValidatedStation {
        fun check() {
            if (isCancelled()) throw CancelledException()
        }
        onProgress(BuildProgress(0f, AppStrings.checkingFile()))
        RandomAccessFile(stationFile, "r").use { raf ->
            val head = readRange(raf, 0L, 16)
            if (head.size < 16) throw Exception(AppStrings.errStationUnreadable())
            if (!RpfEngine.isRpf7Magic(head)) throw StationRecognizer.unknownError()
            val hv = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val encField = hv.getInt(12)
            if (encField == NgCipher.NG_MAGIC) {
                val jazz = StationRecognizer.ngStation(stationName)
                    ?: throw StationRecognizer.encryptedError()
                if (!NgCipher.ready()) throw Exception(AppStrings.errNgKeysMissing())
                val parsedNg = parseAndVerifyNg(raf, stationName!!, hv, jazz, ::check, onProgress)
                val totalSegs = jazz.parts.sumOf { it.trackIds.size }
                return ValidatedStation(
                    file = jazz.file,
                    friendly = jazz.friendly,
                    kind = StationData.StationKind.NG_MIX,
                    slots = MIX_MAX_SONGS,
                    segments = totalSegs,
                    parts = parsedNg.jazz.parts.size
                )
            }
            if (encField != RpfEngine.OPEN_MAGIC) throw StationRecognizer.encryptedError()
            if (stationName != null) {
                StationRecognizer.unsupportedError(stationName)?.let { throw it }
            }
            val count = hv.getInt(4)
            val namesLen = hv.getInt(8)
            val tocBytes = readRange(raf, 0L, checkedTocLength(count, namesLen, raf.length()))
            val parsed = try {
                RpfEngine.parseRpf(tocBytes)
            } catch (_: Exception) {
                throw StationRecognizer.unknownError()
            }
            if (parsed.entries.any { it.kind == RpfEngine.EntryKind.RES }) {
                throw Exception(AppStrings.errResourceEntries())
            }
            val awcEntries = parsed.entries.filter {
                it.kind != RpfEngine.EntryKind.DIR && it.name.endsWith(".awc", ignoreCase = true)
            }
            val detected = ArrayList<StationRecognizer.DetectedSlot>()
            val mixHits = ArrayList<StationRecognizer.MixHit>()
            val idents = HashMap<String, AwcEngine.SlotIdentity>()
            awcEntries.forEachIndexed { idx, entry ->
                check()
                val ident = readIdentity(raf, entry)
                if (ident != null) {
                    idents[entry.name] = ident
                    val mh = StationRecognizer.matchMixPart(entry.name, ident)
                    if (mh != null) {
                        mixHits.add(mh)
                    } else if (StationRecognizer.isSongIdent(ident)) {
                        detected.add(StationRecognizer.DetectedSlot(entry.name, ident.samples))
                    }
                }
                if (idx % 4 == 0) {
                    onProgress(
                        BuildProgress(
                            (idx + 1).toFloat() / max(1, awcEntries.size) * 0.1f,
                            AppStrings.checkingFile()
                        )
                    )
                    yield()
                }
            }
            val mix = StationRecognizer.recognizeMix(stationName, mixHits)
            if (mix != null) {
                for (p in mix.parts) {
                    val id = idents[p.awcName] ?: throw StationRecognizer.unknownError()
                    if (id.markers == null || id.chanIds.size != 2) throw StationRecognizer.unknownError()
                }
                return ValidatedStation(
                    file = mix.file,
                    friendly = mix.friendly,
                    kind = StationData.StationKind.MIX,
                    slots = MIX_MAX_SONGS,
                    segments = mix.parts.sumOf { it.trackIds.size },
                    parts = mix.parts.size
                )
            }
            val st = StationRecognizer.recognizeDiscrete(stationName, detected)
            for (s in st.slots) {
                val id = idents[s.name] ?: throw StationRecognizer.unknownError()
                if (id.markers == null || id.chanIds.size != 2) throw StationRecognizer.unknownError()
            }
            return ValidatedStation(
                file = st.file,
                friendly = st.friendly,
                kind = StationData.StationKind.DISCRETE,
                slots = st.slots.size,
                parts = 1,
                slotNames = st.slots.map { it.name }
            )
        }
    }

    private class ParsedNgContext(
        val jazz: StationData.MixStation,
        val tocLen: Int,
        val headerRaw: ByteArray,
        val plainToc: ByteArray,
        val entries: List<RpfEngine.RpfEntry>,
        val idents: Map<String, AwcEngine.SlotIdentity>
    )

    private fun parseAndVerifyNg(
        raf: RandomAccessFile,
        stationName: String,
        hv: ByteBuffer,
        jazz: StationData.MixStation,
        check: () -> Unit,
        onProgress: (BuildProgress) -> Unit
    ): ParsedNgContext {
        val fileSize = raf.length()
        if (fileSize <= 0L) throw StationRecognizer.unknownError()
        val count = hv.getInt(4)
        val namesLen = hv.getInt(8)
        if (count != jazz.parts.size + 1 || namesLen <= 0) throw StationRecognizer.unknownError()
        val tocLen = checkedTocLength(count, namesLen, raf.length())
        val raw = readRange(raf, 0L, tocLen)
        if (raw.size < tocLen) throw StationRecognizer.unknownError()
        val keyIdx = NgCipher.keyIndex(stationName, fileSize)
        val plainToc = try {
            NgCipher.decrypt(raw.copyOfRange(16, tocLen), keyIdx)
        } catch (_: Exception) {
            throw StationRecognizer.unknownError()
        }
        val synth = ByteArray(tocLen)
        System.arraycopy(raw, 0, synth, 0, 16)
        ByteBuffer.wrap(synth).order(ByteOrder.LITTLE_ENDIAN).putInt(12, RpfEngine.OPEN_MAGIC)
        System.arraycopy(plainToc, 0, synth, 16, plainToc.size)
        val parsed = try {
            RpfEngine.parseRpf(synth)
        } catch (_: Exception) {
            throw StationRecognizer.unknownError()
        }
        if (parsed.entries.any { it.kind == RpfEngine.EntryKind.RES }) throw StationRecognizer.unknownError()
        val fileEntries = parsed.entries.filter { it.kind != RpfEngine.EntryKind.DIR }
        if (fileEntries.size != jazz.parts.size) throw StationRecognizer.unknownError()
        for (i in jazz.parts.indices) {
            if (fileEntries[i].name != jazz.parts[i].awcName) throw StationRecognizer.unknownError()
        }
        val idents = HashMap<String, AwcEngine.SlotIdentity>()
        fileEntries.forEachIndexed { ai, entry ->
            check()
            val ident = readIdentity(raf, entry) ?: throw StationRecognizer.unknownError()
            val part = jazz.parts[ai]
            if (ident.markers == null || ident.chanIds.size != 2 || ident.samples != part.samples) {
                throw StationRecognizer.unknownError()
            }
            val vals = AwcEngine.parseMarkers(ident.markers)
                .filter { it.hash == AwcEngine.TRACKID }
                .map { it.value.toLong() and 0xFFFFFFFFL }
            if (vals.size != part.trackIds.size) throw StationRecognizer.unknownError()
            for (vi in vals.indices) {
                if (vals[vi] != part.trackIds[vi]) throw StationRecognizer.unknownError()
            }
            idents[part.awcName] = ident
            onProgress(BuildProgress((ai + 1).toFloat() / fileEntries.size * 0.05f, AppStrings.checkingFile()))
        }
        return ParsedNgContext(jazz, tocLen, raw.copyOfRange(0, 16), plainToc, parsed.entries, idents)
    }

    suspend fun buildRadio(
        context: Context,
        stationFile: File,
        stationName: String?,
        songs: List<SongInput>,
        opusFactory: OpusEncoderFactory,
        bitrate: Int,
        outFile: File,
        tempDir: File,
        isCancelled: () -> Boolean,
        onProgress: (BuildProgress) -> Unit
    ): ValidatedStation {
        if (songs.isEmpty()) throw Exception(AppStrings.errNoSongs())
        fun check() {
            if (isCancelled()) throw CancelledException()
        }
        tempDir.mkdirs()

        onProgress(BuildProgress(0f, AppStrings.progressStart()))
        RandomAccessFile(stationFile, "r").use { raf ->
            val head = readRange(raf, 0L, 16)
            if (head.size < 16) throw Exception(AppStrings.errStationUnreadable())
            if (!RpfEngine.isRpf7Magic(head)) throw StationRecognizer.unknownError()
            val hv = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val encField = hv.getInt(12)

            if (encField == NgCipher.NG_MAGIC) {
                val jazz = StationRecognizer.ngStation(stationName)
                    ?: throw StationRecognizer.encryptedError()
                if (!NgCipher.ready()) throw Exception(AppStrings.errNgKeysMissing())
                val ngCtx = parseAndVerifyNg(raf, stationName!!, hv, jazz, ::check, onProgress)
                buildMixIntoOutput(
                    context = context,
                    raf = raf,
                    songs = songs,
                    mixStation = ngCtx.jazz,
                    idents = ngCtx.idents,
                    opusFactory = opusFactory,
                    bitrate = bitrate,
                    tempDir = tempDir,
                    check = ::check,
                    onProgress = onProgress
                ) { replaced, tempFiles, awcLens ->
                    emitNgRebuilt(raf, ngCtx, replaced, tempFiles, awcLens, outFile, ::check, onProgress)
                }
                return ValidatedStation(
                    file = jazz.file,
                    friendly = jazz.friendly,
                    kind = StationData.StationKind.NG_MIX,
                    slots = MIX_MAX_SONGS,
                    segments = jazz.parts.sumOf { it.trackIds.size },
                    parts = jazz.parts.size
                )
            }

            if (encField != RpfEngine.OPEN_MAGIC) throw StationRecognizer.encryptedError()
            if (stationName != null) {
                StationRecognizer.unsupportedError(stationName)?.let { throw it }
            }
            val count = hv.getInt(4)
            val namesLen = hv.getInt(8)
            val tocBytes = readRange(raf, 0L, checkedTocLength(count, namesLen, raf.length()))
            val parsed = RpfEngine.parseRpf(tocBytes)
            validateBinaryRanges(parsed.entries, tocBytes.size, raf.length())
            val entries = parsed.entries
            if (entries.any { it.kind == RpfEngine.EntryKind.RES }) {
                throw Exception(AppStrings.errResourceEntries())
            }

            val awcEntries = entries.filter {
                it.kind != RpfEngine.EntryKind.DIR && it.name.endsWith(".awc", ignoreCase = true)
            }
            val idents = HashMap<String, AwcEngine.SlotIdentity>()
            val detected = ArrayList<StationRecognizer.DetectedSlot>()
            val mixHits = ArrayList<StationRecognizer.MixHit>()
            awcEntries.forEachIndexed { ai, aEntry ->
                check()
                val ident = readIdentity(raf, aEntry)
                if (ident != null) {
                    idents[aEntry.name] = ident
                    val mh = StationRecognizer.matchMixPart(aEntry.name, ident)
                    if (mh != null) {
                        mixHits.add(mh)
                    } else if (StationRecognizer.isSongIdent(ident)) {
                        detected.add(StationRecognizer.DetectedSlot(aEntry.name, ident.samples))
                    }
                }
                onProgress(BuildProgress((ai + 1).toFloat() / max(1, awcEntries.size) * 0.05f, AppStrings.checkingFile()))
                yield()
            }

            val mixStation = StationRecognizer.recognizeMix(stationName, mixHits)
            if (mixStation != null) {
                buildMixIntoOutput(
                    context = context,
                    raf = raf,
                    songs = songs,
                    mixStation = mixStation,
                    idents = idents,
                    opusFactory = opusFactory,
                    bitrate = bitrate,
                    tempDir = tempDir,
                    check = ::check,
                    onProgress = onProgress
                ) { replaced, tempFiles, awcLens ->
                    emitOpenRebuilt(raf, entries, replaced, tempFiles, awcLens, outFile, ::check, onProgress)
                }
                return ValidatedStation(
                    file = mixStation.file,
                    friendly = mixStation.friendly,
                    kind = StationData.StationKind.MIX,
                    slots = MIX_MAX_SONGS,
                    segments = mixStation.parts.sumOf { it.trackIds.size },
                    parts = mixStation.parts.size
                )
            }

            // Discrete station: ONLY replace the slots corresponding to added songs;
            // all remaining slots stay untouched original audio from the source RPF.
            val station = StationRecognizer.recognizeDiscrete(stationName, detected)
            val usedSongs = if (songs.size > station.slots.size) songs.take(station.slots.size) else songs
            val assignedIndices = resolveDiscreteSlotAssignments(usedSongs, station.slots)
            val awcLens = HashMap<String, Long>()
            val tempFiles = HashMap<String, File>()
            val replaced = HashSet<String>()

            usedSongs.forEachIndexed { ui, song ->
                check()
                val sIdx = assignedIndices[ui]
                val slot = station.slots[sIdx]
                val baseFrac = 0.05f + 0.85f * (ui.toFloat() / usedSongs.size)
                val spanFrac = 0.85f / usedSongs.size
                onProgress(BuildProgress(baseFrac, AppStrings.progressPreparing(ui + 1, usedSongs.size)))

                val pcm = try {
                    AudioDecoder.decodeToStereo48k(context, song.uri, isCancelled)
                } catch (_: InterruptedException) {
                    throw CancelledException()
                } catch (_: Exception) {
                    throw Exception(AppStrings.errSongUnreadable(song.name))
                }
                check()
                val totalSamples = pcm.left.size
                if (totalSamples < AwcEngine.RATE) throw Exception(AppStrings.errSongTooShort(song.name))
                val totalBlocks = ceil(totalSamples.toDouble() / AwcEngine.BLOCK_SAMPLES.toDouble()).toInt()

                val chProgress = FloatArray(2)
                val data = AwcEngine.buildDataChunk(
                    factory = opusFactory,
                    chanPcms = listOf(pcm.left, pcm.right),
                    bitrate = bitrate
                ) { ch, b, f, nf ->
                    check()
                    val combined = synchronized(chProgress) {
                        val bf = (b + f.toFloat() / max(1, nf)) / max(1, totalBlocks)
                        if (ch in chProgress.indices) {
                            chProgress[ch] = bf.coerceIn(0f, 1f)
                        }
                        (chProgress[0] + chProgress[1]) * 0.5f
                    }
                    onProgress(
                        BuildProgress(
                            baseFrac + spanFrac * combined.coerceIn(0f, 1f),
                            AppStrings.progressProcessing(ui + 1, usedSongs.size)
                        )
                    )
                    yield()
                }

                check()
                val ident2 = idents[slot.name] ?: throw StationRecognizer.unknownError()
                val origMarkers = ident2.markers ?: throw StationRecognizer.unknownError()
                val k = totalSamples.toDouble() / slot.samples.toDouble()
                val scaledMarkers = AwcEngine.scaleMarkers(origMarkers, k, (totalSamples - 1).toLong())
                if (AwcEngine.parseMarkers(scaledMarkers).size != AwcEngine.parseMarkers(origMarkers).size) {
                    throw Exception(AppStrings.errSlotMarkers(slot.name))
                }
                val awcBytes = AwcEngine.assembleAwc(
                    AwcEngine.AssembleOptions(
                        encData = data.encData,
                        blockSize = data.blockSize,
                        blockCount = data.blockCount,
                        seektable = data.seektable,
                        totalSamples = totalSamples.toLong(),
                        chanIds = ident2.chanIds,
                        headrooms = ident2.headrooms,
                        markers = scaledMarkers,
                        flags = ident2.flags
                    )
                )
                val tmpFile = File(tempDir, "awc_$sIdx.tmp")
                FileOutputStream(tmpFile).use { it.write(awcBytes) }
                tempFiles[slot.name] = tmpFile
                awcLens[slot.name] = awcBytes.size.toLong()
                replaced.add(slot.name)
            }

            onProgress(BuildProgress(0.92f, AppStrings.progressAssembling()))
            emitOpenRebuilt(raf, entries, replaced, tempFiles, awcLens, outFile, ::check, onProgress)
            onProgress(BuildProgress(1f, AppStrings.progressDone()))
            return ValidatedStation(
                file = station.file,
                friendly = station.friendly,
                kind = StationData.StationKind.DISCRETE,
                slots = station.slots.size,
                parts = 1,
                slotNames = station.slots.map { it.name }
            )
        }
    }

    /**
     * Maps each added song to exactly one unique original slot index.
     * Explicit targetSlotName values are honored first; any song without one
     * (or with a duplicate/unknown target) gets the first remaining free slot.
     */
    fun resolveDiscreteSlotAssignments(
        songs: List<SongInput>,
        slots: List<StationData.SongSlot>
    ): IntArray = resolveSlotIndices(songs.map { it.targetSlotName }, slots)

    fun resolveSlotIndices(
        targetSlotNames: List<String?>,
        slots: List<StationData.SongSlot>
    ): IntArray {
        val result = IntArray(targetSlotNames.size) { -1 }
        val used = HashSet<Int>()
        val nameToIdx = HashMap<String, Int>(slots.size)
        slots.forEachIndexed { idx, s -> nameToIdx[s.name] = idx }

        // Pass 1: honor explicit valid unique slot choices
        targetSlotNames.forEachIndexed { i, target ->
            val idx = target?.let { nameToIdx[it] }
            if (idx != null && used.add(idx)) {
                result[i] = idx
            }
        }
        // Pass 2: assign remaining songs sequentially to free slots
        var cursor = 0
        targetSlotNames.indices.forEach { i ->
            if (result[i] == -1) {
                while (cursor < slots.size && cursor in used) cursor++
                if (cursor < slots.size) {
                    result[i] = cursor
                    used.add(cursor)
                    cursor++
                } else {
                    result[i] = 0
                }
            }
        }
        return result
    }

    private suspend fun buildMixIntoOutput(
        context: Context,
        raf: RandomAccessFile,
        songs: List<SongInput>,
        mixStation: StationData.MixStation,
        idents: Map<String, AwcEngine.SlotIdentity>,
        opusFactory: OpusEncoderFactory,
        bitrate: Int,
        tempDir: File,
        check: () -> Unit,
        onProgress: (BuildProgress) -> Unit,
        emitFn: (Set<String>, Map<String, File>, Map<String, Long>) -> Unit
    ) {
        val parts = mixStation.parts
        val usedSongs = songs.take(MIX_MAX_SONGS)
        var durs = usedSongs.map { if (it.durationMs > 0L) (it.durationMs * 48L).toDouble() else 0.0 }
        if (durs.any { it <= 0.0 }) durs = usedSongs.map { 1.0 }

        data class Piece(
            val part: Int,
            val song: Int,
            val whole: Boolean = false,
            val fromFrac: Double = 0.0,
            val toFrac: Double = 1.0,
            val songStart: Boolean = true
        )

        val pieces = ArrayList<Piece>()
        val pCount = parts.size
        if (pCount == 1) {
            for (u in usedSongs.indices) {
                pieces.add(Piece(part = 0, song = u, whole = true, songStart = true))
            }
        } else {
            val totalEst = durs.sum()
            val origTotal = parts.sumOf { it.samples }.toDouble()
            val cumShare = ArrayList<Double>()
            var accS = 0.0
            for (j in 0 until pCount - 1) {
                accS += parts[j].samples.toDouble() / origTotal
                cumShare.add(accS)
            }
            if (usedSongs.size >= pCount) {
                val cum = DoubleArray(usedSongs.size + 1)
                for (u in usedSongs.indices) cum[u + 1] = cum[u] + durs[u]
                val cuts = ArrayList<Int>()
                var prev = 0
                for (bIdx in 0 until pCount - 1) {
                    val target = cumShare[bIdx] * totalEst
                    val lo = prev + 1
                    val hi = usedSongs.size - (pCount - 1 - bIdx)
                    var best = lo
                    var bestDiff = Double.POSITIVE_INFINITY
                    for (e in lo..hi) {
                        val diff = abs(cum[e] - target)
                        if (diff < bestDiff) {
                            bestDiff = diff
                            best = e
                        }
                    }
                    cuts.add(best)
                    prev = best
                }
                cuts.add(usedSongs.size)
                var start = 0
                for (p in 0 until pCount) {
                    for (u in start until cuts[p]) {
                        pieces.add(Piece(part = p, song = u, whole = true, songStart = true))
                    }
                    start = cuts[p]
                }
            } else {
                val bounds = cumShare.map { it * totalEst }
                val songStartEst = DoubleArray(usedSongs.size)
                var a2 = 0.0
                for (u in usedSongs.indices) {
                    songStartEst[u] = a2
                    a2 += durs[u]
                }
                fun partOf(pos: Double): Int {
                    var p = 0
                    while (p < pCount - 1 && pos >= bounds[p]) p++
                    return p
                }
                for (u in usedSongs.indices) {
                    val s0 = songStartEst[u]
                    val s1 = s0 + durs[u]
                    val cutsInSong = ArrayList<Double>()
                    cutsInSong.add(s0)
                    bounds.forEach { bd -> if (bd > s0 && bd < s1) cutsInSong.add(bd) }
                    cutsInSong.add(s1)
                    for (ci in 0 until cutsInSong.size - 1) {
                        pieces.add(
                            Piece(
                                part = partOf(cutsInSong[ci]),
                                song = u,
                                whole = false,
                                fromFrac = (cutsInSong[ci] - s0) / durs[u],
                                toFrac = (cutsInSong[ci + 1] - s0) / durs[u],
                                songStart = ci == 0
                            )
                        )
                    }
                }
            }
        }

        val builders = parts.map { AwcEngine.MixBuilder(opusFactory, bitrate) }
        val partBounds = Array(pCount) { ArrayList<Long>() }
        val partStarted = BooleanArray(pCount)
        try {
            var curSong = -1
            var curPcm: StereoPcm? = null
            var curResolved: List<Triple<Piece, Int, Int>> = emptyList()

            pieces.forEachIndexed { pi2, piece ->
                if (piece.song != curSong) {
                    check()
                    val song = usedSongs[piece.song]
                    onProgress(
                        BuildProgress(
                            0.05f + 0.85f * (piece.song.toFloat() / usedSongs.size),
                            AppStrings.progressPreparing(piece.song + 1, usedSongs.size)
                        )
                    )
                    val pcm = try {
                        AudioDecoder_decodeChecked(context, song.uri, check)
                    } catch (e: CancelledException) {
                        throw e
                    } catch (_: InterruptedException) {
                        throw CancelledException()
                    } catch (_: Exception) {
                        throw Exception(AppStrings.errSongUnreadable(song.name))
                    }
                    val len = pcm.left.size
                    if (len < 4800) throw Exception(AppStrings.errSongTooShort(song.name))
                    val mine = pieces.filter { it.song == piece.song }
                    val resolved = ArrayList<Triple<Piece, Int, Int>>(mine.size)
                    var prevPos = 0
                    mine.forEachIndexed { idx, pc ->
                        var from = if (pc.whole) 0 else (pc.fromFrac * len).roundToInt()
                        var to = if (pc.whole) len else (pc.toFrac * len).roundToInt()
                        if (idx > 0) from = prevPos
                        if (idx == mine.size - 1) to = len
                        if (from >= len) from = len - 1
                        if (to <= from) to = min(len, from + 1)
                        resolved.add(Triple(pc, from, to - from))
                        prevPos = to
                    }
                    curSong = piece.song
                    curPcm = pcm
                    curResolved = resolved
                }
                val rr = curResolved.first { it.first === piece }
                val pcm = curPcm!!
                val leftSlice = if (rr.second == 0 && rr.third == pcm.left.size) pcm.left else pcm.left.copyOfRange(rr.second, rr.second + rr.third)
                val rightSlice = if (rr.second == 0 && rr.third == pcm.right.size) pcm.right else pcm.right.copyOfRange(rr.second, rr.second + rr.third)
                if (piece.songStart || !partStarted[piece.part]) {
                    partBounds[piece.part].add(builders[piece.part].total())
                    partStarted[piece.part] = true
                }
                builders[piece.part].addPcm(leftSlice, rightSlice) {
                    check()
                    onProgress(
                        BuildProgress(
                            0.05f + 0.85f * ((piece.song + 0.5f) / usedSongs.size),
                            AppStrings.progressProcessing(piece.song + 1, usedSongs.size)
                        )
                    )
                    yield()
                }
                if (pi2 + 1 >= pieces.size || pieces[pi2 + 1].song != piece.song) {
                    curPcm = null
                }
            }

            val awcLens = HashMap<String, Long>()
            val tempFiles = HashMap<String, File>()
            val replaced = HashSet<String>()

            parts.forEachIndexed { pi, part ->
                check()
                val ident = idents[part.awcName] ?: throw StationRecognizer.unknownError()
                val origMarkers = ident.markers ?: throw StationRecognizer.unknownError()
                val total = builders[pi].total()
                val markers = AwcEngine.buildMixMarkers(
                    origBytes = origMarkers,
                    values = part.trackIds,
                    step = part.step,
                    boundaries = partBounds[pi],
                    newTotal = total,
                    origTotal = part.samples
                )
                val nTid = AwcEngine.parseMarkers(markers).count { it.hash == AwcEngine.TRACKID }
                if (nTid != partBounds[pi].size) {
                    throw Exception(AppStrings.errPartMarkers(part.awcName))
                }
                val data = builders[pi].finish {
                    check()
                    yield()
                }
                val awcBytes = AwcEngine.assembleAwc(
                    AwcEngine.AssembleOptions(
                        encData = data.encData,
                        blockSize = data.blockSize,
                        blockCount = data.blockCount,
                        seektable = data.seektable,
                        totalSamples = total,
                        chanIds = ident.chanIds,
                        headrooms = ident.headrooms,
                        markers = markers,
                        flags = ident.flags
                    )
                )
                val tmp = File(tempDir, "mix_$pi.tmp")
                FileOutputStream(tmp).use { it.write(awcBytes) }
                tempFiles[part.awcName] = tmp
                awcLens[part.awcName] = awcBytes.size.toLong()
                replaced.add(part.awcName)
            }

            onProgress(BuildProgress(0.92f, AppStrings.progressAssembling()))
            emitFn(replaced, tempFiles, awcLens)
            onProgress(BuildProgress(1f, AppStrings.progressDone()))
        } finally {
            builders.forEach { it.close() }
        }
    }

    private fun AudioDecoder_decodeChecked(
        context: Context,
        uri: Uri,
        check: () -> Unit
    ): StereoPcm = AudioDecoder.decodeToStereo48k(context, uri) {
        try {
            check()
            false
        } catch (_: CancelledException) {
            true
        }
    }

    private fun emitOpenRebuilt(
        raf: RandomAccessFile,
        entries: List<RpfEngine.RpfEntry>,
        replaced: Set<String>,
        tempFiles: Map<String, File>,
        awcLens: Map<String, Long>,
        outFile: File,
        check: () -> Unit,
        onProgress: (BuildProgress) -> Unit
    ) {
        val lens = HashMap<Int, Long>()
        for (e in entries) {
            if (e.kind == RpfEngine.EntryKind.DIR) continue
            lens[e.index] = if (e.name in replaced) awcLens[e.name]!! else e.storedLength
        }
        val plan = RpfEngine.planRebuild(entries, lens, replaced)
        FileOutputStream(outFile).use { out ->
            var written = 0L
            val copyBuffer = ByteArray(CHUNK)
            fun writeBytes(bytes: ByteArray, len: Int = bytes.size) {
                out.write(bytes, 0, len)
                written += len
            }
            writeBytes(plan.toc)
            for (e in entries) {
                if (e.kind == RpfEngine.EntryKind.DIR) continue
                val target = plan.offsets[e.index] ?: continue
                while (written < target) {
                    val need = min(CHUNK.toLong(), target - written).toInt()
                    writeBytes(ZEROS, need)
                }
                check()
                val total = lens[e.index] ?: 0L
                if (e.name in replaced) {
                    require(tempFiles[e.name]!!.length() == total) { "Replacement length mismatch: ${e.name}" }
                    FileInputStream(tempFiles[e.name]!!).use { fis ->
                        val buf = copyBuffer
                        var copied = 0L
                        while (copied < total) {
                            check()
                            val r = fis.read(buf, 0, min(buf.size.toLong(), total - copied).toInt())
                            if (r <= 0) throw java.io.EOFException("Truncated replacement: ${e.name}")
                            writeBytes(buf, r)
                            copied += r
                        }
                    }
                } else {
                    var done = 0L
                    while (done < total) {
                        val n = min(CHUNK.toLong(), total - done).toInt()
                        check()
                        raf.seek(e.offset + done)
                        raf.readFully(copyBuffer, 0, n)
                        writeBytes(copyBuffer, n)
                        done += n
                    }
                }
                require(written == target + total) { "RPF payload length mismatch: ${e.name}" }
                val frac = if (plan.totalSize > 0L) written.toFloat() / plan.totalSize else 1f
                onProgress(BuildProgress(0.92f + 0.08f * frac, AppStrings.progressAssembling()))
            }
            while (written < plan.totalSize) {
                val need = min(CHUNK.toLong(), plan.totalSize - written).toInt()
                writeBytes(ZEROS, need)
            }
            require(written == plan.totalSize) { "RPF output length mismatch" }
            out.flush()
            out.fd.sync()
        }
        RandomAccessFile(outFile, "r").use { result ->
            require(result.length() == plan.totalSize) { "RPF output truncated" }
            val toc = readRange(result, 0L, plan.toc.size)
            require(toc.contentEquals(plan.toc)) { "RPF TOC readback mismatch" }
            val parsed = RpfEngine.parseRpf(toc)
            validateBinaryRanges(parsed.entries, toc.size, result.length())
            for (entry in parsed.entries) {
                if (entry.name !in replaced || entry.kind != RpfEngine.EntryKind.BIN) continue
                check()
                require(readIdentity(result, entry) != null) { "Invalid rebuilt AWC: ${entry.name}" }
            }
        }
    }

    private fun emitNgRebuilt(
        raf: RandomAccessFile,
        ngCtx: ParsedNgContext,
        replaced: Set<String>,
        tempFiles: Map<String, File>,
        awcLens: Map<String, Long>,
        outFile: File,
        check: () -> Unit,
        onProgress: (BuildProgress) -> Unit
    ) {
        val entries = ngCtx.entries
        val lens = HashMap<Int, Long>()
        for (e in entries) {
            if (e.kind == RpfEngine.EntryKind.DIR) continue
            lens[e.index] = if (e.name in replaced) awcLens[e.name]!! else e.storedLength
        }
        val offsets = HashMap<Int, Long>()
        var off = RpfEngine.align512(ngCtx.tocLen.toLong())
        for (e in entries) {
            if (e.kind == RpfEngine.EntryKind.DIR) continue
            offsets[e.index] = off
            off = RpfEngine.align512(off + (lens[e.index] ?: 0L))
        }
        val totalSize = off
        val plain = ngCtx.plainToc.copyOf()
        val pdv = ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN)
        for (e in entries) {
            if (e.kind == RpfEngine.EntryKind.DIR) continue
            val p = e.index * 16
            val o512 = (offsets[e.index] ?: 0L) / 512L
            require(o512 in 0L..0x7FFFFFL) { "NG RPF offset overflow" }
            plain[p + 5] = (o512 and 0xFFL).toByte()
            plain[p + 6] = ((o512 shr 8) and 0xFFL).toByte()
            plain[p + 7] = ((o512 shr 16) and 0xFFL).toByte()
            if (e.name in replaced) {
                val len = lens[e.index] ?: 0L
                require(len in 1L..0xFFFFFFFFL && e.metadata == 0L) { "Unsupported NG replacement metadata" }
                plain[p + 2] = 0
                plain[p + 3] = 0
                plain[p + 4] = 0
                pdv.putInt(p + 8, len.toInt())
            }
        }
        val outIdx = NgCipher.keyIndex(ngCtx.jazz.file, totalSize)
        val encToc = NgCipher.encrypt(plain, outIdx)
        val back = NgCipher.decrypt(encToc, outIdx)
        if (!back.contentEquals(plain)) throw Exception(AppStrings.errTocSelfCheck())

        FileOutputStream(outFile).use { out ->
            var written = 0L
            val copyBuffer = ByteArray(CHUNK)
            fun writeBytes(bytes: ByteArray, len: Int = bytes.size) {
                out.write(bytes, 0, len)
                written += len
            }
            writeBytes(ngCtx.headerRaw)
            writeBytes(encToc)
            for (e in entries) {
                if (e.kind == RpfEngine.EntryKind.DIR) continue
                val target = offsets[e.index] ?: continue
                while (written < target) {
                    val need = min(CHUNK.toLong(), target - written).toInt()
                    writeBytes(ZEROS, need)
                }
                check()
                val total = lens[e.index] ?: 0L
                if (e.name in replaced) {
                    require(tempFiles[e.name]!!.length() == total) { "NG replacement length mismatch" }
                    FileInputStream(tempFiles[e.name]!!).use { fis ->
                        val buf = copyBuffer
                        var copied = 0L
                        while (copied < total) {
                            check()
                            val r = fis.read(buf, 0, min(buf.size.toLong(), total - copied).toInt())
                            if (r <= 0) throw java.io.EOFException("Truncated NG replacement")
                            writeBytes(buf, r)
                            copied += r
                        }
                    }
                } else {
                    var done = 0L
                    while (done < total) {
                        val n = min(CHUNK.toLong(), total - done).toInt()
                        check()
                        raf.seek(e.offset + done)
                        raf.readFully(copyBuffer, 0, n)
                        writeBytes(copyBuffer, n)
                        done += n
                    }
                }
                require(written == target + total) { "NG payload length mismatch" }
                val frac = if (totalSize > 0L) written.toFloat() / totalSize else 1f
                onProgress(BuildProgress(0.92f + 0.08f * frac, AppStrings.progressAssembling()))
            }
            while (written < totalSize) {
                val need = min(CHUNK.toLong(), totalSize - written).toInt()
                writeBytes(ZEROS, need)
            }
            require(written == totalSize) { "NG output length mismatch" }
            out.flush()
            out.fd.sync()
        }
        RandomAccessFile(outFile, "r").use { verify ->
            require(verify.length() == totalSize)
            val raw = readRange(verify, 0L, ngCtx.tocLen)
            require(raw.size == ngCtx.tocLen && raw.copyOfRange(0, 16).contentEquals(ngCtx.headerRaw))
            val decoded = NgCipher.decrypt(raw.copyOfRange(16, raw.size), outIdx)
            require(decoded.contentEquals(plain)) { "NG TOC readback mismatch" }
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).putInt(12, RpfEngine.OPEN_MAGIC)
            System.arraycopy(decoded, 0, raw, 16, decoded.size)
            val parsed = RpfEngine.parseRpf(raw)
            validateBinaryRanges(parsed.entries, ngCtx.tocLen, totalSize)
            for (entry in parsed.entries) {
                if (entry.kind == RpfEngine.EntryKind.BIN && entry.name in replaced) {
                    check()
                    require(readIdentity(verify, entry) != null) { "Invalid NG AWC: ${entry.name}" }
                }
            }
        }
    }

    /**
     * Converts a single MP3/audio file into a standalone .awc Opus file.
     * If templateAwcBytes is provided, preserves its chanIds, headrooms, flags, and scaled markers.
     */
    suspend fun convertSingleToAwc(
        context: Context,
        audioUri: Uri,
        audioName: String,
        templateAwcBytes: ByteArray?,
        opusFactory: OpusEncoderFactory,
        bitrate: Int,
        outFile: File,
        isCancelled: () -> Boolean,
        onProgress: (BuildProgress) -> Unit
    ): Long {
        fun check() {
            if (isCancelled()) throw CancelledException()
        }
        onProgress(BuildProgress(0.05f, AppStrings.progressPreparing(1, 1)))
        val pcm = try {
            AudioDecoder.decodeToStereo48k(context, audioUri, isCancelled)
        } catch (_: InterruptedException) {
            throw CancelledException()
        } catch (_: Exception) {
            throw Exception(AppStrings.errSongUnreadable(audioName))
        }
        check()
        val totalSamples = pcm.left.size
        if (totalSamples < AwcEngine.RATE) throw Exception(AppStrings.errSongTooShort(audioName))
        val totalBlocks = ceil(totalSamples.toDouble() / AwcEngine.BLOCK_SAMPLES.toDouble()).toInt()

        val chProgress = FloatArray(2)
        val data = AwcEngine.buildDataChunk(
            factory = opusFactory,
            chanPcms = listOf(pcm.left, pcm.right),
            bitrate = bitrate
        ) { ch, b, f, nf ->
            check()
            val combined = synchronized(chProgress) {
                val bf = (b + f.toFloat() / max(1, nf)) / max(1, totalBlocks)
                if (ch in chProgress.indices) {
                    chProgress[ch] = bf.coerceIn(0f, 1f)
                }
                (chProgress[0] + chProgress[1]) * 0.5f
            }
            onProgress(BuildProgress(0.1f + 0.85f * combined.coerceIn(0f, 1f), AppStrings.convertingLabel()))
            yield()
        }

        val tpl = templateAwcBytes?.let { AwcEngine.slotIdentity(it, it) }
        val chanIds = if (tpl != null && tpl.chanIds.size == 2) tpl.chanIds else listOf(0x11111111, 0x22222222)
        val headrooms = if (tpl != null && tpl.headrooms.size == 2) tpl.headrooms else listOf((-150).toShort(), (-150).toShort())
        val flags = tpl?.flags ?: 0x0001
        val markers = if (tpl?.markers != null && tpl.samples > 0L) {
            val k = totalSamples.toDouble() / tpl.samples.toDouble()
            AwcEngine.scaleMarkers(tpl.markers, k, (totalSamples - 1).toLong())
        } else {
            null
        }

        val awcBytes = AwcEngine.assembleAwc(
            AwcEngine.AssembleOptions(
                encData = data.encData,
                blockSize = data.blockSize,
                blockCount = data.blockCount,
                seektable = data.seektable,
                totalSamples = totalSamples.toLong(),
                chanIds = chanIds,
                headrooms = headrooms,
                markers = markers,
                flags = flags
            )
        )
        FileOutputStream(outFile).use { it.write(awcBytes) }
        onProgress(BuildProgress(1f, AppStrings.convertSuccess()))
        return awcBytes.size.toLong()
    }
}
