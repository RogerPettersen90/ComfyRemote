package com.comfyremote.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Prompt input + primary "Generate" action. Stateless: the caller owns the
 * text and supplies the enable/busy flags.
 */
@Composable
fun PromptBar(
    prompt: String,
    placeholder: String,
    canGenerate: Boolean,
    isBusy: Boolean,
    isCancelling: Boolean,
    onPromptChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = prompt,
            onValueChange = onPromptChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Prompt") },
            placeholder = { Text(placeholder) },
            minLines = 3,
            maxLines = 6,
            enabled = !isBusy,
        )

        // While busy the primary button becomes a Cancel action (calls /interrupt);
        // otherwise it triggers generation. Once cancellation is requested the
        // button locks into a "Cancelling…" state until the run actually stops.
        if (isBusy) {
            Button(
                onClick = onCancel,
                enabled = !isCancelling,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                if (isCancelling) {
                    Text("  Cancelling…")
                } else {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("  Cancel")
                }
            }
        } else {
            Button(
                onClick = onGenerate,
                enabled = canGenerate,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                Text("  Generate")
            }
        }
    }
}

/**
 * Optional lyrics input for the Music tab. ACE-Step only sings when the model's
 * `lyrics` field is populated; left empty it produces an instrumental track.
 * Section tags like `[verse]` / `[chorus]` / `[bridge]` shape the structure.
 */
@Composable
fun LyricsField(
    lyrics: String,
    enabled: Boolean,
    onLyricsChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = lyrics,
        onValueChange = onLyricsChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text("Lyrics (optional)") },
        placeholder = { Text("Leave empty for instrumental.\n[verse]\n…\n[chorus]\n…") },
        minLines = 3,
        maxLines = 10,
        enabled = enabled,
    )
}
