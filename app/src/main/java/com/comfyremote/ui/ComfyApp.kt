package com.comfyremote.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.comfyremote.data.model.GenType
import com.comfyremote.ui.screens.GenerationScreen
import com.comfyremote.ui.screens.SettingsSheet

/**
 * Top-level shell: Material 3 [Scaffold] with a center title bar, a bottom
 * [NavigationBar] for the Image / Video / Music tri-view, and a settings sheet.
 *
 * One shared [GenerationViewModel] backs all three tabs (it keeps per-tab
 * state internally), so switching tabs preserves in-flight generations.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComfyApp(viewModel: GenerationViewModel = viewModel()) {
    var selectedTab by remember { mutableStateOf(GenType.IMAGE) }
    var showSettings by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("ComfyRemote") },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                GenType.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = tab == selectedTab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon(), contentDescription = tab.title) },
                        label = { Text(tab.title) },
                    )
                }
            }
        },
    ) { innerPadding ->
        // The screen is generic; it adapts its renderer to the selected GenType.
        GenerationScreen(
            type = selectedTab,
            viewModel = viewModel,
            modifier = Modifier.padding(innerPadding),
        )
    }

    if (showSettings) {
        SettingsSheet(onDismiss = { showSettings = false })
    }
}

private fun GenType.icon(): ImageVector = when (this) {
    GenType.IMAGE -> Icons.Outlined.Image
    GenType.VIDEO -> Icons.Outlined.Movie
    GenType.MUSIC -> Icons.Outlined.GraphicEq
}
