package com.gemmatoolkit.tools.see

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.StrokeCap
import com.gemmatoolkit.core.ui.BackArrowIcon
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gemmatoolkit.core.camera.ImagePrep
import com.gemmatoolkit.core.camera.ToolkitCameraCapture
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.input.LocalHardwareKeyBus
import com.gemmatoolkit.core.speech.SpeechService
import com.gemmatoolkit.core.speech.StreamingSentenceSpeaker
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "SeeTiming"
private const val SEE_MAX_IMAGE_DIM = 512

private val SEE_SYSTEM_PROMPT = """
You are See, an instant on-device visual reading and description assistant for blind and low-vision users.
Rules you must always follow:
- ONLY read visible text and describe what is clearly shown in the photo.
- Do NOT give navigation, walking, traffic, obstacle-avoidance, or safety advice. Never claim something is safe to eat, drink, take, cross, or touch.
- If text is blurry, cut off, dark, or ambiguous, say clearly that you are unsure.
- Respond in 1 to 2 very short, crisp spoken sentences. No markdown, no bullet points, no asterisks.
""".trimIndent()

private sealed interface SeePhase {
    data class WarmingUp(val status: String) : SeePhase
    data object ReadyCamera : SeePhase
    data class Error(val message: String) : SeePhase
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeeScreen(
    sharedEngine: LiteRtEngine,
    apiKeyStore: ApiKeyStore,
    cloudClient: GemmaCloudClient,
    speechService: SpeechService,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val keyBus = LocalHardwareKeyBus.current

    val hasApiKey = remember { apiKeyStore.hasKey() }

    var phase by remember {
        mutableStateOf<SeePhase>(
            if (hasApiKey || sharedEngine.isInitialized) SeePhase.ReadyCamera
            else SeePhase.WarmingUp("Warming up model…")
        )
    }

    var captureSignal by remember { mutableIntStateOf(0) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var currentQuestion by remember { mutableStateOf("") }
    var pendingQuestion by remember { mutableStateOf<String?>(null) }
    var answerText by remember { mutableStateOf("") }
    var metaLine by remember { mutableStateOf("") }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    // Warm up TTS immediately and load the on-device model BEFORE opening the camera.
    LaunchedEffect(Unit) {
        speechService.warmUpTts()
        if (!hasApiKey && !sharedEngine.isInitialized) {
            val spec = sharedEngine.currentSpec()
            val file = sharedEngine.currentModelFile()
            if (spec == null || file == null) {
                phase = SeePhase.Error("No on-device model downloaded and no API key saved.")
            } else {
                val init = sharedEngine.ensureInitialized(spec, file) { msg ->
                    phase = SeePhase.WarmingUp(msg)
                }
                phase = if (init.isSuccess) SeePhase.ReadyCamera
                else SeePhase.Error(init.exceptionOrNull()?.message ?: "Could not load model.")
            }
        }
    }

    // Intercept Volume Down to capture again while See is open.
    DisposableEffect(keyBus) {
        keyBus.interceptVolumeDown = true
        onDispose {
            keyBus.interceptVolumeDown = false
            activeJob?.cancel()
            speechService.stopSpeaking()
        }
    }

    LaunchedEffect(keyBus) {
        keyBus.volumeDown.collect {
            if (phase is SeePhase.ReadyCamera) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                pendingQuestion = null
                captureSignal++
            }
        }
    }

    val recognizer = remember(context) {
        speechService.createRecognizer(
            onListeningChanged = { listening = it },
            onResult = { spoken ->
                currentQuestion = spoken
                pendingQuestion = spoken
                captureSignal++
            },
            onError = { msg ->
                metaLine = msg
                speechService.speak(msg)
            }
        )
    }

    DisposableEffect(recognizer) {
        onDispose { runCatching { recognizer?.destroy() } }
    }

    fun startListening() {
        val sr = recognizer ?: run {
            metaLine = "Speech recognition isn't available on this device."
            return
        }
        speechService.stopSpeaking()
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        listening = true
        metaLine = "Listening for your question…"
        runCatching { sr.startListening(speechService.buildListenIntent("Ask about what you're looking at")) }
            .onFailure {
                listening = false
                metaLine = "Could not start microphone."
            }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening()
        else metaLine = "Microphone permission is needed to ask by voice."
    }

    fun requestSpokenQuestion() {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) startListening()
        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun analyzePhoto(rawFile: File) {
        val question = pendingQuestion?.takeIf { it.isNotBlank() }
            ?: "Read any visible text or briefly describe what is in front of the camera."
        pendingQuestion = null
        currentQuestion = question
        activeJob?.cancel()
        speechService.stopSpeaking()
        answerText = ""
        isAnalyzing = true
        metaLine = "Looking…"

        val startMs = SystemClock.elapsedRealtime()
        activeJob = scope.launch {
            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    ImagePrep.prepareForModel(
                        context = context,
                        sourcePath = rawFile.absolutePath,
                        outputName = "see_fast_input.jpg",
                        maxDim = SEE_MAX_IMAGE_DIM
                    )
                }
            }.getOrElse { err ->
                isAnalyzing = false
                val msg = err.message ?: "Could not prepare photo."
                answerText = msg
                speechService.speak(msg)
                return@launch
            }

            val userPrompt = "Question: $question\nKeep it very short (1-2 sentences). Read and describe only. Say if unsure."
            var ttfwMs: Long? = null
            var modeUsed = "on-device"
            var cloudFallbackNote: String? = null

            val apiKey = apiKeyStore.getKey()
            var succeeded = false

            if (!apiKey.isNullOrBlank()) {
                modeUsed = "cloud(${GemmaCloudClient.MODEL_ID})"
                val speaker = StreamingSentenceSpeaker(speechService) {
                    if (ttfwMs == null) {
                        ttfwMs = SystemClock.elapsedRealtime() - startMs
                        Log.i(TAG, "mode=$modeUsed ttfw_ms=$ttfwMs")
                    }
                }
                val cloudResult = cloudClient.streamWithImage(
                    apiKey = apiKey,
                    systemPrompt = SEE_SYSTEM_PROMPT,
                    userPrompt = userPrompt,
                    imageFile = prepared,
                    maxOutputTokens = 160,
                    temperature = 0.15
                ) { delta, acc ->
                    answerText = acc
                    speaker.append(delta)
                }
                if (cloudResult.isSuccess && cloudResult.getOrDefault("").isNotBlank()) {
                    speaker.finish()
                    succeeded = true
                    val totalMs = SystemClock.elapsedRealtime() - startMs
                    val first = ttfwMs ?: totalMs
                    Log.i(TAG, "mode=$modeUsed ttfw_ms=$first total_ms=$totalMs")
                    metaLine = "Cloud (${GemmaCloudClient.MODEL_ID}) · ${formatSeconds(first)} to first word"
                } else {
                    Log.w(TAG, "Cloud failed, falling back to on-device: ${cloudResult.exceptionOrNull()?.message}")
                    cloudFallbackNote = "Cloud unavailable — answered on-device."
                    speechService.stopSpeaking()
                    answerText = ""
                    ttfwMs = null
                }
            }

            if (!succeeded) {
                modeUsed = "on-device"
                val onDeviceStartMs = SystemClock.elapsedRealtime()
                val speaker = StreamingSentenceSpeaker(speechService) {
                    if (ttfwMs == null) {
                        ttfwMs = SystemClock.elapsedRealtime() - onDeviceStartMs
                        Log.i(TAG, "mode=$modeUsed ttfw_ms=$ttfwMs")
                    }
                }
                val localResult = sharedEngine.generateWithImage(
                    systemPrompt = SEE_SYSTEM_PROMPT,
                    userPrompt = userPrompt,
                    imageFile = prepared,
                    maxOutputTokens = 160,
                    temperature = 0.15,
                    onStatus = { status -> metaLine = status },
                    onDelta = { delta, acc ->
                        answerText = acc
                        speaker.append(delta)
                    }
                )
                localResult.onSuccess { text ->
                    speaker.finish()
                    val finalText = text.ifBlank { "I'm not sure what is in this photo." }
                    answerText = finalText
                    val totalMs = SystemClock.elapsedRealtime() - onDeviceStartMs
                    val first = ttfwMs ?: totalMs
                    Log.i(TAG, "mode=$modeUsed ttfw_ms=$first total_ms=$totalMs")
                    val prefix = cloudFallbackNote?.let { "$it · " }.orEmpty()
                    metaLine = "${prefix}On-device · ${formatSeconds(first)} to first word"
                }.onFailure { err ->
                    val msg = err.message ?: "Could not analyze photo."
                    answerText = msg
                    metaLine = cloudFallbackNote ?: "On-device failed."
                    speechService.speak(msg)
                }
            }
            isAnalyzing = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.headerBackground)
            .statusBarsPadding()
    ) {
        // M3 top app bar with back arrow icon
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = "See",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = {
                        activeJob?.cancel()
                        speechService.stopSpeaking()
                        onBack()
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

        // White 28dp sheet holding the instant camera + streamed spoken answer
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = tokens.sheetBackground,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            when (val current = phase) {
                is SeePhase.WarmingUp -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Preparing camera",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = current.status,
                            color = tokens.foreground,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                        Spacer(Modifier.height(20.dp))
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

                is SeePhase.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Unavailable",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = current.message,
                            color = tokens.foreground,
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }
                }

                SeePhase.ReadyCamera -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onLongPress = { requestSpokenQuestion() }
                                )
                            }
                            .semantics {
                                contentDescription = "See view. Press Volume Down to capture again. Press and hold anywhere to ask a spoken question."
                            }
                    ) {
                        // Top live camera strip — strictly clipped to its own rounded container
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.45f)
                                .padding(horizontal = 16.dp, vertical = 16.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clipToBounds()
                        ) {
                            ToolkitCameraCapture(
                                permissionTitle = "Camera needed",
                                permissionBody = "See automatically captures and describes what's in front of you. It does not give navigation or safety advice.",
                                captureLabel = "See camera",
                                autoCaptureOnce = true,
                                autoCaptureSettleMs = 450L,
                                captureSignal = captureSignal,
                                onCaptured = ::analyzePhoto
                            ) { _, _ ->
                                // No shutter button required: auto-captures on open, Volume Down retakes, hold asks.
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .clip(CircleShape)
                                        .background(tokens.foreground.copy(alpha = 0.65f))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (listening) "Listening…" else "Hold to ask · Vol ↓ to capture",
                                        color = tokens.sheetBackground,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                        // Bottom live answer panel
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.55f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp, vertical = 22.dp)
                        ) {
                            if (metaLine.isNotBlank()) {
                                Text(
                                    text = metaLine,
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            if (isAnalyzing && answerText.isBlank()) {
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
                                Spacer(Modifier.height(12.dp))
                            }
                            Text(
                                text = answerText.ifBlank {
                                    if (isAnalyzing) "Describing…" else "Point the camera at something."
                                },
                                color = tokens.foreground,
                                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp, lineHeight = 31.sp),
                                modifier = Modifier.semantics {
                                    liveRegion = LiveRegionMode.Polite
                                }
                            )
                            Spacer(Modifier.height(16.dp))
                            HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Reads and describes only. Not for navigation or safety.",
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatSeconds(ms: Long): String =
    String.format(java.util.Locale.US, "%.2fs", ms / 1000.0)
