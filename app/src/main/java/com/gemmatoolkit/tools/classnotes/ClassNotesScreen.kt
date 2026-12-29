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
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gemmatoolkit.core.theme.ToolkitThemeAccess

@Composable
fun ClassNotesScreen(
    session: ClassNotesSession,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val state by session.state.collectAsStateWithLifecycle()

    var showTranscript by remember { mutableStateOf(false) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        ClassNotesRecordingService.start(context)
    }

    fun startRecording() {
        permissionMessage = null
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsNotif) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            ClassNotesRecordingService.start(context)
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecording()
        else permissionMessage = "Microphone permission is needed to record class notes."
    }

    fun toggleRecording() {
        if (state.isRecording) {
            ClassNotesRecordingService.stop(context)
        } else {
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (hasMic) startRecording()
            else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val activeNoteText = if (showTranscript || state.summary.isBlank()) state.transcript else state.summary

    fun copyNotes() {
        val text = buildShareText(state)
        if (text.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Class notes", text))
        permissionMessage = "Copied to clipboard."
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 24.dp)
        ) {
            TextButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Back to tools" }
            ) {
                Text("Back", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
            }
            Text(
                text = "Class notes",
                color = tokens.foreground,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .semantics { heading() }
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = tokens.sheetBackground,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Teacher permission reminder + timer section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                ) {
                    Text(
                        text = "Get your teacher's permission before recording. Audio stays on this phone.",
                        color = tokens.muted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = formatTimer(state.elapsedSeconds),
                        color = tokens.foreground,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = MaterialTheme.typography.displaySmall.fontSize * 1.6f,
                            lineHeight = MaterialTheme.typography.displaySmall.lineHeight * 1.6f
                        ),
                        modifier = Modifier.semantics { heading() }
                    )
                    if (state.statusMessage.isNotBlank() || permissionMessage != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = permissionMessage ?: state.statusMessage,
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (state.isTranscribing || state.isSummarizing) {
                        Spacer(Modifier.height(12.dp))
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

                HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                // Transcript / summary toggle when summary exists
                if (state.summary.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        TextButton(
                            onClick = { showTranscript = false },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = "Summary",
                                color = if (!showTranscript) tokens.foreground else tokens.muted,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        TextButton(
                            onClick = { showTranscript = true },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = "Transcript",
                                color = if (showTranscript) tokens.foreground else tokens.muted,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                }

                // Editable transcript / summary body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                ) {
                    if (activeNoteText.isBlank() && !state.isRecording && !state.isTranscribing && !state.isSummarizing) {
                        Text(
                            text = "Tap Record to start capturing. Audio is saved in 25-second chunks and works with the screen off.",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    } else {
                        OutlinedTextField(
                            value = activeNoteText,
                            onValueChange = { updated ->
                                if (showTranscript || state.summary.isBlank()) {
                                    session.setTranscript(updated)
                                } else {
                                    session.setSummary(updated)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (showTranscript || state.summary.isBlank()) "Live transcript" else "Summary") },
                            minLines = 6,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = tokens.foreground,
                                unfocusedBorderColor = tokens.hairline,
                                focusedLabelColor = tokens.foreground,
                                cursorColor = tokens.accent
                            )
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                // Actions: one Record/Stop pill button + Copy / Share
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = ::toggleRecording,
                        enabled = !state.isSummarizing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp),
                        shape = CircleShape,
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isRecording) tokens.foreground else tokens.accent,
                            contentColor = if (state.isRecording) tokens.sheetBackground else tokens.onAccent
                        )
                    ) {
                        Text(
                            text = when {
                                state.isSummarizing -> "Summarizing…"
                                state.isRecording -> "Stop recording"
                                else -> "Record"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    if (state.transcript.isNotBlank() || state.summary.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            TextButton(
                                onClick = ::copyNotes,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Copy", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                            TextButton(
                                onClick = ::shareNotes,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Share", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimer(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return "%02d:%02d".format(m, s)
}

private fun buildShareText(state: ClassNotesState): String = buildString {
    if (state.summary.isNotBlank()) {
        append(state.summary.trim())
    }
    if (state.transcript.isNotBlank()) {
        if (isNotEmpty()) append("\n\n---\n\nTranscript\n")
        append(state.transcript.trim())
    }
}
