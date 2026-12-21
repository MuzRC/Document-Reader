package com.muzrc.documentreader.ocr

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.IntentSender
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning

/**
 * Pembantu ML Kit Document Scanner API dengan fallback selamat
 * sekiranya modul pengimbas Play Services tidak tersedia di peranti.
 */
object DocumentScannerHelper {

    fun requestScanIntent(
        activity: Activity,
        pageLimit: Int = 10,
        onReady: (IntentSender) -> Unit,
        onFallbackRequired: (String) -> Unit
    ) {
        try {
            val options = GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(pageLimit)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()

            val scanner = GmsDocumentScanning.getClient(options)
            scanner.getStartScanIntent(activity)
                .addOnSuccessListener { intentSender ->
                    onReady(intentSender)
                }
                .addOnFailureListener { err ->
                    onFallbackRequired(
                        err.localizedMessage ?: "Pengimbas dokumen ML Kit tidak tersedia."
                    )
                }
        } catch (t: Throwable) {
            onFallbackRequired(t.localizedMessage ?: "Pengimbas dokumen ML Kit tidak disokong.")
        }
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
