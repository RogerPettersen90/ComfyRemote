// Root build file. Plugins are declared here with `apply false` so that the
// versions are resolved once and reused by the :app module.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
