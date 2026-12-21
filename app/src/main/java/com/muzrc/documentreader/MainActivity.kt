package com.muzrc.documentreader

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.muzrc.documentreader.ui.DocumentReaderApp
import com.muzrc.documentreader.ui.theme.DocumentReaderTheme
import com.muzrc.documentreader.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialTheme = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
            ?.let { saved -> runCatching { ThemeMode.valueOf(saved) }.getOrNull() }
            ?: ThemeMode.SYSTEM

        setContent {
            var themeMode by remember { mutableStateOf(initialTheme) }
            DocumentReaderTheme(themeMode = themeMode) {
                DocumentReaderApp(
                    themeMode = themeMode,
                    onThemeModeChange = { next ->
                        themeMode = next
                        prefs.edit().putString(KEY_THEME_MODE, next.name).apply()
                    }
                )
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "document_reader_ui_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
