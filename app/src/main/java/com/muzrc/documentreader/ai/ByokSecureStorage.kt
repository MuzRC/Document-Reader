package com.muzrc.documentreader.ai

import android.content.Context

/**
 * Menyimpan konfigurasi BYOK dalam fail SharedPreferences `secure_byok_prefs.xml`
 * (yang dikecualikan daripada backup dalam backup_rules.xml & data_extraction_rules.xml)
 * dengan Kunci API disulitkan menggunakan Android Keystore (AES-GCM) dan diasingkan mengikut penyedia
 * supaya kunci Gemini tidak pernah terbocor apabila pengguna bertukar ke pelayan LAN / OpenAI.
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

        val plainKey = loadApiKey(provider)

        return ByokConfig(
            isEnabled = enabled,
            provider = provider,
            apiKey = plainKey,
            baseUrl = baseUrl,
            modelName = modelName,
            enableAiImageExtraction = aiImageExtract
        )
    }

    /**
     * Memuatkan kunci API tersulit khusus untuk penyedia yang diminta.
     * Menjalankan migrasi sekali sahaja daripada slot legasi kepada slot penyedia aktif.
     */
    fun loadApiKey(provider: AiProviderType): String {
        val slotKey = prefKeyFor(provider)
        val encrypted = prefs.getString(slotKey, "").orEmpty()
        if (encrypted.isNotBlank()) {
            return runCatching { KeystoreCrypto.decryptFromBase64(encrypted) }.getOrDefault("")
        }

        // Migrasi selamat sekali sahaja daripada slot tunggal lama (hanya untuk penyedia yang sedang tersimpan)
        val legacyEncrypted = prefs.getString(KEY_API_KEY_LEGACY_ENC, "").orEmpty()
        if (legacyEncrypted.isNotBlank()) {
            val savedProviderName = prefs.getString(KEY_PROVIDER, AiProviderType.GEMINI.name)
            val savedProvider = savedProviderName?.let {
                runCatching { AiProviderType.valueOf(it) }.getOrNull()
            } ?: AiProviderType.GEMINI

            if (savedProvider == provider) {
                val plain = runCatching { KeystoreCrypto.decryptFromBase64(legacyEncrypted) }.getOrDefault("")
                prefs.edit()
                    .putString(slotKey, legacyEncrypted)
                    .remove(KEY_API_KEY_LEGACY_ENC)
                    .apply()
                return plain
            }
        }

        return ""
    }

    fun saveConfig(config: ByokConfig) {
        val trimmedKey = config.apiKey.trim()
        val encryptedKey = if (trimmedKey.isEmpty()) {
            ""
        } else {
            KeystoreCrypto.encryptToBase64(trimmedKey)
        }

        val editor = prefs.edit()
            .putBoolean(KEY_ENABLED, config.isEnabled)
            .putBoolean(KEY_AI_IMAGE_EXTRACTION, config.enableAiImageExtraction)
            .putString(KEY_PROVIDER, config.provider.name)
            .putString(KEY_BASE_URL, config.baseUrl.trim())
            .putString(KEY_MODEL_NAME, config.modelName.trim())
            .remove(KEY_API_KEY_LEGACY_ENC)

        if (encryptedKey.isEmpty()) {
            editor.remove(prefKeyFor(config.provider))
        } else {
            editor.putString(prefKeyFor(config.provider), encryptedKey)
        }
        editor.apply()
    }

    /**
     * Kemas kini suis opt-in sahaja tanpa menyimpan draf URL/Model/Kunci yang belum disahkan pengguna.
     */
    fun saveToggleFlags(
        isEnabled: Boolean? = null,
        enableAiImageExtraction: Boolean? = null
    ) {
        val editor = prefs.edit()
        if (isEnabled != null) editor.putBoolean(KEY_ENABLED, isEnabled)
        if (enableAiImageExtraction != null) {
            editor.putBoolean(KEY_AI_IMAGE_EXTRACTION, enableAiImageExtraction)
        }
        editor.apply()
    }

    fun clearApiKey(provider: AiProviderType? = null) {
        val editor = prefs.edit().remove(KEY_API_KEY_LEGACY_ENC)
        if (provider != null) {
            editor.remove(prefKeyFor(provider))
        } else {
            editor.remove(KEY_API_KEY_GEMINI_ENC)
            editor.remove(KEY_API_KEY_OPENAI_ENC)
        }
        editor.apply()
    }

    private fun prefKeyFor(provider: AiProviderType): String = when (provider) {
        AiProviderType.GEMINI -> KEY_API_KEY_GEMINI_ENC
        AiProviderType.OPENAI_COMPATIBLE -> KEY_API_KEY_OPENAI_ENC
    }

    companion object {
        // Nama ini SEPADAN dengan <exclude domain="sharedpref" path="secure_byok_prefs.xml" />
        const val SECURE_PREFS_NAME = "secure_byok_prefs"
        private const val KEY_ENABLED = "byok_enabled"
        private const val KEY_AI_IMAGE_EXTRACTION = "byok_ai_image_extraction_enabled"
        private const val KEY_PROVIDER = "byok_provider"
        private const val KEY_BASE_URL = "byok_base_url"
        private const val KEY_MODEL_NAME = "byok_model_name"
        private const val KEY_API_KEY_LEGACY_ENC = "byok_api_key_aes_gcm"
        private const val KEY_API_KEY_GEMINI_ENC = "byok_api_key_gemini_aes_gcm"
        private const val KEY_API_KEY_OPENAI_ENC = "byok_api_key_openai_aes_gcm"
    }
}
