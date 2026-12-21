package com.muzrc.documentreader.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ai.AiExtractionMode
import com.muzrc.documentreader.ai.ByokConfig
import com.muzrc.documentreader.ai.ByokConnectionScope
import com.muzrc.documentreader.ai.SummaryStyle
import com.muzrc.documentreader.ocr.OcrSessionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiVisionExtractBottomSheet(
    targetSummaryLabel: String,
    byokConfig: ByokConfig,
    onExecuteExtraction: suspend (
        mode: AiExtractionMode,
        summaryStyle: SummaryStyle,
        onProgress: (String) -> Unit
    ) -> OcrSessionResult,
    onExtractionCompleted: (OcrSessionResult) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var selectedMode by remember { mutableStateOf(AiExtractionMode.EXTRACT_ONLY) }
    var selectedSummaryStyle by remember { mutableStateOf(SummaryStyle.RINGKAS_5_POIN) }

    var isRunning by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    val scopeBg = when (byokConfig.connectionScope) {
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.secondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.tertiaryContainer
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.surfaceVariant
    }
    val scopeFg = when (byokConfig.connectionScope) {
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.onSecondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.onTertiaryContainer
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!isRunning) onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Ekstrak Teks Guna AI",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = scopeBg
                ) {
                    Text(
                        text = byokConfig.connectionScope.chipLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = scopeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Amaran Ambar Jelas — Atas Risiko Sendiri
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Amaran Privasi (Atas Risiko Sendiri)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = buildString {
                            append("Gambar dokumen ($targetSummaryLabel) akan dihantar secara inline ke ")
                            append("${byokConfig.provider.label} (${byokConfig.modelName}). ")
                            append("Metadata EXIF dibuang secara automatik dan saiz dikecilkan (~1440 px) sebelum dihantar. ")
                            if (byokConfig.isCloudProvider) {
                                append("Elakkan menghantar dokumen sulit/IC jika menggunakan pelan API percuma (Free Tier).")
                            } else {
                                append("Pastikan model Ollama LAN yang dipilih menyokong visi gambar (contoh llama3.2-vision atau llava).")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.94f)
                    )
                }
            }

            // Pilihan Ekstrak Sahaja vs Ekstrak & Ringkas
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Pilihan Operasi AI:",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiExtractionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedMode == mode,
                            onClick = { if (!isRunning) selectedMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Text(
                    text = selectedMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Jika pilih Ekstrak & Ringkas, paparkan cip gaya ringkasan
            if (selectedMode == AiExtractionMode.EXTRACT_AND_SUMMARIZE) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Gaya Ringkasan:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SummaryStyle.entries.forEach { style ->
                            FilterChip(
                                selected = selectedSummaryStyle == style,
                                onClick = { if (!isRunning) selectedSummaryStyle = style },
                                label = { Text(style.label) }
                            )
                        }
                    }
                }
            }

            if (isRunning) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = progressText.ifBlank { "Menyediakan gambar (buang EXIF & kecilkan)..." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            if (errorMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isRunning) {
                    Button(
                        onClick = { activeJob?.cancel() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Batal Ekstrak AI")
                    }
                } else {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(0.38f)
                    ) {
                        Text("Batal")
                    }
                    Button(
                        onClick = {
                            errorMessage = null
                            isRunning = true
                            progressText = "Memulakan pra-proses gambar..."
                            activeJob = scope.launch {
                                try {
                                    val result = onExecuteExtraction(
                                        selectedMode,
                                        selectedSummaryStyle
                                    ) { msg -> progressText = msg }
                                    isRunning = false
                                    activeJob = null
                                    onExtractionCompleted(result)
                                } catch (_: CancellationException) {
                                    isRunning = false
                                    activeJob = null
                                    errorMessage = "Ekstrak teks AI dibatalkan."
                                } catch (t: Throwable) {
                                    isRunning = false
                                    activeJob = null
                                    errorMessage = t.message ?: "Ekstrak teks guna AI gagal."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        ),
                        modifier = Modifier.weight(0.62f)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Hantar & Ekstrak AI")
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
