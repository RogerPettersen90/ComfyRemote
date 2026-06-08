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
import com.comfyremote.data.model.Workflows
import com.comfyremote.network.ComfyEvent
import com.comfyremote.network.WorkflowInjector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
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
    private val settings get() = appCtx.settings

    // One state holder per tab, seeded with that mode's default variant + params.
    private val states: Map<GenType, MutableStateFlow<GenUiState>> =
        GenType.entries.associateWith { type ->
            val variant = Workflows.default(type)
            MutableStateFlow(GenUiState(params = variant.defaults, variantId = variant.id))
        }

    // Installed-model options for each tab's active variant (empty if the
    // variant has no picker or the server is unreachable).
    private val modelOptions: Map<GenType, MutableStateFlow<List<String>>> =
        GenType.entries.associateWith { MutableStateFlow(emptyList<String>()) }

    // Tracks the in-flight generation coroutine per tab so it can be cancelled.
    private val jobs = mutableMapOf<GenType, Job>()
    // Debounced persistence job per tab (slider drags fire rapidly).
    private val saveJobs = mutableMapOf<GenType, Job>()

    init {
        // Restore persisted Advanced settings (variant + params) for each tab.
        viewModelScope.launch {
            GenType.entries.forEach { type ->
                settings.loadTabState(type)?.let { (variantId, params) ->
                    states.getValue(type).update { it.copy(variantId = variantId, params = params) }
                }
            }
        }
    }

    fun uiState(type: GenType): StateFlow<GenUiState> = states.getValue(type).asStateFlow()

    fun modelOptions(type: GenType): StateFlow<List<String>> = modelOptions.getValue(type).asStateFlow()

    fun onPromptChange(type: GenType, text: String) =
        states.getValue(type).update { it.copy(prompt = text) }

    fun onLyricsChange(type: GenType, text: String) =
        states.getValue(type).update { it.copy(lyrics = text) }

    fun onParamsChange(type: GenType, params: GenParams) {
        states.getValue(type).update { it.copy(params = params) }
        persist(type)
    }

    /** Switch this tab's workflow; resets params to the new variant's defaults. */
    fun onVariantChange(type: GenType, variantId: String) {
        val variant = Workflows.variant(type, variantId)
        states.getValue(type).update { it.copy(variantId = variantId, params = variant.defaults) }
        persist(type)
        refreshModels(type)
    }

    fun onModelChange(type: GenType, model: String) {
        states.getValue(type).update { it.copy(params = it.params.copy(model = model)) }
        persist(type)
    }

    /** Fetch the installed-model list for this tab's active variant. */
    fun refreshModels(type: GenType) {
        val variant = Workflows.variant(type, states.getValue(type).value.variantId)
        val spec = variant.modelLoader
        if (spec == null) {
            modelOptions.getValue(type).value = emptyList()
            return
        }
        viewModelScope.launch {
            modelOptions.getValue(type).value = connection.fetchModelOptions(spec.objectInfoKey, spec.inputName)
        }
    }

    private fun persist(type: GenType) {
        saveJobs[type]?.cancel()
        saveJobs[type] = viewModelScope.launch {
            delay(300)   // coalesce bursts of slider changes into one write
            val s = states.getValue(type).value
            settings.saveTabState(type, s.variantId, s.params)
        }
    }

    /**
     * Full generation lifecycle for one tab:
     *   load template → inject prompt → POST /prompt → stream /ws → resolve asset.
     */
    fun generate(type: GenType) {
        val flow = states.getValue(type)
        val prompt = flow.value.prompt
        val lyrics = flow.value.lyrics
        if (prompt.isBlank() || flow.value.isBusy) return

        val variant = Workflows.variant(type, flow.value.variantId)
        // Resolve a concrete seed: -1 ("random") becomes a fresh value per run.
        val params = flow.value.params.let {
            if (it.randomSeed) it.copy(seed = Random.nextLong(0, 1_000_000_000_000L)) else it
        }

        jobs[type] = viewModelScope.launch {
            flow.update { it.copy(phase = GenUiState.Phase.Queued, statusText = "Queuing…", error = null, result = null, progress = 0f, startedAtMs = System.currentTimeMillis()) }
            try {
                // 1) Read + inject the bundled template (off the main thread).
                val template = withContext(Dispatchers.IO) {
                    getApplication<Application>().assets.open(variant.assetFile)
                        .bufferedReader().use { it.readText() }
                }
                val graph = WorkflowInjector.inject(template, prompt, params, variant.modelLoader, lyrics)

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
     * Abort an in-flight generation: tell the backend to stop, then tear down
     * the local coroutine. We surface a brief "Cancelling…" state because
     * ComfyUI's `/interrupt` only takes effect at the next sampler-step
     * boundary, so on a slow step the stop isn't instantaneous server-side.
     */
    fun cancel(type: GenType) {
        val flow = states.getValue(type)
        if (!flow.value.isBusy || flow.value.isCancelling) return
        flow.update { it.copy(phase = GenUiState.Phase.Cancelling, statusText = "Cancelling…") }
        viewModelScope.launch {
            runCatching { connection.interrupt() }
            jobs[type]?.cancelAndJoin()
            flow.update { it.copy(phase = GenUiState.Phase.Idle, statusText = "", progress = 0f, startedAtMs = 0L) }
        }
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
