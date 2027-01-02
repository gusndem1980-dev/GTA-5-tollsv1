package com.gusndem.gta5tools.radio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gusndem.gta5tools.R
import com.gusndem.gta5tools.radio.core.AppStrings
import com.gusndem.gta5tools.radio.core.SongInput
import com.gusndem.gta5tools.radio.core.StationData
import com.gusndem.gta5tools.radio.ui.theme.LocalConsoleExtras
import com.gusndem.gta5tools.radio.ui.theme.MonoFontFamily

@Composable
fun StudioScreen(
    state: FuzzyRadioUiState,
    viewModel: FuzzyRadioViewModel,
    contentPadding: PaddingValues
) {
    val extras = LocalConsoleExtras.current
    val playingUri by viewModel.previewPlayer.playingUri.collectAsStateWithLifecycle()
    var slotPickerSong by remember { mutableStateOf<SongInput?>(null) }

    val pickStationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.onStationPicked(uri)
    }

    val pickSongsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.onSongsPicked(uris)
    }

    val saveRpfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) viewModel.saveOutputRpf(uri)
    }

    val activePickerSong = slotPickerSong
    val pickerStation = state.validatedStation
    if (activePickerSong != null && pickerStation != null && pickerStation.slotNames.isNotEmpty()) {
        val usedByOthers = state.songs
            .filter { it.id != activePickerSong.id }
            .mapNotNull { it.targetSlotName }
            .toSet()
        SlotPickerDialog(
            songName = activePickerSong.name,
            slots = pickerStation.slotNames,
            currentSlot = activePickerSong.targetSlotName,
            usedByOthers = usedByOthers,
            onSelect = { chosen ->
                viewModel.setSongTargetSlot(activePickerSong.id, chosen)
                slotPickerSong = null
            },
            onDismiss = { slotPickerSong = null }
        )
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
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Studio Banner
            item {
                StudioHeroBanner(
                    opusReady = state.opusAvailable,
                    bitrateKbps = state.bitrate / 1000
                )
            }

            // Mandatory 1-channel-1x-edit & auto-backup recommendation notice
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("radio_one_channel_warning"),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = AppStrings.radioOneChannelWarning(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (!state.autoBackup) {
                            TextButton(
                                onClick = { viewModel.setAutoBackup(true) },
                                modifier = Modifier.testTag("enable_backup_quick_button")
                            ) {
                                Text(AppStrings.btnEnableBackup())
                            }
                        }
                    }
                }
            }

            // Global Error / Notice Banners
            if (state.studioError != null) {
                item {
                    AlertBanner(
                        message = state.studioError,
                        isError = true,
                        onDismiss = { viewModel.clearStudioMessages() }
                    )
                }
            }
            if (state.studioNotice != null) {
                item {
                    AlertBanner(
                        message = state.studioNotice,
                        isError = false,
                        onDismiss = { viewModel.clearStudioMessages() }
                    )
                }
            }

            // Step 1: Original Station .RPF
            item {
                ConsoleCard {
                    StepHeader(
                        stepNumber = "01",
                        title = AppStrings.step1Title(),
                        description = AppStrings.step1Desc(),
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    if (state.isValidating) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = AppStrings.checkingFile(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    } else if (state.validatedStation != null) {
                        val vs = state.validatedStation
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, extras.success.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Radio,
                                            contentDescription = null,
                                            tint = extras.success,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = vs.friendly,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    StatusPill(
                                        text = when (vs.kind) {
                                            StationData.StationKind.DISCRETE -> AppStrings.badgeDiscrete()
                                            StationData.StationKind.MIX -> AppStrings.badgeMix()
                                            StationData.StationKind.NG_MIX -> AppStrings.badgeNg()
                                            StationData.StationKind.UNSUPPORTED -> AppStrings.badgeUnsupported()
                                        },
                                        containerColor = extras.successContainer,
                                        contentColor = extras.onSuccessContainer,
                                        leadingDot = true
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "${state.stationName ?: vs.file}  •  ${FormatUtils.formatSize(state.stationSize)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (vs.kind == StationData.StationKind.DISCRETE) {
                                        AppStrings.stationSlotsInfo(vs.slots)
                                    } else {
                                        AppStrings.stationMixInfo(vs.segments, vs.parts)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Button(
                        onClick = { pickStationLauncher.launch(arrayOf("*/*")) },
                        enabled = !state.isProcessing && !state.isValidating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_station_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = if (state.validatedStation == null) {
                            ButtonDefaults.buttonColors()
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (state.validatedStation == null) {
                                AppStrings.btnStation()
                            } else {
                                AppStrings.btnChangeStation()
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // Step 2: Songs Playlist
            item {
                ConsoleCard {
                    StepHeader(
                        stepNumber = "02",
                        title = AppStrings.step2Title(),
                        description = AppStrings.step2Desc(),
                        accentColor = MaterialTheme.colorScheme.secondary,
                        trailing = if (state.songs.isNotEmpty()) {
                            {
                                StatusPill(
                                    text = "${state.songs.size}/${state.maxSongs}",
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        } else null
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    if (state.songs.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 22.dp, horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LibraryMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = AppStrings.emptySongsHint(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        if (state.validatedStation?.kind == StationData.StationKind.DISCRETE) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.small,
                                color = extras.successContainer.copy(alpha = 0.55f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = extras.success,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = AppStrings.partialReplaceHint(
                                            state.songs.size,
                                            state.validatedStation.slots
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extras.onSuccessContainer
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        val isDiscrete = state.validatedStation?.kind == StationData.StationKind.DISCRETE
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.songs.forEachIndexed { idx, song ->
                                SongPlaylistRow(
                                    index = idx,
                                    total = state.songs.size,
                                    song = song,
                                    isPlaying = playingUri == song.uri.toString(),
                                    enabled = !state.isProcessing,
                                    showTargetSlot = isDiscrete && song.targetSlotName != null,
                                    onPickTargetSlot = { slotPickerSong = song },
                                    onTogglePlay = { viewModel.previewPlayer.toggle(song.uri) },
                                    onMoveUp = { viewModel.moveSongUp(idx) },
                                    onMoveDown = { viewModel.moveSongDown(idx) },
                                    onRemove = { viewModel.removeSong(idx) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = AppStrings.songCount(state.songs.size, state.maxSongs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    FilledTonalButton(
                        onClick = { pickSongsLauncher.launch(arrayOf("audio/*")) },
                        enabled = !state.isProcessing && state.songs.size < state.maxSongs,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_songs_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = AppStrings.btnSongs(),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // Step 3: Process & Build
            item {
                ConsoleCard {
                    StepHeader(
                        stepNumber = "03",
                        title = AppStrings.step3Title(),
                        description = AppStrings.step3Desc(),
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable(enabled = !state.isProcessing) {
                                    viewModel.setAutoBackup(!state.autoBackup)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Backup,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = AppStrings.autoBackupTitle(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = AppStrings.autoBackupDesc(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.autoBackup,
                                onCheckedChange = { viewModel.setAutoBackup(it) },
                                enabled = !state.isProcessing,
                                modifier = Modifier.testTag("auto_backup_switch_studio")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    if (state.isProcessing || state.progress.label.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (state.isProcessing) {
                                            AnimatedEqualizerBars(
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.height(16.dp)
                                            )
                                        }
                                        Text(
                                            text = state.progress.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "${(state.progress.frac * 100f).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { state.progress.frac.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = if (state.outputReady) extras.success else MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    strokeCap = StrokeCap.Round
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.startBuild() },
                            enabled = state.validatedStation != null &&
                                state.songs.isNotEmpty() &&
                                !state.isProcessing &&
                                !state.isValidating,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("process_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = AppStrings.btnProcess(),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        if (state.isProcessing) {
                            OutlinedButton(
                                onClick = { viewModel.cancelBuild() },
                                modifier = Modifier
                                    .height(50.dp)
                                    .testTag("cancel_button"),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = AppStrings.btnCancel(),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(text = AppStrings.btnCancel())
                            }
                        }
                    }
                }
            }

            // Step 4: Direct Save Confirmation / Fallback Copy
            item {
                AnimatedVisibility(
                    visible = state.outputReady,
                    enter = fadeIn() + slideInVertically { it / 3 }
                ) {
                    val accent = if (state.directSaveSucceeded) extras.success else MaterialTheme.colorScheme.primary
                    val container = if (state.directSaveSucceeded) extras.successContainer else MaterialTheme.colorScheme.primaryContainer
                    val onContainer = if (state.directSaveSucceeded) extras.onSuccessContainer else MaterialTheme.colorScheme.onPrimaryContainer
                    ConsoleCard(
                        borderColor = accent.copy(alpha = 0.55f),
                        containerColor = container.copy(alpha = 0.28f)
                    ) {
                        StepHeader(
                            stepNumber = "04",
                            title = if (state.directSaveSucceeded) AppStrings.step4Title() else AppStrings.step4FallbackTitle(),
                            description = if (state.directSaveSucceeded) AppStrings.step4Desc() else AppStrings.step4FallbackDesc(),
                            accentColor = accent,
                            trailing = {
                                StatusPill(
                                    text = FormatUtils.formatSize(state.outputSize),
                                    containerColor = container,
                                    contentColor = onContainer
                                )
                            }
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        if (state.directSaveSucceeded) {
                            OutlinedButton(
                                onClick = {
                                    saveRpfLauncher.launch(state.stationName ?: "RADIO_02_POP.rpf")
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("save_rpf_button"),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, extras.success.copy(alpha = 0.6f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = extras.success
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = AppStrings.btnSave(),
                                    color = extras.success,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        } else {
                            Button(
                                onClick = {
                                    saveRpfLauncher.launch(state.stationName ?: "RADIO_02_POP.rpf")
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("save_rpf_button"),
                                shape = MaterialTheme.shapes.medium,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = AppStrings.btnSave(),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        if (state.lastBackupLocation != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Backup,
                                        contentDescription = null,
                                        tint = extras.success,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = AppStrings.autoBackupSaved(state.lastBackupLocation),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        HorizontalDivider(color = extras.success.copy(alpha = 0.22f))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = AppStrings.howtoTitle(),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = AppStrings.howtoBody(
                                fileName = state.stationName ?: "RADIO_02_POP.rpf",
                                friendly = state.validatedStation?.friendly ?: "Non-Stop-Pop FM",
                                directSaved = state.directSaveSucceeded
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioHeroBanner(
    opusReady: Boolean,
    bitrateKbps: Int
) {
    val extras = LocalConsoleExtras.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp),
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_radio_1797913632106),
                contentDescription = "Broadcast console studio banner",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xEE0B0F14),
                                Color(0xCC0B0F14),
                                Color(0x440B0F14)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = if (opusReady) "OPUS $bitrateKbps KBPS" else "API 29+ REQ",
                        containerColor = if (opusReady) {
                            extras.success.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.24f)
                        },
                        contentColor = if (opusReady) extras.success else MaterialTheme.colorScheme.error,
                        leadingDot = true
                    )
                    StatusPill(
                        text = "RPF7 • AWC",
                        containerColor = Color(0x3326C6DA),
                        contentColor = Color(0xFF9DF0FB),
                        icon = Icons.Rounded.Tune
                    )
                }
                Column {
                    Text(
                        text = "Radio Studio",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFEFF3F8)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = AppStrings.appSubtitle(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFC2CFDD),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 310.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SongPlaylistRow(
    index: Int,
    total: Int,
    song: SongInput,
    isPlaying: Boolean,
    enabled: Boolean,
    showTargetSlot: Boolean,
    onPickTargetSlot: () -> Unit,
    onTogglePlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (isPlaying) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isPlaying) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 2.dp, top = 2.dp, bottom = if (showTargetSlot) 0.dp else 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                        tint = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${index + 1}. ${song.name}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${FormatUtils.formatDurationMs(song.durationMs)}  •  ${FormatUtils.formatSize(song.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onMoveUp, enabled = enabled && index > 0) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move up",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onMoveDown, enabled = enabled && index < total - 1) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move down",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onRemove, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove song",
                        tint = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (showTargetSlot && song.targetSlotName != null) {
                Surface(
                    onClick = onPickTargetSlot,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                        .testTag("pick_target_slot_$index"),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = AppStrings.replaceTargetLabel(song.targetSlotName),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotPickerDialog(
    songName: String,
    slots: List<String>,
    currentSlot: String?,
    usedByOthers: Set<String>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = AppStrings.pickSlotTitle(),
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = songName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(slots) { idx, slotName ->
                    val isSelected = slotName == currentSlot
                    val isUsed = slotName in usedByOthers
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(slotName) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = String.format("%02d", idx + 1),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(26.dp)
                            )
                            Text(
                                text = slotName,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else if (isUsed) {
                                StatusPill(
                                    text = AppStrings.slotInUseTag(),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(AppStrings.back())
            }
        }
    )
}
