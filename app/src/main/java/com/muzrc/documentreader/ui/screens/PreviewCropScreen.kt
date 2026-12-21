package com.muzrc.documentreader.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.R
import com.muzrc.documentreader.ocr.CropRegion
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ocr.PendingScanPage
import kotlin.math.hypot
import kotlin.math.min

private enum class DragHandle {
    NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE
}

@Composable
fun PreviewCropScreen(
    pages: List<PendingScanPage>,
    layoutMode: LayoutOrderMode,
    isProcessing: Boolean,
    processingProgressText: String,
    canUseAiExtraction: Boolean,
    onLayoutModeChange: (LayoutOrderMode) -> Unit,
    onUpdatePage: (Int, PendingScanPage) -> Unit,
    onRemovePage: (Int) -> Unit,
    onAddFromGallery: () -> Unit,
    onAddFromCamera: () -> Unit,
    onRunOcr: () -> Unit,
    onRunAiExtraction: () -> Unit,
    onCancel: () -> Unit
) {
    var selectedIndex by remember(pages.size) {
        mutableIntStateOf(0.coerceAtMost((pages.size - 1).coerceAtLeast(0)))
    }
    if (selectedIndex >= pages.size && pages.isNotEmpty()) {
        selectedIndex = pages.lastIndex
    }

    val currentPage = pages.getOrNull(selectedIndex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (currentPage == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Tiada gambar untuk dipratonton.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedButton(onClick = onCancel) {
                        Text("Kembali ke Utama")
                    }
                }
            }
            return
        }

        // Bar halaman jika berbilang halaman
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            pages.forEachIndexed { idx, _ ->
                FilterChip(
                    selected = idx == selectedIndex,
                    onClick = { if (!isProcessing) selectedIndex = idx },
                    label = { Text("Halaman ${idx + 1}") }
                )
            }
            TextButton(
                onClick = onAddFromCamera,
                enabled = !isProcessing
            ) {
                Text("+ Kamera")
            }
            TextButton(
                onClick = onAddFromGallery,
                enabled = !isProcessing
            ) {
                Text("+ Galeri")
            }
        }

        // Kawasan Pratonton + Crop Interaktif
        var previewBitmap by remember(currentPage.id, currentPage.rotationDegrees) {
            mutableStateOf<Bitmap?>(null)
        }
        var isLoadingBitmap by remember(currentPage.id, currentPage.rotationDegrees) {
            mutableStateOf(true)
        }

        LaunchedEffect(currentPage.id, currentPage.imagePath, currentPage.rotationDegrees) {
            isLoadingBitmap = true
            previewBitmap = ImageCacheManager.loadPreviewBitmap(
                filePath = currentPage.imagePath,
                rotationDegrees = currentPage.rotationDegrees
            )
            isLoadingBitmap = false
        }

        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                val bmp = previewBitmap
                when {
                    isLoadingBitmap -> {
                        CircularProgressIndicator()
                    }
                    bmp == null -> {
                        Text(
                            text = "Gagal memuatkan pratonton imej.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        CropInteractiveImage(
                            bitmap = bmp,
                            cropRegion = currentPage.cropRegion,
                            enabled = !isProcessing,
                            onCropChange = { newCrop ->
                                onUpdatePage(
                                    selectedIndex,
                                    currentPage.copy(cropRegion = newCrop)
                                )
                            }
                        )
                    }
                }
            }
        }

        // Kawalan Putar, Reset Crop, Padam Halaman
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val nextRot = (currentPage.rotationDegrees + 90) % 360
                    onUpdatePage(
                        selectedIndex,
                        currentPage.copy(
                            rotationDegrees = nextRot,
                            cropRegion = CropRegion()
                        )
                    )
                },
                enabled = !isProcessing,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_rotate),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("Putar 90°")
            }

            OutlinedButton(
                onClick = {
                    onUpdatePage(selectedIndex, currentPage.copy(cropRegion = CropRegion()))
                },
                enabled = !isProcessing && !currentPage.cropRegion.isFullImage,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_crop),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("Reset Crop")
            }

            if (pages.size > 1) {
                OutlinedButton(
                    onClick = { onRemovePage(selectedIndex) },
                    enabled = !isProcessing
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_delete),
                        contentDescription = "Buang halaman",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Pilihan Susunan Bounding Box sebelum OCR
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Susunan Teks (Bounding Box):",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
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

        if (isProcessing) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = processingProgressText.ifBlank { "Menjalankan OCR offline..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Fasa 5b: Pilihan Opt-In Ekstrak Teks Guna AI (Atas Risiko Sendiri)
        if (canUseAiExtraction) {
            OutlinedButton(
                onClick = onRunAiExtraction,
                enabled = !isProcessing,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.tertiary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_ai),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Ekstrak Teks Guna AI (Atas Risiko Sendiri)")
            }
        }

        // Bar tindakan bawah (OCR Offline kekal tindakan utama)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !isProcessing,
                modifier = Modifier.weight(0.36f)
            ) {
                Text("Batal")
            }
            Button(
                onClick = onRunOcr,
                enabled = !isProcessing,
                modifier = Modifier.weight(0.64f)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_ocr),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(if (pages.size > 1) "OCR Offline (${pages.size} Hal.)" else "Jalankan OCR Offline")
            }
        }
    }
}

@Composable
private fun CropInteractiveImage(
    bitmap: Bitmap,
    cropRegion: CropRegion,
    enabled: Boolean,
    onCropChange: (CropRegion) -> Unit
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val density = LocalDensity.current
    val handleHitRadiusPx = with(density) { 30.dp.toPx() }
    val handleDrawRadiusPx = with(density) { 9.dp.toPx() }
    val borderStrokePx = with(density) { 2.5.dp.toPx() }
    val accentColor = MaterialTheme.colorScheme.primary

    val latestCrop by rememberUpdatedState(cropRegion)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnCropChange by rememberUpdatedState(onCropChange)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.08f))
    ) {
        val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
        val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)

        val scale = min(containerW / bmpW, containerH / bmpH)
        val drawW = bmpW * scale
        val drawH = bmpH * scale
        val offsetX = (containerW - drawW) / 2f
        val offsetY = (containerH - drawH) / 2f

        val imageRect = Rect(offsetX, offsetY, offsetX + drawW, offsetY + drawH)
        var activeHandle by remember { mutableStateOf(DragHandle.NONE) }

        Image(
            bitmap = imageBitmap,
            contentDescription = "Pratonton dokumen",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(imageRect) {
                    detectDragGestures(
                        onDragStart = { start ->
                            if (!latestEnabled) {
                                activeHandle = DragHandle.NONE
                                return@detectDragGestures
                            }
                            val c = latestCrop
                            val leftPx = imageRect.left + c.left * imageRect.width
                            val topPx = imageRect.top + c.top * imageRect.height
                            val rightPx = imageRect.left + c.right * imageRect.width
                            val bottomPx = imageRect.top + c.bottom * imageRect.height

                            activeHandle = when {
                                hypot(start.x - leftPx, start.y - topPx) <= handleHitRadiusPx -> DragHandle.TOP_LEFT
                                hypot(start.x - rightPx, start.y - topPx) <= handleHitRadiusPx -> DragHandle.TOP_RIGHT
                                hypot(start.x - leftPx, start.y - bottomPx) <= handleHitRadiusPx -> DragHandle.BOTTOM_LEFT
                                hypot(start.x - rightPx, start.y - bottomPx) <= handleHitRadiusPx -> DragHandle.BOTTOM_RIGHT
                                start.x in leftPx..rightPx && start.y in topPx..bottomPx -> DragHandle.MOVE
                                else -> DragHandle.NONE
                            }
                        },
                        onDragEnd = { activeHandle = DragHandle.NONE },
                        onDragCancel = { activeHandle = DragHandle.NONE },
                        onDrag = { change, dragAmount ->
                            if (!latestEnabled || activeHandle == DragHandle.NONE) return@detectDragGestures
                            change.consume()

                            val dx = dragAmount.x / imageRect.width.coerceAtLeast(1f)
                            val dy = dragAmount.y / imageRect.height.coerceAtLeast(1f)
                            val minSpan = 0.14f
                            val c = latestCrop

                            val updated = when (activeHandle) {
                                DragHandle.TOP_LEFT -> c.copy(
                                    left = (c.left + dx).coerceIn(0f, c.right - minSpan),
                                    top = (c.top + dy).coerceIn(0f, c.bottom - minSpan)
                                )
                                DragHandle.TOP_RIGHT -> c.copy(
                                    right = (c.right + dx).coerceIn(c.left + minSpan, 1f),
                                    top = (c.top + dy).coerceIn(0f, c.bottom - minSpan)
                                )
                                DragHandle.BOTTOM_LEFT -> c.copy(
                                    left = (c.left + dx).coerceIn(0f, c.right - minSpan),
                                    bottom = (c.bottom + dy).coerceIn(c.top + minSpan, 1f)
                                )
                                DragHandle.BOTTOM_RIGHT -> c.copy(
                                    right = (c.right + dx).coerceIn(c.left + minSpan, 1f),
                                    bottom = (c.bottom + dy).coerceIn(c.top + minSpan, 1f)
                                )
                                DragHandle.MOVE -> {
                                    val w = c.right - c.left
                                    val h = c.bottom - c.top
                                    val newL = (c.left + dx).coerceIn(0f, 1f - w)
                                    val newT = (c.top + dy).coerceIn(0f, 1f - h)
                                    CropRegion(newL, newT, newL + w, newT + h)
                                }
                                DragHandle.NONE -> c
                            }
                            latestOnCropChange(updated)
                        }
                    )
                }
        ) {
            val cropLeft = imageRect.left + cropRegion.left * imageRect.width
            val cropTop = imageRect.top + cropRegion.top * imageRect.height
            val cropRight = imageRect.left + cropRegion.right * imageRect.width
            val cropBottom = imageRect.top + cropRegion.bottom * imageRect.height

            val maskColor = Color.Black.copy(alpha = 0.45f)
            drawRect(
                color = maskColor,
                topLeft = Offset(imageRect.left, imageRect.top),
                size = Size(imageRect.width, (cropTop - imageRect.top).coerceAtLeast(0f))
            )
            drawRect(
                color = maskColor,
                topLeft = Offset(imageRect.left, cropBottom),
                size = Size(imageRect.width, (imageRect.bottom - cropBottom).coerceAtLeast(0f))
            )
            drawRect(
                color = maskColor,
                topLeft = Offset(imageRect.left, cropTop),
                size = Size((cropLeft - imageRect.left).coerceAtLeast(0f), (cropBottom - cropTop).coerceAtLeast(0f))
            )
            drawRect(
                color = maskColor,
                topLeft = Offset(cropRight, cropTop),
                size = Size((imageRect.right - cropRight).coerceAtLeast(0f), (cropBottom - cropTop).coerceAtLeast(0f))
            )

            drawRect(
                color = accentColor,
                topLeft = Offset(cropLeft, cropTop),
                size = Size((cropRight - cropLeft).coerceAtLeast(1f), (cropBottom - cropTop).coerceAtLeast(1f)),
                style = Stroke(width = borderStrokePx)
            )

            val corners = listOf(
                Offset(cropLeft, cropTop),
                Offset(cropRight, cropTop),
                Offset(cropLeft, cropBottom),
                Offset(cropRight, cropBottom)
            )
            corners.forEach { center ->
                drawCircle(color = Color.White, radius = handleDrawRadiusPx, center = center)
                drawCircle(
                    color = accentColor,
                    radius = handleDrawRadiusPx,
                    center = center,
                    style = Stroke(width = borderStrokePx)
                )
            }
        }
    }
}
