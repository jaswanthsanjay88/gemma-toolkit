package com.gemmatoolkit.tools.scamcheck

import android.content.Context
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gemmatoolkit.core.camera.ImagePrep
import com.gemmatoolkit.core.camera.ToolkitCameraCapture
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.ui.BackArrowIcon
import com.gemmatoolkit.core.ui.CheckIcon
import com.gemmatoolkit.core.ui.CrossIcon
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

private val SCAM_SYSTEM_PROMPT = """
You are Scam check, an offline message safety assistant.
Analyze the user's message text and explain briefly:
1. Why it looks suspicious or what to double-check.
2. One clear safe next step.
Rules:
- NEVER say a message is "100% safe" or "guaranteed legitimate".
- Remind users never to share OTPs, UPI PINs, or click unknown links.
- Keep your reply to 2 to 3 short plain sentences. No markdown or bullet lists.
""".trimIndent()

private sealed interface ScamUiState {
    data object Input : ScamUiState
    data object Camera : ScamUiState
    data class Result(
        val messageText: String,
        val report: ScamReport,
        val aiSummary: String,
        val aiStatus: String,
        val aiBusy: Boolean
    ) : ScamUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScamCheckScreen(
    sharedEngine: LiteRtEngine,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var inputText by remember { mutableStateOf("") }
    var ocrBusy by remember { mutableStateOf(false) }
    var inputHint by remember { mutableStateOf<String?>(null) }
    var uiState by remember { mutableStateOf<ScamUiState>(ScamUiState.Input) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { activeJob?.cancel() }
    }

    fun runCheck(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) {
            inputHint = "Paste a message or pick a screenshot first."
            return
        }
        inputHint = null
        activeJob?.cancel()
        val report = ScamHeuristics.analyze(text)
        val hasLocalModel = sharedEngine.currentModelFile() != null

        uiState = ScamUiState.Result(
            messageText = text,
            report = report,
            aiSummary = "",
            aiStatus = if (hasLocalModel) {
                "Asking on-device Gemma 4…"
            } else {
                "Offline rule check only (no local model downloaded)."
            },
            aiBusy = hasLocalModel
        )

        if (!hasLocalModel) return

        val modelLabel = sharedEngine.currentSpec()?.displayName ?: "Gemma 4"
        activeJob = scope.launch {
            val prompt = buildString {
                append("Message to check:\n").append(text.take(1500)).append("\n\n")
                append("Local rule flags: ")
                if (report.findings.isEmpty()) append("none")
                else append(report.findings.joinToString("; ") { it.title })
                append("\nExplain briefly in 2-3 sentences what to watch out for and what to do next.")
            }
            val result = sharedEngine.generateText(
                systemPrompt = SCAM_SYSTEM_PROMPT,
                userPrompt = prompt,
                maxOutputTokens = 160,
                temperature = 0.1,
                onStatus = { status ->
                    val cur = uiState
                    if (cur is ScamUiState.Result) uiState = cur.copy(aiStatus = status)
                },
                onStreamChunk = { partial ->
                    val cur = uiState
                    if (cur is ScamUiState.Result) uiState = cur.copy(aiSummary = partial)
                }
            )
            val cur = uiState
            if (cur is ScamUiState.Result) {
                result.onSuccess { summary ->
                    uiState = cur.copy(
                        aiSummary = summary,
                        aiStatus = "Checked on-device · $modelLabel",
                        aiBusy = false
                    )
                }.onFailure { err ->
                    uiState = cur.copy(
                        aiStatus = err.message ?: "Offline rule check shown (local AI unavailable).",
                        aiBusy = false
                    )
                }
            }
        }
    }

    fun extractTextFromPhoto(file: File) {
        ocrBusy = true
        inputHint = "Reading text on this phone…"
        uiState = ScamUiState.Input
        scope.launch {
            val extracted = recognizeTextOffline(context, file)
            ocrBusy = false
            if (extracted.isNullOrBlank()) {
                inputHint = "No clear text found in that image. Try a sharper screenshot or paste the text."
            } else {
                inputText = extracted
                inputHint = "Text extracted on-device. Review and tap Check message."
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    runCatching { ImagePrep.copyUriToCache(context, uri) }
                }
                copied.onSuccess { extractTextFromPhoto(it) }
                    .onFailure { inputHint = "Could not open image." }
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
                    text = "Scam check",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        when (uiState) {
                            ScamUiState.Input -> onBack()
                            ScamUiState.Camera -> uiState = ScamUiState.Input
                            is ScamUiState.Result -> {
                                activeJob?.cancel()
                                uiState = ScamUiState.Input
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
                ScamUiState.Input -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Checked on this phone only. Nothing is sent to the cloud.",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )

                        OutlinedTextField(
                            value = inputText,
                            onValueChange = {
                                inputText = it
                                inputHint = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp),
                            label = { Text("Paste SMS, chat, or link") },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = tokens.foreground,
                                unfocusedBorderColor = tokens.hairline,
                                focusedLabelColor = tokens.foreground,
                                cursorColor = tokens.accent
                            )
                        )

                        if (ocrBusy) {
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

                        if (inputHint != null) {
                            Text(
                                text = inputHint.orEmpty(),
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Button(
                            onClick = { runCheck(inputText) },
                            enabled = !ocrBusy,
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
                            Text("Check message", style = MaterialTheme.typography.labelLarge)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = { galleryLauncher.launch("image/*") },
                                enabled = !ocrBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Pick screenshot", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                            TextButton(
                                onClick = { uiState = ScamUiState.Camera },
                                enabled = !ocrBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Take photo", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                ScamUiState.Camera -> {
                    ToolkitCameraCapture(
                        permissionTitle = "Camera needed",
                        permissionBody = "Scam check reads suspicious message text from a photo on-device. Nothing is uploaded.",
                        captureLabel = "Scam check camera",
                        onCaptured = ::extractTextFromPhoto,
                        onChooseGallery = { galleryLauncher.launch("image/*") }
                    ) { takePhoto, isCapturing ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 28.dp)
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
                                Text("Capture text", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                is ScamUiState.Result -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Verdict banner (icon + text — never color alone)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = tokens.itemContainer,
                            tonalElevation = 0.dp,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                when (state.report.level) {
                                    ScamRiskLevel.LIKELY_SCAM ->
                                        CrossIcon(tint = tokens.foreground, modifier = Modifier.size(26.dp))
                                    ScamRiskLevel.CAUTION ->
                                        Text(
                                            text = "!",
                                            color = tokens.foreground,
                                            style = MaterialTheme.typography.displaySmall
                                        )
                                    ScamRiskLevel.LOW ->
                                        CheckIcon(tint = tokens.foreground, modifier = Modifier.size(26.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "On-device result",
                                        color = tokens.muted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = state.report.level.label,
                                        color = tokens.foreground,
                                        style = MaterialTheme.typography.headlineMedium
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = state.report.safeNextStep,
                                        color = tokens.muted,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }

                        if (state.report.findings.isNotEmpty()) {
                            Text(
                                text = "Red flags found (${state.report.findings.size})",
                                color = tokens.muted,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.semantics { heading() }
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = tokens.itemContainer,
                                tonalElevation = 0.dp
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    state.report.findings.forEachIndexed { idx, finding ->
                                        if (idx > 0) {
                                            HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp)
                                        ) {
                                            Text(
                                                text = finding.title,
                                                color = tokens.foreground,
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = finding.detail,
                                                color = tokens.muted,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = state.aiStatus,
                            color = tokens.muted,
                            style = MaterialTheme.typography.labelSmall
                        )
                        if (state.aiBusy) {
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
                        if (state.aiSummary.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = tokens.itemContainer,
                                tonalElevation = 0.dp
                            ) {
                                Text(
                                    text = state.aiSummary,
                                    color = tokens.foreground,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = {
                                activeJob?.cancel()
                                uiState = ScamUiState.Input
                            },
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
                            Text("Check another message", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

private suspend fun recognizeTextOffline(context: Context, file: File): String? {
    val prepared = withContext(Dispatchers.IO) {
        runCatching { ImagePrep.prepareForModel(context, file.absolutePath, "scam_ocr.jpg", 1280) }.getOrNull()
    } ?: return null
    val bitmap = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(prepared.absolutePath) }.getOrNull()
    } ?: return null

    return suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val input = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(input)
            .addOnSuccessListener { result ->
                recognizer.close()
                bitmap.recycle()
                if (cont.isActive) cont.resume(result.text.trim())
            }
            .addOnFailureListener {
                recognizer.close()
                bitmap.recycle()
                if (cont.isActive) cont.resume(null)
            }
    }
}
