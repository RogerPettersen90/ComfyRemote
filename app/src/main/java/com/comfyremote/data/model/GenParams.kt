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
) {
    val randomSeed: Boolean get() = seed < 0

    companion object {
        fun defaults(type: GenType): GenParams = when (type) {
            GenType.IMAGE -> GenParams(steps = 20, cfg = 7f, width = 1024, height = 1024, durationSec = 0, bpm = 0, fps = 0, seed = -1)
            GenType.VIDEO -> GenParams(steps = 8, cfg = 3.5f, width = 480, height = 480, durationSec = 2, bpm = 0, fps = 16, seed = -1)
            GenType.MUSIC -> GenParams(steps = 12, cfg = 2f, width = 0, height = 0, durationSec = 15, bpm = 120, fps = 0, seed = -1)
        }
    }
}
