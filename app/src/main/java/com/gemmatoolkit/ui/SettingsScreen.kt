package com.gemmatoolkit.ui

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.download.ModelDownloadController
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.model.DeviceReport
import com.gemmatoolkit.core.model.ModelSpec
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.speech.SpeechService
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import kotlin.math.roundToInt

private val SpeechLanguages = listOf(
    "" to "System default",
    "en-US" to "English (US)",
    "en-IN" to "English (India)",
    "hi-IN" to "Hindi",
    "es-ES" to "Spanish",
    "fr-FR" to "French",
    "de-DE" to "German"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    deviceReport: DeviceReport,
    selectedModel: ModelSpec?,
    prefs: ToolkitPrefs,
    sharedEngine: LiteRtEngine,
    downloadController: ModelDownloadController,
    apiKeyStore: ApiKeyStore,
    cloudClient: GemmaCloudClient,
    speechService: SpeechService,
    useCloudEngine: Boolean,
    onCloudEngineChanged: (Boolean) -> Unit,
    homeGridView: Boolean,
    onHomeGridViewChanged: (Boolean) -> Unit,
    onModelChanged: (ModelSpec) -> Unit,
    onOpenOnboarding: () -> Unit,
    onBack: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens

    var hasApiKey by remember { mutableStateOf(apiKeyStore.hasKey()) }
    var speechRate by remember { mutableFloatStateOf(prefs.getSpeechRate()) }
    var languageTag by remember { mutableStateOf(prefs.getSpeechLanguageTag()) }

    var showModelSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCloudSheet by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }

    val modelFile = selectedModel?.let { prefs.modelFile(it) }
    val storageBytes = modelFile?.takeIf { it.exists() }?.length() ?: 0L
    val activeBackend = selectedModel?.let { prefs.getSavedBackend(it) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.headerBackground)
            .statusBarsPadding()
    ) {
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = "Settings",
                    color = tokens.foreground,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.semantics { contentDescription = "Back" }
                ) {
                    com.gemmatoolkit.core.ui.BackArrowIcon(
                        tint = tokens.foreground,
                        modifier = Modifier.size(22.dp)
                    )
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // AI engine section — placed FIRST in Settings
                SectionHeader("AI engine")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.itemContainer,
                    tonalElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (useCloudEngine) "Cloud · ${GemmaCloudClient.MODEL_ID}" else "On-device",
                                    color = tokens.foreground,
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (hasApiKey) "API key saved (encrypted)" else "No API key saved",
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            EngineSwitchChip(
                                useCloud = useCloudEngine,
                                onSelectOnDevice = {
                                    prefs.setUseCloudEngine(false)
                                    onCloudEngineChanged(false)
                                },
                                onSelectCloud = {
                                    if (apiKeyStore.hasKey() && prefs.hasCloudConsent()) {
                                        prefs.setUseCloudEngine(true)
                                        onCloudEngineChanged(true)
                                    } else {
                                        showCloudSheet = true
                                    }
                                }
                            )
                        }
                        Text(
                            text = "Cloud applies to See and Notice to calendar when online; falls back to on-device on error. Audio stays on this phone. RedPen stays on-device.",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showCloudSheet = true },
                                shape = CircleShape,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.sheetBackground,
                                    contentColor = tokens.foreground
                                )
                            ) {
                                Text(if (hasApiKey) "Manage key" else "Add key", style = MaterialTheme.typography.labelLarge)
                            }
                            if (hasApiKey) {
                                TextButton(
                                    onClick = {
                                        apiKeyStore.clearKey()
                                        prefs.setUseCloudEngine(false)
                                        hasApiKey = false
                                        onCloudEngineChanged(false)
                                    }
                                ) {
                                    Text("Remove", color = tokens.muted, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                // Home layout section — List vs curved Material 3 Grid boxes
                Spacer(Modifier.height(4.dp))
                SectionHeader("Home layout")
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = tokens.itemContainer,
                    tonalElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (homeGridView) "Grid view" else "List view",
                                    color = tokens.foreground,
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (homeGridView) "Curved Material 3 boxes" else "Full-width rows",
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = tokens.sheetBackground,
                                tonalElevation = 0.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    listOf(false to "List", true to "Grid").forEach { (isGrid, label) ->
                                        val selected = homeGridView == isGrid
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (selected) tokens.itemContainer else tokens.sheetBackground)
                                                .clickable(role = Role.RadioButton) {
                                                    prefs.setHomeGridView(isGrid)
                                                    onHomeGridViewChanged(isGrid)
                                                }
                                                .padding(horizontal = 14.dp, vertical = 7.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (selected) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(tokens.accent)
                                                )
                                            }
                                            Text(
                                                text = label,
                                                color = if (selected) tokens.foreground else tokens.muted,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Model section
                Spacer(Modifier.height(4.dp))
                SectionHeader("Model")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.itemContainer,
                    tonalElevation = 0.dp
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = selectedModel?.displayName ?: "Unsupported device",
                                color = tokens.foreground,
                                style = MaterialTheme.typography.titleLarge
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = buildString {
                                    if (storageBytes > 0L) {
                                        append(ModelSpec.formatBinaryGb(storageBytes))
                                        append(" used")
                                    } else {
                                        append("Not downloaded")
                                    }
                                    if (!activeBackend.isNullOrBlank()) {
                                        append(" · $activeBackend")
                                    }
                                },
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showModelSheet = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp),
                                shape = CircleShape,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.sheetBackground,
                                    contentColor = tokens.foreground
                                )
                            ) {
                                Text("Switch", style = MaterialTheme.typography.labelLarge)
                            }
                            if (storageBytes > 0L && selectedModel != null) {
                                TextButton(
                                    onClick = { showDeleteConfirm = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                ) {
                                    Text("Delete", color = tokens.muted, style = MaterialTheme.typography.labelLarge)
                                }
                            } else {
                                TextButton(
                                    onClick = onOpenOnboarding,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                ) {
                                    Text("Download", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                // Speech section
                Spacer(Modifier.height(4.dp))
                SectionHeader("Speech")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.itemContainer,
                    tonalElevation = 0.dp
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Speed", color = tokens.foreground, style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = String.format(java.util.Locale.US, "%.2f×", speechRate),
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Slider(
                                value = speechRate,
                                onValueChange = { raw ->
                                    val snapped = (raw * 20f).roundToInt() / 20f
                                    speechRate = snapped
                                },
                                onValueChangeFinished = {
                                    prefs.setSpeechRate(speechRate)
                                    speechService.applyPreferences()
                                },
                                valueRange = 0.5f..2.0f,
                                colors = SliderDefaults.colors(
                                    thumbColor = tokens.accent,
                                    activeTrackColor = tokens.accent,
                                    inactiveTrackColor = tokens.hairline
                                )
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { showLanguageSheet = true }
                                .padding(18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Language", color = tokens.foreground, style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = SpeechLanguages.firstOrNull { it.first == languageTag }?.second ?: languageTag,
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Text("Change", color = tokens.muted, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // About section
                Spacer(Modifier.height(4.dp))
                SectionHeader("About")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.itemContainer,
                    tonalElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Gemma ToolKit · v1.0", color = tokens.foreground, style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Runs Gemma 4 models on-device via LiteRT-LM (with optional ${GemmaCloudClient.MODEL_ID} cloud fallback for See). RAM reported: ${deviceReport.formattedRam}.",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && selectedModel != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = tokens.sheetBackground,
            titleContentColor = tokens.foreground,
            textContentColor = tokens.muted,
            title = { Text("Delete ${selectedModel.displayName}?") },
            text = { Text("This frees ${ModelSpec.formatBinaryGb(storageBytes)}. You can download it again anytime.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    sharedEngine.close()
                    downloadController.deleteModel(selectedModel)
                    onOpenOnboarding()
                }) {
                    Text("Delete", color = tokens.foreground)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = tokens.muted)
                }
            }
        )
    }

    if (showCloudSheet) {
        CloudEngineSheet(
            apiKeyStore = apiKeyStore,
            cloudClient = cloudClient,
            prefs = prefs,
            onDismiss = { showCloudSheet = false },
            onEnabledCloud = {
                hasApiKey = apiKeyStore.hasKey()
                onCloudEngineChanged(true)
                showCloudSheet = false
            },
            onKeyRemoved = {
                hasApiKey = false
                onCloudEngineChanged(false)
            }
        )
    }

    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = tokens.sheetBackground,
            contentColor = tokens.foreground,
            tonalElevation = 0.dp,
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Choose model", style = MaterialTheme.typography.titleSmall, color = tokens.foreground)
                }
                Spacer(Modifier.height(4.dp))
                ModelSpec.entries.forEach { spec ->
                    val isSelected = spec == selectedModel
                    val fits = deviceReport.totalRamBytes >= spec.minRecommendedRamBytes
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.RadioButton) {
                                sharedEngine.close()
                                prefs.setSelectedModel(spec)
                                onModelChanged(spec)
                                showModelSheet = false
                            },
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.itemContainer,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${spec.formattedSize} · ${if (fits) "Fits your RAM" else "May run low on RAM"}",
                                    color = tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(spec.displayName, color = tokens.foreground, style = MaterialTheme.typography.titleLarge)
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(tokens.accent)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLanguageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLanguageSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = tokens.sheetBackground,
            contentColor = tokens.foreground,
            tonalElevation = 0.dp,
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Speech language", style = MaterialTheme.typography.titleSmall, color = tokens.foreground)
                }
                Spacer(Modifier.height(4.dp))
                SpeechLanguages.forEach { (tag, label) ->
                    val isSelected = tag == languageTag
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.RadioButton) {
                                languageTag = tag
                                prefs.setSpeechLanguageTag(tag)
                                speechService.applyPreferences()
                                showLanguageSheet = false
                            },
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.itemContainer,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, color = tokens.foreground, style = MaterialTheme.typography.bodyLarge)
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(tokens.accent)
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
private fun SectionHeader(title: String) {
    val tokens = ToolkitThemeAccess.tokens
    Text(
        text = title,
        color = tokens.muted,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .semantics { heading() }
    )
}
