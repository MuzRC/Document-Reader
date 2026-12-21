package com.muzrc.documentreader.ocr

import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Implementasi teras OCR offline menggunakan Google ML Kit Text Recognition v2 (bundled).
 * Model skrip Latin dibungkus dalam APK — berjalan 100% tanpa internet.
 */
class MlKitOcrEngine : OcrEngine {

    override val id: String = "mlkit_v2_latin_bundled"
    override val displayName: String = "ML Kit v2 Bundled (Offline)"

    private val recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun recognize(
        bitmap: Bitmap,
        pageIndex: Int,
        sourceImagePath: String?
    ): OcrPageResult = withContext(Dispatchers.Default) {
        val startMs = SystemClock.elapsedRealtime()
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val visionText = processAsync(inputImage)

        val blocks = mutableListOf<OcrBlock>()
        val allLines = mutableListOf<OcrLine>()
        val lowConfidenceWords = mutableListOf<OcrWord>()
        val allWordConfidences = mutableListOf<Float>()

        for (textBlock in visionText.textBlocks) {
            val blockLines = mutableListOf<OcrLine>()
            for (line in textBlock.lines) {
                val words = line.elements.map { element ->
                    val conf = element.confidence.takeIf { !it.isNaN() && it in 0f..1f }
                    if (conf != null) {
                        allWordConfidences.add(conf)
                    }
                    val word = OcrWord(
                        text = element.text,
                        confidence = conf,
                        boundingBox = element.boundingBox?.let { r ->
                            BoundingRect(r.left, r.top, r.right, r.bottom)
                        }
                    )
                    if (word.isLowConfidence) {
                        lowConfidenceWords.add(word)
                    }
                    word
                }

                val lineConf = line.confidence.takeIf { !it.isNaN() && it in 0f..1f }
                val ocrLine = OcrLine(
                    text = line.text,
                    confidence = lineConf,
                    boundingBox = line.boundingBox?.let { r ->
                        BoundingRect(r.left, r.top, r.right, r.bottom)
                    },
                    words = words
                )
                blockLines.add(ocrLine)
                allLines.add(ocrLine)
            }

            blocks.add(
                OcrBlock(
                    text = textBlock.text,
                    boundingBox = textBlock.boundingBox?.let { r ->
                        BoundingRect(r.left, r.top, r.right, r.bottom)
                    },
                    lines = blockLines
                )
            )
        }

        val columnOutput = BoundingBoxLayoutSorter.formatColumnArticle(
            blocks = blocks,
            pageIndex = pageIndex,
            imageWidth = bitmap.width
        )
        val tableOutput = BoundingBoxLayoutSorter.formatTableReceipt(
            lines = allLines,
            pageIndex = pageIndex
        )
        val avgConf = if (allWordConfidences.isEmpty()) {
            null
        } else {
            allWordConfidences.average().toFloat()
        }
        val durationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)

        OcrPageResult(
            pageIndex = pageIndex,
            sourceImagePath = sourceImagePath,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            blocks = blocks,
            lines = allLines,
            rawText = visionText.text,
            columnOutput = columnOutput,
            tableOutput = tableOutput,
            lowConfidenceWords = lowConfidenceWords,
            averageConfidence = avgConf,
            durationMs = durationMs
        )
    }

    private suspend fun processAsync(inputImage: InputImage): Text =
        suspendCancellableCoroutine { continuation ->
            recognizer.process(inputImage)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) {
                        continuation.resume(result)
                    }
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) {
                        continuation.resumeWithException(error)
                    }
                }
        }

    override fun close() {
        recognizer.close()
    }
}
