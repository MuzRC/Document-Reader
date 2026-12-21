package com.muzrc.documentreader.ocr

import java.util.Locale
import kotlin.math.ceil

enum class ReviewCategory(val label: String) {
    CURRENCY_RM("Format RM"),
    DATE_FORMAT("Format Tarikh"),
    MONTH_SPELLING("Ejaan Bulan BM"),
    DIGIT_CONFUSION("Aksara 0/O & 1/l")
}

data class TextReviewSuggestion(
    val id: String,
    val start: Int,
    val end: Int,
    val original: String,
    val suggested: String,
    val category: ReviewCategory,
    val reason: String
)

data class OfflineDocumentStats(
    val wordCount: Int,
    val lineCount: Int,
    val charCount: Int,
    val readingTimeLabel: String,
    val detectedAmounts: List<String>,
    val detectedDates: List<String>
)

/**
 * Pembantu Semakan Bahasa Melayu 100% offline:
 * - Mengesan & mencadangkan pembetulan format mata wang RM, tarikh, ejaan bulan BM,
 *   serta kekeliruan lazim OCR seperti 0/O dan 1/l.
 * - Menyediakan statistik asas dan ekstraksi nilai RM/tarikh untuk sub-tab Ringkasan.
 */
object MalayTextReviewHelper {

    private val rmRegex = Regex("\\b[Rr][Mm]\\s*[0-9OoIl][0-9OoIl,\\.]*\\b")
    private val numericDateRegex = Regex(
        "\\b([0-3OoIl][0-9OoIl])\\s*([/\\-])\\s*([0-1OoIl][0-9OoIl])\\s*([/\\-])\\s*((?:19|20|2[Oo])[0-9OoIl]{2})\\b"
    )
    private val confusedYearRegex = Regex("\\b(?:19|2[Oo])[0-9Oo]{2}\\b")
    private val bmDateExtractRegex = Regex(
        "\\b\\d{1,2}\\s+(?:Januari|Februari|Mac|April|Mei|Jun|Julai|Ogos|September|Oktober|November|Disember)\\s+\\d{4}\\b",
        RegexOption.IGNORE_CASE
    )
    private val cleanAmountExtractRegex = Regex("\\bRM\\s?\\d[\\d,]*(?:\\.\\d{2})?\\b", RegexOption.IGNORE_CASE)
    private val cleanDateExtractRegex = Regex("\\b\\d{1,2}[/\\-]\\d{1,2}[/\\-](?:19|20)\\d{2}\\b")
    private val whitespaceRegex = Regex("\\s+")
    private val rmSpaceRegex = Regex("RM\\s*")

    private val bmMonthTypos = linkedMapOf(
        "Januan" to "Januari",
        "Januarl" to "Januari",
        "Februan" to "Februari",
        "Februarl" to "Februari",
        "Apnl" to "April",
        "Aprll" to "April",
        "Jutai" to "Julai",
        "Julal" to "Julai",
        "Oktoher" to "Oktober",
        "Novemher" to "November",
        "Disemher" to "Disember",
        "Septemher" to "September"
    )

    fun findSuggestions(text: String): List<TextReviewSuggestion> {
        if (text.isBlank()) return emptyList()

        val found = mutableListOf<TextReviewSuggestion>()
        val occupiedRanges = mutableListOf<IntRange>()

        fun overlapsExisting(range: IntRange): Boolean {
            return occupiedRanges.any { existing ->
                range.first <= existing.last && existing.first <= range.last
            }
        }

        // 1. Semakan format RM
        rmRegex.findAll(text).forEach { match ->
            val raw = match.value
            val normalized = normalizeRmToken(raw)
            if (normalized != null && normalized != raw && !overlapsExisting(match.range)) {
                occupiedRanges.add(match.range)
                found.add(
                    TextReviewSuggestion(
                        id = "rm_${match.range.first}_${match.range.last}",
                        start = match.range.first,
                        end = match.range.last + 1,
                        original = raw,
                        suggested = normalized,
                        category = ReviewCategory.CURRENCY_RM,
                        reason = "Selaraskan format mata wang RM dan aksara nombor"
                    )
                )
            }
        }

        // 2. Semakan format tarikh (DD/MM/YYYY)
        numericDateRegex.findAll(text).forEach { match ->
            if (overlapsExisting(match.range)) return@forEach
            val raw = match.value
            val dayStr = fixDigitLetters(match.groupValues[1])
            val monthStr = fixDigitLetters(match.groupValues[3])
            val yearStr = fixDigitLetters(match.groupValues[5])

            val day = dayStr.toIntOrNull()
            val month = monthStr.toIntOrNull()
            if (day != null && month != null && day in 1..31 && month in 1..12) {
                val formatted = String.format(Locale.US, "%02d/%02d/%s", day, month, yearStr)
                if (formatted != raw) {
                    occupiedRanges.add(match.range)
                    found.add(
                        TextReviewSuggestion(
                            id = "date_${match.range.first}_${match.range.last}",
                            start = match.range.first,
                            end = match.range.last + 1,
                            original = raw,
                            suggested = formatted,
                            category = ReviewCategory.DATE_FORMAT,
                            reason = "Seragamkan format tarikh DD/MM/YYYY"
                        )
                    )
                }
            }
        }

        // 3. Semakan ejaan bulan Bahasa Melayu yang lazim tersilap OCR
        bmMonthTypos.forEach { (typo, correct) ->
            val regex = Regex("\\b${Regex.escape(typo)}\\b", RegexOption.IGNORE_CASE)
            regex.findAll(text).forEach { match ->
                if (overlapsExisting(match.range)) return@forEach
                val raw = match.value
                val target = if (raw.all { it.isUpperCase() }) correct.uppercase(Locale.US) else correct
                if (target != raw) {
                    occupiedRanges.add(match.range)
                    found.add(
                        TextReviewSuggestion(
                            id = "month_${match.range.first}_${match.range.last}",
                            start = match.range.first,
                            end = match.range.last + 1,
                            original = raw,
                            suggested = target,
                            category = ReviewCategory.MONTH_SPELLING,
                            reason = "Pembetulan ejaan bulan Bahasa Melayu"
                        )
                    )
                }
            }
        }

        // 4. Semakan tahun terkeliru O/0 (contoh 2O26 -> 2026)
        confusedYearRegex.findAll(text).forEach { match ->
            if (overlapsExisting(match.range)) return@forEach
            val raw = match.value
            if (raw.contains('O', ignoreCase = true)) {
                val fixed = fixDigitLetters(raw)
                val yr = fixed.toIntOrNull()
                if (yr != null && yr in 1900..2099 && fixed != raw) {
                    occupiedRanges.add(match.range)
                    found.add(
                        TextReviewSuggestion(
                            id = "yr_${match.range.first}_${match.range.last}",
                            start = match.range.first,
                            end = match.range.last + 1,
                            original = raw,
                            suggested = fixed,
                            category = ReviewCategory.DIGIT_CONFUSION,
                            reason = "Huruf O dalam tahun dicadangkan kepada angka 0"
                        )
                    )
                }
            }
        }

        return found.sortedBy { it.start }
    }

    /**
     * Terapkan kesemua cadangan dari belakang ke hadapan supaya offset tidak beralih.
     */
    fun applyAllSuggestions(
        session: OcrSessionResult,
        suggestions: List<TextReviewSuggestion>
    ): OcrSessionResult {
        var updated = session
        suggestions.sortedByDescending { it.start }.forEach { item ->
            updated = updated.replaceSpan(
                start = item.start,
                end = item.end,
                replacement = item.suggested,
                removeMatchedSpan = true
            )
        }
        return updated
    }

    /**
     * Cadangan cepat untuk satu perkataan keyakinan rendah (< 0.70), fokus 0/O dan 1/l/I.
     */
    fun quickCandidatesForWord(word: String): List<String> {
        if (word.isBlank()) return emptyList()
        val candidates = linkedSetOf<String>()

        if (word.any { it == 'O' || it == 'o' }) {
            candidates.add(word.replace('O', '0').replace('o', '0'))
        }
        if (word.contains('0')) {
            candidates.add(word.replace('0', 'O'))
        }
        if (word.any { it == 'l' || it == 'I' }) {
            candidates.add(word.replace('l', '1').replace('I', '1'))
        }
        if (word.contains('1')) {
            candidates.add(word.replace('1', 'l'))
            candidates.add(word.replace('1', 'I'))
        }
        normalizeRmToken(word)?.let { candidates.add(it) }

        candidates.remove(word)
        return candidates.take(4)
    }

    fun computeStats(text: String): OfflineDocumentStats {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return OfflineDocumentStats(
                wordCount = 0,
                lineCount = 0,
                charCount = 0,
                readingTimeLabel = "< 1 minit",
                detectedAmounts = emptyList(),
                detectedDates = emptyList()
            )
        }

        val words = trimmed.split(whitespaceRegex).filter { it.isNotBlank() }
        val lines = trimmed.lines().filter { it.isNotBlank() }
        val mins = ceil(words.size / 200.0).toInt().coerceAtLeast(1)
        val readingTime = if (words.size < 120) "< 1 minit" else "~$mins minit"

        val amounts = cleanAmountExtractRegex.findAll(trimmed)
            .map { it.value.uppercase(Locale.US).replace(rmSpaceRegex, "RM ") }
            .distinct()
            .take(10)
            .toList()

        val dates = buildList {
            cleanDateExtractRegex.findAll(trimmed).forEach { add(it.value) }
            bmDateExtractRegex.findAll(trimmed).forEach { add(it.value) }
        }.distinct().take(10)

        return OfflineDocumentStats(
            wordCount = words.size,
            lineCount = lines.size,
            charCount = trimmed.length,
            readingTimeLabel = readingTime,
            detectedAmounts = amounts,
            detectedDates = dates
        )
    }

    private fun normalizeRmToken(raw: String): String? {
        if (!raw.startsWith("rm", ignoreCase = true)) return null
        val rest = raw.substring(2).trim()
        if (rest.isEmpty()) return null

        var fixedNum = fixDigitLetters(rest)
        if (!fixedNum.all { it.isDigit() || it == ',' || it == '.' }) return null
        if (fixedNum.none { it.isDigit() }) return null

        // Tukar koma perpuluhan sen Malaysia (contoh 12,50 -> 12.50) tetapi kekalkan pemisah ribu (1,200.00)
        if (fixedNum.contains(',') && !fixedNum.contains('.')) {
            val parts = fixedNum.split(',')
            if (parts.size == 2 && parts[1].length == 2) {
                fixedNum = "${parts[0]}.${parts[1]}"
            }
        }
        return "RM $fixedNum"
    }

    private fun fixDigitLetters(input: String): String {
        return input
            .replace('O', '0')
            .replace('o', '0')
            .replace('l', '1')
            .replace('I', '1')
    }
}
