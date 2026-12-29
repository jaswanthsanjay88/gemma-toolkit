package com.gemmatoolkit.core.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "notices")
data class NoticeEntity(
    @PrimaryKey val id: String,
    val createdAtMs: Long,
    val photoPath: String,
    val event: String,
    val date: String,
    val time: String,
    val venue: String,
    val fee: String,
    val deadline: String,
    val unclearFieldsCsv: String,
    val engineLabel: String
)
