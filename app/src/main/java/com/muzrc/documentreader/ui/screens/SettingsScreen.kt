package com.muzrc.documentreader.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.BuildConfig
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    defaultLayoutMode: LayoutOrderMode,
    onDefaultLayoutModeChange: (LayoutOrderMode) -> Unit,
    dontSaveHistory: Boolean,
    onDontSaveHistoryChange: (Boolean) -> Unit,
    autoDeleteTempImages: Boolean,
    onAutoDeleteTempImagesChange: (Boolean) -> Unit,
    savedDocumentCount: Int,
    databaseSizeBytes: Long,
    cacheSizeBytes: Long,
    onClearCacheClick: () -> Unit,
    onClearAllHistoryClick: () -> Unit,
    onInfoClick: (String) -> Unit
) {
    var showClearHistoryDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SettingsCard(
                title = "Penampilan & Tema",
                iconRes = R.drawable.ic_theme,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                Text(
                    text = "Pilih tema paparan (termasuk Mod Kertas Suam untuk bacaan panjang):",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 8.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }
        }

        item {
            SettingsCard(
                title = "OCR & Pembaca PDF",
                iconRes = R.drawable.ic_ocr,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                SettingRowItem(
                    label = "Enjin OCR Aktif",
                    value = "ML Kit v2 Bundled (100% Offline, Skrip Latin)"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Pembaca PDF Hibrid",
                    value = "PDFBox-Android (teks asli) + fallback automatik PdfRenderer -> ML Kit"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Semakan Keyakinan & Format BM",
                    value = "Tanda ambar < 0.70 + potongan gambar asal + cadangan RM/tarikh"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    text = "Susunan Teks Lalai (Bounding Box):",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 6.dp)
                ) {
                    LayoutOrderMode.entries.forEach { mode ->
                        FilterChip(
                            selected = defaultLayoutMode == mode,
                            onClick = { onDefaultLayoutModeChange(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }
        }

        item {
            SettingsCard(
                title = "Privasi & Storan",
                iconRes = R.drawable.ic_privacy,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                SettingSwitchRow(
                    label = "Jangan Simpan Sejarah",
                    description = "Imbasan OCR dan PDF baharu tidak akan direkodkan ke pangkalan data Room tempatan.",
                    checked = dontSaveHistory,
                    onCheckedChange = onDontSaveHistoryChange
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingSwitchRow(
                    label = "Auto-Padam Gambar Sementara Selepas OCR",
                    description = "Padam imej cache serta-merta selepas teks siap diekstrak (tab Asal & crop rujukan dimatikan).",
                    checked = autoDeleteTempImages,
                    onCheckedChange = onAutoDeleteTempImagesChange
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Kebenaran Internet",
                    value = "Tiada (disekat secara automatik di Manifest Fasa 0–4)"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Sandaran Android Auto Backup",
                    value = "Dimatikan (selamat)"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Cache Gambar & PDF Sementara",
                    value = "${ImageCacheManager.formatBytes(cacheSizeBytes)} (anggaran saiz storan sementara)"
                )
                OutlinedButton(
                    onClick = onClearCacheClick,
                    enabled = cacheSizeBytes > 0L,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_delete),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Bersihkan Cache (${ImageCacheManager.formatBytes(cacheSizeBytes)})")
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                SettingRowItem(
                    label = "Sejarah Dokumen Tempatan (Room DB)",
                    value = "$savedDocumentCount dokumen • ${ImageCacheManager.formatBytes(databaseSizeBytes)}"
                )
                OutlinedButton(
                    onClick = { showClearHistoryDialog = true },
                    enabled = savedDocumentCount > 0,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_delete),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Padam Semua Sejarah ($savedDocumentCount)")
                }
            }
        }

        item {
            SettingsCard(
                title = "AI & BYOK (Fasa 5)",
                iconRes = R.drawable.ic_ai,
                accentColor = MaterialTheme.colorScheme.tertiary
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Dimatikan dalam Fasa 0–4. Sokongan kunci sendiri (Gemini API & serasi OpenAI / Ollama LAN) bersama ekstrak teks AI atas risiko sendiri akan ditambah pada Fasa 5.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColorLegendChip(
                        text = "Offline",
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    ColorLegendChip(
                        text = "LAN Ollama",
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    ColorLegendChip(
                        text = "Awan BYOK",
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        item {
            Card(
                onClick = {
                    onInfoClick("Semak kemas kini manual daripada version.json akan diaktifkan pada Fasa 6.")
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_info),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Info & Kemas Kini",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    SettingRowItem(
                        label = "Versi Aplikasi",
                        value = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    SettingRowItem(
                        label = "Pencipta",
                        value = "Musa Bin Sarudin (MuzRC)"
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    SettingRowItem(
                        label = "Semak Kemas Kini",
                        value = "Manual via version.json (Fasa 6)"
                    )
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text("Padam semua sejarah dokumen?") },
            text = {
                Text("Kesemua $savedDocumentCount dokumen yang disimpan dalam pangkalan data Room dan imej pratonton berkaitan akan dipadam kekal.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryDialog = false
                        onClearAllHistoryClick()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Padam Semua")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    @DrawableRes iconRes: Int,
    accentColor: Color,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingRowItem(
    label: String,
    value: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ColorLegendChip(
    text: String,
    container: Color,
    content: Color
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = container
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
