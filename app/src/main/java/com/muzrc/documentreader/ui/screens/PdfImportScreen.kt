package com.muzrc.documentreader.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ai.AiVisionExtractor
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.pdf.PdfDocumentType
import com.muzrc.documentreader.pdf.PdfInspectionInfo
import com.muzrc.documentreader.pdf.PdfPageProgress
import com.muzrc.documentreader.pdf.PdfProcessingMode
import kotlin.math.min

@Composable
fun PdfImportScreen(
    inspection: PdfInspectionInfo?,
    isInspecting: Boolean,
    passwordError: String?,
    isProcessing: Boolean,
    progress: PdfPageProgress?,
    layoutMode: LayoutOrderMode,
    canUseAiExtraction: Boolean,
    onLayoutModeChange: (LayoutOrderMode) -> Unit,
    onUnlockPassword: (String) -> Unit,
    onPickAnotherPdf: () -> Unit,
    onStartProcessing: (startPage: Int, endPage: Int, mode: PdfProcessingMode) -> Unit,
    onStartAiExtraction: (startPage: Int, endPage: Int) -> Unit,
    onCancelProcessing: () -> Unit,
    onClose: () -> Unit
) {
    BackHandler(enabled = isProcessing) {
        onCancelProcessing()
    }

    if (isInspecting) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator()
                Text(
                    text = "Mengesan jenis PDF (digital / imbasan) secara offline...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    if (inspection == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Tiada fail PDF dipilih.",
                    style = MaterialTheme.typography.titleMedium
                )
                Button(onClick = onPickAnotherPdf) {
                    Text("Pilih Fail PDF")
                }
                OutlinedButton(onClick = onClose) {
                    Text("Kembali ke Utama")
                }
            }
        }
        return
    }

    if (inspection.isPasswordProtected) {
        var passwordInput by remember(inspection.cachedPdfPath) { mutableStateOf("") }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = inspection.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Fail PDF ini dilindungi kata laluan. Masukkan kata laluan untuk membuka teks secara tempatan (tidak dihantar ke internet).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("Kata laluan PDF") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            isError = passwordError != null,
                            supportingText = passwordError?.let { err -> { Text(err) } },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onClose,
                                modifier = Modifier.weight(0.4f)
                            ) {
                                Text("Batal")
                            }
                            Button(
                                onClick = { onUnlockPassword(passwordInput) },
                                enabled = passwordInput.isNotEmpty(),
                                modifier = Modifier.weight(0.6f)
                            ) {
                                Text("Buka Kunci PDF")
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val totalPages = inspection.totalPages.coerceAtLeast(1)
    var startPageText by remember(inspection.cachedPdfPath, totalPages) { mutableStateOf("1") }
    var endPageText by remember(inspection.cachedPdfPath, totalPages) {
        mutableStateOf(min(totalPages, 10).toString())
    }
    var processingMode by remember(inspection.cachedPdfPath) {
        mutableStateOf(PdfProcessingMode.AUTO_HYBRID)
    }

    val parsedStart = startPageText.toIntOrNull()
    val parsedEnd = endPageText.toIntOrNull()
    val validationError = when {
        inspection.totalPages <= 0 -> "PDF ini tidak mempunyai halaman yang sah."
        parsedStart == null || parsedEnd == null -> "Masukkan nombor halaman yang sah."
        parsedStart < 1 || parsedEnd > totalPages -> "Julat halaman mestilah antara 1 hingga $totalPages."
        parsedStart > parsedEnd -> "Halaman mula tidak boleh melebihi halaman akhir."
        else -> null
    }
    val selectedPageCount = if (validationError == null && parsedStart != null && parsedEnd != null) {
        parsedEnd - parsedStart + 1
    } else {
        0
    }
    val aiRangeValid = validationError == null &&
        selectedPageCount in 1..AiVisionExtractor.MAX_PDF_PAGES_PER_AI_BATCH

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Kad Maklumat Fail PDF & Pengesan Jenis PDF
            item {
                val badgeBg = when (inspection.detectedType) {
                    PdfDocumentType.DIGITAL -> MaterialTheme.colorScheme.primaryContainer
                    PdfDocumentType.HYBRID -> MaterialTheme.colorScheme.secondaryContainer
                    PdfDocumentType.SCANNED -> MaterialTheme.colorScheme.tertiaryContainer
                    PdfDocumentType.EMPTY -> MaterialTheme.colorScheme.surfaceVariant
                }
                val badgeFg = when (inspection.detectedType) {
                    PdfDocumentType.DIGITAL -> MaterialTheme.colorScheme.onPrimaryContainer
                    PdfDocumentType.HYBRID -> MaterialTheme.colorScheme.onSecondaryContainer
                    PdfDocumentType.SCANNED -> MaterialTheme.colorScheme.onTertiaryContainer
                    PdfDocumentType.EMPTY -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = badgeBg,
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_pdf),
                                        contentDescription = null,
                                        tint = badgeFg,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = inspection.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${inspection.totalPages} halaman • ${ImageCacheManager.formatBytes(inspection.fileSizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = badgeBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "Pengesan Automatik: ${inspection.detectedType.label}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = badgeFg
                                )
                                Text(
                                    text = inspection.detectedType.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = badgeFg.copy(alpha = 0.9f)
                                )
                            }
                        }
                    }
                }
            }

            // Kad Pilihan Julat Halaman
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Pilihan Julat Halaman",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = parsedStart == 1 && parsedEnd == totalPages,
                                onClick = {
                                    if (!isProcessing) {
                                        startPageText = "1"
                                        endPageText = totalPages.toString()
                                    }
                                },
                                label = { Text("Semua (1–$totalPages)") }
                            )
                            if (totalPages > 1) {
                                FilterChip(
                                    selected = parsedStart == 1 && parsedEnd == 1,
                                    onClick = {
                                        if (!isProcessing) {
                                            startPageText = "1"
                                            endPageText = "1"
                                        }
                                    },
                                    label = { Text("Hal. 1 sahaja") }
                                )
                            }
                            if (totalPages > 5) {
                                FilterChip(
                                    selected = parsedStart == 1 && parsedEnd == 5,
                                    onClick = {
                                        if (!isProcessing) {
                                            startPageText = "1"
                                            endPageText = "5"
                                        }
                                    },
                                    label = { Text("Hal. 1–5") }
                                )
                            }
                            if (totalPages > 10) {
                                FilterChip(
                                    selected = parsedStart == 1 && parsedEnd == 10,
                                    onClick = {
                                        if (!isProcessing) {
                                            startPageText = "1"
                                            endPageText = "10"
                                        }
                                    },
                                    label = { Text("Hal. 1–10") }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = startPageText,
                                onValueChange = { raw ->
                                    if (!isProcessing) {
                                        startPageText = raw.filter { it.isDigit() }.take(5)
                                    }
                                },
                                label = { Text("Dari halaman") },
                                singleLine = true,
                                enabled = !isProcessing,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = endPageText,
                                onValueChange = { raw ->
                                    if (!isProcessing) {
                                        endPageText = raw.filter { it.isDigit() }.take(5)
                                    }
                                },
                                label = { Text("Hingga halaman") },
                                singleLine = true,
                                enabled = !isProcessing,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (validationError != null) {
                            Text(
                                text = validationError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (selectedPageCount > 15 && inspection.detectedType != PdfDocumentType.DIGITAL) {
                            Text(
                                text = "Nota: PDF imbasan diproses halaman demi halaman secara offline. Anda boleh tekan Batal pada bila-bila masa.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }

            // Kad Mod Ekstraksi & Susunan Teks (Offline)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Kaedah Bacaan PDF (Offline)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PdfProcessingMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = processingMode == mode,
                                    onClick = { if (!isProcessing) processingMode = mode },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        Text(
                            text = processingMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = "Susunan Teks (untuk halaman OCR):",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LayoutOrderMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = layoutMode == mode,
                                    onClick = { if (!isProcessing) onLayoutModeChange(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }
                }
            }

            // Fasa 5b: Kad Opt-In Ekstrak PDF Guna AI (Wajib Julat Halaman <= 10, Atas Risiko Sendiri)
            if (canUseAiExtraction && !isProcessing) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Ekstrak PDF Guna AI (Atas Risiko Sendiri)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Halaman dalam julat dipilih akan dirender ke gambar (~1440 px, bebas EXIF) dan dihantar secara inline ke model visi AI anda. Wajib memilih julat khusus (maksimum ${AiVisionExtractor.MAX_PDF_PAGES_PER_AI_BATCH} halaman setiap sesi).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.92f)
                            )
                            if (validationError == null && selectedPageCount > AiVisionExtractor.MAX_PDF_PAGES_PER_AI_BATCH) {
                                Text(
                                    text = "Julat semasa ($selectedPageCount halaman) melebihi had ${AiVisionExtractor.MAX_PDF_PAGES_PER_AI_BATCH} halaman untuk ekstrak AI. Sila kecilkan julat halaman di atas.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    if (parsedStart != null && parsedEnd != null && aiRangeValid) {
                                        onStartAiExtraction(parsedStart, parsedEnd)
                                    }
                                },
                                enabled = aiRangeValid,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_ai),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    if (aiRangeValid && parsedStart != null && parsedEnd != null) {
                                        "Ekstrak Guna AI (Hal. $parsedStart–$parsedEnd)"
                                    } else {
                                        "Pilih Julat 1–${AiVisionExtractor.MAX_PDF_PAGES_PER_AI_BATCH} Hal. Untuk AI"
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Kad Kemajuan Pemprosesan Offline + Butang Batal
            if (isProcessing && progress != null) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Memproses PDF (Offline)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "${(progress.fraction * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress.fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = progress.statusText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Teks asli: ${progress.digitalPagesDone} hal. • OCR imbasan: ${progress.ocrPagesDone} hal.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // Bar tindakan bawah
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isProcessing) {
                    Button(
                        onClick = onCancelProcessing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Batal Pemprosesan")
                    }
                } else {
                    OutlinedButton(
                        onClick = onPickAnotherPdf,
                        modifier = Modifier.weight(0.4f)
                    ) {
                        Text("Tukar PDF")
                    }
                    Button(
                        onClick = {
                            if (parsedStart != null && parsedEnd != null && validationError == null) {
                                onStartProcessing(parsedStart, parsedEnd, processingMode)
                            }
                        },
                        enabled = validationError == null && selectedPageCount > 0,
                        modifier = Modifier.weight(0.6f)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_pdf),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Baca Offline ($selectedPageCount Hal.)")
                    }
                }
            }
        }
    }
}
