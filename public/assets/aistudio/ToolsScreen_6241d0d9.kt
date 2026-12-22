package com.gusndem.gta5tools.radio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.radio.core.AppStrings
import com.gusndem.gta5tools.radio.core.InspectedAwcEntry
import com.gusndem.gta5tools.radio.core.RpfEngine
import com.gusndem.gta5tools.radio.ui.theme.LocalConsoleExtras
import com.gusndem.gta5tools.radio.ui.theme.MonoFontFamily

@Composable
fun ToolsScreen(
    state: FuzzyRadioUiState,
    viewModel: FuzzyRadioViewModel,
    contentPadding: PaddingValues
) {
    val extras = LocalConsoleExtras.current
    var pendingExtractEntry by remember { mutableStateOf<RpfEngine.RpfEntry?>(null) }

    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.onConverterAudioPicked(uri)
    }

    val pickTemplateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.onConverterTemplatePicked(uri)
    }

    val saveAwcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) viewModel.saveConvertedAwc(uri)
    }

    val inspectRpfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.onInspectRpfPicked(uri)
    }

    val extractEntryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val entry = pendingExtractEntry
        if (uri != null && entry != null) {
            viewModel.extractInspectedEntry(entry, uri)
        }
        pendingExtractEntry = null
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 14.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = AppStrings.toolsTitle(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (state.toolsError != null) {
                item {
                    AlertBanner(
                        message = state.toolsError,
                        isError = true,
                        onDismiss = { viewModel.clearToolsMessages() }
                    )
                }
            }
            if (state.toolsNotice != null) {
                item {
                    AlertBanner(
                        message = state.toolsNotice,
                        isError = false,
                        onDismiss = { viewModel.clearToolsMessages() }
                    )
                }
            }

            // Standalone MP3 -> .AWC Converter
            item {
                ConsoleCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = AppStrings.converterTitle(),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = AppStrings.converterDesc(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    if (state.converterAudio != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AudioFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = state.converterAudio.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FormatUtils.formatDurationMs(state.converterAudio.durationMs)}  •  ${FormatUtils.formatSize(state.converterAudio.sizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    if (state.converterTemplateName != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Template: ${state.converterTemplateName} (${FormatUtils.formatSize(state.converterTemplateSize)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { viewModel.clearConverterTemplate() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = AppStrings.btnClearTemplate(),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                            enabled = !state.isConverting,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("converter_pick_audio_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(text = AppStrings.btnPickAudio(), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { pickTemplateLauncher.launch(arrayOf("*/*")) },
                            enabled = !state.isConverting,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("converter_pick_template_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(
                                text = AppStrings.btnPickTemplate(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (state.isConverting) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.convertProgress.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${(state.convertProgress.frac * 100f).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { state.convertProgress.frac.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            strokeCap = StrokeCap.Round
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.startConvertToAwc() },
                            enabled = state.converterAudio != null && !state.isConverting,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("converter_start_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = AppStrings.btnConvertAwc())
                        }
                        if (state.isConverting) {
                            OutlinedButton(
                                onClick = { viewModel.cancelConvert() },
                                modifier = Modifier.height(48.dp),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Text(AppStrings.btnCancel())
                            }
                        }
                    }

                    AnimatedVisibility(visible = state.convertedReady) {
                        Column {
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { saveAwcLauncher.launch(state.convertedSuggestedName) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("converter_save_awc_button"),
                                shape = MaterialTheme.shapes.medium,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = extras.success,
                                    contentColor = Color(0xFF00210E)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("${AppStrings.btnSaveAwc()} (${FormatUtils.formatSize(state.convertedSize)})")
                            }
                        }
                    }
                }
            }

            // RPF Archive Inspector
            item {
                ConsoleCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Inventory2,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = AppStrings.inspectorTitle(),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = AppStrings.inspectorDesc(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    FilledTonalButton(
                        onClick = { inspectRpfLauncher.launch(arrayOf("*/*")) },
                        enabled = !state.isInspecting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("inspect_rpf_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        if (state.isInspecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = AppStrings.btnInspectRpf())
                    }

                    val rpf = state.inspectedRpf
                    if (rpf == null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = AppStrings.inspectorEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                text = when {
                                    rpf.isNg -> "NG ENCRYPTED"
                                    rpf.isOpen -> "OPEN RPF7"
                                    else -> "ENCRYPTED"
                                },
                                containerColor = if (rpf.isOpen) extras.successContainer else MaterialTheme.colorScheme.primaryContainer,
                                contentColor = if (rpf.isOpen) extras.onSuccessContainer else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "${rpf.fileName} • ${FormatUtils.formatSize(rpf.fileSize)} • ${rpf.entries.size} files",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Inspected entries list
            val entries = state.inspectedRpf?.entries.orEmpty()
            items(entries, key = { it.entry.index }) { item ->
                InspectedEntryRow(
                    item = item,
                    onExtract = {
                        pendingExtractEntry = item.entry
                        extractEntryLauncher.launch(item.entry.name)
                    }
                )
            }
        }
    }
}

@Composable
private fun InspectedEntryRow(
    item: InspectedAwcEntry,
    onExtract: () -> Unit
) {
    val e = item.entry
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = e.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                val details = buildString {
                    append(FormatUtils.formatSize(e.storedLength))
                    append(" • 0x")
                    append(e.offset.toString(16).uppercase())
                    if (item.codec != null) {
                        append(" • ")
                        append(FormatUtils.codecLabel(item.codec))
                    }
                    if (item.sampleRate != null) {
                        append(" ")
                        append("${item.sampleRate / 1000}kHz")
                    }
                    if (item.samples != null && item.sampleRate != null) {
                        append(" • ")
                        append(FormatUtils.formatSamplesDuration(item.samples, item.sampleRate))
                    }
                    if (item.markerCount != null) {
                        append(" • ${item.markerCount} mk")
                    }
                }
                Text(
                    text = details,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
            IconButton(onClick = onExtract) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "${AppStrings.btnExtract()} ${e.name}",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
