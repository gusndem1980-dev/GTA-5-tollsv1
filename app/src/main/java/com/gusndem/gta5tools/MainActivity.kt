package com.gusndem.gta5tools

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.gusndem.gta5tools.radio.RadioActivity
import com.gusndem.gta5tools.oiv.OivActivity
import com.gusndem.gta5tools.ui.theme.RpfEditorTheme
import com.gusndem.gta5tools.ui.theme.SuccessColor
import com.gusndem.gta5tools.ui.theme.WarningColor

private val DisplayFont = FontFamily(Font(R.font.space_grotesk))
private val BodyFont = FontFamily(Font(R.font.plus_jakarta_sans))
private val MonoFont = FontFamily(Font(R.font.jetbrains_mono))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            val view = LocalView.current

            var darkTheme by remember { mutableStateOf(AppPrefs.isDarkTheme(context)) }
            var isEnglish by remember { mutableStateOf(AppPrefs.isEnglish(context)) }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        darkTheme = AppPrefs.isDarkTheme(context)
                        isEnglish = AppPrefs.isEnglish(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            DisposableEffect(darkTheme, view) {
                val window = (view.context as? Activity)?.window
                if (window != null) {
                    val insetsController = WindowCompat.getInsetsController(window, view)
                    insetsController.isAppearanceLightStatusBars = !darkTheme
                    insetsController.isAppearanceLightNavigationBars = !darkTheme
                }
                onDispose {}
            }

            RpfEditorTheme(darkTheme = darkTheme) {
                DashboardScreen(
                    darkTheme = darkTheme,
                    isEnglish = isEnglish,
                    onToggleTheme = {
                        val next = !darkTheme
                        darkTheme = next
                        AppPrefs.setDarkTheme(context, next)
                    },
                    onToggleLanguage = {
                        val next = !isEnglish
                        isEnglish = next
                        AppPrefs.setEnglish(context, next)
                    },
                    onOpenRpfEditor = {
                        startActivity(Intent(this, EditorActivity::class.java))
                    },
                    onOpenStandaloneYtd = {
                        val intent = Intent(this, EditorActivity::class.java).apply {
                            putExtra(EditorActivity.EXTRA_OPEN_STANDALONE_YTD, true)
                        }
                        startActivity(intent)
                    },
                    onOpenRadioStudio = {
                        startActivity(Intent(this, RadioActivity::class.java))
                    },
                    onOpenOiv = { startActivity(Intent(this, OivActivity::class.java)) }
                )
            }
        }
    }
}

@Composable
private fun DashboardScreen(
    darkTheme: Boolean,
    isEnglish: Boolean,
    onToggleTheme: () -> Unit,
    onToggleLanguage: () -> Unit,
    onOpenRpfEditor: () -> Unit,
    onOpenStandaloneYtd: () -> Unit,
    onOpenRadioStudio: () -> Unit,
    onOpenOiv: () -> Unit
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        revealed = true
    }

    val backgroundColor = MaterialTheme.colorScheme.background
    val accentWash = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (darkTheme) 0.42f else 0.55f)
    val secondaryWash = if (darkTheme) Color(0xFF2D2212).copy(alpha = 0.25f) else Color(0xFFFEF3C7).copy(alpha = 0.45f)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = backgroundColor,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(accentWash, secondaryWash.copy(alpha = 0.12f), backgroundColor),
                        startY = 0f,
                        endY = 780f
                    )
                ),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = innerPadding.calculateTopPadding() + 18.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header row with app icon, title, theme toggle, and language toggle
                item {
                    DashboardHeader(
                        darkTheme = darkTheme,
                        isEnglish = isEnglish,
                        onToggleTheme = onToggleTheme,
                        onToggleLanguage = onToggleLanguage
                    )
                }

                // Section label
                item {
                    Text(
                        text = if (isEnglish) "MODDING TOOLS" else "ALAT MODDING",
                        fontFamily = MonoFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                    )
                }

                // 1. RPF Editor card
                item {
                    AnimatedVisibility(
                        visible = revealed,
                        enter = fadeIn() + slideInVertically(
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            initialOffsetY = { it / 4 }
                        )
                    ) {
                        ToolLaunchCard(
                            icon = Icons.Outlined.FolderZip,
                            accentColor = MaterialTheme.colorScheme.primary,
                            title = "RPF Editor",
                            subtitle = if (isEnglish) "Archive Browser & Converter" else "Browser Arsip & Konverter",
                            description = if (isEnglish) {
                                "Browse & edit RPF7 archives, fast PC→Android ASTC conversion, XML/PSO editor, Ped-to-DLC, and 3D viewer."
                            } else {
                                "Jelajahi & edit arsip RPF7, konversi cepat PC→Android ASTC, editor XML/PSO, Ped ke DLC, dan viewer 3D."
                            },
                            badges = listOf("RPF7", "ASTC", "3D"),
                            testTag = "open_rpf_editor_card",
                            onClick = onOpenRpfEditor
                        )
                    }
                }

                // 2. Standalone YTD Editor card
                item {
                    AnimatedVisibility(
                        visible = revealed,
                        enter = fadeIn() + slideInVertically(
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            initialOffsetY = { it / 3 }
                        )
                    ) {
                        ToolLaunchCard(
                            icon = Icons.Outlined.Image,
                            accentColor = Color(0xFF0EA5E9),
                            title = "YTD Editor",
                            subtitle = if (isEnglish) "Texture Dictionary Editor" else "Editor Tekstur",
                            description = if (isEnglish) {
                                "Open, preview, replace, convert and save YTD textures without opening an RPF archive."
                            } else {
                                "Buka, lihat, ganti, konversi, dan simpan tekstur YTD tanpa membuka arsip RPF."
                            },
                            badges = if (isEnglish) listOf("YTD", "DIRECT SAVE") else listOf("YTD", "SIMPAN LANGSUNG"),
                            testTag = "open_standalone_ytd_card",
                            onClick = onOpenStandaloneYtd
                        )
                    }
                }

                // 3. Radio Studio card
                item {
                    AnimatedVisibility(
                        visible = revealed,
                        enter = fadeIn() + slideInVertically(
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            initialOffsetY = { it / 2 }
                        )
                    ) {
                        ToolLaunchCard(
                            icon = Icons.Outlined.Radio,
                            accentColor = WarningColor,
                            title = "Radio Studio",
                            subtitle = if (isEnglish) "15 Stations • Direct In-Place Edit" else "15 Stasiun • Edit Langsung File Asli",
                            description = if (isEnglish) {
                                "Replace GTA V radio tracks directly in the original .rpf with automatic pre-edit backup and MP3→AWC conversion."
                            } else {
                                "Ganti lagu radio GTA V langsung di file .rpf asli dengan backup otomatis sebelum simpan dan konversi MP3→AWC."
                            },
                            badges = if (isEnglish) listOf("15 STATIONS", "AUTO-BACKUP", "AWC") else listOf("15 STASIUN", "AUTO-BACKUP", "AWC"),
                            testTag = "open_radio_studio_card",
                            onClick = onOpenRadioStudio
                        )
                    }
                }

                item {
                    ToolLaunchCard(
                        icon = Icons.Outlined.FolderZip,
                        accentColor = SuccessColor,
                        title = "OIV Installer",
                        subtitle = if (isEnglish) "Experimental package installer" else "Installer paket eksperimental",
                        description = if (isEnglish) "Preview OIV packages, install archive operations and restore verified RPF backups."
                            else "Preview paket OIV, install operasi arsip dan restore backup RPF terverifikasi.",
                        badges = listOf("OIV", "RPF7"),
                        testTag = "open_oiv_installer_card",
                        onClick = onOpenOiv
                    )
                }

                // Footer version + safety reminder
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    DashboardFooterNote(isEnglish = isEnglish)
                }
            }
        }
    }
}

@Composable
private fun DashboardHeader(
    darkTheme: Boolean,
    isEnglish: Boolean,
    onToggleTheme: () -> Unit,
    onToggleLanguage: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.size(52.dp),
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF867C7B),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_art),
                contentDescription = "GTA 5 Tools",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "GTA 5 Tools",
                fontFamily = DisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 23.sp,
                lineHeight = 27.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "v${appVersionName(LocalContext.current)} • Gusndem",
                fontFamily = MonoFont,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                onClick = onToggleLanguage,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("dashboard_lang_toggle"),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = if (isEnglish) "Switch language to Indonesian" else "Ubah bahasa ke Inggris",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isEnglish) "EN" else "ID",
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            IconButton(
                onClick = onToggleTheme,
                modifier = Modifier.testTag("dashboard_theme_toggle")
            ) {
                Icon(
                    imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = if (isEnglish) {
                        if (darkTheme) "Switch to light theme" else "Switch to dark theme"
                    } else {
                        if (darkTheme) "Ganti ke tema terang" else "Ganti ke tema gelap"
                    },
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun OfflineStatusCard(isEnglish: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(10.dp),
                color = SuccessColor.copy(alpha = 0.14f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.OfflineBolt,
                        contentDescription = null,
                        tint = SuccessColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isEnglish) "100% Offline • Local Processing" else "100% Offline • Proses Lokal",
                    fontFamily = BodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isEnglish) {
                        "No internet or cloud required. Always keep a backup before editing game files."
                    } else {
                        "Tanpa internet atau cloud. Selalu simpan cadangan sebelum mengedit file game."
                    },
                    fontFamily = BodyFont,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolLaunchCard(
    icon: ImageVector,
    accentColor: Color,
    title: String,
    subtitle: String,
    description: String,
    badges: List<String>,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = accentColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            fontFamily = BodyFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = if (title.isNotEmpty()) title else null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = description,
                    fontFamily = BodyFont,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(6.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    badges.forEach { badge ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = badge,
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardFooterNote(isEnglish: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = if (isEnglish) {
                "Keep a backup of your original game files before editing."
            } else {
                "Simpan cadangan file game asli sebelum mengedit."
            },
            fontFamily = BodyFont,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal fun appVersionName(context: android.content.Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "Unknown"
