package com.muzrc.documentreader.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.documentreader.R
import com.muzrc.documentreader.data.local.DocumentEntity
import com.muzrc.documentreader.data.local.DocumentSourceCategory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DocumentsScreen(
    documents: List<DocumentEntity>,
    dontSaveHistory: Boolean,
    onOpenDocument: (DocumentEntity) -> Unit,
    onDeleteDocument: (DocumentEntity) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(DocumentSourceCategory.ALL) }
    var documentToDelete by remember { mutableStateOf<DocumentEntity?>(null) }

    val dateFormatter = remember {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    }

    val categoryCounts = remember(documents) {
        mapOf(
            DocumentSourceCategory.ALL to documents.size,
            DocumentSourceCategory.SCAN to documents.count { it.sourceCategory == DocumentSourceCategory.SCAN.key },
            DocumentSourceCategory.GALLERY to documents.count { it.sourceCategory == DocumentSourceCategory.GALLERY.key },
            DocumentSourceCategory.PDF to documents.count { it.sourceCategory == DocumentSourceCategory.PDF.key }
        )
    }

    val filteredDocuments = remember(documents, searchQuery, selectedCategory) {
        val tokens = searchQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        documents.filter { doc ->
            val matchesCategory = selectedCategory == DocumentSourceCategory.ALL ||
                doc.sourceCategory == selectedCategory.key
            if (!matchesCategory) return@filter false
            if (tokens.isEmpty()) return@filter true

            val haystack = buildString {
                append(doc.title).append(' ')
                append(doc.contentText).append(' ')
                append(doc.summaryText.orEmpty()).append(' ')
                append(doc.sourceLabel)
            }.lowercase()

            tokens.all { token -> haystack.contains(token) }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Kawasan Carian & Cip Tapis
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (dontSaveHistory) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Suis Jangan Simpan Sejarah sedang aktif. Imbasan dan PDF baharu tidak akan direkodkan ke senarai ini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Cari tajuk, isi teks atau ringkasan...") },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = "Cari",
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_close),
                                contentDescription = "Kosongkan carian",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DocumentSourceCategory.entries.forEach { category ->
                    val count = categoryCounts[category] ?: 0
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = { Text("${category.label} ($count)") }
                    )
                }
            }

            if (documents.isNotEmpty()) {
                Text(
                    text = if (searchQuery.isBlank() && selectedCategory == DocumentSourceCategory.ALL) {
                        "${documents.size} dokumen disimpan secara tempatan (Room DB)"
                    } else {
                        "Menunjukkan ${filteredDocuments.size} daripada ${documents.size} dokumen"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (filteredDocuments.isEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                painter = painterResource(
                                    id = if (documents.isEmpty()) R.drawable.ic_folder else R.drawable.ic_search
                                ),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = if (documents.isEmpty()) {
                                    "Sejarah dokumen masih kosong"
                                } else {
                                    "Tiada dokumen sepadan ditemui"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (documents.isEmpty()) {
                                    "Semua hasil imbasan OCR dan bacaan PDF akan disimpan secara automatik dalam pangkalan data tempatan peranti ini."
                                } else {
                                    "Cuba tukar kata kunci carian atau pilih tapis Semua."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (documents.isNotEmpty() && (searchQuery.isNotBlank() || selectedCategory != DocumentSourceCategory.ALL)) {
                                Spacer(modifier = Modifier.height(4.dp))
                                TextButton(
                                    onClick = {
                                        searchQuery = ""
                                        selectedCategory = DocumentSourceCategory.ALL
                                    }
                                ) {
                                    Text("Set Semula Carian & Tapis")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredDocuments, key = { it.id }) { doc ->
                    SavedDocumentCard(
                        document = doc,
                        formattedDate = dateFormatter.format(Date(doc.updatedAtMillis)),
                        onClick = { onOpenDocument(doc) },
                        onDeleteClick = { documentToDelete = doc }
                    )
                }
            }
        }
    }

    val pendingDelete = documentToDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { documentToDelete = null },
            title = { Text("Padam daripada sejarah?") },
            text = {
                Text("\"${pendingDelete.title}\" beserta sebarang imej pratonton sementara berkaitan akan dipadam kekal daripada peranti ini.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        documentToDelete = null
                        onDeleteDocument(pendingDelete)
                    }
                ) {
                    Text("Padam")
                }
            },
            dismissButton = {
                TextButton(onClick = { documentToDelete = null }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun SavedDocumentCard(
    document: DocumentEntity,
    formattedDate: String,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val snippet = document.contentText
        .replace('\n', ' ')
        .trim()
        .ifBlank { "(Tiada teks diekstrak)" }

    val badgeContainer = when (document.sourceCategory) {
        DocumentSourceCategory.PDF.key -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeContent = when (document.sourceCategory) {
        DocumentSourceCategory.PDF.key -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_delete),
                        contentDescription = "Padam dokumen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Bar Lencana Sumber & Status
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeContainer
                ) {
                    Text(
                        text = document.sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeContent,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "${document.pageCount} Hal.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }

                if (document.isManuallyEdited) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "Disunting",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                if (!document.summaryText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = "Ada Ringkasan",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Text(
                text = snippet,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = formattedDate,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
        }
    }
}
