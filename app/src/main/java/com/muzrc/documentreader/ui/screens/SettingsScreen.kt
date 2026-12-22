package com.muzrc.documentreader.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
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
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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
import com.muzrc.documentreader.update.AppUpdateDownloader
import com.muzrc.documentreader.update.AppUpdateInstaller
import com.muzrc.documentreader.update.UpdateCheckResult
import com.muzrc.documentreader.update.UpdateDownloadState
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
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

    // Keadaan semakan & muat turun kemas kini manual dalam aplikasi (Fasa 6 & 7)
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showTechDetails by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<Pair<String, String>?>(null) }
    val downloadState by AppUpdateDownloader.state.collectAsState()
    val preferredAbi = remember { AppUpdateChecker.currentDevicePreferredAbi() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val pending = pendingDownload
        pendingDownload = null
        if (pending != null) {
            AppUpdateDownloader.startDownload(context, pending.first, pending.second)
        }
    }

    val startInAppDownload: (String, String) -> Unit = { url, fileName ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                AppUpdateDownloader.startDownload(context, url, fileName)
            } else {
                pendingDownload = url to fileName
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            AppUpdateDownloader.startDownload(context, url, fileName)
        }
    }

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

    var isAiConfigExpanded by remember {
        mutableStateOf(byokConfig.isEnabled && !byokConfig.isReadyForRequests)
    }
    var isAdvancedUrlExpanded by remember {
        mutableStateOf(
            byokConfig.baseUrl.contains(',') ||
                byokConfig.baseUrl.contains(' ') ||
                (byokConfig.provider == AiProviderType.GEMINI && !byokConfig.baseUrl.startsWith("https://"))
        )
    }

    val draftConfig = ByokConfig(
        isEnabled = draftEnabled,
        provider = draftProvider,
        apiKey = draftApiKey.trim(),
        baseUrl = draftBaseUrl.trim(),
        modelName = draftModel.trim(),
        enableAiImageExtraction = draftAiImageExtract
    )

    val urlLooksSuspicious = draftBaseUrl.contains(',') ||
        draftBaseUrl.trim().contains(' ') ||
        draftBaseUrl.isBlank() ||
        (draftProvider == AiProviderType.GEMINI && !draftBaseUrl.trim().startsWith("https://"))

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Kad Penampilan & Bacaan
        item {
            SettingsCard(
                title = "Penampilan & Bacaan",
                iconRes = R.drawable.ic_theme,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                SettingsDropdownField(
                    label = "Tema paparan",
                    selectedText = themeMode.label,
                    options = ThemeMode.entries.map { it to it.label },
                    selectedOption = themeMode,
                    onSelect = onThemeModeChange
                )

                Spacer(modifier = Modifier.size(4.dp))

                SettingsDropdownField(
                    label = "Susunan teks lalai",
                    selectedText = defaultLayoutMode.label,
                    options = LayoutOrderMode.entries.map { it to it.label },
                    selectedOption = defaultLayoutMode,
                    onSelect = onDefaultLayoutModeChange
                )
            }
        }

        // 2. Kad AI & BYOK
        item {
            val accent = when (draftConfig.connectionScope) {
                ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.secondary
                ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.tertiary
                ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.primary
            }
            val statusBadgeBg = when (draftConfig.connectionScope) {
                ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.secondaryContainer
                ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.tertiaryContainer
                ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.surfaceVariant
            }
            val statusBadgeFg = when (draftConfig.connectionScope) {
                ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.onSecondaryContainer
                ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.onTertiaryContainer
                ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Card(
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
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "AI & BYOK",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = statusBadgeBg
                                ) {
                                    Text(
                                        text = if (!draftEnabled) "Mati" else draftConfig.connectionScope.chipLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusBadgeFg,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (!draftEnabled) {
                                    "Pilihan kunci sendiri — mati secara lalai."
                                } else {
                                    draftModel.ifBlank { "Model belum ditetapkan" }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = draftEnabled,
                            onCheckedChange = { enabled ->
                                draftEnabled = enabled
                                if (enabled) isAiConfigExpanded = true
                                testResult = null
                                onSetByokEnabled(enabled)
                            }
                        )
                    }

                    if (draftEnabled) {
                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val providerShort = if (draftProvider == AiProviderType.GEMINI) {
                                "Gemini"
                            } else if (draftConfig.isLanEndpoint) {
                                "Ollama LAN"
                            } else {
                                "OpenAI Serasi"
                            }
                            val readyTag = if (draftConfig.isReadyForRequests) "Sedia" else "Perlu Kunci"
                            Text(
                                text = "$providerShort • $readyTag",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = { isAiConfigExpanded = !isAiConfigExpanded },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(if (isAiConfigExpanded) "Tutup Tetapan" else "Ubah Tetapan")
                            }
                        }

                        if (urlLooksSuspicious && !isAiConfigExpanded) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Semak Base URL — nampak tidak sah atau bukan HTTPS.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        if (isAiConfigExpanded) {
                            SettingsDropdownField(
                                label = "Penyedia",
                                selectedText = if (draftProvider == AiProviderType.GEMINI) {
                                    "Google Gemini"
                                } else {
                                    "OpenAI / Ollama LAN"
                                },
                                options = AiProviderType.entries.map { provider ->
                                    provider to if (provider == AiProviderType.GEMINI) {
                                        "Google Gemini"
                                    } else {
                                        "OpenAI / Ollama LAN"
                                    }
                                },
                                selectedOption = draftProvider,
                                enabled = !isTestingConnection,
                                onSelect = { provider ->
                                    if (draftProvider != provider) {
                                        draftProvider = provider
                                        draftBaseUrl = provider.defaultBaseUrl
                                        draftModel = provider.defaultModel
                                        draftApiKey = onLoadProviderApiKey(provider)
                                        showApiKey = false
                                        testResult = null
                                    }
                                }
                            )

                            val modelPresets = remember(draftProvider) {
                                if (draftProvider == AiProviderType.GEMINI) {
                                    listOf(
                                        ModelPreset("3.5 Flash Lite (Lalai)", AiProviderType.GEMINI.defaultBaseUrl, "gemini-3.5-flash-lite"),
                                        ModelPreset("3.1 Flash Lite", AiProviderType.GEMINI.defaultBaseUrl, "gemini-3.1-flash-lite"),
                                        ModelPreset("Gemini 4 Hydrogen", AiProviderType.GEMINI.defaultBaseUrl, "gemini-4-hydrogen"),
                                        ModelPreset("3.8 Flash", AiProviderType.GEMINI.defaultBaseUrl, "gemini-3.8-flash"),
                                        ModelPreset("Gemma 4 31B (Teks)", AiProviderType.GEMINI.defaultBaseUrl, "gemma-4-31b-it")
                                    )
                                } else {
                                    listOf(
                                        ModelPreset("Ollama LAN Vision", "http://192.168.1.100:11434/v1", "llama3.2-vision"),
                                        ModelPreset("Ollama LAN (Teks)", "http://192.168.1.100:11434/v1", "llama3.2"),
                                        ModelPreset("OpenAI Cloud (gpt-4o-mini)", "https://api.openai.com/v1", "gpt-4o-mini")
                                    )
                                }
                            }
                            val matchedPreset = modelPresets.firstOrNull {
                                it.modelName == draftModel.trim() &&
                                    (draftProvider == AiProviderType.GEMINI || it.baseUrl == draftBaseUrl.trim())
                            }
                            SettingsDropdownField(
                                label = "Model AI",
                                selectedText = matchedPreset?.label ?: "Tersuai: ${draftModel.ifBlank { "(kosong)" }}",
                                options = modelPresets.map { it to it.label },
                                selectedOption = matchedPreset,
                                enabled = !isTestingConnection,
                                onSelect = { preset ->
                                    draftBaseUrl = preset.baseUrl
                                    draftModel = preset.modelName
                                    testResult = null
                                }
                            )

                            if (draftConfig.isGemmaModel) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Gemma 4 31B khusus ringkasan teks (chunk 3,600 aksara). Guna 3.5 / 3.1 Flash Lite untuk gambar.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = draftApiKey,
                                onValueChange = {
                                    draftApiKey = it
                                    testResult = null
                                },
                                label = {
                                    Text(
                                        when {
                                            draftConfig.isLanEndpoint -> "Kunci API (Pilihan)"
                                            draftProvider == AiProviderType.GEMINI -> "Kunci API Gemini"
                                            else -> "Kunci API OpenAI"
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
                                    Text("Disulitkan AES-GCM & diasingkan ikut penyedia.")
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(
                                    onClick = { isAdvancedUrlExpanded = !isAdvancedUrlExpanded },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        if (isAdvancedUrlExpanded) {
                                            "Sembunyi URL & Model"
                                        } else {
                                            "Tetapan Lanjutan (URL & Model)"
                                        }
                                    )
                                }

                                if (draftApiKey.isNotEmpty() || (draftProvider == byokConfig.provider && byokConfig.apiKey.isNotEmpty())) {
                                    TextButton(
                                        onClick = {
                                            draftApiKey = ""
                                            showApiKey = false
                                            testResult = null
                                            onClearByokApiKey(draftProvider)
                                        },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Padam Kunci",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            if (isAdvancedUrlExpanded || urlLooksSuspicious) {
                                OutlinedTextField(
                                    value = draftBaseUrl,
                                    onValueChange = {
                                        draftBaseUrl = it
                                        testResult = null
                                    },
                                    label = { Text("Base URL") },
                                    singleLine = true,
                                    isError = urlLooksSuspicious,
                                    modifier = Modifier.fillMaxWidth()
                                )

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
                            }

                            if (draftConfig.isCloudProvider) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Nota Free Tier: Pelan percuma mungkin menggunakan teks prompt untuk latihan model. Guna Tapis Pantas untuk data sensitif.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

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
                                        Text("Uji...")
                                    } else {
                                        Text("Uji Sambungan")
                                    }
                                }

                                Button(
                                    onClick = {
                                        onSaveByokConfig(draftConfig)
                                        if (draftConfig.isReadyForRequests && !urlLooksSuspicious) {
                                            isAiConfigExpanded = false
                                        }
                                    },
                                    enabled = !isTestingConnection,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Simpan")
                                }
                            }

                            val res = testResult
                            if (res != null) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (res.success) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer
                                    },
                                    modifier = Modifier.fillMaxWidth()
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
                        }

                        HorizontalDivider()

                        SettingSwitchRow(
                            label = "Ekstrak Gambar & PDF (AI)",
                            description = "Atas risiko sendiri — maksimum 10 halaman PDF per sesi.",
                            checked = draftAiImageExtract,
                            onCheckedChange = { enabled ->
                                draftAiImageExtract = enabled
                                onSetAiImageExtractionEnabled(enabled)
                            }
                        )
                        if (draftAiImageExtract) {
                            Text(
                                text = "Gambar dibuang EXIF dan dikecilkan (~1440 px) sebelum dihantar inline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }
        }

        // 3. Kad Privasi & Storan
        item {
            SettingsCard(
                title = "Privasi & Storan",
                iconRes = R.drawable.ic_privacy,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                SettingSwitchRow(
                    label = "Jangan Simpan Sejarah",
                    description = "Imbasan baharu tidak direkodkan.",
                    checked = dontSaveHistory,
                    onCheckedChange = onDontSaveHistoryChange
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingSwitchRow(
                    label = "Auto-Padam Gambar Sementara",
                    description = "Buang imej cache selepas OCR (tab Asal dimatikan).",
                    checked = autoDeleteTempImages,
                    onCheckedChange = onAutoDeleteTempImagesChange
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                StorageActionRow(
                    label = "Cache Sementara",
                    value = ImageCacheManager.formatBytes(cacheSizeBytes),
                    buttonText = "Bersih",
                    enabled = cacheSizeBytes > 0L,
                    isDestructive = false,
                    onClick = onClearCacheClick
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                StorageActionRow(
                    label = "Sejarah Dokumen",
                    value = "$savedDocumentCount dokumen • ${ImageCacheManager.formatBytes(databaseSizeBytes)}",
                    buttonText = "Padam",
                    enabled = savedDocumentCount > 0,
                    isDestructive = true,
                    onClick = { showClearHistoryDialog = true }
                )
            }
        }

        // 4. Kad Info & Kemas Kini
        item {
            SettingsCard(
                title = "Info & Kemas Kini",
                iconRes = R.drawable.ic_info,
                accentColor = MaterialTheme.colorScheme.primary
            ) {
                InlineInfoRow(
                    label = "Versi",
                    value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                InlineInfoRow(
                    label = "Pencipta",
                    value = "Musa Bin Sarudin (MuzRC)"
                )

                Spacer(modifier = Modifier.size(6.dp))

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
                    enabled = !isCheckingUpdate && downloadState !is UpdateDownloadState.Downloading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Menyemak...")
                    } else {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_update),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Semak Kemas Kini")
                    }
                }

                // Status muat turun dalam aplikasi (berjalan terus walau skrin off)
                when (val ds = downloadState) {
                    is UpdateDownloadState.Downloading -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (ds.totalBytes > 0L) {
                                            "Memuat turun: ${ds.progressPercent}%"
                                        } else {
                                            "Memuat turun APK..."
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    TextButton(
                                        onClick = { AppUpdateDownloader.cancelDownload(context) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Batal")
                                    }
                                }
                                if (ds.totalBytes > 0L) {
                                    LinearProgressIndicator(
                                        progress = { ds.progressPercent / 100f },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "${ImageCacheManager.formatBytes(ds.bytesDownloaded)} / ${ImageCacheManager.formatBytes(ds.totalBytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Text(
                                        text = ImageCacheManager.formatBytes(ds.bytesDownloaded),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                    is UpdateDownloadState.ReadyToInstall -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Sedia dipasang: ${ds.fileName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Button(
                                    onClick = {
                                        val err = AppUpdateInstaller.installApk(context, File(ds.apkPath))
                                        if (err != null) onInfoClick(err)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Pasang Sekarang")
                                }
                            }
                        }
                    }
                    is UpdateDownloadState.Error -> {
                        Text(
                            text = ds.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    UpdateDownloadState.Idle -> Unit
                }

                when (val last = updateResult) {
                    is UpdateCheckResult.UpToDate -> {
                        Text(
                            text = "Sudah terkini: v${last.currentVersionName}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    is UpdateCheckResult.UpdateAvailable -> {
                        Text(
                            text = "Versi baharu tersedia: v${last.release.latestVersionName}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    is UpdateCheckResult.Error -> {
                        Text(
                            text = last.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    null -> Unit
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { showTechDetails = !showTechDetails },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(if (showTechDetails) "Tutup Butiran Teknikal" else "Butiran Teknikal")
                    }
                    TextButton(
                        onClick = { openHttpsInBrowser(AppUpdateChecker.RELEASES_PAGE_URL) },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text("GitHub Releases")
                    }
                }

                if (showTechDetails) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    TechDetailRow("Enjin OCR", "ML Kit v2 Bundled (Offline, Skrip Latin)")
                    TechDetailRow("PDF Hibrid", "PDFBox-Android + fallback PdfRenderer -> ML Kit")
                    TechDetailRow("Ringkasan BM", "Ekstraktif offline (stopwords/stemming ringan, mod Auto)")
                    TechDetailRow("ABI Peranti", preferredAbi)
                    TechDetailRow("Halaman 16 KB", "jniLibs.useLegacyPackaging = false")
                    TechDetailRow("Internet", "Opt-In (butang AI atau Semak Kemas Kini sahaja)")
                    TechDetailRow("Sandaran", "Auto Backup mati; secure_byok_prefs.xml dikecualikan")
                    TechDetailRow("Kemas Kini", "Muat turun latar belakang (Foreground Service) + auto-install")
                }
            }
        }
    }

    val dialogResult = updateResult
    if (showUpdateDialog && dialogResult != null) {
        when (dialogResult) {
            is UpdateCheckResult.UpdateAvailable -> {
                val release = dialogResult.release
                val directApkUrl = release.recommendedDownloadUrl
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
                            if (directApkUrl != null) {
                                Text(
                                    text = "Muat turun berjalan di latar belakang walaupun skrin ditutup dan pemasang akan dibuka automatik selepas siap.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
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
                                if (directApkUrl != null) {
                                    startInAppDownload(directApkUrl, release.recommendedApkName)
                                } else {
                                    openHttpsInBrowser(release.releasePageUrl)
                                }
                            }
                        ) {
                            Text(if (directApkUrl != null) "Muat Turun & Pasang" else "Buka Release")
                        }
                    },
                    dismissButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (directApkUrl != null) {
                                TextButton(
                                    onClick = {
                                        showUpdateDialog = false
                                        openHttpsInBrowser(release.releasePageUrl)
                                    }
                                ) {
                                    Text("Pelayar")
                                }
                            }
                            TextButton(onClick = { showUpdateDialog = false }) {
                                Text("Nanti")
                            }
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
                Text("Kesemua $savedDocumentCount dokumen yang disimpan dalam storan tempatan dan imej pratonton berkaitan akan dipadam kekal.")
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
private fun StorageActionRow(
    label: String,
    value: String,
    buttonText: String,
    enabled: Boolean,
    isDestructive: Boolean,
    onClick: () -> Unit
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
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            colors = if (isDestructive) {
                ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            } else {
                ButtonDefaults.outlinedButtonColors()
            }
        ) {
            Text(buttonText)
        }
    }
}

@Composable
private fun InlineInfoRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TechDetailRow(
    label: String,
    value: String
) {
    Column(
        modifier = Modifier.padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 4.dp)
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

private data class ModelPreset(
    val label: String,
    val baseUrl: String,
    val modelName: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SettingsDropdownField(
    label: String,
    selectedText: String,
    options: List<Pair<T, String>>,
    selectedOption: T?,
    enabled: Boolean = true,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = selectedText,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = enabled)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (value, optionLabel) ->
                val isSelected = value == selectedOption
                DropdownMenuItem(
                    text = {
                        Text(
                            text = optionLabel,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_check),
                                contentDescription = "Dipilih",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}
