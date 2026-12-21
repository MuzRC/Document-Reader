package com.muzrc.documentreader.data.local

import android.content.Context
import com.muzrc.documentreader.ocr.FormattedOcrOutput
import com.muzrc.documentreader.ocr.ImageCacheManager
import com.muzrc.documentreader.ocr.LayoutOrderMode
import com.muzrc.documentreader.ocr.OcrPageResult
import com.muzrc.documentreader.ocr.OcrSessionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Repositori storan sejarah tempatan (Room DB) 100% offline.
 */
class DocumentRepository(
    private val context: Context,
    private val dao: DocumentDao = DocumentDatabase.getInstance(context).documentDao()
) {
    fun observeAll(): Flow<List<DocumentEntity>> = dao.observeAll()

    fun observeRecent(limit: Int = 5): Flow<List<DocumentEntity>> = dao.observeRecent(limit)

    fun observeCount(): Flow<Int> = dao.observeCount()

    suspend fun saveSession(session: OcrSessionResult) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val existing = dao.getById(session.id)
        val entity = DocumentEntity(
            id = session.id,
            title = session.title.trim().ifBlank { "Dokumen Tanpa Tajuk" },
            contentText = session.activeText(),
            summaryText = session.summaryText ?: existing?.summaryText,
            sourceLabel = session.sourceLabel,
            sourceCategory = DocumentSourceCategory.inferKeyFromSourceLabel(session.sourceLabel),
            engineName = session.engineName,
            layoutModeName = session.layoutMode.name,
            pageCount = session.displayPageCount,
            averageConfidence = session.averageConfidence,
            lowConfidenceCount = session.totalLowConfidenceWords,
            durationMs = session.totalDurationMs,
            hybridBreakdown = session.hybridBreakdownLabel(),
            isManuallyEdited = session.isManuallyEdited,
            cachedImagePathsSerialized = session.cachedImagePaths.joinToString("\n"),
            createdAtMillis = existing?.createdAtMillis ?: session.createdAtMillis,
            updatedAtMillis = now
        )
        dao.upsert(entity)
    }

    suspend fun deleteDocument(
        id: String,
        extraImagePaths: Collection<String> = emptyList()
    ) = withContext(Dispatchers.IO) {
        val existing = dao.getById(id)
        val allPaths = (existing?.cachedImagePaths().orEmpty() + extraImagePaths).distinct()
        dao.deleteById(id)
        if (allPaths.isNotEmpty()) {
            ImageCacheManager.deleteFiles(allPaths)
        }
    }

    suspend fun deleteAllHistory(): Int = withContext(Dispatchers.IO) {
        val rawPathStrings = dao.getAllCachedPathStrings()
        val allPaths = rawPathStrings
            .flatMap { it.lines() }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        dao.deleteAll()
        if (allPaths.isNotEmpty()) {
            ImageCacheManager.deleteFiles(allPaths)
        }
        rawPathStrings.size
    }

    suspend fun getProtectedCachePaths(): Set<String> = withContext(Dispatchers.IO) {
        dao.getAllCachedPathStrings()
            .flatMap { it.lines() }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    suspend fun getDatabaseSizeBytes(): Long = withContext(Dispatchers.IO) {
        val mainDb = context.getDatabasePath(DocumentDatabase.DB_NAME)
        val walDb = File("${mainDb.absolutePath}-wal")
        val shmDb = File("${mainDb.absolutePath}-shm")
        listOf(mainDb, walDb, shmDb)
            .filter { it.exists() && it.isFile }
            .sumOf { it.length() }
    }

    fun entityToSession(entity: DocumentEntity): OcrSessionResult {
        val mode = runCatching { LayoutOrderMode.valueOf(entity.layoutModeName) }
            .getOrDefault(LayoutOrderMode.COLUMN_ARTICLE)
        val existingPaths = entity.cachedImagePaths().filter { File(it).exists() }
        val formatted = FormattedOcrOutput(
            text = entity.contentText,
            lowConfidenceSpans = emptyList()
        )

        val pages = if (existingPaths.isNotEmpty()) {
            existingPaths.mapIndexed { idx, path ->
                OcrPageResult(
                    pageIndex = idx,
                    sourceImagePath = path,
                    imageWidth = 0,
                    imageHeight = 0,
                    blocks = emptyList(),
                    lines = emptyList(),
                    rawText = if (idx == 0) entity.contentText else "",
                    columnOutput = if (idx == 0) formatted else FormattedOcrOutput("", emptyList()),
                    tableOutput = if (idx == 0) formatted else FormattedOcrOutput("", emptyList()),
                    lowConfidenceWords = emptyList(),
                    averageConfidence = if (idx == 0) entity.averageConfidence else null,
                    durationMs = if (idx == 0) entity.durationMs else 0L,
                    displayPageNumber = idx + 1,
                    extractionMethodLabel = entity.sourceLabel
                )
            }
        } else {
            listOf(
                OcrPageResult(
                    pageIndex = 0,
                    sourceImagePath = null,
                    imageWidth = 0,
                    imageHeight = 0,
                    blocks = emptyList(),
                    lines = emptyList(),
                    rawText = entity.contentText,
                    columnOutput = formatted,
                    tableOutput = formatted,
                    lowConfidenceWords = emptyList(),
                    averageConfidence = entity.averageConfidence,
                    durationMs = entity.durationMs,
                    displayPageNumber = 1,
                    extractionMethodLabel = entity.sourceLabel
                )
            )
        }

        return OcrSessionResult(
            id = entity.id,
            title = entity.title,
            sourceLabel = entity.sourceLabel,
            engineName = entity.engineName,
            pages = pages,
            layoutMode = mode,
            editedText = entity.contentText,
            activeLowConfidenceSpans = emptyList(),
            summaryText = entity.summaryText,
            isSavedInHistory = true,
            storedPageCount = entity.pageCount,
            storedHybridBreakdown = entity.hybridBreakdown,
            storedAverageConfidence = entity.averageConfidence,
            storedDurationMs = entity.durationMs,
            createdAtMillis = entity.createdAtMillis
        )
    }
}
