package com.comfyremote.data.model

/**
 * The three generation modes the app supports. Each maps to a bundled
 * API-format workflow JSON in `assets/` and a media renderer.
 */
enum class GenType(
    val title: String,
    val assetFile: String,
) {
    IMAGE("Image", "image_workflow.json"),
    VIDEO("Video", "video_workflow.json"),
    MUSIC("Music", "music_workflow.json"),
}

/**
 * Kind of asset produced by the backend. Drives which renderer the UI shows
 * and how we save the file. Derived from the ComfyUI output node's key
 * ("images" / "gifs" / "audio") and/or the file extension.
 */
enum class MediaKind { IMAGE, VIDEO, AUDIO }

/**
 * A single generated artifact, already resolved to an absolute `/view` URL
 * on the backend so Coil / ExoPlayer can stream it directly.
 */
data class GeneratedMedia(
    val url: String,
    val filename: String,
    val kind: MediaKind,
)

/**
 * The full, immutable UI state for one generation tab. The ViewModel emits
 * this as a StateFlow; Compose recomposes off it. Keeping everything in one
 * data class makes the screen a pure function of state.
 */
data class GenUiState(
    val prompt: String = "",
    /** Optional song lyrics (Music tab only). Empty → instrumental track. */
    val lyrics: String = "",
    val params: GenParams = GenParams.defaults(GenType.IMAGE),
    /** Id of the selected [com.comfyremote.data.model.WorkflowVariant] for this tab. */
    val variantId: String = "",
    val phase: Phase = Phase.Idle,
    /** 0f..1f sampler progress, only meaningful while [Phase.Running]. */
    val progress: Float = 0f,
    /** Human-readable status line, e.g. "Sampling…" or the node being run. */
    val statusText: String = "",
    val result: GeneratedMedia? = null,
    val error: String? = null,
    /** Wall-clock start of the current run (epoch ms); 0 when idle. Drives the
     *  elapsed-time readout so long, slow steps still look alive. */
    val startedAtMs: Long = 0L,
) {
    enum class Phase { Idle, Queued, Running, Cancelling, Done, Error }

    /** True while a run is queued, executing, or being torn down — the UI stays
     *  in its "working" layout (cancel button, locked params) throughout. */
    val isBusy: Boolean get() = phase == Phase.Queued || phase == Phase.Running || phase == Phase.Cancelling
    val isCancelling: Boolean get() = phase == Phase.Cancelling
    val canGenerate: Boolean get() = !isBusy && prompt.isNotBlank()
}
