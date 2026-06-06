package com.comfyremote.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// A restrained, modern palette — deep indigo accent on near-black/near-white.
private val Accent = Color(0xFF6C5CE7)

private val DarkColors = darkColorScheme(
    primary = Accent,
    background = Color(0xFF0E0E12),
    surface = Color(0xFF16161C),
    surfaceVariant = Color(0xFF22222B),
)

private val LightColors = lightColorScheme(
    primary = Accent,
    background = Color(0xFFFAFAFC),
    surface = Color(0xFFFFFFFF),
)

/**
 * App theme. Uses Material You dynamic color on Android 12+ for a native feel,
 * falling back to the hand-tuned palette above on older devices.
 */
@Composable
fun ComfyRemoteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(colorScheme = colors, content = content)
}
