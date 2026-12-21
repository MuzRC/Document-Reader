package com.muzrc.documentreader.ai

import android.content.Context

/**
 * Menyimpan konfigurasi BYOK dalam fail SharedPreferences `secure_byok_prefs.xml`
 * (yang dikecualikan daripada backup dalam backup_rules.xml & data_extraction_rules.xml)
 * dengan Kunci API disulitkan menggunakan Android Keystore (AES-GCM).
 */
class ByokSecureStorage(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        SECURE_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun loadConfig(): ByokConfig {
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val aiImageExtract = prefs.getBoolean(KEY_AI_IMAGE_EXTRACTION, false)
        val providerName = prefs.getString(KEY_PROVIDER, AiProviderType.GEMINI.name)
        val provider = providerName?.let { runCatching { AiProviderType.valueOf(it) }.getOrNull() }
            ?: AiProviderType.GEMINI

        val baseUrl = prefs.getString(KEY_BASE_URL, provider.defaultBaseUrl)
            ?.takeIf { it.isNotBlank() }
            ?: provider.defaultBaseUrl
        val modelName = prefs.getString(KEY_MODEL_NAME, provider.defaultModel)
            ?.takeIf { it.isNotBlank() }
            ?: provider.defaultModel

        val encryptedApiKey = prefs.getString(KEY_API_KEY_ENC, "").orEmpty()
        val plainKey = if (encryptedApiKey.isBlank()) {
            ""
        } else {
            runCatching { KeystoreCrypto.decryptFromBase64(encryptedApiKey) }.getOrDefault("")
        }

        return ByokConfig(
            isEnabled = enabled,
            provider = provider,
            apiKey = plainKey,
            baseUrl = baseUrl,
            modelName = modelName,
            enableAiImageExtraction = aiImageExtract
        )
    }

    fun saveConfig(config: ByokConfig) {
        val trimmedKey = config.apiKey.trim()
        val encryptedKey = if (trimmedKey.isEmpty()) {
            ""
        } else {
            KeystoreCrypto.encryptToBase64(trimmedKey)
        }

        prefs.edit()
            .putBoolean(KEY_ENABLED, config.isEnabled)
            .putBoolean(KEY_AI_IMAGE_EXTRACTION, config.enableAiImageExtraction)
            .putString(KEY_PROVIDER, config.provider.name)
            .putString(KEY_BASE_URL, config.baseUrl.trim())
            .putString(KEY_MODEL_NAME, config.modelName.trim())
            .putString(KEY_API_KEY_ENC, encryptedKey)
            .apply()
    }

    fun clearApiKey() {
        prefs.edit()
            .remove(KEY_API_KEY_ENC)
            .apply()
    }

    companion object {
        // Nama ini SEPADAN dengan <exclude domain="sharedpref" path="secure_byok_prefs.xml" />
        const val SECURE_PREFS_NAME = "secure_byok_prefs"
        private const val KEY_ENABLED = "byok_enabled"
        private const val KEY_AI_IMAGE_EXTRACTION = "byok_ai_image_extraction_enabled"
        private const val KEY_PROVIDER = "byok_provider"
        private const val KEY_BASE_URL = "byok_base_url"
        private const val KEY_MODEL_NAME = "byok_model_name"
        private const val KEY_API_KEY_ENC = "byok_api_key_aes_gcm"
    }
}
