package com.gemmatoolkit.tools.noticecalendar

import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gemmatoolkit.core.camera.ImagePrep
import com.gemmatoolkit.core.camera.ToolkitCameraCapture
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.db.NoticeDao
import com.gemmatoolkit.core.db.NoticeEntity
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.ui.BackArrowIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID

private val NOTICE_SYSTEM_PROMPT = """
You read a photo of an event notice, poster, circular, or flyer and extract structured details.
Respond ONLY with one valid JSON object (no markdown fences, no extra text):
{
  "event": "Event name or empty string",
  "date": "Exact date printed including 4-digit year (YYYY-MM-DD if complete), or empty string if missing or year not printed",
  "time": "Start time as printed (e.g. 10:30 AM), or empty string",
  "venue": "Location or room, or empty string",
  "fee": "Entry fee or Free, or empty string",
  "deadline": "Registration deadline if printed, or empty string",
  "unclear_fields": ["list any field name that is missing, blurry, cut off, or missing a year"]
}
Rules:
- NEVER guess a date, year, time, venue, fee, or deadline.
- If the year is NOT printed on the notice, leave "date" empty or write only what is printed and include "date" in "unclear_fields".
- If text is blurry or uncertain, include that field in "unclear_fields".
""".trimIndent()

private sealed interface NoticeUiState {
    data object History : NoticeUiState
    data object Camera : NoticeUiState
    data class Scanning(val status: String) : NoticeUiState
    data class Confirm(
        val id: String,
        val createdAtMs: Long,
        val photoPath: String,
        val notice: ExtractedNotice,
        val engineLabel: String,
        val fallbackNote: String? = null
    ) : NoticeUiState
    data class Error(val message: String) : NoticeUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticeCalendarScreen(
    sharedEngine: LiteRtEngine,
    apiKeyStore: ApiKeyStore,
    cloudClient: GemmaCloudClient,
    prefs: ToolkitPrefs,
    noticeDao: NoticeDao,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedNotices by noticeDao.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    var uiState by remember { mutableStateOf<NoticeUiState>(NoticeUiState.History) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var pendingDelete by remember { mutableStateOf<NoticeEntity?>(null) }
    var calendarNoticeMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { activeJob?.cancel() }
    }

    fun persistNotice(confirm: NoticeUiState.Confirm) {
        val cleaned = confirm.notice.copy(
            unclearFields = NoticeParser.computeUnclearFields(confirm.notice)
        )
        scope.launch {
            noticeDao.upsert(
                NoticeEntity(
                    id = confirm.id,
                    createdAtMs = confirm.createdAtMs,
                    photoPath = confirm.photoPath,
                    event = cleaned.event,
                    date = cleaned.date,
                    time = cleaned.time,
                    venue = cleaned.venue,
                    fee = cleaned.fee,
                    deadline = cleaned.deadline,
                    unclearFieldsCsv = cleaned.unclearFields.joinToString(","),
                    engineLabel = confirm.engineLabel
                )
            )
        }
    }

    fun analyzeNotice(rawFile: File) {
        activeJob?.cancel()
        calendarNoticeMessage = null
        uiState = NoticeUiState.Scanning("Preparing notice photo…")

        activeJob = scope.launch {
            val id = UUID.randomUUID().toString()
            val noticesDir = File(context.filesDir, "notices").apply { mkdirs() }
            val savedPhotoPath = File(noticesDir, "$id.jpg").absolutePath

            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    val temp = ImagePrep.prepareForModel(context, rawFile.absolutePath, "notice_input.jpg", 1024)
                    temp.copyTo(File(savedPhotoPath), overwrite = true)
                    temp
                }
            }.getOrElse { err ->
                uiState = NoticeUiState.Error(err.message ?: "Could not decode photo.")
                return@launch
            }

            val userPrompt = "Extract event, date, time, venue, fee, and deadline from this notice photo. Never guess a missing date or year. Return ONLY valid JSON."
            var rawOutput = ""
            var engineLabel = ""
            var fallbackNote: String? = null

            val shouldTryCloud = prefs.getUseCloudEngine() && prefs.hasCloudConsent()
            val apiKey = if (shouldTryCloud) apiKeyStore.getKey() else null
            var succeeded = false

            if (!apiKey.isNullOrBlank()) {
                uiState = NoticeUiState.Scanning("Reading notice in cloud…")
                val cloudRes = cloudClient.streamWithImage(
                    apiKey = apiKey,
                    systemPrompt = NOTICE_SYSTEM_PROMPT,
                    userPrompt = userPrompt,
                    imageFile = prepared,
                    maxOutputTokens = 320,
                    temperature = 0.05
                ) { _, _ -> }
                if (cloudRes.isSuccess && cloudRes.getOrDefault("").isNotBlank()) {
                    rawOutput = cloudRes.getOrDefault("")
                    engineLabel = "Cloud · ${GemmaCloudClient.MODEL_ID}"
                    succeeded = true
                } else {
                    val err = GemmaCloudClient.toCloudError(cloudRes.exceptionOrNull())
                    fallbackNote = "${err.userMessage} Falling back to on-device."
                }
            }

            if (!succeeded) {
                val localModel = sharedEngine.currentSpec()?.displayName ?: "Gemma 4"
                val localRes = sharedEngine.generateWithImage(
                    systemPrompt = NOTICE_SYSTEM_PROMPT,
                    userPrompt = userPrompt,
                    imageFile = prepared,
                    maxOutputTokens = 320,
                    temperature = 0.05,
                    onStatus = { status -> uiState = NoticeUiState.Scanning(status) }
                )
                localRes.onSuccess { text ->
                    rawOutput = text
                    engineLabel = "On-device · $localModel"
                    succeeded = true
                }.onFailure { err ->
                    uiState = NoticeUiState.Error(
                        buildString {
                            if (fallbackNote != null) append(fallbackNote).append(' ')
                            append(err.message ?: "No on-device model ready.")
                        }
                    )
                    return@launch
                }
            }

            val parsed = NoticeParser.parseModelJson(rawOutput) ?: ExtractedNotice(
                unclearFields = setOf("event", "date", "time", "venue", "fee", "deadline")
            )
            val confirmState = NoticeUiState.Confirm(
                id = id,
                createdAtMs = System.currentTimeMillis(),
                photoPath = savedPhotoPath,
                notice = parsed,
                engineLabel = engineLabel,
                fallbackNote = fallbackNote
            )
            persistNotice(confirmState)
            uiState = confirmState
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    runCatching { ImagePrep.copyUriToCache(context, uri) }
                }
                copied.onSuccess { file -> analyzeNotice(file) }
            }
        }
    }

    fun openCalendarInsert(confirm: NoticeUiState.Confirm) {
        persistNotice(confirm)
        val notice = confirm.notice
        val strictTime = NoticeParser.parseStrictBeginTime(notice.date, notice.time)
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            if (notice.event.isNotBlank()) putExtra(CalendarContract.Events.TITLE, notice.event)
            if (notice.venue.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, notice.venue)
            putExtra(CalendarContract.Events.DESCRIPTION, NoticeParser.buildCalendarDescription(notice))
            if (strictTime != null) {
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, strictTime.beginTimeMs)
                if (strictTime.isAllDay) {
                    putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                }
            }
        }
        calendarNoticeMessage = if (strictTime == null) {
            "Date or year is missing/unclear — calendar opened without guessing a date. Set it manually."
        } else {
            null
        }
        runCatching { context.startActivity(intent) }.onFailure {
            calendarNoticeMessage = "No calendar app found on this device."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.headerBackground)
            .statusBarsPadding()
    ) {
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = "Notice to calendar",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        when (val cur = uiState) {
                            NoticeUiState.History -> onBack()
                            is NoticeUiState.Scanning -> {
                                activeJob?.cancel()
                                uiState = NoticeUiState.History
                            }
                            is NoticeUiState.Confirm -> {
                                persistNotice(cur)
                                uiState = NoticeUiState.History
                            }
                            NoticeUiState.Camera, is NoticeUiState.Error -> {
                                uiState = NoticeUiState.History
                            }
                        }
                    },
                    modifier = Modifier.semantics { contentDescription = "Back" }
                ) {
                    BackArrowIcon(tint = tokens.foreground, modifier = Modifier.size(22.dp))
                }
            },
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                containerColor = tokens.headerBackground,
                titleContentColor = tokens.foreground,
                navigationIconContentColor = tokens.foreground
            )
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = tokens.sheetBackground,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            when (val state = uiState) {
                NoticeUiState.History -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { uiState = NoticeUiState.Camera },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                            shape = CircleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accent,
                                contentColor = tokens.onAccent
                            )
                        ) {
                            Text("Scan notice", style = MaterialTheme.typography.labelLarge)
                        }

                        TextButton(
                            onClick = { galleryLauncher.launch("image/*") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Pick photo", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                        }

                        Text(
                            text = "Scanned notices (${savedNotices.size})",
                            color = tokens.muted,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.semantics { heading() }
                        )

                        if (savedNotices.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No scanned notices yet.",
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(savedNotices, key = { it.id }) { entity ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(role = Role.Button) {
                                                calendarNoticeMessage = null
                                                uiState = NoticeUiState.Confirm(
                                                    id = entity.id,
                                                    createdAtMs = entity.createdAtMs,
                                                    photoPath = entity.photoPath,
                                                    notice = ExtractedNotice(
                                                        event = entity.event,
                                                        date = entity.date,
                                                        time = entity.time,
                                                        venue = entity.venue,
                                                        fee = entity.fee,
                                                        deadline = entity.deadline,
                                                        unclearFields = entity.unclearFieldsCsv
                                                            .split(',')
                                                            .map { it.trim() }
                                                            .filter { it.isNotEmpty() }
                                                            .toSet()
                                                    ),
                                                    engineLabel = entity.engineLabel
                                                )
                                            },
                                        shape = RoundedCornerShape(16.dp),
                                        color = tokens.itemContainer,
                                        tonalElevation = 0.dp
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 18.dp, vertical = 16.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = buildString {
                                                        append(entity.date.ifBlank { "Date missing" })
                                                        if (entity.venue.isNotBlank()) append(" · ${entity.venue}")
                                                    },
                                                    color = tokens.muted,
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = entity.event.ifBlank { "Untitled notice" },
                                                    color = tokens.foreground,
                                                    style = MaterialTheme.typography.titleLarge
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = "${formatNoticeDate(entity.createdAtMs)} · ${entity.engineLabel}",
                                                    color = tokens.muted,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                            TextButton(onClick = { pendingDelete = entity }) {
                                                Text("Delete", color = tokens.muted, style = MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                NoticeUiState.Camera -> {
                    ToolkitCameraCapture(
                        permissionTitle = "Camera needed",
                        permissionBody = "Notice to calendar reads a notice photo and fills in a calendar event. It never asks for calendar permission.",
                        captureLabel = "Notice camera",
                        onCaptured = ::analyzeNotice,
                        onChooseGallery = { galleryLauncher.launch("image/*") }
                    ) { takePhoto, isCapturing ->
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Button(
                                onClick = takePhoto,
                                enabled = !isCapturing,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 54.dp),
                                shape = CircleShape,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.accent,
                                    contentColor = tokens.onAccent
                                )
                            ) {
                                Text("Capture notice", style = MaterialTheme.typography.labelLarge)
                            }
                            TextButton(
                                onClick = { galleryLauncher.launch("image/*") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    "Pick photo",
                                    color = tokens.sheetBackground,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }

                is NoticeUiState.Scanning -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(state.status, color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = tokens.accent,
                            trackColor = tokens.hairline,
                            strokeCap = StrokeCap.Round,
                            gapSize = 0.dp
                        )
                    }
                }

                is NoticeUiState.Confirm -> {
                    val notice = state.notice
                    val unclear = remember(notice) { NoticeParser.computeUnclearFields(notice) }
                    val photoBmp = remember(state.photoPath) {
                        runCatching {
                            val file = File(state.photoPath)
                            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
                        }.getOrNull()
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = buildString {
                                append(state.engineLabel)
                                if (state.fallbackNote != null) append(" · ${state.fallbackNote}")
                            },
                            color = tokens.muted,
                            style = MaterialTheme.typography.labelSmall
                        )

                        if (photoBmp != null) {
                            Image(
                                bitmap = photoBmp,
                                contentDescription = "Scanned notice photo",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }

                        NoticeFieldEditor(
                            label = "Event",
                            value = notice.event,
                            isUnclear = "event" in unclear,
                            onValueChange = { uiState = state.copy(notice = notice.copy(event = it)) }
                        )
                        NoticeFieldEditor(
                            label = "Date (include year)",
                            value = notice.date,
                            isUnclear = "date" in unclear,
                            supportingHint = if ("date" in unclear) "Missing or year unclear — never guessed" else null,
                            onValueChange = { uiState = state.copy(notice = notice.copy(date = it)) }
                        )
                        NoticeFieldEditor(
                            label = "Time",
                            value = notice.time,
                            isUnclear = "time" in unclear,
                            onValueChange = { uiState = state.copy(notice = notice.copy(time = it)) }
                        )
                        NoticeFieldEditor(
                            label = "Venue",
                            value = notice.venue,
                            isUnclear = "venue" in unclear,
                            onValueChange = { uiState = state.copy(notice = notice.copy(venue = it)) }
                        )
                        NoticeFieldEditor(
                            label = "Fee",
                            value = notice.fee,
                            isUnclear = "fee" in unclear,
                            onValueChange = { uiState = state.copy(notice = notice.copy(fee = it)) }
                        )
                        NoticeFieldEditor(
                            label = "Deadline",
                            value = notice.deadline,
                            isUnclear = "deadline" in unclear,
                            onValueChange = { uiState = state.copy(notice = notice.copy(deadline = it)) }
                        )

                        if (calendarNoticeMessage != null) {
                            Text(
                                text = calendarNoticeMessage.orEmpty(),
                                color = tokens.foreground,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = { openCalendarInsert(state) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp),
                            shape = CircleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accent,
                                contentColor = tokens.onAccent
                            )
                        ) {
                            Text("Add to calendar", style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(
                            onClick = {
                                persistNotice(state)
                                uiState = NoticeUiState.History
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Save to history", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                is NoticeUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Couldn't read notice", color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            Text(state.message, color = tokens.foreground, style = MaterialTheme.typography.headlineMedium)
                        }
                        Button(
                            onClick = { uiState = NoticeUiState.Camera },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp),
                            shape = CircleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accent,
                                contentColor = tokens.onAccent
                            )
                        ) {
                            Text("Retake photo", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { entity ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = tokens.sheetBackground,
            titleContentColor = tokens.foreground,
            textContentColor = tokens.muted,
            title = { Text("Delete this notice?") },
            text = { Text("Removes this saved notice and its copy of the photo from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        runCatching { File(entity.photoPath).delete() }
                        noticeDao.deleteById(entity.id)
                    }
                }) {
                    Text("Delete", color = tokens.foreground)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel", color = tokens.muted)
                }
            }
        )
    }
}

@Composable
private fun NoticeFieldEditor(
    label: String,
    value: String,
    isUnclear: Boolean,
    supportingHint: String? = null,
    onValueChange: (String) -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        label = { Text(label) },
        supportingText = if (isUnclear) {
            {
                Text(
                    text = supportingHint ?: "Missing or unclear — verify on photo",
                    color = tokens.muted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = tokens.foreground,
            unfocusedBorderColor = if (isUnclear) tokens.foreground.copy(alpha = 0.45f) else tokens.hairline,
            focusedLabelColor = tokens.foreground,
            cursorColor = tokens.accent
        )
    )
}

private fun formatNoticeDate(ms: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
