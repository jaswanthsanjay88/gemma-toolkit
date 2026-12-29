package com.gemmatoolkit.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gemmatoolkit.core.model.DeviceReport
import com.gemmatoolkit.core.model.DownloadState
import com.gemmatoolkit.core.model.ModelSpec
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.theme.rememberReducedMotion

private val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    deviceReport: DeviceReport,
    selectedModel: ModelSpec?,
    downloadState: DownloadState,
    hasApiKey: Boolean = false,
    onSelectModel: (ModelSpec) -> Unit,
    onStartDownload: (allowMobileData: Boolean) -> Unit,
    isMeteredConnection: () -> Boolean,
    onCancelDownload: () -> Unit,
    onSaveApiKey: (String) -> Unit = {},
    onClearApiKey: () -> Unit = {},
    onStartApp: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    var showPicker by remember { mutableStateOf(false) }
    var showMobileDataPrompt by remember { mutableStateOf(false) }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf("") }

    fun beginDownloadWithNetworkCheck() {
        if (isMeteredConnection()) {
            showMobileDataPrompt = true
        } else {
            onStartDownload(false)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Proceed with download even if notification permission is denied.
        beginDownloadWithNetworkCheck()
    }

    fun requestDownload() {
        val needsNotificationPermission =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            beginDownloadWithNetworkCheck()
        }
    }

    val rawProgress = when (downloadState) {
        is DownloadState.Downloading ->
            (downloadState.bytesDownloaded.toFloat() / downloadState.totalBytes.coerceAtLeast(1L).toFloat())
                .coerceIn(0f, 1f)
        is DownloadState.Verifying -> 1f
        is DownloadState.Ready -> 1f
        is DownloadState.Idle ->
            if (downloadState.partialBytes > 0L) {
                (downloadState.partialBytes.toFloat() / downloadState.totalBytes.coerceAtLeast(1L).toFloat())
                    .coerceIn(0f, 1f)
            } else 0f
        is DownloadState.WaitingForWifi ->
            (downloadState.partialBytes.toFloat() / downloadState.totalBytes.coerceAtLeast(1L).toFloat())
                .coerceIn(0f, 1f)
        is DownloadState.Failed ->
            (downloadState.partialBytes.toFloat() / downloadState.totalBytes.coerceAtLeast(1L).toFloat())
                .coerceIn(0f, 1f)
    }

    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 280),
        label = "onboardingProgress"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.headerBackground)
            .statusBarsPadding()
    ) {
        // Neutral light grey header with small centred title
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Gemma ToolKit",
                color = tokens.foreground,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
        }

        // White sheet with 28dp top corners
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = SheetShape,
            color = tokens.sheetBackground,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                // Hero takes the upper breathing room so no awkward blank gap sits between grid and buttons
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    if (!deviceReport.isSupported || selectedModel == null) {
                        Text(
                            text = "Device check",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Unsupported",
                            color = tokens.foreground,
                            style = MaterialTheme.typography.displayLarge.copy(fontSize = 44.sp, lineHeight = 48.sp),
                            modifier = Modifier.semantics { heading() }
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = deviceReport.unsupportedReason()
                                ?: "This device cannot run Gemma 4 on-device.",
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    } else {
                        Text(
                            text = if (downloadState is DownloadState.Downloading) {
                                selectedModel.displayName
                            } else {
                                "Gemma 4"
                            },
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (downloadState is DownloadState.Downloading) {
                                "${(animatedProgress * 100f).toInt()}%"
                            } else {
                                selectedModel.shortName
                            },
                            color = tokens.foreground,
                            style = MaterialTheme.typography.displayLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = when (downloadState) {
                                is DownloadState.Downloading ->
                                    "${ModelSpec.formatBinaryGb(downloadState.bytesDownloaded)} of ${ModelSpec.formatBinaryGb(downloadState.totalBytes)}"
                                is DownloadState.Verifying ->
                                    "Verifying checksum…"
                                else ->
                                    "${selectedModel.formattedSize} · ${selectedModel.rationale}"
                            },
                            color = tokens.muted,
                            style = MaterialTheme.typography.bodyLarge
                        )

                        val storageOk = deviceReport.freeStorageBytes >= selectedModel.requiredFreeBytes
                        if (!storageOk && downloadState !is DownloadState.Ready) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Needs ${ModelSpec.formatBinaryGb(selectedModel.requiredFreeBytes)} free storage.",
                                color = tokens.foreground,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        val showProgress = downloadState is DownloadState.Downloading ||
                            downloadState is DownloadState.Verifying ||
                            downloadState is DownloadState.WaitingForWifi ||
                            downloadState is DownloadState.Failed ||
                            (downloadState is DownloadState.Idle && downloadState.partialBytes > 0L)

                        if (showProgress) {
                            Spacer(Modifier.height(24.dp))
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = tokens.accent,
                                trackColor = tokens.hairline,
                                strokeCap = StrokeCap.Round,
                                gapSize = 0.dp,
                                drawStopIndicator = {}
                            )
                            val statusLine = when (downloadState) {
                                is DownloadState.WaitingForWifi -> "Waiting for Wi-Fi connection."
                                is DownloadState.Failed -> downloadState.message
                                is DownloadState.Downloading -> {
                                    val parts = mutableListOf<String>()
                                    if (downloadState.bytesPerSecond > 1024.0) {
                                        val mb = downloadState.bytesPerSecond / (1024.0 * 1024.0)
                                        parts.add(String.format(java.util.Locale.US, "%.1f MB/s", mb))
                                    }
                                    downloadState.etaSeconds?.let { sec ->
                                        val m = sec / 60
                                        val s = sec % 60
                                        parts.add(if (m > 0) "${m}m ${s}s left" else "${s}s left")
                                    }
                                    if (parts.isEmpty()) "Downloading in the background."
                                    else parts.joinToString(" · ")
                                }
                                is DownloadState.Idle -> "${ModelSpec.formatBinaryGb(downloadState.partialBytes)} saved."
                                is DownloadState.Verifying -> ""
                                is DownloadState.Ready -> ""
                            }
                            if (statusLine.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = statusLine,
                                    color = if (downloadState is DownloadState.Failed) tokens.foreground else tokens.muted,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }

                // RAM / free storage two-column grid sits right above the buttons
                HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 24.dp, vertical = 22.dp)
                    ) {
                        Text(
                            text = "RAM",
                            color = tokens.muted,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = deviceReport.formattedRam,
                            color = tokens.foreground,
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }

                    VerticalDivider(
                        thickness = 1.dp,
                        color = tokens.hairline,
                        modifier = Modifier.fillMaxHeight()
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 24.dp, vertical = 22.dp)
                    ) {
                        Text(
                            text = "Free storage",
                            color = tokens.muted,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = deviceReport.formattedFreeStorage,
                            color = tokens.foreground,
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                // Bottom actions: pill Download (near-black label on orange) + Change model text button
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when {
                        !deviceReport.isSupported || selectedModel == null -> Unit

                        downloadState is DownloadState.Ready -> {
                            Button(
                                onClick = onStartApp,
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
                                Text("Start", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        downloadState is DownloadState.Downloading -> {
                            Button(
                                onClick = onCancelDownload,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 54.dp),
                                shape = CircleShape,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.foreground,
                                    contentColor = tokens.sheetBackground
                                )
                            ) {
                                Text("Cancel", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        else -> {
                            Button(
                                onClick = { requestDownload() },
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
                                Text("Download", style = MaterialTheme.typography.labelLarge)
                            }

                            TextButton(
                                onClick = { showPicker = true },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = "Change model",
                                    color = tokens.foreground,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }

                            TextButton(
                                onClick = {
                                    apiKeyDraft = ""
                                    showApiKeyDialog = true
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = if (hasApiKey) "API key saved" else "Use API key",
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

    if (showApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            containerColor = tokens.sheetBackground,
            titleContentColor = tokens.foreground,
            textContentColor = tokens.muted,
            title = { Text("Google AI Studio key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Photos and questions are sent to Google (gemma-4-26b-a4b-it) when using an API key. Falls back to on-device if offline or on error."
                    )
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(if (hasApiKey) "Enter new key to replace" else "API key") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = tokens.foreground,
                            unfocusedBorderColor = tokens.hairline,
                            focusedLabelColor = tokens.foreground,
                            cursorColor = tokens.accent
                        )
                    )
                    if (hasApiKey) {
                        TextButton(
                            onClick = {
                                onClearApiKey()
                                showApiKeyDialog = false
                            }
                        ) {
                            Text("Remove saved key", color = tokens.muted)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (apiKeyDraft.isNotBlank()) {
                            onSaveApiKey(apiKeyDraft)
                            apiKeyDraft = ""
                            showApiKeyDialog = false
                        }
                    }
                ) {
                    Text("Save & continue", color = tokens.foreground)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Cancel", color = tokens.muted)
                }
            }
        )
    }

    if (showMobileDataPrompt && selectedModel != null) {
        AlertDialog(
            onDismissRequest = { showMobileDataPrompt = false },
            containerColor = tokens.sheetBackground,
            titleContentColor = tokens.foreground,
            textContentColor = tokens.muted,
            title = { Text("Use mobile data?") },
            text = {
                Text(
                    "${selectedModel.displayName} is ${selectedModel.formattedSize}. Download now on mobile data, or wait until you're on Wi-Fi?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showMobileDataPrompt = false
                    onStartDownload(true)
                }) {
                    Text("Download now", color = tokens.foreground)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showMobileDataPrompt = false
                    onStartDownload(false)
                }) {
                    Text("Wait for Wi-Fi", color = tokens.muted)
                }
            }
        )
    }

    if (showPicker) {
        ModalBottomSheet(
            onDismissRequest = { showPicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = SheetShape,
            containerColor = tokens.sheetBackground,
            contentColor = tokens.foreground,
            tonalElevation = 0.dp,
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 24.dp, bottom = 20.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Choose model",
                        color = tokens.foreground,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(thickness = 1.dp, color = tokens.hairline)

                ModelSpec.entries.forEach { spec ->
                    val isSelected = spec == selectedModel
                    val recommendedForRam = deviceReport.totalRamBytes >= spec.minRecommendedRamBytes
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 76.dp)
                            .clickable(role = Role.RadioButton) {
                                onSelectModel(spec)
                                showPicker = false
                            }
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${spec.formattedSize} · ${if (recommendedForRam) "Fits your RAM" else "May run low on RAM"}",
                                color = tokens.muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = spec.displayName,
                                color = tokens.foreground,
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 26.sp, lineHeight = 30.sp)
                            )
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
                    HorizontalDivider(thickness = 1.dp, color = tokens.hairline)
                }

                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(
                        onClick = { showPicker = false },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Close",
                            color = tokens.foreground,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}
