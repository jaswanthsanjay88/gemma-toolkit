package com.gemmatoolkit.tools.see

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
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
import java.io.File

private val SEE_SYSTEM_PROMPT = """
You are See, an on-device visual reading and description assistant for blind and low-vision users.
Rules you must always follow:
- ONLY read visible text and describe what is clearly shown in the photo.
- Do NOT give navigation, walking, traffic, obstacle-avoidance, or safety advice. Never claim something is safe to eat, drink, take, cross, or touch.
- If text is blurry, cut off, dark, or ambiguous, say clearly that you are unsure and suggest retaking the photo.
- Answer concisely in 1 to 3 plain spoken sentences. Do not use markdown, bullet lists, or asterisks.
""".trimIndent()

private sealed interface SeeUiState {
    data object Camera : SeeUiState
    data class Captured(val rawFile: File, val question: String) : SeeUiState
    data class Thinking(val rawFile: File, val question: String, val status: String, val partial: String) : SeeUiState
    data class Answer(val rawFile: File, val question: String, val answer: String, val isError: Boolean = false) : SeeUiState
}

@Composable
fun SeeScreen(
    sharedEngine: LiteRtEngine,
    speechService: SpeechService,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var uiState by remember { mutableStateOf<SeeUiState>(SeeUiState.Camera) }
    var listening by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var pendingListenFile by remember { mutableStateOf<File?>(null) }

    val recognizer = remember(context) {
        speechService.createRecognizer(
            onListeningChanged = { listening = it },
            onResult = { spoken ->
                voiceError = null
                val targetFile = pendingListenFile ?: when (val s = uiState) {
                    is SeeUiState.Captured -> s.rawFile
                    is SeeUiState.Answer -> s.rawFile
                    else -> null
                }
                if (targetFile != null) {
                    uiState = SeeUiState.Captured(targetFile, spoken)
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

    fun startListeningForQuestion(file: File) {
        val sr = recognizer ?: run {
            voiceError = "Speech recognition isn't available on this device."
            return
        }
        speechService.stopSpeaking()
        voiceError = null
        pendingListenFile = file
        listening = true
        runCatching { sr.startListening(speechService.buildListenIntent("Ask what you want to know")) }
            .onFailure {
                listening = false
                voiceError = "Could not start microphone."
            }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val file = pendingListenFile
        if (granted && file != null) startListeningForQuestion(file)
        else voiceError = "Microphone permission is needed to ask by voice."
    }

    fun requestAskByVoice(file: File) {
        pendingListenFile = file
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) startListeningForQuestion(file)
        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun runQuery(rawFile: File, question: String) {
        activeJob?.cancel()
        speechService.stopSpeaking()
        val finalQuestion = question.ifBlank { "Read any visible text and briefly describe what is in front of the camera." }
        uiState = SeeUiState.Thinking(rawFile, finalQuestion, "Preparing photo…", "")

        activeJob = scope.launch {
            val prepared = withContext(Dispatchers.IO) {
                runCatching { ImagePrep.prepareForModel(context, rawFile.absolutePath, "see_input.jpg", 1024) }
            }.getOrElse { err ->
                val msg = err.message ?: "Could not read photo."
                uiState = SeeUiState.Answer(rawFile, finalQuestion, msg, isError = true)
                speechService.speak(msg)
                return@launch
            }

            val result = sharedEngine.generateWithImage(
                systemPrompt = SEE_SYSTEM_PROMPT,
                userPrompt = "User question: $finalQuestion\nReminder: Read and describe only. Do not give navigation or safety advice. Say if you are unsure.",
                imageFile = prepared,
                maxOutputTokens = 320,
                temperature = 0.15,
                onStatus = { status ->
                    val current = uiState
                    if (current is SeeUiState.Thinking) {
                        uiState = current.copy(status = status)
                    }
                },
                onStreamChunk = { partial ->
                    val current = uiState
                    if (current is SeeUiState.Thinking) {
                        uiState = current.copy(partial = partial)
                    }
                }
            )

            result.onSuccess { answer ->
                val clean = answer.ifBlank { "I'm not sure what is in this photo. Try retaking with clearer light." }
                uiState = SeeUiState.Answer(rawFile, finalQuestion, clean)
                speechService.speak(clean)
            }.onFailure { err ->
                val msg = err.message ?: "Could not analyze photo on this device."
                uiState = SeeUiState.Answer(rawFile, finalQuestion, msg, isError = true)
                speechService.speak(msg)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.headerBackground)
            .statusBarsPadding()
    ) {
        // Minimal editorial header with back + centred title
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 8.dp)
        ) {
            TextButton(
                onClick = {
                    activeJob?.cancel()
                    speechService.stopSpeaking()
                    onBack()
                },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Back to tools" }
            ) {
                Text("Back", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
            }
            Text(
                text = "See",
                color = tokens.foreground,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .semantics { heading() }
            )
        }

        // White 28dp sheet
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
                SeeUiState.Camera -> {
                    ToolkitCameraCapture(
                        permissionTitle = "Camera needed",
                        permissionBody = "See uses your camera on-device to read text and describe objects aloud. It does not provide navigation or safety guidance.",
                        captureLabel = "See camera",
                        onCaptured = { file ->
                            uiState = SeeUiState.Captured(file, "")
                            speechService.speak("Photo taken. Tap Ask to speak a question, or tap Describe.")
                        }
                    ) { takePhoto, isCapturing ->
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Reads and describes only. Not for navigation or safety.",
                                color = tokens.sheetBackground,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(tokens.foreground.copy(alpha = 0.72f))
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = takePhoto,
                                enabled = !isCapturing,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp),
                                shape = CircleShape,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.accent,
                                    contentColor = tokens.onAccent
                                )
                            ) {
                                Text("Take photo", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                is SeeUiState.Captured -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Question",
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = when {
                                    listening -> "Listening…"
                                    state.question.isNotBlank() -> state.question
                                    else -> "What would you like to know?"
                                },
                                color = tokens.foreground,
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp, lineHeight = 36.sp),
                                modifier = Modifier.semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Polite
                                }
                            )
                            if (voiceError != null) {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = voiceError.orEmpty(),
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }

                        // Strictly 3 buttons max
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Button(
                                onClick = { runQuery(state.rawFile, state.question) },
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
                                    if (state.question.isBlank()) "Describe" else "Answer",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            TextButton(
                                onClick = { requestAskByVoice(state.rawFile) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    if (listening) "Listening…" else "Ask by voice",
                                    color = tokens.foreground,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            TextButton(
                                onClick = { uiState = SeeUiState.Camera },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Retake", color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                is SeeUiState.Thinking -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = state.status,
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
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
                                Spacer(Modifier.height(24.dp))
                                Text(
                                    text = state.partial,
                                    color = tokens.foreground,
                                    style = MaterialTheme.typography.headlineMedium
                                )
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(
                                onClick = {
                                    activeJob?.cancel()
                                    uiState = SeeUiState.Captured(state.rawFile, state.question)
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Cancel", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                is SeeUiState.Answer -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp, vertical = 32.dp)
                        ) {
                            Text(
                                text = state.question,
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = state.answer,
                                color = tokens.foreground,
                                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 36.sp),
                                modifier = Modifier.semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Assertive
                                }
                            )
                            Spacer(Modifier.height(20.dp))
                            HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "Reads and describes only. Verify important details directly.",
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        // Strictly 3 buttons max
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Button(
                                onClick = { speechService.speak(state.answer) },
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
                                Text("Read aloud", style = MaterialTheme.typography.labelLarge)
                            }
                            TextButton(
                                onClick = { requestAskByVoice(state.rawFile) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Ask another question", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                            TextButton(
                                onClick = {
                                    speechService.stopSpeaking()
                                    uiState = SeeUiState.Camera
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("New photo", color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
