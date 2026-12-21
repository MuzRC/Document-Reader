package com.muzrc.documentreader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import com.muzrc.documentreader.ocr.FormattedOcrOutput
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ocr.OcrBlock
import com.muzrc.documentreader.ocr.OcrEngine
import com.muzrc.documentreader.ocr.OcrLine
import com.muzrc.documentreader.ocr.OcrPageResult
import com.muzrc.documentreader.ocr.OcrSessionResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Enjin Pembaca PDF Hibrid 100% Offline:
 * 1. Mengesan jenis PDF (Teks Asli, Imbasan, atau Hibrid) melalui sampel halaman awal.
 * 2. Mengekstrak teks asli halaman digital menggunakan PDFBox-Android.
 * 3. Jatuh secara automatik ke Android PdfRenderer -> ML Kit v2 bundled bagi halaman imbasan.
 * 4. Menyokong julat halaman, kemajuan berperingkat, dan pembatalan serta-merta.
 */
object HybridPdfProcessor {

    private const val MIN_MEANINGFUL_CHARS = 24
    private const val OCR_TARGET_LONG_SIDE = 1850
    private const val PREVIEW_TARGET_LONG_SIDE = 1150

    private fun ensurePdfBoxReady(context: Context) {
        if (!PDFBoxResourceLoader.isReady()) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }
    }

    /**
     * Salin fail PDF pilihan pengguna (SAF URI) ke cache tempatan untuk semakan & pemprosesan.
     */
    suspend fun importPdfUriToCache(
        context: Context,
        uri: Uri
    ): Triple<File, String, Long> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = "Dokumen.pdf"
        var reportedSize = -1L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        reportedSize = cursor.getLong(sizeIdx)
                    }
                }
            }

        val outFile = File(ImageCacheManager.getCacheDir(context), "pdf_${UUID.randomUUID()}.pdf")
        resolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        } ?: throw IllegalStateException("Tidak dapat membuka fail PDF yang dipilih.")

        val finalSize = if (outFile.length() > 0L) outFile.length() else reportedSize.coerceAtLeast(0L)
        if (finalSize <= 0L) {
            outFile.delete()
            throw IllegalArgumentException("Fail PDF kosong atau rosak.")
        }

        Triple(outFile, displayName, finalSize)
    }

    /**
     * Imbas sampel halaman (sehingga 5 halaman) untuk mengenal pasti jenis PDF:
     * Teks Asli (Digital), Imbasan (Gambar), atau Hibrid.
     */
    suspend fun inspectPdf(
        context: Context,
        cachedPdfFile: File,
        displayName: String,
        fileSizeBytes: Long,
        password: String = ""
    ): PdfInspectionInfo = withContext(Dispatchers.IO) {
        ensurePdfBoxReady(context)
        if (!cachedPdfFile.exists()) {
            throw IllegalStateException("Fail PDF sementara tidak ditemui.")
        }

        val document = try {
            if (password.isEmpty()) {
                PDDocument.load(cachedPdfFile)
            } else {
                PDDocument.load(cachedPdfFile, password)
            }
        } catch (e: Exception) {
            if (isPasswordError(e)) {
                return@withContext PdfInspectionInfo(
                    cachedPdfPath = cachedPdfFile.absolutePath,
                    displayName = displayName,
                    fileSizeBytes = fileSizeBytes,
                    totalPages = 0,
                    detectedType = PdfDocumentType.EMPTY,
                    sampleDigitalPages = 0,
                    sampleScannedPages = 0,
                    isPasswordProtected = true,
                    unlockedPassword = ""
                )
            }
            throw IllegalStateException(
                "Gagal membaca fail PDF: ${e.localizedMessage ?: "Format tidak disokong atau rosak."}",
                e
            )
        }

        document.use { doc ->
            val totalPages = doc.numberOfPages
            if (totalPages <= 0) {
                return@withContext PdfInspectionInfo(
                    cachedPdfPath = cachedPdfFile.absolutePath,
                    displayName = displayName,
                    fileSizeBytes = fileSizeBytes,
                    totalPages = 0,
                    detectedType = PdfDocumentType.EMPTY,
                    sampleDigitalPages = 0,
                    sampleScannedPages = 0,
                    isPasswordProtected = false,
                    unlockedPassword = password
                )
            }

            val sampleIndices = pickSamplePages(totalPages)
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            var digitalCount = 0
            var scannedCount = 0

            for (pageNum in sampleIndices) {
                currentCoroutineContext().ensureActive()
                stripper.startPage = pageNum
                stripper.endPage = pageNum
                val extracted = runCatching { stripper.getText(doc) }.getOrDefault("")
                if (isMeaningfulDigitalText(extracted)) {
                    digitalCount++
                } else {
                    scannedCount++
                }
            }

            val detectedType = when {
                digitalCount > 0 && scannedCount > 0 -> PdfDocumentType.HYBRID
                digitalCount > 0 -> PdfDocumentType.DIGITAL
                else -> PdfDocumentType.SCANNED
            }

            PdfInspectionInfo(
                cachedPdfPath = cachedPdfFile.absolutePath,
                displayName = displayName,
                fileSizeBytes = fileSizeBytes,
                totalPages = totalPages,
                detectedType = detectedType,
                sampleDigitalPages = digitalCount,
                sampleScannedPages = scannedCount,
                isPasswordProtected = false,
                unlockedPassword = password
            )
        }
    }

    /**
     * Proses julat halaman PDF secara berperingkat (halaman demi halaman) dengan sokongan Batal.
     */
    suspend fun processRange(
        context: Context,
        inspection: PdfInspectionInfo,
        startPage: Int,
        endPage: Int,
        mode: PdfProcessingMode,
        layoutMode: LayoutOrderMode,
        ocrEngine: OcrEngine,
        onProgress: (PdfPageProgress) -> Unit
    ): OcrSessionResult = withContext(Dispatchers.IO) {
        ensurePdfBoxReady(context)

        val pdfFile = File(inspection.cachedPdfPath)
        if (!pdfFile.exists()) {
            throw IllegalStateException("Fail PDF tidak lagi tersedia dalam cache.")
        }

        val safeStart = startPage.coerceIn(1, inspection.totalPages.coerceAtLeast(1))
        val safeEnd = endPage.coerceIn(safeStart, inspection.totalPages.coerceAtLeast(1))
        val totalSelected = safeEnd - safeStart + 1

        val createdPreviewPaths = mutableListOf<String>()
        val pageResults = mutableListOf<OcrPageResult>()
        var digitalPagesDone = 0
        var ocrPagesDone = 0

        var pdDocument: PDDocument? = null
        var pfd: ParcelFileDescriptor? = null
        var pdfRenderer: PdfRenderer? = null

        try {
            pdDocument = if (inspection.unlockedPassword.isEmpty()) {
                PDDocument.load(pdfFile)
            } else {
                PDDocument.load(pdfFile, inspection.unlockedPassword)
            }

            // Buka PdfRenderer untuk fallback OCR dan pratonton tab Asal
            runCatching {
                val fd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                pfd = fd
                pdfRenderer = PdfRenderer(fd)
            }

            val stripper = PDFTextStripper().apply { sortByPosition = true }

            for (offset in 0 until totalSelected) {
                currentCoroutineContext().ensureActive()
                val pdfPageNum = safeStart + offset
                val pageStartMs = SystemClock.elapsedRealtime()

                onProgress(
                    PdfPageProgress(
                        currentStep = offset,
                        totalSteps = totalSelected,
                        activePdfPageNumber = pdfPageNum,
                        statusText = "Menyemak halaman $pdfPageNum (${offset + 1}/$totalSelected)...",
                        digitalPagesDone = digitalPagesDone,
                        ocrPagesDone = ocrPagesDone
                    )
                )

                var digitalText = ""
                if (mode == PdfProcessingMode.AUTO_HYBRID) {
                    stripper.startPage = pdfPageNum
                    stripper.endPage = pdfPageNum
                    digitalText = runCatching { stripper.getText(pdDocument) }.getOrDefault("")
                }

                val useDigital = mode == PdfProcessingMode.AUTO_HYBRID && isMeaningfulDigitalText(digitalText)

                if (useDigital) {
                    onProgress(
                        PdfPageProgress(
                            currentStep = offset,
                            totalSteps = totalSelected,
                            activePdfPageNumber = pdfPageNum,
                            statusText = "Halaman $pdfPageNum: Ekstrak teks asli (PDFBox)...",
                            digitalPagesDone = digitalPagesDone,
                            ocrPagesDone = ocrPagesDone
                        )
                    )

                    val cleanText = cleanDigitalPdfText(digitalText)
                    val previewInfo = renderPageToCachedJpeg(
                        context = context,
                        renderer = pdfRenderer,
                        zeroBasedPageIndex = pdfPageNum - 1,
                        targetLongSide = PREVIEW_TARGET_LONG_SIDE,
                        renderMode = PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )
                    previewInfo?.first?.let { createdPreviewPaths.add(it.absolutePath) }

                    val durationMs = (SystemClock.elapsedRealtime() - pageStartMs).coerceAtLeast(1L)
                    val formatted = FormattedOcrOutput(text = cleanText, lowConfidenceSpans = emptyList())
                    val lines = cleanText.lines().filter { it.isNotBlank() }.map { lineText ->
                        OcrLine(text = lineText, confidence = null, boundingBox = null, words = emptyList())
                    }
                    val block = OcrBlock(text = cleanText, boundingBox = null, lines = lines)

                    pageResults.add(
                        OcrPageResult(
                            pageIndex = offset,
                            sourceImagePath = previewInfo?.first?.absolutePath,
                            imageWidth = previewInfo?.second ?: 0,
                            imageHeight = previewInfo?.third ?: 0,
                            blocks = if (lines.isEmpty()) emptyList() else listOf(block),
                            lines = lines,
                            rawText = cleanText,
                            columnOutput = formatted,
                            tableOutput = formatted,
                            lowConfidenceWords = emptyList(),
                            averageConfidence = null,
                            durationMs = durationMs,
                            displayPageNumber = pdfPageNum,
                            extractionMethodLabel = "Teks Asli PDF"
                        )
                    )
                    digitalPagesDone++
                } else {
                    onProgress(
                        PdfPageProgress(
                            currentStep = offset,
                            totalSteps = totalSelected,
                            activePdfPageNumber = pdfPageNum,
                            statusText = "Halaman $pdfPageNum: Halaman imbasan — jalankan OCR ML Kit...",
                            digitalPagesDone = digitalPagesDone,
                            ocrPagesDone = ocrPagesDone
                        )
                    )

                    val renderer = pdfRenderer
                    if (renderer == null || (pdfPageNum - 1) !in 0 until renderer.pageCount) {
                        // Kes khas PDF berkatalaluan (PdfRenderer Android tidak menyokong kata laluan)
                        val fallbackText = cleanDigitalPdfText(digitalText).ifBlank {
                            "[Halaman $pdfPageNum adalah halaman imbasan di dalam PDF berkatalaluan dan tidak dapat dirender oleh PdfRenderer peranti ini.]"
                        }
                        val formatted = FormattedOcrOutput(text = fallbackText, lowConfidenceSpans = emptyList())
                        pageResults.add(
                            OcrPageResult(
                                pageIndex = offset,
                                sourceImagePath = null,
                                imageWidth = 0,
                                imageHeight = 0,
                                blocks = emptyList(),
                                lines = emptyList(),
                                rawText = fallbackText,
                                columnOutput = formatted,
                                tableOutput = formatted,
                                lowConfidenceWords = emptyList(),
                                averageConfidence = null,
                                durationMs = (SystemClock.elapsedRealtime() - pageStartMs).coerceAtLeast(1L),
                                displayPageNumber = pdfPageNum,
                                extractionMethodLabel = "Teks Asli PDF"
                            )
                        )
                        digitalPagesDone++
                    } else {
                        val rendered = renderPageToBitmapAndCache(
                            context = context,
                            renderer = renderer,
                            zeroBasedPageIndex = pdfPageNum - 1,
                            targetLongSide = OCR_TARGET_LONG_SIDE
                        )
                        createdPreviewPaths.add(rendered.second.absolutePath)
                        val ocrPage = try {
                            currentCoroutineContext().ensureActive()
                            ocrEngine.recognize(
                                bitmap = rendered.first,
                                pageIndex = offset,
                                sourceImagePath = rendered.second.absolutePath
                            ).copy(
                                displayPageNumber = pdfPageNum,
                                extractionMethodLabel = "OCR Offline"
                            )
                        } finally {
                            if (!rendered.first.isRecycled) {
                                rendered.first.recycle()
                            }
                        }
                        pageResults.add(ocrPage)
                        ocrPagesDone++
                    }
                }

                onProgress(
                    PdfPageProgress(
                        currentStep = offset + 1,
                        totalSteps = totalSelected,
                        activePdfPageNumber = pdfPageNum,
                        statusText = "Selesai halaman $pdfPageNum (${offset + 1}/$totalSelected)",
                        digitalPagesDone = digitalPagesDone,
                        ocrPagesDone = ocrPagesDone
                    )
                )
            }

            val cleanTitle = inspection.displayName.removeSuffix(".pdf").removeSuffix(".PDF")
            val rangeSuffix = if (safeStart == 1 && safeEnd == inspection.totalPages) {
                ""
            } else {
                " (Hal. $safeStart–$safeEnd)"
            }

            val sourceLabel = when {
                digitalPagesDone > 0 && ocrPagesDone > 0 -> "PDF Hibrid"
                digitalPagesDone > 0 -> "PDF Digital"
                else -> "PDF Imbasan"
            }
            val engineName = when {
                digitalPagesDone > 0 && ocrPagesDone > 0 -> "PDFBox-Android + ${ocrEngine.displayName}"
                digitalPagesDone > 0 -> "PDFBox-Android (Offline)"
                else -> "PdfRenderer + ${ocrEngine.displayName}"
            }

            OcrSessionResult(
                title = "$cleanTitle$rangeSuffix",
                sourceLabel = sourceLabel,
                engineName = engineName,
                pages = pageResults,
                layoutMode = layoutMode
            )
        } catch (ce: CancellationException) {
            ImageCacheManager.deleteFiles(createdPreviewPaths)
            throw ce
        } catch (t: Throwable) {
            ImageCacheManager.deleteFiles(createdPreviewPaths)
            throw t
        } finally {
            runCatching { pdfRenderer?.close() }
            runCatching { pfd?.close() }
            runCatching { pdDocument?.close() }
        }
    }

    private fun renderPageToBitmapAndCache(
        context: Context,
        renderer: PdfRenderer,
        zeroBasedPageIndex: Int,
        targetLongSide: Int
    ): Pair<Bitmap, File> {
        val page = renderer.openPage(zeroBasedPageIndex)
        return page.use { p ->
            val longest = max(p.width, p.height).coerceAtLeast(1)
            val scale = (targetLongSide.toFloat() / longest.toFloat()).coerceIn(1.2f, 3.0f)
            val bmpW = (p.width * scale).roundToInt().coerceIn(300, 2400)
            val bmpH = (p.height * scale).roundToInt().coerceIn(300, 2400)

            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

            val outFile = File(ImageCacheManager.getCacheDir(context), "pdfpage_${UUID.randomUUID()}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            bitmap to outFile
        }
    }

    private fun renderPageToCachedJpeg(
        context: Context,
        renderer: PdfRenderer?,
        zeroBasedPageIndex: Int,
        targetLongSide: Int,
        renderMode: Int
    ): Triple<File, Int, Int>? {
        if (renderer == null || zeroBasedPageIndex !in 0 until renderer.pageCount) return null
        return runCatching {
            val page = renderer.openPage(zeroBasedPageIndex)
            page.use { p ->
                val longest = max(p.width, p.height).coerceAtLeast(1)
                val scale = (targetLongSide.toFloat() / longest.toFloat()).coerceIn(1.0f, 2.2f)
                val bmpW = (p.width * scale).roundToInt().coerceIn(240, 1600)
                val bmpH = (p.height * scale).roundToInt().coerceIn(240, 1600)

                val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                try {
                    Canvas(bitmap).drawColor(Color.WHITE)
                    p.render(bitmap, null, null, renderMode)
                    val outFile = File(ImageCacheManager.getCacheDir(context), "pdfprev_${UUID.randomUUID()}.jpg")
                    FileOutputStream(outFile).use { fos ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                    }
                    Triple(outFile, bmpW, bmpH)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
        }.getOrNull()
    }

    private fun pickSamplePages(totalPages: Int): List<Int> {
        if (totalPages <= 5) return (1..totalPages).toList()
        val points = linkedSetOf(
            1,
            2,
            (totalPages / 2).coerceIn(1, totalPages),
            ((totalPages * 3) / 4).coerceIn(1, totalPages),
            totalPages
        )
        return points.toList().sorted()
    }

    private fun isMeaningfulDigitalText(text: String): Boolean {
        val meaningful = text.count { it.isLetterOrDigit() }
        return meaningful >= MIN_MEANINGFUL_CHARS
    }

    private fun cleanDigitalPdfText(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .lines()
            .map { it.trimEnd() }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun isPasswordError(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            val name = cur.javaClass.simpleName
            val msg = cur.message.orEmpty()
            if (name.contains("Password", ignoreCase = true) ||
                msg.contains("password", ignoreCase = true) ||
                msg.contains("decrypt", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }
}
