package com.muzrc.documentreader.data.local

import android.content.Context
import com.muzrc.documentreader.ocr.LayoutOrderMode

/**
 * Menyimpan tetapan privasi dan keutamaan bacaan secara tempatan sahaja.
 */
class PrivacyPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun isDontSaveHistoryEnabled(): Boolean =
        prefs.getBoolean(KEY_DONT_SAVE_HISTORY, false)

    fun setDontSaveHistoryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DONT_SAVE_HISTORY, enabled).apply()
    }

    fun isAutoDeleteTempImagesEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_DELETE_TEMP_IMAGES, false)

    fun setAutoDeleteTempImagesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DELETE_TEMP_IMAGES, enabled).apply()
    }

    fun getDefaultLayoutMode(): LayoutOrderMode {
        val raw = prefs.getString(KEY_DEFAULT_LAYOUT_MODE, LayoutOrderMode.COLUMN_ARTICLE.name)
        return raw?.let { runCatching { LayoutOrderMode.valueOf(it) }.getOrNull() }
            ?: LayoutOrderMode.COLUMN_ARTICLE
    }

    fun setDefaultLayoutMode(mode: LayoutOrderMode) {
        prefs.edit().putString(KEY_DEFAULT_LAYOUT_MODE, mode.name).apply()
    }

    companion object {
        private const val PREFS_NAME = "document_reader_ui_prefs"
        private const val KEY_DONT_SAVE_HISTORY = "dont_save_history"
        private const val KEY_AUTO_DELETE_TEMP_IMAGES = "auto_delete_temp_images"
        private const val KEY_DEFAULT_LAYOUT_MODE = "default_layout_mode"
    }
}
