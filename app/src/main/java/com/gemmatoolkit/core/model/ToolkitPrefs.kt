package com.gemmatoolkit.core.model

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ToolkitPrefs @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("gemma_toolkit", Context.MODE_PRIVATE)

    fun getSelectedModelId(): String? = prefs.getString(KEY_SELECTED_MODEL, null)

    fun setSelectedModel(spec: ModelSpec) {
        prefs.edit().putString(KEY_SELECTED_MODEL, spec.id).apply()
    }

    fun getSavedBackend(spec: ModelSpec): String? =
        prefs.getString("${KEY_BACKEND_PREFIX}${spec.id}", null)

    fun setSavedBackend(spec: ModelSpec, backend: String) {
        prefs.edit().putString("${KEY_BACKEND_PREFIX}${spec.id}", backend).apply()
    }

    fun clearSavedBackend(spec: ModelSpec) {
        prefs.edit().remove("${KEY_BACKEND_PREFIX}${spec.id}").apply()
    }

    fun getSpeechRate(): Float = prefs.getFloat(KEY_SPEECH_RATE, 1.0f).coerceIn(0.5f, 2.0f)

    fun setSpeechRate(rate: Float) {
        prefs.edit().putFloat(KEY_SPEECH_RATE, rate.coerceIn(0.5f, 2.0f)).apply()
    }

    /** Empty string means system default locale. */
    fun getSpeechLanguageTag(): String = prefs.getString(KEY_SPEECH_LANG, "") ?: ""

    fun setSpeechLanguageTag(tag: String) {
        prefs.edit().putString(KEY_SPEECH_LANG, tag).apply()
    }

    fun getUseCloudEngine(): Boolean = prefs.getBoolean(KEY_USE_CLOUD_ENGINE, false)

    fun setUseCloudEngine(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_CLOUD_ENGINE, enabled).apply()
    }

    fun hasCloudConsent(): Boolean = prefs.getBoolean(KEY_CLOUD_CONSENT, false)

    fun setCloudConsent(consented: Boolean) {
        prefs.edit().putBoolean(KEY_CLOUD_CONSENT, consented).apply()
    }

    fun getHomeGridView(): Boolean = prefs.getBoolean(KEY_HOME_GRID_VIEW, false)

    fun setHomeGridView(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HOME_GRID_VIEW, enabled).apply()
    }

    fun resolveActiveModel(report: DeviceReport): ModelSpec? {
        val saved = ModelSpec.fromId(getSelectedModelId())
        return saved ?: report.recommendedModel
    }

    fun modelsDir(): File = File(context.filesDir, "models").apply { mkdirs() }

    fun modelFile(spec: ModelSpec): File = File(modelsDir(), spec.fileName)

    fun partialFile(spec: ModelSpec): File = File(modelsDir(), "${spec.fileName}.part")

    fun verifiedMarker(spec: ModelSpec): File = File(modelsDir(), "${spec.fileName}.sha256")

    fun isModelVerifiedReady(spec: ModelSpec): Boolean {
        val file = modelFile(spec)
        val marker = verifiedMarker(spec)
        return file.exists() &&
            file.length() == spec.exactBytes &&
            marker.exists() &&
            marker.readText().trim().equals(spec.sha256, ignoreCase = true)
    }

    companion object {
        private const val KEY_SELECTED_MODEL = "selected_model_id"
        private const val KEY_BACKEND_PREFIX = "working_backend_"
        private const val KEY_SPEECH_RATE = "speech_rate"
        private const val KEY_SPEECH_LANG = "speech_lang_tag"
        private const val KEY_USE_CLOUD_ENGINE = "use_cloud_engine"
        private const val KEY_CLOUD_CONSENT = "cloud_consent_accepted"
        private const val KEY_HOME_GRID_VIEW = "home_grid_view"
    }
}
