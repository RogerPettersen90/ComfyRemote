package com.comfyremote.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.comfyremote.data.model.GenUiState
import kotlinx.coroutines.delay

/**
 * Sleek, minimal progress block: an animated linear bar, a status line, and a
 * live elapsed-time readout.
 *
 * The elapsed clock matters because heavy runs (e.g. 720p video) can take
 * minutes per sampler step — without a ticking timer the UI looks frozen on
 * "Step 1" even though it's working. The bar is indeterminate until the first
 * step arrives, then becomes a smooth determinate bar.
 */
@Composable
fun GenerationProgress(state: GenUiState, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = state.isBusy) {
        val animated by animateFloatAsState(targetValue = state.progress, label = "progress")

        // Tick once per second while busy so the elapsed readout advances even
        // when no progress event has arrived yet.
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(state.isBusy) {
            while (state.isBusy) {
                nowMs = System.currentTimeMillis()
                delay(1000)
            }
        }
        val elapsed = if (state.startedAtMs > 0) ((nowMs - state.startedAtMs) / 1000).coerceAtLeast(0) else 0

        // Linear ETA from progress so far: once we're a little way in, project
        // the remaining time. Hidden early on (and while cancelling) where the
        // estimate would be wild or meaningless.
        val eta: Long? = if (!state.isCancelling && state.progress in 0.05f..0.999f && elapsed >= 2)
            (elapsed * (1f - state.progress) / state.progress).toLong()
        else null

        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.progress > 0f) {
                LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            val tail = "  ·  ${fmtElapsed(elapsed)}" + (eta?.let { "  ·  ~${fmtElapsed(it)} left" } ?: "")
            Text(
                text = state.statusText.ifEmpty { "Working…" } + tail,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun fmtElapsed(s: Long): String = "%d:%02d".format(s / 60, s % 60)
