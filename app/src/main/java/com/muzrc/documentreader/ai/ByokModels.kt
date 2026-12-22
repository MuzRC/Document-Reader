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
        defaultModel = "gemini-3.5-flash-lite",
        helperHint = "Guna kunci API daripada Google AI Studio. Dihantar terus secara inline melalui HTTPS (tanpa Files API)."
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
    // Nama enum RINGKAS_5_POIN dikekalkan untuk keserasian AiSummaryBottomSheet & AiVisionExtractBottomSheet
    RINGKAS_5_POIN(
        label = "Poin Utama",
        shortDescription = "Poin penting secara automatik mengikut panjang dan kepadatan teks.",
        promptInstruction = "Ringkaskan teks berikut kepada poin-poin utama dalam Bahasa Melayu yang ringkas, tepat, dan mudah difahami. Pilih bilangan poin yang sesuai secara semula jadi mengikut panjang serta kepadatan dokumen (ringkas untuk teks pendek, lebih lengkap untuk dokumen padat) tanpa had bilangan tetap. Guna format bullet '- '. Jangan reka maklumat luar daripada teks."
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

    val isGemmaModel: Boolean
        get() = provider == AiProviderType.GEMINI &&
            modelName.trim().removePrefix("models/").lowercase().startsWith("gemma")

    val isReadyForRequests: Boolean
        get() {
            if (!isEnabled) return false
            if (baseUrl.isBlank() || modelName.isBlank()) return false
            return if (isLanEndpoint) true else apiKey.isNotBlank()
        }

    val isAiExtractionReady: Boolean
        get() = isReadyForRequests && enableAiImageExtraction

    /**
     * Had aksara setiap bahagian (chunk) bagi mengelakkan had TPM (contoh Gemma 4 31B: 16K TPM).
     */
    fun recommendedChunkChars(): Int = if (isGemmaModel) 3600 else 6000

    /**
     * Elakkan Kunci API terdedah secara tidak sengaja dalam log atau laporan ralat.
     */
    override fun toString(): String {
        val maskedKey = if (apiKey.isBlank()) "<kosong>" else "***(${apiKey.length} aksara)"
        return "ByokConfig(isEnabled=$isEnabled, provider=$provider, apiKey=$maskedKey, " +
            "baseUrl=$baseUrl, modelName=$modelName, enableAiImageExtraction=$enableAiImageExtraction)"
    }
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
        val rawHost = extractHost(rawUrl) ?: return false
        val host = rawHost.lowercase().removePrefix("[").removeSuffix("]")
        if (host == "localhost" || host == "::1") return true
        if ((host.endsWith(".local") && host.length > 6) ||
            (host.endsWith(".lan") && host.length > 4) ||
            (host.endsWith(".home") && host.length > 5)
        ) {
            return true
        }

        // Sahkan alamat IPv4 4-oktet yang sah (elak domain awam seperti 10.contoh.com atau 192.168.pelayan.com)
        val octets = parseValidIpv4(host) ?: return false
        if (octets[0] == 127 || octets[0] == 10) return true
        if (octets[0] == 192 && octets[1] == 168) return true
        if (octets[0] == 172 && octets[1] in 16..31) return true
        return false
    }

    private fun parseValidIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            val num = part.toIntOrNull() ?: return null
            if (num !in 0..255) return null
            out[i] = num
        }
        return out
    }

    fun extractHost(rawUrl: String): String? {
        return runCatching {
            val normalized = rawUrl.trim()
            if (normalized.isEmpty()) return null
            URI(normalized).host
        }.getOrNull()
    }

    fun validateUrl(rawUrl: String, provider: AiProviderType? = null): URI {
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
        if (!uri.userInfo.isNullOrBlank() || !uri.query.isNullOrBlank()) {
            throw ByokException("Base URL tidak boleh mengandungi parameter query (?) atau kelayakan pengguna (@) demi keselamatan Kunci API.")
        }
        if (provider == AiProviderType.GEMINI && scheme != "https") {
            throw ByokException("Google Gemini API wajib menggunakan sambungan HTTPS yang disulitkan.")
        }
        if (scheme == "http" && !isLanOrLocalUrl(trimmed)) {
            throw ByokException(
                "HTTP tidak disulitkan hanya dibenarkan untuk pelayan LAN tempatan (IP persendirian seperti 192.168.x.x / 10.x.x.x). Sila guna HTTPS untuk pelayan awan."
            )
        }
        return uri
    }
}
