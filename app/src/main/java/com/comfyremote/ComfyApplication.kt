package com.comfyremote

import android.app.Application
import com.comfyremote.data.settings.SettingsRepository
import com.comfyremote.network.ComfyConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Tiny manual DI container. For an app this small a full DI framework (Hilt)
 * would be overkill — we just expose long-lived singletons off the Application.
 */
class ComfyApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob())

    lateinit var settings: SettingsRepository
        private set

    lateinit var connection: ComfyConnectionManager
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)

        // The ConnectionManager reads the freshest URL via this lambda, so editing
        // the URL in Settings takes effect immediately with no re-wiring.
        connection = ComfyConnectionManager(baseUrlProvider = { settings.cachedBaseUrl })

        // Mirror the persisted URL into the synchronous cache.
        settings.baseUrl
            .onEach { settings.updateCache(it) }
            .launchIn(appScope)
    }
}
