# Reference workflows (drop zone)

Drop your **Save (API Format)** exports from ComfyUI here so the app's bundled
templates in `app/src/main/assets/` can be aligned to them.

Suggested names (any name is fine — just tell me which is which):

- `image.json`      — your SDXL image workflow
- `video_wan.json`  — your WAN 2.2 video workflow
- `video_ltx.json`  — your LTX-2 video workflow (optional)
- `music.json`      — your ACE-Step music workflow (optional)

**Format check:** the file should be a flat object keyed by node id
(`{"3": {"class_type": ...}, ...}`). If it has top-level `"nodes"` and `"links"`
arrays, that's the UI-graph format — re-export with **Save (API Format)** instead.

These are reference copies for tuning and are not bundled into the APK.
