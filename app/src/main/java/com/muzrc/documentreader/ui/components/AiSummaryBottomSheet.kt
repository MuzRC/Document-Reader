package com.muzrc.documentreader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.muzrc.documentreader.ai.ByokAiClient
import com.muzrc.documentreader.ai.ByokConfig
import com.muzrc.documentreader.ai.ByokConnectionScope
import com.muzrc.documentreader.ai.SensitiveDataRedactor
import com.muzrc.documentreader.ai.SummaryStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSummaryBottomSheet(
    initialText: String,
    byokConfig: ByokConfig,
    onSummaryGenerated: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var draftText by remember(initialText) { mutableStateOf(initialText) }
    var selectedStyle by remember { mutableStateOf(SummaryStyle.RINGKAS_5_POIN) }
    var redactionStatus by remember { mutableStateOf<String?>(null) }
    var isRedacted by remember { mutableStateOf(false) }

    var isGenerating by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    val chunkLimit = byokConfig.recommendedChunkChars()
    val chunkCount = remember(draftText, chunkLimit) {
        ByokAiClient.splitIntoChunks(draftText, maxChunkChars = chunkLimit).size
    }

    val badgeBg = when (byokConfig.connectionScope) {
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.secondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.tertiaryContainer
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when (byokConfig.connectionScope) {
        ByokConnectionScope.LAN_OLLAMA -> MaterialTheme.colorScheme.onSecondaryContainer
        ByokConnectionScope.CLOUD_BYOK -> MaterialTheme.colorScheme.onTertiaryContainer
        ByokConnectionScope.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!isGenerating) onDismiss()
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
            // Tajuk + Lencana Kod Warna Privasi (Biru LAN vs Ambar Awan BYOK)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Ringkasan Teks AI (BYOK)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg
                ) {
                    Text(
                        text = byokConfig.connectionScope.chipLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (!byokConfig.isReadyForRequests) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Tetapan BYOK belum lengkap atau belum diaktifkan.",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = "Aktifkan BYOK dan tetapkan Google Gemini API atau pelayan serasi OpenAI / Ollama LAN di skrin Tetapan terlebih dahulu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Button(
                            onClick = {
                                onDismiss()
                                onOpenSettings()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Buka Tetapan AI & BYOK")
                        }
                    }
                }
                return@ModalBottomSheet
            }

            // Maklumat destinasi & amaran Free vs Paid Tier untuk awan
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = badgeBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Destinasi: ${byokConfig.provider.label} • Model: ${byokConfig.modelName}",
                        style = MaterialTheme.typography.labelLarge,
                        color = badgeFg
                    )
                    Text(
                        text = if (byokConfig.isCloudProvider) {
                            "Amaran Free vs Paid Tier: Teks di bawah akan dihantar secara inline ke pelayan awan pihak ketiga. Pada pelan percuma (Free Tier), penyedia awan mungkin menyimpan atau menggunakan teks untuk penambahbaikan model. Guna Tapis Pantas sebelum menghantar data sensitif."
                        } else {
                            "Mod LAN Tempatan: Teks dihantar terus ke pelayan Ollama di rangkaian tempatan anda (${byokConfig.baseUrl}) tanpa melalui pelayan awan."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = badgeFg.copy(alpha = 0.92f)
                    )
                }
            }

            // Dropdown Gaya Ringkasan
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                var styleMenuExpanded by remember { mutableStateOf(false) }

                ExposedDropdownMenuBox(
                    expanded = styleMenuExpanded,
                    onExpandedChange = { if (!isGenerating) styleMenuExpanded = !styleMenuExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = selectedStyle.label,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isGenerating,
                        singleLine = true,
                        label = { Text("Gaya Ringkasan") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = styleMenuExpanded)
                        },
                        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !isGenerating)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = styleMenuExpanded,
                        onDismissRequest = { styleMenuExpanded = false }
                    ) {
                        SummaryStyle.entries.forEach { style ->
                            val isSelected = selectedStyle == style
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = style.label,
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
                                    styleMenuExpanded = false
                                    selectedStyle = style
                                },
                                contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                            )
                        }
                    }
                }

                Text(
                    text = selectedStyle.shortDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Butang Tapis Pantas (IC, telefon, emel, akaun -> [DISOROK])
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val res = SensitiveDataRedactor.redactAll(draftText)
                        draftText = res.redactedText
                        redactionStatus = res.summaryLabel()
                        if (res.totalRedacted > 0) {
                            isRedacted = true
                        }
                    },
                    enabled = !isGenerating && draftText.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_privacy),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Tapis Pantas -> [DISOROK]")
                }

                if (isRedacted) {
                    TextButton(
                        onClick = {
                            draftText = initialText
                            isRedacted = false
                            redactionStatus = "Teks asal dipulihkan."
                        },
                        enabled = !isGenerating
                    ) {
                        Text("Pulih Asal")
                    }
                }
            }

            if (redactionStatus != null) {
                Text(
                    text = redactionStatus!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Kotak Pratonton & Sunting sebelum hantar inline
            OutlinedTextField(
                value = draftText,
                onValueChange = { if (!isGenerating) draftText = it },
                label = { Text("Pratonton & Sunting Teks Untuk Dihantar (Inline)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 230.dp),
                enabled = !isGenerating,
                textStyle = MaterialTheme.typography.bodyMedium
            )

            Text(
                text = if (chunkCount <= 1) {
                    "${draftText.length} aksara • 1 penghantaran inline (tiada Files API / Context Caching)"
                } else {
                    "${draftText.length} aksara • Akan dipecahkan secara automatik kepada $chunkCount bahagian (maks. $chunkLimit aksara/bahagian)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isGenerating) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = progressText.ifBlank { "Menghubungi model AI..." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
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
                if (isGenerating) {
                    Button(
                        onClick = { activeJob?.cancel() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Batal")
                    }
                } else {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(0.38f)
                    ) {
                        Text("Tutup")
                    }
                    Button(
                        onClick = {
                            errorMessage = null
                            isGenerating = true
                            progressText = "Menghantar teks secara inline..."
                            activeJob = scope.launch {
                                try {
                                    val result = ByokAiClient.summarizeText(
                                        config = byokConfig,
                                        text = draftText,
                                        style = selectedStyle,
                                        onProgress = { msg -> progressText = msg }
                                    )
                                    isGenerating = false
                                    activeJob = null
                                    onSummaryGenerated(result)
                                } catch (_: CancellationException) {
                                    isGenerating = false
                                    activeJob = null
                                    errorMessage = "Penjanaan ringkasan dibatalkan."
                                } catch (t: Throwable) {
                                    isGenerating = false
                                    activeJob = null
                                    errorMessage = t.message ?: "Gagal menjana ringkasan AI."
                                }
                            }
                        },
                        enabled = draftText.isNotBlank(),
                        modifier = Modifier.weight(0.62f)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_ai),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Hantar & Ringkas")
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
