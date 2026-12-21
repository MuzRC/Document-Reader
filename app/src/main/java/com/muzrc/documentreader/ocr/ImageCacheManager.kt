package com.muzrc.documentreader.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Mengurus gambar sementara OCR di dalam cache aplikasi secara selamat,
 * membetulkan orientasi EXIF, memotong/memutar imej, dan auto-bersih cache lama.
 */
object ImageCacheManager {

    private const val CACHE_DIR_NAME = "ocr_cache"
    private const val MAX_OCR_DIMENSION = 2400
    private const val STALE_MAX_AGE_MS = 12L * 60L * 60L * 1000L // 12 jam

    fun getCacheDir(context: Context): File {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun createCameraCaptureFile(context: Context): Pair<File, Uri> {
        val file = File(getCacheDir(context), "cam_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return file to uri
    }

    /**
     * Salin imej daripada URI galeri atau Document Scanner ke cache tempatan
     * dengan orientasi EXIF dibetulkan dan resolusi selamat untuk OCR.
     */
    suspend fun importUriToCache(
        context: Context,
        uri: Uri,
        maxDimension: Int = MAX_OCR_DIMENSION
    ): File = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rotation = readExifRotation(context, uri)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalArgumentException("Gagal membaca fail gambar yang dipilih.")
        }

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val rawBitmap = resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        } ?: throw IllegalStateException("Tidak dapat menyahkod gambar.")

        val uprightBitmap = applyMatrixTransform(rawBitmap, rotation, maxDimension)
        if (uprightBitmap !== rawBitmap) {
            rawBitmap.recycle()
        }

        val outFile = File(getCacheDir(context), "page_${UUID.randomUUID()}.jpg")
        FileOutputStream(outFile).use { fos ->
            uprightBitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        uprightBitmap.recycle()
        outFile
    }

    /**
     * Normalkan fail gambar kamera sedia ada (betulkan orientasi EXIF & saiz).
     */
    suspend fun normalizeCachedFile(
        context: Context,
        file: File,
        maxDimension: Int = MAX_OCR_DIMENSION
    ): File = withContext(Dispatchers.IO) {
        val rotation = readExifRotationFromFile(file)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalArgumentException("Gambar kamera tidak sah atau kosong.")
        }

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: throw IllegalStateException("Gagal memuatkan gambar kamera.")

        val normalized = applyMatrixTransform(raw, rotation, maxDimension)
        if (normalized !== raw) {
            raw.recycle()
        }

        val outFile = File(getCacheDir(context), "norm_${UUID.randomUUID()}.jpg")
        FileOutputStream(outFile).use { fos ->
            normalized.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        normalized.recycle()

        if (file.exists() && file.absolutePath != outFile.absolutePath) {
            file.delete()
        }
        outFile
    }

    suspend fun loadPreviewBitmap(
        filePath: String,
        rotationDegrees: Int = 0,
        maxDimension: Int = 1400
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists()) return@withContext null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@withContext null
        val transformed = applyMatrixTransform(decoded, rotationDegrees, maxDimension)
        if (transformed !== decoded) {
            decoded.recycle()
        }
        transformed
    }

    /**
     * Sediakan bitmap akhir untuk OCR dengan putaran dan crop asas diterapkan,
     * serta simpan salinan sementara untuk rujukan semakan.
     */
    suspend fun prepareBitmapForOcr(
        context: Context,
        page: PendingScanPage
    ): Pair<Bitmap, File> = withContext(Dispatchers.IO) {
        val sourceFile = File(page.imagePath)
        if (!sourceFile.exists()) {
            throw IllegalStateException("Fail gambar sementara tidak dijumpai.")
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_OCR_DIMENSION)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, opts)
            ?: throw IllegalStateException("Gagal menyahkod imej untuk OCR.")

        val rotated = applyMatrixTransform(decoded, page.rotationDegrees, MAX_OCR_DIMENSION)
        if (rotated !== decoded) {
            decoded.recycle()
        }

        val finalBitmap = if (page.cropRegion.isFullImage) {
            rotated
        } else {
            val crop = page.cropRegion
            val x = (crop.left * rotated.width).roundToInt().coerceIn(0, rotated.width - 1)
            val y = (crop.top * rotated.height).roundToInt().coerceIn(0, rotated.height - 1)
            val w = ((crop.right - crop.left) * rotated.width).roundToInt()
                .coerceIn(1, rotated.width - x)
            val h = ((crop.bottom - crop.top) * rotated.height).roundToInt()
                .coerceIn(1, rotated.height - y)
            val cropped = Bitmap.createBitmap(rotated, x, y, w, h)
            if (cropped !== rotated) {
                rotated.recycle()
            }
            cropped
        }

        val preparedFile = if (page.rotationDegrees == 0 && page.cropRegion.isFullImage) {
            sourceFile
        } else {
            val out = File(getCacheDir(context), "ocr_${UUID.randomUUID()}.jpg")
            FileOutputStream(out).use { fos ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            out
        }

        finalBitmap to preparedFile
    }

    suspend fun cleanupStaleCache(
        context: Context,
        protectedPaths: Set<String> = emptySet(),
        maxAgeMillis: Long = STALE_MAX_AGE_MS
    ): Int = withContext(Dispatchers.IO) {
        val dir = getCacheDir(context)
        val now = System.currentTimeMillis()
        var deleted = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile &&
                file.absolutePath !in protectedPaths &&
                (now - file.lastModified()) > maxAgeMillis
            ) {
                if (file.delete()) deleted++
            }
        }
        deleted
    }

    suspend fun deleteFiles(paths: Collection<String>) = withContext(Dispatchers.IO) {
        paths.forEach { path ->
            runCatching {
                val file = File(path)
                if (file.exists()) file.delete()
            }
        }
    }

    suspend fun clearAllCache(context: Context): Long = withContext(Dispatchers.IO) {
        val dir = getCacheDir(context)
        var freed = 0L
        dir.listFiles()?.forEach { file ->
            if (file.isFile) {
                val len = file.length()
                if (file.delete()) freed += len
            }
        }
        freed
    }

    suspend fun getCacheSizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        val dir = getCacheDir(context)
        dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    private fun readExifRotation(context: Context, uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                exifOrientationToDegrees(
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                )
            } ?: 0
        }.getOrDefault(0)
    }

    private fun readExifRotationFromFile(file: File): Int {
        return runCatching {
            exifOrientationToDegrees(
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            )
        }.getOrDefault(0)
    }

    private fun exifOrientationToDegrees(orientation: Int): Int = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val largest = max(width, height)
        while ((largest / sample) > maxDim * 2) {
            sample *= 2
        }
        return sample
    }

    private fun applyMatrixTransform(
        bitmap: Bitmap,
        rotationDegrees: Int,
        maxDimension: Int
    ): Bitmap {
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val largest = max(bitmap.width, bitmap.height)
        val scale = if (largest > maxDimension) {
            maxDimension.toFloat() / largest.toFloat()
        } else {
            1f
        }

        if (normalizedRotation == 0 && scale >= 0.999f) {
            return bitmap
        }

        val matrix = Matrix().apply {
            if (scale < 0.999f) {
                postScale(scale, scale)
            }
            if (normalizedRotation != 0) {
                postRotate(normalizedRotation.toFloat())
            }
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
