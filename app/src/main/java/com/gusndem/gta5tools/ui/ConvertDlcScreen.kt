package com.gusndem.gta5tools.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.rpfeditor.AppHelpers
import com.gusndem.gta5tools.ui.theme.SuccessColor

@Composable
internal fun ConvertDlcScreen(
    controller: RpfEditorController,
    onPickPedFiles: () -> Unit,
    onSaveToDlcPacks: () -> Unit,
    onSaveStandaloneDlc: () -> Unit,
    modifier: Modifier = Modifier
) {
    val en = controller.isEnglish
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = tr(en, "Konversi Ped ke DLC", "Convert Ped to DLC"),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = tr(
                    en,
                    "Pilih file .ydd dan .ytd (wajib), serta .ymt/.yft jika ada, untuk membuat dlc.rpf.",
                    "Pick .ydd and .ytd (required), plus optional .ymt/.yft files, to generate dlc.rpf."
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // File selector card
        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPickPedFiles,
                    modifier = Modifier.fillMaxWidth().testTag("pick_ped_files_button"),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr(en, "Pilih File Ped", "Select Ped Files"))
                }
                Spacer(Modifier.height(2.dp))
                listOf("ydd", "ytd", "ymt", "yft").forEach { ext ->
                    val file = controller.convertFiles[ext]
                    val required = ext == "ydd" || ext == "ytd"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (file != null) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (file != null) SuccessColor else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ".$ext" + if (required) tr(en, " (wajib)", " (required)") else tr(en, " (opsional)", " (optional)"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                            )
                            if (file != null) {
                                Text(
                                    text = "${controller.convertOriginalNames[ext] ?: file.name} (${AppHelpers.formatSize(file.length())})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Ped config card
        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = controller.convertPedName,
                    onValueChange = { controller.convertPedName = it },
                    modifier = Modifier.fillMaxWidth().testTag("ped_name_input"),
                    label = { Text(tr(en, "Nama Ped", "Ped Name")) },
                    placeholder = { Text("contoh: my_ped") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = controller.convertFemale,
                        onClick = { controller.convertFemale = true },
                        modifier = Modifier.weight(1f).testTag("gender_female_chip"),
                        label = { Text(tr(en, "Perempuan", "Female")) }
                    )
                    FilterChip(
                        selected = !controller.convertFemale,
                        onClick = { controller.convertFemale = false },
                        modifier = Modifier.weight(1f).testTag("gender_male_chip"),
                        label = { Text(tr(en, "Laki-laki", "Male")) }
                    )
                }
            }
        }

        // Save buttons
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onSaveToDlcPacks,
                modifier = Modifier.fillMaxWidth().testTag("save_dlcpacks_button"),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr(en, "Simpan ke Folder dlcpacks", "Save to dlcpacks Folder"))
            }
            OutlinedButton(
                onClick = onSaveStandaloneDlc,
                modifier = Modifier.fillMaxWidth().testTag("save_dlc_rpf_button"),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr(en, "Simpan dlc.rpf Saja", "Save dlc.rpf Only"))
            }
        }
    }
}
