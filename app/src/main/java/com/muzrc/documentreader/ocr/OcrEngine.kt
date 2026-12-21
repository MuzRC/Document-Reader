package com.muzrc.documentreader.ocr

import android.graphics.Bitmap

/**
 * Kontrak antara muka enjin OCR offline.
 * Membolehkan enjin kedua (contoh PaddleOCR/Tesseract untuk Jawi/Arab)
 * disambungkan pada masa hadapan tanpa mengubah aliran UI.
 */
interface OcrEngine {
    val id: String
    val displayName: String

    suspend fun recognize(
        bitmap: Bitmap,
        pageIndex: Int = 0,
        sourceImagePath: String? = null
    ): OcrPageResult

    fun close()
}
