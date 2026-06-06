# ComfyRemote

A lightweight, minimalist Android remote control for a self-hosted **ComfyUI**
backend (RTX 3090), reachable over Tailscale / Cloudflare Tunnel. No WebView —
it talks to ComfyUI purely over the REST API + WebSocket using
**API-format** workflow JSON.

Native Android · Kotlin · Jetpack Compose · Material 3 · OkHttp · Media3.

> **Status:** all three modes (Image / Video / Music) generate, render, and save
> end-to-end against a live ComfyUI 0.20.1 server. Advanced parameter controls
> and run cancellation are implemented and verified.

## Features
- **Tri-view**: Image · Video · Music tabs, each with independent prompt,
  parameters, progress, and result.
- **Workflow picker** (video): switch between **WAN 2.2 14B** (high quality)
  and **LTX-2** (fast) per generation. Each workflow carries its own defaults.
- **Dynamic payload injection**: bundled API-format templates in
  `app/src/main/assets/`; the user's prompt is injected before POSTing.
- **Advanced settings** (collapsible per tab): steps, CFG, resolution, seed
  (image); + clip length in seconds (video); duration & tempo (music).
- **Model picker**: for workflows with a single main checkpoint, lists the
  models installed on the server (`/object_info`) and lets you swap them.
- **Persistent settings**: the selected workflow, model and tuned parameters
  are saved per tab (DataStore) and restored on next launch.
- **Async lifecycle**: `POST /prompt` → live `/ws` progress (with elapsed
  timer **and a projected ETA**) → fetch the asset from `/view`; `/history`
  fallback for fast runs.
- **Cancel**: the Generate button becomes a Cancel button while running and
  calls `/interrupt`, showing a "Cancelling…" state until the run stops.
- **Renderers**: Coil image, looping ExoPlayer video, compact audio player.
- **Save to Device** via MediaStore (no storage permission on Android 10+).

## Bundled workflows (tuned for the target server)
The three templates in `app/src/main/assets/` are wired for a specific model
set; swap models/nodes to match your install.

| Mode  | Pipeline | Key models |
|-------|----------|-----------|
| Image | SDXL txt2img | `cyberrealisticXL_v100.safetensors` |
| Video | WAN 2.2 T2V 14B, two-stage (high/low noise) | `wan2.2_t2v_{high,low}_noise_14B_fp8_scaled`, `umt5_xxl_fp8_e4m3fn_scaled` (CLIP type `wan`), `wan_2.1_vae` |
| Video | LTX-2.3 t2v (22B, single-stage, fast) | `ltx-2.3-22b-dev-fp8.safetensors` + `gemma_3_12B_it_fp4_mixed` text encoder (via `LTXAVTextEncoderLoader`) |
| Music | ACE-Step 1.5 (turbo) | `acestep_v1.5_xl_turbo_bf16`, **DualCLIPLoader**(`qwen_0.6b_ace15` + `qwen_4b_ace15`, type `ace`), `ace_1.5_vae` |

> **LTX-2 note:** a deliberately minimal single-stage t2v graph (no spatial
> upscaler or audio stage — those models aren't installed) for speed and
> reliability. Renders ~512–768p clips in tens of seconds on a 3090. LTX
> latents use an **8n+1** frame rule (WAN uses 4n+1); the injector handles both.

> **ACE-Step 1.5 note:** it requires *both* qwen text encoders via a
> `DualCLIPLoader` (type `ace`). A single `CLIPLoader` fails with a vocab-size
> mismatch (217204 vs 151936).

## Performance notes
- Image (SDXL): seconds.
- Music (ACE turbo): ~10–15s.
- Video (WAN 14B): ~60–70s at **480p / ~2s** clips. **720p is very heavy** — at
  1280×720 the latent + 14B model overflow a 24 GB GPU, so each sampler step can
  take *minutes*. The Length slider shows the derived frame count and a red
  "⚠ heavy" warning past ~480p·5s.
- Video (LTX-2): the **fast** option — ~40s for a 768×512 / ~2s clip at 20 steps
  on a 3090, and it does not blow past 24 GB at these sizes (no heavy warning).
  Pick it from the Workflow dropdown on the Video tab.
- `/interrupt` only takes effect at the next sampler-step boundary, so cancelling
  during a slow step can lag on the server side (the app UI resets immediately).

## Build & run
No system Gradle/JDK/SDK is assumed on PATH. Either:

1. **Open the folder in Android Studio** — it generates the Gradle wrapper jar on
   first sync, then Run ▶. (Set `sdk.dir` in `local.properties` if needed.)
2. **Command line** (what this project was built with):
   ```
   JAVA_HOME=/path/to/android-studio/jbr \
     gradle :app:assembleDebug --no-daemon
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   (Gradle 8.7+, AGP 8.5.2, JDK 17–21, compileSdk 34.)

## Configure the backend
Launch the app → tap ⚙ (top-right) → enter your server URL, e.g.
`http://100.x.x.x:8188` → **Test Connection** → **Save**. Over Tailscale the
emulator/host must be able to route to the tailnet IP.

## Customising workflows
Replace the files in `app/src/main/assets/` with your own **Save (API Format)**
exports. Two prompt-injection strategies (see `WorkflowInjector.kt`):

1. **Token (recommended)** — put the literal token `%%PROMPT%%` wherever the
   prompt belongs (e.g. a `CLIPTextEncode` `text` field, or ACE's `tags`).
   Works for any node type.
2. **Heuristic** — if no token is present, the app finds the positive
   `CLIPTextEncode` node (by `_meta.title`) and injects there.

Templates may include a top-level `_comment`; the injector strips any top-level
key without a `class_type` before POSTing. Advanced-panel params are applied by
node `class_type` in `WorkflowInjector.applyParams()`.

## Architecture
```
network/ComfyConnectionManager.kt  HTTP + WebSocket engine (queue, observe, /view, /history, /interrupt, save)
network/WorkflowInjector.kt        prompt + params → payload injection (pure, testable)
data/model/{ComfyModels,GenParams} UI state + tunable parameters
ui/GenerationViewModel.kt          per-tab state machine; seed resolution; job tracking/cancel
ui/components/                     PromptBar, AdvancedPanel, GenerationProgress, MediaOutput
ui/screens/                        GenerationScreen (shared), SettingsSheet
data/settings/SettingsRepository   DataStore-backed backend URL
```

## ComfyUI 0.20.1 protocol notes (for maintainers)
- Terminal completion = `execution_success` (the trailing `executing {node:null}`
  may carry a null `prompt_id`; don't rely on it, and don't drop null-id frames).
- Progress arrives as both legacy `progress` and newer `progress_state`.
- Video output (SaveVideo) lands under the `images` output key with a `.mp4`
  filename; `refineKind()` reclassifies by extension. Audio is under `audio`.
- Response bodies must be read off the main thread (`Dispatchers.IO`) — the
  OkHttp `await()` continuation resumes on Main.
