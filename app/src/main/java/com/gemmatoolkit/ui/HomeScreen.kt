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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.theme.rememberReducedMotion
import com.gemmatoolkit.core.tool.GemmaTool
import com.gemmatoolkit.core.ui.MicIcon
import com.gemmatoolkit.core.ui.SettingsGearIcon

private val HomeSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val ToolListShape = RoundedCornerShape(20.dp)
private val ToolGridShape = RoundedCornerShape(24.dp)

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    tools: List<GemmaTool>,
    useCloudEngine: Boolean,
    isGridView: Boolean = false,
    onSelectOnDevice: () -> Unit,
    onSelectCloud: () -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenTool: (GemmaTool) -> Unit,
    onOpenSettings: () -> Unit,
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
        onDispose { runCatching { recognizer?.destroy() } }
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
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = "Tools",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
            },
            actions = {
                IconButton(
                    onClick = ::onVoiceButtonTap,
                    modifier = Modifier.semantics {
                        contentDescription = if (listening) "Stop listening for tool name" else "Open tool by voice"
                    }
                ) {
                    MicIcon(
                        tint = if (listening) tokens.accent else tokens.foreground,
                        modifier = Modifier.size(21.dp)
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.semantics { contentDescription = "Settings" }
                ) {
                    SettingsGearIcon(
                        tint = tokens.foreground,
                        modifier = Modifier.size(21.dp)
                    )
                }
            },
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                containerColor = tokens.headerBackground,
                titleContentColor = tokens.foreground,
                actionIconContentColor = tokens.foreground
            )
        )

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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EngineSwitchChip(
                        useCloud = useCloudEngine,
                        onSelectOnDevice = onSelectOnDevice,
                        onSelectCloud = onSelectCloud
                    )
                    Text(
                        text = if (useCloudEngine) "Cloud · See & Notices" else "On-device",
                        color = tokens.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                if (listening || voiceMessage != null) {
                    Text(
                        text = if (listening) "Listening… say a tool name." else voiceMessage.orEmpty(),
                        color = if (listening) tokens.foreground else tokens.muted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )
                }

                AnimatedContent(
                    targetState = isGridView,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (fadeIn(tween(240)) + scaleIn(
                                initialScale = 0.96f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioLowBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )) togetherWith (fadeOut(tween(150)) + scaleOut(targetScale = 0.96f))
                        }
                    },
                    modifier = Modifier.weight(1f),
                    label = "homeLayoutMode"
                ) { grid ->
                    if (grid) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(tools, key = { it.id }) { tool ->
                                val transformModifier = with(sharedTransitionScope) {
                                    if (reducedMotion) Modifier
                                    else Modifier.sharedBounds(
                                        sharedContentState = rememberSharedContentState(key = "tool-container-${tool.id}"),
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        clipInOverlayDuringTransition = OverlayClip(ToolGridShape),
                                        resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
                                    )
                                }
                                Surface(
                                    modifier = transformModifier
                                        .fillMaxWidth()
                                        .heightIn(min = 168.dp)
                                        .animateItem()
                                        .clickable(role = Role.Button) { onOpenTool(tool) }
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = "${tool.title}. ${tool.subtitle}."
                                        },
                                    shape = ToolGridShape,
                                    color = tokens.itemContainer,
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        tool.BrandBadge(modifier = Modifier.size(52.dp))
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = tool.title,
                                                color = tokens.foreground,
                                                style = MaterialTheme.typography.titleLarge,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = tool.subtitle,
                                                color = tokens.muted,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            item(span = { GridItemSpan(2) }) {
                                ComingSoonFooter(
                                    shape = ToolGridShape,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(tools, key = { it.id }) { tool ->
                                val transformModifier = with(sharedTransitionScope) {
                                    if (reducedMotion) Modifier
                                    else Modifier.sharedBounds(
                                        sharedContentState = rememberSharedContentState(key = "tool-container-${tool.id}"),
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        clipInOverlayDuringTransition = OverlayClip(ToolListShape),
                                        resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
                                    )
                                }
                                Surface(
                                    modifier = transformModifier
                                        .fillMaxWidth()
                                        .heightIn(min = 84.dp)
                                        .animateItem()
                                        .clickable(role = Role.Button) { onOpenTool(tool) }
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = "${tool.title}. ${tool.subtitle}."
                                        },
                                    shape = ToolListShape,
                                    color = tokens.itemContainer,
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 18.dp, vertical = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        tool.BrandBadge(modifier = Modifier.size(48.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = tool.subtitle,
                                                color = tokens.muted,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = tool.title,
                                                color = tokens.foreground,
                                                style = MaterialTheme.typography.displaySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                ComingSoonFooter(
                                    shape = ToolListShape,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComingSoonFooter(
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier
) {
    val tokens = ToolkitThemeAccess.tokens
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(0.45f)
            .semantics {
                contentDescription = "Other tools coming soon"
            },
        shape = shape,
        color = tokens.itemContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Other tools coming soon",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "More on-device mini apps are on the way",
                    color = tokens.muted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
