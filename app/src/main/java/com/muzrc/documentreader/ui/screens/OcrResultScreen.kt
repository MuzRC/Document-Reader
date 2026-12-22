package com.muzrc.documentreader.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ai.ByokConfig
import com.muzrc.documentreader.ai.ByokConnectionScope
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ocr.MalayExtractiveSummarizer
import com.muzrc.documentreader.ocr.MalayTextReviewHelper
import com.muzrc.documentreader.ocr.OcrSessionResult
import com.muzrc.documentreader.ocr.TextReviewSuggestion
import com.muzrc.documentreader.ui.components.AiSummaryBottomSheet
import com.muzrc.documentreader.ui.components.LowConfidenceBottomSheet
import com.muzrc.documentreader.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class ReaderSubTab(val label: String) {
    TEXT("Teks"),
    SUMMARY("Ringkasan"),
    ORIGINAL("Asal")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrResultScreen(
    session: OcrSessionResult?,
    themeMode: ThemeMode,
    byokConfig: ByokConfig,
    onToggleWarmPaper: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateSession: (OcrSessionResult) -> Unit,
    onCopySuccess: (String) -> Unit,
    onShareText: (String, String) -> Unit,
    onExportTxt: (OcrSessionResult) -> Unit,
    onExportMd: (OcrSessionResult) -> Unit,
    onDeleteSession: (OcrSessionResult) -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current

    if (session == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Tiada dokumen aktif untuk dibaca.",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.size(12.dp))
            OutlinedButton(onClick = onDone) {
                Text("Kembali ke Utama")
            }
        }
        return
    }

    var selectedTab by remember(session.id) { mutableStateOf(ReaderSubTab.TEXT) }
    var isEditMode by remember(session.id) { mutableStateOf(false) }
    var selectedLowConfIndex by remember(session.id) { mutableStateOf<Int?>(null) }
    var showBmSuggestions by remember(session.id) { mutableStateOf(false) }
    var showAiSummarySheet by remember(session.id) { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val currentOutput = remember(session) { session.currentOutput() }
    val bmSuggestions = remember(currentOutput.text) {
        MalayTextReviewHelper.findSuggestions(currentOutput.text)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = selectedTab.ordinal,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ReaderSubTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (selectedTab) {
                ReaderSubTab.TEXT -> {
                    ReaderTextSubTab(
                        session = session,
                        themeMode = themeMode,
                        isEditMode = isEditMode,
                        bmSuggestions = bmSuggestions,
                        showBmSuggestions = showBmSuggestions,
                        onToggleEditMode = { isEditMode = !isEditMode },
                        onToggleWarmPaper = onToggleWarmPaper,
                        onToggleBmSuggestions = { showBmSuggestions = !showBmSuggestions },
                        onLayoutModeChange = { newMode ->
                            if (newMode != session.layoutMode) {
                                onUpdateSession(
                                    session.copy(
                                        layoutMode = newMode,
                                        editedText = null,
                                        activeLowConfidenceSpans = null
                                    )
                                )
                                isEditMode = false
                            }
                        },
                        onTitleChange = { newTitle ->
                            onUpdateSession(session.copy(title = newTitle))
                        },
                        onFreeTextChange = { newText ->
                            onUpdateSession(
                                session.copy(
                                    editedText = newText,
                                    activeLowConfidenceSpans = emptyList()
                                )
                            )
                        },
                        onResetToOcr = {
                            onUpdateSession(
                                session.copy(
                                    editedText = null,
                                    activeLowConfidenceSpans = null
                                )
                            )
                            isEditMode = false
                            onCopySuccess("Teks dikembalikan ke hasil asal.")
                        },
                        onClickLowConfidenceIndex = { idx ->
                            selectedLowConfIndex = idx
                        },
                        onApplySingleSuggestion = { item ->
                            val updated = session.replaceSpan(
                                start = item.start,
                                end = item.end,
                                replacement = item.suggested,
                                removeMatchedSpan = true
                            )
                            onUpdateSession(updated)
                            onCopySuccess("Ditukar: ${item.original} -> ${item.suggested}")
                        },
                        onApplyAllSuggestions = {
                            val updated = MalayTextReviewHelper.applyAllSuggestions(session, bmSuggestions)
                            onUpdateSession(updated)
                            showBmSuggestions = false
                            onCopySuccess("${bmSuggestions.size} cadangan format BM telah diterapkan.")
                        }
                    )
                }

                ReaderSubTab.SUMMARY -> {
                    ReaderSummarySubTab(
                        session = session,
                        byokConfig = byokConfig,
                        onOpenAiSummary = { showAiSummarySheet = true },
                        onOpenSettings = onOpenSettings,
                        onGenerateOfflineSummary = { offlineSummary ->
                            onUpdateSession(session.copy(summaryText = offlineSummary))
                            onCopySuccess("Ringkasan ekstraktif offline (BM) berjaya dijana & disimpan.")
                        },
                        onShowFeedback = onCopySuccess,
                        onCopySummary = { summary ->
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Ringkasan ${session.title}", summary))
                            onCopySuccess("Ringkasan disalin ke papan keratan.")
                        },
                        onClearSummary = {
                            onUpdateSession(session.copy(summaryText = null))
                            onCopySuccess("Ringkasan telah dipadam.")
                        }
                    )
                }

                ReaderSubTab.ORIGINAL -> {
                    ReaderOriginalSubTab(session = session)
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StickyActionItem(
                    label = "Salin",
                    iconRes = R.drawable.ic_copy,
                    enabled = currentOutput.text.isNotBlank(),
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(session.title, currentOutput.text))
                        onCopySuccess("Teks disalin ke papan keratan.")
                    }
                )
                StickyActionItem(
                    label = "Kongsi",
                    iconRes = R.drawable.ic_share,
                    enabled = currentOutput.text.isNotBlank(),
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { onShareText(session.title, currentOutput.text) }
                )
                StickyActionItem(
                    label = "Eksport",
                    iconRes = R.drawable.ic_export,
                    enabled = currentOutput.text.isNotBlank(),
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { showExportSheet = true }
                )
                StickyActionItem(
                    label = "Padam",
                    iconRes = R.drawable.ic_delete,
                    enabled = true,
                    tint = MaterialTheme.colorScheme.error,
                    onClick = { showDeleteDialog = true }
                )
            }
        }
    }

    if (showAiSummarySheet) {
        AiSummaryBottomSheet(
            initialText = currentOutput.text,
            byokConfig = byokConfig,
            onSummaryGenerated = { summary ->
                showAiSummarySheet = false
                onUpdateSession(session.copy(summaryText = summary))
                onCopySuccess("Ringkasan AI berjaya dijana & disimpan.")
            },
            onOpenSettings = onOpenSettings,
            onDismiss = { showAiSummarySheet = false }
        )
    }

    val activeIdx = selectedLowConfIndex
    val spans = currentOutput.lowConfidenceSpans
    if (activeIdx != null && activeIdx in spans.indices) {
        val targetSpan = spans[activeIdx]
        val sourcePage = session.pages.getOrNull(targetSpan.pageIndex)
        LowConfidenceBottomSheet(
            span = targetSpan,
            currentIndex = activeIdx,
            totalCount = spans.size,
            page = sourcePage,
            onApplyReplacement = { replacement ->
                val updated = session.replaceSpan(
                    start = targetSpan.start,
                    end = targetSpan.end,
                    replacement = replacement,
                    removeMatchedSpan = true
                )
                onUpdateSession(updated)
                val remaining = updated.currentOutput().lowConfidenceSpans
                selectedLowConfIndex = when {
                    remaining.isEmpty() -> null
                    activeIdx < remaining.size -> activeIdx
                    else -> remaining.lastIndex
                }
            },
            onNavigateIndex = { nextIdx ->
                if (nextIdx in spans.indices) {
                    selectedLowConfIndex = nextIdx
                }
            },
            onDismiss = { selectedLowConfIndex = null }
        )
    }

    if (showExportSheet) {
        val exportSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showExportSheet = false },
            sheetState = exportSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Eksport Dokumen (Offline)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Pilih format fail untuk disimpan terus ke storan telefon anda:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        showExportSheet = false
                        onExportTxt(session)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Simpan sebagai Teks Biasa (.txt)")
                }
                OutlinedButton(
                    onClick = {
                        showExportSheet = false
                        onExportMd(session)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Simpan sebagai Markdown (.md) + Metadata & Ringkasan")
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Padam dokumen ini?") },
            text = {
                Text(
                    if (session.isSavedInHistory) {
                        "Rekod dalam sejarah tempatan (Room DB) dan gambar pratonton sementara berkaitan akan dipadam kekal."
                    } else {
                        "Teks dan gambar pratonton sementara berkaitan dalam cache akan dipadam daripada sesi semasa."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteSession(session)
                    }
                ) {
                    Text("Padam")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderTextSubTab(
    session: OcrSessionResult,
    themeMode: ThemeMode,
    isEditMode: Boolean,
    bmSuggestions: List<TextReviewSuggestion>,
    showBmSuggestions: Boolean,
    onToggleEditMode: () -> Unit,
    onToggleWarmPaper: () -> Unit,
    onToggleBmSuggestions: () -> Unit,
    onLayoutModeChange: (LayoutOrderMode) -> Unit,
    onTitleChange: (String) -> Unit,
    onFreeTextChange: (String) -> Unit,
    onResetToOcr: () -> Unit,
    onClickLowConfidenceIndex: (Int) -> Unit,
    onApplySingleSuggestion: (TextReviewSuggestion) -> Unit,
    onApplyAllSuggestions: () -> Unit
) {
    val currentOutput = session.currentOutput()
    val amberBg = MaterialTheme.colorScheme.tertiaryContainer
    val amberFg = MaterialTheme.colorScheme.onTertiaryContainer
    val canSwitchLayout = session.pages.any { it.blocks.isNotEmpty() || it.lines.isNotEmpty() }

    val annotatedText = remember(currentOutput, amberBg, amberFg) {
        buildAnnotatedString {
            append(currentOutput.text)
            currentOutput.lowConfidenceSpans.forEachIndexed { idx, span ->
                if (span.start >= 0 && span.end <= currentOutput.text.length && span.start < span.end) {
                    addStyle(
                        style = SpanStyle(
                            background = amberBg,
                            color = amberFg,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline
                        ),
                        start = span.start,
                        end = span.end
                    )
                    addStringAnnotation(
                        tag = "LOW_CONF_IDX",
                        annotation = idx.toString(),
                        start = span.start,
                        end = span.end
                    )
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    val breakdown = session.hybridBreakdownLabel()
                    val confText = session.averageConfidence?.let {
                        String.format(Locale.US, "Keyakinan %.0f%%", it * 100f)
                    }
                    val metaParts = buildList {
                        add(session.sourceLabel)
                        add("${session.displayPageCount} hal.")
                        if (breakdown != null) add(breakdown)
                        if (session.totalDurationMs > 0L) add("${session.totalDurationMs} ms")
                        if (confText != null) add(confText)
                        if (session.isManuallyEdited) add("Disunting")
                        add(if (session.isSavedInHistory) "Disimpan" else "Sementara")
                    }
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                    )
                }
            }
        }

        item {
            var showDisplayMenu by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = isEditMode,
                    onClick = onToggleEditMode,
                    leadingIcon = {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_edit),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(if (isEditMode) "Selesai Sunting" else "Sunting") }
                )

                Box {
                    val hasActiveDisplaySetting = themeMode == ThemeMode.WARM_PAPER
                    FilterChip(
                        selected = hasActiveDisplaySetting || showDisplayMenu,
                        onClick = { showDisplayMenu = true },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_theme),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = showDisplayMenu)
                        },
                        label = { Text("Paparan") }
                    )

                    DropdownMenu(
                        expanded = showDisplayMenu,
                        onDismissRequest = { showDisplayMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Kertas Suam") },
                            trailingIcon = if (themeMode == ThemeMode.WARM_PAPER) {
                                {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_check),
                                        contentDescription = "Aktif",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                showDisplayMenu = false
                                onToggleWarmPaper()
                            }
                        )
                        if (canSwitchLayout) {
                            HorizontalDivider()
                            LayoutOrderMode.entries.forEach { mode ->
                                val isCurrentMode = session.layoutMode == mode
                                DropdownMenuItem(
                                    text = { Text("Susunan: ${mode.label}") },
                                    trailingIcon = if (isCurrentMode) {
                                        {
                                            Icon(
                                                painter = painterResource(id = R.drawable.ic_check),
                                                contentDescription = "Aktif",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        showDisplayMenu = false
                                        onLayoutModeChange(mode)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (currentOutput.lowConfidenceSpans.isNotEmpty() && !isEditMode) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${currentOutput.lowConfidenceSpans.size} perkataan keyakinan rendah (< 70%)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Ketik mana-mana perkataan ambar untuk lihat potongan gambar asal (semak 0/O & 1/l).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
                            )
                        }
                        OutlinedButton(
                            onClick = { onClickLowConfidenceIndex(0) }
                        ) {
                            Text("Semak")
                        }
                    }
                }
            }
        }

        if (bmSuggestions.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_fix),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Semakan BM: ${bmSuggestions.size} cadangan RM / tarikh",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(onClick = onToggleBmSuggestions) {
                                Text(if (showBmSuggestions) "Sembunyi" else "Lihat")
                            }
                        }

                        if (showBmSuggestions) {
                            HorizontalDivider()
                            bmSuggestions.forEach { item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${item.original}  ->  ${item.suggested}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${item.category.label} • ${item.reason}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = { onApplySingleSuggestion(item) }) {
                                        Text("Baiki")
                                    }
                                }
                            }
                            Button(
                                onClick = onApplyAllSuggestions,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Terapkan Semua (${bmSuggestions.size})")
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                if (isEditMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = session.title,
                            onValueChange = onTitleChange,
                            label = { Text("Tajuk Dokumen") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = currentOutput.text,
                            onValueChange = onFreeTextChange,
                            label = { Text("Penyunting Teks Dokumen") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 240.dp),
                            textStyle = MaterialTheme.typography.bodyLarge
                        )
                        if (session.isManuallyEdited && canSwitchLayout) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = onResetToOcr) {
                                    Text("Set Semula ke Teks Asal")
                                }
                            }
                        }
                    }
                } else {
                    if (currentOutput.text.isBlank()) {
                        Text(
                            text = "Tiada teks dapat dikesan pada dokumen ini. Cuba tukar mod ke Paksa OCR Semua atau tingkatkan kualiti imbasan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
                        Text(
                            text = annotatedText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            onTextLayout = { textLayoutResult = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(annotatedText) {
                                    detectTapGestures { pos ->
                                        val layout = textLayoutResult ?: return@detectTapGestures
                                        val offset = layout.getOffsetForPosition(pos)
                                        val match = annotatedText
                                            .getStringAnnotations(
                                                tag = "LOW_CONF_IDX",
                                                start = offset,
                                                end = offset
                                            )
                                            .firstOrNull()
                                        val idx = match?.item?.toIntOrNull()
                                        if (idx != null) {
                                            onClickLowConfidenceIndex(idx)
                                        }
                                    }
                                }
                                .padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSummarySubTab(
    session: OcrSessionResult,
    byokConfig: ByokConfig,
    onOpenAiSummary: () -> Unit,
    onOpenSettings: () -> Unit,
    onGenerateOfflineSummary: (String) -> Unit,
    onShowFeedback: (String) -> Unit,
    onCopySummary: (String) -> Unit,
    onClearSummary: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val activeText = session.activeText()
    val stats = remember(activeText) {
        MalayTextReviewHelper.computeStats(activeText)
    }
    var offlineSentenceCount by remember { mutableStateOf<Int?>(null) } // null = Auto
    var isGeneratingOffline by remember { mutableStateOf(false) }

    val byokCardBg = when (byokConfig.connectionScope) {
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.secondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.tertiaryContainer
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.surfaceVariant
    }
    val byokCardFg = when (byokConfig.connectionScope) {
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.onSecondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.onTertiaryContainer
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Fasa 6: Kad Ringkasan Ekstraktif Offline BM (stopwords + stemming ringan, tanpa internet)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_offline),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Ringkasan Ekstraktif Offline",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "BM Tempatan",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = "Pilih ayat paling penting secara automatik mengikut panjang dokumen (stopwords & stemming ringan BM), tanpa internet atau kunci API.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                    )
                    var lengthMenuExpanded by remember { mutableStateOf(false) }
                    val lengthOptions = listOf<Pair<Int?, String>>(
                        null to "Auto (ikut panjang dokumen)",
                        3 to "3 ayat",
                        5 to "5 ayat",
                        7 to "7 ayat"
                    )
                    val activeLengthLabel = lengthOptions
                        .firstOrNull { it.first == offlineSentenceCount }
                        ?.second
                        ?: "Auto (ikut panjang dokumen)"

                    ExposedDropdownMenuBox(
                        expanded = lengthMenuExpanded,
                        onExpandedChange = {
                            if (!isGeneratingOffline) lengthMenuExpanded = !lengthMenuExpanded
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = activeLengthLabel,
                            onValueChange = {},
                            readOnly = true,
                            enabled = !isGeneratingOffline,
                            singleLine = true,
                            label = { Text("Panjang ringkasan") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = lengthMenuExpanded)
                            },
                            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                            modifier = Modifier
                                .menuAnchor(
                                    MenuAnchorType.PrimaryNotEditable,
                                    enabled = !isGeneratingOffline
                                )
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = lengthMenuExpanded,
                            onDismissRequest = { lengthMenuExpanded = false }
                        ) {
                            lengthOptions.forEach { (value, labelText) ->
                                val isSelected = offlineSentenceCount == value
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = labelText,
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
                                        lengthMenuExpanded = false
                                        offlineSentenceCount = value
                                    },
                                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                                )
                            }
                        }
                    }
                    Button(
                        onClick = {
                            if (isGeneratingOffline) return@Button
                            isGeneratingOffline = true
                            scope.launch {
                                val result = withContext(Dispatchers.Default) {
                                    MalayExtractiveSummarizer.summarize(
                                        rawText = activeText,
                                        maxSentences = offlineSentenceCount
                                    )
                                }
                                isGeneratingOffline = false
                                if (result.isNotBlank()) {
                                    onGenerateOfflineSummary(result)
                                } else {
                                    onShowFeedback("Teks terlalu pendek atau tiada ayat mencukupi untuk diringkaskan.")
                                }
                            }
                        },
                        enabled = activeText.isNotBlank() && !isGeneratingOffline,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isGeneratingOffline) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Menjana Ringkasan Offline...")
                        } else {
                            val selectedCount = offlineSentenceCount
                            Text(
                                if (selectedCount == null) {
                                    "Jana Ringkasan Offline (Auto)"
                                } else {
                                    "Jana Ringkasan Offline ($selectedCount ayat)"
                                }
                            )
                        }
                    }
                }
            }
        }

        // Kad Tindakan Ringkasan AI (BYOK Fasa 5a)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = byokCardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_ai),
                                contentDescription = null,
                                tint = byokCardFg,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Ringkasan Teks AI (BYOK)",
                                style = MaterialTheme.typography.titleMedium,
                                color = byokCardFg
                            )
                        }
                        Text(
                            text = byokConfig.connectionScope.chipLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = byokCardFg
                        )
                    }

                    if (byokConfig.isReadyForRequests) {
                        Text(
                            text = "Sedia menggunakan ${byokConfig.provider.label} (${byokConfig.modelName}). Pratonton teks & Tapis Pantas [DISOROK] tersedia sebelum menghantar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = byokCardFg.copy(alpha = 0.92f)
                        )
                        Button(
                            onClick = onOpenAiSummary,
                            enabled = activeText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (session.summaryText.isNullOrBlank()) {
                                    "Jana Ringkasan AI"
                                } else {
                                    "Jana Semula Ringkasan AI"
                                }
                            )
                        }
                    } else {
                        Text(
                            text = "Ciri BYOK AI dimatikan secara lalai. Aktifkan dan masukkan kunci Google Gemini API atau pelayan Ollama LAN anda di Tetapan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = byokCardFg.copy(alpha = 0.92f)
                        )
                        OutlinedButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Tetapkan AI & BYOK")
                        }
                    }
                }
            }
        }

        if (!session.summaryText.isNullOrBlank()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Hasil Ringkasan",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onCopySummary(session.summaryText) }) {
                                    Text("Salin")
                                }
                                TextButton(onClick = onClearSummary) {
                                    Text("Padam", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        Text(
                            text = session.summaryText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Statistik Pantas (Offline)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatTile("Perkataan", stats.wordCount.toString(), Modifier.weight(1f))
                        StatTile("Baris", stats.lineCount.toString(), Modifier.weight(1f))
                        StatTile("Bacaan", stats.readingTimeLabel, Modifier.weight(1f))
                    }
                }
            }
        }

        if (stats.detectedAmounts.isNotEmpty() || stats.detectedDates.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Butiran Penting Dikesan (Offline)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (stats.detectedAmounts.isNotEmpty()) {
                            Text(
                                text = "Nilai Mata Wang (RM):",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stats.detectedAmounts.joinToString("  •  "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (stats.detectedDates.isNotEmpty()) {
                            Text(
                                text = "Tarikh Dikesan:",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stats.detectedDates.joinToString("  •  "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ReaderOriginalSubTab(
    session: OcrSessionResult
) {
    var selectedPageIdx by remember(session.id) { mutableIntStateOf(0) }
    val page = session.pages.getOrNull(selectedPageIdx)

    var scale by remember(session.id, selectedPageIdx) { mutableFloatStateOf(1f) }
    var offset by remember(session.id, selectedPageIdx) { mutableStateOf(Offset.Zero) }
    var bitmap by remember(session.id, selectedPageIdx, page?.sourceImagePath) {
        mutableStateOf<Bitmap?>(null)
    }
    var isLoading by remember(session.id, selectedPageIdx, page?.sourceImagePath) {
        mutableStateOf(true)
    }

    LaunchedEffect(page?.sourceImagePath) {
        isLoading = true
        val path = page?.sourceImagePath
        bitmap = if (path != null) {
            ImageCacheManager.loadPreviewBitmap(filePath = path, maxDimension = 2000)
        } else {
            null
        }
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                session.pages.forEachIndexed { idx, p ->
                    FilterChip(
                        selected = idx == selectedPageIdx,
                        onClick = { selectedPageIdx = idx },
                        label = { Text("Hal. ${p.displayPageNumber}") }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        scale = (scale - 0.5f).coerceIn(1f, 4f)
                        if (scale <= 1.01f) offset = Offset.Zero
                    },
                    enabled = scale > 1f
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_zoom_out),
                        contentDescription = "Zum keluar"
                    )
                }
                Text(
                    text = "${(scale * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(
                    onClick = { scale = (scale + 0.5f).coerceIn(1f, 4f) },
                    enabled = scale < 4f
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_zoom_in),
                        contentDescription = "Zum masuk"
                    )
                }
            }
        }

        if (page != null) {
            Text(
                text = "Halaman ${page.displayPageNumber} • Kaedah: ${page.extractionMethodLabel}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(selectedPageIdx) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            offset = if (nextScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                Offset(offset.x + pan.x, offset.y + pan.y)
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                when {
                    isLoading -> CircularProgressIndicator()
                    bmp == null -> {
                        Text(
                            text = "Pratonton halaman asal tidak tersedia (mungkin telah dibersihkan daripada cache, auto-padam diaktifkan, atau PDF berkatalaluan).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                    else -> {
                        Image(
                            bitmap = remember(bmp) { bmp.asImageBitmap() },
                            contentDescription = "Imej asal dokumen",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y
                                )
                        )
                    }
                }
            }
        }

        Text(
            text = "Cubit untuk zum atau guna butang zum di atas. Imej sementara disimpan dalam cache tempatan dan dipadam apabila dokumen dipadam atau cache dibersihkan.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StickyActionItem(
    label: String,
    iconRes: Int,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    val activeTint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = label,
                tint = activeTint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = activeTint
            )
        }
    }
}
