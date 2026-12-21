package com.muzrc.documentreader.ai

import java.net.URI

/**
 * Penyedia BYOK yang disokong (Claude tidak termasuk dalam skop).
 */
enum class AiProviderType(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val helperHint: String
) {
    GEMINI(
        label = "Google Gemini API",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.5-flash-lite",
        helperHint = "Guna kunci API daripada Google AI Studio. Dihantar terus secara inline (tanpa Files API)."
    ),
    OPENAI_COMPATIBLE(
        label = "Serasi OpenAI / Ollama LAN",
        defaultBaseUrl = "http://192.168.1.100:11434/v1",
        defaultModel = "llama3.2",
        helperHint = "Serasi dengan Ollama di LAN rumah (kunci API pilihan), OpenAI, atau pelayan serasi /v1/chat/completions."
    )
}

enum class ByokConnectionScope(
    val chipLabel: String,
    val fullLabel: String
) {
    OFFLINE("Offline", "Mod Tempatan (Offline)"),
    LAN_OLLAMA("LAN Ollama", "Pelayan LAN Tempatan (Ollama)"),
    CLOUD_BYOK("Awan BYOK", "Awan BYOK (Kunci Sendiri)")
}

enum class SummaryStyle(
    val label: String,
    val shortDescription: String,
    val promptInstruction: String
) {
    RINGKAS_5_POIN(
        label = "Ringkas 5 poin",
        shortDescription = "Tepat 5 isi paling penting dalam bentuk senarai.",
        promptInstruction = "Ringkaskan teks berikut kepada maksimum 5 poin utama dalam Bahasa Melayu yang ringkas, tepat, dan mudah difahami. Guna format bullet '- '. Jangan reka maklumat luar daripada teks."
    ),
    TERPERINCI(
        label = "Terperinci",
        shortDescription = "Ringkasan tersusun mengikut tajuk, fakta utama & angka penting.",
        promptInstruction = "Hasilkan ringkasan terperinci dalam Bahasa Melayu yang tersusun dengan bahagian jelas (Tujuan/Konteks, Isi Penting, dan Butiran/Angka Utama jika ada). Kekalkan ketepatan fakta dan nilai RM/tarikh asal."
    ),
    TARIKH_TINDAKAN(
        label = "Tarikh / Tindakan Penting",
        shortDescription = "Senaraikan tarikh akhir, nilai RM, dan tindakan yang perlu diambil.",
        promptInstruction = "Ekstrak semua tarikh penting, tarikh akhir, jumlah RM/bayaran, pihak terlibat, dan senarai tindakan yang perlu diambil daripada teks berikut dalam Bahasa Melayu. Jika tiada tarikh atau tindakan ditemui, nyatakan dengan jelas."
    )
}

/**
 * Pilihan mod Ekstrak Teks Guna AI (Fasa 5b — Atas Risiko Sendiri).
 */
enum class AiExtractionMode(
    val label: String,
    val description: String
) {
    EXTRACT_ONLY(
        label = "Ekstrak Sahaja",
        description = "Baca dan salin teks penuh daripada gambar tanpa menjana ringkasan."
    ),
    EXTRACT_AND_SUMMARIZE(
        label = "Ekstrak & Ringkas",
        description = "Ekstrak teks penuh daripada gambar dan terus jana ringkasan Bahasa Melayu."
    )
}

data class PreparedVisionImage(
    val jpegBase64: String,
    val width: Int,
    val height: Int,
    val byteSize: Int,
    val previewFilePath: String
)

data class ByokConfig(
    val isEnabled: Boolean = false,
    val provider: AiProviderType = AiProviderType.GEMINI,
    val apiKey: String = "",
    val baseUrl: String = AiProviderType.GEMINI.defaultBaseUrl,
    val modelName: String = AiProviderType.GEMINI.defaultModel,
    val enableAiImageExtraction: Boolean = false
) {
    val isLanEndpoint: Boolean
        get() = provider == AiProviderType.OPENAI_COMPATIBLE && ByokUrlValidator.isLanOrLocalUrl(baseUrl)

    val connectionScope: ByokConnectionScope
        get() = when {
            !isEnabled -> ByokConnectionScope.OFFLINE
            isLanEndpoint -> ByokConnectionScope.LAN_OLLAMA
            else -> ByokConnectionScope.CLOUD_BYOK
        }

    val isCloudProvider: Boolean
        get() = connectionScope == ByokConnectionScope.CLOUD_BYOK

    val isReadyForRequests: Boolean
        get() {
            if (!isEnabled) return false
            if (baseUrl.isBlank() || modelName.isBlank()) return false
            return if (isLanEndpoint) true else apiKey.isNotBlank()
        }

    val isAiExtractionReady: Boolean
        get() = isReadyForRequests && enableAiImageExtraction
}

data class ByokTestResult(
    val success: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

class ByokException(
    override val message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null
) : Exception(message, cause)

object ByokUrlValidator {

    fun isLanOrLocalUrl(rawUrl: String): Boolean {
        val host = extractHost(rawUrl)?.lowercase() ?: return false
        if (host == "localhost" || host == "::1" || host == "0.0.0.0") return true
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home")) return true
        if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.")) return true

        // Semak julat RFC1918 172.16.0.0 - 172.31.255.255
        if (host.startsWith("172.")) {
            val parts = host.split('.')
            val secondOctet = parts.getOrNull(1)?.toIntOrNull()
            if (secondOctet != null && secondOctet in 16..31) return true
        }
        return false
    }

    fun extractHost(rawUrl: String): String? {
        return runCatching {
            val normalized = rawUrl.trim()
            if (normalized.isEmpty()) return null
            URI(normalized).host
        }.getOrNull()
    }

    fun validateUrl(rawUrl: String): URI {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            throw ByokException("Base URL tidak boleh kosong.")
        }
        val uri = runCatching { URI(trimmed) }.getOrElse {
            throw ByokException("Format Base URL tidak sah. Contoh: https://generativelanguage.googleapis.com/v1beta")
        }
        val scheme = uri.scheme?.lowercase()
        val host = uri.host
        if (scheme !in setOf("http", "https") || host.isNullOrBlank()) {
            throw ByokException("Base URL mesti bermula dengan https:// (atau http:// untuk Ollama LAN).")
        }
        if (scheme == "http" && !isLanOrLocalUrl(trimmed)) {
            throw ByokException(
                "HTTP tidak disulitkan hanya dibenarkan untuk pelayan LAN tempatan (seperti Ollama). Sila guna HTTPS untuk pelayan awan."
            )
        }
        return uri
    }
}
