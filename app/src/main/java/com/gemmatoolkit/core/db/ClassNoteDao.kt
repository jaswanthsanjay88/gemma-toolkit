package com.gemmatoolkit.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ClassNoteDao {
    @Query("SELECT * FROM class_notes ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<ClassNoteEntity>>

    @Query(
        """
        SELECT * FROM class_notes
        WHERE title LIKE '%' || :query || '%'
           OR transcript LIKE '%' || :query || '%'
           OR summary LIKE '%' || :query || '%'
        ORDER BY createdAtMs DESC
        """
    )
    fun search(query: String): Flow<List<ClassNoteEntity>>

    @Query("SELECT * FROM class_notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ClassNoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: ClassNoteEntity)

    @Query("UPDATE class_notes SET title = :title WHERE id = :id")
    suspend fun rename(id: String, title: String)

    @Query("UPDATE class_notes SET transcript = :transcript WHERE id = :id")
    suspend fun updateTranscript(id: String, transcript: String)

    @Query("UPDATE class_notes SET summary = :summary WHERE id = :id")
    suspend fun updateSummary(id: String, summary: String)

    @Query("UPDATE class_notes SET quizJson = :quizJson WHERE id = :id")
    suspend fun updateQuizJson(id: String, quizJson: String)

    @Query("DELETE FROM class_notes WHERE id = :id")
    suspend fun deleteById(id: String)
}
