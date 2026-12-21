package com.muzrc.documentreader.ai

data class RedactionResult(
    val redactedText: String,
    val icCount: Int,
    val phoneCount: Int,
    val emailCount: Int,
    val accountCount: Int
) {
    val totalRedacted: Int
        get() = icCount + phoneCount + emailCount + accountCount

    fun summaryLabel(): String {
        if (totalRedacted == 0) return "Tiada maklumat sensitif lazim dikesan."
        val parts = buildList {
            if (icCount > 0) add("$icCount IC")
            if (phoneCount > 0) add("$phoneCount telefon")
            if (emailCount > 0) add("$emailCount emel")
            if (accountCount > 0) add("$accountCount akaun")
        }
        return "Disorok ($totalRedacted): ${parts.joinToString(", ")}"
    }
}

/**
 * Tapis Pantas 100% offline sebelum teks dihantar ke AI BYOK:
 * Menyorokkan No. Kad Pengenalan (IC/MyKad), nombor telefon Malaysia,
 * alamat emel, dan nombor akaun bank/kad kepada [DISOROK].
 */
object SensitiveDataRedactor {

    private const val MASK = "[DISOROK]"

    // Emel
    private val emailRegex = Regex(
        "[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}"
    )

    // MyKad / IC Malaysia berformat sengkang (contoh: 890404-12-5679)
    private val dashedIcRegex = Regex(
        "\\b\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])[-\\s]?\\d{2}[-\\s]?\\d{4}\\b"
    )

    // Nombor telefon Malaysia (+60 / 60 / 01x / 03-09)
    private val phoneRegex = Regex(
        "(?<!\\d)(?:\\+?60[-\\s]?1\\d[-\\s]?\\d{3,4}[-\\s]?\\d{4}|\\+?60[-\\s]?[3-9][-\\s]?\\d{3,4}[-\\s]?\\d{4}|01\\d[-\\s]?\\d{3,4}[-\\s]?\\d{4}|0[3-9][-\\s]?\\d{3,4}[-\\s]?\\d{4})(?!\\d)"
    )

    // Nombor akaun bank / kad (10 hingga 19 digit, dengan pilihan ruang atau sengkang)
    private val accountRegex = Regex(
        "(?<!\\d)(?:\\d{4}[-\\s]\\d{4}[-\\s]\\d{4}(?:[-\\s]\\d{2,4})?|\\d{10,16})(?!\\d)"
    )

    fun redactAll(input: String): RedactionResult {
        if (input.isBlank()) {
            return RedactionResult(input, 0, 0, 0, 0)
        }

        var working = input

        var emailCount = 0
        working = emailRegex.replace(working) {
            emailCount++
            MASK
        }

        var icCount = 0
        working = dashedIcRegex.replace(working) {
            icCount++
            MASK
        }

        var phoneCount = 0
        working = phoneRegex.replace(working) {
            phoneCount++
            MASK
        }

        var accountCount = 0
        working = accountRegex.replace(working) {
            accountCount++
            MASK
        }

        return RedactionResult(
            redactedText = working,
            icCount = icCount,
            phoneCount = phoneCount,
            emailCount = emailCount,
            accountCount = accountCount
        )
    }
}
