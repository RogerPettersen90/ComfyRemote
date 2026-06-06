package com.comfyremote.network

import com.comfyremote.data.model.GenParams
import com.comfyremote.data.model.ModelLoaderSpec
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Turns a bundled *template* workflow into a ready-to-POST payload by swapping
 * the user's prompt into the correct node.
 *
 * ComfyUI's "Save (API Format)" export is a flat JSON object keyed by node id:
 *
 * ```
 * {
 *   "6": { "class_type": "CLIPTextEncode",
 *          "inputs": { "text": "a cat", "clip": ["4", 1] },
 *          "_meta": { "title": "Positive Prompt" } },
 *   "7": { "class_type": "CLIPTextEncode",
 *          "inputs": { "text": "blurry, ugly" },
 *          "_meta": { "title": "Negative Prompt" } },
 *   ...
 * }
 * ```
 *
 * We support two injection strategies, in priority order:
 *
 *  1. **Placeholder token** — if the raw template contains the literal token
 *     [PROMPT_TOKEN] anywhere, we string-replace it. This is the most robust
 *     and explicit approach: you control exactly where the prompt lands when
 *     you author the template, regardless of node titles or class types.
 *
 *  2. **Node heuristic** — otherwise we scan for `CLIPTextEncode` nodes and
 *     inject into the "positive" one, identified (best-effort) by its
 *     `_meta.title`, falling back to the first non-negative encoder.
 *
 * The class is stateless and pure — easy to unit test without a device.
 */
object WorkflowInjector {

    /** Author this token into a template node's text field to pin injection. */
    const val PROMPT_TOKEN = "%%PROMPT%%"

    /**
     * @param templateJson raw contents of an assets workflow json file
     * @param prompt       the positive prompt typed by the user
     * @return a JSONObject (the node graph) ready to wrap in a /prompt request
     * @throws WorkflowException if no injection point can be found
     */
    fun inject(
        templateJson: String,
        prompt: String,
        params: GenParams? = null,
        modelLoader: ModelLoaderSpec? = null,
    ): JSONObject {
        val graph: JSONObject
        // Strategy 1: explicit placeholder token in the raw text.
        if (templateJson.contains(PROMPT_TOKEN)) {
            // JSON-escape the user text so quotes/newlines can't break the JSON.
            val escaped = JSONObject.quote(prompt).let { it.substring(1, it.length - 1) }
            graph = JSONObject(templateJson.replace(PROMPT_TOKEN, escaped))
        } else {
            // Strategy 2: parse and locate the positive CLIPTextEncode node.
            graph = JSONObject(templateJson)
            val targetNodeId = findPositivePromptNode(graph)
                ?: throw WorkflowException(
                    "No injection point found. Add the token \"$PROMPT_TOKEN\" to the " +
                        "positive prompt's text field, or include a CLIPTextEncode node."
                )
            graph.getJSONObject(targetNodeId)
                .getJSONObject("inputs")
                .put("text", prompt)
        }
        params?.let {
            applyParams(graph, it)
            if (it.model.isNotBlank() && modelLoader != null) applyModel(graph, modelLoader, it.model)
        }
        return stripNonNodes(graph)
    }

    /**
     * Override the selected model in every node of the loader's [spec] class.
     * Used by the model picker; only touches the specified loader, so secondary
     * loaders (e.g. LTX's separate text-encoder checkpoint) keep their defaults.
     */
    private fun applyModel(graph: JSONObject, spec: ModelLoaderSpec, model: String) {
        for (id in graph.keys()) {
            val node = graph.optJSONObject(id) ?: continue
            if (node.optString("class_type") != spec.nodeClass) continue
            node.optJSONObject("inputs")?.put(spec.inputName, model)
        }
    }

    /**
     * Apply [GenParams] into the graph by matching node `class_type`. Only the
     * nodes that exist in a given workflow are touched, so the same param set
     * works across the image / video / music templates.
     */
    private fun applyParams(graph: JSONObject, p: GenParams) {
        for (id in graph.keys()) {
            val node = graph.optJSONObject(id) ?: continue
            val inputs = node.optJSONObject("inputs") ?: continue
            when (node.optString("class_type")) {
                "KSampler" -> {
                    inputs.put("steps", p.steps); inputs.put("cfg", p.cfg.toDouble()); inputs.put("seed", p.seed)
                }
                "KSamplerAdvanced" -> {
                    inputs.put("steps", p.steps); inputs.put("cfg", p.cfg.toDouble()); inputs.put("noise_seed", p.seed)
                    // Two-stage split: high-noise pass (add_noise=enable) runs to the
                    // midpoint; low-noise pass (add_noise=disable) resumes from it.
                    val half = (p.steps / 2).coerceAtLeast(1)
                    when (inputs.optString("add_noise")) {
                        "enable" -> inputs.put("end_at_step", half)
                        "disable" -> inputs.put("start_at_step", half)
                    }
                }
                "EmptyLatentImage" -> {
                    inputs.put("width", p.width); inputs.put("height", p.height)
                }
                "EmptyHunyuanLatentVideo", "EmptyMochiLatentVideo" -> {
                    inputs.put("width", p.width); inputs.put("height", p.height)
                    // Frame count from clip seconds × fps, snapped to WAN's 4n+1 rule.
                    inputs.put("length", videoFrames(p, temporalStride = 4))
                }
                "EmptyLTXVLatentVideo" -> {
                    inputs.put("width", p.width); inputs.put("height", p.height)
                    // LTX latents compress time by 8, so frame count must be 8n+1.
                    inputs.put("length", videoFrames(p, temporalStride = 8))
                }
                // LTX uses a custom-sampler pipeline: step count lives on the
                // scheduler, and the frame rate on the conditioning node.
                "LTXVScheduler" -> inputs.put("steps", p.steps)
                "LTXVConditioning" -> inputs.put("frame_rate", p.fps.toDouble())
                "EmptyAceStep1.5LatentAudio", "EmptyAceStepLatentAudio" ->
                    inputs.put("seconds", p.durationSec.toDouble())
                "TextEncodeAceStepAudio1.5", "TextEncodeAceStepAudio" -> {
                    inputs.put("duration", p.durationSec.toDouble())
                    if (inputs.has("bpm")) inputs.put("bpm", p.bpm)
                    if (inputs.has("seed")) inputs.put("seed", p.seed)
                }
                "CreateVideo" -> inputs.put("fps", p.fps.toDouble())
                // LTX custom-sampler guidance + noise seed.
                "CFGGuider" -> inputs.put("cfg", p.cfg.toDouble())
                "RandomNoise" -> inputs.put("noise_seed", p.seed)
            }
        }
    }

    /** Frame count from clip seconds × fps, snapped to the model's temporal
     *  stride (`stride·n + 1`). Always at least one full chunk. */
    private fun videoFrames(p: GenParams, temporalStride: Int): Int {
        val n = ((p.durationSec * p.fps).toDouble() / temporalStride).roundToInt().coerceAtLeast(1)
        return n * temporalStride + 1
    }

    /**
     * Drop any top-level key that isn't a real node (a JSON object with a
     * `class_type`). This lets templates carry annotations like `_comment`
     * without ComfyUI rejecting the /prompt payload with a 500.
     */
    private fun stripNonNodes(graph: JSONObject): JSONObject {
        val drop = graph.keys().asSequence().filter { key ->
            graph.optJSONObject(key)?.has("class_type") != true
        }.toList()
        drop.forEach { graph.remove(it) }
        return graph
    }

    /**
     * Best-effort search for the positive prompt node id.
     *
     * Heuristics, in order:
     *  - a CLIPTextEncode whose _meta.title contains "positive"
     *  - the only CLIPTextEncode in the graph
     *  - the first CLIPTextEncode whose title does NOT contain "negative"
     */
    private fun findPositivePromptNode(graph: JSONObject): String? {
        val encoders = mutableListOf<String>()
        for (id in graph.keys()) {
            val node = graph.optJSONObject(id) ?: continue
            if (node.optString("class_type") == "CLIPTextEncode") encoders += id
        }
        if (encoders.isEmpty()) return null
        if (encoders.size == 1) return encoders.first()

        fun title(id: String) =
            graph.getJSONObject(id).optJSONObject("_meta")?.optString("title").orEmpty().lowercase()

        encoders.firstOrNull { "positive" in title(it) }?.let { return it }
        return encoders.firstOrNull { "negative" !in title(it) } ?: encoders.first()
    }
}

class WorkflowException(message: String) : Exception(message)
