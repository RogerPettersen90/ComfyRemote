package com.comfyremote.data.model

/**
 * Tunable generation parameters shown in each tab's "Advanced settings" panel.
 *
 * One flat struct covers all three modes; each [GenType] only uses the fields
 * relevant to its workflow (see [defaults] and which sliders the panel shows).
 * [WorkflowInjector] applies these into the graph by node `class_type`, so the
 * same struct drives every workflow without per-node wiring here.
 *
 * @property seed -1 means "randomize on every run"; any value >= 0 is fixed.
 * @property model server model name for the active workflow's main loader; empty
 *           means "use the template default". See [com.comfyremote.data.model.ModelLoaderSpec].
 */
data class GenParams(
    val steps: Int,
    val cfg: Float,
    val width: Int,
    val height: Int,
    val durationSec: Int,   // length in seconds (video clip length / music length)
    val bpm: Int,           // music tempo
    val fps: Int,           // video frame rate (used to derive frame count from durationSec)
    val seed: Long,
    val model: String = "",
    /** Music only: ACE-Step `generate_audio_codes`. Higher-fidelity (clearer
     *  vocals) at the cost of a slower text-encode pass. */
    val hiFiAudio: Boolean = false,
) {
    val randomSeed: Boolean get() = seed < 0

    companion object {
        /** Defaults for a tab's *default* workflow variant. Variant-specific
         *  defaults live on [WorkflowVariant.defaults]. */
        fun defaults(type: GenType): GenParams = Workflows.default(type).defaults
    }
}
