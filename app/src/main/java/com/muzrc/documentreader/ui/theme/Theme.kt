package com.muzrc.documentreader.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode(val label: String) {
    SYSTEM("Sistem"),
    LIGHT("Terang"),
    DARK("Gelap"),
    WARM_PAPER("Kertas Suam")
}

private val LightColors = lightColorScheme(
    primary = OfflineTealLight,
    onPrimary = Color.White,
    primaryContainer = OfflineTealContainerLight,
    onPrimaryContainer = OnOfflineTealContainerLight,
    secondary = LanBlueLight,
    onSecondary = Color.White,
    secondaryContainer = LanBlueContainerLight,
    onSecondaryContainer = Color(0xFF1E3A8A),
    tertiary = CloudAmberLight,
    onTertiary = Color.White,
    tertiaryContainer = CloudAmberContainerLight,
    onTertiaryContainer = OnCloudAmberContainerLight,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline
)

private val WarmPaperColors = lightColorScheme(
    primary = OfflineTealLight,
    onPrimary = Color.White,
    primaryContainer = WarmPaperTealContainer,
    onPrimaryContainer = OnOfflineTealContainerLight,
    secondary = LanBlueLight,
    onSecondary = Color.White,
    secondaryContainer = LanBlueContainerLight,
    onSecondaryContainer = Color(0xFF1E3A8A),
    tertiary = CloudAmberLight,
    onTertiary = Color.White,
    tertiaryContainer = WarmPaperAmberContainer,
    onTertiaryContainer = OnCloudAmberContainerLight,
    background = WarmPaperBackground,
    onBackground = WarmPaperOnSurface,
    surface = WarmPaperSurface,
    onSurface = WarmPaperOnSurface,
    surfaceVariant = WarmPaperSurfaceVariant,
    onSurfaceVariant = WarmPaperOnSurfaceVariant,
    outline = WarmPaperOutline
)

private val DarkColors = darkColorScheme(
    primary = OfflineTealDark,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = OfflineTealContainerDark,
    onPrimaryContainer = OnOfflineTealContainerDark,
    secondary = LanBlueDark,
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = LanBlueContainerDark,
    onSecondaryContainer = Color(0xFFDBEAFE),
    tertiary = CloudAmberDark,
    onTertiary = Color(0xFF451A03),
    tertiaryContainer = CloudAmberContainerDark,
    onTertiaryContainer = OnCloudAmberContainerDark,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline
)

@Composable
fun DocumentReaderTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT, ThemeMode.WARM_PAPER -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = when (themeMode) {
        ThemeMode.WARM_PAPER -> WarmPaperColors
        ThemeMode.DARK -> DarkColors
        ThemeMode.LIGHT -> LightColors
        ThemeMode.SYSTEM -> if (isDark) DarkColors else LightColors
    }

    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DocumentReaderTypography,
        content = content
    )
}
