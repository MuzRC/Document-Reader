package com.muzrc.documentreader.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ai.AiVisionExtractor
import com.muzrc.documentreader.ai.ByokConnectionScope
import com.muzrc.documentreader.ai.ByokSecureStorage
import com.muzrc.documentreader.data.local.DocumentEntity
import com.muzrc.documentreader.data.local.DocumentRepository
import com.muzrc.documentreader.data.local.PrivacyPreferences
import com.muzrc.documentreader.ocr.DocumentScannerHelper
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.MlKitOcrEngine
import com.muzrc.documentreader.ocr.OcrEngine
import com.muzrc.documentreader.ocr.OcrPageResult
import com.muzrc.documentreader.ocr.OcrSessionResult
import com.muzrc.documentreader.ocr.PendingScanPage
import com.muzrc.documentreader.ocr.findActivity
import com.muzrc.documentreader.pdf.HybridPdfProcessor
import com.muzrc.documentreader.pdf.PdfInspectionInfo
import com.muzrc.documentreader.pdf.PdfPageProgress
import com.muzrc.documentreader.pdf.PdfProcessingMode
import com.muzrc.documentreader.ui.components.AiVisionExtractBottomSheet
import com.muzrc.documentreader.ui.navigation.Screen
import com.muzrc.documentreader.ui.screens.DocumentsScreen
import com.muzrc.documentreader.ui.screens.HomeScreen
import com.muzrc.documentreader.ui.screens.OcrResultScreen
import com.muzrc.documentreader.ui.screens.PdfImportScreen
import com.muzrc.documentreader.ui.screens.PreviewCropScreen
import com.muzrc.documentreader.ui.screens.SettingsScreen
import com.muzrc.documentreader.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface AiVisionTarget {
    data class PendingImages(
        val pages: List<PendingScanPage>,
        val sourceLabel: String
    ) : AiVisionTarget

    data class PdfRange(
        val inspection: PdfInspectionInfo,
        val startPage: Int,
        val endPage: Int
    ) : AiVisionTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentReaderApp(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Screen.Home.route

    val repository = remember(context) { DocumentRepository(context.applicationContext) }
    val privacyPrefs = remember(context) { PrivacyPreferences(context.applicationContext) }
    val byokStorage = remember(context) { ByokSecureStorage(context.applicationContext) }

    val ocrEngine: OcrEngine = remember { MlKitOcrEngine() }
    DisposableEffect(ocrEngine) {
        onDispose { ocrEngine.close() }
    }

    // Aliran data sejarah Room DB (Fasa 4)
    val allDocuments by repository.observeAll().collectAsState(initial = emptyList())
    val recentDocuments by repository.observeRecent(limit = 5).collectAsState(initial = emptyList())
    val savedDocumentCount by repository.observeCount().collectAsState(initial = 0)

    // Keutamaan Privasi, Bacaan & BYOK (Fasa 5a & 5b)
    var defaultLayoutMode by remember { mutableStateOf(privacyPrefs.getDefaultLayoutMode()) }
    var activeLayoutMode by remember { mutableStateOf(defaultLayoutMode) }
    var dontSaveHistory by remember { mutableStateOf(privacyPrefs.isDontSaveHistoryEnabled()) }
    var autoDeleteTempImages by remember { mutableStateOf(privacyPrefs.isAutoDeleteTempImagesEnabled()) }
    var byokConfig by remember { mutableStateOf(byokStorage.loadConfig()) }

    var cacheSizeBytes by remember { mutableLongStateOf(0L) }
    var databaseSizeBytes by remember { mutableLongStateOf(0L) }

    val pendingPages = remember { mutableStateListOf<PendingScanPage>() }
    var pendingSourceLabel by remember { mutableStateOf("Imbasan Dokumen") }
    var isOcrRunning by remember { mutableStateOf(false) }
    var ocrProgressText by remember { mutableStateOf("") }

    // Keadaan Pembaca PDF Hibrid (Fasa 3)
    var pdfInspection by remember { mutableStateOf<PdfInspectionInfo?>(null) }
    var isInspectingPdf by remember { mutableStateOf(false) }
    var pdfPasswordError by remember { mutableStateOf<String?>(null) }
    var isPdfProcessing by remember { mutableStateOf(false) }
    var pdfProgress by remember { mutableStateOf<PdfPageProgress?>(null) }
    var pdfProcessingJob by remember { mutableStateOf<Job?>(null) }

    // Keadaan Ekstrak Teks Guna AI (Fasa 5b)
    var aiVisionTarget by remember { mutableStateOf<AiVisionTarget?>(null) }

    // Cache sesi dalam memori bagi mengekalkan bounding box (<0.70) sepanjang sesi berjalan
    val liveSessionsById = remember { mutableStateMapOf<String, OcrSessionResult>() }
    var ephemeralSession by remember { mutableStateOf<OcrSessionResult?>(null) }
    var activeSession by remember { mutableStateOf<OcrSessionResult?>(null) }

    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var appendToPreview by remember { mutableStateOf(false) }
    var pendingExportContent by remember { mutableStateOf<String?>(null) }
    var previousNonWarmTheme by remember {
        mutableStateOf(if (themeMode == ThemeMode.WARM_PAPER) ThemeMode.SYSTEM else themeMode)
    }

    val showMessage: (String) -> Unit = { msg ->
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    val refreshStorageStats: () -> Unit = {
        scope.launch {
            cacheSizeBytes = ImageCacheManager.getCacheSizeBytes(context)
            databaseSizeBytes = repository.getDatabaseSizeBytes()
        }
    }

    val clearCurrentPdfInspection: () -> Unit = {
        val oldPath = pdfInspection?.cachedPdfPath
        pdfInspection = null
        pdfPasswordError = null
        pdfProgress = null
        if (oldPath != null) {
            scope.launch {
                ImageCacheManager.deleteFiles(listOf(oldPath))
                refreshStorageStats()
            }
        }
    }

    val finalizeAndOpenSession: (OcrSessionResult) -> Unit = { rawSession ->
        scope.launch {
            var finalSession = rawSession

            if (autoDeleteTempImages && finalSession.cachedImagePaths.isNotEmpty()) {
                ImageCacheManager.deleteFiles(finalSession.cachedImagePaths)
                finalSession = finalSession.copy(
                    pages = finalSession.pages.map { it.copy(sourceImagePath = null) }
                )
            }

            if (dontSaveHistory) {
                finalSession = finalSession.copy(isSavedInHistory = false)
                ephemeralSession = finalSession
            } else {
                finalSession = finalSession.copy(isSavedInHistory = true)
                repository.saveSession(finalSession)
                liveSessionsById[finalSession.id] = finalSession
            }

            activeSession = finalSession
            refreshStorageStats()

            navController.navigate(Screen.Result.route) {
                popUpTo(Screen.Home.route) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    val openSavedDocument: (DocumentEntity) -> Unit = { entity ->
        val cachedLive = liveSessionsById[entity.id]
        val session = if (cachedLive != null) {
            cachedLive.copy(
                title = entity.title,
                summaryText = entity.summaryText,
                isSavedInHistory = true
            )
        } else {
            repository.entityToSession(entity)
        }
        activeSession = session
        activeLayoutMode = session.layoutMode
        navController.navigate(Screen.Result.route) {
            launchSingleTop = true
        }
    }

    val navigateToSettingsTab: () -> Unit = {
        navController.navigate(Screen.Settings.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Auto-bersih fail gambar/PDF sementara yang lama (>12 jam) & tidak lagi dirujuk Room DB
    LaunchedEffect(Unit) {
        val protected = repository.getProtectedCachePaths()
        ImageCacheManager.cleanupStaleCache(context, protectedPaths = protected)
        cacheSizeBytes = ImageCacheManager.getCacheSizeBytes(context)
        databaseSizeBytes = repository.getDatabaseSizeBytes()
    }

    val navigateToPreview: () -> Unit = {
        if (currentRoute != Screen.Preview.route) {
            navController.navigate(Screen.Preview.route) {
                launchSingleTop = true
            }
        }
    }

    // Launcher Eksport .txt
    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingExportContent
        pendingExportContent = null
        if (uri == null || content == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Tidak dapat menulis ke fail pilihan.")
                }
            }.onSuccess {
                showMessage("Fail .txt berjaya dieksport.")
            }.onFailure { err ->
                showMessage("Gagal eksport .txt: ${err.localizedMessage ?: "Ralat"}")
            }
        }
    }

    // Launcher Eksport .md
    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val content = pendingExportContent
        pendingExportContent = null
        if (uri == null || content == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Tidak dapat menulis ke fail pilihan.")
                }
            }.onSuccess {
                showMessage("Fail Markdown (.md) berjaya dieksport.")
            }.onFailure { err ->
                showMessage("Gagal eksport .md: ${err.localizedMessage ?: "Ralat"}")
            }
        }
    }

    // Launcher Pilih Fail PDF (Fasa 3)
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        clearCurrentPdfInspection()
        isInspectingPdf = true
        activeLayoutMode = defaultLayoutMode
        if (currentRoute != Screen.PdfImport.route) {
            navController.navigate(Screen.PdfImport.route) {
                launchSingleTop = true
            }
        }
        scope.launch {
            runCatching {
                val (cachedFile, displayName, sizeBytes) = HybridPdfProcessor.importPdfUriToCache(context, uri)
                HybridPdfProcessor.inspectPdf(
                    context = context,
                    cachedPdfFile = cachedFile,
                    displayName = displayName,
                    fileSizeBytes = sizeBytes
                )
            }.onSuccess { info ->
                pdfInspection = info
                pdfPasswordError = null
                isInspectingPdf = false
                refreshStorageStats()
            }.onFailure { err ->
                isInspectingPdf = false
                showMessage(err.localizedMessage ?: "Gagal membuka fail PDF.")
                if (navController.currentDestination?.route == Screen.PdfImport.route) {
                    navController.popBackStack()
                }
            }
        }
    }

    val launchPdfPicker: () -> Unit = {
        pdfPickerLauncher.launch(arrayOf("application/pdf"))
    }

    val unlockProtectedPdf: (String) -> Unit = { password ->
        val current = pdfInspection
        if (current != null && !isInspectingPdf) {
            isInspectingPdf = true
            pdfPasswordError = null
            scope.launch {
                runCatching {
                    HybridPdfProcessor.inspectPdf(
                        context = context,
                        cachedPdfFile = File(current.cachedPdfPath),
                        displayName = current.displayName,
                        fileSizeBytes = current.fileSizeBytes,
                        password = password
                    )
                }.onSuccess { updated ->
                    pdfInspection = updated
                    pdfPasswordError = if (updated.isPasswordProtected) {
                        "Kata laluan tidak sah. Sila cuba lagi."
                    } else {
                        null
                    }
                    isInspectingPdf = false
                }.onFailure { err ->
                    isInspectingPdf = false
                    pdfPasswordError = err.localizedMessage ?: "Gagal membuka kunci PDF."
                }
            }
        }
    }

    val startHybridPdfProcessing: (Int, Int, PdfProcessingMode) -> Unit = { startPage, endPage, mode ->
        val current = pdfInspection
        if (current != null && !isPdfProcessing) {
            isPdfProcessing = true
            pdfProgress = PdfPageProgress(
                currentStep = 0,
                totalSteps = (endPage - startPage + 1).coerceAtLeast(1),
                activePdfPageNumber = startPage,
                statusText = "Menyediakan pembaca PDF hibrid...",
                digitalPagesDone = 0,
                ocrPagesDone = 0
            )
            pdfProcessingJob = scope.launch {
                try {
                    val session = HybridPdfProcessor.processRange(
                        context = context,
                        inspection = current,
                        startPage = startPage,
                        endPage = endPage,
                        mode = mode,
                        layoutMode = activeLayoutMode,
                        ocrEngine = ocrEngine,
                        onProgress = { prog -> pdfProgress = prog }
                    )

                    clearCurrentPdfInspection()
                    isPdfProcessing = false
                    pdfProcessingJob = null
                    finalizeAndOpenSession(session)
                } catch (_: CancellationException) {
                    isPdfProcessing = false
                    pdfProgress = null
                    pdfProcessingJob = null
                    refreshStorageStats()
                    showMessage("Pemprosesan PDF dibatalkan.")
                } catch (t: Throwable) {
                    isPdfProcessing = false
                    pdfProgress = null
                    pdfProcessingJob = null
                    refreshStorageStats()
                    showMessage("Gagal memproses PDF: ${t.localizedMessage ?: "Sila cuba lagi."}")
                }
            }
        }
    }

    val cancelPdfProcessing: () -> Unit = {
        pdfProcessingJob?.cancel()
    }

    // 1. Launcher Kamera Biasa (Fallback)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedFile = pendingCameraFile
        pendingCameraFile = null
        if (!success || capturedFile == null || !capturedFile.exists()) {
            capturedFile?.delete()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            runCatching {
                val normalized = ImageCacheManager.normalizeCachedFile(context, capturedFile)
                if (!appendToPreview) {
                    val oldPaths = pendingPages.map { it.imagePath }
                    pendingPages.clear()
                    ImageCacheManager.deleteFiles(oldPaths)
                    pendingSourceLabel = "Kamera"
                    activeLayoutMode = defaultLayoutMode
                }
                pendingPages.add(PendingScanPage(imagePath = normalized.absolutePath))
                refreshStorageStats()
                navigateToPreview()
            }.onFailure { err ->
                showMessage("Gagal memproses foto kamera: ${err.localizedMessage ?: "Ralat tidak diketahui"}")
            }
        }
    }

    val launchFallbackCamera: (Boolean) -> Unit = { append ->
        runCatching {
            appendToPreview = append
            val (file, uri) = ImageCacheManager.createCameraCaptureFile(context)
            pendingCameraFile = file
            cameraLauncher.launch(uri)
        }.onFailure { err ->
            showMessage("Tidak dapat membuka kamera: ${err.localizedMessage ?: "Tiada aplikasi kamera"}")
        }
    }

    // 2. Launcher ML Kit Document Scanner
    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        if (activityResult.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(activityResult.data)
        val scannedPages = scanResult?.pages.orEmpty()
        if (scannedPages.isEmpty()) {
            showMessage("Tiada halaman diimbas.")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            runCatching {
                val oldPaths = pendingPages.map { it.imagePath }
                pendingPages.clear()
                ImageCacheManager.deleteFiles(oldPaths)

                scannedPages.forEach { page ->
                    val cached = ImageCacheManager.importUriToCache(context, page.imageUri)
                    pendingPages.add(PendingScanPage(imagePath = cached.absolutePath))
                }
                pendingSourceLabel = "Pengimbas Dokumen"
                activeLayoutMode = defaultLayoutMode
                refreshStorageStats()
                navigateToPreview()
            }.onFailure { err ->
                showMessage("Gagal memuatkan hasil imbasan: ${err.localizedMessage ?: "Ralat"}")
            }
        }
    }

    val launchDocumentScanner: () -> Unit = {
        val activity = context.findActivity()
        if (activity == null) {
            launchFallbackCamera(false)
        } else {
            DocumentScannerHelper.requestScanIntent(
                activity = activity,
                onReady = { intentSender ->
                    scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                },
                onFallbackRequired = {
                    showMessage("Pengimbas ML Kit tidak tersedia — bertukar ke kamera biasa.")
                    launchFallbackCamera(false)
                }
            )
        }
    }

    // 3. Launcher Pilih Gambar Galeri
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                if (!appendToPreview) {
                    val oldPaths = pendingPages.map { it.imagePath }
                    pendingPages.clear()
                    ImageCacheManager.deleteFiles(oldPaths)
                    pendingSourceLabel = "Galeri"
                    activeLayoutMode = defaultLayoutMode
                }
                uris.forEach { uri ->
                    val cached = ImageCacheManager.importUriToCache(context, uri)
                    pendingPages.add(PendingScanPage(imagePath = cached.absolutePath))
                }
                refreshStorageStats()
                navigateToPreview()
            }.onFailure { err ->
                showMessage("Gagal mengimport gambar: ${err.localizedMessage ?: "Ralat"}")
            }
        }
    }

    val launchGalleryPicker: (Boolean) -> Unit = { append ->
        appendToPreview = append
        galleryLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val runOcrOnPendingPages: () -> Unit = {
        if (pendingPages.isNotEmpty() && !isOcrRunning) {
            scope.launch {
                isOcrRunning = true
                val snapshot = pendingPages.toList()
                val pageResults = mutableListOf<OcrPageResult>()
                val redundantSourcePaths = mutableSetOf<String>()
                val keptPreparedPaths = mutableSetOf<String>()

                val ocrAttempt = runCatching {
                    snapshot.forEachIndexed { idx, pending ->
                        ocrProgressText = "Memproses halaman ${idx + 1} daripada ${snapshot.size}..."
                        val (bitmap, preparedFile) = ImageCacheManager.prepareBitmapForOcr(context, pending)
                        keptPreparedPaths.add(preparedFile.absolutePath)
                        if (preparedFile.absolutePath != pending.imagePath) {
                            redundantSourcePaths.add(pending.imagePath)
                        }
                        try {
                            val result = ocrEngine.recognize(
                                bitmap = bitmap,
                                pageIndex = idx,
                                sourceImagePath = preparedFile.absolutePath
                            )
                            pageResults.add(result)
                        } finally {
                            if (!bitmap.isRecycled) {
                                bitmap.recycle()
                            }
                        }
                    }

                    val timestamp = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
                    OcrSessionResult(
                        title = "$pendingSourceLabel • $timestamp",
                        sourceLabel = pendingSourceLabel,
                        engineName = ocrEngine.displayName,
                        pages = pageResults,
                        layoutMode = activeLayoutMode
                    )
                }

                if (ocrAttempt.isSuccess) {
                    ImageCacheManager.deleteFiles(redundantSourcePaths)
                } else {
                    ImageCacheManager.deleteFiles(redundantSourcePaths + keptPreparedPaths)
                }

                pendingPages.clear()
                isOcrRunning = false
                ocrProgressText = ""

                ocrAttempt.onSuccess { session ->
                    finalizeAndOpenSession(session)
                }.onFailure { err ->
                    refreshStorageStats()
                    showMessage("OCR gagal: ${err.localizedMessage ?: "Sila cuba lagi."}")
                }
            }
        }
    }

    val isMainTab = currentRoute in Screen.bottomTabs.map { it.route }
    val isBusy = isOcrRunning || isPdfProcessing || isInspectingPdf

    val topBadgeContainer = when (byokConfig.connectionScope) {
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.primaryContainer
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.secondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val topBadgeContent = when (byokConfig.connectionScope) {
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.onPrimaryContainer
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.onSecondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val topBadgeIcon = when (byokConfig.connectionScope) {
        ByokConnectionScope.OFFLINE -> R.drawable.ic_offline
        ByokConnectionScope.LAN_OLLAMA, ByokConnectionScope.CLOUD_BYOK -> R.drawable.ic_ai
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val heading = when (currentRoute) {
                        Screen.Documents.route -> "Dokumen"
                        Screen.Settings.route -> "Tetapan & Privasi"
                        Screen.Preview.route -> "Pratonton & Crop"
                        Screen.PdfImport.route -> "Pembaca PDF Hibrid"
                        Screen.Result.route -> "Pembaca & Penyunting"
                        else -> "Document-Reader"
                    }
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    if (!isMainTab) {
                        IconButton(
                            onClick = {
                                when (currentRoute) {
                                    Screen.Preview.route -> {
                                        val paths = pendingPages.map { it.imagePath }
                                        pendingPages.clear()
                                        scope.launch {
                                            ImageCacheManager.deleteFiles(paths)
                                            refreshStorageStats()
                                        }
                                    }
                                    Screen.PdfImport.route -> {
                                        clearCurrentPdfInspection()
                                    }
                                }
                                navController.popBackStack()
                            },
                            enabled = !isBusy
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_back),
                                contentDescription = "Kembali"
                            )
                        }
                    }
                },
                actions = {
                    // Cip kod warna privasi dinamik: Hijau Offline / Biru LAN Ollama / Ambar Awan BYOK
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = topBadgeContainer,
                        modifier = Modifier.padding(end = 16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = topBadgeIcon),
                                contentDescription = byokConfig.connectionScope.fullLabel,
                                tint = topBadgeContent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = byokConfig.connectionScope.chipLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = topBadgeContent
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        bottomBar = {
            if (isMainTab) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Screen.bottomTabs.forEach { screen ->
                        val selected = currentRoute == screen.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(screen.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    painter = painterResource(id = screen.iconRes),
                                    contentDescription = screen.title,
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = screen.title,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Home.route) {
                HomeScreen(
                    recentDocuments = recentDocuments,
                    ephemeralSession = ephemeralSession,
                    dontSaveHistory = dontSaveHistory,
                    onScanDocumentClick = launchDocumentScanner,
                    onFallbackCameraClick = { launchFallbackCamera(false) },
                    onPickGalleryClick = { launchGalleryPicker(false) },
                    onOpenPdfClick = launchPdfPicker,
                    onOpenDocument = openSavedDocument,
                    onOpenEphemeralSession = { session ->
                        activeSession = session
                        activeLayoutMode = session.layoutMode
                        navController.navigate(Screen.Result.route) {
                            launchSingleTop = true
                        }
                    },
                    onViewAllDocuments = {
                        navController.navigate(Screen.Documents.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
            composable(Screen.Documents.route) {
                DocumentsScreen(
                    documents = allDocuments,
                    dontSaveHistory = dontSaveHistory,
                    onOpenDocument = openSavedDocument,
                    onDeleteDocument = { doc ->
                        liveSessionsById.remove(doc.id)
                        if (activeSession?.id == doc.id) {
                            activeSession = null
                        }
                        scope.launch {
                            repository.deleteDocument(doc.id)
                            refreshStorageStats()
                            showMessage("Dokumen dipadam daripada sejarah tempatan.")
                        }
                    }
                )
            }
            composable(Screen.Settings.route) {
                LaunchedEffect(Unit) { refreshStorageStats() }
                SettingsScreen(
                    themeMode = themeMode,
                    onThemeModeChange = { next ->
                        if (next != ThemeMode.WARM_PAPER) {
                            previousNonWarmTheme = next
                        }
                        onThemeModeChange(next)
                    },
                    defaultLayoutMode = defaultLayoutMode,
                    onDefaultLayoutModeChange = { mode ->
                        defaultLayoutMode = mode
                        activeLayoutMode = mode
                        privacyPrefs.setDefaultLayoutMode(mode)
                    },
                    dontSaveHistory = dontSaveHistory,
                    onDontSaveHistoryChange = { enabled ->
                        dontSaveHistory = enabled
                        privacyPrefs.setDontSaveHistoryEnabled(enabled)
                        showMessage(
                            if (enabled) {
                                "Mod Jangan Simpan Sejarah diaktifkan."
                            } else {
                                "Simpanan sejarah tempatan diaktifkan semula."
                            }
                        )
                    },
                    autoDeleteTempImages = autoDeleteTempImages,
                    onAutoDeleteTempImagesChange = { enabled ->
                        autoDeleteTempImages = enabled
                        privacyPrefs.setAutoDeleteTempImagesEnabled(enabled)
                    },
                    byokConfig = byokConfig,
                    onLoadProviderApiKey = { provider ->
                        byokStorage.loadApiKey(provider)
                    },
                    onSetByokEnabled = { enabled ->
                        byokStorage.saveToggleFlags(isEnabled = enabled)
                        byokConfig = byokStorage.loadConfig()
                    },
                    onSetAiImageExtractionEnabled = { enabled ->
                        byokStorage.saveToggleFlags(enableAiImageExtraction = enabled)
                        byokConfig = byokStorage.loadConfig()
                    },
                    onSaveByokConfig = { updated ->
                        runCatching {
                            byokStorage.saveConfig(updated)
                            byokConfig = byokStorage.loadConfig()
                        }.onSuccess {
                            showMessage("Tetapan BYOK disimpan dengan selamat (Keystore AES-GCM).")
                        }.onFailure { err ->
                            showMessage("Gagal menyulitkan kunci API: ${err.localizedMessage ?: "Ralat Keystore"}")
                        }
                    },
                    onClearByokApiKey = { provider ->
                        byokStorage.clearApiKey(provider)
                        byokConfig = byokStorage.loadConfig()
                        showMessage("Kunci API tersimpan (${provider.label}) telah dipadam.")
                    },
                    savedDocumentCount = savedDocumentCount,
                    databaseSizeBytes = databaseSizeBytes,
                    cacheSizeBytes = cacheSizeBytes,
                    onClearCacheClick = {
                        scope.launch {
                            val freed = ImageCacheManager.clearAllCache(context)
                            refreshStorageStats()
                            showMessage("Cache dibersihkan (${ImageCacheManager.formatBytes(freed)} dikosongkan).")
                        }
                    },
                    onClearAllHistoryClick = {
                        scope.launch {
                            val count = repository.deleteAllHistory()
                            liveSessionsById.clear()
                            if (activeSession?.isSavedInHistory == true) {
                                activeSession = null
                            }
                            refreshStorageStats()
                            showMessage("Semua sejarah ($count dokumen) telah dipadam.")
                        }
                    },
                    onInfoClick = showMessage
                )
            }
            composable(Screen.Preview.route) {
                PreviewCropScreen(
                    pages = pendingPages,
                    layoutMode = activeLayoutMode,
                    isProcessing = isOcrRunning,
                    processingProgressText = ocrProgressText,
                    canUseAiExtraction = byokConfig.isAiExtractionReady,
                    onLayoutModeChange = { activeLayoutMode = it },
                    onUpdatePage = { index, updated ->
                        if (index in pendingPages.indices) {
                            pendingPages[index] = updated
                        }
                    },
                    onRemovePage = { index ->
                        if (index in pendingPages.indices) {
                            val removed = pendingPages.removeAt(index)
                            scope.launch {
                                ImageCacheManager.deleteFiles(listOf(removed.imagePath))
                                refreshStorageStats()
                            }
                        }
                    },
                    onAddFromGallery = { launchGalleryPicker(true) },
                    onAddFromCamera = { launchFallbackCamera(true) },
                    onRunOcr = runOcrOnPendingPages,
                    onRunAiExtraction = {
                        if (pendingPages.isNotEmpty()) {
                            aiVisionTarget = AiVisionTarget.PendingImages(
                                pages = pendingPages.toList(),
                                sourceLabel = pendingSourceLabel
                            )
                        }
                    },
                    onCancel = {
                        val paths = pendingPages.map { it.imagePath }
                        pendingPages.clear()
                        scope.launch {
                            ImageCacheManager.deleteFiles(paths)
                            refreshStorageStats()
                        }
                        navController.popBackStack()
                    }
                )
            }
            composable(Screen.PdfImport.route) {
                PdfImportScreen(
                    inspection = pdfInspection,
                    isInspecting = isInspectingPdf,
                    passwordError = pdfPasswordError,
                    isProcessing = isPdfProcessing,
                    progress = pdfProgress,
                    layoutMode = activeLayoutMode,
                    canUseAiExtraction = byokConfig.isAiExtractionReady,
                    onLayoutModeChange = { activeLayoutMode = it },
                    onUnlockPassword = unlockProtectedPdf,
                    onPickAnotherPdf = launchPdfPicker,
                    onStartProcessing = startHybridPdfProcessing,
                    onStartAiExtraction = { startPage, endPage ->
                        val info = pdfInspection
                        if (info != null) {
                            aiVisionTarget = AiVisionTarget.PdfRange(
                                inspection = info,
                                startPage = startPage,
                                endPage = endPage
                            )
                        }
                    },
                    onCancelProcessing = cancelPdfProcessing,
                    onClose = {
                        clearCurrentPdfInspection()
                        navController.popBackStack()
                    }
                )
            }
            composable(Screen.Result.route) {
                OcrResultScreen(
                    session = activeSession,
                    themeMode = themeMode,
                    byokConfig = byokConfig,
                    onToggleWarmPaper = {
                        if (themeMode == ThemeMode.WARM_PAPER) {
                            onThemeModeChange(previousNonWarmTheme)
                        } else {
                            previousNonWarmTheme = themeMode
                            onThemeModeChange(ThemeMode.WARM_PAPER)
                        }
                    },
                    onOpenSettings = navigateToSettingsTab,
                    onUpdateSession = { updated ->
                        activeSession = updated
                        activeLayoutMode = updated.layoutMode
                        if (updated.isSavedInHistory) {
                            liveSessionsById[updated.id] = updated
                            scope.launch {
                                repository.saveSession(updated)
                                refreshStorageStats()
                            }
                        } else {
                            ephemeralSession = updated
                        }
                    },
                    onCopySuccess = showMessage,
                    onShareText = { title, text ->
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, title)
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(intent, "Kongsi teks dokumen"))
                        }.onFailure {
                            showMessage("Tiada aplikasi ditemui untuk berkongsi teks.")
                        }
                    },
                    onExportTxt = { session ->
                        pendingExportContent = session.activeText()
                        exportTxtLauncher.launch(session.suggestedFileName("txt"))
                    },
                    onExportMd = { session ->
                        pendingExportContent = session.exportAsMarkdown()
                        exportMdLauncher.launch(session.suggestedFileName("md"))
                    },
                    onDeleteSession = { session ->
                        liveSessionsById.remove(session.id)
                        if (ephemeralSession?.id == session.id) {
                            ephemeralSession = null
                        }
                        if (activeSession?.id == session.id) {
                            activeSession = null
                        }
                        scope.launch {
                            if (session.isSavedInHistory) {
                                repository.deleteDocument(session.id, session.cachedImagePaths)
                            } else {
                                ImageCacheManager.deleteFiles(session.cachedImagePaths)
                            }
                            refreshStorageStats()
                        }
                        showMessage("Dokumen dan imej sementara telah dipadam.")
                        navController.popBackStack(Screen.Home.route, inclusive = false)
                    },
                    onDone = { navController.popBackStack(Screen.Home.route, inclusive = false) }
                )
            }
        }
    }

    // Fasa 5b: Bottom Sheet Pengesahan & Ekstrak Teks Guna AI (Atas Risiko Sendiri)
    val currentVisionTarget = aiVisionTarget
    if (currentVisionTarget != null) {
        val targetLabel = when (currentVisionTarget) {
            is AiVisionTarget.PendingImages -> "${currentVisionTarget.pages.size} halaman gambar"
            is AiVisionTarget.PdfRange -> {
                val count = currentVisionTarget.endPage - currentVisionTarget.startPage + 1
                "PDF Hal. ${currentVisionTarget.startPage}–${currentVisionTarget.endPage} ($count halaman)"
            }
        }

        AiVisionExtractBottomSheet(
            targetSummaryLabel = targetLabel,
            byokConfig = byokConfig,
            onExecuteExtraction = { mode, summaryStyle, onProgress ->
                when (currentVisionTarget) {
                    is AiVisionTarget.PendingImages -> AiVisionExtractor.extractFromPendingPages(
                        context = context,
                        pages = currentVisionTarget.pages,
                        sourceLabel = currentVisionTarget.sourceLabel,
                        config = byokConfig,
                        mode = mode,
                        summaryStyle = summaryStyle,
                        layoutMode = activeLayoutMode,
                        onProgress = onProgress
                    )
                    is AiVisionTarget.PdfRange -> AiVisionExtractor.extractFromPdfRange(
                        context = context,
                        inspection = currentVisionTarget.inspection,
                        startPage = currentVisionTarget.startPage,
                        endPage = currentVisionTarget.endPage,
                        config = byokConfig,
                        mode = mode,
                        summaryStyle = summaryStyle,
                        layoutMode = activeLayoutMode,
                        onProgress = onProgress
                    )
                }
            },
            onExtractionCompleted = { session ->
                val completedTarget = currentVisionTarget
                aiVisionTarget = null
                when (completedTarget) {
                    is AiVisionTarget.PendingImages -> {
                        val retained = session.cachedImagePaths.toSet()
                        val stalePendingPaths = completedTarget.pages
                            .map { it.imagePath }
                            .filter { it !in retained }
                        pendingPages.clear()
                        scope.launch {
                            ImageCacheManager.deleteFiles(stalePendingPaths)
                        }
                    }
                    is AiVisionTarget.PdfRange -> {
                        clearCurrentPdfInspection()
                    }
                }
                finalizeAndOpenSession(session)
            },
            onDismiss = { aiVisionTarget = null }
        )
    }
}
