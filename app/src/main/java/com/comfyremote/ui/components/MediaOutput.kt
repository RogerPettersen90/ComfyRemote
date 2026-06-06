package com.comfyremote.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.comfyremote.data.model.GenUiState
import com.comfyremote.data.model.GeneratedMedia
import com.comfyremote.data.model.MediaKind

/**
 * Renders the generation result, dispatching to the right player by [MediaKind],
 * plus a "Save to Device" action and an inline error state.
 */
@Composable
fun MediaOutput(
    state: GenUiState,
    onSave: ((Boolean) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            state.error != null -> ErrorCard(state.error)
            state.result != null -> {
                ResultRenderer(state.result)
                SaveButton(onSave)
            }
        }
    }
}

@Composable
private fun ResultRenderer(media: GeneratedMedia) {
    val shape = RoundedCornerShape(16.dp)
    when (media.kind) {
        MediaKind.IMAGE -> AsyncImage(
            model = media.url,
            contentDescription = "Generated image",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 480.dp)
                .clip(shape),
        )
        MediaKind.VIDEO -> VideoPlayer(media.url, loop = true, modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(shape))
        MediaKind.AUDIO -> AudioPlayer(media.url, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * Lightweight looping video player backed by ExoPlayer. The player is remembered
 * across recompositions and released when it leaves composition.
 */
@OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(url: String, loop: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = rememberExoPlayer(url, loop = loop, autoPlay = true)
    AndroidView(
        modifier = modifier,
        factory = {
            PlayerView(context).apply {
                this.player = player
                useController = false   // minimalist: tap-free looping clip
            }
        },
    )
}

/** Minimalist audio player: ExoPlayer engine + Media3's compact controller (play/pause + seek bar). */
@OptIn(UnstableApi::class)
@Composable
private fun AudioPlayer(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = rememberExoPlayer(url, loop = false, autoPlay = false)
    AndroidView(
        modifier = modifier,
        factory = {
            PlayerView(context).apply {
                this.player = player
                useController = true
                showController()
                controllerShowTimeoutMs = 0   // keep transport bar always visible for audio
            }
        },
    )
}

/** Creates and lifecycle-manages an ExoPlayer for [url]. */
@Composable
private fun rememberExoPlayer(url: String, loop: Boolean, autoPlay: Boolean): ExoPlayer {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            repeatMode = if (loop) ExoPlayer.REPEAT_MODE_ALL else ExoPlayer.REPEAT_MODE_OFF
            playWhenReady = autoPlay
            prepare()
        }
    }
    androidx.compose.runtime.DisposableEffect(player) {
        onDispose { player.release() }
    }
    return player
}

@Composable
private fun SaveButton(onSave: ((Boolean) -> Unit) -> Unit) {
    var status by remember { mutableStateOf<String?>(null) }
    Column {
        OutlinedButton(
            onClick = { onSave { ok -> status = if (ok) "Saved to device" else "Save failed" } },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Outlined.Download, contentDescription = null)
            Text("  Save to Device")
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
private fun ErrorCard(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
