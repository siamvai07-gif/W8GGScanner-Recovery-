package com.example.data

import android.content.Context
import com.example.model.AiProviderConfig
import com.example.model.AiProviderPreset

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

class AiConfigRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(): AiProviderConfig {
        val presetName = prefs.getString(KEY_PRESET, AiProviderPreset.OPENAI_COMPATIBLE.name)
        val preset = runCatching { AiProviderPreset.valueOf(presetName ?: "") }
            .getOrDefault(AiProviderPreset.OPENAI_COMPATIBLE)
        val encKey = prefs.getString(KEY_API_KEY_ENC, "").orEmpty()
        return AiProviderConfig(
            providerPreset = preset,
            endpointUrl = prefs.getString(KEY_ENDPOINT, preset.defaultEndpoint).orEmpty(),
            primaryModel = prefs.getString(KEY_MODEL, preset.defaultModel).orEmpty(),
            fallbackModelsCsv = prefs.getString(KEY_FALLBACKS, "").orEmpty(),
            hasStoredApiKey = encKey.isNotBlank(),
            requireConsentBeforeSend = prefs.getBoolean(KEY_CONSENT, true),
            timeoutSeconds = prefs.getInt(KEY_TIMEOUT, 30).coerceIn(10, 120)
        )
    }

    fun saveConfig(config: AiProviderConfig, newPlainApiKey: String?): Result<AiProviderConfig> {
        val editor = prefs.edit()
            .putString(KEY_PRESET, config.providerPreset.name)
            .putString(KEY_ENDPOINT, config.endpointUrl.trim())
            .putString(KEY_MODEL, config.primaryModel.trim())
            .putString(KEY_FALLBACKS, config.fallbackModelsCsv.trim())
            .putBoolean(KEY_CONSENT, config.requireConsentBeforeSend)
            .putInt(KEY_TIMEOUT, config.timeoutSeconds.coerceIn(10, 120))

        if (newPlainApiKey != null) {
            if (newPlainApiKey.isBlank()) {
                editor.remove(KEY_API_KEY_ENC)
            } else {
                val enc = KeystoreCrypto.encrypt(newPlainApiKey.trim())
                if (enc.isFailure) return Result.failure(enc.exceptionOrNull()!!)
                editor.putString(KEY_API_KEY_ENC, enc.getOrThrow())
            }
        }
        editor.apply()
        return Result.success(loadConfig())
    }

    fun clearApiKey() {
        prefs.edit().remove(KEY_API_KEY_ENC).apply()
    }

    fun readDecryptedApiKey(): String? {
        val enc = prefs.getString(KEY_API_KEY_ENC, null) ?: return null
        if (enc.isBlank()) return null
        return KeystoreCrypto.decrypt(enc).getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun loadThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.DARK.name)
        return runCatching { ThemeMode.valueOf(raw ?: "") }.getOrDefault(ThemeMode.DARK)
    }

    fun saveThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun loadReducedMotion(): Boolean = prefs.getBoolean(KEY_REDUCED_MOTION, false)

    fun saveReducedMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCED_MOTION, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "w8ggscanner_secure_config"
        private const val KEY_PRESET = "ai_preset"
        private const val KEY_ENDPOINT = "ai_endpoint"
        private const val KEY_MODEL = "ai_model"
        private const val KEY_FALLBACKS = "ai_fallbacks"
        private const val KEY_API_KEY_ENC = "ai_api_key_enc"
        private const val KEY_CONSENT = "ai_consent_before_send"
        private const val KEY_TIMEOUT = "ai_timeout_sec"
        private const val KEY_THEME_MODE = "ui_theme_mode"
        private const val KEY_REDUCED_MOTION = "ui_reduced_motion"
    }
}
