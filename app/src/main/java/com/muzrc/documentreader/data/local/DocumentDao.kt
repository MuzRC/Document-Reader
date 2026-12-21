package com.muzrc.documentreader.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {

    @Query("SELECT * FROM documents ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY updatedAtMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 5): Flow<List<DocumentEntity>>

    @Query("SELECT COUNT(*) FROM documents")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(document: DocumentEntity)

    @Query("UPDATE documents SET summaryText = :summaryText, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun updateSummary(id: String, summaryText: String?, updatedAtMillis: Long)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM documents")
    suspend fun deleteAll()

    @Query("SELECT cachedImagePathsSerialized FROM documents")
    suspend fun getAllCachedPathStrings(): List<String>
}
