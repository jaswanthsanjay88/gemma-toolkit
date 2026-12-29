package com.gemmatoolkit.tools.classnotes

import com.gemmatoolkit.core.db.ClassNoteDao
import com.gemmatoolkit.core.db.ClassNoteEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class SavedClassNote(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val durationSeconds: Long,
    val audioDirPath: String,
    val transcript: String,
    val summary: String,
    val quizJson: String
)

private fun ClassNoteEntity.toModel(): SavedClassNote = SavedClassNote(
    id = id,
    title = title,
    createdAtMs = createdAtMs,
    durationSeconds = durationSeconds,
    audioDirPath = audioDirPath,
    transcript = transcript,
    summary = summary,
    quizJson = quizJson
)

private fun SavedClassNote.toEntity(): ClassNoteEntity = ClassNoteEntity(
    id = id,
    title = title,
    createdAtMs = createdAtMs,
    durationSeconds = durationSeconds,
    audioDirPath = audioDirPath,
    transcript = transcript,
    summary = summary,
    quizJson = quizJson
)

/**
 * Room-backed repository for Class notes recordings (audio path, title, transcript, summary, quiz).
 */
@Singleton
class ClassNotesRepository @Inject constructor(
    private val dao: ClassNoteDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val notes: StateFlow<List<SavedClassNote>> = dao.observeAll()
        .let { flow ->
            kotlinx.coroutines.flow.flow {
                flow.collect { list -> emit(list.map { it.toModel() }) }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun search(query: String): Flow<List<SavedClassNote>> {
        val src = if (query.isBlank()) dao.observeAll() else dao.search(query.trim())
        return kotlinx.coroutines.flow.flow {
            src.collect { list -> emit(list.map { it.toModel() }) }
        }
    }

    fun save(note: SavedClassNote) {
        if (note.transcript.isBlank() && note.summary.isBlank()) return
        scope.launch {
            dao.upsert(note.toEntity())
        }
    }

    fun rename(id: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        scope.launch { dao.rename(id, clean) }
    }

    fun updateTranscript(id: String, transcript: String) {
        scope.launch { dao.updateTranscript(id, transcript) }
    }

    fun updateSummary(id: String, summary: String) {
        scope.launch { dao.updateSummary(id, summary) }
    }

    fun updateQuizJson(id: String, quizJson: String) {
        scope.launch { dao.updateQuizJson(id, quizJson) }
    }

    fun delete(id: String) {
        scope.launch {
            val existing = dao.getById(id)
            dao.deleteById(id)
            // Also clean up stored audio directory for this note
            existing?.audioDirPath?.takeIf { it.isNotBlank() }?.let { path ->
                runCatching { File(path).deleteRecursively() }
            }
        }
    }
}
