package com.comfyremote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.comfyremote.ui.ComfyApp
import com.comfyremote.ui.theme.ComfyRemoteTheme

/** Single-activity host. All navigation is in-Compose. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ComfyRemoteTheme {
                ComfyApp()
            }
        }
    }
}
