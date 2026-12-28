package com.gusndem.gta5tools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.ui.AppDialog
import com.gusndem.gta5tools.ui.AppDialogsHost
import com.gusndem.gta5tools.ui.ConvertDlcScreen
import com.gusndem.gta5tools.ui.Editor3DScreen
import com.gusndem.gta5tools.ui.MainTab
import com.gusndem.gta5tools.ui.ModelViewerOverlay
import com.gusndem.gta5tools.ui.ProgressOverlayDialog
import com.gusndem.gta5tools.ui.RpfBrowserScreen
import com.gusndem.gta5tools.ui.RpfEditorController
import com.gusndem.gta5tools.ui.XmlEditorScreen
import com.gusndem.gta5tools.ui.YtdEditorScreen
import com.gusndem.gta5tools.ui.applyTextureReplace
import com.gusndem.gta5tools.ui.exportYtdToFile
import com.gusndem.gta5tools.ui.extractSelectedTexturesToTree
import com.gusndem.gta5tools.ui.extractTextureToUri
import com.gusndem.gta5tools.ui.finishExportYtd
import com.gusndem.gta5tools.ui.handlePickedConvertFiles
import com.gusndem.gta5tools.ui.openStandaloneYtd
import com.gusndem.gta5tools.ui.openYtdEditor
import com.gusndem.gta5tools.ui.refreshEditor3dList
import com.gusndem.gta5tools.ui.openLooseModel
import com.gusndem.gta5tools.ui.saveConvertDlcToTree
import com.gusndem.gta5tools.ui.saveConvertDlcToUri
import com.gusndem.gta5tools.ui.theme.RpfEditorTheme
import com.gusndem.gta5tools.ui.tr
import com.gusndem.gta5tools.ui.validConvertPedNameOrToast
import java.util.Locale

class EditorActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_STANDALONE_YTD = "extra_open_standalone_ytd"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val openStandaloneYtdOnLaunch = intent?.getBooleanExtra(EXTRA_OPEN_STANDALONE_YTD, false) == true
        setContent {
            val context = LocalContext.current.applicationContext
            val controller = remember { RpfEditorController(context) }

            DisposableEffect(Unit) {
                onDispose {
                    controller.clearYtdRowPreviews()
                    controller.worker.shutdown()
                    controller.previewExecutor.shutdownNow()
                }
            }

            RpfEditorTheme(darkTheme = controller.darkTheme) {
                RpfEditorApp(controller, openStandaloneYtdOnLaunch = openStandaloneYtdOnLaunch)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RpfEditorApp(
    controller: RpfEditorController,
    openStandaloneYtdOnLaunch: Boolean = false
) {
    val en = controller.isEnglish

    // SAF Launchers
    val pickRpf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.inspectArchive(uri, openFor3D = false)
    }
    val pickRpf3D = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.inspectArchive(uri, openFor3D = true)
    }
    val pickLooseModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        controller.openLooseModel(uris)
    }
    val pickStandaloneYtd = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.openStandaloneYtd(uri)
    }
    androidx.compose.runtime.LaunchedEffect(openStandaloneYtdOnLaunch) {
        if (openStandaloneYtdOnLaunch && controller.ytdEditor == null && controller.archive == null) {
            pickStandaloneYtd.launch(arrayOf("*/*"))
        }
    }
    val pickAesKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.importAesKey(uri)
    }
    val pickAddFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) controller.handlePickedAdditions(uris, controller.pendingAddFolder, controller.pendingAddRename)
    }
    val pickBatchFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) controller.handlePickedBatch(uris, controller.pendingAddFolder)
    }
    val pickFolderTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) controller.handlePickedFolderTree(uri, controller.pendingAddFolder)
    }
    val pickReplaceFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val entry = controller.pendingReplaceEntry
        controller.pendingReplaceEntry = null
        if (uri != null && entry != null) controller.handlePickedSingleReplace(uri, entry)
    }
    val createExtractDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val entry = controller.pendingExtractEntry
        controller.pendingExtractEntry = null
        if (uri != null && entry != null) controller.extractEntryToUri(entry, uri)
    }
    val pickConvertFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) controller.handlePickedConvertFiles(uris)
    }
    val pickDlcPacksTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) controller.saveConvertDlcToTree(uri)
    }
    val createDlcRpf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) controller.saveConvertDlcToUri(uri)
    }
    val pickTextureReplace = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val idx = controller.pendingTextureReplaceIndex
        controller.pendingTextureReplaceIndex = -1
        if (uri != null && idx >= 0) controller.applyTextureReplace(idx, uri)
    }
    val pickTextureAdd = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val suggested = controller.queryName(uri).substringBeforeLast('.')
                .lowercase(Locale.US).replace(Regex("[^a-z0-9_+-]"), "_").ifEmpty { "texture_new" }
            controller.activeDialog = AppDialog.AddTextureName(uri, suggested)
        }
    }
    val createTextureExtract = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val idx = controller.pendingTextureExtractIndex
        val asPng = controller.pendingTextureExtractAsPng
        controller.pendingTextureExtractIndex = -1
        if (uri != null && idx >= 0) controller.extractTextureToUri(idx, asPng, uri)
    }
    val createExportYtd = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) controller.finishExportYtd(uri)
        else {
            controller.pendingExportYtdFile?.delete()
            controller.pendingExportYtdFile = null
        }
    }
    val pickYtdConvertTarget = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            controller.exportYtdToFile(uri) {
                val baseName = controller.ytdEditor?.title ?: "export.ytd"
                createExportYtd.launch(baseName)
            }
        }
    }
    val pickRpfExtractTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) controller.extractSelectedRpfToTree(uri)
    }
    val pickYtdExtractTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) controller.extractSelectedTexturesToTree(controller.pendingYtdBatchExportPng, uri)
    }

    // Sub-screen overlays (full screen with BackHandler)
    controller.xmlEditor?.let { xmlState ->
        XmlEditorScreen(state = xmlState, controller = controller)
        controller.progress?.let { ProgressOverlayDialog(it) }
        AppDialogsHost(
            controller = controller,
            onImportAesKey = { pickAesKey.launch(arrayOf("*/*")) },
            onExtractEntry = { e -> controller.pendingExtractEntry = e; createExtractDoc.launch(e.name) },
            onReplaceEntry = { e -> controller.pendingReplaceEntry = e; pickReplaceFile.launch(arrayOf("*/*")) }
        )
        return
    }

    controller.ytdEditor?.let { ytdState ->
        YtdEditorScreen(
            state = ytdState,
            controller = controller,
            onAddTexture = { pickTextureAdd.launch(arrayOf("*/*")) },
            onReplaceTexture = { idx ->
                controller.pendingTextureReplaceIndex = idx
                pickTextureReplace.launch(arrayOf("*/*"))
            },
            onExtractTexture = { idx, asPng ->
                val tex = ytdState.doc.textures.getOrNull(idx) ?: return@YtdEditorScreen
                controller.pendingTextureExtractIndex = idx
                controller.pendingTextureExtractAsPng = asPng
                createTextureExtract.launch(if (asPng) "${tex.name}.png" else "${tex.name}.dds")
            },
            onExportSelectedTextures = { asPng ->
                if (controller.selectedYtdIndices.isNotEmpty()) {
                    controller.pendingYtdBatchExportPng = asPng
                    pickYtdExtractTree.launch(null)
                }
            },
            onExportYtd = { convert ->
                if (convert) pickYtdConvertTarget.launch(arrayOf("*/*"))
                else controller.exportYtdToFile(null) { createExportYtd.launch(ytdState.title) }
            }
        )
        controller.progress?.let { ProgressOverlayDialog(it) }
        AppDialogsHost(
            controller = controller,
            onImportAesKey = { pickAesKey.launch(arrayOf("*/*")) },
            onExtractEntry = { e -> controller.pendingExtractEntry = e; createExtractDoc.launch(e.name) },
            onReplaceEntry = { e -> controller.pendingReplaceEntry = e; pickReplaceFile.launch(arrayOf("*/*")) }
        )
        return
    }

    controller.modelViewer?.let { modelState ->
        ModelViewerOverlay(
            state = modelState,
            controller = controller,
            onExtractModel = { e -> controller.pendingExtractEntry = e; createExtractDoc.launch(e.name) },
            onReplaceModel = { e -> controller.pendingReplaceEntry = e; pickReplaceFile.launch(arrayOf("*/*")) },
            onEditPairYtd = { ye -> controller.modelViewer = null; controller.openYtdEditor(ye, null) },
            onClose = { controller.modelViewer = null }
        )
        controller.progress?.let { ProgressOverlayDialog(it) }
        AppDialogsHost(
            controller = controller,
            onImportAesKey = { pickAesKey.launch(arrayOf("*/*")) },
            onExtractEntry = { e -> controller.pendingExtractEntry = e; createExtractDoc.launch(e.name) },
            onReplaceEntry = { e -> controller.pendingReplaceEntry = e; pickReplaceFile.launch(arrayOf("*/*")) }
        )
        return
    }

    // Back navigation inside archive folders/nested
    BackHandler(enabled = controller.activeTab == MainTab.RPF && (controller.rpfSelectionMode || controller.currentFolderPath.isNotEmpty() || controller.archiveStack.isNotEmpty())) {
        if (controller.rpfSelectionMode) {
            controller.clearRpfSelection()
        } else if (controller.currentFolderPath.isNotEmpty()) {
            controller.currentFolderPath = controller.currentFolderPath.substringBeforeLast('/', "")
        } else {
            controller.navigateToParent()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("RPF Editor", style = MaterialTheme.typography.titleLarge) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    actions = {
                        IconButton(
                            onClick = { controller.setThemeDark(!controller.darkTheme) },
                            modifier = Modifier.testTag("theme_toggle_button")
                        ) {
                            Icon(
                                if (controller.darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = tr(en, "Ganti tema", "Toggle theme")
                            )
                        }
                        IconButton(
                            onClick = { controller.activeDialog = AppDialog.Settings },
                            modifier = Modifier.testTag("settings_button")
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = tr(en, "Pengaturan", "Settings"))
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    ColumnNavBar(controller = controller, en = en)
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        NavigationRailItem(
                            selected = controller.activeTab == MainTab.RPF,
                            onClick = { controller.activeTab = MainTab.RPF },
                            icon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) },
                            label = { Text("RPF") }
                        )
                        NavigationRailItem(
                            selected = controller.activeTab == MainTab.CONVERT,
                            onClick = { controller.activeTab = MainTab.CONVERT },
                            icon = { Icon(Icons.Rounded.Transform, contentDescription = null) },
                            label = { Text(tr(en, "Konversi", "Convert")) }
                        )
                        NavigationRailItem(
                            selected = controller.activeTab == MainTab.EDITOR_3D,
                            onClick = {
                                controller.activeTab = MainTab.EDITOR_3D
                                controller.refreshEditor3dList()
                            },
                            icon = { Icon(Icons.Rounded.ViewInAr, contentDescription = null) },
                            label = { Text("3D") }
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (controller.activeTab) {
                        MainTab.RPF -> RpfBrowserScreen(
                            controller = controller,
                            onOpenRpf = { pickRpf.launch(arrayOf("*/*")) },
                            onOpenStandaloneYtd = { pickStandaloneYtd.launch(arrayOf("*/*")) },
                            onAddFiles = { rename ->
                                controller.pendingAddFolder = controller.currentFolderPath
                                controller.pendingAddRename = rename
                                pickAddFiles.launch(arrayOf("*/*"))
                            },
                            onBatchFiles = {
                                controller.pendingAddFolder = controller.currentFolderPath
                                pickBatchFiles.launch(arrayOf("*/*"))
                            },
                            onImportFolder = {
                                controller.pendingAddFolder = controller.currentFolderPath
                                pickFolderTree.launch(null)
                            },
                            onExtractSelected = {
                                if (controller.selectedRpfPaths.isNotEmpty()) {
                                    pickRpfExtractTree.launch(null)
                                }
                            }
                        )
                        MainTab.CONVERT -> ConvertDlcScreen(
                            controller = controller,
                            onPickPedFiles = { pickConvertFiles.launch(arrayOf("*/*")) },
                            onSaveToDlcPacks = {
                                if (controller.validConvertPedNameOrToast() != null) {
                                    pickDlcPacksTree.launch(null)
                                }
                            },
                            onSaveStandaloneDlc = {
                                if (controller.validConvertPedNameOrToast() != null) {
                                    createDlcRpf.launch("dlc.rpf")
                                }
                            }
                        )
                        MainTab.EDITOR_3D -> Editor3DScreen(
                            controller = controller,
                            onOpenRpfFor3D = { pickRpf3D.launch(arrayOf("*/*")) },
                            onOpenLooseModel = { pickLooseModel.launch(arrayOf("*/*")) }
                        )
                    }
                }
            }
        }
    }

    controller.progress?.let { ProgressOverlayDialog(it) }
    AppDialogsHost(
        controller = controller,
        onImportAesKey = { pickAesKey.launch(arrayOf("*/*")) },
        onExtractEntry = { e -> controller.pendingExtractEntry = e; createExtractDoc.launch(e.name) },
        onReplaceEntry = { e -> controller.pendingReplaceEntry = e; pickReplaceFile.launch(arrayOf("*/*")) }
    )
}

@Composable
private fun ColumnNavBar(controller: RpfEditorController, en: Boolean) {
    androidx.compose.foundation.layout.Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
            NavigationBarItem(
                selected = controller.activeTab == MainTab.RPF,
                onClick = { controller.activeTab = MainTab.RPF },
                modifier = Modifier.testTag("tab_rpf"),
                icon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) },
                label = { Text("RPF") }
            )
            NavigationBarItem(
                selected = controller.activeTab == MainTab.CONVERT,
                onClick = { controller.activeTab = MainTab.CONVERT },
                modifier = Modifier.testTag("tab_convert"),
                icon = { Icon(Icons.Rounded.Transform, contentDescription = null) },
                label = { Text(tr(en, "Konversi", "Convert")) }
            )
            NavigationBarItem(
                selected = controller.activeTab == MainTab.EDITOR_3D,
                onClick = {
                    controller.activeTab = MainTab.EDITOR_3D
                    controller.refreshEditor3dList()
                },
                modifier = Modifier.testTag("tab_3d"),
                icon = { Icon(Icons.Rounded.ViewInAr, contentDescription = null) },
                label = { Text("3D") }
            )
        }
    }
}
