package com.muzrc.documentreader.ui.navigation

import androidx.annotation.DrawableRes
import com.muzrc.documentreader.R

sealed class Screen(
    val route: String,
    val title: String,
    @DrawableRes val iconRes: Int
) {
    data object Home : Screen(
        route = "home",
        title = "Utama",
        iconRes = R.drawable.ic_ocr
    )

    data object Documents : Screen(
        route = "documents",
        title = "Dokumen",
        iconRes = R.drawable.ic_folder
    )

    data object Settings : Screen(
        route = "settings",
        title = "Tetapan",
        iconRes = R.drawable.ic_privacy
    )

    data object Preview : Screen(
        route = "preview",
        title = "Pratonton Imbasan",
        iconRes = R.drawable.ic_crop
    )

    data object PdfImport : Screen(
        route = "pdf_import",
        title = "Pembaca PDF Hibrid",
        iconRes = R.drawable.ic_pdf
    )

    data object Result : Screen(
        route = "result",
        title = "Hasil OCR",
        iconRes = R.drawable.ic_document
    )

    companion object {
        // Getter supaya tidak tercetus NPE sebelum data object siap diinisialisasi
        val bottomTabs: List<Screen>
            get() = listOf(Home, Documents, Settings)
    }
}
