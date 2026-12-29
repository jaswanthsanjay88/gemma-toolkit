package com.gemmatoolkit.tools.formhelper

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class SavedFormSummary(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val fieldCount: Int,
    val answeredCount: Int,
    val searchText: String
)

data class SavedFormRecord(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val fields: List<FormFieldItem>,
    val photoBytes: ByteArray?
)

/**
 * Stores Form helper entries encrypted at rest on the phone inside `filesDir/form_history/`.
 * Every answer passes through [SensitiveDataMasker] before encryption so ID, bank, and
 * card numbers are never written to disk.
 */
@Singleton
class FormHistoryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val crypto: FormCrypto
) {
    private val baseDir: File
        get() = File(context.filesDir, "form_history").apply { mkdirs() }

    private val _summaries = MutableStateFlow<List<SavedFormSummary>>(emptyList())
    val summaries: StateFlow<List<SavedFormSummary>> = _summaries.asStateFlow()

    suspend fun refresh(): List<SavedFormSummary> = withContext(Dispatchers.IO) {
        val loaded = baseDir.listFiles { f -> f.isFile && f.name.endsWith(".json.enc") }
            .orEmpty()
            .mapNotNull { file ->
                runCatching {
                    val json = JSONObject(String(crypto.decrypt(file.readBytes()), Charsets.UTF_8))
                    val id = json.getString("id")
                    val title = json.optString("title", "Saved form")
                    val created = json.optLong("createdAtMs", file.lastModified())
                    val fieldsArr = json.optJSONArray("fields") ?: JSONArray()
                    val searchBuilder = StringBuilder(title)
                    var answered = 0
                    for (i in 0 until fieldsArr.length()) {
                        val f = fieldsArr.optJSONObject(i) ?: continue
                        val lbl = f.optString("label", "")
                        val ans = f.optString("answer", "")
                        if (ans.isNotBlank()) answered++
                        searchBuilder.append(' ').append(lbl).append(' ').append(ans)
                    }
                    SavedFormSummary(
                        id = id,
                        title = title,
                        createdAtMs = created,
                        fieldCount = fieldsArr.length(),
                        answeredCount = answered,
                        searchText = searchBuilder.toString().lowercase()
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.createdAtMs }
        _summaries.value = loaded
        loaded
    }

    suspend fun saveNew(
        fields: List<FormFieldItem>,
        photoFile: File?,
        suggestedTitle: String? = null
    ): SavedFormRecord = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val title = suggestedTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: buildAutoTitle(fields)
        val sanitized = SensitiveDataMasker.sanitizeFields(fields)
        val photoBytes = photoFile?.takeIf { it.exists() }?.readBytes()

        writeRecord(id, title, now, sanitized, photoBytes)
        refresh()
        SavedFormRecord(id = id, title = title, createdAtMs = now, fields = sanitized, photoBytes = photoBytes)
    }

    suspend fun updateRecord(
        id: String,
        title: String,
        createdAtMs: Long,
        fields: List<FormFieldItem>
    ): List<FormFieldItem> = withContext(Dispatchers.IO) {
        val sanitized = SensitiveDataMasker.sanitizeFields(fields)
        writeJsonOnly(id, title.trim().ifEmpty { "Saved form" }, createdAtMs, sanitized)
        refresh()
        sanitized
    }

    suspend fun loadRecord(id: String): SavedFormRecord? = withContext(Dispatchers.IO) {
        val metaFile = File(baseDir, "$id.json.enc")
        if (!metaFile.exists()) return@withContext null
        runCatching {
            val json = JSONObject(String(crypto.decrypt(metaFile.readBytes()), Charsets.UTF_8))
            val fieldsArr = json.optJSONArray("fields") ?: JSONArray()
            val fields = mutableListOf<FormFieldItem>()
            for (i in 0 until fieldsArr.length()) {
                val obj = fieldsArr.optJSONObject(i) ?: continue
                fields.add(
                    FormFieldItem(
                        label = obj.optString("label", ""),
                        explanation = obj.optString("explanation", ""),
                        answer = obj.optString("answer", "")
                    )
                )
            }
            val photoFile = File(baseDir, "$id.jpg.enc")
            val photoBytes = if (photoFile.exists()) {
                runCatching { crypto.decrypt(photoFile.readBytes()) }.getOrNull()
            } else null

            SavedFormRecord(
                id = json.getString("id"),
                title = json.optString("title", "Saved form"),
                createdAtMs = json.optLong("createdAtMs", metaFile.lastModified()),
                fields = fields,
                photoBytes = photoBytes
            )
        }.getOrNull()
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        File(baseDir, "$id.json.enc").delete()
        File(baseDir, "$id.jpg.enc").delete()
        refresh()
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        baseDir.listFiles()?.forEach { it.delete() }
        _summaries.value = emptyList()
    }

    private fun writeRecord(
        id: String,
        title: String,
        createdAtMs: Long,
        sanitizedFields: List<FormFieldItem>,
        photoBytes: ByteArray?
    ) {
        writeJsonOnly(id, title, createdAtMs, sanitizedFields)
        if (photoBytes != null && photoBytes.isNotEmpty()) {
            File(baseDir, "$id.jpg.enc").writeBytes(crypto.encrypt(photoBytes))
        }
    }

    private fun writeJsonOnly(
        id: String,
        title: String,
        createdAtMs: Long,
        sanitizedFields: List<FormFieldItem>
    ) {
        val arr = JSONArray()
        sanitizedFields.forEach { f ->
            arr.put(
                JSONObject()
                    .put("label", f.label)
                    .put("explanation", f.explanation)
                    .put("answer", f.answer)
            )
        }
        val root = JSONObject()
            .put("id", id)
            .put("title", title)
            .put("createdAtMs", createdAtMs)
            .put("fields", arr)
        val enc = crypto.encrypt(root.toString().toByteArray(Charsets.UTF_8))
        File(baseDir, "$id.json.enc").writeBytes(enc)
    }

    private fun buildAutoTitle(fields: List<FormFieldItem>): String {
        val first = fields.firstOrNull()?.label?.trim().orEmpty()
        return when {
            first.isNotEmpty() -> "$first form".take(42)
            else -> "Saved form"
        }
    }
}
