package com.gusndem.gta5tools.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun XmlEditorScreen(
    state: XmlEditorState,
    controller: RpfEditorController
) {
    val en = controller.isEnglish
    var searchText by remember { mutableStateOf("") }
    var lastMatch by remember { mutableIntStateOf(-1) }
    var showSearch by remember { mutableStateOf(false) }

    BackHandler { controller.closeXmlEditor() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { controller.closeXmlEditor() }, modifier = Modifier.testTag("close_xml_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr(en, "Kembali", "Back"))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title + if (state.isDirty) " •" else "",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val modeTag = when {
                            state.isPso -> "PSO • "
                            state.isPlainText -> state.title.substringAfterLast('.', "TXT").uppercase() + " • "
                            else -> "XML • "
                        }
                        Text(
                            text = modeTag + state.path,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Rounded.Search, contentDescription = tr(en, "Cari", "Search"))
                    }
                    if (!state.isPlainText) {
                        IconButton(onClick = { controller.checkXmlEditor() }) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = tr(en, "Cek XML", "Validate XML"))
                        }
                        IconButton(onClick = { controller.formatXmlEditor() }) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = tr(en, "Rapikan", "Format"))
                        }
                    }
                    IconButton(onClick = { controller.saveXmlEditor() }, modifier = Modifier.testTag("save_xml_button")) {
                        Icon(
                            Icons.Rounded.Save,
                            contentDescription = tr(en, "Simpan", "Save"),
                            tint = if (state.isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (showSearch) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it; lastMatch = -1 },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(tr(en, "Cari teks…", "Find text…")) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            textStyle = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = {
                            if (searchText.isNotEmpty()) {
                                val start = if (lastMatch >= 0) lastMatch + 1 else 0
                                val idx = state.text.indexOf(searchText, start, ignoreCase = true)
                                    .let { if (it < 0) state.text.indexOf(searchText, 0, ignoreCase = true) else it }
                                if (idx >= 0) {
                                    lastMatch = idx
                                    val line = state.text.substring(0, idx).count { it == '\n' } + 1
                                    controller.toast("Ditemukan di baris $line", "Found at line $line")
                                } else {
                                    controller.toast("Tidak ditemukan.", "Not found.")
                                }
                            }
                        }) {
                            Text(tr(en, "Berikut", "Next"))
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TextField(
            value = state.text,
            onValueChange = { controller.xmlEditor = state.copy(text = it) },
            modifier = Modifier.fillMaxSize().weight(1f).testTag("xml_text_field"),
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onBackground
            ),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.background,
                unfocusedContainerColor = MaterialTheme.colorScheme.background,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            )
        )
    }
}
