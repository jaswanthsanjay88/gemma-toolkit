package com.gemmatoolkit.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.theme.rememberReducedMotion
import com.gemmatoolkit.core.tool.GemmaTool

private val HomeSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun HomeScreen(
    tools: List<GemmaTool>,
    activeModelLabel: String,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenTool: (GemmaTool) -> Unit,
    onOpenModelSetup: () -> Unit,
    onVoiceMatch: (String) -> GemmaTool?
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()

    var listening by remember { mutableStateOf(false) }
    var voiceMessage by remember { mutableStateOf<String?>(null) }

    val recognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else null
    }

    DisposableEffect(recognizer) {
        onDispose {
            runCatching { recognizer?.destroy() }
        }
    }

    fun startListening() {
        val sr = recognizer ?: run {
            voiceMessage = "Speech recognition isn't available on this device."
            return
        }
        voiceMessage = null
        listening = true
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false }
            override fun onError(error: Int) {
                listening = false
                voiceMessage = "Didn't catch that. Try again."
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val matchedTool = matches.firstNotNullOfOrNull { onVoiceMatch(it) }
                if (matchedTool != null) {
                    voiceMessage = null
                    onOpenTool(matchedTool)
                } else {
                    val heard = matches.firstOrNull().orEmpty()
                    voiceMessage = if (heard.isNotBlank()) "No tool matched \"$heard\"." else "No tool matched."
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a tool name")
        }
        runCatching { sr.startListening(intent) }.onFailure {
            listening = false
            voiceMessage = "Could not start voice input."
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening()
        else voiceMessage = "Microphone permission is needed for voice launch."
    }

    fun onVoiceButtonTap() {
        if (listening) {
            runCatching { recognizer?.stopListening() }
            listening = false
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) startListening()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.headerBackground)
            .statusBarsPadding()
    ) {
        // Neutral light grey header: small centred title + mic glyph aligned to 24dp right margin
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(start = 24.dp, end = 10.dp)
        ) {
            Text(
                text = "Tools",
                color = tokens.foreground,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clickable(role = Role.Button, onClick = onOpenModelSetup)
                    .padding(horizontal = 12.dp, vertical = 14.dp)
                    .semantics {
                        heading()
                        contentDescription = "Tools. Active model: $activeModelLabel. Double tap to manage model."
                    }
            )

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(48.dp)
                    .clickable(role = Role.Button, onClick = ::onVoiceButtonTap)
                    .semantics {
                        contentDescription = if (listening) "Stop listening for tool name" else "Open tool by voice"
                    },
                contentAlignment = Alignment.Center
            ) {
                MicGlyph(
                    color = if (listening) tokens.accent else tokens.foreground,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        // White sheet with 28dp top corners holding the city-list style tool rows
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = HomeSheetShape,
            color = tokens.sheetBackground,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                if (listening || voiceMessage != null) {
                    Text(
                        text = if (listening) "Listening… say RedPen, See, or Form helper." else voiceMessage.orEmpty(),
                        color = if (listening) tokens.foreground else tokens.muted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                    )
                    HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                }

                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    item { Spacer(Modifier.height(8.dp)) }
                    itemsIndexed(tools, key = { _, tool -> tool.id }) { _, tool ->
                        val rowModifier = with(sharedTransitionScope) {
                            if (reducedMotion) Modifier
                            else Modifier.sharedBounds(
                                sharedContentState = rememberSharedContentState(key = "tool-container-${tool.id}"),
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        }
                        Column(
                            modifier = rowModifier
                                .fillMaxWidth()
                                .background(tokens.sheetBackground)
                                .heightIn(min = 88.dp)
                                .clickable(role = Role.Button) { onOpenTool(tool) }
                                .padding(horizontal = 24.dp, vertical = 22.dp)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "${tool.title}. ${tool.subtitle}."
                                }
                        ) {
                            Text(
                                text = tool.subtitle,
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tool.title,
                                color = tokens.foreground,
                                style = MaterialTheme.typography.displaySmall
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                    }
                }
            }
        }
    }
}

@Composable
private fun MicGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        val cx = size.width / 2f
        val capsuleW = size.width * 0.36f
        val capsuleH = size.height * 0.48f
        drawRoundRect(
            color = color,
            topLeft = Offset(cx - capsuleW / 2f, size.height * 0.1f),
            size = Size(capsuleW, capsuleH),
            cornerRadius = CornerRadius(capsuleW / 2f, capsuleW / 2f),
            style = stroke
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - size.width * 0.3f, size.height * 0.25f),
            size = Size(size.width * 0.6f, size.height * 0.46f),
            style = stroke
        )
        drawLine(
            color = color,
            start = Offset(cx, size.height * 0.71f),
            end = Offset(cx, size.height * 0.9f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
    }
}
