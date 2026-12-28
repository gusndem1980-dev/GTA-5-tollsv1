package com.gusndem.gta5tools.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.Dds
import com.gusndem.gta5tools.rpfeditor.DdsTexture
import com.gusndem.gta5tools.rpfeditor.ModelFileKind
import com.gusndem.gta5tools.rpfeditor.ModelPreviewInput
import com.gusndem.gta5tools.rpfeditor.ModelTextureResolver
import com.gusndem.gta5tools.rpfeditor.Pso
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import com.gusndem.gta5tools.rpfeditor.TexCodec
import com.gusndem.gta5tools.rpfeditor.TexFormat
import com.gusndem.gta5tools.rpfeditor.YftModel
import com.gusndem.gta5tools.rpfeditor.YtdConvert
import com.gusndem.gta5tools.rpfeditor.YtdFile
import com.gusndem.gta5tools.rpfeditor.YtdTexture
import com.gusndem.gta5tools.rpfeditor.decodeXmlBytes
import com.gusndem.gta5tools.rpfeditor.encodeXmlText
import com.gusndem.gta5tools.rpfeditor.formatXmlText
import com.gusndem.gta5tools.rpfeditor.isProbablyXmlText
import com.gusndem.gta5tools.rpfeditor.validateXmlWithPullParser
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

// ---------- XML & PSO EDITOR ----------

internal fun RpfEditorController.openXmlEditor(entry: Rpf7Entry?, stagedPath: String?) {
    if (blockedByAutoRebuild()) return
    val name = entry?.name ?: stagedPath?.substringAfterLast('/') ?: return
    val path = entry?.displayPath ?: stagedPath ?: return
    val label = if (AppHelpers.isPlainTextName(name)) tr(isEnglish, "Membuka file teks…", "Opening text file…")
    else tr(isEnglish, "Membuka XML…", "Opening XML…")
    progress = ProgressState(label, name)
    worker.execute {
        try {
            val bytes = when {
                stagedPath != null -> {
                    val f = stagedAdditions[stagedPath] ?: throw IllegalStateException("File staged tidak ditemukan.")
                    if (f.length() > AppHelpers.MAX_XML_BYTES) throw IllegalStateException("File > 16 MB.")
                    f.readBytes()
                }
                entry != null -> {
                    val rep = stagedReplacements[entry.displayPath]
                    if (rep != null && rep.isFile) {
                        if (rep.length() > AppHelpers.MAX_XML_BYTES) throw IllegalStateException("File > 16 MB.")
                        rep.readBytes()
                    } else {
                        val (backing, out) = AppHelpers.limitedOutput(AppHelpers.MAX_XML_BYTES)
                        val src = currentArchiveFile?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
                            ?: selectedUri?.let { contentResolver.openFileDescriptor(it, "r") }
                            ?: throw IllegalStateException("Sumber arsip tidak tersedia.")
                        src.use { pfd -> Rpf7Archive.extractEntry(pfd, entry, out) }
                        backing.toByteArray()
                    }
                }
                else -> throw IllegalStateException("Sumber tidak valid.")
            }
            if (Pso.isEditablePso(bytes)) {
                val psoDoc = Pso.open(bytes)
                val decoded = decodeXmlBytes(psoDoc.text.toByteArray(Charsets.UTF_8))
                onUi {
                    progress = null
                    activePsoDoc = psoDoc
                    xmlEditor = XmlEditorState(entry, stagedPath, name, path, true, decoded, psoDoc.text, psoDoc.text, isPlainText = false)
                }
            } else {
                val decoded = decodeXmlBytes(bytes)
                val looksXml = isProbablyXmlText(decoded.text)
                val allowedPlain = AppHelpers.isPlainTextName(name) && AppHelpers.isProbablyPlainText(decoded.text)
                if (!looksXml && !allowedPlain) {
                    throw IllegalStateException("File ini bukan file teks, XML, atau PSO yang dapat diedit.")
                }
                val isPlainText = !looksXml
                onUi {
                    progress = null
                    activePsoDoc = null
                    xmlEditor = XmlEditorState(entry, stagedPath, name, path, false, decoded, decoded.text, decoded.text, isPlainText = isPlainText)
                }
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal membuka editor teks", "Failed to open editor"), e))
            }
        }
    }
}

private var activePsoDoc: Pso.Document? = null

internal fun RpfEditorController.formatXmlEditor() {
    val st = xmlEditor ?: return
    if (st.isPlainText) return
    try {
        val formatted = formatXmlText(st.text)
        xmlEditor = st.copy(text = formatted)
        toast("XML dirapikan.", "XML formatted.")
    } catch (e: Throwable) {
        toastRaw(AppHelpers.describeError(tr(isEnglish, "Format gagal", "Format failed"), e))
    }
}

internal fun RpfEditorController.checkXmlEditor() {
    val st = xmlEditor ?: return
    if (st.isPlainText) {
        toast("Mode teks biasa (tanpa validasi XML).", "Plain text mode (no XML validation).")
        return
    }
    val err = validateXmlWithPullParser(st.text)
    if (err == null) toast("XML valid.", "XML is valid.")
    else activeDialog = AppDialog.InfoMessage(tr(isEnglish, "Kesalahan XML", "XML Error"), err)
}

internal fun RpfEditorController.saveXmlEditor() {
    val st = xmlEditor ?: return
    if (!st.isPlainText) {
        val err = validateXmlWithPullParser(st.text)
        if (err != null) {
            activeDialog = AppDialog.InfoMessage(tr(isEnglish, "Validasi XML Gagal", "XML Validation Failed"), err)
            return
        }
    }
    val saveLabel = if (st.isPlainText) tr(isEnglish, "Menyimpan file teks…", "Saving text file…")
    else tr(isEnglish, "Menyimpan XML…", "Saving XML…")
    progress = ProgressState(saveLabel, st.title)
    worker.execute {
        try {
            val outBytes = if (st.isPso && activePsoDoc != null) {
                Pso.applyEdits(activePsoDoc!!, st.text)
            } else {
                encodeXmlText(st.decoded, st.text)
            }
            val stagedFile = File(cacheDir, "xml_edit_${System.nanoTime()}_${AppHelpers.cleanFileName(st.title)}")
            stagedFile.writeBytes(outBytes)
            onUi {
                progress = null
                if (st.stagedPath != null) {
                    stagedAdditions[st.stagedPath]?.delete()
                    stagedAdditions[st.stagedPath] = stagedFile
                } else if (st.entry != null) {
                    stagedDeletions.remove(st.entry.displayPath)
                    stagedReplacements[st.entry.displayPath]?.delete()
                    stagedReplacements[st.entry.displayPath] = stagedFile
                }
                xmlEditor = st.copy(originalText = st.text)
                versionTick++
                if (st.isPlainText) toast("Perubahan file disiapkan.", "File changes staged.")
                else toast("Perubahan XML disiapkan.", "XML changes staged.")
                maybeAutoSave()
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal menyimpan file", "Failed to save file"), e))
            }
        }
    }
}

internal fun RpfEditorController.closeXmlEditor(force: Boolean = false) {
    val st = xmlEditor ?: return
    if (!force && st.isDirty) {
        activeDialog = AppDialog.ConfirmCloseXml(st)
        return
    }
    activePsoDoc = null
    xmlEditor = null
}

// ---------- YTD EDITOR ----------

internal fun RpfEditorController.openStandaloneYtd(uri: Uri) {
    if (blockedByAutoRebuild()) return
    try {
        contentResolver.takePersistableUriPermission(
            uri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    } catch (_: Throwable) {
        // Non-persistable provider; direct write may still work during current session
    }
    val name = queryName(uri)
    progress = ProgressState(tr(isEnglish, "Membuka YTD…", "Opening YTD…"), name)
    worker.execute {
        try {
            val bytes = (contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("File YTD tidak dapat dibuka.")).use {
                AppHelpers.readCapped(it, 256 * 1024 * 1024)
            }
            val doc = YtdFile.parse(bytes)
            val thumbs = decodeYtdThumbs(doc, 40)
            onUi {
                progress = null
                clearYtdSelection()
                synchronized(ytdThumbPending) { ytdThumbPending.clear() }
                ytdEditor = YtdEditorState(
                    entry = null, stagedPath = null, standaloneName = name, standaloneUri = uri,
                    title = name, path = tr(isEnglish, "YTD Mandiri (Luar RPF)", "Standalone YTD"),
                    doc = doc, dirty = false, inPlaceIndex = -1, thumbs = thumbs
                )
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal membuka YTD", "Failed to open YTD"), e))
            }
        }
    }
}

internal fun RpfEditorController.openYtdEditor(entry: Rpf7Entry?, stagedPath: String?,
                                              linked: ModelYtdReturnTarget? = null) {
    if (blockedByAutoRebuild() || (linked != null && progress != null)) return
    modelYtdReturn = linked
    val name = entry?.name ?: stagedPath?.substringAfterLast('/') ?: return
    val path = entry?.displayPath ?: stagedPath ?: return
    progress = ProgressState(tr(isEnglish, "Membuka YTD…", "Opening YTD…"), name)
    worker.execute {
        try {
            val bytes = when {
                stagedPath != null -> (stagedAdditions[stagedPath] ?: throw IllegalStateException("File tidak ditemukan.")).readBytes()
                entry != null -> {
                    val rep = stagedReplacements[entry.displayPath]
                    if (rep != null && rep.isFile) rep.readBytes() else extractEntryBytes(entry)
                }
                else -> throw IllegalStateException("Sumber tidak valid.")
            }
            val doc = YtdFile.parse(bytes)
            val thumbs = decodeYtdThumbs(doc, 40)
            val filter = ModelYtdLink.suggestedFilter(linked?.requestedTexture, doc.textures.map { it.name })
            onUi {
                progress = null
                clearYtdSelection()
                synchronized(ytdThumbPending) { ytdThumbPending.clear() }
                ytdEditor = YtdEditorState(
                    entry = entry, stagedPath = stagedPath, standaloneName = null,
                    title = name, path = path,
                    doc = doc, dirty = false, inPlaceIndex = -1, thumbs = thumbs,
                    searchQuery = filter
                )
                if (!linked?.requestedTexture.isNullOrBlank() && filter.isEmpty()) {
                    toast("Tekstur bagian tidak ada di YTD pendamping ini. Daftar lengkap ditampilkan.",
                        "Part texture is not in this companion YTD. Showing the full list.")
                }
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal membuka YTD", "Failed to open YTD"), e))
                if (linked != null && modelYtdReturn == linked) resumeLinkedModel()
            }
        }
    }
}

private fun decodeYtdThumbs(doc: YtdFile, limit: Int): Map<Int, Bitmap?> {
    val map = mutableMapOf<Int, Bitmap?>()
    val count = minOf(doc.textures.size, limit)
    for (i in 0 until count) {
        val tex = doc.textures[i]
        map[i] = try {
            val (tw, th, px) = TexCodec.decodeThumbnail(tex.format, tex.width, tex.height, tex.levels, tex.dataSlice(), 96)
            Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) { null }
    }
    return map
}

internal fun RpfEditorController.loadMoreYtdThumbs() {
    val st = ytdEditor ?: return
    val newLimit = st.visibleLimit + 40
    worker.execute {
        val extra = mutableMapOf<Int, Bitmap?>()
        val end = minOf(st.doc.textures.size, newLimit)
        for (i in 0 until end) {
            if (i in st.thumbs) continue
            val tex = st.doc.textures[i]
            extra[i] = try {
                val (tw, th, px) = TexCodec.decodeThumbnail(tex.format, tex.width, tex.height, tex.levels, tex.dataSlice(), 96)
                Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
            } catch (_: Throwable) { null }
        }
        onUi {
            ytdEditor?.let { cur ->
                ytdEditor = cur.copy(visibleLimit = newLimit, thumbs = cur.thumbs + extra)
            }
        }
    }
}

private val ytdThumbPending = mutableSetOf<Int>()

internal fun RpfEditorController.ensureYtdThumb(index: Int) {
    val st = ytdEditor ?: return
    if (index in st.thumbs) return
    val tex = st.doc.textures.getOrNull(index) ?: return
    synchronized(ytdThumbPending) {
        if (!ytdThumbPending.add(index)) return
    }
    previewExecutor.execute {
        val bmp = try {
            val (tw, th, px) = TexCodec.decodeThumbnail(tex.format, tex.width, tex.height, tex.levels, tex.dataSlice(), 96)
            Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) { null }
        onUi {
            synchronized(ytdThumbPending) { ytdThumbPending.remove(index) }
            ytdEditor?.let { cur ->
                if (cur.doc === st.doc) {
                    ytdEditor = cur.copy(thumbs = cur.thumbs + (index to bmp))
                }
            }
        }
    }
}

internal fun RpfEditorController.decodeYtdFullPreview(index: Int, onResult: (Bitmap?) -> Unit) {
    val st = ytdEditor ?: return
    val tex = st.doc.textures.getOrNull(index) ?: run { onResult(null); return }
    previewExecutor.execute {
        val bmp = try {
            val (tw, th, px) = TexCodec.decodeThumbnail(tex.format, tex.width, tex.height, tex.levels, tex.dataSlice(), 512)
            Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) { null }
        onUi { onResult(bmp) }
    }
}

internal fun RpfEditorController.extractTextureToUri(index: Int, asPng: Boolean, destUri: Uri) {
    val st = ytdEditor ?: return
    val tex = st.doc.textures.getOrNull(index) ?: return
    progress = ProgressState(tr(isEnglish, "Mengekstrak tekstur…", "Extracting texture…"), tex.name)
    worker.execute {
        try {
            val out = contentResolver.openOutputStream(destUri, "wt")
                ?: throw IllegalStateException("File tujuan tidak dapat dibuat.")
            out.use { dst ->
                if (asPng) {
                    val pixels = TexCodec.decodeMip0(tex.format, tex.width, tex.height, tex.dataSlice())
                    val bmp = Bitmap.createBitmap(pixels, tex.width, tex.height, Bitmap.Config.ARGB_8888)
                    try {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, dst)
                    } finally { bmp.recycle() }
                } else {
                    dst.write(Dds.write(tex))
                }
            }
            onUi {
                progress = null
                toast("Tekstur diekstrak: ${tex.name}", "Texture extracted: ${tex.name}")
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal ekstrak tekstur", "Texture extract failed"), e))
            }
        }
    }
}

internal fun RpfEditorController.deleteSelectedYtdTextures() {
    val st = ytdEditor ?: return
    val indices = selectedYtdIndices.filter { it in st.doc.textures.indices }.sortedDescending()
    if (indices.isEmpty()) return
    for (idx in indices) {
        st.doc.textures.removeAt(idx)
    }
    st.thumbs.values.forEach { it?.recycle() }
    synchronized(ytdThumbPending) { ytdThumbPending.clear() }
    clearYtdSelection()
    ytdEditor = st.copy(
        dirty = true,
        inPlaceIndex = -1,
        thumbs = emptyMap(),
        docVersion = st.docVersion + 1
    )
    toast("${indices.size} tekstur dihapus.", "${indices.size} textures deleted.")
}

internal fun RpfEditorController.extractSelectedTexturesToTree(asPng: Boolean, treeUri: Uri) {
    val st = ytdEditor ?: return
    val targets = selectedYtdIndices.filter { it in st.doc.textures.indices }.sorted()
    if (targets.isEmpty()) return
    progress = ProgressState(
        if (asPng) tr(isEnglish, "Mengekspor PNG…", "Exporting PNG…") else tr(isEnglish, "Mengekspor DDS…", "Exporting DDS…"),
        "", 0, targets.size
    )
    worker.execute {
        var okCount = 0
        var failCount = 0
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
        val ext = if (asPng) "png" else "dds"
        val mime = if (asPng) "image/png" else "application/octet-stream"
        val usedNames = mutableSetOf<String>()
        for ((i, texIdx) in targets.withIndex()) {
            val tex = st.doc.textures.getOrNull(texIdx) ?: continue
            var base = AppHelpers.cleanFileName(tex.name).ifBlank { "tex_$texIdx" }
            var outName = "$base.$ext"
            if (!usedNames.add(outName.lowercase(Locale.US))) {
                outName = "${base}_$texIdx.$ext"
                usedNames.add(outName.lowercase(Locale.US))
            }
            onUi {
                progress = ProgressState(
                    if (asPng) tr(isEnglish, "Mengekspor PNG…", "Exporting PNG…") else tr(isEnglish, "Mengekspor DDS…", "Exporting DDS…"),
                    outName, i + 1, targets.size
                )
            }
            try {
                val docUri = DocumentsContract.createDocument(contentResolver, rootUri, mime, outName)
                    ?: throw IllegalStateException("Gagal membuat $outName")
                val out = contentResolver.openOutputStream(docUri, "wt")
                    ?: throw IllegalStateException("Tidak dapat menulis $outName")
                out.use { dst ->
                    if (asPng) {
                        val pixels = TexCodec.decodeMip0(tex.format, tex.width, tex.height, tex.dataSlice())
                        val bmp = Bitmap.createBitmap(pixels, tex.width, tex.height, Bitmap.Config.ARGB_8888)
                        try {
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, dst)
                        } finally { bmp.recycle() }
                    } else {
                        dst.write(Dds.write(tex))
                    }
                }
                okCount++
            } catch (_: Throwable) {
                failCount++
            }
        }
        onUi {
            progress = null
            clearYtdSelection()
            if (failCount == 0) toast("$okCount tekstur diekspor.", "$okCount textures exported.")
            else toast("$okCount diekspor, $failCount gagal.", "$okCount exported, $failCount failed.")
        }
    }
}

private fun RpfEditorController.readTextureSource(
    uri: Uri,
    targetFormat: TexFormat?,
    sameDims: Triple<Int, Int, Int>? = null
): DdsTexture {
    val magic = ByteArray(4)
    var magicRead = 0
    (contentResolver.openInputStream(uri) ?: throw IllegalStateException("File sumber tidak dapat dibuka.")).use { input ->
        while (magicRead < 4) {
            val n = input.read(magic, magicRead, 4 - magicRead)
            if (n < 0) break
            magicRead += n
        }
    }
    val isDds = magicRead >= 4 && magic[0] == 'D'.code.toByte() && magic[1] == 'D'.code.toByte() &&
        magic[2] == 'S'.code.toByte() && magic[3] == ' '.code.toByte()
    if (isDds) {
        val bytes = (contentResolver.openInputStream(uri) ?: throw IllegalStateException("File sumber tidak dapat dibuka.")).use {
            AppHelpers.readCapped(it, 256 * 1024 * 1024)
        }
        return Dds.parse(bytes)
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    (contentResolver.openInputStream(uri) ?: throw IllegalStateException("File sumber tidak dapat dibuka.")).use {
        BitmapFactory.decodeStream(it, null, bounds)
    }
    require(bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384) {
        "File bukan DDS atau gambar valid (${bounds.outWidth}x${bounds.outHeight})."
    }
    require(bounds.outWidth.toLong() * bounds.outHeight <= 64_000_000L) {
        "Gambar terlalu besar (${bounds.outWidth}x${bounds.outHeight})."
    }
    val bitmap = (contentResolver.openInputStream(uri) ?: throw IllegalStateException("File sumber tidak dapat dibuka.")).use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
    } ?: throw IllegalArgumentException("Gagal membaca gambar.")
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    try {
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    } finally { bitmap.recycle() }
    val format = targetFormat ?: if (pixels.any { (it ushr 24) < 255 }) TexFormat.DXT5 else TexFormat.DXT1
    require(TexCodec.canEncode(format)) { "Encode ke ${format.label} belum didukung." }
    val levels = if (sameDims != null && width == sameDims.first && height == sameDims.second) sameDims.third
    else TexFormat.fullMipCount(width, height)
    val data = TexCodec.encodeChain(format, width, height, levels, pixels)
    return DdsTexture(format, width, height, 1, levels, data)
}

internal fun RpfEditorController.applyTextureReplace(index: Int, uri: Uri) {
    val st = ytdEditor ?: return
    val tex = st.doc.textures.getOrNull(index) ?: return
    progress = ProgressState(tr(isEnglish, "Mengganti tekstur…", "Replacing texture…"), tex.name)
    worker.execute {
        try {
            val androidOpaque = YtdConvert.isAndroidOpaque(tex.format)
            val astcTarget = YtdConvert.isAstc(tex.format)
            val readTarget = when {
                !pcConvertEnabled -> null
                astcTarget -> tex.format
                androidOpaque -> TexFormat.A8R8G8B8
                else -> tex.format
            }
            var source = readTextureSource(uri, readTarget, Triple(tex.width, tex.height, tex.levels))
            var converted = false
            if (pcConvertEnabled && androidOpaque && YtdConvert.isPcDecodable(source.format)) {
                source = (if (astcTarget) {
                    YtdConvert.convertTextureToAstc(source, tex.format, Triple(tex.width, tex.height, tex.levels))
                } else {
                    YtdConvert.convertTextureToAndroid(source)
                }) ?: throw IllegalArgumentException("Tekstur PC tidak dapat dikonversi.")
                converted = true
            }
            val sameSize = source.width == tex.width && source.height == tex.height &&
                source.format == tex.format && source.levels == tex.levels && source.data.size == tex.dataSize
            if (source.width != tex.width || source.height != tex.height || source.format != tex.format) {
                tex.stride = 0
            }
            tex.width = source.width
            tex.height = source.height
            tex.depth = source.depth
            if (source.format != tex.format) {
                tex.format = source.format
                tex.formatCode = source.format.code
            }
            tex.levels = source.levels
            tex.data = source.data
            val thumb = try {
                val (tw, th, px) = TexCodec.decodeThumbnail(tex.format, tex.width, tex.height, tex.levels, tex.dataSlice(), 96)
                Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
            } catch (_: Throwable) { null }
            onUi {
                progress = null
                ytdEditor?.let { cur ->
                    val newInPlace = if (!cur.dirty && sameSize) index else -1
                    ytdEditor = cur.copy(
                        dirty = true,
                        inPlaceIndex = newInPlace,
                        thumbs = cur.thumbs + (index to thumb),
                        docVersion = cur.docVersion + 1
                    )
                }
                toast(
                    if (converted) "Tekstur diganti (PC→Android)." else "Tekstur diganti.",
                    if (converted) "Texture replaced (PC→Android)." else "Texture replaced."
                )
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal ganti tekstur", "Replace texture failed"), e))
            }
        }
    }
}

internal fun RpfEditorController.applyTextureAdd(rawName: String, uri: Uri) {
    val st = ytdEditor ?: return
    val name = rawName.trim().lowercase(Locale.US)
    if (!Regex("[a-z0-9_+-]+").matches(name)) {
        toast("Nama hanya boleh huruf kecil, angka, _, +, -.", "Use lowercase letters, digits, _, +, -.")
        return
    }
    progress = ProgressState(tr(isEnglish, "Menambah tekstur…", "Adding texture…"), name)
    worker.execute {
        try {
            val dictAstc = st.doc.textures.firstOrNull { YtdConvert.isAstc(it.format) }?.format
            val dictOpaque = st.doc.textures.any { YtdConvert.isAndroidOpaque(it.format) }
            var source = readTextureSource(uri, if (pcConvertEnabled) dictAstc else null)
            if (pcConvertEnabled && dictOpaque && YtdConvert.isPcDecodable(source.format)) {
                source = (if (dictAstc != null) YtdConvert.convertTextureToAstc(source, dictAstc)
                else YtdConvert.convertTextureToAndroid(source))
                    ?: throw IllegalArgumentException("Tekstur PC tidak dapat dikonversi.")
            }
            val existingIdx = st.doc.textures.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            val targetIdx: Int
            if (existingIdx >= 0) {
                val ex = st.doc.textures[existingIdx]
                ex.width = source.width; ex.height = source.height; ex.depth = source.depth
                ex.format = source.format; ex.formatCode = source.format.code
                ex.levels = source.levels; ex.data = source.data; ex.stride = 0
                targetIdx = existingIdx
            } else {
                val tpl = st.doc.textures.firstOrNull()?.template?.copyOf() ?: YtdFile.defaultTextureTemplate()
                st.doc.textures.add(YtdTexture(name, source.width, source.height, source.depth, source.format, source.levels, source.data, tpl))
                targetIdx = st.doc.textures.lastIndex
            }
            val tex = st.doc.textures[targetIdx]
            val thumb = try {
                val (tw, th, px) = TexCodec.decodeThumbnail(tex.format, tex.width, tex.height, tex.levels, tex.dataSlice(), 96)
                Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888)
            } catch (_: Throwable) { null }
            onUi {
                progress = null
                ytdEditor?.let { cur ->
                    ytdEditor = cur.copy(
                        dirty = true,
                        inPlaceIndex = -1,
                        thumbs = cur.thumbs + (targetIdx to thumb),
                        docVersion = cur.docVersion + 1
                    )
                }
                toast("Tekstur ditambahkan: $name", "Texture added: $name")
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal tambah tekstur", "Add texture failed"), e))
            }
        }
    }
}

internal fun RpfEditorController.saveYtdEditor() {
    val current = ytdEditor ?: return
    val linked = modelYtdReturn
    val st = if (linked != null) {
        if (blockedByAutoRebuild() || progress != null) return
        val fresh = linked.resolvePair(archive?.entries.orEmpty())
        if (linked.rebuildFailed || current.path != linked.ytdPath || fresh == null ||
            !linked.matchesContext(selectedUri?.toString(), modelArchiveChain()) || linkedPathChanging(linked)) {
            toast("Target YTD berubah atau auto-rebuild gagal. Simpan diblokir.",
                "YTD target changed or auto-rebuild failed. Save blocked.")
            return
        }
        current.copy(entry = fresh)
    } else current
    val standaloneUri = st.standaloneUri
    if (st.standaloneName != null && standaloneUri == null) {
        toast("Gunakan Export YTD untuk file standalone.", "Use Export YTD for standalone files.")
        return
    }
    progress = ProgressState(tr(isEnglish, "Menyimpan YTD…", "Saving YTD…"), st.title)
    worker.execute {
        val temp = File(cacheDir, "ytd_edit_${System.nanoTime()}_${AppHelpers.cleanFileName(st.title)}")
        try {
            val bytes = if (st.inPlaceIndex >= 0) {
                st.doc.buildInPlaceReplace(st.inPlaceIndex, st.doc.textures[st.inPlaceIndex].data) ?: st.doc.build()
            } else {
                st.doc.build()
            }
            temp.writeBytes(bytes)
            YtdFile.verifyFile(temp)
            if (standaloneUri != null) {
                require(com.gusndem.gta5tools.SafeUriWriter.verifyRsc7FileHeader(temp)) {
                    "Header RSC7 tidak valid."
                }
                com.gusndem.gta5tools.SafeUriWriter.writeFileInPlaceVerified(
                    resolver = contentResolver,
                    targetUri = standaloneUri,
                    sourceFile = temp,
                    expectedSize = temp.length()
                )
                temp.delete()
                onUi {
                    progress = null
                    ytdEditor = st.copy(dirty = false, inPlaceIndex = -1)
                    toast("YTD mandiri tersimpan ke file asli.", "Standalone YTD saved directly.")
                }
                return@execute
            }
            onUi {
                progress = null
                if (st.stagedPath != null) {
                    stagedAdditions[st.stagedPath]?.delete()
                    stagedAdditions[st.stagedPath] = temp
                } else if (st.entry != null) {
                    stagedDeletions.remove(st.entry.displayPath)
                    stagedReplacements[st.entry.displayPath]?.delete()
                    stagedReplacements[st.entry.displayPath] = temp
                }
                ytdEditor = st.copy(dirty = false, inPlaceIndex = -1)
                versionTick++
                toast("YTD tersimpan (terverifikasi).", "YTD saved (verified).")
                maybeAutoSave()
            }
        } catch (e: Throwable) {
            temp.delete()
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal menyimpan YTD", "Failed to save YTD"), e))
            }
        }
    }
}

internal fun RpfEditorController.exportYtdToFile(targetTemplateUri: Uri?, onReadyToSave: (File) -> Unit) {
    val st = ytdEditor ?: return
    progress = ProgressState(tr(isEnglish, "Menyiapkan YTD…", "Preparing YTD…"), st.title)
    worker.execute {
        val temp = File(cacheDir, "ytd_export_${System.nanoTime()}.ytd")
        try {
            val rawBytes = st.doc.build()
            val outBytes = if (targetTemplateUri != null) {
                val targetBytes = (contentResolver.openInputStream(targetTemplateUri)
                    ?: throw IllegalStateException("File target YTD tidak dapat dibuka.")).use {
                    AppHelpers.readCapped(it, 256 * 1024 * 1024)
                }
                YtdConvert.convertIfNeeded(rawBytes, targetBytes)?.bytes ?: rawBytes
            } else rawBytes
            temp.writeBytes(outBytes)
            onUi {
                progress = null
                pendingExportYtdFile = temp
                onReadyToSave(temp)
            }
        } catch (e: Throwable) {
            temp.delete()
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal menyiapkan YTD", "Failed to prepare YTD"), e))
            }
        }
    }
}

internal fun RpfEditorController.finishExportYtd(destUri: Uri) {
    val src = pendingExportYtdFile ?: return
    pendingExportYtdFile = null
    progress = ProgressState(tr(isEnglish, "Menyimpan YTD…", "Saving YTD…"))
    worker.execute {
        try {
            require(com.gusndem.gta5tools.SafeUriWriter.verifyRsc7FileHeader(src)) {
                tr(isEnglish, "Header RSC7 YTD tidak valid sebelum export.", "Invalid RSC7 YTD header before export.")
            }
            com.gusndem.gta5tools.SafeUriWriter.writeFileInPlaceVerified(
                resolver = contentResolver,
                targetUri = destUri,
                sourceFile = src,
                expectedSize = src.length()
            )
            onUi {
                progress = null
                // Export is not a save to the linked RPF. Keep the dirty flag
                // so the existing discard confirmation remains accurate.
                if (modelYtdReturn == null) ytdEditor?.let { ytdEditor = it.copy(dirty = false) }
                toast("YTD berhasil diexport.", "YTD exported.")
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Export YTD gagal", "YTD export failed"), e))
            }
        } finally {
            src.delete()
        }
    }
}

internal fun RpfEditorController.closeYtdEditor(force: Boolean = false) {
    val st = ytdEditor ?: return
    if (modelYtdReturn != null) {
        if (blockedByAutoRebuild()) return
        if (progress != null) {
            toast("Tunggu proses YTD selesai.", "Wait for the YTD operation to finish.")
            return
        }
    }
    if (!force && st.dirty) {
        activeDialog = AppDialog.ConfirmCloseYtd(st)
        return
    }
    clearYtdSelection()
    synchronized(ytdThumbPending) { ytdThumbPending.clear() }
    st.thumbs.values.forEach { it?.recycle() }
    ytdEditor = null
    resumeLinkedModel()
}

// ---------- CONVERT PED -> DLC ----------

internal fun RpfEditorController.handlePickedConvertFiles(uris: List<Uri>) {
    if (uris.isEmpty()) return
    progress = ProgressState(tr(isEnglish, "Menyiapkan file ped…", "Preparing ped files…"), "", 0, uris.size)
    worker.execute {
        val accepted = linkedMapOf<String, File>()
        val acceptedNames = linkedMapOf<String, String>()
        val rejected = mutableListOf<String>()
        for ((idx, uri) in uris.withIndex()) {
            val name = AppHelpers.cleanFileName(queryName(uri))
            onUi { progress = ProgressState(tr(isEnglish, "Menyiapkan file ped…", "Preparing ped files…"), name, idx + 1, uris.size) }
            val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext !in setOf("ydd", "ytd", "ymt", "yft")) {
                rejected.add("$name: bukan .ydd/.ytd/.ymt/.yft")
                continue
            }
            if (ext in accepted) {
                rejected.add("$name: .$ext sudah dipilih")
                continue
            }
            var staged: File? = null
            try {
                staged = copyUriToCache(uri, name, "convert_")
                val magic = ByteArray(4)
                val read = FileInputStream(staged).use { it.read(magic) }
                if (read != 4 || !magic.contentEquals(byteArrayOf(0x52, 0x53, 0x43, 0x37))) {
                    rejected.add("$name: bukan RSC7 valid")
                    staged.delete()
                    continue
                }
                accepted[ext] = staged
                acceptedNames[ext] = name
            } catch (e: Throwable) {
                staged?.delete()
                rejected.add(AppHelpers.describeError(name, e))
            }
        }
        onUi {
            progress = null
            if (accepted.isEmpty()) {
                toastRaw(rejected.firstOrNull() ?: tr(isEnglish, "Tidak ada file ped valid.", "No valid ped files."))
                return@onUi
            }
            convertFiles.values.forEach { it.delete() }
            convertFiles.clear()
            convertFiles.putAll(accepted)
            convertOriginalNames.clear()
            convertOriginalNames.putAll(acceptedNames)
            val stem = (acceptedNames["ydd"] ?: acceptedNames.values.first()).substringBeforeLast('.')
            convertPedName = AppHelpers.sanitizePedName(stem)
            if (rejected.isNotEmpty()) toastRaw(rejected.joinToString("\n"))
        }
    }
}

internal fun RpfEditorController.validConvertPedNameOrToast(): String? {
    if ("ydd" !in convertFiles || "ytd" !in convertFiles) {
        toast("Wajib pilih .ydd dan .ytd terlebih dahulu.", "Please select both .ydd and .ytd files.")
        return null
    }
    val name = AppHelpers.sanitizePedName(convertPedName)
    if (!name.matches(Regex("[a-z][a-z0-9_]*"))) {
        toast("Nama ped harus diawali huruf kecil (a-z, 0-9, _).", "Ped name must start with a lowercase letter.")
        return null
    }
    return name
}

private fun RpfEditorController.buildConvertDlcFile(name: String): File {
    val stamp = System.nanoTime()
    val inner = File(cacheDir, "convert_${stamp}_$name.rpf")
    val contentFile = File(cacheDir, "convert_${stamp}_content.xml")
    val setupFile = File(cacheDir, "convert_${stamp}_setup2.xml")
    val metaFile = File(cacheDir, "convert_${stamp}_peds.meta")
    val outer = File(cacheDir, "convert_${stamp}_dlc.rpf")
    try {
        val innerFiles = linkedMapOf<String, File>()
        for (ext in listOf("ydd", "yft", "ymt", "ytd")) {
            convertFiles[ext]?.let { innerFiles["$name.$ext"] = it }
        }
        ParcelFileDescriptor.open(inner, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE).use {
            Rpf7Writer.create(it, innerFiles)
        }
        contentFile.writeText(AppHelpers.convertContentXml(name))
        setupFile.writeText(AppHelpers.convertSetup2Xml(name))
        metaFile.writeText(AppHelpers.convertPedsMeta(name, convertFemale))
        ParcelFileDescriptor.open(outer, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE).use {
            Rpf7Writer.create(
                it,
                linkedMapOf(
                    "android/models/cdimages/$name.rpf" to inner,
                    "common/data/peds.meta" to metaFile,
                    "content.xml" to contentFile,
                    "setup2.xml" to setupFile
                )
            )
        }
        val outerParsed = ParcelFileDescriptor.open(outer, ParcelFileDescriptor.MODE_READ_ONLY).use { Rpf7Archive.parse(it, outer.length()) }
        val outerPaths = outerParsed.entries.map { it.displayPath }.toSet()
        require("content.xml" in outerPaths && "setup2.xml" in outerPaths && "common/data/peds.meta" in outerPaths && "android/models/cdimages/$name.rpf" in outerPaths) {
            "Struktur dlc.rpf tidak lengkap."
        }
        return outer
    } catch (e: Throwable) {
        outer.delete()
        throw e
    } finally {
        inner.delete()
        contentFile.delete()
        setupFile.delete()
        metaFile.delete()
    }
}

internal fun RpfEditorController.saveConvertDlcToUri(uri: Uri) {
    val name = validConvertPedNameOrToast() ?: return
    progress = ProgressState(tr(isEnglish, "Membuat dlc.rpf…", "Building dlc.rpf…"), "$name/dlc.rpf")
    worker.execute {
        var built: File? = null
        try {
            built = buildConvertDlcFile(name)
            val out = contentResolver.openOutputStream(uri, "wt")
                ?: throw IllegalStateException("File tujuan tidak dapat dibuat.")
            out.use { dst ->
                built.inputStream().buffered(512 * 1024).use { it.copyTo(dst, 512 * 1024) }
            }
            val size = built.length()
            onUi {
                progress = null
                activeDialog = AppDialog.ConvertResult(
                    name,
                    tr(
                        isEnglish,
                        "Tersimpan (${AppHelpers.formatSize(size)}). Letakkan di folder dlcpacks/$name/.",
                        "Saved (${AppHelpers.formatSize(size)}). Place it inside dlcpacks/$name/."
                    )
                )
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Konversi gagal", "Convert failed"), e))
            }
        } finally { built?.delete() }
    }
}

internal fun RpfEditorController.saveConvertDlcToTree(treeUri: Uri) {
    val name = validConvertPedNameOrToast() ?: return
    progress = ProgressState(tr(isEnglish, "Membuat dlc.rpf…", "Building dlc.rpf…"), "dlcpacks/$name/dlc.rpf")
    worker.execute {
        var built: File? = null
        try {
            built = buildConvertDlcFile(name)
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
            val childDirUri = findChildDoc(treeUri, rootId, name)
                ?: DocumentsContract.createDocument(contentResolver, rootUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
                ?: throw IllegalStateException("Gagal membuat folder $name.")
            val dirId = DocumentsContract.getDocumentId(childDirUri)
            val existingDlc = findChildDoc(treeUri, dirId, "dlc.rpf")
            val dlcUri = existingDlc ?: DocumentsContract.createDocument(contentResolver, childDirUri, "application/octet-stream", "dlc.rpf")
                ?: throw IllegalStateException("Gagal membuat dlc.rpf.")
            val out = contentResolver.openOutputStream(dlcUri, "wt")
                ?: throw IllegalStateException("Gagal menulis dlc.rpf.")
            out.use { dst ->
                built.inputStream().buffered(512 * 1024).use { it.copyTo(dst, 512 * 1024) }
            }
            val size = built.length()
            onUi {
                progress = null
                activeDialog = AppDialog.ConvertResult(
                    name,
                    tr(
                        isEnglish,
                        "Tersimpan di dlcpacks/$name/dlc.rpf (${AppHelpers.formatSize(size)}).",
                        "Saved to dlcpacks/$name/dlc.rpf (${AppHelpers.formatSize(size)})."
                    )
                )
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Konversi gagal", "Convert failed"), e))
            }
        } finally { built?.delete() }
    }
}

private fun RpfEditorController.findChildDoc(treeUri: Uri, parentDocId: String, name: String): Uri? {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
        while (c.moveToNext()) {
            if (c.getString(1).equals(name, ignoreCase = true)) {
                return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
            }
        }
    }
    return null
}

// ---------- 3D EDITOR & MODEL VIEWER ----------

internal fun RpfEditorController.autoDescendToVehiclesOrRefresh() {
    val parsed = archive
    if (parsed != null) {
        val vehRpf = parsed.entries.firstOrNull {
            it.kind == RpfEntryKind.BINARY && it.name.equals("vehicles.rpf", ignoreCase = true)
        }
        val hasDirectModels = parsed.entries.any {
            it.kind == RpfEntryKind.RESOURCE && ModelFileKind.fromName(it.name) != null
        }
        if (!hasDirectModels && vehRpf != null) {
            openNestedArchive(vehRpf)
            return
        }
    }
    refreshEditor3dList()
}

internal fun RpfEditorController.refreshEditor3dList() {
    editor3dParts.clear()
    val parsed = archive
    if (parsed == null) {
        editor3dSubtitle = tr(isEnglish, "Buka RPF atau model lepas.", "Open an RPF or loose model.")
        return
    }
    val models = parsed.entries.filter {
        it.kind == RpfEntryKind.RESOURCE && ModelFileKind.fromName(it.name) != null
    }.sortedBy { it.name.lowercase(Locale.US) }
    val ytds = parsed.entries.filter {
        it.kind == RpfEntryKind.RESOURCE && it.name.endsWith(".ytd", true)
    }.sortedBy { it.name.lowercase(Locale.US) }
    val rpfs = parsed.entries.filter {
        it.kind == RpfEntryKind.BINARY && it.name.endsWith(".rpf", true)
    }.sortedBy { it.name.lowercase(Locale.US) }

    editor3dSubtitle = "${archiveDisplayName} • ${models.size} model • ${ytds.size} YTD"
    for (e in models) {
        val ext = e.name.substringAfterLast('.').uppercase(Locale.US)
        editor3dParts.add(Editor3dPart(e.name, AppHelpers.formatSize(e.displaySize), e, ext, "VIEW"))
    }
    for (e in ytds) {
        editor3dParts.add(Editor3dPart(e.name, AppHelpers.formatSize(e.displaySize), e, "YTD", "YTD"))
    }
    for (e in rpfs) {
        editor3dParts.add(Editor3dPart(e.name, AppHelpers.formatSize(e.displaySize), e, "RPF", "OPEN", isNested = true))
    }
}

internal fun RpfEditorController.openModelViewer(entry: Rpf7Entry) {
    if (blockedByAutoRebuild() || progress != null) return
    val kind = ModelFileKind.fromName(entry.name) ?: return toast(
        "Format model tidak didukung.", "Unsupported model format.")
    if (entry.kind != RpfEntryKind.RESOURCE) return toast(
        "File bukan resource RSC7.", "Entry is not an RSC7 resource.")
    if (entry.encrypted) {
        toast("Entry terenkripsi belum didukung.", "Encrypted entries are not supported yet.")
        return
    }
    if (isEntryDeleted(entry.displayPath)) {
        toast("File ditandai hapus.", "File is marked for deletion.")
        return
    }
    val archiveSnap = archive
    val nestedSource = currentArchiveFile
    val topUri = selectedUri
    val stagedModel = stagedReplacements[entry.displayPath]
    val sourceVersion = versionTick
    val sourcePaths = archiveStack.mapNotNull { it.parentEntry?.displayPath } + entry.displayPath
    val cleanSource = !anyStagedChangesInChain() && sourcePaths.size == archiveStack.size + 1
    val base = entry.name.substringBeforeLast('.')
    val pairNames = ModelPreviewInput.pairedYtdNames(entry.name)
    val pairEntry = archiveSnap?.entries?.firstOrNull { e ->
        e.kind == RpfEntryKind.RESOURCE && !e.encrypted && e.path == entry.path &&
            pairNames.any { it.equals(e.name, ignoreCase = true) }
    }
    val levelSnaps = archiveStack.map { Triple(it.archive, it.sourceFile, LinkedHashMap(it.stagedReplacements)) }
    val currentStaged = LinkedHashMap(stagedReplacements)

    fun readEntryFrom(source: File?, e: Rpf7Entry, staged: File?,
                      limit: Long = 256L * 1024 * 1024): ByteArray {
        require(limit > 0) { "Preview size limit reached." }
        if (staged != null && staged.isFile) {
            require(staged.length() <= limit) { "File exceeds preview size limit." }
            return staged.readBytes()
        }
        val storedLength = if (e.kind == RpfEntryKind.BINARY && e.storedSize == 0L) e.uncompressedSize else e.storedSize
        require(storedLength <= limit) { "File exceeds preview size limit." }
        val temp = File(cacheDir, "model3d_${System.nanoTime()}.bin")
        try {
            FileOutputStream(temp).use { out ->
                val src = source?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
                    ?: topUri?.let { contentResolver.openFileDescriptor(it, "r") }
                    ?: throw IllegalStateException("Sumber arsip tidak tersedia.")
                src.use { pfd -> Rpf7Archive.extractEntry(pfd, e, out) }
            }
            require(temp.length() <= limit) { "Extracted file exceeds preview size limit." }
            return temp.readBytes()
        } finally { temp.delete() }
    }

    progress = ProgressState(tr(isEnglish, "Memuat model 3D…", "Loading 3D model…"), entry.name)
    worker.execute {
        try {
            val budget = if (kind == ModelFileKind.YDR) ModelPreviewInput.Budget() else null
            val modelBytes = readEntryFrom(nestedSource, entry, stagedModel,
                budget?.remainingInputBytes?.toLong() ?: 256L * 1024 * 1024)
            budget?.accept(modelBytes, kind.resourceVersion)
            val ytdBytesList = mutableListOf<ByteArray>()
            var skippedPairs = 0
            var ytdTotal = 0L
            val seenYtd = mutableSetOf<String>()
            val seenNested = mutableSetOf<String>()

            fun collectYtd(arch: Rpf7Archive, source: File?, staged: Map<String, File>, depth: Int, isCurrent: Boolean) {
                if (depth > 3 || ytdBytesList.size >= 300 || ytdTotal > 256L * 1024 * 1024) return
                val ytds = arch.entries.filter {
                    it.kind == RpfEntryKind.RESOURCE && !it.encrypted && it.name.endsWith(".ytd", true)
                }.sortedBy {
                    when {
                        isCurrent && pairEntry != null && it.index == pairEntry.index -> 0
                        it.name.contains("+hi", true) -> 1
                        it.name.equals("vehshare.ytd", true) -> 3
                        else -> 2
                    }
                }
                for (ye in ytds) {
                    if (ytdBytesList.size >= 300 || ytdTotal > 256L * 1024 * 1024) break
                    val key = "${ye.displayPath.lowercase(Locale.US)}|${ye.storedSize}"
                    if (!seenYtd.add(key)) continue
                    try {
                        val b = readEntryFrom(source, ye, staged[ye.displayPath])
                        if (ytdTotal + b.size <= 256L * 1024 * 1024) {
                            ytdBytesList.add(b)
                            ytdTotal += b.size
                        }
                    } catch (_: Throwable) {}
                }
                val nestedRpfs = arch.entries.filter {
                    it.kind == RpfEntryKind.BINARY && it.name.endsWith(".rpf", true) && it.uncompressedSize <= 64L * 1024 * 1024
                }
                for (ne in nestedRpfs) {
                    if (seenNested.size >= 50) break
                    val nKey = "${ne.name.lowercase(Locale.US)}|${ne.uncompressedSize}"
                    if (!seenNested.add(nKey)) continue
                    var tempN: File? = null
                    try {
                        tempN = File(cacheDir, "model3d_nested_${System.nanoTime()}.rpf")
                        val stagedN = staged[ne.displayPath]
                        if (stagedN != null && stagedN.isFile) {
                            stagedN.copyTo(tempN, overwrite = true)
                        } else {
                            val src = source?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
                                ?: topUri?.let { contentResolver.openFileDescriptor(it, "r") } ?: continue
                            src.use { pfd -> tempN.outputStream().buffered(512 * 1024).use { Rpf7Archive.extractBinary(pfd, ne, it) } }
                        }
                        val parsedN = ParcelFileDescriptor.open(tempN, ParcelFileDescriptor.MODE_READ_ONLY).use {
                            Rpf7Archive.parse(it, tempN.length())
                        }
                        collectYtd(parsedN, tempN, emptyMap(), depth + 1, false)
                    } catch (_: Throwable) {
                    } finally { tempN?.delete() }
                }
            }

            if (budget != null) {
                // First-pass YDR preview only loads same-directory named companions.
                // Broader cross-archive texture resolution is a later milestone.
                val companions = archiveSnap?.entries.orEmpty().filter { e ->
                    e.kind == RpfEntryKind.RESOURCE && !e.encrypted && e.path == entry.path &&
                        pairNames.any { it.equals(e.name, true) }
                }.sortedBy { e -> pairNames.indexOf(e.name.lowercase(Locale.ROOT)) }
                for (ye in companions.take(ModelPreviewInput.MAX_YTD_FILES)) {
                    try {
                        val bytes = readEntryFrom(nestedSource, ye, currentStaged[ye.displayPath],
                            budget.remainingInputBytes.toLong())
                        budget.accept(bytes, 13)
                        ytdBytesList.add(bytes)
                    } catch (_: Exception) { skippedPairs++ }
                }
            } else {
                if (archiveSnap != null) collectYtd(archiveSnap, nestedSource, currentStaged, 0, true)
                for (lvl in levelSnaps.asReversed()) collectYtd(lvl.first, lvl.second, lvl.third, 0, false)
            }

            val modelBase = base.removeSuffix("_hi").lowercase(Locale.US)
            val archivesToSearch = buildList {
                if (archiveSnap != null) add(Triple(archiveSnap, nestedSource, currentStaged))
                addAll(levelSnaps.asReversed())
            }
            fun readMetaText(fileName: String): String? {
                for ((arch, src, stg) in archivesToSearch) {
                    val me = arch.entries.firstOrNull { it.kind == RpfEntryKind.BINARY && it.name.equals(fileName, true) } ?: continue
                    try { return String(readEntryFrom(src, me, stg[me.displayPath]), Charsets.UTF_8) } catch (_: Throwable) {}
                }
                return null
            }
            val paintCombos = if (kind == ModelFileKind.YDR) emptyList() else try {
                val combos = mutableListOf<IntArray>()
                val meta = readMetaText("carvariations.meta")
                if (meta != null) {
                    val lower = meta.lowercase(Locale.US)
                    var from = 0
                    while (true) {
                        val a = lower.indexOf("<modelname>", from); if (a < 0) break
                        val b = lower.indexOf("</modelname>", a); if (b < 0) break
                        val mName = lower.substring(a + 11, b).trim()
                        val next = lower.indexOf("<modelname>", b)
                        val end = if (next < 0) meta.length else next
                        if (mName == modelBase) {
                            var at = b
                            while (true) {
                                val ia = lower.indexOf("<indices", at); if (ia < 0 || ia >= end) break
                                val ie = lower.indexOf("</indices>", ia); if (ie < 0) break
                                val nums = Regex("-?\\d+").findAll(meta.substring(ia, ie)).mapNotNull { it.value.toIntOrNull() }.toList()
                                if (nums.isNotEmpty()) {
                                    combos.add(
                                        intArrayOf(
                                            AppHelpers.vehiclePaintRgb(nums[0]),
                                            AppHelpers.vehiclePaintRgb(nums.getOrElse(1) { nums[0] }),
                                            AppHelpers.vehiclePaintRgb(nums.getOrElse(3) { 0 })
                                        )
                                    )
                                }
                                at = ie
                            }
                            if (combos.isNotEmpty()) break
                        }
                        from = b
                    }
                }
                combos
            } catch (_: Throwable) { emptyList() }

            val wheelScales = if (kind == ModelFileKind.YDR) null else try {
                val meta = readMetaText("vehicles.meta")
                var found: FloatArray? = null
                if (meta != null) {
                    val lower = meta.lowercase(Locale.US)
                    var from = 0
                    while (found == null) {
                        val a = lower.indexOf("<modelname>", from); if (a < 0) break
                        val b = lower.indexOf("</modelname>", a); if (b < 0) break
                        val mName = lower.substring(a + 11, b).trim()
                        val next = lower.indexOf("<modelname>", b)
                        val end = if (next < 0) meta.length else next
                        if (mName == modelBase) {
                            val block = meta.substring(b, end)
                            fun sc(tag: String) = Regex("<$tag\\s+value=\"([0-9.]+)\"").find(block)?.groupValues?.get(1)?.toFloatOrNull()
                            val f = sc("wheelScale")
                            if (f != null) found = floatArrayOf(f, sc("wheelScaleRear") ?: f)
                        }
                        from = b
                    }
                }
                found
            } catch (_: Throwable) { null }

            val paintRgb = paintCombos.firstOrNull()?.let { intArrayOf(it[0], it[1]) }
            val wheelRgb = paintCombos.firstOrNull()?.getOrElse(2) { -1 } ?: -1
            // Inspect additional dictionaries only if a shader references a
            // missing diffuse texture. Candidates are lazy and share M1's budget.
            val sharedResolver: ((Set<String>) -> ModelTextureResolver.Result<YtdFile>)? =
                if (budget == null) null else { wanted ->
                    val candidates = mutableListOf<ModelTextureResolver.Candidate>()
                    fun addCandidates(arch: Rpf7Archive, source: File?,
                                      staged: Map<String, File>, level: Int) {
                        for (ye in arch.entries) {
                            if (ye.kind != RpfEntryKind.RESOURCE || ye.encrypted ||
                                !ye.name.endsWith(".ytd", true)) continue
                            val sameDir = level == 0 && ye.path == entry.path
                            // Already tried all named companions in the M1 path.
                            if (sameDir && pairNames.any { it.equals(ye.name, true) }) continue
                            val scope = if (sameDir) 0 else level + 1
                            candidates.add(ModelTextureResolver.Candidate(
                                ye.name, scope, "$level:${ye.displayPath}"
                            ) { limit ->
                                readEntryFrom(source, ye, staged[ye.displayPath], limit.toLong())
                            })
                        }
                    }
                    if (archiveSnap != null) addCandidates(archiveSnap, nestedSource, currentStaged, 0)
                    for ((index, lvl) in levelSnaps.asReversed().withIndex())
                        addCandidates(lvl.first, lvl.second, lvl.third, index + 1)
                    ModelTextureResolver.scan(candidates, wanted, budget,
                        parse = { YtdFile.parse(it) },
                        names = { doc -> doc.textures.filter {
                            TexCodec.canDecode(it.format) && it.width > 0 && it.height > 0
                        }.map { it.name } }
                    )
                }
            val model = YftModel.parse(modelBytes, ytdBytesList, paintRgb, wheelScales, wheelRgb,
                fileKind = kind, sharedTextures = sharedResolver)
            val archiveModelSource = if (topUri != null && cleanSource) EmbeddedArchiveSource(
                topUri, sourcePaths, java.security.MessageDigest.getInstance("SHA-256").digest(modelBytes), sourceVersion
            ) else null
            onUi {
                progress = null
                modelInputUris = setOfNotNull(topUri)
                modelArchiveSource = archiveModelSource
                modelViewer = ModelViewerState(
                    entry = entry,
                    pairEntry = pairEntry,
                    fileKind = kind,
                    title = entry.name,
                    subtitle = "${kind.name} • ${model.visibleParts} parts • ${model.textures.size} tex" +
                        (if (skippedPairs > 0) " • $skippedPairs YTD skipped" else ""),
                    model = model,
                    isPed = model.isPed,
                    paintCombos = paintCombos,
                    liveryTextures = model.liveryTextures,
                    pedModelCount = model.pedModelCount,
                    pedTextureCount = model.pedTextureCount
                )
            }
        } catch (e: Throwable) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal membuka model 3D", "Failed to open 3D model"), e))
            }
        }
    }
}
