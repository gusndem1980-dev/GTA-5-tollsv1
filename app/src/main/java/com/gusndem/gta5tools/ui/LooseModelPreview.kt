package com.gusndem.gta5tools.ui

import android.net.Uri
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.rpfeditor.ModelPreviewInput
import com.gusndem.gta5tools.rpfeditor.YftModel

/** A read-only SAF session independent from archive/staged replacement state. */
internal fun RpfEditorController.openLooseModel(uris: List<Uri>) {
    if (uris.isEmpty() || blockedByAutoRebuild() || progress != null) return
    val chosen = uris.distinct()
    progress = ProgressState(tr(isEnglish, "Membuka model lepas…", "Opening loose model…"), "")
    worker.execute {
        try {
            require(chosen.size <= ModelPreviewInput.MAX_YTD_FILES + 1) {
                "Choose one model and up to ${ModelPreviewInput.MAX_YTD_FILES} YTD files."
            }
            val names = chosen.map { queryName(it) }
            val selection = ModelPreviewInput.select(names)
            val budget = ModelPreviewInput.Budget()
            fun read(index: Int, version: Int): ByteArray {
                val data = contentResolver.openInputStream(chosen[index])?.use {
                    ModelPreviewInput.readBounded(it, budget.remainingInputBytes)
                } ?: error("Cannot read ${names[index]}.")
                budget.accept(data, version)
                return data
            }
            val modelBytes = read(selection.modelIndex, selection.kind.resourceVersion)
            val dictionaries = selection.textureIndices.map { read(it, 13) }
            val model = YftModel.parse(modelBytes, dictionaries, fileKind = selection.kind, boundedPreview = true)
            onUi {
                progress = null
                modelInputUris = chosen.toSet()
                modelViewer = ModelViewerState(
                    entry = null, pairEntry = null, fileKind = selection.kind,
                    title = names[selection.modelIndex],
                    subtitle = "${selection.kind.name} • ${model.visibleParts} parts • ${model.textures.size} tex",
                    model = model, isPed = model.isPed, paintCombos = emptyList(),
                    liveryTextures = model.liveryTextures, pedModelCount = model.pedModelCount,
                    pedTextureCount = model.pedTextureCount
                )
            }
        } catch (e: OutOfMemoryError) {
            onUi {
                progress = null
                toast(tr(isEnglish, "Memori tidak cukup. Pilih model/tekstur lebih kecil.", "Not enough memory. Choose a smaller model or fewer textures."))
            }
        } catch (e: Exception) {
            onUi {
                progress = null
                toastRaw(AppHelpers.describeError(tr(isEnglish, "Gagal membuka model lepas", "Failed to open loose model"), e))
            }
        }
    }
}
