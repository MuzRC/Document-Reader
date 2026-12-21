package com.muzrc.documentreader.ai

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Pelanggan HTTP ringan untuk BYOK AI (Google Gemini API & format serasi OpenAI / Ollama LAN).
 * - Hantar teks & gambar secara INLINE sahaja (tiada Files API & tiada Context Caching).
 * - Menyokong chunking automatik untuk ringkasan dokumen panjang (Fasa 5a).
 * - Menyokong ekstrak teks gambar inline untuk model visi (Fasa 5b).
 * - Memetakan semua ralat rangkaian/HTTP kepada mesej Bahasa Melayu yang jelas.
 */
object ByokAiClient {

    private const val MAX_CHUNK_CHARS = 6000
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val CLOUD_READ_TIMEOUT_MS = 60_000
    private const val LAN_READ_TIMEOUT_MS = 120_000

    fun splitIntoChunks(text: String, maxChunkChars: Int = MAX_CHUNK_CHARS): List<String> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChunkChars) return listOf(cleaned)

        val chunks = mutableListOf<String>()
        val paragraphs = cleaned.split(Regex("\n\\s*\n"))
        val current = StringBuilder()

        fun flushCurrent() {
            val part = current.toString().trim()
            if (part.isNotEmpty()) chunks.add(part)
            current.clear()
        }

        for (para in paragraphs) {
            val trimmedPara = para.trim()
            if (trimmedPara.isEmpty()) continue

            if (trimmedPara.length > maxChunkChars) {
                flushCurrent()
                var start = 0
                while (start < trimmedPara.length) {
                    val end = (start + maxChunkChars).coerceAtMost(trimmedPara.length)
                    chunks.add(trimmedPara.substring(start, end).trim())
                    start = end
                }
                continue
            }

            if (current.isNotEmpty() && current.length + trimmedPara.length + 2 > maxChunkChars) {
                flushCurrent()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(trimmedPara)
        }
        flushCurrent()
        return chunks
    }

    suspend fun testConnection(config: ByokConfig): ByokTestResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        try {
            validateConfigForCall(config, requireEnabledFlag = false)
            val reply = executeInlinePrompt(
                config = config,
                systemPrompt = "Jawab dengan satu perkataan sahaja: OK",
                userPrompt = "Ujian sambungan Document-Reader. Balas OK.",
                maxTokens = 24
            )
            val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            val snippet = reply.lines().firstOrNull()?.take(40).orEmpty()
            val scopeTag = if (config.isLanEndpoint) "LAN Ollama" else config.provider.label
            ByokTestResult(
                success = true,
                message = "Sambungan berjaya ($scopeTag • ${elapsed} ms): \"$snippet\"",
                latencyMs = elapsed
            )
        } catch (be: ByokException) {
            ByokTestResult(success = false, message = be.message)
        } catch (t: Throwable) {
            ByokTestResult(success = false, message = mapThrowableToMalay(t, config.isLanEndpoint))
        }
    }

    suspend fun summarizeText(
        config: ByokConfig,
        text: String,
        style: SummaryStyle,
        onProgress: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        validateConfigForCall(config, requireEnabledFlag = true)
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            throw ByokException("Tiada teks untuk diringkaskan.")
        }

        val chunks = splitIntoChunks(trimmed)
        val systemPrompt =
            "Anda ialah pembantu ringkasan dokumen Bahasa Melayu yang tepat dan jujur. " +
                "Hanya guna fakta yang wujud dalam teks yang diberikan dan kekalkan sebarang tanda [DISOROK] tanpa meneka nilai asal."

        if (chunks.size == 1) {
            currentCoroutineContext().ensureActive()
            onProgress("Menjana ringkasan (${style.label})...")
            val prompt = "${style.promptInstruction}\n\nTeks dokumen:\n${chunks.first()}"
            return@withContext executeInlinePrompt(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = prompt,
                maxTokens = 1024
            ).trim()
        }

        val partialSummaries = mutableListOf<String>()
        chunks.forEachIndexed { idx, chunk ->
            currentCoroutineContext().ensureActive()
            onProgress("Meringkaskan bahagian ${idx + 1} daripada ${chunks.size}...")
            val chunkPrompt =
                "Ringkaskan poin penting, nilai RM, tarikh, dan tindakan utama daripada bahagian " +
                    "${idx + 1}/${chunks.size} dokumen berikut dalam Bahasa Melayu secara padat:\n\n$chunk"
            val partResult = executeInlinePrompt(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = chunkPrompt,
                maxTokens = 640
            ).trim()
            partialSummaries.add("Bahagian ${idx + 1}:\n$partResult")
        }

        currentCoroutineContext().ensureActive()
        onProgress("Menggabungkan ringkasan akhir (${chunks.size} bahagian)...")
        val mergePrompt =
            "${style.promptInstruction}\n\n" +
                "Gabungkan ringkasan bahagian berikut menjadi satu ringkasan akhir yang kemas tanpa pengulangan:\n\n" +
                partialSummaries.joinToString("\n\n")

        executeInlinePrompt(
            config = config,
            systemPrompt = systemPrompt,
            userPrompt = mergePrompt,
            maxTokens = 1200
        ).trim()
    }

    /**
     * Fasa 5b: Ekstrak teks daripada satu gambar JPEG (Base64 inline, bebas EXIF)
     * menggunakan Google Gemini Vision atau format serasi OpenAI / Ollama Vision.
     */
    suspend fun extractTextFromImageInline(
        config: ByokConfig,
        jpegBase64: String,
        pageLabel: String
    ): String = withContext(Dispatchers.IO) {
        validateConfigForCall(config, requireEnabledFlag = true)
        if (!config.enableAiImageExtraction) {
            throw ByokException(
                "Suis Ekstrak Teks Guna AI masih dimatikan. Aktifkannya secara opt-in di tab Tetapan terlebih dahulu."
            )
        }
        if (jpegBase64.isBlank()) {
            throw ByokException("Data gambar untuk $pageLabel kosong.")
        }

        val systemPrompt =
            "Anda ialah enjin transkripsi dokumen (OCR) yang sangat tepat. " +
                "Ekstrak semua teks yang kelihatan dalam gambar dengan setia tanpa menambah ayat pengenalan, ulasan, atau penutup."
        val userPrompt =
            "Transkripsikan semua teks daripada gambar dokumen ini ($pageLabel). " +
                "Kekalkan susunan perenggan, jadual, nombor, nilai RM, dan tarikh seperti asal. " +
                "Jangan tambah blok kod markdown atau ayat pembuka seperti 'Berikut adalah teks'. " +
                "Jika tiada teks kelihatan, pulangkan teks kosong."

        when (config.provider) {
            AiProviderType.GEMINI -> callGeminiVisionInline(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                jpegBase64 = jpegBase64,
                maxTokens = 2048
            )
            AiProviderType.OPENAI_COMPATIBLE -> callOpenAiVisionInline(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                jpegBase64 = jpegBase64,
                maxTokens = 2048
            )
        }
    }

    private fun validateConfigForCall(config: ByokConfig, requireEnabledFlag: Boolean) {
        if (requireEnabledFlag && !config.isEnabled) {
            throw ByokException("Ciri BYOK AI belum diaktifkan. Sila aktifkan di tab Tetapan terlebih dahulu.")
        }
        ByokUrlValidator.validateUrl(config.baseUrl)
        if (config.modelName.isBlank()) {
            throw ByokException("Nama Model tidak boleh kosong.")
        }
        val needsKey = when (config.provider) {
            AiProviderType.GEMINI -> true
            AiProviderType.OPENAI_COMPATIBLE -> !config.isLanEndpoint
        }
        if (needsKey && config.apiKey.isBlank()) {
            throw ByokException("Kunci API belum dimasukkan. Sila simpan Kunci API di tab Tetapan.")
        }
    }

    private fun executeInlinePrompt(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String {
        return when (config.provider) {
            AiProviderType.GEMINI -> callGeminiInline(config, systemPrompt, userPrompt, maxTokens)
            AiProviderType.OPENAI_COMPATIBLE -> callOpenAiCompatibleInline(config, systemPrompt, userPrompt, maxTokens)
        }
    }

    private fun callGeminiInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String {
        val parts = JSONArray().put(JSONObject().put("text", userPrompt))
        return sendGeminiParts(config, systemPrompt, parts, maxTokens)
    }

    private fun callGeminiVisionInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        jpegBase64: String,
        maxTokens: Int
    ): String {
        val parts = JSONArray().apply {
            put(JSONObject().put("text", userPrompt))
            put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().apply {
                        put("mimeType", "image/jpeg")
                        put("data", jpegBase64)
                    }
                )
            )
        }
        return sendGeminiParts(config, systemPrompt, parts, maxTokens)
    }

    private fun sendGeminiParts(
        config: ByokConfig,
        systemPrompt: String,
        userParts: JSONArray,
        maxTokens: Int
    ): String {
        val base = config.baseUrl.trim().trimEnd('/')
        val cleanModel = config.modelName.trim().removePrefix("models/")
        val encodedModel = URLEncoder.encode(cleanModel, "UTF-8")
        val endpoint = "$base/models/$encodedModel:generateContent"

        val payload = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemPrompt))
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", userParts)
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.2)
                    put("maxOutputTokens", maxTokens)
                }
            )
        }

        val responseBody = postJson(
            endpoint = endpoint,
            headers = mapOf(
                "Content-Type" to "application/json; charset=utf-8",
                "x-goog-api-key" to config.apiKey.trim()
            ),
            body = payload.toString(),
            isLan = false
        )

        return parseGeminiTextResponse(responseBody)
    }

    private fun parseGeminiTextResponse(responseBody: String): String {
        val root = runCatching { JSONObject(responseBody) }.getOrElse {
            throw ByokException("Respons Gemini API bukan format JSON yang sah.")
        }

        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            if (blockReason.isNotBlank()) {
                throw ByokException("Permintaan disekat oleh penapis keselamatan model ($blockReason).")
            }
            throw ByokException("Model Gemini tidak mengembalikan sebarang teks.")
        }

        val parts = candidates.getJSONObject(0)
            .optJSONObject("content")
            ?.optJSONArray("parts")
            ?: throw ByokException("Struktur jawapan Gemini kosong.")

        val out = StringBuilder()
        for (i in 0 until parts.length()) {
            val textPart = parts.optJSONObject(i)?.optString("text").orEmpty()
            if (textPart.isNotEmpty()) {
                if (out.isNotEmpty()) out.append("\n")
                out.append(textPart)
            }
        }
        return out.toString().trim()
    }

    private fun callOpenAiCompatibleInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String {
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userPrompt))
        }
        return sendOpenAiMessages(config, messages, maxTokens)
    }

    private fun callOpenAiVisionInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        jpegBase64: String,
        maxTokens: Int
    ): String {
        val userContent = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", userPrompt))
            put(
                JSONObject()
                    .put("type", "image_url")
                    .put(
                        "image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$jpegBase64")
                    )
            )
        }
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userContent))
        }
        return sendOpenAiMessages(config, messages, maxTokens)
    }

    private fun sendOpenAiMessages(
        config: ByokConfig,
        messages: JSONArray,
        maxTokens: Int
    ): String {
        val base = config.baseUrl.trim().trimEnd('/')
        val endpoint = when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }

        val payload = JSONObject().apply {
            put("model", config.modelName.trim())
            put("messages", messages)
            put("temperature", 0.2)
            put("max_tokens", maxTokens)
            put("stream", false)
        }

        val headers = mutableMapOf(
            "Content-Type" to "application/json; charset=utf-8"
        )
        if (config.apiKey.isNotBlank()) {
            headers["Authorization"] = "Bearer ${config.apiKey.trim()}"
        }

        val responseBody = postJson(
            endpoint = endpoint,
            headers = headers,
            body = payload.toString(),
            isLan = config.isLanEndpoint
        )

        val root = runCatching { JSONObject(responseBody) }.getOrElse {
            throw ByokException("Respons pelayan bukan format JSON serasi OpenAI yang sah.")
        }
        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            throw ByokException("Pelayan tidak mengembalikan sebarang pilihan jawapan.")
        }

        val messageObj = choices.getJSONObject(0).optJSONObject("message")
            ?: throw ByokException("Format jawapan pelayan tidak mengandungi medan mesej.")

        val contentAny = messageObj.opt("content")
        return when (contentAny) {
            is String -> contentAny.trim()
            is JSONArray -> {
                buildString {
                    for (i in 0 until contentAny.length()) {
                        val partText = contentAny.optJSONObject(i)?.optString("text").orEmpty()
                        if (partText.isNotEmpty()) {
                            if (isNotEmpty()) append("\n")
                            append(partText)
                        }
                    }
                }.trim()
            }
            else -> ""
        }
    }

    private fun postJson(
        endpoint: String,
        headers: Map<String, String>,
        body: String,
        isLan: Boolean
    ): String {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            useCaches = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = if (isLan) LAN_READ_TIMEOUT_MS else CLOUD_READ_TIMEOUT_MS
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }

        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val rawResponse = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            }.orEmpty()

            if (code !in 200..299) {
                throw mapHttpErrorToMalay(code, rawResponse, isLan)
            }
            rawResponse
        } catch (be: ByokException) {
            throw be
        } catch (t: Throwable) {
            throw ByokException(mapThrowableToMalay(t, isLan), cause = t)
        } finally {
            conn.disconnect()
        }
    }

    private fun mapHttpErrorToMalay(code: Int, rawBody: String, isLan: Boolean): ByokException {
        val detail = extractProviderErrorMessage(rawBody)
        val suffix = if (detail.isNotBlank()) " ($detail)" else ""
        val message = when (code) {
            400 -> if (isLan) {
                "Permintaan ditolak pelayan LAN (HTTP 400). Pastikan model Ollama menyokong visi gambar (contoh llama3.2-vision atau llava).$suffix"
            } else {
                "Permintaan tidak diterima pelayan (HTTP 400). Semak nama model (pastikan sokong visi untuk gambar) atau format Base URL.$suffix"
            }
            401, 403 -> "Akses ditolak (HTTP $code). Kunci API tidak sah, tamat tempoh, atau tiada kebenaran untuk model ini.$suffix"
            404 -> "Model atau laluan API tidak ditemui (HTTP 404). Semak semula Base URL dan Nama Model.$suffix"
            429 -> "Had kadar atau kuota API dicapai (HTTP 429). Tunggu seketika atau semak baki kuota/pelan akaun anda.$suffix"
            in 500..599 -> if (isLan) {
                "Pelayan Ollama LAN mengalami ralat dalaman (HTTP $code). Semak log Ollama atau memori RAM model.$suffix"
            } else {
                "Pelayan AI awan sedang mengalami gangguan sementara (HTTP $code). Cuba lagi sebentar nanti.$suffix"
            }
            else -> "Ralat sambungan API (HTTP $code).$suffix"
        }
        return ByokException(message, httpCode = code)
    }

    private fun mapThrowableToMalay(t: Throwable, isLan: Boolean): String {
        return when (t) {
            is SocketTimeoutException -> if (isLan) {
                "Sambungan ke pelayan Ollama LAN tamat tempoh (timeout). Model tempatan mungkin masih dimuatkan — cuba lagi."
            } else {
                "Sambungan ke pelayan AI tamat tempoh (timeout). Semak kelajuan internet anda dan cuba semula."
            }
            is ConnectException -> if (isLan) {
                "Pelayan Ollama LAN tidak dapat dicapai. Pastikan telefon berada pada Wi-Fi yang sama dan Ollama dijalankan dengan OLLAMA_HOST=0.0.0.0."
            } else {
                "Gagal menyambung ke pelayan AI. Semak sambungan internet dan alamat Base URL."
            }
            is UnknownHostException -> if (isLan) {
                "Alamat hos LAN tidak ditemui. Cuba guna alamat IP terus seperti http://192.168.1.100:11434/v1."
            } else {
                "Tiada sambungan internet atau alamat Base URL tidak dapat diselesaikan."
            }
            is SSLException -> "Ralat sijil keselamatan HTTPS/SSL pada pelayan tujuan."
            else -> "Gagal berhubung dengan pelayan AI: ${t.localizedMessage ?: "Ralat tidak diketahui."}"
        }
    }

    private fun extractProviderErrorMessage(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return runCatching {
            val json = JSONObject(rawBody)
            val errObj = json.optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
                .ifBlank { json.optString("message").orEmpty() }
                .ifBlank { json.optString("error").orEmpty() }
            msg.trim().take(140)
        }.getOrDefault("")
    }
}
