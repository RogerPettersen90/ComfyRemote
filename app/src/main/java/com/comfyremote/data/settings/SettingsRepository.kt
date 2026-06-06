package com.comfyremote.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
}
