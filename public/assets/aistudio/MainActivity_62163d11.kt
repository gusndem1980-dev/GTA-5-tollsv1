package com.gusndem.gta5tools

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gusndem.gta5tools.radio.RadioActivity
import com.gusndem.gta5tools.ui.theme.RpfEditorTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RpfEditorTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Text("GTA 5 Tools", style = MaterialTheme.typography.headlineLarge)
                        Text("Modding workspace  •  v1.0.0", style = MaterialTheme.typography.bodyMedium)
                        ToolCard("RPF Editor", "Archives, YTD textures, 3D models, XML and DLC") {
                            startActivity(Intent(this@MainActivity, EditorActivity::class.java))
                        }
                        ToolCard("Radio Studio", "Radio stations, AWC audio and conversion tools") {
                            startActivity(Intent(this@MainActivity, RadioActivity::class.java))
                        }
                        Text("Use backup copies of game files before editing.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCard(title: String, description: String, open: () -> Unit) {
    Card(onClick = open, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(description, style = MaterialTheme.typography.bodyMedium)
            Text("Open", color = MaterialTheme.colorScheme.primary)
        }
    }
}
