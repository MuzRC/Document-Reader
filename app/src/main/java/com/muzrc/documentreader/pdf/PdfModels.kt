package com.muzrc.documentreader.pdf

enum class PdfDocumentType(
    val label: String,
    val description: String
) {
    DIGITAL(
        label = "PDF Teks Asli",
        description = "Teks boleh diekstrak terus dengan pantas menggunakan PDFBox-Android."
    ),
    SCANNED(
        label = "PDF Imbasan (Gambar)",
        description = "Halaman akan dirender melalui PdfRenderer dan dibaca oleh OCR ML Kit offline."
    ),
    HYBRID(
        label = "PDF Hibrid (Campuran)",
        description = "Halaman digital diekstrak terus, manakala halaman imbasan automatik jatuh ke OCR offline."
    ),
    EMPTY(
        label = "PDF Kosong",
        description = "Tiada halaman ditemui dalam fail PDF ini."
    )
}

enum class PdfProcessingMode(
    val label: String,
    val description: String
) {
    AUTO_HYBRID(
        label = "Hibrid Automatik",
        description = "Ekstrak teks asli jika tersedia, auto-fallback ke OCR untuk halaman imbasan"
    ),
    FORCE_OCR(
        label = "Paksa OCR Semua",
        description = "Render semua halaman ke gambar dan baca dengan ML Kit (berguna jika fon PDF rosak)"
    )
}

data class PdfInspectionInfo(
    val cachedPdfPath: String,
    val displayName: String,
    val fileSizeBytes: Long,
    val totalPages: Int,
    val detectedType: PdfDocumentType,
    val sampleDigitalPages: Int,
    val sampleScannedPages: Int,
    val isPasswordProtected: Boolean = false,
    val unlockedPassword: String = ""
)

data class PdfPageProgress(
    val currentStep: Int,
    val totalSteps: Int,
    val activePdfPageNumber: Int,
    val statusText: String,
    val digitalPagesDone: Int,
    val ocrPagesDone: Int
) {
    val fraction: Float
        get() = if (totalSteps <= 0) 0f else (currentStep.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
}
