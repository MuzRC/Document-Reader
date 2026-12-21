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

    companion object {
        val bottomTabs = listOf(Home, Documents, Settings)
    }
}
