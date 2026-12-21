package com.muzrc.documentreader.ocr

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
    val durationMs: Long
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
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val totalLowConfidenceWords: Int
        get() = pages.sumOf { it.lowConfidenceWords.size }

    val totalDurationMs: Long
        get() = pages.sumOf { it.durationMs }

    val averageConfidence: Float?
        get() {
            val valid = pages.mapNotNull { it.averageConfidence }
            return if (valid.isEmpty()) null else valid.average().toFloat()
        }

    fun combinedOutput(mode: LayoutOrderMode = layoutMode): FormattedOcrOutput {
        if (pages.isEmpty()) return FormattedOcrOutput("", emptyList())
        if (pages.size == 1) return pages.first().outputFor(mode)

        val builder = StringBuilder()
        val spans = mutableListOf<HighlightedWordSpan>()
        pages.forEachIndexed { idx, page ->
            if (idx > 0) {
                builder.append("\n\n")
            }
            builder.append("--- Halaman ${idx + 1} ---\n")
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
}
