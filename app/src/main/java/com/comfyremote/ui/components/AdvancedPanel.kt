package com.comfyremote.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import com.comfyremote.data.model.GenParams
import com.comfyremote.data.model.GenType
import com.comfyremote.data.model.Workflows
import kotlin.math.roundToInt

/**
 * Collapsible "Advanced settings" panel. Collapsed by default to keep the UI
 * minimal; expands to reveal the workflow picker, [GenParams] sliders relevant
 * to [type], and (when the active workflow supports it) a server-model picker.
 */
@Composable
fun AdvancedPanel(
    type: GenType,
    variantId: String,
    params: GenParams,
    modelOptions: List<String>,
    enabled: Boolean,
    onVariantChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onChange: (GenParams) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(type) { mutableStateOf(false) }
    val variants = Workflows.variants(type)
    val activeVariant = Workflows.variant(type, variantId)

    Column(modifier = modifier.fillMaxWidth()) {
        // Header row toggles the panel.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("  Advanced settings", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Workflow picker, only shown when a tab offers more than one.
                if (variants.size > 1) {
                    LabeledDropdown(
                        label = "Workflow",
                        current = activeVariant.label,
                        options = variants.map { it.label to it.id },
                        enabled = enabled,
                        onSelect = onVariantChange,
                    )
                }
                when (type) {
                    GenType.IMAGE -> {
                        StepsSlider(params, enabled, onChange, 1f..50f)
                        CfgSlider(params, enabled, onChange, 1f..15f)
                        ResolutionDropdown(params, enabled, onChange, IMAGE_RES)
                    }
                    GenType.VIDEO -> {
                        StepsSlider(params, enabled, onChange, 2f..40f)
                        CfgSlider(params, enabled, onChange, 1f..10f)
                        ResolutionDropdown(params, enabled, onChange, VIDEO_RES)
                        // Clip length in seconds (frames are derived as seconds × fps).
                        LabeledSlider("Length", fmtDuration(params.durationSec), params.durationSec.toFloat(), 1f..20f, enabled) {
                            onChange(params.copy(durationSec = it.roundToInt()))
                        }
                        VideoCostHint(params, activeVariant.temporalStride, activeVariant.vramHeavy)
                    }
                    GenType.MUSIC -> {
                        StepsSlider(params, enabled, onChange, 4f..30f)
                        LabeledSlider("Duration", fmtDuration(params.durationSec), params.durationSec.toFloat(), 5f..300f, enabled) {
                            onChange(params.copy(durationSec = it.roundToInt()))
                        }
                        LabeledSlider("Tempo", "${params.bpm} BPM", params.bpm.toFloat(), 60f..180f, enabled) {
                            onChange(params.copy(bpm = it.roundToInt()))
                        }
                        HiFiAudioToggle(params, enabled, onChange)
                    }
                }
                SeedControl(params, enabled, onChange)
                // Model picker for workflows whose main model is selectable.
                if (activeVariant.modelLoader != null) {
                    ModelDropdown(params.model, modelOptions, enabled, onModelChange)
                }
            }
        }
    }
}

@Composable
private fun StepsSlider(p: GenParams, enabled: Boolean, onChange: (GenParams) -> Unit, range: ClosedFloatingPointRange<Float>) =
    LabeledSlider("Steps", "${p.steps}", p.steps.toFloat(), range, enabled) { onChange(p.copy(steps = it.roundToInt())) }

@Composable
private fun CfgSlider(p: GenParams, enabled: Boolean, onChange: (GenParams) -> Unit, range: ClosedFloatingPointRange<Float>) =
    LabeledSlider("CFG", "%.1f".format(p.cfg), p.cfg, range, enabled) { onChange(p.copy(cfg = (it * 2).roundToInt() / 2f)) }

/** A labelled row: name on the left, current value on the right, slider below. */
@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled)
    }
}

/** Format a seconds count as "Ns" under a minute, else "M:SS". */
private fun fmtDuration(seconds: Int): String =
    if (seconds < 60) "${seconds}s" else "%d:%02d".format(seconds / 60, seconds % 60)

/**
 * Shows the derived frame count and warns when the workload is large. WAN 14B
 * latent size scales with width × height × frames; past ~480p·5s it spills out
 * of a 24 GB GPU and each sampler step slows from seconds to minutes.
 */
@Composable
private fun VideoCostHint(p: GenParams, temporalStride: Int, vramHeavy: Boolean) {
    val n = ((p.durationSec * p.fps).toDouble() / temporalStride).roundToInt().coerceAtLeast(1)
    val frames = n * temporalStride + 1
    val cost = p.width.toLong() * p.height * frames
    // Only the VRAM-heavy model (WAN 14B) warns; it spills out of 24 GB past ~480p.
    val heavy = vramHeavy && cost > 25_000_000L
    Text(
        text = "≈ $frames frames @ ${p.fps} fps" + if (heavy) "  ⚠ heavy — minutes per step, can be very slow" else "",
        style = MaterialTheme.typography.bodySmall,
        color = if (heavy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private data class Res(val label: String, val w: Int, val h: Int)
private val IMAGE_RES = listOf(
    Res("1024 × 1024 (square)", 1024, 1024),
    Res("832 × 1216 (portrait)", 832, 1216),
    Res("1216 × 832 (landscape)", 1216, 832),
    Res("512 × 512 (fast)", 512, 512),
    Res("2048 × 2048 (2K)", 2048, 2048),
    Res("1536 × 2048 (2K portrait)", 1536, 2048),
    Res("2048 × 1536 (2K landscape)", 2048, 1536),
)
private val VIDEO_RES = listOf(
    Res("480 × 480 (square, fast)", 480, 480),
    Res("832 × 480 (landscape)", 832, 480),
    Res("480 × 832 (portrait)", 480, 832),
    Res("1280 × 720 (720p)", 1280, 720),
    Res("720 × 1280 (720p portrait)", 720, 1280),
)

@Composable
private fun ResolutionDropdown(p: GenParams, enabled: Boolean, onChange: (GenParams) -> Unit, options: List<Res>) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.w == p.width && it.h == p.height }?.label ?: "${p.width} × ${p.height}"
    Column {
        Text("Resolution", style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled) { open = true }
                .padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose resolution")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { r ->
                DropdownMenuItem(text = { Text(r.label) }, onClick = {
                    onChange(p.copy(width = r.w, height = r.h)); open = false
                })
            }
        }
    }
}

/** Generic labelled dropdown: a row that opens a menu of (label → value) pairs. */
@Composable
private fun LabeledDropdown(
    label: String,
    current: String,
    options: List<Pair<String, String>>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled) { open = true }
                .padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose $label")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (optLabel, value) ->
                DropdownMenuItem(text = { Text(optLabel) }, onClick = { onSelect(value); open = false })
            }
        }
    }
}

/**
 * Model picker for the active workflow. Lists the installed models reported by
 * the server, plus a "Default" entry (empty string) that keeps the template's
 * own model. Shows a hint when the list hasn't loaded (server unreachable).
 */
@Composable
private fun ModelDropdown(selected: String, options: List<String>, enabled: Boolean, onSelect: (String) -> Unit) {
    val current = selected.ifEmpty { "Default (template)" }
    val entries = listOf("Default (template)" to "") + options.map { it to it }
    LabeledDropdown("Model", current, entries, enabled, onSelect)
    if (options.isEmpty()) {
        Text(
            "No models listed — check the backend connection in Settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Music-only toggle for ACE-Step's `generate_audio_codes` — clearer, more
 * articulate vocals at the cost of a slower text-encode pass.
 */
@Composable
private fun HiFiAudioToggle(p: GenParams, enabled: Boolean, onChange: (GenParams) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Hi-fi vocals", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Clearer singing, slower to generate",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = p.hiFiAudio,
            onCheckedChange = { onChange(p.copy(hiFiAudio = it)) },
            enabled = enabled,
        )
    }
}

@Composable
private fun SeedControl(p: GenParams, enabled: Boolean, onChange: (GenParams) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Random seed", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (!p.randomSeed) {
            OutlinedTextField(
                value = p.seed.toString(),
                onValueChange = { txt -> onChange(p.copy(seed = txt.filter { it.isDigit() }.take(15).toLongOrNull() ?: 0L)) },
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.size(width = 150.dp, height = 56.dp),
            )
            IconButton(onClick = { onChange(p.copy(seed = (0..999_999_999L).random())) }, enabled = enabled) {
                Icon(Icons.Filled.Casino, contentDescription = "Roll seed")
            }
        }
        Switch(
            checked = p.randomSeed,
            onCheckedChange = { onChange(p.copy(seed = if (it) -1L else 0L)) },
            enabled = enabled,
        )
    }
}
