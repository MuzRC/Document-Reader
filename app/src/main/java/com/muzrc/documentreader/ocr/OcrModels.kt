package com.muzrc.documentreader.ocr

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

const val LOW_CONFIDENCE_THRESHOLD = 0.70f

enum class LayoutOrderMode(
    val label: String,
    val description: String
) {
    COLUMN_ARTICLE(
        label = "Kolum / Artikel",
        description = "Susun ikut perenggan dan kolum bacaan"
    ),
    TABLE_RECEIPT(
        label = "Jadual / Resit",
        description = "Susun ikut baris mendatar (paksi-Y) dari kiri ke kanan"
    )
}

data class BoundingRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class CropRegion(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val isFullImage: Boolean
        get() = left <= 0.005f && top <= 0.005f && right >= 0.995f && bottom >= 0.995f
}

data class PendingScanPage(
    val id: String = UUID.randomUUID().toString(),
    val imagePath: String,
    val rotationDegrees: Int = 0,
    val cropRegion: CropRegion = CropRegion()
)

data class OcrWord(
    val text: String,
    val confidence: Float?,
    val boundingBox: BoundingRect?
) {
    val isLowConfidence: Boolean
        get() = confidence != null && confidence < LOW_CONFIDENCE_THRESHOLD
}

data class OcrLine(
    val text: String,
    val confidence: Float?,
    val boundingBox: BoundingRect?,
    val words: List<OcrWord>
)

data class OcrBlock(
    val text: String,
    val boundingBox: BoundingRect?,
    val lines: List<OcrLine>
)

data class HighlightedWordSpan(
    val start: Int,
    val end: Int,
    val word: OcrWord,
    val pageIndex: Int
)

data class FormattedOcrOutput(
    val text: String,
    val lowConfidenceSpans: List<HighlightedWordSpan>
)

data class WordCropPreview(
    val bitmap: android.graphics.Bitmap,
    val targetLeftFraction: Float,
    val targetTopFraction: Float,
    val targetRightFraction: Float,
    val targetBottomFraction: Float
)

data class OcrPageResult(
    val pageIndex: Int,
    val sourceImagePath: String?,
    val imageWidth: Int,
    val imageHeight: Int,
    val blocks: List<OcrBlock>,
    val lines: List<OcrLine>,
    val rawText: String,
    val columnOutput: FormattedOcrOutput,
    val tableOutput: FormattedOcrOutput,
    val lowConfidenceWords: List<OcrWord>,
    val averageConfidence: Float?,
    val durationMs: Long,
    val displayPageNumber: Int = pageIndex + 1,
    val extractionMethodLabel: String = "OCR Offline"
) {
    fun outputFor(mode: LayoutOrderMode): FormattedOcrOutput {
        return when (mode) {
            LayoutOrderMode.COLUMN_ARTICLE -> columnOutput
            LayoutOrderMode.TABLE_RECEIPT -> tableOutput
        }
    }
}

data class OcrSessionResult(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val sourceLabel: String,
    val engineName: String,
    val pages: List<OcrPageResult>,
    val layoutMode: LayoutOrderMode,
    val editedText: String? = null,
    val activeLowConfidenceSpans: List<HighlightedWordSpan>? = null,
    val summaryText: String? = null,
    val isSavedInHistory: Boolean = false,
    val storedPageCount: Int? = null,
    val storedHybridBreakdown: String? = null,
    val storedAverageConfidence: Float? = null,
    val storedDurationMs: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val isManuallyEdited: Boolean
        get() = editedText != null

    val displayPageCount: Int
        get() = (storedPageCount ?: pages.size).coerceAtLeast(1)

    val totalLowConfidenceWords: Int
        get() = currentOutput().lowConfidenceSpans.size

    val totalDurationMs: Long
        get() = storedDurationMs ?: pages.sumOf { it.durationMs }

    val averageConfidence: Float?
        get() {
            val valid = pages.mapNotNull { it.averageConfidence }
            return if (valid.isNotEmpty()) valid.average().toFloat() else storedAverageConfidence
        }

    val cachedImagePaths: List<String>
        get() = pages.mapNotNull { it.sourceImagePath }.distinct()

    fun hybridBreakdownLabel(): String? {
        if (!storedHybridBreakdown.isNullOrBlank()) return storedHybridBreakdown
        val digitalCount = pages.count { it.extractionMethodLabel.contains("Teks Asli", ignoreCase = true) }
        val ocrCount = pages.count { it.extractionMethodLabel.contains("OCR", ignoreCase = true) }
        return when {
            digitalCount > 0 && ocrCount > 0 -> "$digitalCount digital, $ocrCount OCR"
            digitalCount > 0 -> "$digitalCount hal. teks asli PDF"
            else -> null
        }
    }

    fun combinedOutput(mode: LayoutOrderMode = layoutMode): FormattedOcrOutput {
        if (pages.isEmpty()) return FormattedOcrOutput("", emptyList())
        if (pages.size == 1 && pages.first().displayPageNumber == 1) {
            return pages.first().outputFor(mode)
        }

        val builder = StringBuilder()
        val spans = mutableListOf<HighlightedWordSpan>()
        pages.forEachIndexed { idx, page ->
            if (idx > 0) {
                builder.append("\n\n")
            }
            val methodHint = if (page.extractionMethodLabel.contains("Teks Asli", ignoreCase = true)) {
                " [Teks Asli]"
            } else {
                ""
            }
            builder.append("--- Halaman ${page.displayPageNumber}$methodHint ---\n")
            val pageOffset = builder.length
            val pageOut = page.outputFor(mode)
            builder.append(pageOut.text)
            pageOut.lowConfidenceSpans.forEach { span ->
                spans.add(
                    span.copy(
                        start = span.start + pageOffset,
                        end = span.end + pageOffset
                    )
                )
            }
        }
        return FormattedOcrOutput(
            text = builder.toString(),
            lowConfidenceSpans = spans
        )
    }

    /**
     * Mengembalikan teks aktif (sama ada hasil suntingan pengguna atau hasil OCR susunan aktif)
     * bersama senarai span perkataan keyakinan rendah yang masih selari.
     */
    fun currentOutput(): FormattedOcrOutput {
        val base = combinedOutput(layoutMode)
        val custom = editedText ?: return base
        val spans = activeLowConfidenceSpans.orEmpty().filter {
            it.start >= 0 && it.end <= custom.length && it.start < it.end
        }
        return FormattedOcrOutput(text = custom, lowConfidenceSpans = spans)
    }

    fun activeText(): String = currentOutput().text

    fun replaceSpan(
        start: Int,
        end: Int,
        replacement: String,
        removeMatchedSpan: Boolean = true
    ): OcrSessionResult {
        val current = currentOutput()
        if (start < 0 || end > current.text.length || start > end) return this

        val newText = buildString(current.text.length - (end - start) + replacement.length) {
            append(current.text, 0, start)
            append(replacement)
            append(current.text, end, current.text.length)
        }
        val delta = replacement.length - (end - start)

        val updatedSpans = current.lowConfidenceSpans.mapNotNull { span ->
            when {
                span.end <= start -> span
                span.start >= end -> span.copy(
                    start = span.start + delta,
                    end = span.end + delta
                )
                else -> {
                    if (removeMatchedSpan) null else span
                }
            }
        }

        return copy(
            editedText = newText,
            activeLowConfidenceSpans = updatedSpans
        )
    }

    fun exportAsMarkdown(): String {
        val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
            .format(Date(createdAtMillis))
        val confStr = averageConfidence?.let {
            String.format(Locale.US, "%.0f%%", it * 100f)
        } ?: "Teks Asli / Tidak berkenaan"

        return buildString {
            append("# ").append(title).append("\n\n")
            append("- **Sumber:** ").append(sourceLabel).append("\n")
            append("- **Enjin:** ").append(engineName).append("\n")
            append("- **Halaman:** ").append(displayPageCount).append("\n")
            hybridBreakdownLabel()?.let { breakdown ->
                append("- **Pecahan Hibrid:** ").append(breakdown).append("\n")
            }
            append("- **Susunan:** ").append(layoutMode.label).append("\n")
            append("- **Keyakinan Purata:** ").append(confStr).append("\n")
            append("- **Tarikh Imbasan:** ").append(dateStr).append("\n\n")
            if (!summaryText.isNullOrBlank()) {
                append("## Ringkasan\n\n")
                append(summaryText.trim()).append("\n\n")
            }
            append("---\n\n")
            append(activeText().trim()).append("\n")
        }
    }

    fun suggestedFileName(extension: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(createdAtMillis))
        return "DocumentReader_${stamp}.$extension"
    }
}
