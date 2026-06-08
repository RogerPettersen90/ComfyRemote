package com.comfyremote.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.comfyremote.data.model.GenParams
import com.comfyremote.data.model.GenType
import com.comfyremote.data.model.Workflows
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

// One DataStore instance per process, scoped to the Context extension.
private val Context.dataStore by preferencesDataStore(name = "comfy_settings")

/**
 * Persists the single piece of config the app needs: the backend base URL.
 * Exposes it as a [Flow] so UI updates reactively, plus a cached snapshot the
 * ConnectionManager can read synchronously.
 */
class SettingsRepository(private val context: Context) {

    private val baseUrlKey = stringPreferencesKey("base_url")

    /** Reactive stream of the configured URL (empty string if never set). */
    val baseUrl: Flow<String> = context.dataStore.data.map { it[baseUrlKey].orEmpty() }

    /** Last value we observed; lets the ConnectionManager read without suspending. */
    @Volatile
    var cachedBaseUrl: String = ""
        private set

    init {
        // Keep the cache warm. Collected on a long-lived scope by the app class.
    }

    suspend fun setBaseUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        context.dataStore.edit { it[baseUrlKey] = clean }
        cachedBaseUrl = clean
    }

    /** Called once at startup to seed [cachedBaseUrl] from disk. */
    fun updateCache(value: String) { cachedBaseUrl = value }

    // ---------------------------------------------------------------------
    // Per-tab Advanced settings (selected workflow variant + its parameters)
    // ---------------------------------------------------------------------

    private fun tabKey(type: GenType) = stringPreferencesKey("tab_${type.name}")

    /** Persist a tab's selected variant and tuned [GenParams] as a JSON blob. */
    suspend fun saveTabState(type: GenType, variantId: String, p: GenParams) {
        val json = JSONObject()
            .put("variant", variantId)
            .put("steps", p.steps)
            .put("cfg", p.cfg.toDouble())
            .put("width", p.width)
            .put("height", p.height)
            .put("durationSec", p.durationSec)
            .put("bpm", p.bpm)
            .put("fps", p.fps)
            .put("seed", p.seed)
            .put("model", p.model)
            .put("hiFiAudio", p.hiFiAudio)
            .toString()
        context.dataStore.edit { it[tabKey(type)] = json }
    }

    /**
     * Restore a tab's persisted variant + params, or null if never saved.
     * Missing fields fall back to the (resolved) variant's own defaults, so a
     * future variant gaining a new field stays forward-compatible.
     */
    suspend fun loadTabState(type: GenType): Pair<String, GenParams>? {
        val raw = context.dataStore.data.map { it[tabKey(type)] }.first() ?: return null
        return runCatching {
            val o = JSONObject(raw)
            // If the saved variant no longer exists (a workflow was renamed or
            // replaced between app versions), the saved params belong to a
            // different graph — start fresh on the new default variant rather than
            // restoring stale values (and a stale model the server would reject).
            val savedVariant = o.optString("variant", "")
            if (Workflows.variants(type).none { it.id == savedVariant }) {
                return@runCatching Workflows.default(type).let { it.id to it.defaults }
            }
            val def = Workflows.variant(type, savedVariant).defaults
            val params = GenParams(
                steps = o.optInt("steps", def.steps),
                cfg = o.optDouble("cfg", def.cfg.toDouble()).toFloat(),
                width = o.optInt("width", def.width),
                height = o.optInt("height", def.height),
                durationSec = o.optInt("durationSec", def.durationSec),
                bpm = o.optInt("bpm", def.bpm),
                fps = o.optInt("fps", def.fps),
                seed = o.optLong("seed", def.seed),
                model = o.optString("model", def.model),
                hiFiAudio = o.optBoolean("hiFiAudio", def.hiFiAudio),
            )
            savedVariant to params
        }.getOrNull()
    }
}
