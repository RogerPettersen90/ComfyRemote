package com.comfyremote.ui

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.comfyremote.ComfyApplication
import com.comfyremote.data.model.GenParams
import com.comfyremote.data.model.GenType
import com.comfyremote.data.model.GenUiState
import com.comfyremote.data.model.MediaKind
import com.comfyremote.network.ComfyEvent
import com.comfyremote.network.WorkflowInjector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Bridges a single generation tab's UI to the [ComfyConnectionManager].
 * Owns one [GenUiState] per [GenType], so the three tabs keep independent
 * prompts, progress and results.
 */
class GenerationViewModel(app: Application) : AndroidViewModel(app) {

    private val appCtx = app as ComfyApplication
    private val connection get() = appCtx.connection

    // One state holder per tab, seeded with that mode's default parameters.
    private val states: Map<GenType, MutableStateFlow<GenUiState>> =
        GenType.entries.associateWith { MutableStateFlow(GenUiState(params = GenParams.defaults(it))) }

    // Tracks the in-flight generation coroutine per tab so it can be cancelled.
    private val jobs = mutableMapOf<GenType, Job>()

    fun uiState(type: GenType): StateFlow<GenUiState> = states.getValue(type).asStateFlow()

    fun onPromptChange(type: GenType, text: String) =
        states.getValue(type).update { it.copy(prompt = text) }

    fun onParamsChange(type: GenType, params: GenParams) =
        states.getValue(type).update { it.copy(params = params) }

    /**
     * Full generation lifecycle for one tab:
     *   load template → inject prompt → POST /prompt → stream /ws → resolve asset.
     */
    fun generate(type: GenType) {
        val flow = states.getValue(type)
        val prompt = flow.value.prompt
        if (prompt.isBlank() || flow.value.isBusy) return

        // Resolve a concrete seed: -1 ("random") becomes a fresh value per run.
        val params = flow.value.params.let {
            if (it.randomSeed) it.copy(seed = Random.nextLong(0, 1_000_000_000_000L)) else it
        }

        jobs[type] = viewModelScope.launch {
            flow.update { it.copy(phase = GenUiState.Phase.Queued, statusText = "Queuing…", error = null, result = null, progress = 0f, startedAtMs = System.currentTimeMillis()) }
            try {
                // 1) Read + inject the bundled template (off the main thread).
                val template = withContext(Dispatchers.IO) {
                    getApplication<Application>().assets.open(type.assetFile)
                        .bufferedReader().use { it.readText() }
                }
                val graph = WorkflowInjector.inject(template, prompt, params)

                // 2) Queue it.
                val promptId = connection.queuePrompt(graph)
                flow.update { it.copy(phase = GenUiState.Phase.Running, statusText = "Generating…") }

                // 3) Stream progress until Finished/Failed; capture the output.
                connection.observeProgress(promptId).collect { event ->
                    when (event) {
                        is ComfyEvent.Progress ->
                            flow.update { it.copy(progress = event.fraction, statusText = "Step ${event.step}/${event.total}") }
                        is ComfyEvent.NodeStarted ->
                            flow.update { it.copy(statusText = "Running node ${event.nodeId}…") }
                        is ComfyEvent.OutputReady ->
                            flow.update { it.copy(result = event.media) }
                        ComfyEvent.Finished -> {
                            // If the websocket never delivered the output (fast or
                            // cached run completing before we connected), fall back
                            // to the REST /history endpoint.
                            val media = flow.value.result ?: connection.fetchHistoryMedia(promptId)
                            flow.update {
                                if (media != null) it.copy(result = media, phase = GenUiState.Phase.Done, statusText = "Done", progress = 1f)
                                else it.copy(phase = GenUiState.Phase.Error, error = "Finished but no output was produced")
                            }
                        }
                        is ComfyEvent.Failed ->
                            flow.update { it.copy(phase = GenUiState.Phase.Error, error = event.reason) }
                    }
                }
            } catch (e: CancellationException) {
                throw e   // cancellation is handled by cancel(); never an error state
            } catch (e: Exception) {
                flow.update { it.copy(phase = GenUiState.Phase.Error, error = e.message ?: "Unknown error") }
            }
        }
    }

    /**
     * Abort an in-flight generation: tell the backend to stop, cancel the
     * local coroutine (which closes the websocket via awaitClose), and reset
     * the tab to idle.
     */
    fun cancel(type: GenType) {
        val flow = states.getValue(type)
        if (!flow.value.isBusy) return
        viewModelScope.launch { connection.interrupt() }
        jobs[type]?.cancel()
        flow.update { it.copy(phase = GenUiState.Phase.Idle, statusText = "", progress = 0f) }
    }

    /** Save the current result into the device's shared media collection. */
    fun saveResult(type: GenType, onResult: (Boolean) -> Unit) {
        val media = states.getValue(type).value.result ?: return onResult(false)
        viewModelScope.launch {
            val ok = runCatching {
                val bytes = connection.downloadBytes(media.url)
                withContext(Dispatchers.IO) { saveToMediaStore(media.filename, media.kind, bytes) }
            }.getOrDefault(false)
            onResult(ok)
        }
    }

    /** Writes bytes via MediaStore so it appears in Gallery / Music with no
     *  legacy WRITE_EXTERNAL_STORAGE permission on Android 10+. */
    private fun saveToMediaStore(filename: String, kind: MediaKind, bytes: ByteArray): Boolean {
        val resolver = getApplication<Application>().contentResolver
        val (collection, dir) = when (kind) {
            MediaKind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
            MediaKind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
            MediaKind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/ComfyRemote")
            }
        }
        val uri = resolver.insert(collection, values) ?: return false
        resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
        return true
    }
}
