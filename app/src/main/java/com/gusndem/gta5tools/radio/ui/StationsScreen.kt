package com.gusndem.gta5tools.radio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.radio.core.AppStrings
import com.gusndem.gta5tools.radio.core.StationData
import com.gusndem.gta5tools.radio.ui.theme.LocalConsoleExtras
import com.gusndem.gta5tools.radio.ui.theme.MonoFontFamily

@Composable
fun StationsScreen(
    state: FuzzyRadioUiState,
    viewModel: FuzzyRadioViewModel,
    contentPadding: PaddingValues
) {
    val selected = state.selectedStation
    if (selected != null) {
        BackHandler { viewModel.openStationDetail(null) }
        StationDetailView(
            station = selected,
            ngReady = state.ngReady,
            onBack = { viewModel.openStationDetail(null) },
            contentPadding = contentPadding
        )
        return
    }

    val allStations = remember { StationData.allSummaries() }
    val filtered = remember(state.stationQuery, state.stationFilter) {
        val q = state.stationQuery.trim().lowercase()
        allStations.filter { st ->
            val matchFilter = when (state.stationFilter) {
                "DISCRETE" -> st.kind == StationData.StationKind.DISCRETE
                "MIX" -> st.kind == StationData.StationKind.MIX
                "NG" -> st.kind == StationData.StationKind.NG_MIX
                else -> true
            }
            val matchQuery = q.isEmpty() ||
                st.friendly.lowercase().contains(q) ||
                st.file.lowercase().contains(q)
            matchFilter && matchQuery
        }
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = AppStrings.stationsTitle(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item {
                OutlinedTextField(
                    value = state.stationQuery,
                    onValueChange = { viewModel.updateStationQuery(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("station_search_input"),
                    placeholder = { Text(AppStrings.stationsSearchHint()) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null
                        )
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All (${allStations.size})",
                        "DISCRETE" to "${AppStrings.badgeDiscrete()} (11)",
                        "MIX" to "${AppStrings.badgeMix()} (3)",
                        "NG" to "${AppStrings.badgeNg()} (1)"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = state.stationFilter == key,
                            onClick = { viewModel.updateStationFilter(key) },
                            label = { Text(label) }
                        )
                    }
                }
            }

            items(filtered, key = { it.file }) { st ->
                StationDirectoryCard(
                    station = st,
                    ngReady = state.ngReady,
                    onClick = { viewModel.openStationDetail(st) }
                )
            }
        }
    }
}

@Composable
private fun StationDirectoryCard(
    station: StationData.StationSummary,
    ngReady: Boolean,
    onClick: () -> Unit
) {
    val extras = LocalConsoleExtras.current
    val (badgeText, badgeBg, badgeFg) = when (station.kind) {
        StationData.StationKind.DISCRETE -> Triple(
            "${station.slotOrSegmentCount} ${AppStrings.badgeDiscrete()}",
            extras.successContainer,
            extras.onSuccessContainer
        )
        StationData.StationKind.MIX -> Triple(
            "${station.slotOrSegmentCount} SEG",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        StationData.StationKind.NG_MIX -> Triple(
            if (ngReady) "NG READY" else "NG KEY REQ",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        StationData.StationKind.UNSUPPORTED -> Triple(
            AppStrings.badgeUnsupported(),
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("station_card_${station.file}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when (station.kind) {
                    StationData.StationKind.DISCRETE -> Icons.Rounded.Radio
                    StationData.StationKind.MIX -> Icons.Rounded.Album
                    StationData.StationKind.NG_MIX -> Icons.Rounded.Lock
                    StationData.StationKind.UNSUPPORTED -> Icons.Rounded.VoiceOverOff
                },
                contentDescription = null,
                tint = when (station.kind) {
                    StationData.StationKind.DISCRETE -> MaterialTheme.colorScheme.primary
                    StationData.StationKind.MIX -> MaterialTheme.colorScheme.secondary
                    StationData.StationKind.NG_MIX -> MaterialTheme.colorScheme.primary
                    StationData.StationKind.UNSUPPORTED -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = station.friendly,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = station.file,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(text = badgeText, containerColor = badgeBg, contentColor = badgeFg)
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun StationDetailView(
    station: StationData.StationSummary,
    ngReady: Boolean,
    onBack: () -> Unit,
    contentPadding: PaddingValues
) {
    val sampleRate = if (station.kind == StationData.StationKind.NG_MIX) 44100 else 48000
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
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("station_detail_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = AppStrings.back()
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = station.friendly,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = station.file,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (station.kind == StationData.StationKind.NG_MIX && !ngReady) {
                item {
                    ConsoleCard(
                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ) {
                        Text(
                            text = AppStrings.errNgKeysMissing(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            if (station.slotNames.isEmpty()) {
                item {
                    ConsoleCard {
                        Text(
                            text = AppStrings.refTalk(station.friendly),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                item {
                    Text(
                        text = "${AppStrings.slotListTitle()} (${station.slotNames.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                    )
                }
                items(station.slotNames.withIndex().toList(), key = { it.value.name }) { (idx, slot) ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = String.format("%02d", idx + 1),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(28.dp)
                            )
                            Text(
                                text = slot.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = FormatUtils.formatSamplesDuration(slot.samples, sampleRate),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
