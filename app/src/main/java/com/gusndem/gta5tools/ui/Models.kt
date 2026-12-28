package com.gusndem.gta5tools.ui

import android.graphics.Bitmap
import android.net.Uri
import com.gusndem.gta5tools.rpfeditor.ClothingFilter
import com.gusndem.gta5tools.rpfeditor.PreviewVerdict
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.VehicleModel
import com.gusndem.gta5tools.rpfeditor.ModelFileKind
import com.gusndem.gta5tools.rpfeditor.YtdConvert
import com.gusndem.gta5tools.rpfeditor.YtdFile
import com.gusndem.gta5tools.rpfeditor.YtdPreviewClassify
import com.gusndem.gta5tools.rpfeditor.XmlDecoded
import java.io.File

internal enum class MainTab { RPF, CONVERT, EDITOR_3D }

internal enum class PreviewKind { YTD, YDD, OTHER }

internal data class ReplacePreview(
    val head: String,
    val verdict: PreviewVerdict,
    val kind: PreviewKind = PreviewKind.YTD
) {
    val needsConversion: Boolean get() = YtdPreviewClassify.needsConversion(verdict)

    fun conclusion(en: Boolean, ytdSwitchOn: Boolean, yddSwitchOn: Boolean): String {
        val switchOn = if (kind == PreviewKind.YDD) yddSwitchOn else ytdSwitchOn
        return when (verdict) {
            PreviewVerdict.CANNOT_CONVERT ->
                if (en) "Needs conversion, but this format is not supported yet."
                else "Perlu konversi tetapi format ini belum didukung."
            PreviewVerdict.MUST_CONVERT,
            PreviewVerdict.MUST_CONVERT_SWITCH_OFF ->
                if (switchOn) {
                    if (en) "Will be converted PC → Android."
                    else "Akan dikonversi PC → Android."
                } else {
                    if (en) "Conversion switch is OFF. Turn it on below to convert, or continue as-is."
                    else "Saklar konversi sedang mati. Nyalakan di bawah untuk konversi, atau lanjut apa adanya."
                }
            PreviewVerdict.ALREADY_ANDROID ->
                if (en) "Already Android format. No conversion needed."
                else "Sudah format Android. Tidak perlu konversi."
            PreviewVerdict.PED_AS_IS ->
                if (en) "Full ped detected — kept as-is."
                else "Ped utuh terdeteksi — dipasang apa adanya."
            PreviewVerdict.PROP_AS_IS ->
                if (en) "Native PC prop detected — kept as-is."
                else "Prop PC asli terdeteksi — dipasang apa adanya."
            PreviewVerdict.NOT_YTD ->
                if (en) "No conversion needed."
                else "Tidak perlu konversi."
        }
    }
}

internal sealed class EntryRow {
    data class Existing(val entry: Rpf7Entry) : EntryRow()
    data class AddedFile(val path: String, val file: File) : EntryRow()
    data class AddedFolder(val path: String) : EntryRow()
}

internal data class ArchiveLevel(
    val name: String,
    val archive: Rpf7Archive,
    val sourceFile: File?,
    val parentEntry: Rpf7Entry?,
    val stagedReplacements: LinkedHashMap<String, File>,
    val stagedAdditions: LinkedHashMap<String, File>,
    val stagedDeletions: LinkedHashSet<String>,
    val stagedNewFolders: LinkedHashSet<String>,
    val stagedRenames: LinkedHashMap<String, String>,
    val currentFolderPath: String,
    val hasBeenSaved: Boolean
)

internal data class Editor3dPart(
    val label: String,
    val subtitle: String,
    val entry: Rpf7Entry?,
    val badge: String,
    val action: String,
    val isNested: Boolean = false
)

internal data class ImportResult(
    val converted: List<String> = emptyList(),
    val fullPedAsIs: List<String> = emptyList(),
    val nativePropAsIs: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
    val failed: List<String> = emptyList()
)

internal data class ConvertOutcome(
    val file: File,
    val converted: Boolean,
    val fullPedAsIs: Boolean = false,
    val nativePropAsIs: Boolean = false
)

internal data class AddCandidate(
    val file: File,
    val originalName: String,
    val targetPath: String,
    val forceRenameDialog: Boolean,
    val preview: ReplacePreview
)

internal data class BatchPlanItem(
    val file: File,
    val originalName: String,
    val action: String,
    val targetPath: String,
    val targetPaths: List<String> = listOf(targetPath),
    val reason: String? = null,
    val preview: ReplacePreview? = null
)

internal data class FolderImportItem(
    val file: File,
    val targetPath: String,
    val originalName: String,
    val action: String, // ADD, REPLACE, REPLACE_STAGED, SKIP
    val reason: String? = null,
    val targetEntry: Rpf7Entry? = null
)

internal data class FolderImportPlan(
    val rootFolderName: String,
    val destFolder: String,
    val items: List<FolderImportItem>,
    val folders: List<String>,
    val skipped: List<String>
)

internal data class XmlEditorState(
    val entry: Rpf7Entry?,
    val stagedPath: String?,
    val title: String,
    val path: String,
    val isPso: Boolean,
    val decoded: XmlDecoded,
    val originalText: String,
    val text: String,
    val isPlainText: Boolean = false,
    val readOnlyNotice: String? = null
) {
    val isDirty: Boolean get() = text != originalText
}

internal data class YtdThumbItem(
    val index: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val formatLabel: String,
    val levels: Int,
    val dataSize: Int,
    val bitmap: Bitmap?
)

internal data class YtdEditorState(
    val entry: Rpf7Entry?,
    val stagedPath: String?,
    val standaloneName: String?,
    val standaloneUri: Uri? = null,
    val title: String,
    val path: String,
    val doc: YtdFile,
    val dirty: Boolean,
    val inPlaceIndex: Int,
    val searchQuery: String = "",
    val visibleLimit: Int = 40,
    val thumbs: Map<Int, Bitmap?> = emptyMap(),
    val docVersion: Int = 0
)

internal data class ModelViewerState(
    val entry: Rpf7Entry?,
    val pairEntry: Rpf7Entry?,
    val fileKind: ModelFileKind,
    val title: String,
    val subtitle: String,
    val model: VehicleModel,
    val isPed: Boolean,
    val paintCombos: List<IntArray>,
    val paintIndex: Int = 0,
    val liveryTextures: List<String>,
    val liveryIndex: Int = 0,
    val pedModelCount: Int,
    val pedModelIndex: Int = 0,
    val pedTextureCount: Int,
    val pedTextureIndex: Int = 0
)

internal sealed class AppDialog {
    data object Settings : AppDialog()
    data object ClothingFilterDialog : AppDialog()
    data object CreateFolder : AppDialog()
    data object ConfirmDiscard : AppDialog()
    data object ConfirmSave : AppDialog()
    data object ConfirmAutoRebuild : AppDialog()
    data class EntryActions(val entry: Rpf7Entry) : AppDialog()
    data class StagedFolderActions(val path: String) : AppDialog()
    data class RenameEntry(val entry: Rpf7Entry) : AppDialog()
    data class SingleReplacePreview(
        val file: File,
        val entry: Rpf7Entry,
        val preview: ReplacePreview
    ) : AppDialog()
    data class AddConfirm(
        val candidate: AddCandidate,
        val priorRejected: List<String>
    ) : AppDialog()
    data class BatchConfirm(
        val items: List<BatchPlanItem>,
        val skipped: List<String>
    ) : AppDialog()
    data class FolderImportConfirm(val plan: FolderImportPlan) : AppDialog()
    data class ImportResultDialog(
        val result: ImportResult,
        val footer: String
    ) : AppDialog()
    data class ConvertResult(
        val name: String,
        val whereText: String
    ) : AppDialog()
    data class AddTextureName(val uri: Uri, val suggested: String) : AppDialog()
    data class ConfirmCloseXml(val state: XmlEditorState) : AppDialog()
    data class ConfirmCloseYtd(val state: YtdEditorState) : AppDialog()
    data class InfoMessage(val title: String, val message: String) : AppDialog()
}

internal data class ProgressState(
    val title: String,
    val detail: String = "",
    val current: Int = 0,
    val total: Int = 0,
    val cancelLabel: String = "Cancel",
    val onCancel: (() -> Unit)? = null
)
