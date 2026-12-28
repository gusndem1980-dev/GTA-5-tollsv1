package com.gusndem.gta5tools.ui

import com.gusndem.gta5tools.rpfeditor.ModelFileKind
import com.gusndem.gta5tools.rpfeditor.ModelPreviewInput
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind

/** Lightweight return identity. Never retain old RPF offsets or a decoded model. */
internal data class ModelYtdReturnTarget(
    val rootUri: String,
    val nestedPaths: List<String>,
    val modelPath: String,
    val modelKind: ModelFileKind,
    val ytdPath: String,
    val requestedTexture: String?,
    val rebuildFailed: Boolean = false
) {
    fun matchesContext(root: String?, chain: List<String>): Boolean =
        rootUri == root && nestedPaths == chain

    fun resolveModel(entries: List<Rpf7Entry>): Rpf7Entry? =
        ModelYtdLink.resourceAt(entries, modelPath)?.takeIf {
            ModelFileKind.fromName(it.name) == modelKind
        }

    fun resolvePair(entries: List<Rpf7Entry>): Rpf7Entry? {
        val model = resolveModel(entries) ?: return null
        return ModelYtdLink.resourceAt(entries, ytdPath)?.takeIf {
            ModelYtdLink.isNamedCompanion(model, it)
        }
    }
}

internal object ModelYtdLink {
    fun resourceAt(entries: List<Rpf7Entry>, path: String): Rpf7Entry? =
        entries.singleOrNull { it.displayPath.equals(path, true) }?.takeIf {
            it.displayPath == path && it.kind == RpfEntryKind.RESOURCE && !it.encrypted
        }

    fun isNamedCompanion(model: Rpf7Entry, ytd: Rpf7Entry): Boolean =
        model.kind == RpfEntryKind.RESOURCE && !model.encrypted &&
            ModelFileKind.fromName(model.name) != null &&
            ytd.kind == RpfEntryKind.RESOURCE && !ytd.encrypted && ytd.path == model.path &&
            ModelPreviewInput.pairedYtdNames(model.name).any { it.equals(ytd.name, true) }

    fun companions(entries: List<Rpf7Entry>, model: Rpf7Entry): List<Rpf7Entry> {
        val names = ModelPreviewInput.pairedYtdNames(model.name)
        return entries.filter { isNamedCompanion(model, it) && resourceAt(entries, it.displayPath) != null }
            .sortedBy { e -> names.indexOfFirst { it.equals(e.name, true) } }
    }

    fun affectedBy(path: String, changes: Collection<String>): Boolean =
        changes.any { path.equals(it, true) || path.startsWith("$it/", true) }

    fun suggestedFilter(requested: String?, names: List<String>): String =
        requested?.let { key -> names.firstOrNull { it.equals(key, true) } }.orEmpty()
}

internal fun RpfEditorController.modelArchiveChain(): List<String> =
    archiveStack.map { it.parentEntry?.displayPath.orEmpty() }

internal fun RpfEditorController.linkedPathChanging(target: ModelYtdReturnTarget): Boolean {
    val currentChanges = stagedDeletions + stagedRenames.keys
    if (ModelYtdLink.affectedBy(target.modelPath, currentChanges) ||
        ModelYtdLink.affectedBy(target.ytdPath, currentChanges)) return true
    return archiveStack.any { level ->
        val path = level.parentEntry?.displayPath ?: return@any true
        ModelYtdLink.affectedBy(path, level.stagedDeletions + level.stagedRenames.keys)
    }
}

internal fun RpfEditorController.openModelPairEditor(pair: Rpf7Entry, requestedTexture: String?) {
    if (blockedByAutoRebuild() || progress != null || ytdEditor != null) return
    val state = modelViewer ?: return
    val model = state.entry ?: return
    val root = selectedUri?.toString() ?: return
    val chain = modelArchiveChain()
    val entries = archive?.entries ?: return
    if (chain.any { it.isEmpty() }) return
    val target = ModelYtdReturnTarget(root, chain, model.displayPath, state.fileKind,
        pair.displayPath, requestedTexture)
    val currentPair = target.resolvePair(entries)
    if (currentPair == null || linkedPathChanging(target)) {
        toast("YTD pendamping tidak valid atau target sedang dihapus/diubah nama.",
            "Companion YTD is invalid or its path is pending deletion/rename.")
        return
    }
    // Drop the decoded model before loading YTD; only a lightweight return key survives.
    modelYtdReturn = target
    modelViewer = null
    openYtdEditor(currentPair, null, target)
}

internal fun RpfEditorController.resumeLinkedModel() {
    val target = modelYtdReturn ?: return
    modelYtdReturn = null
    if (target.rebuildFailed) {
        toast("Preview tidak dimuat ulang karena auto-rebuild gagal. Periksa arsip/pemulihan dahulu.",
            "Preview not reloaded after auto-rebuild failure. Check the archive/recovery first.")
        return
    }
    if (!target.matchesContext(selectedUri?.toString(), modelArchiveChain()) ||
        linkedPathChanging(target)) {
        toast("Sumber model berubah; buka model lagi secara manual.",
            "Model source changed; reopen it manually.")
        return
    }
    val current = target.resolveModel(archive?.entries.orEmpty())
    if (current == null) {
        toast("Model asli tidak ditemukan untuk dimuat ulang.", "Original model was not found for reload.")
        return
    }
    // Auto-rebuild can replace the TOC and nested cache files. Rebuild the 3D
    // list and use the fresh entry, never the entry captured before saving YTD.
    refreshEditor3dList()
    openModelViewer(current)
}
