package com.muzrc.documentreader.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.BuildConfig
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ai.AiProviderType
import com.muzrc.documentreader.ai.ByokAiClient
import com.muzrc.documentreader.ai.ByokConfig
import com.muzrc.documentreader.ai.ByokConnectionScope
import com.muzrc.documentreader.ai.ByokTestResult
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ui.theme.ThemeMode
import com.muzrc.documentreader.update.AppUpdateChecker
import com.muzrc.documentreader.update.UpdateCheckResult
import kotlinx.coroutines.launch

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
    byokConfig: ByokConfig,
    onLoadProviderApiKey: (AiProviderType) -> String,
    onSetByokEnabled: (Boolean) -> Unit,
    onSetAiImageExtractionEnabled: (Boolean) -> Unit,
    onSaveByokConfig: (ByokConfig) -> Unit,
    onClearByokApiKey: (AiProviderType) -> Unit,
    savedDocumentCount: Int,
    databaseSizeBytes: Long,
    cacheSizeBytes: Long,
    onClearCacheClick: () -> Unit,
    onClearAllHistoryClick: () -> Unit,
    onInfoClick: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showClearHistoryDialog by remember { mutableStateOf(false) }

    // Keadaan semakan kemas kini manual (Fasa 6)
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    val preferredAbi = remember { AppUpdateChecker.currentDevicePreferredAbi() }

    val openHttpsInBrowser: (String) -> Unit = { url ->
        val safeUrl = AppUpdateChecker.sanitizeHttpsUrl(url) ?: AppUpdateChecker.RELEASES_PAGE_URL
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
        }.onFailure {
            onInfoClick("Tiada pelayar web ditemui untuk membuka pautan muat turun.")
        }
    }

    var draftEnabled by remember(byokConfig.isEnabled) { mutableStateOf(byokConfig.isEnabled) }
    var draftProvider by remember(byokConfig.provider) { mutableStateOf(byokConfig.provider) }
    var draftApiKey by remember(byokConfig.provider, byokConfig.apiKey) { mutableStateOf(byokConfig.apiKey) }
    var draftBaseUrl by remember(byokConfig.provider, byokConfig.baseUrl) { mutableStateOf(byokConfig.baseUrl) }
    var draftModel by remember(byokConfig.provider, byokConfig.modelName) { mutableStateOf(byokConfig.modelName) }
    var draftAiImageExtract by remember(byokConfig.enableAiImageExtraction) {
        mutableStateOf(byokConfig.enableAiImageExtraction)
    }
    var showApiKey by remember { mutableStateOf(false) }
    var isTestingConnection by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ByokTestResult?>(null) }

    val draftConfig = ByokConfig(
        isEnabled = draftEnabled,
        provider = draftProvider,
        apiKey = draftApiKey.trim(),
        baseUrl = draftBaseUrl.trim(),
        modelName = draftModel.trim(),
        enableAiImageExtraction = draftAiImageExtract
    )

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
                    value = "ML Kit v2 Bundled (Offline, Skrip Latin)"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Pembaca PDF Hibrid",
                    value = "PDFBox-Android (teks asli) + fallback automatik PdfRenderer -> ML Kit"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Ringkasan Ekstraktif & Semakan BM",
                    value = "Offline (stopwords/stemming ringan BM, tanda ambar < 0.70 & cadangan RM/tarikh)"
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
            val accent = when (draftConfig.connectionScope) {
                ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.secondary
                ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.tertiary
                ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.primary
            }

            SettingsCard(
                title = "AI & BYOK (Opt-In)",
                iconRes = R.drawable.ic_ai,
                accentColor = accent
            ) {
                SettingSwitchRow(
                    label = "Aktifkan Ringkasan AI (BYOK)",
                    description = "Mati secara lalai. Tiada data keluar selagi anda tidak menekan butang Hantar & Ringkas.",
                    checked = draftEnabled,
                    onCheckedChange = { enabled ->
                        draftEnabled = enabled
                        testResult = null
                        onSetByokEnabled(enabled)
                    }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    ColorLegendChip(
                        text = if (draftConfig.connectionScope == ByokConnectionScope.OFFLINE) "Aktif: Offline" else "Offline",
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    ColorLegendChip(
                        text = if (draftConfig.connectionScope == ByokConnectionScope.LAN_OLLAMA) "Aktif: LAN Ollama" else "LAN Ollama",
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    ColorLegendChip(
                        text = if (draftConfig.connectionScope == ByokConnectionScope.CLOUD_BYOK) "Aktif: Awan BYOK" else "Awan BYOK",
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }

                if (draftEnabled) {
                    Spacer(modifier = Modifier.size(10.dp))

                    Text(
                        text = "Penyedia AI (Kunci Sendiri):",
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
                        AiProviderType.entries.forEach { provider ->
                            FilterChip(
                                selected = draftProvider == provider,
                                onClick = {
                                    if (draftProvider != provider) {
                                        draftProvider = provider
                                        draftBaseUrl = provider.defaultBaseUrl
                                        draftModel = provider.defaultModel
                                        // Asingkan kunci API mengikut penyedia supaya kunci Gemini tidak terbocor ke LAN/OpenAI
                                        draftApiKey = onLoadProviderApiKey(provider)
                                        showApiKey = false
                                        testResult = null
                                    }
                                },
                                label = { Text(provider.label) }
                            )
                        }
                    }

                    Text(
                        text = draftProvider.helperHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        if (draftProvider == AiProviderType.GEMINI) {
                            SuggestionChip(
                                onClick = {
                                    draftBaseUrl = AiProviderType.GEMINI.defaultBaseUrl
                                    draftModel = "gemini-3.5-flash-lite"
                                    testResult = null
                                },
                                label = { Text("3.5 Flash Lite (Lalai)") }
                            )
                            SuggestionChip(
                                onClick = {
                                    draftBaseUrl = AiProviderType.GEMINI.defaultBaseUrl
                                    draftModel = "gemini-3.1-flash-lite"
                                    testResult = null
                                },
                                label = { Text("3.1 Flash Lite") }
                            )
                            SuggestionChip(
                                onClick = {
                                    draftBaseUrl = AiProviderType.GEMINI.defaultBaseUrl
                                    draftModel = "gemini-4-hydrogen"
                                    testResult = null
                                },
                                label = { Text("Gemini 4 Hydrogen") }
                            )
                            SuggestionChip(
                                onClick = {
                                    draftBaseUrl = AiProviderType.GEMINI.defaultBaseUrl
                                    draftModel = "gemini-3.8-flash"
                                    testResult = null
                                },
                                label = { Text("3.8 Flash") }
                            )
                            SuggestionChip(
                                onClick = {
                                    draftBaseUrl = AiProviderType.GEMINI.defaultBaseUrl
                                    draftModel = "gemma-4-31b-it"
                                    testResult = null
                                },
                                label = { Text("Gemma 4 31B (Teks)") }
                            )
                        } else {
                            SuggestionChip(
                                onClick = {
                                    draftBaseUrl = "http://192.168.1.100:11434/v1"
                                    draftModel = "llama3.2-vision"
                                    testResult = null
                                },
                                label = { Text("Ollama LAN Vision") }
                            )
                            SuggestionChip(
                                onClick = {
                                    draftBaseUrl = "https://api.openai.com/v1"
                                    draftModel = "gpt-4o-mini"
                                    testResult = null
                                },
                                label = { Text("OpenAI Cloud") }
                            )
                        }
                    }

                    if (draftConfig.isGemmaModel) {
                        Spacer(modifier = Modifier.size(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Nota Gemma 4 31B: Kuota harian sangat besar untuk ringkasan teks (chunk automatik 3,600 aksara bagi mematuhi had 16K TPM). Untuk ekstrak gambar/PDF, disyorkan guna Gemini 3.5 atau 3.1 Flash Lite.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.size(6.dp))

                    OutlinedTextField(
                        value = draftBaseUrl,
                        onValueChange = {
                            draftBaseUrl = it
                            testResult = null
                        },
                        label = { Text("Base URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.size(8.dp))

                    OutlinedTextField(
                        value = draftModel,
                        onValueChange = {
                            draftModel = it
                            testResult = null
                        },
                        label = { Text("Nama Model") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.size(8.dp))

                    OutlinedTextField(
                        value = draftApiKey,
                        onValueChange = {
                            draftApiKey = it
                            testResult = null
                        },
                        label = {
                            Text(
                                if (draftConfig.isLanEndpoint) {
                                    "Kunci API (Pilihan untuk Ollama LAN)"
                                } else {
                                    "Kunci API ${draftProvider.label} (AES-GCM)"
                                }
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        visualTransformation = if (showApiKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    painter = painterResource(
                                        id = if (showApiKey) R.drawable.ic_visibility_off else R.drawable.ic_visibility
                                    ),
                                    contentDescription = if (showApiKey) "Sembunyi kunci" else "Tunjuk kunci",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        supportingText = {
                            Text("Diasingkan mengikut penyedia, disulitkan melalui Android Keystore (AES-GCM) & dikecualikan daripada Auto Backup.")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (draftConfig.isCloudProvider) {
                        Spacer(modifier = Modifier.size(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Nota Free vs Paid Tier: Pada pelan API percuma (Free Tier), penyedia awan mungkin menyimpan atau menggunakan teks prompt untuk latihan model. Sila guna Tapis Pantas atau Ollama LAN untuk dokumen sensitif.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.size(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                isTestingConnection = true
                                testResult = null
                                scope.launch {
                                    val res = ByokAiClient.testConnection(draftConfig)
                                    testResult = res
                                    isTestingConnection = false
                                }
                            },
                            enabled = !isTestingConnection,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isTestingConnection) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Menguji...")
                            } else {
                                Text("Uji Sambungan")
                            }
                        }

                        Button(
                            onClick = { onSaveByokConfig(draftConfig) },
                            enabled = !isTestingConnection,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Simpan Tetapan")
                        }
                    }

                    if (draftApiKey.isNotEmpty() || (draftProvider == byokConfig.provider && byokConfig.apiKey.isNotEmpty())) {
                        TextButton(
                            onClick = {
                                draftApiKey = ""
                                showApiKey = false
                                testResult = null
                                onClearByokApiKey(draftProvider)
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(
                                text = "Padam Kunci API (${draftProvider.label})",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    val res = testResult
                    if (res != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (res.success) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        ) {
                            Text(
                                text = res.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (res.success) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    SettingSwitchRow(
                        label = "Ekstrak Teks Gambar & PDF Guna AI",
                        description = "Atas risiko sendiri (mati secara lalai). Munculkan butang ekstrak AI pada skrin Pratonton Gambar dan Pembaca PDF.",
                        checked = draftAiImageExtract,
                        onCheckedChange = { enabled ->
                            draftAiImageExtract = enabled
                            onSetAiImageExtractionEnabled(enabled)
                        }
                    )

                    if (draftAiImageExtract) {
                        Spacer(modifier = Modifier.size(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Amaran Risiko Sendiri: Apabila anda memilih Ekstrak Guna AI, gambar dokumen akan dibuang metadata EXIF, dikecilkan (~1440 px), dan dihantar secara inline ke model pilihan anda. PDF dihadkan maksimum 10 halaman setiap sesi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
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
                    value = "Opt-In (Hanya digunakan apabila pengguna menekan butang AI atau Semak Kemas Kini)"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Sandaran Android Auto Backup",
                    value = "Dimatikan & secure_byok_prefs.xml dikecualikan secara eksplisit"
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

        // Fasa 6: Kad Info, Keserasian 16 KB & Semak Kemas Kini Manual (version.json)
        item {
            SettingsCard(
                title = "Info & Kemas Kini",
                iconRes = R.drawable.ic_info,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                SettingRowItem(
                    label = "Versi Aplikasi",
                    value = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "ABI Peranti",
                    value = preferredAbi
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Keserasian Halaman Memori 16 KB",
                    value = "jniLibs.useLegacyPackaging = false (sahkan APK guna scripts/check_16kb_alignment.py)"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingRowItem(
                    label = "Pencipta",
                    value = "Musa Bin Sarudin (MuzRC)"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                Text(
                    text = "Semakan dilakukan secara manual sahaja melalui version.json di GitHub (tiada semakan automatik).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.size(8.dp))

                Button(
                    onClick = {
                        isCheckingUpdate = true
                        updateResult = null
                        scope.launch {
                            val result = AppUpdateChecker.checkForUpdate()
                            updateResult = result
                            isCheckingUpdate = false
                            showUpdateDialog = true
                        }
                    },
                    enabled = !isCheckingUpdate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Menyemak version.json...")
                    } else {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_update),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Semak Kemas Kini (Manual)")
                    }
                }

                when (val last = updateResult) {
                    is UpdateCheckResult.UpToDate -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Text(
                                text = "Terkini: v${last.currentVersionName} (disemak melalui ${last.sourceLabel}).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    is UpdateCheckResult.UpdateAvailable -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Text(
                                text = "Versi baharu tersedia: v${last.release.latestVersionName} (ketik Semak atau buka GitHub Releases).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    is UpdateCheckResult.Error -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Text(
                                text = last.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    null -> Unit
                }

                TextButton(
                    onClick = { openHttpsInBrowser(AppUpdateChecker.RELEASES_PAGE_URL) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Buka Halaman GitHub Releases")
                }
            }
        }
    }

    val dialogResult = updateResult
    if (showUpdateDialog && dialogResult != null) {
        when (dialogResult) {
            is UpdateCheckResult.UpdateAvailable -> {
                val release = dialogResult.release
                val targetUrl = release.recommendedDownloadUrl ?: release.releasePageUrl
                AlertDialog(
                    onDismissRequest = { showUpdateDialog = false },
                    title = { Text("Kemas Kini Tersedia (v${release.latestVersionName})") },
                    text = {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 280.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Versi semasa: v${dialogResult.currentVersionName} (Build ${dialogResult.currentVersionCode})\nSumber: ${release.sourceLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Fail disyorkan: ${release.recommendedApkName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (release.releaseNotes.isNotBlank()) {
                                HorizontalDivider()
                                Text(
                                    text = release.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showUpdateDialog = false
                                openHttpsInBrowser(targetUrl)
                            }
                        ) {
                            Text(if (release.recommendedDownloadUrl != null) "Muat Turun APK" else "Buka Release")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showUpdateDialog = false }) {
                            Text("Nanti")
                        }
                    }
                )
            }
            is UpdateCheckResult.UpToDate -> {
                AlertDialog(
                    onDismissRequest = { showUpdateDialog = false },
                    title = { Text("Aplikasi Sudah Terkini") },
                    text = {
                        Text("Anda sedang menggunakan versi terbaru v${dialogResult.currentVersionName} (Build ${dialogResult.currentVersionCode}) mengikut ${dialogResult.sourceLabel}.")
                    },
                    confirmButton = {
                        Button(onClick = { showUpdateDialog = false }) {
                            Text("OK")
                        }
                    }
                )
            }
            is UpdateCheckResult.Error -> {
                AlertDialog(
                    onDismissRequest = { showUpdateDialog = false },
                    title = { Text("Semakan Gagal") },
                    text = { Text(dialogResult.message) },
                    confirmButton = {
                        Button(onClick = { showUpdateDialog = false }) {
                            Text("Tutup")
                        }
                    }
                )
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
    content: @Composable ColumnScope.() -> Unit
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
