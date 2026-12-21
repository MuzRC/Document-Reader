package com.muzrc.documentreader.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.ocr.HighlightedWordSpan
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.MalayTextReviewHelper
import com.muzrc.documentreader.ocr.OcrPageResult
import com.muzrc.documentreader.ocr.WordCropPreview
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LowConfidenceBottomSheet(
    span: HighlightedWordSpan,
    currentIndex: Int,
    totalCount: Int,
    page: OcrPageResult?,
    onApplyReplacement: (String) -> Unit,
    onNavigateIndex: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editedWord by remember(span.start, span.end, span.word.text) {
        mutableStateOf(span.word.text)
    }
    var cropPreview by remember(span.start, span.end, page?.sourceImagePath) {
        mutableStateOf<WordCropPreview?>(null)
    }
    var isLoadingCrop by remember(span.start, span.end, page?.sourceImagePath) {
        mutableStateOf(true)
    }

    val quickCandidates = remember(span.word.text) {
        MalayTextReviewHelper.quickCandidatesForWord(span.word.text)
    }

    LaunchedEffect(span, page?.sourceImagePath) {
        isLoadingCrop = true
        val path = page?.sourceImagePath
        val box = span.word.boundingBox
        cropPreview = if (path != null && box != null) {
            ImageCacheManager.cropWordSnippet(
                imagePath = path,
                boundingBox = box,
                expectedImageWidth = page.imageWidth,
                expectedImageHeight = page.imageHeight
            )
        } else {
            null
        }
        isLoadingCrop = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Semak Perkataan Keyakinan Rendah",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val confPct = span.word.confidence?.let {
                        String.format(Locale.US, "%.0f%%", it * 100f)
                    } ?: "Rendah"
                    Text(
                        text = "Item ${currentIndex + 1} / $totalCount • Halaman ${span.pageIndex + 1} • Keyakinan $confPct",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            // Paparan potongan gambar asal (crop)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val preview = cropPreview
                    when {
                        isLoadingCrop -> {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                        preview == null -> {
                            Text(
                                text = "Potongan gambar asal tidak tersedia (cache telah dibersihkan).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        else -> {
                            val bmp = preview.bitmap
                            val aspect = (bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f))
                                .coerceIn(0.6f, 4.5f)
                            val boxColor = MaterialTheme.colorScheme.tertiary
                            Box(
                                modifier = Modifier
                                    .aspectRatio(aspect)
                                    .background(Color.Black.copy(alpha = 0.06f))
                            ) {
                                Image(
                                    bitmap = remember(bmp) { bmp.asImageBitmap() },
                                    contentDescription = "Potongan imej asal",
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val l = preview.targetLeftFraction * size.width
                                    val t = preview.targetTopFraction * size.height
                                    val r = preview.targetRightFraction * size.width
                                    val b = preview.targetBottomFraction * size.height
                                    drawRect(
                                        color = boxColor.copy(alpha = 0.20f),
                                        topLeft = Offset(l, t),
                                        size = Size((r - l).coerceAtLeast(2f), (b - t).coerceAtLeast(2f))
                                    )
                                    drawRect(
                                        color = boxColor,
                                        topLeft = Offset(l, t),
                                        size = Size((r - l).coerceAtLeast(2f), (b - t).coerceAtLeast(2f)),
                                        style = Stroke(width = 3f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = "Bandingkan dengan imej asal di atas untuk semakan aksara seperti 0/O atau 1/l.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Cadangan pantas 0/O dan 1/l
            if (quickCandidates.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickCandidates.forEach { candidate ->
                        SuggestionChip(
                            onClick = { editedWord = candidate },
                            label = { Text("Cuba: $candidate") }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = editedWord,
                onValueChange = { editedWord = it },
                label = { Text("Pembetulan teks") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (totalCount > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val prev = if (currentIndex > 0) currentIndex - 1 else totalCount - 1
                            onNavigateIndex(prev)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Sebelumnya")
                    }
                    OutlinedButton(
                        onClick = {
                            val next = if (currentIndex < totalCount - 1) currentIndex + 1 else 0
                            onNavigateIndex(next)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Seterusnya")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(0.4f)
                ) {
                    Text("Tutup")
                }
                Button(
                    onClick = { onApplyReplacement(editedWord) },
                    enabled = editedWord.isNotBlank(),
                    modifier = Modifier.weight(0.6f)
                ) {
                    Text(if (editedWord == span.word.text) "Sahkan Betul" else "Simpan Pembetulan")
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
