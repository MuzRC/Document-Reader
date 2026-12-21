package com.muzrc.documentreader.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val contentText: String,
    val summaryText: String? = null,
    val sourceLabel: String,
    val sourceCategory: String,
    val engineName: String,
    val layoutModeName: String,
    val pageCount: Int,
    val averageConfidence: Float? = null,
    val lowConfidenceCount: Int = 0,
    val durationMs: Long = 0L,
    val hybridBreakdown: String? = null,
    val isManuallyEdited: Boolean = false,
    val cachedImagePathsSerialized: String = "",
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun cachedImagePaths(): List<String> {
        if (cachedImagePathsSerialized.isBlank()) return emptyList()
        return cachedImagePathsSerialized
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
