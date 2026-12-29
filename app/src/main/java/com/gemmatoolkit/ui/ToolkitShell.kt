package com.gemmatoolkit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.download.ModelDownloadController
import com.gemmatoolkit.core.model.DeviceCapability
import com.gemmatoolkit.core.model.DownloadState
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.theme.ToolkitTheme
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.theme.rememberReducedMotion
import com.gemmatoolkit.core.tool.ToolRegistry
import kotlinx.coroutines.flow.flowOf

private sealed interface ToolkitRoute {
    data object Onboarding : ToolkitRoute
    data object Home : ToolkitRoute
    data class Tool(val toolId: String) : ToolkitRoute
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ToolkitShell(
    toolRegistry: ToolRegistry,
    prefs: ToolkitPrefs,
    downloadController: ModelDownloadController,
    apiKeyStore: ApiKeyStore,
    startOnHome: Boolean = false
) {
    val context = LocalContext.current
    val deviceReport = remember(context) { DeviceCapability.inspect(context) }

    var selectedModel by remember(deviceReport) {
        mutableStateOf(prefs.resolveActiveModel(deviceReport))
    }

    var hasApiKey by remember { mutableStateOf(apiKeyStore.hasKey()) }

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
                    if (reducedMotion) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        val enteringTool = targetState is ToolkitRoute.Tool
                        val leavingTool = this.initialState is ToolkitRoute.Tool
                        val forward = enteringTool || (targetState is ToolkitRoute.Home && !leavingTool)
                        (slideInHorizontally(tween(280)) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(240)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(160)))
                    }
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
                        onSaveApiKey = { key ->
                            apiKeyStore.saveKey(key)
                            hasApiKey = apiKeyStore.hasKey()
                            if (hasApiKey) route = ToolkitRoute.Home
                        },
                        onClearApiKey = {
                            apiKeyStore.clearKey()
                            hasApiKey = false
                        },
                        onStartApp = { route = ToolkitRoute.Home }
                    )

                    ToolkitRoute.Home -> HomeScreen(
                        tools = toolRegistry.all,
                        activeModelLabel = when {
                            hasApiKey && downloadState is DownloadState.Ready -> "${selectedModel?.displayName ?: "On-device"} + API key"
                            hasApiKey -> "AI Studio API key"
                            selectedModel == null -> "Unsupported device"
                            downloadState is DownloadState.Ready -> selectedModel!!.displayName
                            else -> "${selectedModel!!.displayName} · Not downloaded"
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@AnimatedContent,
                        onOpenTool = { tool -> route = ToolkitRoute.Tool(tool.id) },
                        onOpenModelSetup = { route = ToolkitRoute.Onboarding },
                        onVoiceMatch = { query -> toolRegistry.matchVoiceQuery(query) }
                    )

                    is ToolkitRoute.Tool -> {
                        val tool = toolRegistry.findById(current.toolId)
                        BackHandler { route = ToolkitRoute.Home }
                        Box(modifier = Modifier.fillMaxSize()) {
                            tool?.EntryScreen(onBack = { route = ToolkitRoute.Home })
                        }
                    }
                }
            }
        }
    }
}
