package com.muzrc.documentreader.ui.screens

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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ocr.OcrSessionResult
import java.util.Locale

@Composable
fun OcrResultScreen(
    session: OcrSessionResult?,
    layoutMode: LayoutOrderMode,
    onLayoutModeChange: (LayoutOrderMode) -> Unit,
    onCopySuccess: (String) -> Unit,
    onScanAnother: () -> Unit,
    onDone: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    if (session == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Tiada hasil OCR untuk dipaparkan.",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.size(12.dp))
            OutlinedButton(onClick = onDone) {
                Text("Kembali ke Utama")
            }
        }
        return
    }

    val formattedOutput = remember(session.id, layoutMode) {
        session.combinedOutput(layoutMode)
    }

    val amberBg = MaterialTheme.colorScheme.tertiaryContainer
    val amberFg = MaterialTheme.colorScheme.onTertiaryContainer

    val annotatedText = remember(formattedOutput, amberBg, amberFg) {
        buildAnnotatedString {
            append(formattedOutput.text)
            formattedOutput.lowConfidenceSpans.forEach { span ->
                if (span.start >= 0 && span.end <= formattedOutput.text.length && span.start < span.end) {
                    addStyle(
                        style = SpanStyle(
                            background = amberBg,
                            color = amberFg,
                            fontWeight = FontWeight.SemiBold
                        ),
                        start = span.start,
                        end = span.end
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                // Kad Ringkasan Metadata Imbasan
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
                        val confText = session.averageConfidence?.let {
                            String.format(Locale.US, "Keyakinan purata %.0f%%", it * 100f)
                        } ?: "Keyakinan tidak dilaporkan"
                        Text(
                            text = "${session.sourceLabel} • ${session.pages.size} halaman • ${session.totalDurationMs} ms • $confText",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                        )
                    }
                }
            }

            item {
                // Tukar Mod Susunan Bounding Box secara langsung
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Susunan Teks:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        LayoutOrderMode.entries.forEach { mode ->
                            FilterChip(
                                selected = layoutMode == mode,
                                onClick = { onLayoutModeChange(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Text(
                        text = layoutMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (session.totalLowConfidenceWords > 0) {
                item {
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
                                text = "${session.totalLowConfidenceWords} perkataan keyakinan rendah (< 70%) ditanda ambar",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Teks tidak dibuang. Semak aksara seperti 0/O atau 1/l. Penyunting penuh & potongan crop imej asal akan ditambah pada Fasa 2.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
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
                    if (formattedOutput.text.isBlank()) {
                        Text(
                            text = "Tiada teks dapat dikesan pada imej ini. Cuba tingkatkan pencahayaan, putar orientasi, atau crop kawasan teks dengan lebih rapat.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        SelectionContainer {
                            Text(
                                text = annotatedText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bar tindakan bawah melekat
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onScanAnother,
                    modifier = Modifier.weight(0.45f)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_scan),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Imbas Lagi")
                }

                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(formattedOutput.text))
                        onCopySuccess("Teks OCR disalin ke papan keratan.")
                    },
                    enabled = formattedOutput.text.isNotBlank(),
                    modifier = Modifier.weight(0.55f)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_copy),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Salin Teks")
                }
            }
        }
    }
}
