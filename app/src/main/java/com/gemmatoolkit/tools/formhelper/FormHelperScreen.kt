package com.gemmatoolkit.tools.formhelper

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import com.gemmatoolkit.core.ui.BackArrowIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gemmatoolkit.core.camera.ImagePrep
import com.gemmatoolkit.core.camera.ToolkitCameraCapture
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.speech.SpeechService
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

private val FORM_SYSTEM_PROMPT = """
You are Form helper, an assistant that reads a photo of a paper form and explains each field in plain everyday language.
Respond ONLY with a valid JSON array (no markdown fences, no extra text):
[
  {"label": "Full Name", "explanation": "Write your legal first and last name as shown on your ID."},
  {"label": "Date of Birth", "explanation": "Write the day, month, and year you were born."}
]
Rules:
- List fields from top to bottom.
- Keep each explanation to one short, clear sentence.
- If a field is blurry or unreadable, label it honestly and note that you are unsure.
""".trimIndent()

data class FormFieldItem(
    val label: String,
    val explanation: String,
    val answer: String = ""
)

private sealed interface FormUiState {
    data object Camera : FormUiState
    data class Scanning(val status: String, val partial: String) : FormUiState
    data class FieldList(val fields: List<FormFieldItem>) : FormUiState
    data class AnswerField(val fields: List<FormFieldItem>, val index: Int) : FormUiState
    data class Error(val message: String) : FormUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormHelperScreen(
    sharedEngine: LiteRtEngine,
    speechService: SpeechService,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var uiState by remember { mutableStateOf<FormUiState>(FormUiState.Camera) }
    var listening by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var pendingFieldIndex by remember { mutableIntStateOf(-1) }

    val recognizer = remember(context) {
        speechService.createRecognizer(
            onListeningChanged = { listening = it },
            onResult = { spoken ->
                voiceError = null
                val current = uiState
                if (current is FormUiState.AnswerField) {
                    val updated = current.fields.toMutableList()
                    updated[current.index] = updated[current.index].copy(answer = spoken)
                    uiState = current.copy(fields = updated)
                    speechService.speak("Saved: $spoken")
                }
            },
            onError = { msg -> voiceError = msg }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            activeJob?.cancel()
            speechService.stopSpeaking()
            runCatching { recognizer?.destroy() }
        }
    }

    fun startVoiceAnswer(index: Int) {
        val sr = recognizer ?: run {
            voiceError = "Speech recognition isn't available on this device."
            return
        }
        speechService.stopSpeaking()
        voiceError = null
        pendingFieldIndex = index
        listening = true
        runCatching { sr.startListening(speechService.buildListenIntent("Speak your answer")) }
            .onFailure {
                listening = false
                voiceError = "Could not start microphone."
            }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingFieldIndex >= 0) startVoiceAnswer(pendingFieldIndex)
        else voiceError = "Microphone permission is needed to answer by voice."
    }

    fun requestVoiceAnswer(index: Int) {
        pendingFieldIndex = index
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) startVoiceAnswer(index)
        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun analyzeForm(rawFile: File) {
        activeJob?.cancel()
        uiState = FormUiState.Scanning("Preparing form photo…", "")

        activeJob = scope.launch {
            val prepared = withContext(Dispatchers.IO) {
                runCatching { ImagePrep.prepareForModel(context, rawFile.absolutePath, "form_input.jpg", 1024) }
            }.getOrElse { err ->
                uiState = FormUiState.Error(err.message ?: "Could not decode photo.")
                return@launch
            }

            val result = sharedEngine.generateWithImage(
                systemPrompt = FORM_SYSTEM_PROMPT,
                userPrompt = "List every field in this form from top to bottom with a plain-language one-sentence explanation. Return ONLY a valid JSON array.",
                imageFile = prepared,
                maxOutputTokens = 640,
                temperature = 0.1,
                onStatus = { status ->
                    val cur = uiState
                    if (cur is FormUiState.Scanning) uiState = cur.copy(status = status)
                },
                onStreamChunk = { partial ->
                    val cur = uiState
                    if (cur is FormUiState.Scanning) uiState = cur.copy(partial = partial)
                }
            )

            result.onSuccess { raw ->
                val fields = parseFormFields(raw)
                if (fields.isEmpty()) {
                    uiState = FormUiState.Error("Couldn't detect clear form fields. Try retaking with brighter light and flat paper.")
                } else {
                    uiState = FormUiState.FieldList(fields)
                }
            }.onFailure { err ->
                uiState = FormUiState.Error(err.message ?: "Could not read form on this device.")
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    runCatching { ImagePrep.copyUriToCache(context, uri) }
                }
                copied.onSuccess { file -> analyzeForm(file) }
            }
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
                    text = "Form helper",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        val cur = uiState
                        if (cur is FormUiState.AnswerField) {
                            speechService.stopSpeaking()
                            uiState = FormUiState.FieldList(cur.fields)
                        } else {
                            activeJob?.cancel()
                            speechService.stopSpeaking()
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
            when (val state = uiState) {
                FormUiState.Camera -> {
                    ToolkitCameraCapture(
                        permissionTitle = "Camera needed",
                        permissionBody = "Form helper reads a photo of your form on-device, explains each field, and lets you answer by voice.",
                        captureLabel = "Form camera",
                        onCaptured = ::analyzeForm,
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
                                Text("Scan form", style = MaterialTheme.typography.labelLarge)
                            }
                            TextButton(
                                onClick = { galleryLauncher.launch("image/*") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    "Choose photo",
                                    color = tokens.sheetBackground,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }

                is FormUiState.Scanning -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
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
                            if (state.partial.isNotBlank()) {
                                Spacer(Modifier.height(20.dp))
                                Text(
                                    text = state.partial.takeLast(180),
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(
                                onClick = {
                                    activeJob?.cancel()
                                    uiState = FormUiState.Camera
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Cancel", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                is FormUiState.FieldList -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            item { Spacer(Modifier.height(8.dp)) }
                            itemsIndexed(state.fields) { idx, field ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 84.dp)
                                        .clickable(role = Role.Button) {
                                            voiceError = null
                                            uiState = FormUiState.AnswerField(state.fields, idx)
                                            speechService.speak("${field.label}. ${field.explanation}")
                                        }
                                        .padding(horizontal = 24.dp, vertical = 20.dp)
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = buildString {
                                                append("${field.label}. ${field.explanation}")
                                                if (field.answer.isNotBlank()) append(" Answer: ${field.answer}.")
                                            }
                                        }
                                ) {
                                    Text(
                                        text = if (field.answer.isNotBlank()) "Answered · ${field.answer}" else field.explanation,
                                        color = if (field.answer.isNotBlank()) tokens.foreground else tokens.muted,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = field.label,
                                        color = tokens.foreground,
                                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 26.sp, lineHeight = 32.sp)
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            TextButton(
                                onClick = { uiState = FormUiState.Camera },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Scan another form", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                is FormUiState.AnswerField -> {
                    val field = state.fields[state.index]
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Field ${state.index + 1} of ${state.fields.size}",
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = field.label,
                                color = tokens.foreground,
                                style = MaterialTheme.typography.displaySmall,
                                modifier = Modifier.semantics { heading() }
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = field.explanation,
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(Modifier.height(24.dp))
                            OutlinedTextField(
                                value = field.answer,
                                onValueChange = { text ->
                                    val updated = state.fields.toMutableList()
                                    updated[state.index] = field.copy(answer = text)
                                    uiState = state.copy(fields = updated)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Your answer") },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = tokens.foreground,
                                    unfocusedBorderColor = tokens.hairline,
                                    focusedLabelColor = tokens.foreground,
                                    cursorColor = tokens.accent
                                )
                            )
                            if (voiceError != null) {
                                Spacer(Modifier.height(10.dp))
                                Text(voiceError.orEmpty(), color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        // Strictly 3 buttons max
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Button(
                                onClick = { requestVoiceAnswer(state.index) },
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
                                Text(
                                    if (listening) "Listening…" else "Answer by voice",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            TextButton(
                                onClick = {
                                    val next = state.index + 1
                                    if (next < state.fields.size) {
                                        val nextField = state.fields[next]
                                        uiState = FormUiState.AnswerField(state.fields, next)
                                        speechService.speak("${nextField.label}. ${nextField.explanation}")
                                    } else {
                                        uiState = FormUiState.FieldList(state.fields)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    if (state.index + 1 < state.fields.size) "Next field" else "Done",
                                    color = tokens.foreground,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }

                is FormUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Couldn't read form", color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            Text(state.message, color = tokens.foreground, style = MaterialTheme.typography.headlineMedium)
                        }
                        Button(
                            onClick = { uiState = FormUiState.Camera },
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
}

private fun parseFormFields(raw: String): List<FormFieldItem> {
    val start = raw.indexOf('[')
    val end = raw.lastIndexOf(']')
    if (start >= 0 && end > start) {
        val json = runCatching { JSONArray(raw.substring(start, end + 1)) }.getOrNull()
        if (json != null) {
            val out = mutableListOf<FormFieldItem>()
            for (i in 0 until json.length()) {
                val obj = json.optJSONObject(i) ?: continue
                val label = obj.optString("label", "").trim()
                val explanation = obj.optString("explanation", "").trim()
                if (label.isNotEmpty()) {
                    out.add(FormFieldItem(label = label, explanation = explanation.ifBlank { "Fill in this field." }))
                }
            }
            if (out.isNotEmpty()) return out
        }
    }
    return emptyList()
}
