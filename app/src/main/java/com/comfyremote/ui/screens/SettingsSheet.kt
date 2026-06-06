package com.comfyremote.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.comfyremote.ComfyApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Connection settings as a Material 3 modal bottom sheet. Lets the user enter
 * the backend base URL (e.g. http://100.x.x.x:8188) and test reachability.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(onDismiss: () -> Unit) {
    val app = LocalContext.current.applicationContext as ComfyApplication
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf<String?>(null) }

    // Prefill with the currently persisted value.
    LaunchedEffect(Unit) { url = app.settings.baseUrl.first() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Backend Connection", style = MaterialTheme.typography.titleLarge)
            Text(
                "Enter your ComfyUI server URL. Over Tailscale this is typically " +
                    "http://100.x.x.x:8188.",
                style = MaterialTheme.typography.bodySmall,
            )

            OutlinedTextField(
                value = url,
                onValueChange = { url = it; testResult = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Server URL") },
                placeholder = { Text("http://100.84.1.2:8188") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )

            testResult?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        scope.launch {
                            // Persist first so the ConnectionManager's lambda sees the new URL.
                            app.settings.setBaseUrl(url)
                            testResult = "Testing…"
                            testResult = if (app.connection.ping()) "✓ Connected" else "✗ Could not reach server"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Test Connection") }

                Button(
                    onClick = {
                        scope.launch {
                            app.settings.setBaseUrl(url)
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save") }
            }
        }
    }
}
