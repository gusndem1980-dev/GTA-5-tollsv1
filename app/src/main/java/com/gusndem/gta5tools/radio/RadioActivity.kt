package com.gusndem.gta5tools.radio

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gusndem.gta5tools.radio.core.AppStrings
import com.gusndem.gta5tools.radio.ui.FuzzyRadioViewModel
import com.gusndem.gta5tools.radio.ui.MainTab
import com.gusndem.gta5tools.radio.ui.SettingsScreen
import com.gusndem.gta5tools.radio.ui.StationsScreen
import com.gusndem.gta5tools.radio.ui.StudioScreen
import com.gusndem.gta5tools.radio.ui.ToolsScreen
import com.gusndem.gta5tools.radio.ui.theme.FuzzyRadioTheme

class RadioActivity : ComponentActivity() {
    private val viewModel: FuzzyRadioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            DisposableEffect(state.keepScreenOn) {
                if (state.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            FuzzyRadioTheme(darkTheme = state.darkTheme) {
                FuzzyRadioApp(
                    viewModel = viewModel
                )
            }
        }
    }
}

private data class NavTabItem(
    val tab: MainTab,
    val label: () -> String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_ITEMS = listOf(
    NavTabItem(
        tab = MainTab.STUDIO,
        label = { AppStrings.tabStudio() },
        selectedIcon = Icons.Rounded.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_tab_studio"
    ),
    NavTabItem(
        tab = MainTab.TOOLS,
        label = { AppStrings.tabTools() },
        selectedIcon = Icons.Rounded.SwapHoriz,
        unselectedIcon = Icons.Outlined.SwapHoriz,
        testTag = "nav_tab_tools"
    ),
    NavTabItem(
        tab = MainTab.STATIONS,
        label = { AppStrings.tabStations() },
        selectedIcon = Icons.Rounded.Radio,
        unselectedIcon = Icons.Outlined.Radio,
        testTag = "nav_tab_stations"
    ),
    NavTabItem(
        tab = MainTab.SETTINGS,
        label = { AppStrings.tabSettings() },
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_tab_settings"
    )
)

@Composable
private fun FuzzyRadioApp(viewModel: FuzzyRadioViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BoxWithConstraints(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = state.activeTab == item.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label()
                                    )
                                },
                                label = { Text(item.label()) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                    TabContent(
                        state = state,
                        viewModel = viewModel,
                        contentPadding = innerPadding
                    )
                }
            }
        } else {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = state.activeTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label()
                                    )
                                },
                                label = { Text(item.label()) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            ) { innerPadding ->
                TabContent(
                    state = state,
                    viewModel = viewModel,
                    contentPadding = innerPadding
                )
            }
        }
    }
}

@Composable
private fun TabContent(
    state: com.gusndem.gta5tools.radio.ui.FuzzyRadioUiState,
    viewModel: FuzzyRadioViewModel,
    contentPadding: PaddingValues
) {
    when (state.activeTab) {
        MainTab.STUDIO -> StudioScreen(state = state, viewModel = viewModel, contentPadding = contentPadding)
        MainTab.TOOLS -> ToolsScreen(state = state, viewModel = viewModel, contentPadding = contentPadding)
        MainTab.STATIONS -> StationsScreen(state = state, viewModel = viewModel, contentPadding = contentPadding)
        MainTab.SETTINGS -> SettingsScreen(state = state, viewModel = viewModel, contentPadding = contentPadding)
    }
}
