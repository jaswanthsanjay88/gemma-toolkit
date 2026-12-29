package com.gemmatoolkit.tools.classnotes

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class SavedClassNote(
    val id: String,
    val createdAtMs: Long,
    val durationSeconds: Long,
    val transcript: String,
    val summary: String
)

/**
 * Persists completed Class notes recordings locally in internal storage as JSON files
 * so notes survive leaving the screen or closing the app.
 */
@Singleton
class ClassNotesRepository @Inject constructor(
    @ApplicationContext context: Context
) {
    private val dir = File(context.filesDir, "class_notes_saved").apply { mkdirs() }

    private val _notes = MutableStateFlow<List<SavedClassNote>>(loadAll())
    val notes: StateFlow<List<SavedClassNote>> = _notes.asStateFlow()

    fun save(note: SavedClassNote) {
        if (note.transcript.isBlank() && note.summary.isBlank()) return
        val json = JSONObject().apply {
            put("id", note.id)
            put("createdAtMs", note.createdAtMs)
            put("durationSeconds", note.durationSeconds)
            put("transcript", note.transcript)
            put("summary", note.summary)
        }
        File(dir, "${note.id}.json").writeText(json.toString())
        _notes.value = loadAll()
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        _notes.value = loadAll()
    }

    private fun loadAll(): List<SavedClassNote> {
        return dir.listFiles { f -> f.extension == "json" }
            ?.mapNotNull { file ->
                runCatching {
                    val obj = JSONObject(file.readText())
                    SavedClassNote(
                        id = obj.getString("id"),
                        createdAtMs = obj.getLong("createdAtMs"),
                        durationSeconds = obj.optLong("durationSeconds", 0L),
                        transcript = obj.optString("transcript", ""),
                        summary = obj.optString("summary", "")
                    )
                }.getOrNull()
            }
            ?.sortedByDescending { it.createdAtMs }
            .orEmpty()
    }
}
