package com.comfyremote.network

import android.net.Uri
import com.comfyremote.data.model.GeneratedMedia
import com.comfyremote.data.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The single point of contact with a ComfyUI backend.
 *
 * Responsibilities:
 *  1. Build correct http/ws URLs from a user-supplied base (Tailscale/Cloudflare).
 *  2. POST a workflow graph to `/prompt` and return its `prompt_id`.
 *  3. Stream live execution events from `/ws` as a cold [Flow] of [ComfyEvent].
 *  4. Resolve generated outputs to absolute `/view` URLs.
 *
 * Design notes:
 *  - Stateless w.r.t. a single run: callers drive the lifecycle (queue → observe
 *    → collect result). The only retained state is the stable [clientId], which
 *    ComfyUI uses to route websocket events back to *this* client.
 *  - The OkHttp client has no read timeout on the socket so long generations
 *    don't drop the connection.
 *  - Everything is coroutine-friendly: [queuePrompt] is a suspend fn,
 *    [observeProgress] is a Flow that cleans up its socket on cancellation.
 */
class ComfyConnectionManager(
    /** Lambda so the manager always sees the latest URL from settings without
     *  needing to be recreated when the user edits it. */
    private val baseUrlProvider: () -> String,
) {

    /** Stable per-install id; ComfyUI tags ws events with this so we only get ours. */
    val clientId: String = UUID.randomUUID().toString()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)      // 0 = no timeout: generations can be long
        .pingInterval(20, TimeUnit.SECONDS)    // keep the ws alive through NAT/tunnels
        .build()

    // ---------------------------------------------------------------------
    // URL helpers
    // ---------------------------------------------------------------------

    /** Normalised base, e.g. "http://100.84.1.2:8188" (trailing slash stripped). */
    private fun base(): String = baseUrlProvider().trim().trimEnd('/').also {
        require(it.isNotEmpty()) { "Backend URL is not configured. Open Settings." }
    }

    /** http(s):// → ws(s):// for the websocket endpoint. */
    private fun wsUrl(): String {
        val http = base().toHttpUrl()
        val scheme = if (http.isHttps) "wss" else "ws"
        return "$scheme://${http.host}:${http.port}/ws?clientId=$clientId"
    }

    // ---------------------------------------------------------------------
    // 1) Queue a prompt
    // ---------------------------------------------------------------------

    /**
     * POST the node [graph] to `/prompt` and return the assigned `prompt_id`.
     * The request body shape ComfyUI expects is `{ "prompt": <graph>, "client_id": <id> }`.
     */
    suspend fun queuePrompt(graph: JSONObject): String {
        val body = JSONObject()
            .put("prompt", graph)
            .put("client_id", clientId)
            .toString()
            .toRequestBody(JSON_MEDIA)

        val request = Request.Builder()
            .url("${base()}/prompt")
            .post(body)
            .build()

        val response = client.newCall(request).await()
        // Reading the body touches the socket, so it must run off the main thread.
        // The await() continuation resumes on the caller's dispatcher (often Main).
        return withContext(Dispatchers.IO) {
            response.use {
                val text = it.body?.string().orEmpty()
                if (!it.isSuccessful) {
                    // ComfyUI returns a detailed validation error object on 400.
                    throw ComfyException("Server rejected the workflow (${it.code}): $text")
                }
                JSONObject(text).getString("prompt_id")
            }
        }
    }

    // ---------------------------------------------------------------------
    // 2) Observe execution over the websocket
    // ---------------------------------------------------------------------

    /**
     * Opens a websocket and emits [ComfyEvent]s for the given [promptId] until
     * execution finishes (or the flow is cancelled, which closes the socket).
     *
     * Binary frames (live preview JPEGs) are ignored — this app fetches the
     * final asset from `/view` instead of decoding previews.
     */
    fun observeProgress(promptId: String): Flow<ComfyEvent> = callbackFlow {
        val request = Request.Builder().url(wsUrl()).build()

        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { parseEvent(JSONObject(text), promptId) }
                    .getOrNull()
                    ?.let { event ->
                        trySend(event)
                        if (event is ComfyEvent.Finished || event is ComfyEvent.Failed) close()
                    }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                trySend(ComfyEvent.Failed(t.message ?: "WebSocket error"))
                close(t)
            }
        }

        val socket = client.newWebSocket(request, listener)

        // Cold-flow teardown: when the collector cancels or the flow closes,
        // shut the socket cleanly so we don't leak connections.
        awaitClose { socket.close(1000, "client done") }
    }

    /**
     * Translate one ComfyUI ws frame into a typed [ComfyEvent], filtering for
     * frames that belong to [promptId]. Returns null for frames we don't care
     * about (status pings, events for other prompts).
     *
     * Frame shapes observed on ComfyUI 0.20.x (the terminal signal is
     * `execution_success`; older "executing node=null" is kept as a fallback):
     *  - progress:          {"type":"progress","data":{"value":N,"max":M,"prompt_id":..}}
     *  - progress_state:    {"type":"progress_state","data":{"prompt_id":..,"nodes":{id:{value,max,state}}}}
     *  - executing:         {"type":"executing","data":{"node":"7","prompt_id":..}}
     *  - executed (output): {"type":"executed","data":{"node":..,"output":{..},"prompt_id":..}}
     *  - execution_success: {"type":"execution_success","data":{"prompt_id":..}}   ← terminal
     *  - execution_error:   {"type":"execution_error","data":{..,"exception_message":..}}
     */
    private fun parseEvent(frame: JSONObject, promptId: String): ComfyEvent? {
        val type = frame.optString("type")
        val data = frame.optJSONObject("data") ?: return null

        // Ignore events that explicitly belong to a *different* prompt. We must
        // NOT drop frames whose prompt_id is null/absent (status + the trailing
        // idle "executing node=null" carry no/null prompt_id).
        if (data.has("prompt_id") && !data.isNull("prompt_id") &&
            data.optString("prompt_id") != promptId
        ) return null

        return when (type) {
            // Terminal success signal in modern ComfyUI — authoritative.
            "execution_success" -> ComfyEvent.Finished

            "execution_error" ->
                ComfyEvent.Failed(data.optString("exception_message", "Execution error"))
            "execution_interrupted" -> ComfyEvent.Failed("Generation interrupted")

            // Legacy per-step sampler progress.
            "progress" -> {
                val value = data.optInt("value")
                val max = data.optInt("max", 1).coerceAtLeast(1)
                ComfyEvent.Progress(value.toFloat() / max, value, max)
            }

            // Newer aggregate progress: use the currently-running node's fraction.
            "progress_state" -> progressFromState(data.optJSONObject("nodes"))

            "executing" -> {
                // Legacy fallback: node == null also signals completion.
                if (data.isNull("node")) ComfyEvent.Finished
                else ComfyEvent.NodeStarted(data.optString("node"))
            }

            "executed" -> {
                val media = extractMedia(data.optJSONObject("output"))
                if (media != null) ComfyEvent.OutputReady(media) else null
            }

            else -> null
        }
    }

    /** Derive a [ComfyEvent.Progress] from a progress_state "nodes" map, using
     *  whichever node is currently running (e.g. the KSampler stepping). */
    private fun progressFromState(nodes: JSONObject?): ComfyEvent? {
        if (nodes == null) return null
        for (id in nodes.keys()) {
            val node = nodes.optJSONObject(id) ?: continue
            if (node.optString("state") == "running") {
                val value = node.optDouble("value", 0.0)
                val max = node.optDouble("max", 1.0).coerceAtLeast(1.0)
                val step = value.toInt()
                return ComfyEvent.Progress((value / max).toFloat(), step, max.toInt())
            }
        }
        return null
    }

    /**
     * Pull the first viewable artifact out of an output node's payload and turn
     * it into an absolute `/view` URL. ComfyUI groups outputs by key:
     *   images → SaveImage/PreviewImage, gifs → video combine, audio → SaveAudio.
     */
    private fun extractMedia(output: JSONObject?): GeneratedMedia? {
        if (output == null) return null
        val candidates = listOf(
            "images" to MediaKind.IMAGE,
            "gifs" to MediaKind.VIDEO,   // VHS_VideoCombine emits webp/mp4/gif here
            "audio" to MediaKind.AUDIO,
        )
        for ((key, kind) in candidates) {
            val arr = output.optJSONArray(key) ?: continue
            if (arr.length() == 0) continue
            val item = arr.getJSONObject(0)
            val filename = item.optString("filename")
            if (filename.isEmpty()) continue
            return GeneratedMedia(
                url = viewUrl(filename, item.optString("subfolder"), item.optString("type", "output")),
                filename = filename,
                kind = refineKind(kind, filename),
            )
        }
        return null
    }

    /** "gifs" may actually be an mp4 or webp — trust the extension when present. */
    private fun refineKind(declared: MediaKind, filename: String): MediaKind {
        val ext = filename.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp4", "webm", "mkv", "mov", "gif" -> MediaKind.VIDEO
            "png", "jpg", "jpeg", "webp" -> if (declared == MediaKind.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE
            "mp3", "wav", "flac", "ogg", "m4a" -> MediaKind.AUDIO
            else -> declared
        }
    }

    // ---------------------------------------------------------------------
    // 3) Fetch generated assets
    // ---------------------------------------------------------------------

    /** Build a `/view` URL the media players / Coil can stream directly. */
    fun viewUrl(filename: String, subfolder: String = "", type: String = "output"): String {
        val builder = Uri.parse("${base()}/view").buildUpon()
            .appendQueryParameter("filename", filename)
            .appendQueryParameter("type", type)
        if (subfolder.isNotEmpty()) builder.appendQueryParameter("subfolder", subfolder)
        return builder.build().toString()
    }

    /** Download raw bytes of an asset (used by "Save to Device"). */
    suspend fun downloadBytes(url: String): ByteArray {
        val response = client.newCall(Request.Builder().url(url).build()).await()
        // bytes() performs blocking socket reads — keep it off the main thread.
        return withContext(Dispatchers.IO) {
            response.use {
                if (!it.isSuccessful) throw ComfyException("Download failed (${it.code})")
                it.body?.bytes() ?: throw ComfyException("Empty response body")
            }
        }
    }

    /**
     * Fallback output lookup via `/history/{promptId}`. Used when the websocket
     * didn't surface an `executed` frame (e.g. the run finished — possibly fully
     * cached — before the socket connected). Returns the first viewable asset.
     */
    suspend fun fetchHistoryMedia(promptId: String): GeneratedMedia? {
        val response = client.newCall(
            Request.Builder().url("${base()}/history/$promptId").build()
        ).await()
        return withContext(Dispatchers.IO) {
            response.use {
                if (!it.isSuccessful) return@use null
                val body = it.body?.string().orEmpty()
                val root = JSONObject(body).optJSONObject(promptId) ?: return@use null
                val outputs = root.optJSONObject("outputs") ?: return@use null
                // Scan each node's outputs for the first image/video/audio.
                for (nodeId in outputs.keys()) {
                    extractMedia(outputs.optJSONObject(nodeId))?.let { media -> return@use media }
                }
                null
            }
        }
    }

    /**
     * Ask the backend to abort the currently-running prompt. ComfyUI's
     * `/interrupt` stops whatever is executing (it has no per-prompt id).
     */
    suspend fun interrupt() {
        val request = Request.Builder()
            .url("${base()}/interrupt")
            .post(ByteArray(0).toRequestBody(null))
            .build()
        runCatching { client.newCall(request).await().use { } }
    }

    /**
     * List the available options for a combo input (e.g. the installed
     * checkpoints) by reading `/object_info/{nodeClass}`. Drives the model
     * picker. Returns an empty list if the server is unreachable or the node
     * isn't installed.
     *
     * ComfyUI reports combo inputs in two shapes across versions:
     *   - `[[opt, opt, ...], {meta}]`            (options inline as the type)
     *   - `["COMBO", {"options": [opt, ...]}]`   (options under meta)
     */
    suspend fun fetchModelOptions(nodeClass: String, inputName: String): List<String> = runCatching {
        val response = client.newCall(
            Request.Builder().url("${base()}/object_info/$nodeClass").build()
        ).await()
        withContext(Dispatchers.IO) {
            response.use {
                if (!it.isSuccessful) return@use emptyList()
                val body = it.body?.string().orEmpty()
                val input = JSONObject(body).optJSONObject(nodeClass)
                    ?.optJSONObject("input") ?: return@use emptyList()
                val spec = (input.optJSONObject("required")?.optJSONArray(inputName)
                    ?: input.optJSONObject("optional")?.optJSONArray(inputName))
                    ?: return@use emptyList()
                val arr = spec.optJSONArray(0)
                    ?: spec.optJSONObject(1)?.optJSONArray("options")
                    ?: return@use emptyList()
                (0 until arr.length()).map { i -> arr.optString(i) }.filter { s -> s.isNotEmpty() }
            }
        }
    }.getOrDefault(emptyList())

    /** Lightweight reachability probe for the Settings screen. */
    suspend fun ping(): Boolean = runCatching {
        val request = Request.Builder().url("${base()}/system_stats").build()
        client.newCall(request).await().use { it.isSuccessful }
    }.getOrDefault(false)

    // ---------------------------------------------------------------------
    // OkHttp callback → coroutine bridge
    // ---------------------------------------------------------------------

    private suspend fun okhttp3.Call.await(): Response =
        suspendCancellableCoroutine { cont ->
            enqueue(object : okhttp3.Callback {
                override fun onResponse(call: okhttp3.Call, response: Response) = cont.resume(response)
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (!cont.isCancelled) cont.resumeWithException(e)
                }
            })
            cont.invokeOnCancellation { runCatching { cancel() } }
        }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}

/** Typed websocket lifecycle events surfaced to the ViewModel. */
sealed interface ComfyEvent {
    data class Progress(val fraction: Float, val step: Int, val total: Int) : ComfyEvent
    data class NodeStarted(val nodeId: String) : ComfyEvent
    data class OutputReady(val media: GeneratedMedia) : ComfyEvent
    data object Finished : ComfyEvent
    data class Failed(val reason: String) : ComfyEvent
}

class ComfyException(message: String) : Exception(message)
