package com.muzrc.documentreader.ai

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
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
 * - Memutuskan soket HTTP serta-merta apabila coroutine dibatalkan.
 * - Menyekat HTTP redirect demi keselamatan header Kunci API.
 * - Serasi dengan model thinking (Gemini 3.x / 4.x & Gemma 4): tapis bahagian `thought`,
 *   elak parameter `temperature` lapuk untuk Gemini, dan sokong cuba semula lembut bagi HTTP 429.
 */
object ByokAiClient {

    private const val MAX_CHUNK_CHARS = 6000
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val CLOUD_READ_TIMEOUT_MS = 60_000
    private const val LAN_READ_TIMEOUT_MS = 120_000
    private const val MAX_RATE_LIMIT_RETRIES = 2
    private const val CLOUD_CHUNK_PACING_MS = 1_200L

    private class RateLimitedException(
        val byokError: ByokException,
        val retryAfterSeconds: Long?
    ) : Exception(byokError.message, byokError)

    fun splitIntoChunks(text: String, maxChunkChars: Int = MAX_CHUNK_CHARS): List<String> {
        val safeLimit = maxChunkChars.coerceAtLeast(1000)
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= safeLimit) return listOf(cleaned)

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

            if (trimmedPara.length > safeLimit) {
                flushCurrent()
                var start = 0
                while (start < trimmedPara.length) {
                    val hardEnd = (start + safeLimit).coerceAtMost(trimmedPara.length)
                    val end = if (hardEnd >= trimmedPara.length) {
                        hardEnd
                    } else {
                        findNaturalSplitPoint(trimmedPara, start, hardEnd)
                    }
                    val piece = trimmedPara.substring(start, end).trim()
                    if (piece.isNotEmpty()) chunks.add(piece)
                    start = end
                    while (start < trimmedPara.length && trimmedPara[start].isWhitespace()) {
                        start++
                    }
                }
                continue
            }

            if (current.isNotEmpty() && current.length + trimmedPara.length + 2 > safeLimit) {
                flushCurrent()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(trimmedPara)
        }
        flushCurrent()
        return chunks
    }

    /**
     * Cari sempadan baris, ayat, atau ruang kosong paling hampir supaya nombor / nilai RM tidak terpotong di tengah.
     */
    private fun findNaturalSplitPoint(text: String, start: Int, hardEnd: Int): Int {
        val windowLen = hardEnd - start
        val minPreferred = start + (windowLen * 65 / 100)

        val lastNewline = text.lastIndexOf('\n', hardEnd - 1)
        if (lastNewline >= minPreferred) return lastNewline + 1

        for (i in (hardEnd - 1) downTo minPreferred) {
            val ch = text[i]
            if ((ch == '.' || ch == '!' || ch == '?') &&
                i + 1 < text.length &&
                text[i + 1].isWhitespace()
            ) {
                return i + 1
            }
        }

        val minSpace = start + (windowLen * 75 / 100)
        for (i in (hardEnd - 1) downTo minSpace) {
            if (text[i].isWhitespace()) return i
        }
        return hardEnd
    }

    suspend fun testConnection(config: ByokConfig): ByokTestResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        try {
            validateConfigForCall(config, requireEnabledFlag = false)
            val reply = executeInlinePrompt(
                config = config,
                systemPrompt = "Jawab dengan satu perkataan sahaja: OK",
                userPrompt = "Ujian sambungan Document-Reader. Balas OK.",
                maxTokens = 128
            )
            val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            val snippet = reply.lines().firstOrNull { it.isNotBlank() }?.take(40).orEmpty()
            val scopeTag = if (config.isLanEndpoint) "LAN Ollama" else config.provider.label
            ByokTestResult(
                success = true,
                message = "Sambungan berjaya ($scopeTag • ${elapsed} ms): \"$snippet\"",
                latencyMs = elapsed
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (be: ByokException) {
            ByokTestResult(success = false, message = sanitizeSecret(be.message, config.apiKey))
        } catch (t: Throwable) {
            ByokTestResult(
                success = false,
                message = sanitizeSecret(mapThrowableToMalay(t, config.isLanEndpoint), config.apiKey)
            )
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

        val chunks = splitIntoChunks(trimmed, maxChunkChars = config.recommendedChunkChars())
        val systemPrompt =
            "Anda ialah pembantu ringkasan dokumen Bahasa Melayu yang tepat dan jujur. " +
                "Hanya guna fakta yang wujud dalam teks yang diberikan dan kekalkan sebarang tanda [DISOROK] tanpa meneka nilai asal."

        if (chunks.size == 1) {
            currentCoroutineContext().ensureActive()
            onProgress("Menjana ringkasan (${style.label})...")
            val prompt = "${style.promptInstruction}\n\nTeks dokumen:\n${chunks.first()}"
            return@withContext executeWithRateLimitRetry(config, onProgress) {
                executeInlinePrompt(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = prompt,
                    maxTokens = 1536
                )
            }.trim()
        }

        val partialSummaries = mutableListOf<String>()
        chunks.forEachIndexed { idx, chunk ->
            currentCoroutineContext().ensureActive()
            if (idx > 0 && !config.isLanEndpoint) {
                delay(CLOUD_CHUNK_PACING_MS)
            }
            onProgress("Meringkaskan bahagian ${idx + 1} daripada ${chunks.size}...")
            val chunkPrompt =
                "Ringkaskan poin penting, nilai RM, tarikh, dan tindakan utama daripada bahagian " +
                    "${idx + 1}/${chunks.size} dokumen berikut dalam Bahasa Melayu secara padat:\n\n$chunk"
            val partResult = executeWithRateLimitRetry(config, onProgress) {
                executeInlinePrompt(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = chunkPrompt,
                    maxTokens = 900
                )
            }.trim()
            partialSummaries.add("Bahagian ${idx + 1}:\n$partResult")
        }

        currentCoroutineContext().ensureActive()
        if (!config.isLanEndpoint) {
            delay(CLOUD_CHUNK_PACING_MS)
        }
        onProgress("Menggabungkan ringkasan akhir (${chunks.size} bahagian)...")
        val mergePrompt =
            "${style.promptInstruction}\n\n" +
                "Gabungkan ringkasan bahagian berikut menjadi satu ringkasan akhir yang kemas tanpa pengulangan:\n\n" +
                partialSummaries.joinToString("\n\n")

        executeWithRateLimitRetry(config, onProgress) {
            executeInlinePrompt(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = mergePrompt,
                maxTokens = 1536
            )
        }.trim()
    }

    /**
     * Fasa 5b: Ekstrak teks daripada satu gambar JPEG (Base64 inline, bebas EXIF)
     * menggunakan Google Gemini Vision atau format serasi OpenAI / Ollama Vision.
     */
    suspend fun extractTextFromImageInline(
        config: ByokConfig,
        jpegBase64: String,
        pageLabel: String,
        onProgress: (String) -> Unit = {}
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

        executeWithRateLimitRetry(config, onProgress) {
            when (config.provider) {
                AiProviderType.GEMINI -> callGeminiVisionInline(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    jpegBase64 = jpegBase64,
                    maxTokens = 4096
                )
                AiProviderType.OPENAI_COMPATIBLE -> callOpenAiVisionInline(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    jpegBase64 = jpegBase64,
                    maxTokens = 4096
                )
            }
        }
    }

    private suspend fun <T> executeWithRateLimitRetry(
        config: ByokConfig,
        onProgress: (String) -> Unit,
        block: suspend () -> T
    ): T {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                return block()
            } catch (rle: RateLimitedException) {
                if (config.isLanEndpoint || attempt >= MAX_RATE_LIMIT_RETRIES) {
                    throw rle.byokError
                }
                attempt++
                val waitSec = rle.retryAfterSeconds?.coerceIn(2L, 20L) ?: (attempt * 3L)
                onProgress("Had kadar API (429). Menunggu ${waitSec}s sebelum cubaan semula ($attempt/$MAX_RATE_LIMIT_RETRIES)...")
                delay(waitSec * 1000L)
            }
        }
    }

    private fun validateConfigForCall(config: ByokConfig, requireEnabledFlag: Boolean) {
        if (requireEnabledFlag && !config.isEnabled) {
            throw ByokException("Ciri BYOK AI belum diaktifkan. Sila aktifkan di tab Tetapan terlebih dahulu.")
        }
        ByokUrlValidator.validateUrl(config.baseUrl, config.provider)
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

    private suspend fun executeInlinePrompt(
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

    private suspend fun callGeminiInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String {
        val parts = JSONArray().put(JSONObject().put("text", userPrompt))
        return sendGeminiParts(config, systemPrompt, parts, maxTokens, isVisionRequest = false)
    }

    private suspend fun callGeminiVisionInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        jpegBase64: String,
        maxTokens: Int
    ): String {
        // Susunan disyorkan untuk Gemini & Gemma 4: gambar dahulu diikuti arahan teks
        val parts = JSONArray().apply {
            put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().apply {
                        put("mimeType", "image/jpeg")
                        put("data", jpegBase64)
                    }
                )
            )
            put(JSONObject().put("text", userPrompt))
        }
        return sendGeminiParts(config, systemPrompt, parts, maxTokens, isVisionRequest = true)
    }

    private suspend fun sendGeminiParts(
        config: ByokConfig,
        systemPrompt: String,
        userParts: JSONArray,
        maxTokens: Int,
        isVisionRequest: Boolean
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
            // Elak hantar `temperature` yang telah ditamatkan pada Gemini 3.5+ / 3.6+ / 3.8 / 4.x
            put(
                "generationConfig",
                JSONObject().apply {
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
            config = config,
            isVisionRequest = isVisionRequest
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

        val firstCandidate = candidates.getJSONObject(0)
        val finishReason = firstCandidate.optString("finishReason").orEmpty()
        val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")

        val out = StringBuilder()
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val partObj = parts.optJSONObject(i) ?: continue
                // Tapis keluar bahagian fikiran dalaman (thinking tokens) model Gemini 3.x / 4.x & Gemma 4
                if (partObj.optBoolean("thought", false)) continue
                val textPart = partObj.optString("text").orEmpty()
                if (textPart.isNotEmpty()) {
                    if (out.isNotEmpty()) out.append("\n")
                    out.append(textPart)
                }
            }
        }

        val finalResult = out.toString().trim()
        if (finalResult.isEmpty()) {
            when (finishReason) {
                "MAX_TOKENS" -> throw ByokException(
                    "Model kehabisan had token jawapan (mungkin habis pada proses berfikir). Sila cuba lagi atau kecilkan teks."
                )
                "SAFETY", "RECITATION", "PROHIBITED_CONTENT", "SPII" -> throw ByokException(
                    "Jawapan disekat oleh penapis keselamatan model ($finishReason)."
                )
                else -> throw ByokException("Model Gemini tidak mengembalikan sebarang teks jawapan.")
            }
        }
        return finalResult
    }

    private suspend fun callOpenAiCompatibleInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String {
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userPrompt))
        }
        return sendOpenAiMessages(config, messages, maxTokens, isVisionRequest = false)
    }

    private suspend fun callOpenAiVisionInline(
        config: ByokConfig,
        systemPrompt: String,
        userPrompt: String,
        jpegBase64: String,
        maxTokens: Int
    ): String {
        val userContent = JSONArray().apply {
            put(
                JSONObject()
                    .put("type", "image_url")
                    .put(
                        "image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$jpegBase64")
                    )
            )
            put(JSONObject().put("type", "text").put("text", userPrompt))
        }
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userContent))
        }
        return sendOpenAiMessages(config, messages, maxTokens, isVisionRequest = true)
    }

    private suspend fun sendOpenAiMessages(
        config: ByokConfig,
        messages: JSONArray,
        maxTokens: Int,
        isVisionRequest: Boolean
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
            config = config,
            isVisionRequest = isVisionRequest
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

    private suspend fun postJson(
        endpoint: String,
        headers: Map<String, String>,
        body: String,
        config: ByokConfig,
        isVisionRequest: Boolean
    ): String {
        val isLan = config.isLanEndpoint
        currentCoroutineContext().ensureActive()
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            useCaches = false
            // Sekat lencongan HTTP automatik supaya header Kunci API tidak pernah dihantar ke hos lain
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = if (isLan) LAN_READ_TIMEOUT_MS else CLOUD_READ_TIMEOUT_MS
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }

        // Putuskan soket serta-merta jika pengguna menekan butang Batal
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { conn.disconnect() }
            }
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

            if (code in 300..399) {
                throw ByokException(
                    "Pelayan memulangkan lencongan HTTP $code yang disekat atas sebab keselamatan Kunci API. Sila semak Base URL muktamad.",
                    httpCode = code
                )
            }
            if (code == 429) {
                val retryHeader = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                throw RateLimitedException(
                    byokError = mapHttpErrorToMalay(code, rawResponse, config, isVisionRequest),
                    retryAfterSeconds = retryHeader
                )
            }
            if (code !in 200..299) {
                throw mapHttpErrorToMalay(code, rawResponse, config, isVisionRequest)
            }
            rawResponse
        } catch (ce: CancellationException) {
            throw ce
        } catch (rle: RateLimitedException) {
            throw rle
        } catch (be: ByokException) {
            throw be
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            throw ByokException(
                sanitizeSecret(mapThrowableToMalay(t, isLan), config.apiKey),
                cause = t
            )
        } finally {
            cancelHandle?.dispose()
            conn.disconnect()
        }
    }

    private fun mapHttpErrorToMalay(
        code: Int,
        rawBody: String,
        config: ByokConfig,
        isVisionRequest: Boolean
    ): ByokException {
        val isLan = config.isLanEndpoint
        val detail = sanitizeSecret(extractProviderErrorMessage(rawBody), config.apiKey)
        val suffix = if (detail.isNotBlank()) " ($detail)" else ""
        val message = when (code) {
            400 -> when {
                isLan -> "Permintaan ditolak pelayan LAN (HTTP 400). Pastikan model Ollama menyokong visi gambar (contoh llama3.2-vision atau llava).$suffix"
                isVisionRequest && config.isGemmaModel -> "Gemma 4 di Google AI Studio menolak input gambar (HTTP 400). Sila tukar kepada Gemini 3.5 Flash Lite atau 3.1 Flash Lite untuk ekstrak gambar.$suffix"
                else -> "Permintaan tidak diterima pelayan (HTTP 400). Semak nama model (pastikan sokong visi untuk gambar) atau format Base URL.$suffix"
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
            msg.trim().take(160)
        }.getOrDefault("")
    }

    private fun sanitizeSecret(message: String, apiKey: String): String {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.length < 6) return message
        return message.replace(trimmedKey, "[KUNCI_DISOROK]")
    }
}
