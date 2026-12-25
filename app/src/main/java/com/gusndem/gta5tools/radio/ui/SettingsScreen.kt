package com.gusndem.gta5tools.radio.ui

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import com.gusndem.gta5tools.appVersionName
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.radio.core.AppLang
import com.gusndem.gta5tools.radio.core.AppStrings
import com.gusndem.gta5tools.radio.core.NgCipher
import com.gusndem.gta5tools.radio.ui.theme.LocalConsoleExtras
import com.gusndem.gta5tools.radio.ui.theme.MonoFontFamily

@Composable
fun SettingsScreen(
    state: FuzzyRadioUiState,
    viewModel: FuzzyRadioViewModel,
    contentPadding: PaddingValues
) {
    val extras = LocalConsoleExtras.current
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val en = state.lang == AppLang.EN
    var pendingNgAsset by remember { mutableStateOf<Pair<String, Int>?>(null) }

    val importNgLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val target = pendingNgAsset
        if (uri != null && target != null) {
            viewModel.importNgAsset(target.first, target.second, uri)
        }
        pendingNgAsset = null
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
                    text = AppStrings.settingsTitle(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (state.settingsError != null) {
                item {
                    AlertBanner(
                        message = state.settingsError,
                        isError = true,
                        onDismiss = { viewModel.clearSettingsMessages() }
                    )
                }
            }
            if (state.settingsMessage != null) {
                item {
                    AlertBanner(
                        message = state.settingsMessage,
                        isError = false,
                        onDismiss = { viewModel.clearSettingsMessages() }
                    )
                }
            }

            // Language & Theme Card
            item {
                ConsoleCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = AppStrings.langTitle(),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLang.entries.forEach { lang ->
                            FilterChip(
                                selected = state.lang == lang,
                                onClick = { viewModel.setLanguage(lang) },
                                label = { Text(lang.label) },
                                modifier = Modifier.testTag("lang_chip_${lang.code}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (state.darkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = AppStrings.themeTitle(),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.darkTheme,
                            onClick = { viewModel.setDarkTheme(true) },
                            label = { Text(AppStrings.themeDark()) },
                            modifier = Modifier.testTag("theme_dark_chip")
                        )
                        FilterChip(
                            selected = !state.darkTheme,
                            onClick = { viewModel.setDarkTheme(false) },
                            label = { Text(AppStrings.themeLight()) },
                            modifier = Modifier.testTag("theme_light_chip")
                        )
                    }
                }
            }

            // Bitrate Card
            item {
                ConsoleCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = AppStrings.bitrateTitle(),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = AppStrings.bitrateDesc(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(48000, 64000, 96000, 128000).forEach { br ->
                            FilterChip(
                                selected = state.bitrate == br,
                                onClick = { viewModel.setBitrate(br) },
                                label = { Text("${br / 1000}k") },
                                modifier = Modifier.testTag("bitrate_chip_${br / 1000}")
                            )
                        }
                    }
                }
            }

            // Auto Backup Card
            item {
                ConsoleCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { viewModel.setAutoBackup(!state.autoBackup) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Backup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = AppStrings.autoBackupTitle(),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = AppStrings.autoBackupDesc(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.autoBackup,
                            onCheckedChange = { viewModel.setAutoBackup(it) },
                            modifier = Modifier.testTag("auto_backup_switch_settings")
                        )
                    }
                }
            }

            // Engine Diagnostics Card
            item {
                ConsoleCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = AppStrings.engineTitle(),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    DiagnosticRow(if (en) "Application" else "Aplikasi", "GTA 5 Tools")
                    Spacer(modifier = Modifier.height(6.dp))
                    DiagnosticRow(if (en) "Version" else "Versi", appVersionName(context))
                    Spacer(modifier = Modifier.height(6.dp))
                    DiagnosticRow("Developer", "Gusndem")
                    Spacer(modifier = Modifier.height(6.dp))
                    DiagnosticRow("Platform", "Android")
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        try { uriHandler.openUri("https://www.facebook.com/gusndem.randem") }
                        catch (_: Exception) { android.widget.Toast.makeText(context, if (en) "Cannot open link" else "Tautan tidak dapat dibuka", android.widget.Toast.LENGTH_SHORT).show() }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Facebook • Gusndem Randem")
                    }
                }
            }

            // NG Key Assets Manager
            item {
                ConsoleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = AppStrings.ngTitle(),
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        StatusPill(
                            text = if (state.ngReady) AppStrings.loaded() else AppStrings.missing(),
                            containerColor = if (state.ngReady) extras.successContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (state.ngReady) extras.onSuccessContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            leadingDot = true
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = AppStrings.ngDesc(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NgCipher.EXPECTED_ASSETS.forEach { (name, size) ->
                            val isLoaded = state.ngAssets[name] == true
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (isLoaded) extras.success.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isLoaded) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = extras.success,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = name,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = MonoFontFamily
                                        )
                                        Text(
                                            text = FormatUtils.formatSize(size.toLong()),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            pendingNgAsset = name to size
                                            importNgLauncher.launch(arrayOf("*/*"))
                                        },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.UploadFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(AppStrings.btnImportNg())
                                    }
                                }
                            }
                        }
                    }
                    if (state.ngAssets.values.any { it }) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = { viewModel.clearNgAssets() }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(AppStrings.btnClearNg(), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // About Card
            item {
                ConsoleCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Radio,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = AppStrings.aboutTitle(),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = AppStrings.aboutBody(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
