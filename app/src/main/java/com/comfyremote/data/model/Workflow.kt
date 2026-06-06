package com.comfyremote.data.model

/**
 * Which loader node in a workflow holds the user-selectable "main model", so the
 * model picker can list the server's options for it and inject the choice back in.
 *
 * Only workflows whose main model lives in a single loader node are pickable;
 * multi-model graphs (e.g. WAN's dual high/low UNETLoader) leave this null and
 * simply use their template defaults.
 *
 * @property nodeClass the ComfyUI `class_type` to target (e.g. "CheckpointLoaderSimple")
 * @property inputName the combo input on that node holding the model name (e.g. "ckpt_name")
 * @property objectInfoKey the `/object_info/{key}` to query for the option list (defaults to [nodeClass])
 */
data class ModelLoaderSpec(
    val nodeClass: String,
    val inputName: String,
    val objectInfoKey: String = nodeClass,
)

/**
 * A selectable workflow for a [GenType]. Each maps to one bundled API-format
 * template in `assets/` and carries its own default [GenParams] (different
 * models want very different step counts / frame rates).
 */
data class WorkflowVariant(
    val id: String,
    val label: String,
    val assetFile: String,
    val defaults: GenParams,
    /** Non-null if this workflow exposes a server-model picker. */
    val modelLoader: ModelLoaderSpec? = null,
    /** Latent temporal stride: frame count must be `stride·n + 1` (WAN=4, LTX=8). */
    val temporalStride: Int = 4,
    /** Whether this model is VRAM-heavy at higher resolutions (drives the
     *  "heavy — minutes per step" cost warning on the video tab). */
    val vramHeavy: Boolean = false,
)

/**
 * Registry of the workflow variants the app ships, grouped by [GenType]. The
 * first entry of each group is that tab's default.
 */
object Workflows {

    private val CHECKPOINT = ModelLoaderSpec("CheckpointLoaderSimple", "ckpt_name")

    private val byType: Map<GenType, List<WorkflowVariant>> = mapOf(
        GenType.IMAGE to listOf(
            WorkflowVariant(
                id = "sdxl",
                label = "SDXL",
                assetFile = "image_workflow.json",
                defaults = GenParams(steps = 20, cfg = 7f, width = 1024, height = 1024, durationSec = 0, bpm = 0, fps = 0, seed = -1),
                modelLoader = CHECKPOINT,
            ),
        ),
        GenType.VIDEO to listOf(
            WorkflowVariant(
                id = "wan22",
                label = "WAN 2.2 14B",
                assetFile = "video_workflow.json",
                defaults = GenParams(steps = 8, cfg = 3.5f, width = 480, height = 480, durationSec = 2, bpm = 0, fps = 16, seed = -1),
                modelLoader = null,   // dual high/low UNETLoader — not pickable
                temporalStride = 4,
                vramHeavy = true,     // 14B fp8 spills past ~480p on 24 GB
            ),
            WorkflowVariant(
                id = "ltx2",
                label = "LTX-2 (fast)",
                assetFile = "video_ltx2_workflow.json",
                defaults = GenParams(steps = 20, cfg = 3f, width = 768, height = 512, durationSec = 2, bpm = 0, fps = 25, seed = -1),
                modelLoader = CHECKPOINT,
                temporalStride = 8,
                vramHeavy = false,
            ),
        ),
        GenType.MUSIC to listOf(
            WorkflowVariant(
                id = "ace15",
                label = "ACE-Step 1.5",
                assetFile = "music_workflow.json",
                defaults = GenParams(steps = 12, cfg = 2f, width = 0, height = 0, durationSec = 15, bpm = 120, fps = 0, seed = -1),
                modelLoader = null,
            ),
        ),
    )

    fun variants(type: GenType): List<WorkflowVariant> = byType.getValue(type)

    fun default(type: GenType): WorkflowVariant = variants(type).first()

    /** Look up a variant by id, falling back to the type's default if unknown. */
    fun variant(type: GenType, id: String?): WorkflowVariant =
        variants(type).firstOrNull { it.id == id } ?: default(type)
}
