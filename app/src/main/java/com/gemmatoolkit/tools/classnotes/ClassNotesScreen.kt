package com.gemmatoolkit.tools.classnotes

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.theme.rememberReducedMotion
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.ui.BackArrowIcon
import com.gemmatoolkit.core.ui.MicIcon
import com.gemmatoolkit.core.ui.PauseBarsIcon
import com.gemmatoolkit.core.ui.PlayTriangleIcon
import com.gemmatoolkit.core.ui.SearchIcon
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassNotesScreen(
    session: ClassNotesSession,
    sharedEngine: LiteRtEngine,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    val state by session.state.collectAsStateWithLifecycle()
    val savedNotes by session.savedNotes.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Notes, 1 = Transcript, 2 = Quiz
    var searchQuery by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<SavedClassNote?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SavedClassNote?>(null) }
    var quizGenerating by remember { mutableStateOf(false) }
    var quizError by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val filteredNotes = remember(savedNotes, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) savedNotes
        else savedNotes.filter {
            it.title.lowercase().contains(q) ||
                it.transcript.lowercase().contains(q) ||
                it.summary.lowercase().contains(q)
        }
    }

    val activeQuizPack = remember(state.quizJson) { QuizParser.parseStored(state.quizJson) }

    fun generateQuizForCurrent() {
        val transcript = state.transcript.trim()
        if (!QuizParser.hasEnoughSpeech(transcript)) {
            quizError = "Too little speech to build a quiz. Record more of the lesson and try again."
            return
        }
        quizGenerating = true
        quizError = null
        scope.launch {
            val sys = """
                You create study quizzes and flashcards strictly from a classroom transcript.
                Respond ONLY with a single valid JSON object (no markdown fences):
                {
                  "insufficient_speech": false,
                  "questions": [
                    {
                      "question": "...",
                      "options": ["Option A", "Option B", "Option C", "Option D"],
                      "correct_index": 0,
                      "explanation": "Short reason based only on the transcript.",
                      "source_line": "Exact quote from the transcript."
                    }
                  ],
                  "flashcards": [
                    {"front": "Term or question", "back": "Answer", "source_line": "Exact quote from transcript."}
                  ]
                }
                Rules:
                - Create 5 to 10 multiple-choice questions and 4 to 8 flashcards ONLY from what was said.
                - Each question must have 4 distinct options and exactly ONE correct_index (0..3).
                - If there isn't enough factual content in the transcript, set "insufficient_speech": true and leave arrays empty.
            """.trimIndent()
            val res = sharedEngine.generateText(
                systemPrompt = sys,
                userPrompt = "Build a quiz and flashcards strictly from this transcript:\n\n$transcript",
                maxOutputTokens = 1024,
                temperature = 0.1
            )
            res.onSuccess { raw ->
                when (val parsed = QuizParser.parseAndValidate(raw, transcript)) {
                    is QuizParseResult.Valid -> {
                        session.setQuizJson(parsed.rawJson)
                        quizError = null
                    }
                    is QuizParseResult.TooLittleSpeech -> quizError = parsed.reason
                    is QuizParseResult.Invalid -> quizError = parsed.reason
                }
            }.onFailure { err ->
                quizError = err.message ?: "Could not generate quiz."
            }
            quizGenerating = false
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        ClassNotesRecordingService.start(context)
    }

    fun startRecording() {
        feedback = null
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsNotif) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else ClassNotesRecordingService.start(context)
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecording()
        else feedback = "Microphone permission is needed to record class notes."
    }

    fun requestRecord() {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) startRecording()
        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun copyNotes() {
        val text = buildShareText(state)
        if (text.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Class notes", text))
        feedback = "Copied to clipboard."
    }

    fun shareNotes() {
        val text = buildShareText(state)
        if (text.isBlank()) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Class notes")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Share class notes"))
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
                    text = "Class notes",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        if (state.phase == ClassNotesPhase.Result) {
                            session.backToIdle()
                        } else {
                            onBack()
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
            when (state.phase) {
                ClassNotesPhase.Idle -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                    ) {
                        // Centered hero timer + single large round record button
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Get your teacher's permission before recording.",
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = formatTimer(0L),
                                color = tokens.foreground,
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 68.sp, lineHeight = 72.sp),
                                modifier = Modifier.semantics { heading() }
                            )
                            val msg = feedback ?: state.statusMessage
                            if (msg.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = msg,
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Spacer(Modifier.height(28.dp))

                            // Large round Record button (morphs when recording)
                            val cornerRadius by animateDpAsState(
                                targetValue = 44.dp,
                                animationSpec = tween(if (reducedMotion) 0 else 220),
                                label = "idleCorner"
                            )
                            Box(
                                modifier = Modifier
                                    .size(88.dp)
                                    .clip(RoundedCornerShape(cornerRadius))
                                    .background(tokens.accent)
                                    .clickable(
                                        enabled = !state.isStopping,
                                        role = Role.Button,
                                        onClick = ::requestRecord
                                    )
                                    .semantics { contentDescription = "Start recording class notes" },
                                contentAlignment = Alignment.Center
                            ) {
                                MicIcon(tint = tokens.onAccent, modifier = Modifier.size(30.dp))
                            }
                        }

                        if (savedNotes.isNotEmpty()) {
                            HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    placeholder = { Text("Search recordings") },
                                    leadingIcon = {
                                        SearchIcon(tint = tokens.muted, modifier = Modifier.size(18.dp))
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = tokens.foreground,
                                        unfocusedBorderColor = tokens.hairline,
                                        cursorColor = tokens.accent
                                    )
                                )

                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(filteredNotes, key = { it.id }) { note ->
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(role = Role.Button) {
                                                    selectedTab = if (note.summary.isNotBlank()) 0 else 1
                                                    quizError = null
                                                    session.openSavedNote(note)
                                                },
                                            shape = RoundedCornerShape(16.dp),
                                            color = tokens.itemContainer,
                                            tonalElevation = 0.dp
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                                            ) {
                                                Text(
                                                    text = note.title.ifBlank { "Class note" },
                                                    color = tokens.foreground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    style = MaterialTheme.typography.titleLarge
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = "${formatDate(note.createdAtMs)} · ${formatTimer(note.durationSeconds)}",
                                                    color = tokens.muted,
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                ) {
                                                    TextButton(
                                                        onClick = {
                                                            renameTarget = note
                                                            renameDraft = note.title
                                                        }
                                                    ) {
                                                        Text("Rename", color = tokens.foreground, style = MaterialTheme.typography.labelSmall)
                                                    }
                                                    TextButton(
                                                        onClick = { deleteTarget = note }
                                                    ) {
                                                        Text("Delete", color = tokens.muted, style = MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    item { Spacer(Modifier.height(12.dp)) }
                                }
                            }
                        }
                    }
                }

                ClassNotesPhase.Recording -> {
                    val scrollState = rememberScrollState()
                    LaunchedEffect(state.transcript) {
                        scrollState.animateScrollTo(scrollState.maxValue)
                    }

                    val morphCorner by animateDpAsState(
                        targetValue = 22.dp,
                        animationSpec = tween(if (reducedMotion) 0 else 260),
                        label = "stopMorph"
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (state.isPaused) "Paused" else "Recording · audio stays on phone",
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = formatTimer(state.elapsedSeconds),
                                color = tokens.foreground,
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 48.sp, lineHeight = 52.sp)
                            )
                            Spacer(Modifier.height(14.dp))
                            // Real microphone RMS waveform
                            LiveWaveform(
                                samples = state.waveform,
                                activeColor = if (state.isPaused) tokens.muted else tokens.accent,
                                inactiveColor = tokens.hairline,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            )
                        }

                        HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                        // Auto-scrolling live transcript filling available screen height
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(scrollState)
                                .padding(horizontal = 24.dp, vertical = 18.dp)
                        ) {
                            Text(
                                text = state.transcript.ifBlank {
                                    "Listening… live transcript updates after each 25-second chunk."
                                },
                                color = if (state.transcript.isBlank()) tokens.muted else tokens.foreground,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }

                        HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                        // Pause/Resume + morphing Stop button (circle -> rounded square)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 22.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(tokens.itemContainer)
                                    .clickable(role = Role.Button) {
                                        ClassNotesRecordingService.togglePause(context)
                                    }
                                    .semantics {
                                        contentDescription = if (state.isPaused) "Resume recording" else "Pause recording"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isPaused) {
                                    PlayTriangleIcon(tint = tokens.foreground, modifier = Modifier.size(22.dp))
                                } else {
                                    PauseBarsIcon(tint = tokens.foreground, modifier = Modifier.size(22.dp))
                                }
                            }

                            Spacer(Modifier.size(28.dp))

                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(RoundedCornerShape(morphCorner))
                                    .background(tokens.accent)
                                    .clickable(
                                        enabled = !state.isStopping,
                                        role = Role.Button
                                    ) {
                                        ClassNotesRecordingService.stop(context)
                                    }
                                    .semantics { contentDescription = "Stop recording and summarize" },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(tokens.onAccent)
                                )
                            }
                        }
                    }
                }

                ClassNotesPhase.Processing -> {
                    val total = state.totalChunksExpected.coerceAtLeast(state.chunksRecorded).coerceAtLeast(1)
                    val done = state.chunksTranscribed.coerceAtMost(total)
                    val progress = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 36.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = if (state.totalChunksExpected > 0 && done < total) {
                                "Transcribing $done of $total"
                            } else {
                                state.statusMessage.ifBlank { "Finishing…" }
                            },
                            color = tokens.foreground,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics { heading() }
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Audio stays on this phone while notes are processed.",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(22.dp))
                        if (state.totalChunksExpected > 0 && done < total) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape),
                                color = tokens.accent,
                                trackColor = tokens.hairline,
                                strokeCap = StrokeCap.Round,
                                gapSize = 0.dp,
                                drawStopIndicator = {}
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape),
                                color = tokens.accent,
                                trackColor = tokens.hairline,
                                strokeCap = StrokeCap.Round,
                                gapSize = 0.dp
                            )
                        }
                    }
                }

                ClassNotesPhase.Result -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        SecondaryTabRow(
                            selectedTabIndex = selectedTab,
                            containerColor = tokens.sheetBackground,
                            contentColor = tokens.foreground,
                            divider = { HorizontalDivider(thickness = 1.dp, color = tokens.hairline) }
                        ) {
                            listOf("Notes", "Transcript", "Quiz").forEachIndexed { idx, label ->
                                Tab(
                                    selected = selectedTab == idx,
                                    onClick = { selectedTab = idx },
                                    text = {
                                        Text(
                                            label,
                                            color = if (selectedTab == idx) tokens.foreground else tokens.muted,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                )
                            }
                        }

                        if (selectedTab == 2) {
                            QuizTabContent(
                                quizPack = activeQuizPack,
                                isGenerating = quizGenerating,
                                errorMessage = quizError,
                                onGenerate = ::generateQuizForCurrent
                            )
                        } else {
                            val activeText = if (selectedTab == 0) state.summary else state.transcript
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 24.dp, vertical = 20.dp)
                            ) {
                                OutlinedTextField(
                                    value = activeText,
                                    onValueChange = { updated ->
                                        if (selectedTab == 0) session.setSummary(updated)
                                        else session.setTranscript(updated)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(if (selectedTab == 0) "Notes" else "Transcript") },
                                    shape = RoundedCornerShape(16.dp),
                                    minLines = 8,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = tokens.foreground,
                                        unfocusedBorderColor = tokens.hairline,
                                        focusedLabelColor = tokens.foreground,
                                        cursorColor = tokens.accent
                                    )
                                )
                                if (feedback != null) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(feedback.orEmpty(), color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                                }
                            }

                            HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Button(
                                    onClick = ::copyNotes,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 50.dp),
                                    shape = CircleShape,
                                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = tokens.itemContainer,
                                        contentColor = tokens.foreground
                                    )
                                ) {
                                    Text("Copy", style = MaterialTheme.typography.labelLarge)
                                }
                                Button(
                                    onClick = ::shareNotes,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 50.dp),
                                    shape = CircleShape,
                                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = tokens.accent,
                                        contentColor = tokens.onAccent
                                    )
                                ) {
                                    Text("Share", style = MaterialTheme.typography.labelLarge)
                                }
                            }

                            if (state.activeNoteId != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TextButton(onClick = { session.deleteSavedNote(state.activeNoteId!!) }) {
                                        Text("Delete note", color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = tokens.sheetBackground,
            titleContentColor = tokens.foreground,
            title = { Text("Rename recording") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    label = { Text("Title") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameDraft.isNotBlank()) {
                        session.renameNote(target.id, renameDraft.trim())
                    }
                    renameTarget = null
                }) {
                    Text("Save", color = tokens.foreground)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = tokens.muted)
                }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = tokens.sheetBackground,
            titleContentColor = tokens.foreground,
            textContentColor = tokens.muted,
            title = { Text("Delete \"${target.title}\"?") },
            text = { Text("Removes its saved audio, transcript, notes, and quiz.") },
            confirmButton = {
                TextButton(onClick = {
                    session.deleteSavedNote(target.id)
                    deleteTarget = null
                }) {
                    Text("Delete", color = tokens.foreground)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = tokens.muted)
                }
            }
        )
    }
}

@Composable
private fun LiveWaveform(
    samples: List<Float>,
    activeColor: androidx.compose.ui.graphics.Color,
    inactiveColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        val count = ClassNotesRecordingService.WAVEFORM_BARS
        val barWidth = 4.dp.toPx()
        val gap = ((size.width - count * barWidth) / (count - 1).coerceAtLeast(1)).coerceAtLeast(2.dp.toPx())
        val midY = size.height / 2f
        val padded = if (samples.size < count) List(count - samples.size) { 0.08f } + samples else samples.takeLast(count)

        padded.forEachIndexed { idx, amp ->
            val x = idx * (barWidth + gap)
            val h = (amp.coerceIn(0.06f, 1.0f) * size.height * 0.9f).coerceAtLeast(6.dp.toPx())
            drawRoundRect(
                color = if (amp > 0.14f) activeColor else inactiveColor,
                topLeft = Offset(x, midY - h / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

private fun formatTimer(seconds: Long): String =
    "%02d:%02d".format(seconds / 60, seconds % 60)

private fun formatDate(ms: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))

private fun buildShareText(state: ClassNotesState): String = buildString {
    if (state.summary.isNotBlank()) append(state.summary.trim())
    if (state.transcript.isNotBlank()) {
        if (isNotEmpty()) append("\n\n---\n\nTranscript\n")
        append(state.transcript.trim())
    }
}
