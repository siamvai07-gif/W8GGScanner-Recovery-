package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.EmptyStateCard
import com.example.ui.state.MainUiState
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun AiAssistantScreen(
    uiState: MainUiState,
    onSendPrompt: (String) -> Unit,
    onConfirmSend: () -> Unit,
    onDismissConsent: () -> Unit,
    onCancelRequest: () -> Unit,
    onClearChat: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val configured = uiState.aiConfig.hasStoredApiKey &&
        uiState.aiConfig.endpointUrl.startsWith("https://") &&
        uiState.aiConfig.primaryModel.isNotBlank()
    val messages = uiState.activeProject?.aiMessages.orEmpty()
    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("ai_assistant_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header status strip
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (configured) "Model: ${uiState.aiConfig.primaryModel}" else "AI Provider Not Configured",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (configured) {
                            "Context: ${uiState.currentAnalysis?.fileName ?: "No APK loaded"} • Consent: ${if (uiState.aiConfig.requireConsentBeforeSend) "On" else "Off"}"
                        } else {
                            "Bring your own HTTPS OpenAI-compatible key (Keystore-encrypted)."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = onClearChat) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear chat")
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Configure AI")
                }
            }
        }

        if (!configured) {
            EmptyStateCard(
                icon = Icons.Outlined.AutoAwesome,
                title = "AI Assistant Unavailable",
                message = "No endpoint or API key is configured. Offline static APK analysis remains 100% functional without AI.",
                action = {
                    Button(onClick = onOpenSettings, modifier = Modifier.testTag("ai_configure_button")) {
                        Text("Configure in Settings")
                    }
                }
            )
            Spacer(modifier = Modifier.weight(1f))
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Outlined.AutoAwesome,
                            title = "Evidence-grounded assistant ready",
                            message = "Ask to explain findings, summarize manifest permissions, or draft a report. Raw APKs and secrets are never uploaded — only a derived summary previewed for your approval."
                        )
                    }
                } else {
                    items(messages, key = { it.id }) { msg ->
                        val isUser = msg.role == "user"
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    msg.isError -> MaterialTheme.colorScheme.errorContainer
                                    isUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.surfaceContainer
                                }
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = if (isUser) "You" else (msg.modelUsed ?: "Assistant"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (msg.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary
                                    )
                                    if (msg.fallbackNote != null) {
                                        Text(msg.fallbackNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                                Text(
                                    text = msg.content,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (msg.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                                )
                                if (msg.confidenceNote != null) {
                                    Text(
                                        text = msg.confidenceNote,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (msg.evidenceLinks.isNotEmpty()) {
                                    Text("Linked Evidence:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    msg.evidenceLinks.take(4).forEach { link ->
                                        Text(
                                            text = "• ${link.label} (${link.sourcePath})",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.aiBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onCancelRequest, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Cancel")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f).testTag("ai_prompt_input"),
                    placeholder = { Text("Ask about loaded APK evidence…") },
                    maxLines = 3
                )
                Button(
                    onClick = {
                        onSendPrompt(input)
                        input = ""
                    },
                    enabled = input.isNotBlank() && !uiState.aiBusy,
                    modifier = Modifier.testTag("ai_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send prompt")
                }
            }
        }
    }

    if (uiState.pendingAiPayloadPreview != null) {
        AlertDialog(
            onDismissRequest = onDismissConsent,
            title = { Text("Approve Remote Upload Preview") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Only the text below will be sent over HTTPS to ${uiState.aiConfig.endpointUrl}. Raw APK binaries and your API key are never included in the prompt.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = uiState.pendingAiPayloadPreview,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = onConfirmSend, modifier = Modifier.testTag("ai_consent_approve_button")) {
                    Text("Approve & Send")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissConsent) { Text("Cancel") }
            }
        )
    }
}
