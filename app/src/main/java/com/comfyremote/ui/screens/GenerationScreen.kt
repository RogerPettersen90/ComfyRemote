package com.comfyremote.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.comfyremote.data.model.GenType
import com.comfyremote.ui.GenerationViewModel
import com.comfyremote.ui.components.AdvancedPanel
import com.comfyremote.ui.components.GenerationProgress
import com.comfyremote.ui.components.LyricsField
import com.comfyremote.ui.components.MediaOutput
import com.comfyremote.ui.components.PromptBar

/**
 * The one screen shared by all three tabs. It is a pure function of the
 * per-tab [com.comfyremote.data.model.GenUiState]: prompt input on top,
 * progress in the middle, media output filling the rest.
 */
@Composable
fun GenerationScreen(
    type: GenType,
    viewModel: GenerationViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState(type).collectAsStateWithLifecycle()
    val modelOptions by viewModel.modelOptions(type).collectAsStateWithLifecycle()

    // Load the installed-model list whenever the active workflow changes.
    LaunchedEffect(type, state.variantId) { viewModel.refreshModels(type) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1) Prompt entry + generate/cancel button
        PromptBar(
            prompt = state.prompt,
            placeholder = "Describe the ${type.title.lowercase()} you want…",
            canGenerate = state.canGenerate,
            isBusy = state.isBusy,
            isCancelling = state.isCancelling,
            onPromptChange = { viewModel.onPromptChange(type, it) },
            onGenerate = { viewModel.generate(type) },
            onCancel = { viewModel.cancel(type) },
        )

        // 1b) Lyrics input — Music tab only (empty → instrumental)
        if (type == GenType.MUSIC) {
            LyricsField(
                lyrics = state.lyrics,
                enabled = !state.isBusy,
                onLyricsChange = { viewModel.onLyricsChange(type, it) },
            )
        }

        // 2) Collapsible advanced parameters (disabled while a run is in flight)
        AdvancedPanel(
            type = type,
            variantId = state.variantId,
            params = state.params,
            modelOptions = modelOptions,
            enabled = !state.isBusy,
            onVariantChange = { viewModel.onVariantChange(type, it) },
            onModelChange = { viewModel.onModelChange(type, it) },
            onChange = { viewModel.onParamsChange(type, it) },
        )

        // 3) Live progress (only visible while busy)
        GenerationProgress(state = state)

        // 3) Result renderer (image / video / audio) + save action
        MediaOutput(
            state = state,
            onSave = { onSaved -> viewModel.saveResult(type, onSaved) },
        )
    }
}
