package com.gemmatoolkit.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import kotlinx.coroutines.launch

/**
 * Single reusable bottom sheet for switching to Cloud mode:
 * - "Get key" opens Google AI Studio
 * - Masked paste field
 * - Consent checkbox explaining what leaves the phone
 * - "Test and use" verifies the key with a real API request before enabling Cloud
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudEngineSheet(
    apiKeyStore: ApiKeyStore,
    cloudClient: GemmaCloudClient,
    prefs: ToolkitPrefs,
    onDismiss: () -> Unit,
    onEnabledCloud: () -> Unit,
    onKeyRemoved: (() -> Unit)? = null
) {
    val tokens = ToolkitThemeAccess.tokens
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedExists = remember { apiKeyStore.hasKey() }
    var keyDraft by remember { mutableStateOf("") }
    var consented by remember { mutableStateOf(prefs.hasCloudConsent()) }
    var testing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = { if (!testing) onDismiss() },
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
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Use Cloud AI",
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.foreground,
                    modifier = Modifier.semantics { heading() }
                )
            }

            Text(
                text = "Uses Google AI Studio (${GemmaCloudClient.MODEL_ID}) when you switch to Cloud.",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.muted
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.itemContainer,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { consented = !consented }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = consented,
                        onCheckedChange = { consented = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = tokens.foreground,
                            checkmarkColor = tokens.sheetBackground,
                            uncheckedColor = tokens.muted
                        )
                    )
                    Text(
                        text = "I agree to send photos and questions to Google. Audio stays on this phone. RedPen stays on-device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.foreground,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            OutlinedTextField(
                value = keyDraft,
                onValueChange = {
                    keyDraft = it
                    errorMessage = null
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !testing,
                visualTransformation = PasswordVisualTransformation(),
                label = {
                    Text(if (savedExists) "Paste new key (or leave blank to test saved)" else "Paste API key")
                },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.foreground,
                    unfocusedBorderColor = tokens.hairline,
                    focusedLabelColor = tokens.foreground,
                    cursorColor = tokens.accent
                )
            )

            if (errorMessage != null) {
                Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.foreground
                )
            }

            Button(
                onClick = {
                    if (!consented) {
                        errorMessage = "Please confirm consent before sending requests to Google."
                        return@Button
                    }
                    val candidate = keyDraft.trim().ifEmpty { apiKeyStore.getKey().orEmpty() }
                    if (candidate.isBlank()) {
                        errorMessage = "Paste an API key or tap Get key first."
                        return@Button
                    }
                    testing = true
                    errorMessage = null
                    scope.launch {
                        val result = cloudClient.testApiKey(candidate)
                        testing = false
                        result.onSuccess {
                            apiKeyStore.saveKey(candidate)
                            prefs.setCloudConsent(true)
                            prefs.setUseCloudEngine(true)
                            keyDraft = ""
                            onEnabledCloud()
                        }.onFailure { err ->
                            errorMessage = GemmaCloudClient.toCloudError(err).userMessage
                        }
                    }
                },
                enabled = !testing,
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
                if (testing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = tokens.onAccent,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Test and use", style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(GemmaCloudClient.AI_STUDIO_KEY_URL)
                            )
                            context.startActivity(intent)
                        }.onFailure {
                            errorMessage = "Open ${GemmaCloudClient.AI_STUDIO_KEY_URL} in your browser."
                        }
                    },
                    enabled = !testing,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Get key", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
                }

                if (savedExists && onKeyRemoved != null) {
                    TextButton(
                        onClick = {
                            apiKeyStore.clearKey()
                            prefs.setUseCloudEngine(false)
                            onKeyRemoved()
                            onDismiss()
                        },
                        enabled = !testing,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Remove key", color = tokens.muted, style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !testing,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Cancel", color = tokens.muted, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
