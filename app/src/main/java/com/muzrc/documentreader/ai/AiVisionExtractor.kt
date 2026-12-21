package com.muzrc.documentreader.ai

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.muzrc.documentreader.ocr.FormattedOcrOutput
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ocr.OcrBlock
import com.muzrc.documentreader.ocr.OcrLine
import com.muzrc.documentreader.ocr.OcrPageResult
import com.muzrc.documentreader.ocr.OcrSessionResult
import com.muzrc.documentreader.ocr.PendingScanPage
import com.muzrc.documentreader.pdf.PdfInspectionInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Orkestrator Ekstrak Teks Guna AI (Fasa 5b — Atas Risiko Sendiri):
 * - Memastikan EXIF dibuang & saiz imej dikecilkan (~1440 px) sebelum penghantaran inline.
 * - Menyokong pilihan Ekstrak Sahaja vs Ekstrak & Ringkas.
 * - Mewajibkan julat halaman terkawal untuk PDF (maksimum 10 halaman setiap sesi).
 */
object AiVisionExtractor {

    const val MAX_PDF_PAGES_PER_AI_BATCH = 10

    suspend fun extractFromPendingPages(
        context: Context,
        pages: List<PendingScanPage>,
        sourceLabel: String,
        config: ByokConfig,
        mode: AiExtractionMode,
        summaryStyle: SummaryStyle,
        layoutMode: LayoutOrderMode,
        onProgress: (String) -> Unit
    ): OcrSessionResult = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) {
            throw ByokException("Tiada halaman gambar untuk diekstrak.")
        }
        if (!config.isAiExtractionReady) {
            throw ByokException("Ekstrak Teks Guna AI belum diaktifkan atau tetapan BYOK belum lengkap.")
        }

        val createdPreviews = mutableListOf<String>()
        val pageResults = mutableListOf<OcrPageResult>()

        try {
            pages.forEachIndexed { idx, pending ->
                currentCoroutineContext().ensureActive()
                val pageNum = idx + 1
                val startMs = SystemClock.elapsedRealtime()

                onProgress("Halaman $pageNum/${pages.size}: Buang EXIF & kecilkan gambar (~1440 px)...")
                val prepared = AiVisionImagePreparer.preparePendingPage(context, pending)
                createdPreviews.add(prepared.previewFilePath)

                currentCoroutineContext().ensureActive()
                val kb = (prepared.byteSize / 1024).coerceAtLeast(1)
                onProgress("Halaman $pageNum/${pages.size}: Menghantar inline (${prepared.width}x${prepared.height}, ${kb} KB) ke AI...")

                val extractedText = ByokAiClient.extractTextFromImageInline(
                    config = config,
                    jpegBase64 = prepared.jpegBase64,
                    pageLabel = "Halaman $pageNum"
                )
                val durationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
                pageResults.add(
                    buildAiPageResult(
                        pageIndex = idx,
                        displayPageNumber = pageNum,
                        text = extractedText,
                        previewPath = prepared.previewFilePath,
                        imageWidth = prepared.width,
                        imageHeight = prepared.height,
                        durationMs = durationMs,
                        methodLabel = if (config.isLanEndpoint) "AI Visi LAN" else "AI Visi Awan"
                    )
                )
            }

            val timestamp = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
            val scopeTag = if (config.isLanEndpoint) "AI LAN" else "AI BYOK"
            var session = OcrSessionResult(
                title = "$sourceLabel ($scopeTag) • $timestamp",
                sourceLabel = if (sourceLabel.contains("Galeri", ignoreCase = true)) "Galeri (AI)" else "Imbasan (AI)",
                engineName = "${config.provider.label} (${config.modelName})",
                pages = pageResults,
                layoutMode = layoutMode
            )

            if (mode == AiExtractionMode.EXTRACT_AND_SUMMARIZE && session.activeText().isNotBlank()) {
                currentCoroutineContext().ensureActive()
                val summary = ByokAiClient.summarizeText(
                    config = config,
                    text = session.activeText(),
                    style = summaryStyle,
                    onProgress = onProgress
                )
                session = session.copy(summaryText = summary)
            }

            session
        } catch (ce: CancellationException) {
            ImageCacheManager.deleteFiles(createdPreviews)
            throw ce
        } catch (t: Throwable) {
            ImageCacheManager.deleteFiles(createdPreviews)
            throw t
        }
    }

    suspend fun extractFromPdfRange(
        context: Context,
        inspection: PdfInspectionInfo,
        startPage: Int,
        endPage: Int,
        config: ByokConfig,
        mode: AiExtractionMode,
        summaryStyle: SummaryStyle,
        layoutMode: LayoutOrderMode,
        onProgress: (String) -> Unit
    ): OcrSessionResult = withContext(Dispatchers.IO) {
        if (!config.isAiExtractionReady) {
            throw ByokException("Ekstrak Teks Guna AI belum diaktifkan atau tetapan BYOK belum lengkap.")
        }
        val pdfFile = File(inspection.cachedPdfPath)
        if (!pdfFile.exists()) {
            throw ByokException("Fail PDF sementara tidak lagi ditemui dalam cache.")
        }
        if (inspection.totalPages <= 0) {
            throw ByokException("Fail PDF tidak mempunyai halaman yang sah.")
        }

        val safeStart = startPage.coerceIn(1, inspection.totalPages)
        val safeEnd = endPage.coerceIn(safeStart, inspection.totalPages)
        val count = safeEnd - safeStart + 1
        if (count > MAX_PDF_PAGES_PER_AI_BATCH) {
            throw ByokException(
                "Ekstrak PDF guna AI dihadkan kepada maksimum $MAX_PDF_PAGES_PER_AI_BATCH halaman setiap sesi. Sila kecilkan julat halaman."
            )
        }

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val createdPreviews = mutableListOf<String>()
        val pageResults = mutableListOf<OcrPageResult>()

        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = try {
                PdfRenderer(pfd)
            } catch (e: SecurityException) {
                throw ByokException(
                    "PDF berkatalaluan tidak dapat dirender sebagai gambar oleh PdfRenderer Android untuk ekstrak AI. Sila guna mod Pembaca PDF Hibrid offline."
                )
            }

            for (offset in 0 until count) {
                currentCoroutineContext().ensureActive()
                val pdfPageNum = safeStart + offset
                val startMs = SystemClock.elapsedRealtime()

                onProgress("PDF Hal. $pdfPageNum (${offset + 1}/$count): Render & kecilkan (~1440 px, bebas EXIF)...")
                val prepared = AiVisionImagePreparer.preparePdfPage(
                    context = context,
                    renderer = renderer,
                    zeroBasedPageIndex = pdfPageNum - 1
                )
                createdPreviews.add(prepared.previewFilePath)

                currentCoroutineContext().ensureActive()
                val kb = (prepared.byteSize / 1024).coerceAtLeast(1)
                onProgress("PDF Hal. $pdfPageNum (${offset + 1}/$count): Menghantar inline (${prepared.width}x${prepared.height}, ${kb} KB) ke AI...")

                val extractedText = ByokAiClient.extractTextFromImageInline(
                    config = config,
                    jpegBase64 = prepared.jpegBase64,
                    pageLabel = "PDF Halaman $pdfPageNum"
                )
                val durationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
                pageResults.add(
                    buildAiPageResult(
                        pageIndex = offset,
                        displayPageNumber = pdfPageNum,
                        text = extractedText,
                        previewPath = prepared.previewFilePath,
                        imageWidth = prepared.width,
                        imageHeight = prepared.height,
                        durationMs = durationMs,
                        methodLabel = if (config.isLanEndpoint) "PDF AI LAN" else "PDF AI Awan"
                    )
                )
            }

            val cleanTitle = inspection.displayName.removeSuffix(".pdf").removeSuffix(".PDF")
            val rangeSuffix = " (Hal. $safeStart–$safeEnd)"
            var session = OcrSessionResult(
                title = "$cleanTitle$rangeSuffix",
                sourceLabel = if (config.isLanEndpoint) "PDF (AI LAN)" else "PDF (AI BYOK)",
                engineName = "${config.provider.label} (${config.modelName})",
                pages = pageResults,
                layoutMode = layoutMode
            )

            if (mode == AiExtractionMode.EXTRACT_AND_SUMMARIZE && session.activeText().isNotBlank()) {
                currentCoroutineContext().ensureActive()
                val summary = ByokAiClient.summarizeText(
                    config = config,
                    text = session.activeText(),
                    style = summaryStyle,
                    onProgress = onProgress
                )
                session = session.copy(summaryText = summary)
            }

            session
        } catch (ce: CancellationException) {
            ImageCacheManager.deleteFiles(createdPreviews)
            throw ce
        } catch (t: Throwable) {
            ImageCacheManager.deleteFiles(createdPreviews)
            throw t
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    private fun buildAiPageResult(
        pageIndex: Int,
        displayPageNumber: Int,
        text: String,
        previewPath: String,
        imageWidth: Int,
        imageHeight: Int,
        durationMs: Long,
        methodLabel: String
    ): OcrPageResult {
        val clean = text.trim()
        val formatted = FormattedOcrOutput(text = clean, lowConfidenceSpans = emptyList())
        val lines = clean.lines().filter { it.isNotBlank() }.map { lineText ->
            OcrLine(text = lineText, confidence = null, boundingBox = null, words = emptyList())
        }
        val block = OcrBlock(text = clean, boundingBox = null, lines = lines)

        return OcrPageResult(
            pageIndex = pageIndex,
            sourceImagePath = previewPath,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            blocks = if (lines.isEmpty()) emptyList() else listOf(block),
            lines = lines,
            rawText = clean,
            columnOutput = formatted,
            tableOutput = formatted,
            lowConfidenceWords = emptyList(),
            averageConfidence = null,
            durationMs = durationMs,
            displayPageNumber = displayPageNumber,
            extractionMethodLabel = methodLabel
        )
    }
}
