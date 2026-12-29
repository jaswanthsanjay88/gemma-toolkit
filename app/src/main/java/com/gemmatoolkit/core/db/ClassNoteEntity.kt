package com.gemmatoolkit.core.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "class_notes")
data class ClassNoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAtMs: Long,
    val durationSeconds: Long,
    val audioDirPath: String,
    val transcript: String,
    val summary: String,
    val quizJson: String = ""
)
