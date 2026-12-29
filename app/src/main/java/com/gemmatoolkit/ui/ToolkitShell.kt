package com.gemmatoolkit.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.download.ModelDownloadController
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.model.DeviceCapability
import com.gemmatoolkit.core.model.DownloadState
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.speech.SpeechService
import com.gemmatoolkit.core.theme.ToolkitTheme
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.theme.rememberReducedMotion
import com.gemmatoolkit.core.tool.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf

private sealed interface ToolkitRoute {
    data object Onboarding : ToolkitRoute
    data object Home : ToolkitRoute
    data object Settings : ToolkitRoute
    data class Tool(val toolId: String) : ToolkitRoute
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ToolkitShell(
    toolRegistry: ToolRegistry,
    prefs: ToolkitPrefs,
    downloadController: ModelDownloadController,
    sharedEngine: LiteRtEngine,
    apiKeyStore: ApiKeyStore,
    cloudClient: GemmaCloudClient,
    speechService: SpeechService,
    startOnHome: Boolean = false
) {
    val context = LocalContext.current
    val deviceReport = remember(context) { DeviceCapability.inspect(context) }

    var selectedModel by remember(deviceReport) {
        mutableStateOf(prefs.resolveActiveModel(deviceReport))
    }

    var hasApiKey by remember { mutableStateOf(apiKeyStore.hasKey()) }
    var useCloudEngine by remember {
        mutableStateOf(prefs.getUseCloudEngine() && apiKeyStore.hasKey() && prefs.hasCloudConsent())
    }
    var homeGridView by remember { mutableStateOf(prefs.getHomeGridView()) }
    var showCloudSheet by remember { mutableStateOf(false) }

    val downloadFlow = remember(selectedModel) {
        val spec = selectedModel
        if (spec != null) downloadController.observeState(spec)
        else flowOf(DownloadState.Idle(0L, 0L))
    }

    val initialDownloadState = remember(selectedModel) {
        val spec = selectedModel
        when {
            spec == null -> DownloadState.Idle(0L, 0L)
            prefs.isModelVerifiedReady(spec) -> DownloadState.Ready(prefs.modelFile(spec), spec)
            else -> {
                val part = prefs.partialFile(spec)
                DownloadState.Idle(if (part.exists()) part.length() else 0L, spec.exactBytes)
            }
        }
    }

    val downloadState by downloadFlow.collectAsStateWithLifecycle(initialValue = initialDownloadState)

    var route by remember(startOnHome) {
        mutableStateOf<ToolkitRoute>(
            if (startOnHome || initialDownloadState is DownloadState.Ready || hasApiKey) ToolkitRoute.Home
            else ToolkitRoute.Onboarding
        )
    }

    ToolkitTheme {
        val reducedMotion = rememberReducedMotion()
        val tokens = ToolkitThemeAccess.tokens

        SharedTransitionLayout(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.headerBackground)
        ) {
            AnimatedContent(
                targetState = route,
                transitionSpec = {
                    val dur = if (reducedMotion) 0 else 280
                    // Container transform handles bounds morph cleanly; avoid competing slide/double-fade.
                    fadeIn(tween(dur)) togetherWith fadeOut(tween(if (reducedMotion) 0 else 180))
                },
                label = "toolkitNav"
            ) { current ->
                when (current) {
                    ToolkitRoute.Onboarding -> OnboardingScreen(
                        deviceReport = deviceReport,
                        selectedModel = selectedModel,
                        downloadState = downloadState,
                        hasApiKey = hasApiKey,
                        onSelectModel = { spec ->
                            prefs.setSelectedModel(spec)
                            selectedModel = spec
                        },
                        onStartDownload = { allowMobileData ->
                            selectedModel?.let { spec ->
                                downloadController.startDownload(spec, allowMobileData)
                            }
                        },
                        isMeteredConnection = { downloadController.isMeteredConnection() },
                        onCancelDownload = {
                            selectedModel?.let { spec ->
                                downloadController.cancelDownload(spec)
                            }
                        },
                        onOpenCloudSheet = { showCloudSheet = true },
                        onStartApp = { route = ToolkitRoute.Home }
                    )

                    ToolkitRoute.Home -> HomeScreen(
                        tools = toolRegistry.all,
                        useCloudEngine = useCloudEngine,
                        isGridView = homeGridView,
                        onSelectOnDevice = {
                            prefs.setUseCloudEngine(false)
                            useCloudEngine = false
                        },
                        onSelectCloud = {
                            if (apiKeyStore.hasKey() && prefs.hasCloudConsent()) {
                                prefs.setUseCloudEngine(true)
                                useCloudEngine = true
                            } else {
                                showCloudSheet = true
                            }
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@AnimatedContent,
                        onOpenTool = { tool -> route = ToolkitRoute.Tool(tool.id) },
                        onOpenSettings = { route = ToolkitRoute.Settings },
                        onVoiceMatch = { query -> toolRegistry.matchVoiceQuery(query) }
                    )

                    ToolkitRoute.Settings -> {
                        var backProgress by remember { mutableFloatStateOf(0f) }
                        PredictiveBackHandler { progress ->
                            try {
                                progress.collect { backEvent ->
                                    backProgress = if (reducedMotion) 0f else backEvent.progress
                                }
                                backProgress = 0f
                                route = ToolkitRoute.Home
                            } catch (_: CancellationException) {
                                backProgress = 0f
                            }
                        }
                        val scale = 1f - (backProgress * 0.08f)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .clip(RoundedCornerShape((backProgress * 28f).dp))
                        ) {
                            SettingsScreen(
                                deviceReport = deviceReport,
                                selectedModel = selectedModel,
                                prefs = prefs,
                                sharedEngine = sharedEngine,
                                downloadController = downloadController,
                                apiKeyStore = apiKeyStore,
                                cloudClient = cloudClient,
                                speechService = speechService,
                                useCloudEngine = useCloudEngine,
                                onCloudEngineChanged = { enabled ->
                                    hasApiKey = apiKeyStore.hasKey()
                                    useCloudEngine = enabled
                                },
                                homeGridView = homeGridView,
                                onHomeGridViewChanged = { enabled -> homeGridView = enabled },
                                onModelChanged = { spec -> selectedModel = spec },
                                onOpenOnboarding = { route = ToolkitRoute.Onboarding },
                                onBack = { route = ToolkitRoute.Home }
                            )
                        }
                    }

                    is ToolkitRoute.Tool -> {
                        val tool = toolRegistry.findById(current.toolId)
                        var backProgress by remember { mutableFloatStateOf(0f) }
                        PredictiveBackHandler { progress ->
                            try {
                                progress.collect { backEvent ->
                                    backProgress = if (reducedMotion) 0f else backEvent.progress
                                }
                                backProgress = 0f
                                route = ToolkitRoute.Home
                            } catch (_: CancellationException) {
                                backProgress = 0f
                            }
                        }

                        val containerModifier = if (reducedMotion) {
                            Modifier.fillMaxSize()
                        } else {
                            val scale = 1f - (backProgress * 0.12f)
                            Modifier
                                .fillMaxSize()
                                .sharedBounds(
                                    sharedContentState = rememberSharedContentState(key = "tool-container-${current.toolId}"),
                                    animatedVisibilityScope = this@AnimatedContent,
                                    clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(28.dp)),
                                    resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
                                )
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .clip(RoundedCornerShape((backProgress * 28f).dp))
                        }
                        Box(modifier = containerModifier) {
                            tool?.EntryScreen(onBack = { route = ToolkitRoute.Home })
                        }
                    }
                }
            }

            if (showCloudSheet) {
                CloudEngineSheet(
                    apiKeyStore = apiKeyStore,
                    cloudClient = cloudClient,
                    prefs = prefs,
                    onDismiss = { showCloudSheet = false },
                    onEnabledCloud = {
                        hasApiKey = apiKeyStore.hasKey()
                        useCloudEngine = true
                        showCloudSheet = false
                        if (route is ToolkitRoute.Onboarding) {
                            route = ToolkitRoute.Home
                        }
                    },
                    onKeyRemoved = {
                        hasApiKey = false
                        useCloudEngine = false
                    }
                )
            }
        }
    }
}
