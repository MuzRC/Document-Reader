package com.muzrc.documentreader.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.util.Base64
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.PendingScanPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pra-proses gambar sebelum dihantar secara inline ke model visi AI (Fasa 5b):
 * 1. Mengecilkan sisi terpanjang imej kepada julat optimum (~1440 px, antara 1280–1600 px).
 * 2. Mengekod semula JPEG bersih daripada Bitmap mentah supaya 100% metadata EXIF
 *    (GPS, model telefon, cap masa, perisian) dibuang sebelum dihantar keluar.
 */
object AiVisionImagePreparer {

    const val TARGET_MAX_DIMENSION = 1440
    private const val JPEG_QUALITY = 85

    suspend fun preparePendingPage(
        context: Context,
        page: PendingScanPage,
        maxDimension: Int = TARGET_MAX_DIMENSION
    ): PreparedVisionImage = withContext(Dispatchers.IO) {
        val (ocrBitmap, preparedSourceFile) = ImageCacheManager.prepareBitmapForOcr(context, page)
        try {
            val result = encodeResizedCleanJpeg(context, ocrBitmap, maxDimension)
            // Padam fail sementara perantaraan jika bukan fail asal pengguna dalam pendingPages
            if (preparedSourceFile.absolutePath != page.imagePath &&
                preparedSourceFile.absolutePath != result.previewFilePath
            ) {
                runCatching { preparedSourceFile.delete() }
            }
            result
        } finally {
            if (!ocrBitmap.isRecycled) {
                ocrBitmap.recycle()
            }
        }
    }

    suspend fun preparePdfPage(
        context: Context,
        renderer: PdfRenderer,
        zeroBasedPageIndex: Int,
        maxDimension: Int = TARGET_MAX_DIMENSION
    ): PreparedVisionImage = withContext(Dispatchers.IO) {
        if (zeroBasedPageIndex !in 0 until renderer.pageCount) {
            throw ByokException("Halaman PDF #${zeroBasedPageIndex + 1} berada di luar julat dokumen.")
        }

        val page = renderer.openPage(zeroBasedPageIndex)
        page.use { p ->
            val longest = max(p.width, p.height).coerceAtLeast(1)
            val scale = (maxDimension.toFloat() / longest.toFloat()).coerceIn(1.0f, 2.5f)
            val bmpW = (p.width * scale).roundToInt().coerceIn(320, maxDimension)
            val bmpH = (p.height * scale).roundToInt().coerceIn(320, maxDimension)

            val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            try {
                Canvas(bitmap).drawColor(Color.WHITE)
                p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                encodeResizedCleanJpeg(context, bitmap, maxDimension)
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    private fun encodeResizedCleanJpeg(
        context: Context,
        sourceBitmap: Bitmap,
        maxDimension: Int
    ): PreparedVisionImage {
        val longest = max(sourceBitmap.width, sourceBitmap.height).coerceAtLeast(1)
        val scaledBitmap = if (longest > maxDimension) {
            val ratio = maxDimension.toFloat() / longest.toFloat()
            val newW = (sourceBitmap.width * ratio).roundToInt().coerceAtLeast(1)
            val newH = (sourceBitmap.height * ratio).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(sourceBitmap, newW, newH, true)
        } else {
            sourceBitmap
        }

        try {
            val baos = ByteArrayOutputStream()
            // Bitmap.compress menulis JPEG baharu tanpa sebarang header/metadata EXIF
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos)
            val cleanJpegBytes = baos.toByteArray()

            val previewFile = File(
                ImageCacheManager.getCacheDir(context),
                "aivision_${UUID.randomUUID()}.jpg"
            )
            FileOutputStream(previewFile).use { fos ->
                fos.write(cleanJpegBytes)
            }

            val base64 = Base64.encodeToString(cleanJpegBytes, Base64.NO_WRAP)
            return PreparedVisionImage(
                jpegBase64 = base64,
                width = scaledBitmap.width,
                height = scaledBitmap.height,
                byteSize = cleanJpegBytes.size,
                previewFilePath = previewFile.absolutePath
            )
        } finally {
            if (scaledBitmap !== sourceBitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
        }
    }
}
